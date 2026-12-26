package com.dcm.demo.local;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Điểm đăng ký DUY NHẤT của lớp cô lập pk-local.
 *
 * <p>Chỉ hoạt động khi profile {@code local} được bật. Các class khác trong package
 * {@code com.dcm.demo.local} không mang annotation stereotype nên không tự đăng ký.
 *
 * <p>Thứ tự lifecycle dự kiến (theo tài liệu Spring Framework, CHƯA XÁC MINH bằng chạy):
 * ConfigurationClassPostProcessor (PriorityOrdered) đăng ký mọi bean definition, kể cả
 * {@link LocalIsolationRegistryPostProcessor} từ static {@code @Bean} dưới đây; sau đó Spring gọi các
 * BeanDefinitionRegistryPostProcessor còn lại; chỉ sau giai đoạn BeanFactoryPostProcessor mới tới
 * BeanPostProcessor và các singleton (DataSource, Redis, mail, client ngoài).
 */
@Configuration(proxyBeanMethods = false)
@Profile("local")
public class LocalProfileConfig {

    /** static để được tạo trong giai đoạn post-processor mà không cần khởi tạo class cấu hình này. */
    @Bean
    public static LocalIsolationRegistryPostProcessor localIsolationRegistryPostProcessor(Environment environment) {
        return new LocalIsolationRegistryPostProcessor(environment);
    }

    /**
     * Thay cho {@code JavaMailSender} mà EmailServiceImpl inject qua constructor.
     * Mail auto-configuration phải bị exclude trong cấu hình local/test; guard từ chối nếu vẫn còn definition của nó.
     */
    @Bean
    public LocalNoopMailSender mailSender() {
        return new LocalNoopMailSender();
    }

    /**
     * Seeder dữ liệu thử: chỉ đăng ký khi {@code pk.local.seed=true} được truyền rõ ràng; thiếu cờ thì không có bean.
     * Dùng đúng bean {@code passwordEncoder} mà AuthServiceImpl dùng khi đăng nhập (SecurityConfig còn bean trùng kiểu
     * {@code encoder}). Transaction REQUIRES_NEW để commit của seed không phụ thuộc transaction bên ngoài.
     */
    @Bean
    @ConditionalOnProperty(name = LocalSeedRunner.SEED_FLAG, havingValue = "true", matchIfMissing = false)
    public LocalSeedRunner localSeedRunner(Environment environment,
                                           PlatformTransactionManager transactionManager,
                                           EntityManagerFactory entityManagerFactory,
                                           @Qualifier("passwordEncoder") PasswordEncoder passwordEncoder) {
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new LocalSeedRunner(environment, transactions,
                new LocalSeedRunner.JpaSeedStore(entityManagerFactory), passwordEncoder);
    }

    /**
     * MW-CLINIC-CATALOG-1: gói danh mục tối thiểu một ca khám (chỉ INSERT, độc lập {@link LocalSeedRunner}); bean chỉ đăng
     * ký khi {@code pk.local.seed.clinic-catalog=true} được truyền rõ ràng. Cùng cơ chế transaction/encoder với seeder gốc.
     */
    @Bean
    @ConditionalOnProperty(name = LocalClinicCatalogSeeder.FLAG, havingValue = "true", matchIfMissing = false)
    public LocalClinicCatalogSeeder localClinicCatalogSeeder(Environment environment,
                                                             PlatformTransactionManager transactionManager,
                                                             EntityManagerFactory entityManagerFactory,
                                                             @Qualifier("passwordEncoder") PasswordEncoder passwordEncoder) {
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new LocalClinicCatalogSeeder(environment, transactions,
                new LocalSeedRunner.JpaSeedStore(entityManagerFactory), passwordEncoder);
    }
}