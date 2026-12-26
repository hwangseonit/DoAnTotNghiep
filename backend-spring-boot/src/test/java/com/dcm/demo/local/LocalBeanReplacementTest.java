package com.dcm.demo.local;

import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import com.dcm.demo.service.impl.SendMessage;
import com.google.crypto.tink.DeterministicAead;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.GenericBeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.CRYPTO_CONFIG_CLASS;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.DAEAD_BEAN;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.PAYMENT_CONTROLLER_CLASS;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.PAYOS_SERVICE_CLASS;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.PRESIGNER_BEAN;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.R2_CONFIG_CLASS;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.S3_BEAN;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.SCHEDULER_PROCESSOR_BEAN;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.SCHEDULING_CONFIG_CLASS;
import static com.dcm.demo.local.LocalIsolationRegistryPostProcessor.SEND_MESSAGE_CLASS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Context tối thiểu (ApplicationContextRunner), không DataSource/Redis/mail thật.
 * Definition "thật" được đăng ký theo TÊN CLASS và ở chế độ lazy: class R2Config, CryptoConfig,
 * SchedulingConfiguration chỉ được ConfigurationClassPostProcessor đọc metadata để sinh definition
 * factory-method thật; không có bean thật nào được khởi tạo. Mọi secret dùng trong test sinh ngẫu nhiên
 * trong bộ nhớ và không được log.
 */
class LocalBeanReplacementTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    static String randomB64(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return Base64.getEncoder().encodeToString(buffer);
    }

    /** Thuộc tính hợp lệ cho chế độ test; secret sinh ngẫu nhiên trong bộ nhớ. */
    static Map<String, Object> goodProperties() {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put(LocalConfigGuard.CONFIG_SOURCE_KEY, LocalConfigGuard.CONFIG_SOURCE_TEST);
        p.put("spring.datasource.url", "jdbc:mysql://127.0.0.1:13306/pk_local?useSSL=false");
        p.put("spring.datasource.username", "pk_local_app");
        p.put("spring.datasource.password", randomB64(24));
        p.put("spring.data.redis.host", "127.0.0.1");
        p.put("spring.data.redis.port", "16379");
        p.put("spring.data.redis.password", randomB64(24));
        p.put("spring.jpa.hibernate.ddl-auto", "none");
        p.put(LocalDaeadFactory.KEY_PROPERTY, randomB64(LocalDaeadFactory.KEY_LENGTH_BYTES));
        p.put("ID_PHONE", "pk-local-test-dummy");
        p.put("API_KEY_PHONE", "pk-local-test-dummy");
        return p;
    }

    static ApplicationContextRunner runner(Map<String, Object> properties, Consumer<BeanDefinitionRegistry> definitions) {
        return new ApplicationContextRunner()
                .withPropertyValues("spring.profiles.active=" + LocalConfigGuard.PROFILE)
                .withInitializer(ctx -> {
                    ctx.getEnvironment().setActiveProfiles(LocalConfigGuard.PROFILE);
                    ctx.getEnvironment().getPropertySources()
                            .addFirst(new MapPropertySource("pkLocalTestProperties", properties));
                    definitions.accept((BeanDefinitionRegistry) ctx);
                })
                .withBean("redisTemplate", RedisTemplate.class, () -> mock(RedisTemplate.class))
                .withUserConfiguration(LocalProfileConfig.class);
    }

    /** Đăng ký definition giống ứng dụng thật, toàn bộ lazy, theo tên class (không nạp PayosService). */
    static void registerRealLikeDefinitions(BeanDefinitionRegistry registry) {
        registry.registerBeanDefinition("payosService", lazyClass(PAYOS_SERVICE_CLASS));
        registry.registerBeanDefinition("paymentController", lazyClass(PAYMENT_CONTROLLER_CLASS));
        registry.registerBeanDefinition("sendMessage", lazyClass(SEND_MESSAGE_CLASS));
        registry.registerBeanDefinition("r2Config", lazyClass(R2_CONFIG_CLASS));
        registry.registerBeanDefinition("cryptoConfig", lazyClass(CRYPTO_CONFIG_CLASS));
        registry.registerBeanDefinition(SCHEDULING_CONFIG_CLASS, lazyClass(SCHEDULING_CONFIG_CLASS));
    }

    static AbstractBeanDefinition lazyClass(String className) {
        GenericBeanDefinition definition = new GenericBeanDefinition();
        definition.setBeanClassName(className);
        definition.setLazyInit(true);
        return definition;
    }

    static AbstractBeanDefinition lazyFactory(String factoryBeanName, String factoryMethodName) {
        GenericBeanDefinition definition = new GenericBeanDefinition();
        definition.setFactoryBeanName(factoryBeanName);
        definition.setFactoryMethodName(factoryMethodName);
        definition.setLazyInit(true);
        return definition;
    }

    static Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while (current != null && current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    @Test
    void realDefinitionsAreRemovedAndLocalBeansReplaceThem() {
        runner(goodProperties(), LocalBeanReplacementTest::registerRealLikeDefinitions).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            ConfigurableListableBeanFactory bf = ctx.getBeanFactory();

            // PayOS + PaymentController (gồm webhook inbound) cố ý không tồn tại
            assertThat(bf.containsBeanDefinition("payosService")).isFalse();
            assertThat(bf.containsBeanDefinition("paymentController")).isFalse();
            for (String name : bf.getBeanDefinitionNames()) {
                assertThat(bf.getBeanDefinition(name).getBeanClassName())
                        .isNotIn(PAYOS_SERVICE_CLASS, PAYMENT_CONTROLLER_CLASS, SEND_MESSAGE_CLASS);
            }

            // Scheduler
            assertThat(bf.containsBeanDefinition(SCHEDULER_PROCESSOR_BEAN)).isFalse();
            assertThat(ctx.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();

            // SMS
            assertThat(ctx.getBean("sendMessage")).isInstanceOf(LocalSendMessage.class);
            assertThat(ctx.getBeansOfType(SendMessage.class)).hasSize(1);

            // Mail: đúng một JavaMailSender, là bản local
            Map<String, JavaMailSender> senders = ctx.getBeansOfType(JavaMailSender.class);
            assertThat(senders).hasSize(1);
            assertThat(senders.values().iterator().next()).isInstanceOf(LocalNoopMailSender.class);

            // R2/S3 và DAEAD: đúng một bean mỗi loại
            assertThat(ctx.getBeansOfType(S3Client.class)).hasSize(1);
            assertThat(ctx.getBeansOfType(S3Presigner.class)).hasSize(1);
            assertThat(ctx.getBeansOfType(DeterministicAead.class)).hasSize(1);
        });
    }

    @Test
    void localAdaptersAreNoopOrFailClosedPerMethod() {
        runner(goodProperties(), LocalBeanReplacementTest::registerRealLikeDefinitions).run(ctx -> {
            assertThat(ctx).hasNotFailed();

            LocalSendMessage sms = ctx.getBean(LocalSendMessage.class);
            assertThatThrownBy(() -> sms.sendOtp(null)).isInstanceOf(IllegalStateException.class);
            // OTP-1: đường gửi mã đăng nhập cũng fail-closed ở local (không gọi nhà cung cấp SMS)
            assertThatThrownBy(() -> sms.sendLoginCode("0900000004", "123456")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> new com.dcm.demo.service.otp.SmsLoginOtpSender(sms).send("0900000004", "123456"))
                    .isInstanceOf(com.dcm.demo.service.otp.OtpDeliveryException.class);

            S3Client s3 = ctx.getBean(S3Client.class);
            assertThat(s3.serviceName()).isEqualTo("s3");
            assertThatThrownBy(() -> s3.putObject(
                    PutObjectRequest.builder().bucket("pk-local-test").key("k").build(),
                    RequestBody.fromString("x"))).isInstanceOf(IllegalStateException.class);
            assertThatCode(s3::close).doesNotThrowAnyException();

            S3Presigner presigner = ctx.getBean(S3Presigner.class);
            assertThatThrownBy(() -> presigner.presignPutObject((PutObjectPresignRequest) null))
                    .isInstanceOf(IllegalStateException.class);
            assertThatCode(presigner::close).doesNotThrowAnyException();

            LocalNoopMailSender mail = ctx.getBean(LocalNoopMailSender.class);
            MimeMessage message = mail.createMimeMessage();
            assertThatCode(() -> mail.send(message)).doesNotThrowAnyException();
            assertThat(mail.getSuppressedCount()).isEqualTo(1);
            assertThatThrownBy(mail::testConnection).isInstanceOf(MessagingException.class);
        });
    }

    @Test
    void missingRealDefinitionIsRejected() {
        runner(goodProperties(), registry -> {
            registerRealLikeDefinitions(registry);
            registry.removeBeanDefinition("payosService");
        }).run(ctx -> {
            assertThat(ctx).hasFailed();
            Throwable root = rootCause(ctx.getStartupFailure());
            assertThat(root).isInstanceOf(LocalIsolationException.class).hasMessageContaining("PayosService");
        });
    }

    @Test
    void duplicateRealDefinitionIsRejected() {
        runner(goodProperties(), registry -> {
            registerRealLikeDefinitions(registry);
            registry.registerBeanDefinition("payosServiceDuplicate", lazyClass(PAYOS_SERVICE_CLASS));
        }).run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(rootCause(ctx.getStartupFailure())).isInstanceOf(LocalIsolationException.class);
        });
    }

    @Test
    void factoryDefinitionFromUnexpectedClassIsRejected() {
        runner(goodProperties(), registry -> {
            registerRealLikeDefinitions(registry);
            registry.removeBeanDefinition("r2Config");
            registry.registerBeanDefinition("otherConfig", lazyClass("java.lang.Object"));
            registry.registerBeanDefinition(S3_BEAN, lazyFactory("otherConfig", "s3"));
            registry.registerBeanDefinition(PRESIGNER_BEAN, lazyFactory("otherConfig", "presigner"));
        }).run(ctx -> {
            assertThat(ctx).hasFailed();
            Throwable root = rootCause(ctx.getStartupFailure());
            assertThat(root).isInstanceOf(LocalIsolationException.class).hasMessageContaining("'" + S3_BEAN + "'");
        });
    }

    @Test
    void missingDaeadDefinitionIsRejected() {
        runner(goodProperties(), registry -> {
            registerRealLikeDefinitions(registry);
            registry.removeBeanDefinition("cryptoConfig");
        }).run(ctx -> {
            assertThat(ctx).hasFailed();
            Throwable root = rootCause(ctx.getStartupFailure());
            assertThat(root).isInstanceOf(LocalIsolationException.class).hasMessageContaining("'" + DAEAD_BEAN + "'");
        });
    }

    @Test
    void mailAutoConfigurationDefinitionIsRejected() {
        runner(goodProperties(), registry -> {
            registerRealLikeDefinitions(registry);
            registry.registerBeanDefinition("mailAutoConfigLeftover",
                    lazyClass("org.springframework.boot.autoconfigure.mail.MailProperties"));
        }).run(ctx -> {
            assertThat(ctx).hasFailed();
            Throwable root = rootCause(ctx.getStartupFailure());
            assertThat(root).isInstanceOf(LocalIsolationException.class).hasMessageContaining("mail auto-configuration");
        });
    }
}