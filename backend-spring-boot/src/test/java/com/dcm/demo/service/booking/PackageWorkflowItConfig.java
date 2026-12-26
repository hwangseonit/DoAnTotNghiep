package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.mapper.AppointmentMapperImpl;
import com.dcm.demo.mapper.HealthPlanMapperImpl;
import com.dcm.demo.mapper.InvoiceMapperImpl;
import com.dcm.demo.mapper.LabOrderMapperImpl;
import com.dcm.demo.mapper.LabResultMapperImpl;
import com.dcm.demo.mapper.MedicalMapperImpl;
import com.dcm.demo.mapper.ParamMapperImpl;
import com.dcm.demo.mapper.PatientMapperImpl;
import com.dcm.demo.mapper.UserMapperImpl;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.LabResultDetailRepository;
import com.dcm.demo.repository.LabResultRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.MedicineRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.PrescriptionDetailRepository;
import com.dcm.demo.repository.PrescriptionRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.repository.RoomRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.impl.AppointmentServiceImpl;
import com.dcm.demo.service.impl.HealthPlanServiceImpl;
import com.dcm.demo.service.impl.InvoiceServiceImpl;
import com.dcm.demo.service.impl.LabOrderServiceImpl;
import com.dcm.demo.service.impl.LabResultServiceImpl;
import com.dcm.demo.service.impl.MedicalRecordServiceImpl;
import com.dcm.demo.service.impl.PatientServiceImpl;
import com.dcm.demo.service.impl.PrescriptionServiceImpl;
import com.dcm.demo.service.impl.SendMessage;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.EmailService;
import com.dcm.demo.service.interfaces.LabProcessingService;
import com.dcm.demo.service.interfaces.NotificationService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.LabWorkflow;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import com.dcm.demo.service.medical.PatientOwnershipGuard;
import com.dcm.demo.service.medical.PrescriptionWorkflow;
import com.dcm.demo.service.medical.RowLocks;
import com.dcm.demo.service.pkg.PackageAdminService;
import com.dcm.demo.service.pkg.PackageAppointmentBooking;
import com.dcm.demo.service.pkg.PackageCancelCommand;
import com.dcm.demo.service.pkg.PackageCatalogQuery;
import com.dcm.demo.service.pkg.PackageQueryService;
import com.dcm.demo.service.pkg.PackageReceptionCommand;
import com.dcm.demo.service.pkg.PackageSlotQuery;
import com.dcm.demo.service.pkg.PackageStepCommand;
import com.dcm.demo.service.pkg.PackageStepGuard;
import com.dcm.demo.service.pkg.PackageStore;
import com.dcm.demo.service.pkg.PackageViews;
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
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.security.GeneralSecurityException;
import java.time.Clock;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Context MySQL IT cho bước gói (S1–S3), điều chỉnh nguồn lực và Q1 qua HTTP: workflow khám/xét nghiệm THẬT
 * (MedicalRecordWorkflow, LabWorkflow, RowLocks, LabOrderServiceImpl…) + toàn bộ lớp gói + đặt lịch thật
 * (AppointmentServiceImpl). Không quét ứng dụng, không auto-config, không Redis/mail/PayOS/WebSocket thật; đích kết nối
 * qua {@link BookingItTarget} (pk_booking_it, JPA validate, cần V2 + V3 D8-PKG). Mock: adapter ngoài phạm vi (như
 * MedicalWorkflowItConfig) — trong đó LabProcessingService (tải ảnh/kết quả) là mock nên hoàn thành chỉ định trong IT được
 * đặt bằng JDBC, không đi qua luồng nhập kết quả.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackageClasses = AppointmentRepository.class,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                AppointmentRepository.class, DoctorRepository.class, PatientRepository.class, UserRepository.class,
                ExaminationServiceRepository.class, MedicalRecordRepository.class, InvoiceRepository.class,
                InvoiceDetailRepository.class, LabOrderRepository.class, LabResultRepository.class,
                LabResultDetailRepository.class, PrescriptionRepository.class, PrescriptionDetailRepository.class,
                MedicineRepository.class, RelationshipRepository.class, RoomRepository.class, ParamRepository.class,
                ImageLabRepository.class, ScheduleRepository.class, LeaveRepository.class}))
@Import({MedicalRecordWorkflow.class, LabWorkflow.class, PrescriptionWorkflow.class, MedicalRecordAccess.class,
        PatientOwnershipGuard.class, RowLocks.class, BookingActorResolver.class, ApplicationContextProvider.class,
        AppointmentReceptionService.class, AppointmentReceptionCommand.class, ServiceAppointmentBooking.class,
        ServiceSlotPolicy.class, BookingPatientAccess.class, MedicalRecordServiceImpl.class, LabOrderServiceImpl.class,
        PrescriptionServiceImpl.class, InvoiceServiceImpl.class, HealthPlanServiceImpl.class, LabResultServiceImpl.class,
        PatientServiceImpl.class, MedicalMapperImpl.class, InvoiceMapperImpl.class, HealthPlanMapperImpl.class,
        LabOrderMapperImpl.class, LabResultMapperImpl.class, ParamMapperImpl.class, PatientMapperImpl.class,
        UserMapperImpl.class,
        AppointmentServiceImpl.class, AppointmentMapperImpl.class, DoctorAppointmentBooking.class, DoctorSlotPolicy.class,
        AppointmentBookedListener.class, ServiceAvailabilityQuery.class, AppointmentStatusCommand.class,
        PackageStore.class, PackageAppointmentBooking.class, PackageCancelCommand.class, PackageReceptionCommand.class,
        PackageSlotQuery.class, PackageAdminService.class, PackageCatalogQuery.class, PackageViews.class,
        PackageQueryService.class, PackageStepCommand.class, PackageStepGuard.class,
        com.dcm.demo.service.pkg.PackageRecordAccess.class, com.dcm.demo.service.pkg.PackageStepAccess.class, com.dcm.demo.service.pkg.PackageStepEvents.class,
        com.dcm.demo.service.pkg.PackageLabSummaryQuery.class,
        com.dcm.demo.service.pkg.PackageComponents.class, com.dcm.demo.service.pkg.PackageDirectReception.class, SpecialtyServices.class, SpecialtyReceptionCommand.class})
public class PackageWorkflowItConfig {

    @Bean
    public DataSource dataSource() {
        // -Dpk.d8pkg.trial.seed=true: nạp DỮ LIỆU THỬ vào DB cô lập pk_d8pkg_trial (hàng rào riêng TrialTarget); mặc định: pk_booking_it
        if (Boolean.getBoolean("pk.d8pkg.trial.seed")) {
            return TrialTarget.dataSource(System::getProperty, System::getenv);
        }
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
    public DeterministicAead testOnlyDeterministicAead() throws Exception {
        if (Boolean.getBoolean("pk.it.realCrypto")) {
            // dữ liệu thử cho backend thật (profile local): mã hóa trường bằng đúng khóa AES-SIV của backend thử để nó giải mã được
            return com.dcm.demo.local.LocalDaeadFactory.fromBase64(System.getenv("PK_D8PKG_TRIAL_DAEAD_KEY_B64"));
        }
        DeterministicAeadConfig.register();
        return KeysetHandle.generateNew(KeyTemplates.get("AES256_SIV")).getPrimitive(DeterministicAead.class);
    }

    @Bean
    public PackageItFixture packageItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        return new PackageItFixture(transactionManager, jdbcTemplate);
    }

    @Bean
    public DoctorService doctorService(DoctorRepository doctorRepository) {
        DoctorService service = mock(DoctorService.class);
        when(service.findById(anyInt())).thenAnswer(inv -> doctorRepository.findById(inv.getArgument(0))
                .orElseThrow(() -> new IllegalStateException("IT: không có bác sĩ")));
        return service;
    }

    @Bean
    public DepartmentService departmentService() {
        DepartmentService service = mock(DepartmentService.class);
        when(service.getRoomFromDepartment(any())).thenReturn("IT PKG phong - A01");
        return service;
    }

    @Bean
    public UserService userService() {
        return mock(UserService.class);
    }

    @Bean
    public LabProcessingService labProcessingService(com.dcm.demo.service.interfaces.LabOrderService labOrderService,
                                                     com.dcm.demo.service.interfaces.LabResultService labResultService) {
        // -Dpk.it.realLab=true: nghiệp vụ nhập kết quả THẬT (LabProcessingServiceImpl); mặc định giữ mock như các lớp S1–S3/Q1
        return Boolean.getBoolean("pk.it.realLab")
                ? new com.dcm.demo.service.impl.LabProcessingServiceImpl(labOrderService, labResultService)
                : mock(LabProcessingService.class);
    }

    @Bean
    public SendMessage sendMessage() {
        return mock(SendMessage.class);
    }

    @Bean
    public SimpMessagingTemplate simpMessagingTemplate() {
        return mock(SimpMessagingTemplate.class);
    }

    @Bean
    public NotificationService notificationService() {
        return mock(NotificationService.class);
    }

    @Bean
    public EmailService emailService() {
        return mock(EmailService.class);
    }

    @Bean
    @SuppressWarnings("unchecked")
    public RedisTemplate<String, Object> redisTemplate() {
        return mock(RedisTemplate.class);
    }
}
