package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.config.aes.ApplicationContextProvider;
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
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.MedicineRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.PrescriptionDetailRepository;
import com.dcm.demo.repository.PrescriptionRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.repository.RoomRepository;
import com.dcm.demo.repository.UserRepository;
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
import com.dcm.demo.service.interfaces.LabProcessingService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.LabWorkflow;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import com.dcm.demo.service.medical.PatientOwnershipGuard;
import com.dcm.demo.service.medical.PrescriptionWorkflow;
import com.dcm.demo.service.medical.RowLocks;
import com.google.crypto.tink.DeterministicAead;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.daead.DeterministicAeadConfig;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * MEDICAL-WORKFLOW-IT-PREP: context Spring tối thiểu cho MySQL IT của MEDICAL-WORKFLOW-1 (qua fix3). KHÔNG quét ứng
 * dụng, không auto-configuration, không nạp application.yml, không Redis/SMS/PayOS/WebSocket/S3. DataSource đi qua
 * {@link BookingItTarget} (127.0.0.1:13306/pk_booking_it, user pk_booking_it, opt-in -Dpk.booking.it=true) TRƯỚC khi
 * được tạo; JPA chỉ validate ({@link BookingItConfig#jpaProperties()}).
 * <p>
 * THẬT: {@link MedicalRecordWorkflow}, {@link LabWorkflow}, {@link PrescriptionWorkflow}, {@link MedicalRecordAccess},
 * {@link PatientOwnershipGuard}, {@link RowLocks} (bean production, EntityManager tiêm qua constructor bởi Spring Data JPA
 * — chính là wiring cần kiểm), MedicalRecordServiceImpl, LabOrderServiceImpl, PrescriptionServiceImpl, InvoiceServiceImpl,
 * HealthPlanServiceImpl, LabResultServiceImpl, PatientServiceImpl, các mapper sinh mã, tiếp nhận D8
 * ({@link AppointmentReceptionService}/{@link AppointmentReceptionCommand}), đặt lịch dịch vụ
 * ({@link ServiceAppointmentBooking} + {@link ServiceSlotPolicy} + {@link BookingPatientAccess}), {@link BookingActorResolver},
 * 18 repository, JPA/Hibernate, transaction, MySQL.
 * <p>
 * MOCK (adapter ngoài phạm vi, liệt kê đủ): DoctorService (trả {@code DoctorRepository.findById} thật — DoctorServiceImpl
 * cần PasswordEncoder/Degree/Department… không thuộc phạm vi), DepartmentService (phòng của khoa cho chỉ định có bác sĩ
 * thực hiện — hằng số), UserService, LabProcessingService (upload ảnh/S3), SendMessage (SMS), SimpMessagingTemplate
 * (WebSocket), RedisTemplate (chỉ InvoiceServiceImpl.checkStatusPayment dùng — không gọi trong IT).
 * <p>
 * Đầu dò: {@link BookingItProbe} bọc lockById của repository bác sĩ/bệnh nhân/dịch vụ/lịch (đường booking/D8);
 * {@link MedicalWorkflowItProbe} bọc bean {@link RowLocks} (CGLIB, chỉ quan sát ENTER/EXIT/FAIL, không đổi hành vi).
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
                ImageLabRepository.class}))
@Import({MedicalRecordWorkflow.class, LabWorkflow.class, PrescriptionWorkflow.class, MedicalRecordAccess.class,
        PatientOwnershipGuard.class, RowLocks.class, BookingActorResolver.class, ApplicationContextProvider.class,
        AppointmentReceptionService.class, AppointmentReceptionCommand.class, ServiceAppointmentBooking.class,
        ServiceSlotPolicy.class, BookingPatientAccess.class, MedicalRecordServiceImpl.class, LabOrderServiceImpl.class,
        PrescriptionServiceImpl.class, InvoiceServiceImpl.class, HealthPlanServiceImpl.class, LabResultServiceImpl.class,
        PatientServiceImpl.class, MedicalMapperImpl.class, InvoiceMapperImpl.class, HealthPlanMapperImpl.class,
        LabOrderMapperImpl.class, LabResultMapperImpl.class, ParamMapperImpl.class, PatientMapperImpl.class,
        UserMapperImpl.class})
public class MedicalWorkflowItConfig {

    static final List<Class<?>> REPOSITORIES = List.of(AppointmentRepository.class, DoctorRepository.class,
            PatientRepository.class, UserRepository.class, ExaminationServiceRepository.class,
            MedicalRecordRepository.class, InvoiceRepository.class, InvoiceDetailRepository.class,
            LabOrderRepository.class, LabResultRepository.class, LabResultDetailRepository.class,
            PrescriptionRepository.class, PrescriptionDetailRepository.class, MedicineRepository.class,
            RelationshipRepository.class, RoomRepository.class, ParamRepository.class, ImageLabRepository.class);

    static final List<Class<?>> IMPORTS = List.of(MedicalRecordWorkflow.class, LabWorkflow.class,
            PrescriptionWorkflow.class, MedicalRecordAccess.class, PatientOwnershipGuard.class, RowLocks.class,
            BookingActorResolver.class, ApplicationContextProvider.class, AppointmentReceptionService.class,
            AppointmentReceptionCommand.class, ServiceAppointmentBooking.class, ServiceSlotPolicy.class,
            BookingPatientAccess.class, MedicalRecordServiceImpl.class, LabOrderServiceImpl.class,
            PrescriptionServiceImpl.class, InvoiceServiceImpl.class, HealthPlanServiceImpl.class,
            LabResultServiceImpl.class, PatientServiceImpl.class, MedicalMapperImpl.class, InvoiceMapperImpl.class,
            HealthPlanMapperImpl.class, LabOrderMapperImpl.class, LabResultMapperImpl.class, ParamMapperImpl.class,
            PatientMapperImpl.class, UserMapperImpl.class);

    /** Phòng trả về cho chỉ định có bác sĩ thực hiện (DepartmentService mock). */
    static final String DOCTOR_ROOM = "IT MW phong kham - A01";

    // D8-PKG: bộ kiểm bước gói ngoài phạm vi IT này (phiếu không có tiến trình bước)
    @Bean
    public com.dcm.demo.service.pkg.PackageStepGuard packageStepGuard() {
        return org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageStepGuard.class);
    }

    // D8-PKG: nhánh gói không thuộc IT này; mock (isPackageAppointment = false)
    @Bean
    public com.dcm.demo.service.pkg.PackageReceptionCommand packageReceptionCommand() {
        return org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageReceptionCommand.class);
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

    /** Khóa DAEAD sinh mới cho mỗi lượt IT (cột mã hóa); không dùng khóa local hay CryptoConfig. */
    @Bean
    public DeterministicAead testOnlyDeterministicAead() throws GeneralSecurityException {
        DeterministicAeadConfig.register();
        return KeysetHandle.generateNew(KeyTemplates.get("AES256_SIV")).getPrimitive(DeterministicAead.class);
    }

    // ---------------------------------------------------------------- adapter ngoài phạm vi (mock)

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
        when(service.getRoomFromDepartment(any())).thenReturn(DOCTOR_ROOM);
        return service;
    }

    @Bean
    public UserService userService() {
        return mock(UserService.class);
    }

    @Bean
    public LabProcessingService labProcessingService() {
        return mock(LabProcessingService.class);
    }

    @Bean
    public SendMessage sendMessage() {
        return mock(SendMessage.class);
    }

    /** PatientServiceImpl cần OwnerPhoneService (thêm ở backend chính 09/11); IT này không dùng đổi SĐT. Thiếu bean thì context không nạp được (đã lỗi sẵn trước D8-PKG). */
    @Bean
    public com.dcm.demo.service.account.OwnerPhoneService ownerPhoneService() {
        return mock(com.dcm.demo.service.account.OwnerPhoneService.class);
    }

    @Bean
    public SimpMessagingTemplate simpMessagingTemplate() {
        return mock(SimpMessagingTemplate.class);
    }

    @Bean
    @SuppressWarnings("unchecked")
    public RedisTemplate<String, Object> redisTemplate() {
        return mock(RedisTemplate.class);
    }

    // ---------------------------------------------------------------- fixture và đầu dò

    @Bean
    public MedicalWorkflowItFixture medicalWorkflowItFixture(PlatformTransactionManager transactionManager,
                                                             JdbcTemplate jdbcTemplate) {
        return new MedicalWorkflowItFixture(transactionManager, jdbcTemplate);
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
    public MedicalWorkflowItProbe medicalWorkflowItProbe() {
        return new MedicalWorkflowItProbe();
    }

    @Bean
    public static BeanPostProcessor medicalWorkflowItProbeWrapper(ObjectProvider<MedicalWorkflowItProbe> probe) {
        return MedicalWorkflowItProbe.wrapper(probe);
    }
}
