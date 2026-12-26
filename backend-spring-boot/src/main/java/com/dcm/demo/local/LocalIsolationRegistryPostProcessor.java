package com.dcm.demo.local;

import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import com.google.crypto.tink.DeterministicAead;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.type.MethodMetadata;
import org.springframework.scheduling.config.TaskManagementConfigUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Hàng rào cấu hình và thay adapter ngoài cho profile local.
 *
 * <p>Chạy trong giai đoạn BeanDefinitionRegistryPostProcessor: sau khi ConfigurationClassPostProcessor
 * đã đăng ký definition, trước BeanFactoryPostProcessor, BeanPostProcessor và singleton
 * (theo tài liệu Spring; CHƯA XÁC MINH bằng chạy — xem LocalIsolationOrderTest).
 * Chỉ dùng metadata của bean definition; không gọi getBean, không khởi tạo client.
 * Mọi kiểm tra chạy xong trước khi registry bị thay đổi.
 */
public class LocalIsolationRegistryPostProcessor implements BeanDefinitionRegistryPostProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(LocalIsolationRegistryPostProcessor.class);

    static final String PAYOS_SERVICE_CLASS = "com.dcm.demo.service.impl.PayosService";
    static final String PAYMENT_CONTROLLER_CLASS = "com.dcm.demo.controller.PaymentController";
    static final String SEND_MESSAGE_CLASS = "com.dcm.demo.service.impl.SendMessage";

    static final String R2_CONFIG_CLASS = "com.dcm.demo.config.R2Config";
    static final String CRYPTO_CONFIG_CLASS = "com.dcm.demo.config.aes.CryptoConfig";
    static final String SCHEDULING_CONFIG_CLASS = "org.springframework.scheduling.annotation.SchedulingConfiguration";
    static final String SCHEDULED_PROCESSOR_CLASS = "org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor";

    static final String S3_BEAN = "s3";
    static final String PRESIGNER_BEAN = "presigner";
    static final String DAEAD_BEAN = "deterministicAead";
    static final String SCHEDULER_PROCESSOR_BEAN = TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
    static final String SCHEDULER_PROCESSOR_METHOD = "scheduledAnnotationProcessor";
    static final String MAIL_SENDER_BEAN = "mailSender";
    static final String MAIL_AUTOCONFIG_PACKAGE = "org.springframework.boot.autoconfigure.mail.";

    private final ConfigurableEnvironment environment;

    public LocalIsolationRegistryPostProcessor(Environment environment) {
        if (!(environment instanceof ConfigurableEnvironment configurable)) {
            throw new LocalIsolationException("Environment không phải ConfigurableEnvironment; không thể kiểm tra cấu hình");
        }
        this.environment = configurable;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) throws BeansException {
        // 1. Cấu hình hiệu lực (profile, nguồn cấu hình, MySQL, Redis, schema)
        LocalConfigGuard.validateEnvironment(environment);
        Arrays.fill(LocalDaeadFactory.decodeKey(environment), (byte) 0);

        // 2. Kiểm tra definition — chưa thay đổi registry
        rejectMailAutoConfiguration(registry);
        requireFactoryMethod(registry, MAIL_SENDER_BEAN, LocalProfileConfig.class.getName(), MAIL_SENDER_BEAN);
        String payosService = requireSingleByClass(registry, PAYOS_SERVICE_CLASS);
        String paymentController = requireSingleByClass(registry, PAYMENT_CONTROLLER_CLASS);
        String sendMessage = requireSingleByClass(registry, SEND_MESSAGE_CLASS);
        requireFactoryMethod(registry, S3_BEAN, R2_CONFIG_CLASS, "s3");
        requireFactoryMethod(registry, PRESIGNER_BEAN, R2_CONFIG_CLASS, "presigner");
        requireFactoryMethod(registry, DAEAD_BEAN, CRYPTO_CONFIG_CLASS, "deterministicAead");
        requireFactoryMethod(registry, SCHEDULER_PROCESSOR_BEAN, SCHEDULING_CONFIG_CLASS, SCHEDULER_PROCESSOR_METHOD);

        // 3. Gỡ definition thật
        registry.removeBeanDefinition(payosService);
        registry.removeBeanDefinition(paymentController);
        registry.removeBeanDefinition(sendMessage);
        registry.removeBeanDefinition(S3_BEAN);
        registry.removeBeanDefinition(PRESIGNER_BEAN);
        registry.removeBeanDefinition(DAEAD_BEAN);
        registry.removeBeanDefinition(SCHEDULER_PROCESSOR_BEAN);

        // 4. Đăng ký bean local thay thế (PayOS/PaymentController và scheduler: cố ý không thay)
        RootBeanDefinition sms = new RootBeanDefinition(LocalSendMessage.class);
        sms.setAutowireMode(AbstractBeanDefinition.AUTOWIRE_CONSTRUCTOR);
        registry.registerBeanDefinition(sendMessage, sms);
        registry.registerBeanDefinition(S3_BEAN, new RootBeanDefinition(S3Client.class, LocalR2Clients::s3Client));
        registry.registerBeanDefinition(PRESIGNER_BEAN, new RootBeanDefinition(S3Presigner.class, LocalR2Clients::presigner));
        ConfigurableEnvironment env = this.environment;
        registry.registerBeanDefinition(DAEAD_BEAN,
                new RootBeanDefinition(DeterministicAead.class, () -> LocalDaeadFactory.create(env)));

        // 5. Kiểm tra lại
        verifyNoRealDefinitionsRemain(registry);
        log.info("[pk-local] Đã gỡ: {}, {}, {} (thay LocalSendMessage), {} / {} (thay proxy R2 vô hiệu), {} (thay DAEAD local), {}.",
                payosService, paymentController, sendMessage, S3_BEAN, PRESIGNER_BEAN, DAEAD_BEAN, SCHEDULER_PROCESSOR_BEAN);
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        // Không làm gì: toàn bộ việc kiểm tra/thay thế đã xong ở postProcessBeanDefinitionRegistry.
    }

    static String requireSingleByClass(BeanDefinitionRegistry registry, String className) {
        List<String> matches = new ArrayList<>();
        for (String name : registry.getBeanDefinitionNames()) {
            if (className.equals(registry.getBeanDefinition(name).getBeanClassName())) {
                matches.add(name);
            }
        }
        if (matches.size() != 1) {
            throw new LocalIsolationException("cần đúng 1 definition cho " + simpleName(className) + ", tìm thấy " + matches.size());
        }
        return matches.get(0);
    }

    static void requireFactoryMethod(BeanDefinitionRegistry registry, String beanName, String declaringClass, String method) {
        if (!registry.containsBeanDefinition(beanName)) {
            throw new LocalIsolationException("thiếu definition '" + beanName + "'");
        }
        BeanDefinition definition = registry.getBeanDefinition(beanName);
        if (!method.equals(definition.getFactoryMethodName())
                || !declaringClass.equals(declaringClassOf(registry, definition))) {
            throw new LocalIsolationException("definition '" + beanName + "' không phải do "
                    + simpleName(declaringClass) + "#" + method + " khai báo");
        }
    }

    static String declaringClassOf(BeanDefinitionRegistry registry, BeanDefinition definition) {
        if (definition instanceof AnnotatedBeanDefinition annotated) {
            MethodMetadata metadata = annotated.getFactoryMethodMetadata();
            if (metadata != null) {
                return metadata.getDeclaringClassName();
            }
        }
        String factoryBeanName = definition.getFactoryBeanName();
        if (factoryBeanName != null && registry.containsBeanDefinition(factoryBeanName)) {
            return registry.getBeanDefinition(factoryBeanName).getBeanClassName();
        }
        return null;
    }

    private static void rejectMailAutoConfiguration(BeanDefinitionRegistry registry) {
        for (String name : registry.getBeanDefinitionNames()) {
            BeanDefinition definition = registry.getBeanDefinition(name);
            String className = definition.getBeanClassName();
            String declaring = declaringClassOf(registry, definition);
            if ((className != null && className.startsWith(MAIL_AUTOCONFIG_PACKAGE))
                    || (declaring != null && declaring.startsWith(MAIL_AUTOCONFIG_PACKAGE))) {
                throw new LocalIsolationException("phát hiện definition của mail auto-configuration; phải exclude ở cấu hình local/test");
            }
        }
    }

    private static void verifyNoRealDefinitionsRemain(BeanDefinitionRegistry registry) {
        Set<String> forbiddenClasses = Set.of(PAYOS_SERVICE_CLASS, PAYMENT_CONTROLLER_CLASS, SEND_MESSAGE_CLASS, SCHEDULED_PROCESSOR_CLASS);
        if (registry.containsBeanDefinition(SCHEDULER_PROCESSOR_BEAN)) {
            throw new LocalIsolationException("scheduler annotation processor vẫn còn");
        }
        for (String name : registry.getBeanDefinitionNames()) {
            BeanDefinition definition = registry.getBeanDefinition(name);
            if (definition.getBeanClassName() != null && forbiddenClasses.contains(definition.getBeanClassName())) {
                throw new LocalIsolationException("vẫn còn definition thật: " + simpleName(definition.getBeanClassName()));
            }
            if (SCHEDULER_PROCESSOR_METHOD.equals(definition.getFactoryMethodName())
                    && Objects.equals(SCHEDULING_CONFIG_CLASS, declaringClassOf(registry, definition))) {
                throw new LocalIsolationException("vẫn còn definition scheduler annotation processor");
            }
        }
    }

    private static String simpleName(String className) {
        int dot = className.lastIndexOf('.');
        return dot < 0 ? className : className.substring(dot + 1);
    }
}