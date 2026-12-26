package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Notification;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.impl.AppointmentServiceImpl;
import com.dcm.demo.service.interfaces.AppointmentService;
import com.dcm.demo.service.interfaces.NotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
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
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * IT cạnh tranh đặt lịch theo bác sĩ trên MySQL thật — CHƯA CHẠY.
 * <p>
 * Chỉ chạy khi chọn trực tiếp lớp này kèm -Dpk.booking.it=true; đích kết nối bị khóa vào
 * 127.0.0.1:13306/pk_booking_it, user pk_booking_it ({@link BookingItTarget}) trước khi tạo DataSource. Context
 * chuyên biệt {@link BookingItConfig}, schema chỉ được validate.
 * <p>
 * Mọi ca chạy qua {@link ItThreadControl#runWithTeardown}: nhả holder → dừng mọi luồng (chờ/interrupt/chờ lại) →
 * chỉ dọn dữ liệu khi tất cả đã dừng. Luồng còn sống: giữ dữ liệu, ghi tag/ID, chặn các ca sau.
 */
@SpringJUnitConfig(BookingItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class DoctorBookingConcurrencyIT {
    private static final Duration ENTER_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration HOLD_WINDOW = Duration.ofMillis(1500);
    private static final Duration FIRST_WAIT = Duration.ofSeconds(AppointmentServiceImpl.BOOKING_TX_TIMEOUT_SECONDS + 30);
    private static final Duration SECOND_WAIT = Duration.ofSeconds(10);

    /*
     * Cửa sổ chấp nhận của ca timeout, đo bằng System.nanoTime từ lúc worker VÀO lockById(bác sĩ) tới lúc THẤT BẠI tại
     * đó. Thời hạn transaction (10 s) tính từ lúc mở transaction, sớm hơn mốc VÀO một chút (tra cứu người thao tác);
     * thời gian còn lại được đổi ra giây nguyên cho JDBC nên có thể hụt tới ~1 s → cận dưới 8 s. Connector/J hủy truy
     * vấn qua kết nối riêng (KILL QUERY) và lịch luồng thêm độ trễ → cận trên 12,5 s. Timeout chờ khóa của session
     * MySQL phải LỚN HƠN cận trên, nếu không ca này không phân biệt được timeout ứng dụng với timeout MySQL.
     */
    private static final Duration TIMEOUT_LOWER = Duration.ofMillis(8_000);
    private static final Duration TIMEOUT_UPPER = Duration.ofMillis(12_500);

    @Autowired
    private AppointmentService appointmentService;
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
    private BookingItProbe probe;
    @Autowired
    private BookingItFixture fixture;

    private final Map<Integer, Long> visibleAtNotification = new ConcurrentHashMap<>();
    private LocalDate date;
    private final LocalTime time = LocalTime.of(8, 0);

    @BeforeEach
    void prepare() {
        ItThreadControl.requireNoAbandoned(); // trước mọi thao tác trên trạng thái dùng chung
        reset(notificationService);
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
    }

    /** Trạng thái của một ca, để các bước dọn luôn thấy holder/worker/ID dù thân test dừng ở đâu. */
    private static final class Run {
        BookingItFixture.Ids ids;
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
                        Map<String, Integer> deleted = fixture.cleanup(run.ids);
                        assertThat(fixture.remaining(run.ids))
                                .as("còn sót dữ liệu của lượt " + run.ids.tag() + " sau cleanup " + deleted).isZero();
                    }
                });
    }

    // ---------------------------------------------------------------- các ca

    @Test
    void sameDoctorDifferentPatientsExactlyOneCommitsAndTheOtherSeesDoctorBusy() throws Throwable {
        runContended("doctor", ids -> ids.doctorA(),
                ids -> List.of(new Worker("it-w1", ids.staffUser(), ids.doctorA(), ids.patient1(), date, time),
                        new Worker("it-w2", ids.staffUser(), ids.doctorA(), ids.patient2(), date, time)),
                ErrorCode.APPOINTMENT_DOCTOR_BUSY);
    }

    @Test
    void samePatientDifferentDoctorsExactlyOneCommitsAndTheOtherSeesPatientBusy() throws Throwable {
        runContended("patient", ids -> ids.patient1(),
                ids -> List.of(new Worker("it-w1", ids.staffUser(), ids.doctorA(), ids.patient1(), date, time),
                        new Worker("it-w2", ids.staffUser(), ids.doctorB(), ids.patient1(), date, time)),
                ErrorCode.APPOINTMENT_PATIENT_BUSY);
    }

    @Test
    void lockHeldBeyondTheBookingTimeoutFailsAtTheDoctorLockWithin10sAnd409() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            // Điều kiện tiên quyết: MySQL không được tự hết thời gian chờ khóa trước cận trên của phép kiểm
            Integer sessionLockWait = jdbcTemplate.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class);
            assertThat(sessionLockWait).as("PRECONDITION: innodb_lock_wait_timeout của session (giây) phải > %s",
                    TIMEOUT_UPPER).isNotNull().isGreaterThan((int) Math.ceil(TIMEOUT_UPPER.toMillis() / 1000.0));

            run.ids = fixture.create(tag(), date);
            assertThat(fixture.startProblems(run.ids, date)).as("trạng thái ban đầu").isEmpty();
            BookingItFixture.Ids ids = run.ids;
            run.holder = Holder.start(transactionManager, () -> doctorRepository.lockById(ids.doctorA()));
            run.holder.awaitLocked();

            Worker worker = new Worker("it-w1", ids.staffUser(), ids.doctorA(), ids.patient1(), date, time);
            run.workers.add(worker);
            long startedAt = System.nanoTime();
            worker.start();
            assertThat(probe.awaitEntered("doctor", Set.of(worker.getName()), ENTER_TIMEOUT))
                    .as("worker đã vào lockById(bác sĩ)").isTrue();
            assertThat(ItThreadControl.stopAll(List.of(worker), FIRST_WAIT, SECOND_WAIT))
                    .as("worker phải kết thúc trong thời hạn").isEmpty();

            BookingItProbe.Event entered = probe.find(worker.getName(), "doctor", BookingItProbe.Phase.ENTER).orElseThrow();
            BookingItProbe.Event failed = probe.find(worker.getName(), "doctor", BookingItProbe.Phase.FAIL)
                    .orElseThrow(() -> new AssertionError("worker không thất bại tại lockById(bác sĩ); sự kiện: " + probe.events()));
            assertThat(probe.find(worker.getName(), "doctor", BookingItProbe.Phase.EXIT)).as("không lấy được khóa").isEmpty();
            assertThat(probe.find(worker.getName(), "patient", BookingItProbe.Phase.ENTER)).as("không đi tới khóa bệnh nhân").isEmpty();

            Duration waited = Duration.ofNanos(failed.nanos() - entered.nanos());
            Duration total = Duration.ofNanos(failed.nanos() - startedAt);
            BookingItProbe.Failure failure = failed.failure();
            // Chẩn đoán an toàn: chỉ tên lớp, SQLState, mã lỗi, thời gian
            System.out.printf("[booking-it] timeout: chờ khóa=%d ms, từ lúc bắt đầu=%d ms, nguồn=%s, SQLState=%s, mã=%s, chuỗi=%s%n",
                    waited.toMillis(), total.toMillis(), failure.source(), failure.sqlState(), failure.vendorCode(), failure.chain());

            assertThat(waited).as("thời gian chờ tại khóa bác sĩ").isBetween(TIMEOUT_LOWER, TIMEOUT_UPPER);
            assertThat(total).as("tổng thời gian booking").isLessThanOrEqualTo(TIMEOUT_UPPER);
            assertThat(failure.source()).as("nguồn timeout phải là ứng dụng, không phải MySQL tự hết hạn (1205)")
                    .isEqualTo(BookingItProbe.Source.APPLICATION_TIMEOUT);

            assertThat(worker.error).isInstanceOf(AppException.class);
            assertThat(((AppException) worker.error).getErrorCode()).isEqualTo(ErrorCode.APPOINTMENT_LOCK_CONFLICT);
            assertThat(fixture.committedAppointments(ids)).isZero();
            verifyNoInteractions(notificationService);
        });
    }

    // ---------------------------------------------------------------- khung chung

    private void runContended(String lockTarget, Function<BookingItFixture.Ids, Integer> heldId,
                              Function<BookingItFixture.Ids, List<Worker>> workersOf, ErrorCode expectedConflict)
            throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            run.ids = fixture.create(tag(), date);
            BookingItFixture.Ids ids = run.ids;
            assertThat(fixture.startProblems(ids, date)).as("trạng thái ban đầu").isEmpty();
            Integer held = heldId.apply(ids);
            run.holder = Holder.start(transactionManager, () -> {
                if (lockTarget.equals("doctor")) {
                    doctorRepository.lockById(held);
                } else {
                    patientRepository.lockById(held);
                }
            });
            run.holder.awaitLocked();

            List<Worker> workers = workersOf.apply(ids);
            run.workers.addAll(workers);
            assertThat(workers.stream().map(w -> w.patientId).distinct().count()
                    + workers.stream().map(w -> w.doctorId).distinct().count())
                    .as("hai worker phải khác bệnh nhân hoặc khác bác sĩ").isEqualTo(3);
            workers.forEach(Thread::start);
            Set<String> names = Set.of(workers.get(0).getName(), workers.get(1).getName());

            assertThat(probe.awaitEntered(lockTarget, names, ENTER_TIMEOUT)).as("hai worker đã vào lockById(" + lockTarget + ")").isTrue();
            assertThat(probe.anyLeftWithin(lockTarget, names, HOLD_WINDOW)).as("không worker nào vượt khóa khi holder còn giữ").isFalse();
            long releasedAt = run.holder.release();
            assertThat(ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT)).as("mọi luồng phải kết thúc").isEmpty();

            for (String name : names) {
                BookingItProbe.Event exit = probe.find(name, lockTarget, BookingItProbe.Phase.EXIT)
                        .orElseThrow(() -> new AssertionError(name + " không lấy được khóa " + lockTarget + "; sự kiện: " + probe.events()));
                assertThat(exit.nanos()).as(name + " chỉ lấy được khóa sau khi holder nhả").isGreaterThan(releasedAt);
                assertThat(exit.isolation()).as("isolation trong transaction đặt lịch").isEqualTo("READ-COMMITTED");
            }

            List<Worker> succeeded = workers.stream().filter(w -> w.response != null).toList();
            List<Worker> rejected = workers.stream().filter(w -> w.error != null).toList();
            assertThat(succeeded).as("đúng một thành công").hasSize(1);
            assertThat(rejected).as("đúng một bị từ chối").hasSize(1);
            assertThat(rejected.get(0).error).isInstanceOf(AppException.class);
            assertThat(((AppException) rejected.get(0).error).getErrorCode()).isEqualTo(expectedConflict);

            // Bản ghi đã commit trong DB (kết nối riêng), trước khi dọn
            List<Map<String, Object>> rows = fixture.committedRows(ids);
            assertThat(rows).hasSize(1);
            Worker winner = succeeded.get(0);
            assertThat(((Number) rows.get(0).get("id_dat_lich")).intValue()).isEqualTo(winner.response.getId());
            assertThat(((Number) rows.get(0).get("id_bac_si")).intValue()).isEqualTo(winner.doctorId);
            assertThat(((Number) rows.get(0).get("id_benh_nhan")).intValue()).isEqualTo(winner.patientId);
            assertThat(String.valueOf(rows.get(0).get("trang_thai"))).isEqualTo("DA_XAC_NHAN");

            // Thông báo: đúng một lần, cho lịch thắng, khi bản ghi đã nhìn thấy được (sau commit)
            verify(notificationService, times(1)).send(anyString(), eq(Notification.NotificationType.DAT_LICH), any());
            assertThat(visibleAtNotification).containsExactly(Map.entry(winner.response.getId(), 1L));

            // SQL khóa thực tế
            assertThat(BookingItSqlLog.STATEMENTS).anySatisfy(sql ->
                    assertThat(sql.toLowerCase()).contains("from bac_si").contains("for update"));
            assertThat(BookingItSqlLog.STATEMENTS).anySatisfy(sql ->
                    assertThat(sql.toLowerCase()).contains("from benh_nhan").contains("for update"));
        });
    }

    private static String tag() {
        return "b" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    // ---------------------------------------------------------------- luồng

    /** Đặt lịch thay bằng tài khoản lễ tân của fixture (SecurityContext riêng của luồng). */
    private final class Worker extends Thread {
        final int staffUserId;
        final int doctorId;
        final int patientId;
        final LocalDate date;
        final LocalTime time;
        volatile AppointmentResponse response;
        volatile Throwable error;

        Worker(String name, int staffUserId, int doctorId, int patientId, LocalDate date, LocalTime time) {
            super(name);
            this.staffUserId = staffUserId;
            this.doctorId = doctorId;
            this.patientId = patientId;
            this.date = date;
            this.time = time;
        }

        @Override
        public void run() {
            SecurityContextHolder.getContext().setAuthentication(
                    new TestingAuthenticationToken(String.valueOf(staffUserId), null, "ROLE_LE_TAN"));
            AppointmentRequest request = new AppointmentRequest();
            request.setDoctorId(doctorId);
            request.setPatientId(patientId);
            request.setDate(date);
            request.setTime(time);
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
                    releasedAt = System.nanoTime(); // ngay trước commit; khóa chỉ được nhả sau mốc này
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

        /** Cho phép holder commit; chờ tới khi đã commit hoặc hết hạn (luồng được dừng ở bước dọn chung). */
        long release() throws InterruptedException {
            release.countDown();
            join(TimeUnit.SECONDS.toMillis(30));
            return releasedAt;
        }
    }
}
