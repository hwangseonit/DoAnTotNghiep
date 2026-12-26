package com.dcm.demo.service.booking;

import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.mapper.InvoiceMapper;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.service.impl.InvoiceServiceImpl;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.HealthPlanService;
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
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.security.GeneralSecurityException;
import java.util.List;

import static org.mockito.Mockito.mock;

/**
 * Context Spring tối thiểu cho IT hóa đơn tiền mặt (E4): KHÔNG quét ứng dụng, không auto-configuration, không nạp
 * application.yml / application-local.yml, không Redis/mail/PayOS/WebSocket. Dùng lại đúng hàng rào đích
 * {@link BookingItTarget} (127.0.0.1:13306/pk_booking_it, user pk_booking_it) và thuộc tính JPA validate của
 * {@link BookingItConfig#jpaProperties()}; schema không bao giờ được tạo/sửa.
 * <p>
 * Thật: {@link InvoiceServiceImpl} (qua proxy @Transactional), InvoiceRepository, InvoiceDetailRepository,
 * ExaminationServiceRepository, JPA/Hibernate, MySQL. Mock: DoctorService, InvoiceMapper, RedisTemplate (nhánh tiền mặt
 * dịch vụ thường không gọi tới) và HealthPlanService — chỉ findById được nối vào ExaminationServiceRepository thật
 * trong test; getExamFeePlan không được cấu hình (nhánh KB001 đã có unit test).
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackageClasses = InvoiceRepository.class,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                InvoiceRepository.class, InvoiceDetailRepository.class, ExaminationServiceRepository.class}))
@Import({InvoiceServiceImpl.class, ApplicationContextProvider.class})
public class CashInvoiceItConfig {

    static final List<Class<?>> REPOSITORIES = List.of(InvoiceRepository.class, InvoiceDetailRepository.class,
            ExaminationServiceRepository.class);

    static final List<Class<?>> IMPORTS = List.of(InvoiceServiceImpl.class, ApplicationContextProvider.class);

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
    public CashInvoiceItFixture cashInvoiceItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        return new CashInvoiceItFixture(transactionManager, jdbcTemplate);
    }

    // Ngoài phạm vi nhánh tiền mặt dịch vụ thường: mock, không kết nối ngoài
    @Bean
    public HealthPlanService healthPlanService() {
        return mock(HealthPlanService.class);
    }

    @Bean
    public DoctorService doctorService() {
        return mock(DoctorService.class);
    }

    @Bean
    public InvoiceMapper invoiceMapper() {
        return mock(InvoiceMapper.class);
    }

    @Bean
    @SuppressWarnings("unchecked")
    public RedisTemplate<String, Object> redisTemplate() {
        return mock(RedisTemplate.class);
    }
}
