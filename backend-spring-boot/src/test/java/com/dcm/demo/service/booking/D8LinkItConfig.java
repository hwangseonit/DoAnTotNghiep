package com.dcm.demo.service.booking;

import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.google.crypto.tink.DeterministicAead;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.daead.DeterministicAeadConfig;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.security.GeneralSecurityException;

/**
 * Context Spring tối thiểu cho IT liên kết lịch–phiếu (D8-link): KHÔNG quét ứng dụng, không auto-configuration, không
 * nạp application.yml / application-local.yml, không Redis. Dùng lại đúng hàng rào đích {@link BookingItTarget}
 * (127.0.0.1:13306/pk_booking_it, user pk_booking_it) và thuộc tính JPA validate của {@link BookingItConfig#jpaProperties()}.
 * <p>
 * Thật: MedicalRecordRepository (Spring Data JPA), Hibernate, MySQL. Không có service hay mock: IT chứng minh mapping,
 * truy vấn repository và ràng buộc cột/FK/UNIQUE do migration D8-link tạo trên pk_booking_it.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackageClasses = MedicalRecordRepository.class,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = MedicalRecordRepository.class))
@Import(ApplicationContextProvider.class)
public class D8LinkItConfig {

    @Bean
    public DataSource dataSource() {
        return BookingItTarget.dataSource(System::getProperty, System::getenv, BookingItTarget::driverManager);
    }

    @Bean
    public LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.dcm.demo.model");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(BookingItConfig.jpaProperties());
        return factory;
    }

    @Bean
    public PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Bean
    public JdbcTemplate jdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    /** Khóa DAEAD sinh mới cho mỗi lượt IT (cột mã hóa của benh_nhan); không dùng khóa local hay CryptoConfig. */
    @Bean
    public DeterministicAead testOnlyDeterministicAead() throws GeneralSecurityException {
        DeterministicAeadConfig.register();
        return KeysetHandle.generateNew(KeyTemplates.get("AES256_SIV")).getPrimitive(DeterministicAead.class);
    }

    @Bean
    public D8LinkItFixture d8LinkItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        return new D8LinkItFixture(transactionManager, jdbcTemplate);
    }
}
