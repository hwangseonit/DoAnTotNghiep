package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.dto.response.ServiceAvailabilityResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.PatientMapper;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Notification;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.impl.AppointmentServiceImpl;
import com.dcm.demo.service.interfaces.AppointmentService;
import com.dcm.demo.service.interfaces.NotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * IT nhánh đặt lịch dịch vụ (S1) và lệnh trạng thái (S1-fix1) trên MySQL thật — CHƯA CHẠY.
 * <p>
 * Cùng hàng rào với {@link DoctorBookingConcurrencyIT}: chỉ chạy khi chọn trực tiếp lớp này kèm -Dpk.booking.it=true;
 * đích bị khóa vào 127.0.0.1:13306/pk_booking_it, user pk_booking_it ({@link BookingItTarget}) trước khi tạo DataSource;
 * context {@link BookingItConfig}, schema chỉ validate. Dữ liệu của mỗi ca gắn tag riêng, chỉ dọn theo ID của ca và
 * chỉ sau khi mọi luồng đã dừng ({@link ItThreadControl#runWithTeardown}).
 */
@SpringJUnitConfig(BookingItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class ServiceBookingConcurrencyIT {
    private static final Duration ENTER_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration HOLD_WINDOW = Duration.ofMillis(1500);
    private static final Duration FIRST_WAIT = Duration.ofSeconds(AppointmentServiceImpl.BOOKING_TX_TIMEOUT_SECONDS + 30);
    private static final Duration SECOND_WAIT = Duration.ofSeconds(10);

    @Autowired
    private AppointmentService appointmentService;
    @Autowired
    private ExaminationServiceRepository serviceRepository;
    @Autowired
    private DoctorRepository doctorRepository;
    @Autowired
    private PatientRepository patientRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private NotificationService notificationService;
    @Autowired
    private PatientMapper patientMapper;
    @Autowired
    private ServiceAvailabilityQuery availabilityQuery;
    @Autowired
    private ServiceSlotPolicy slotPolicy;
    @Autowired
    private BookingItProbe probe;
    @Autowired
    private BookingItFixture fixture;

    private final Map<Integer, Long> visibleAtNotification = new ConcurrentHashMap<>();
    private LocalDate date;

    @BeforeEach
    void prepare() {
        ItThreadControl.requireNoAbandoned();
        reset(notificationService, patientMapper);
        doAnswer(inv -> {
            Integer id = inv.getArgument(2);
            visibleAtNotification.put(id, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM dat_lich_kham WHERE id_dat_lich = ?", Long.class, id));
            return null;
        }).when(notificationService).send(anyString(), any(), any());
        visibleAtNotification.clear();
        probe.clear();
        BookingItSqlLog.STATEMENTS.clear();
        date = LocalDate.now(ClockConfig.CLINIC_ZONE).plusDays(2);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
        reset(patientMapper);
    }

    private static final class Run {
        BookingItFixture.ServiceIds ids;
        Holder holder;
        final List<Worker> workers = new ArrayList<>();
        boolean allStopped;

        List<Thread> threads() {
            List<Thread> threads = new ArrayList<>(workers);
            if (holder != null) {
                threads.add(holder);
            }
            return threads;
        }
    }

    private void withTeardown(Run run, ItThreadControl.Step body) throws Throwable {
        ItThreadControl.runWithTeardown(body,
                () -> {
                    if (run.holder != null) {
                        run.holder.release();
                    }
                },
                () -> {
                    List<Thread> alive = ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT);
                    run.allStopped = alive.isEmpty();
                    if (!run.allStopped) {
                        throw new AssertionError(ItThreadControl.markAbandoned("luồng còn sống="
                                + alive.stream().map(Thread::getName).toList() + ", dữ liệu giữ lại: " + run.ids));
                    }
                },
                () -> {
                    if (run.ids != null && run.allStopped) {
                        Map<String, Integer> deleted = fixture.cleanupService(run.ids);
                        assertThat(fixture.remainingService(run.ids))
                                .as("còn sót dữ liệu của lượt " + run.ids.tag() + " sau cleanup " + deleted).isZero();
                    }
                });
    }

    private BookingItFixture.ServiceIds start(Run run) {
        run.ids = fixture.createServiceFixture(tag(), date);
        assertThat(fixture.startServiceProblems(run.ids, date)).as("trạng thái ban đầu").isEmpty();
        return run.ids;
    }

    // ---------------------------------------------------------------- cạnh tranh

    @Test
    void sixPatientsForFiveSeatsExactlyFiveCommitAndOneSeesServiceFull() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            run.holder = Holder.start(transactionManager, () -> serviceRepository.lockById(ids.packageId()));
            run.holder.awaitLocked();
            for (int i = 0; i < 6; i++) {
                run.workers.add(serviceWorker("it-s" + i, ids.staffUser(), ids.packageId(), ids.patient(i), LocalTime.of(8, 0)));
            }
            Set<String> names = names(run.workers);
            run.workers.forEach(Thread::start);

            assertThat(probe.awaitEntered("service", names, ENTER_TIMEOUT)).as("6 worker đã vào lockById(dịch vụ)").isTrue();
            assertThat(probe.anyLeftWithin("service", names, HOLD_WINDOW)).as("không worker nào vượt khóa dịch vụ").isFalse();
            long releasedAt = run.holder.release();
            assertThat(ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT)).as("mọi luồng phải kết thúc").isEmpty();
            assertExitsAfter("service", names, releasedAt);

            List<Worker> ok = run.workers.stream().filter(w -> w.response != null).toList();
            List<Worker> rejected = run.workers.stream().filter(w -> w.error != null).toList();
            assertThat(ok).as("đúng 5 thành công").hasSize(5);
            assertThat(rejected).as("đúng 1 bị từ chối").singleElement()
                    .satisfies(w -> assertErrorCode(w.error, ErrorCode.APPOINTMENT_SERVICE_FULL));

            // Bản ghi ĐÃ COMMIT (kết nối riêng), không chỉ đếm response
            List<Map<String, Object>> rows = fixture.committedServiceRows(ids);
            assertThat(rows).hasSize(5);
            assertThat(rows).allSatisfy(r -> {
                assertThat(((Number) r.get("id_dich_vu_kham")).intValue()).isEqualTo(ids.packageId());
                assertThat(r.get("id_bac_si")).isNull();
                assertThat(String.valueOf(r.get("trang_thai"))).isEqualTo("DA_XAC_NHAN");
                assertThat(((Number) r.get("tong_tien")).intValue()).isEqualTo(150000);
            });
            assertThat(rows.stream().map(r -> ((Number) r.get("id_dat_lich")).intValue()).collect(Collectors.toSet()))
                    .isEqualTo(ok.stream().map(w -> w.response.getId()).collect(Collectors.toSet()));
            verify(notificationService, times(5)).send(anyString(), eq(Notification.NotificationType.DAT_LICH), any());
            assertThat(visibleAtNotification).hasSize(5).allSatisfy((id, visible) -> assertThat(visible).isEqualTo(1L));
            assertLockSql("dich_vu_kham");
            assertLockSql("benh_nhan");
        });
    }

    @Test
    void samePatientTwoServicesOnlyOneCommits() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            Integer patient = ids.patient(0);
            run.holder = Holder.start(transactionManager, () -> patientRepository.lockById(patient));
            run.holder.awaitLocked();
            run.workers.add(serviceWorker("it-p1", ids.staffUser(), ids.packageId(), patient, LocalTime.of(8, 0)));
            run.workers.add(serviceWorker("it-p2", ids.staffUser(), ids.otherServiceId(), patient, LocalTime.of(8, 0)));
            Set<String> names = names(run.workers);
            run.workers.forEach(Thread::start);

            assertThat(probe.awaitEntered("patient", names, ENTER_TIMEOUT)).isTrue();
            assertThat(probe.anyLeftWithin("patient", names, HOLD_WINDOW)).isFalse();
            long releasedAt = run.holder.release();
            assertThat(ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT)).isEmpty();
            assertExitsAfter("patient", names, releasedAt);

            assertThat(run.workers.stream().filter(w -> w.response != null)).hasSize(1);
            assertThat(run.workers.stream().filter(w -> w.error != null)).singleElement()
                    .satisfies(w -> assertErrorCode(w.error, ErrorCode.APPOINTMENT_PATIENT_BUSY));
            assertThat(fixture.committedServiceRows(ids)).hasSize(1);
            verify(notificationService, times(1)).send(anyString(), eq(Notification.NotificationType.DAT_LICH), any());
        });
    }

    /**
     * Thứ tự thắng được ép bằng khóa: holder giữ dịch vụ nên request dịch vụ (đã bắt đầu) chờ, request bác sĩ commit
     * trước; sau khi nhả, request dịch vụ đọc dưới khóa phải thấy lịch bác sĩ vừa commit.
     */
    @Test
    void crossBranchDoctorCommitsFirstAndTheWaitingServiceRequestSeesIt() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            Integer patient = ids.patient(0);
            run.holder = Holder.start(transactionManager, () -> serviceRepository.lockById(ids.packageId()));
            run.holder.awaitLocked();
            Worker service = serviceWorker("it-svc", ids.staffUser(), ids.packageId(), patient, LocalTime.of(8, 0));
            Worker doctor = doctorWorker("it-doc", ids.staffUser(), ids.doctor(), patient, LocalTime.of(8, 0));
            run.workers.add(service);
            run.workers.add(doctor);
            service.start();
            assertThat(probe.awaitEntered("service", Set.of(service.getName()), ENTER_TIMEOUT)).isTrue();
            doctor.start();
            assertThat(ItThreadControl.stopAll(List.of(doctor), FIRST_WAIT, SECOND_WAIT)).as("request bác sĩ xong").isEmpty();
            assertThat(doctor.response).as("bác sĩ thắng").isNotNull();
            assertThat(probe.find(service.getName(), "service", BookingItProbe.Phase.EXIT)).as("dịch vụ vẫn đang chờ").isEmpty();

            run.holder.release();
            assertThat(ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT)).isEmpty();
            assertErrorCode(service.error, ErrorCode.APPOINTMENT_PATIENT_BUSY);
            assertThat(fixture.committedServiceRows(ids)).singleElement()
                    .satisfies(r -> assertThat(((Number) r.get("id_bac_si")).intValue()).isEqualTo(ids.doctor()));
        });
    }

    @Test
    void crossBranchServiceCommitsFirstAndTheWaitingDoctorRequestSeesIt() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            Integer patient = ids.patient(0);
            run.holder = Holder.start(transactionManager, () -> doctorRepository.lockById(ids.doctor()));
            run.holder.awaitLocked();
            Worker doctor = doctorWorker("it-doc", ids.staffUser(), ids.doctor(), patient, LocalTime.of(8, 0));
            Worker service = serviceWorker("it-svc", ids.staffUser(), ids.packageId(), patient, LocalTime.of(8, 0));
            run.workers.add(doctor);
            run.workers.add(service);
            doctor.start();
            assertThat(probe.awaitEntered("doctor", Set.of(doctor.getName()), ENTER_TIMEOUT)).isTrue();
            service.start();
            assertThat(ItThreadControl.stopAll(List.of(service), FIRST_WAIT, SECOND_WAIT)).as("request dịch vụ xong").isEmpty();
            assertThat(service.response).as("dịch vụ thắng").isNotNull();
            assertThat(probe.find(doctor.getName(), "doctor", BookingItProbe.Phase.EXIT)).as("bác sĩ vẫn đang chờ").isEmpty();

            run.holder.release();
            assertThat(ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT)).isEmpty();
            assertErrorCode(doctor.error, ErrorCode.APPOINTMENT_PATIENT_BUSY);
            assertThat(fixture.committedServiceRows(ids)).singleElement()
                    .satisfies(r -> assertThat(((Number) r.get("id_dich_vu_kham")).intValue()).isEqualTo(ids.packageId()));
        });
    }

    // ---------------------------------------------------------------- quy tắc trên dữ liệu thật

    @Test
    void adjacentSlotsAcrossBranchesAreAllowed() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            Integer patient = ids.patient(1);
            asStaff(ids);
            // 07:30 (dịch vụ khác) | 08:00 (gói) | 08:30 (bác sĩ) | 09:00 (dịch vụ khác): liền kề, không giao nhau
            appointmentService.createAppointment(serviceRequest(ids.packageId(), patient, "08:00"));
            appointmentService.createAppointment(doctorRequest(ids.doctor(), patient, "08:30"));
            appointmentService.createAppointment(serviceRequest(ids.otherServiceId(), patient, "07:30"));
            appointmentService.createAppointment(serviceRequest(ids.otherServiceId(), patient, "09:00"));
            // cùng giờ với lịch đã commit ở nhánh kia thì bị từ chối
            assertThatThrownBy(() -> appointmentService.createAppointment(serviceRequest(ids.packageId(), patient, "08:30")))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_PATIENT_BUSY));
            assertThatThrownBy(() -> appointmentService.createAppointment(doctorRequest(ids.doctor(), patient, "09:00")))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_PATIENT_BUSY));
            assertThat(fixture.committedServiceRows(ids)).hasSize(4);
        });
    }

    @Test
    void nullCountsAndCancelledDoesNotWithTheRealProjectionAndLegacyEndpoint() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            LocalTime nine = LocalTime.of(9, 0);
            fixture.insertLegacyAppointment(ids, null, ids.packageId(), ids.patient(2), date, nine, null);
            fixture.insertLegacyAppointment(ids, null, ids.packageId(), ids.patient(3), date, nine, null);
            fixture.insertLegacyAppointment(ids, null, ids.packageId(), ids.patient(4), date, nine, "KHONG_DEN");
            fixture.insertLegacyAppointment(ids, null, ids.packageId(), ids.patient(5), date, nine, "HOAN_THANH");
            fixture.insertLegacyAppointment(ids, null, ids.packageId(), ids.patient(6), date, nine, "HUY");
            fixture.insertLegacyAppointment(ids, null, ids.packageId(), ids.patient(0), date, nine, "HUY");
            fixture.insertLegacyAppointment(ids, null, ids.packageId(), ids.patient(1), date.plusDays(1), nine, null); // ngày khác
            fixture.insertLegacyAppointment(ids, null, ids.otherServiceId(), ids.patient(1), date, nine, null);     // dịch vụ khác

            // Projection {LocalTime, COUNT} thật: 2 NULL + KHONG_DEN + HOAN_THANH; HUY, ngày khác, dịch vụ khác không tính
            assertThat(inTransaction(() -> slotPolicy.loadServiceCounts(ids.packageId(), date)))
                    .containsExactly(Map.entry(nine, 4L));
            assertThat(appointmentService.getInvalidServices(date, null, ids.packageId()).getInvalidTimes()).doesNotContain(nine);

            asStaff(ids);
            // bệnh nhân 1 có lịch NULL ở dịch vụ khác lúc 09:00 cùng ngày: NULL chặn trùng bệnh nhân
            assertThatThrownBy(() -> appointmentService.createAppointment(serviceRequest(ids.packageId(), ids.patient(1), "09:00")))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_PATIENT_BUSY));
            // bệnh nhân 0 chỉ có lịch HUY lúc 09:00: không chặn; đây là chỗ chiếm thứ 5
            AppointmentResponse fifth = appointmentService.createAppointment(serviceRequest(ids.packageId(), ids.patient(0), "09:00"));
            assertThat(fifth.getId()).isPositive();
            assertThatThrownBy(() -> appointmentService.createAppointment(serviceRequest(ids.packageId(), ids.patient(6), "09:00")))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_SERVICE_FULL));
            assertThat(appointmentService.getInvalidServices(date, null, ids.packageId()).getInvalidTimes()).containsExactly(nine);
            ServiceAvailabilityResponse availability = appointmentService.getServiceAvailability(ids.packageId(), date);
            assertThat(availability.getGroups().get(0).getAvailableTimes()).doesNotContain(nine).contains(LocalTime.of(8, 30));

            // Nhánh bác sĩ: lịch NULL của bác sĩ và lịch NULL của bệnh nhân đều chặn
            fixture.insertLegacyAppointment(ids, ids.doctor(), null, ids.patient(1), date, LocalTime.of(10, 30), null);
            fixture.insertLegacyAppointment(ids, null, ids.otherServiceId(), ids.patient(3), date, LocalTime.of(10, 0), null);
            assertThatThrownBy(() -> appointmentService.createAppointment(doctorRequest(ids.doctor(), ids.patient(2), "10:30")))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_DOCTOR_BUSY));
            assertThatThrownBy(() -> appointmentService.createAppointment(doctorRequest(ids.doctor(), ids.patient(3), "10:00")))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_PATIENT_BUSY));
        });
    }

    @Test
    void rollbackAfterSaveLeavesNoRowAndNoNotification() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            asStaff(ids);
            // lỗi xảy ra SAU khi save + publishEvent, vẫn trong transaction đặt lịch
            when(patientMapper.toResponse(any())).thenThrow(new IllegalStateException("it-forced-after-save"));

            assertThatThrownBy(() -> appointmentService.createAppointment(serviceRequest(ids.packageId(), ids.patient(0), "08:00")))
                    .isInstanceOf(IllegalStateException.class).hasMessage("it-forced-after-save");
            assertThat(BookingItSqlLog.STATEMENTS).anySatisfy(sql -> assertThat(sql.toLowerCase()).startsWith("insert into dat_lich_kham"));
            assertThat(fixture.committedServiceRows(ids)).isEmpty();
            verifyNoInteractions(notificationService);
        });
    }

    @Test
    void availabilityGoesThroughTheRealTransactionalProxyAndLoadsLazyComponents() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            assertThat(AopUtils.isAopProxy(availabilityQuery)).as("ServiceAvailabilityQuery là proxy giao dịch").isTrue();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("gọi từ ngoài transaction").isFalse();
            asStaff(ids);

            ServiceAvailabilityResponse pkg = appointmentService.getServiceAvailability(ids.packageId(), date);
            assertThat(pkg.getPrice()).isEqualByComparingTo("150000");
            assertThat(pkg.getGroups().get(0).getAvailableTimes()).hasSize(9);
            assertThat(pkg.getGroups().get(1).getAvailableTimes()).hasSize(7);
            // gói có thành phần ngừng hoạt động: cần đọc lazy thành phần mới từ chối được
            assertThatThrownBy(() -> appointmentService.getServiceAvailability(ids.inactivePackageId(), date))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_SERVICE_INVALID));
            assertThatThrownBy(() -> appointmentService.createAppointment(serviceRequest(ids.inactivePackageId(), ids.patient(0), "08:00")))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_SERVICE_INVALID));
            assertThat(fixture.committedServiceRows(ids)).isEmpty();
        });
    }

    // ---------------------------------------------------------------- lệnh trạng thái

    /** D8-R1: confirm không còn chuyển DA_XAC_NHAN → HOAN_THANH (RCP_409_USE_RECEPTION); không ghi, lịch giữ DA_XAC_NHAN. */
    @Test
    void repeatedStatusCommandsDoNotWriteOrNotifyAndCompletionIsRedirectedToReception() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            BookingItFixture.ServiceIds ids = start(run);
            asStaff(ids);
            AppointmentResponse booked = appointmentService.createAppointment(serviceRequest(ids.packageId(), ids.patient(0), "11:00"));
            BookingItSqlLog.STATEMENTS.clear();
            probe.clear();

            appointmentService.changeStatusAppointment(statusRequest(booked.getId(), Appointment.AppointmentStatus.DA_XAC_NHAN));
            appointmentService.changeStatusAppointment(statusRequest(booked.getId(), Appointment.AppointmentStatus.DA_XAC_NHAN));
            assertThat(updates()).as("xác nhận lại không ghi").isZero();
            assertThat(probe.events()).extracting(BookingItProbe.Event::target)
                    .containsSubsequence("service", "patient", "appointment"); // khóa theo định tuyến hệ thống

            for (int i = 0; i < 2; i++) {
                assertThatThrownBy(() -> appointmentService.changeStatusAppointment(statusRequest(booked.getId(), Appointment.AppointmentStatus.HOAN_THANH)))
                        .satisfies(e -> assertErrorCode(e, ErrorCode.RECEPTION_REQUIRED));
            }
            assertThat(updates()).as("chuyển sang HOAN_THANH qua confirm không ghi").isZero();
            assertThatThrownBy(() -> appointmentService.changeStatusAppointment(statusRequest(booked.getId(), Appointment.AppointmentStatus.HUY)))
                    .satisfies(e -> assertErrorCode(e, ErrorCode.APPOINTMENT_CHANGE_DISABLED));

            assertThat(fixture.committedServiceRows(ids)).singleElement()
                    .satisfies(r -> assertThat(String.valueOf(r.get("trang_thai"))).isEqualTo("DA_XAC_NHAN"));
            verify(notificationService, times(1)).send(anyString(), eq(Notification.NotificationType.DAT_LICH), any());
            assertLockSql("dat_lich_kham"); // lệnh vẫn khóa lịch trước khi từ chối
        });
    }

    // ---------------------------------------------------------------- tiện ích

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        return tx.execute(status -> work.get());
    }

    private long updates() {
        return BookingItSqlLog.STATEMENTS.stream().filter(sql -> sql.toLowerCase().startsWith("update dat_lich_kham")).count();
    }

    private void assertLockSql(String table) {
        assertThat(BookingItSqlLog.STATEMENTS).anySatisfy(sql ->
                assertThat(sql.toLowerCase()).contains("from " + table).contains("for update"));
    }

    private void assertExitsAfter(String target, Set<String> names, long releasedAt) {
        for (String name : names) {
            BookingItProbe.Event exit = probe.find(name, target, BookingItProbe.Phase.EXIT)
                    .orElseThrow(() -> new AssertionError(name + " không lấy được khóa " + target + "; sự kiện: " + probe.events()));
            assertThat(exit.nanos()).as(name + " chỉ lấy được khóa sau khi holder nhả").isGreaterThan(releasedAt);
            assertThat(exit.isolation()).as("isolation trong transaction đặt lịch").isEqualTo("READ-COMMITTED");
        }
    }

    private static void assertErrorCode(Throwable error, ErrorCode expected) {
        assertThat(error).isInstanceOf(AppException.class);
        assertThat(((AppException) error).getErrorCode()).isEqualTo(expected);
    }

    private static Set<String> names(List<Worker> workers) {
        return workers.stream().map(Thread::getName).collect(Collectors.toSet());
    }

    private static void asStaff(BookingItFixture.ServiceIds ids) {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken(String.valueOf(ids.staffUser()), null, "ROLE_LE_TAN"));
    }

    private AppointmentRequest serviceRequest(Integer serviceId, Integer patientId, String time) {
        AppointmentRequest request = new AppointmentRequest();
        request.setHealthPlanId(serviceId);
        request.setPatientId(patientId);
        request.setDate(date);
        request.setTime(LocalTime.parse(time));
        return request;
    }

    private AppointmentRequest doctorRequest(Integer doctorId, Integer patientId, String time) {
        AppointmentRequest request = new AppointmentRequest();
        request.setDoctorId(doctorId);
        request.setPatientId(patientId);
        request.setDate(date);
        request.setTime(LocalTime.parse(time));
        return request;
    }

    private static AppointmentRequest statusRequest(Integer id, Appointment.AppointmentStatus status) {
        AppointmentRequest request = new AppointmentRequest();
        request.setId(id);
        request.setStatus(status);
        return request;
    }

    private static String tag() {
        return "s" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    // ---------------------------------------------------------------- luồng

    private Worker serviceWorker(String name, int staff, int serviceId, int patientId, LocalTime time) {
        return new Worker(name, staff, serviceRequest(serviceId, patientId, time.toString()));
    }

    private Worker doctorWorker(String name, int staff, int doctorId, int patientId, LocalTime time) {
        return new Worker(name, staff, doctorRequest(doctorId, patientId, time.toString()));
    }

    /** Đặt lịch thay bằng tài khoản lễ tân của fixture (SecurityContext riêng của luồng). */
    private final class Worker extends Thread {
        final int staffUserId;
        final AppointmentRequest request;
        volatile AppointmentResponse response;
        volatile Throwable error;

        private Worker(String name, int staffUserId, AppointmentRequest request) {
            super(name);
            this.staffUserId = staffUserId;
            this.request = request;
        }

        @Override
        public void run() {
            SecurityContextHolder.getContext().setAuthentication(
                    new TestingAuthenticationToken(String.valueOf(staffUserId), null, "ROLE_LE_TAN"));
            try {
                response = appointmentService.createAppointment(request);
            } catch (Throwable t) {
                error = t;
            } finally {
                SecurityContextHolder.clearContext();
            }
        }
    }

    /** Giữ khóa hàng cha trong transaction riêng cho tới khi được nhả; ghi thời điểm nhả (monotonic). */
    private static final class Holder extends Thread {
        private final TransactionTemplate tx;
        private final Runnable lock;
        private final CountDownLatch locked = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private volatile long releasedAt;
        private volatile Throwable error;

        private Holder(PlatformTransactionManager transactionManager, Runnable lock) {
            super("it-holder");
            this.tx = new TransactionTemplate(transactionManager);
            this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.lock = lock;
        }

        static Holder start(PlatformTransactionManager transactionManager, Runnable lock) {
            Holder holder = new Holder(transactionManager, lock);
            holder.start();
            return holder;
        }

        @Override
        public void run() {
            try {
                tx.executeWithoutResult(status -> {
                    lock.run();
                    locked.countDown();
                    try {
                        if (!release.await(FIRST_WAIT.toSeconds() * 2, TimeUnit.SECONDS)) {
                            error = new IllegalStateException("holder hết thời gian chờ nhả");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    releasedAt = System.nanoTime();
                });
            } catch (Throwable t) {
                error = t;
            } finally {
                locked.countDown();
            }
        }

        void awaitLocked() throws InterruptedException {
            assertThat(locked.await(30, TimeUnit.SECONDS)).as("holder lấy được khóa").isTrue();
            assertThat(error).as("holder không lỗi").isNull();
        }

        long release() throws InterruptedException {
            release.countDown();
            join(TimeUnit.SECONDS.toMillis(30));
            return releasedAt;
        }
    }
}
