package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.mapper.AppointmentMapperImpl;
import com.dcm.demo.mapper.InvoiceMapper;
import com.dcm.demo.mapper.LabOrderMapper;
import com.dcm.demo.mapper.LabResultMapper;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.mapper.PatientMapper;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.impl.AppointmentServiceImpl;
import com.dcm.demo.service.impl.InvoiceServiceImpl;
import com.dcm.demo.service.impl.LabOrderServiceImpl;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.EmailService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.LabOrderService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.NotificationService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.RowLocks;
import com.dcm.demo.service.pkg.PackageAdminService;
import com.dcm.demo.service.pkg.PackageAppointmentBooking;
import com.dcm.demo.service.pkg.PackageCancelCommand;
import com.dcm.demo.service.pkg.PackageReceptionCommand;
import com.dcm.demo.service.pkg.PackageSlotQuery;
import com.dcm.demo.service.pkg.PackageStore;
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
import java.time.Clock;

import static org.mockito.Mockito.mock;

/**
 * Context tối thiểu cho MySQL IT gói khám D8-PKG: KHÔNG quét ứng dụng, không auto-configuration, không nạp
 * application*.yml, không Redis/mail/PayOS/WebSocket. Đích kết nối qua {@link BookingItTarget} (127.0.0.1:13306,
 * pk_booking_it, user pk_booking_it, -Dpk.booking.it=true); JPA validate (schema phải đã áp V2 D8-PKG).
 * <p>
 * Thật: đặt lịch qua AppointmentServiceImpl (nhánh bác sĩ và nhánh gói), hủy, tiếp nhận (AppointmentReceptionService →
 * AppointmentReceptionCommand → PackageReceptionCommand), truy vấn suất, lệnh quản trị gói, PackageStore (JDBC), thu tiền
 * mặt InvoiceServiceImpl.payCash trên bản đọc khóa của RowLocks. Mock: thông báo/mail, các dịch vụ ngoài phạm vi.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackageClasses = AppointmentRepository.class,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                AppointmentRepository.class, DoctorRepository.class, PatientRepository.class, ScheduleRepository.class,
                LeaveRepository.class, RelationshipRepository.class, UserRepository.class, ExaminationServiceRepository.class,
                MedicalRecordRepository.class, InvoiceRepository.class, InvoiceDetailRepository.class,
                LabOrderRepository.class}))
@Import({AppointmentServiceImpl.class, AppointmentMapperImpl.class, DoctorAppointmentBooking.class,
        DoctorSlotPolicy.class, BookingActorResolver.class, AppointmentBookedListener.class,
        ApplicationContextProvider.class, BookingPatientAccess.class, ServiceAppointmentBooking.class,
        ServiceSlotPolicy.class, ServiceAvailabilityQuery.class, AppointmentStatusCommand.class,
        AppointmentReceptionService.class, AppointmentReceptionCommand.class,
        PackageStore.class, PackageAppointmentBooking.class, PackageCancelCommand.class, PackageReceptionCommand.class,
        PackageSlotQuery.class, PackageAdminService.class, InvoiceServiceImpl.class, RowLocks.class,
        com.dcm.demo.service.pkg.PackageCatalogQuery.class, com.dcm.demo.service.pkg.PackageViews.class})
public class PackageItConfig {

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

    @Bean
    public Clock clinicClock() {
        return Clock.system(ClockConfig.CLINIC_ZONE);
    }

    @Bean
    public DeterministicAead testOnlyDeterministicAead() throws GeneralSecurityException {
        DeterministicAeadConfig.register();
        return KeysetHandle.generateNew(KeyTemplates.get("AES256_SIV")).getPrimitive(DeterministicAead.class);
    }

    @Bean
    public PackageItFixture packageItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        return new PackageItFixture(transactionManager, jdbcTemplate);
    }

    @Bean
    public LabOrderService labOrderService(LabOrderRepository labOrderRepository, ImageLabRepository imageLabRepository) {
        return new LabOrderServiceImpl(labOrderRepository, mock(UserService.class), mock(HealthPlanService.class),
                mock(MedicalRecordService.class), mock(DoctorService.class), mock(LabOrderMapper.class),
                mock(LabResultMapper.class), mock(InvoiceService.class), mock(DepartmentService.class), mock(ParamMapper.class),
                imageLabRepository);
    }

    @Bean
    public ImageLabRepository imageLabRepository() {
        return mock(ImageLabRepository.class);
    }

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
