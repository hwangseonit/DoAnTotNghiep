package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.mapper.AppointmentMapperImpl;
import com.dcm.demo.mapper.PatientMapper;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.impl.AppointmentServiceImpl;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.EmailService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.NotificationService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import com.google.crypto.tink.DeterministicAead;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.daead.DeterministicAeadConfig;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy;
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
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;

/**
 * Context Spring tối thiểu cho IT đặt lịch: KHÔNG quét ứng dụng (không @SpringBootApplication, không
 * @ComponentScan, không auto-configuration), không nạp application.yml / application-local.yml, không Redis, không
 * mail/PayOS/S3/WebSocket. Chỉ có JPA + 8 repository + các lớp đặt lịch thật (nhánh bác sĩ và nhánh dịch vụ S1);
 * dịch vụ ngoài phạm vi là mock. Sức chứa dịch vụ dùng mặc định của ServiceSlotPolicy (không có file cấu hình).
 * DataSource đi qua {@link BookingItTarget} trước khi được tạo. Schema không bao giờ được tạo/sửa (validate).
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackageClasses = AppointmentRepository.class,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                AppointmentRepository.class, DoctorRepository.class, PatientRepository.class, ScheduleRepository.class,
                LeaveRepository.class, RelationshipRepository.class, UserRepository.class,
                ExaminationServiceRepository.class}))
@Import({AppointmentServiceImpl.class, AppointmentMapperImpl.class, DoctorAppointmentBooking.class,
        DoctorSlotPolicy.class, BookingActorResolver.class, AppointmentBookedListener.class,
        ApplicationContextProvider.class, BookingPatientAccess.class, ServiceAppointmentBooking.class,
        ServiceSlotPolicy.class, ServiceAvailabilityQuery.class, AppointmentStatusCommand.class})
public class BookingItConfig {

    static final List<Class<?>> REPOSITORIES = List.of(AppointmentRepository.class, DoctorRepository.class,
            PatientRepository.class, ScheduleRepository.class, LeaveRepository.class, RelationshipRepository.class,
            UserRepository.class, ExaminationServiceRepository.class);

    static final List<Class<?>> IMPORTS = List.of(AppointmentServiceImpl.class, AppointmentMapperImpl.class,
            DoctorAppointmentBooking.class, DoctorSlotPolicy.class, BookingActorResolver.class,
            AppointmentBookedListener.class, ApplicationContextProvider.class, BookingPatientAccess.class,
            ServiceAppointmentBooking.class, ServiceSlotPolicy.class, ServiceAvailabilityQuery.class,
            AppointmentStatusCommand.class);

    /**
     * Thuộc tính JPA: chỉ validate, không tạo/sửa schema; đặt tên cột giống Spring Boot (baseline sinh từ Boot).
     * KHÔNG khai báo jakarta.persistence.schema-generation.*: Hibernate ưu tiên thuộc tính JPA, và giá trị "none"
     * ở đó sẽ vô hiệu hóa hibernate.hbm2ddl.auto=validate. User IT không có quyền DDL là hàng rào độc lập.
     */
    static Map<String, Object> jpaProperties() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("hibernate.hbm2ddl.auto", "validate");
        properties.put("hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class.getName());
        properties.put("hibernate.implicit_naming_strategy", SpringImplicitNamingStrategy.class.getName());
        properties.put("hibernate.session_factory.statement_inspector", BookingItSqlLog.class.getName());
        return properties;
    }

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
        factory.setJpaPropertyMap(jpaProperties());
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

    @Bean
    public Clock clinicClock() {
        return Clock.system(ClockConfig.CLINIC_ZONE);
    }

    /** Khóa DAEAD sinh mới cho mỗi lượt IT; không dùng khóa local. Dữ liệu mã hóa chỉ có ý nghĩa trong lượt đó. */
    @Bean
    public DeterministicAead testOnlyDeterministicAead() throws GeneralSecurityException {
        DeterministicAeadConfig.register();
        return KeysetHandle.generateNew(KeyTemplates.get("AES256_SIV")).getPrimitive(DeterministicAead.class);
    }

    @Bean
    public BookingItProbe bookingItProbe() {
        return new BookingItProbe();
    }

    @Bean
    public static BeanPostProcessor bookingItProbeWrapper(ObjectProvider<BookingItProbe> probe) {
        return BookingItProbe.wrapper(probe);
    }

    @Bean
    public BookingItFixture bookingItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        return new BookingItFixture(transactionManager, jdbcTemplate);
    }

    // Ngoài phạm vi nhánh bác sĩ: mock (không gửi mail, không ghi thông báo thật)
    @Bean
    public NotificationService notificationService() {
        return mock(NotificationService.class);
    }

    @Bean
    public DoctorService doctorService() {
        return mock(DoctorService.class);
    }

    @Bean
    public HealthPlanService healthPlanService() {
        return mock(HealthPlanService.class);
    }

    @Bean
    public PatientService patientService() {
        return mock(PatientService.class);
    }

    @Bean
    public EmailService emailService() {
        return mock(EmailService.class);
    }

    @Bean
    public PatientMapper patientMapper() {
        return mock(PatientMapper.class);
    }

    @Bean
    public UserService userService() {
        return mock(UserService.class);
    }

    // D8-PKG: nhánh gói không thuộc IT này; mock trả isOnlinePackage = false nên body chỉ dịch vụ vẫn đi nhánh dịch vụ S1
    @Bean
    public com.dcm.demo.service.pkg.PackageAppointmentBooking packageAppointmentBooking() {
        return mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class);
    }
}
