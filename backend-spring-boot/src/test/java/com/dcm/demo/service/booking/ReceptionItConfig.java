package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.mapper.LabOrderMapper;
import com.dcm.demo.mapper.LabResultMapper;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.impl.LabOrderServiceImpl;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.LabOrderService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.UserService;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.security.GeneralSecurityException;
import java.time.Clock;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Context Spring tối thiểu cho IT tiếp nhận D8-R1: KHÔNG quét ứng dụng, không auto-configuration, không nạp
 * application.yml / application-local.yml, không Redis/mail/PayOS/WebSocket. Dùng lại hàng rào đích
 * {@link BookingItTarget} (127.0.0.1:13306/pk_booking_it, user pk_booking_it) và thuộc tính JPA validate của
 * {@link BookingItConfig#jpaProperties()}; schema không bao giờ được tạo/sửa (cần V1 D8-link đã áp).
 * <p>
 * Thật: {@link AppointmentReceptionService} → {@link AppointmentReceptionCommand} (ranh giới BookingTransactions),
 * {@link BookingActorResolver}, LabOrderServiceImpl (createLabOrderFromHealthPlan), 9 repository, JPA/Hibernate, MySQL.
 * Mock: HealthPlanService (getExamFeePlan trả KB001 đọc từ ExaminationServiceRepository thật), DepartmentService (phòng
 * khoa; ca lỗi giữa chừng cho nó ném lỗi), các phụ thuộc không dùng tới của LabOrderServiceImpl.
 * <p>
 * Giới hạn bằng chứng: resolver KB001 (HealthPlanServiceImpl.getExamFeePlan và kiểm hợp lệ) và DepartmentServiceImpl
 * thật KHÔNG chạy trong IT này — chúng là mock nối repository/hằng số; lỗi phòng trong ca rollback là lỗi giả lập, không
 * chứng minh mã lỗi production (DepartmentServiceImpl hiện ném RuntimeException). {@link BookingItProbe} bọc repository
 * có lockById để chứng minh tranh khóa thật.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackageClasses = AppointmentRepository.class,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                AppointmentRepository.class, DoctorRepository.class, PatientRepository.class, UserRepository.class,
                ExaminationServiceRepository.class, MedicalRecordRepository.class, InvoiceRepository.class,
                InvoiceDetailRepository.class, LabOrderRepository.class}))
@Import({AppointmentReceptionService.class, AppointmentReceptionCommand.class, BookingActorResolver.class,
        ApplicationContextProvider.class})
public class ReceptionItConfig {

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

    /** KB001 theo mã từ DB thật (fixture tạo nếu schema chưa có); quy tắc hợp lệ của KB001 đã có unit test riêng. */
    @Bean
    public HealthPlanService healthPlanService(ExaminationServiceRepository planRepository) {
        HealthPlanService service = mock(HealthPlanService.class);
        when(service.getExamFeePlan()).thenAnswer(inv -> planRepository.findAllByCode(HealthPlan.EXAM_FEE_CODE).stream()
                .filter(HealthPlan::isExamFee).findFirst()
                .orElseThrow(() -> new IllegalStateException("thiếu KB001 trong pk_booking_it")));
        return service;
    }

    @Bean
    public DepartmentService departmentService() {
        DepartmentService service = mock(DepartmentService.class);
        when(service.getRoomFromDepartment(any())).thenReturn("IT phong kham - A01");
        return service;
    }

    @Bean
    public LabOrderService labOrderService(LabOrderRepository labOrderRepository, HealthPlanService healthPlanService,
                                           DepartmentService departmentService, ImageLabRepository imageLabRepository) {
        return new LabOrderServiceImpl(labOrderRepository, mock(UserService.class), healthPlanService,
                mock(MedicalRecordService.class), mock(DoctorService.class), mock(LabOrderMapper.class),
                mock(LabResultMapper.class), mock(InvoiceService.class), departmentService, mock(ParamMapper.class),
                imageLabRepository);
    }

    // D8-PKG: tiếp nhận nhánh gói không thuộc IT này; mock trả isPackageAppointment = false (giữ RCP_409_SERVICE_UNSUPPORTED)
    @Bean
    public com.dcm.demo.service.pkg.PackageReceptionCommand packageReceptionCommand() {
        return mock(com.dcm.demo.service.pkg.PackageReceptionCommand.class);
    }

    @Bean
    public ImageLabRepository imageLabRepository() {
        return mock(ImageLabRepository.class);
    }

    @Bean
    public ReceptionItFixture receptionItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        return new ReceptionItFixture(transactionManager, jdbcTemplate);
    }

    /** Đầu dò khóa dùng chung của harness booking: ghi ENTER/EXIT/FAIL của lockById (bác sĩ, bệnh nhân, dịch vụ, lịch). */
    @Bean
    public BookingItProbe bookingItProbe() {
        return new BookingItProbe();
    }

    @Bean
    public static BeanPostProcessor bookingItProbeWrapper(ObjectProvider<BookingItProbe> probe) {
        return BookingItProbe.wrapper(probe);
    }
}
