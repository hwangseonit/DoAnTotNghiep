package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.service.interfaces.DepartmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * IT tiếp nhận lịch hẹn theo bác sĩ D8-R1 trên MySQL thật — CHUẨN BỊ, CHƯA CHẠY. Cần schema pk_booking_it đã có V1
 * D8-link (cột phieu_kham_benh.id_dat_lich).
 * <p>
 * Chỉ chạy khi chọn trực tiếp lớp này kèm -Dpk.booking.it=true; đích bị khóa vào 127.0.0.1:13306/pk_booking_it, user
 * pk_booking_it ({@link BookingItTarget}) trước khi tạo DataSource; context {@link ReceptionItConfig}, schema chỉ
 * validate. Mỗi lần tiếp nhận commit/rollback thật trong ranh giới BookingTransactions; mọi kiểm tra đọc lại bằng JDBC
 * độc lập.
 * <p>
 * Dọn theo mẫu harness booking ({@link DoctorBookingConcurrencyIT}): nhả holder → dừng mọi luồng (chờ/interrupt/chờ lại)
 * → CHỈ dọn dữ liệu khi tất cả đã dừng. Còn luồng sống: giữ dữ liệu, ghi tag/ID qua {@link ItThreadControl#markAbandoned},
 * các ca sau dừng ngay ở {@link ItThreadControl#requireNoAbandoned} trước khi tạo dữ liệu.
 * <p>
 * Giới hạn: resolver KB001 và DepartmentService là mock nối repository/hằng số (xem {@link ReceptionItConfig}); lỗi phòng
 * trong ca rollback là lỗi giả lập, không chứng minh mã lỗi production.
 */
@SpringJUnitConfig(ReceptionItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class ReceptionMysqlIT {
    private static final BigDecimal S = new BigDecimal("120000");
    private static final String ROOM = "IT phong kham - A01";
    private static final Duration ENTER_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration HOLD_WINDOW = Duration.ofMillis(1500);
    private static final Duration FIRST_WAIT = Duration.ofSeconds(BookingTransactions.TIMEOUT_SECONDS + 30);
    private static final Duration SECOND_WAIT = Duration.ofSeconds(10);

    @Autowired
    private AppointmentReceptionService receptionService;
    @Autowired
    private ReceptionItFixture fixture;
    @Autowired
    private DepartmentService departmentService;
    @Autowired
    private DoctorRepository doctorRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private BookingItProbe probe;

    @BeforeEach
    void prepare() {
        ItThreadControl.requireNoAbandoned(); // trước mọi thao tác trên trạng thái dùng chung
        reset(departmentService);
        when(departmentService.getRoomFromDepartment(any())).thenReturn(ROOM);
        probe.clear();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    /** Trạng thái của một ca, để các bước dọn luôn thấy holder/worker/ID dù thân test dừng ở đâu. */
    static final class Run {
        ReceptionItFixture.Ids ids;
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
        runWithTeardown(run, body, threads -> ItThreadControl.stopAll(threads, FIRST_WAIT, SECOND_WAIT), () -> {
            Map<String, Integer> deleted = fixture.cleanup(run.ids);
            assertThat(fixture.remaining(run.ids))
                    .as("còn sót dữ liệu của lượt " + run.ids.tag() + " sau cleanup " + deleted).isZero();
        });
    }

    /** Bước dừng luồng; trả các luồng VẪN còn sống. Thực tế là {@link ItThreadControl#stopAll}. */
    @FunctionalInterface
    interface StopStep {
        List<Thread> stop(List<Thread> threads) throws InterruptedException;
    }

    /**
     * Teardown của IT tiếp nhận (dùng {@link ItThreadControl#runWithTeardown}, không đổi hành vi chung): nhả holder →
     * dừng luồng → chỉ dọn DB khi đã XÁC NHẬN mọi luồng dừng. Mọi trường hợp chưa xác nhận được — còn luồng sống HOẶC
     * chính bước dừng ném lỗi (vd. InterruptedException từ join) — đều markAbandoned (chặn ca sau ở requireNoAbandoned),
     * giữ allStopped=false, không dọn, và ném lại lỗi gốc nguyên vẹn (InterruptedException được truyền ra, không nuốt).
     * Lỗi khi ghi đánh dấu chỉ được thêm làm suppressed của lỗi gốc.
     */
    static void runWithTeardown(Run run, ItThreadControl.Step body, StopStep stopStep, ItThreadControl.Step cleanup)
            throws Throwable {
        ItThreadControl.runWithTeardown(body,
                () -> {
                    if (run.holder != null) {
                        run.holder.release();
                    }
                },
                () -> {
                    run.allStopped = false;
                    List<Thread> alive;
                    try {
                        alive = stopStep.stop(run.threads());
                    } catch (Throwable stopFailure) {
                        try {
                            ItThreadControl.markAbandoned("bước dừng luồng lỗi (" + stopFailure.getClass().getSimpleName()
                                    + "), luồng chưa xác nhận dừng=" + run.threads().stream().map(Thread::getName).toList()
                                    + ", dữ liệu giữ lại: " + run.ids);
                        } catch (Throwable markFailure) {
                            stopFailure.addSuppressed(markFailure);
                        }
                        throw stopFailure;
                    }
                    run.allStopped = alive.isEmpty();
                    if (!run.allStopped) {
                        throw new AssertionError(ItThreadControl.markAbandoned("luồng còn sống="
                                + alive.stream().map(Thread::getName).toList() + ", dữ liệu giữ lại: " + run.ids));
                    }
                },
                () -> {
                    if (run.ids != null && run.allStopped) {
                        cleanup.run();
                    }
                });
    }

    private ReceptionItFixture.Ids start(Run run, BigDecimal... amounts) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("không có transaction bao ngoài test").isFalse();
        run.ids = fixture.create(tag(), LocalDate.now(ClockConfig.CLINIC_ZONE), amounts);
        assertThat(fixture.startProblems(run.ids)).as("trạng thái ban đầu").isEmpty();
        return run.ids;
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static void actAsStaff(ReceptionItFixture.Ids ids) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(String.valueOf(ids.staffId()), null,
                "ROLE_LE_TAN"));
    }

    private static ReceptionRequest confirmed(boolean collected) {
        ReceptionRequest request = new ReceptionRequest();
        request.setPaymentCollected(collected);
        request.setSymptoms("IT RCP le tan ghi");
        return request;
    }

    private static BigDecimal decimal(Object value) {
        return new BigDecimal(String.valueOf(value));
    }

    private static Integer integer(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    // ---------------------------------------------------------------- commit

    @Test
    void receptionCommitsLinkedRecordInvoiceLineLabOrderAndStatusTogether() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            ReceptionItFixture.Ids ids = start(run, S);
            Integer appointment = ids.appointment(0);
            actAsStaff(ids);

            ReceptionResponse result = receptionService.receive(appointment, confirmed(true));

            assertThat(result.getOutcome()).isEqualTo(ReceptionResponse.Outcome.CREATED);
            assertThat(fixture.appointmentStatus(appointment)).isEqualTo("HOAN_THANH");
            List<Map<String, Object>> records = fixture.recordsLinkedTo(appointment);
            assertThat(records).hasSize(1);
            Map<String, Object> record = records.get(0);
            assertThat(integer(record.get("id_phieu_kham"))).isEqualTo(result.getMedicalRecordId());
            assertThat(record.get("ma_phieu_kham")).isEqualTo("PKL" + appointment);
            assertThat(integer(record.get("id_benh_nhan"))).isEqualTo(ids.patientId());
            assertThat(integer(record.get("id_bac_si"))).isEqualTo(ids.doctorId());
            assertThat(integer(record.get("id_goi_kham"))).isEqualTo(ids.examFeeId());
            assertThat(decimal(record.get("phi_kham"))).isEqualByComparingTo(S);
            assertThat(decimal(record.get("tong_chi_phi"))).isEqualByComparingTo(S);

            List<Map<String, Object>> invoices = fixture.invoicesOf(result.getMedicalRecordId());
            assertThat(invoices).hasSize(1);
            Map<String, Object> invoice = invoices.get(0);
            assertThat(invoice.get("ma_hoa_don")).isEqualTo("HDL" + appointment);
            assertThat(integer(invoice.get("id_benh_nhan"))).isEqualTo(ids.patientId());
            assertThat(decimal(invoice.get("tong_tien"))).isEqualByComparingTo(S);
            assertThat(decimal(invoice.get("so_tien_thanh_toan"))).isEqualByComparingTo(S);
            assertThat(invoice.get("trang_thai")).isEqualTo("DA_THANH_TOAN");
            assertThat(invoice.get("phuong_thuc")).isEqualTo("TIEN_MAT");
            assertThat(integer(invoice.get("nguoi_thu_tien"))).isEqualTo(ids.staffId());

            List<Map<String, Object>> lines = fixture.detailsOf(integer(invoice.get("id_hoa_don")));
            assertThat(lines).hasSize(1);
            assertThat(integer(lines.get(0).get("id_dich_vu"))).isEqualTo(ids.examFeeId());
            assertThat(decimal(lines.get(0).get("phi_dich_vu"))).isEqualByComparingTo(S);
            assertThat(decimal(lines.get(0).get("so_tien_thanh_toan"))).isEqualByComparingTo(S);
            assertThat(lines.get(0).get("trang_thai")).isEqualTo("DA_THANH_TOAN");

            List<Map<String, Object>> labOrders = fixture.labOrdersOf(result.getMedicalRecordId());
            assertThat(labOrders).hasSize(1);
            assertThat(integer(labOrders.get(0).get("id_dich_vu"))).isEqualTo(ids.examFeeId());
            assertThat(decimal(labOrders.get(0).get("gia"))).isEqualByComparingTo(S);
            assertThat(integer(labOrders.get(0).get("id_bac_si_thuc_hien"))).isEqualTo(ids.doctorId());

            // đường đọc sau commit nhận ra kết quả hợp lệ theo bất biến khoản phí ban đầu
            assertThat(receptionService.find(appointment).getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
        });
    }

    @Test
    void zeroPriceIsReceivedWithoutConfirmationAndWithoutCashPayment() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            ReceptionItFixture.Ids ids = start(run, BigDecimal.ZERO);
            actAsStaff(ids);

            ReceptionResponse result = receptionService.receive(ids.appointment(0), confirmed(false));

            Map<String, Object> invoice = fixture.invoicesOf(result.getMedicalRecordId()).get(0);
            assertThat(decimal(invoice.get("tong_tien"))).isEqualByComparingTo("0");
            assertThat(decimal(invoice.get("so_tien_thanh_toan"))).isEqualByComparingTo("0");
            assertThat(invoice.get("phuong_thuc")).isNull();
            assertThat(invoice.get("nguoi_thu_tien")).isNull();
            assertThat(fixture.detailsOf(integer(invoice.get("id_hoa_don"))).get(0).get("phuong_thuc_thanh_toan")).isNull();
            assertThat(result.getPaymentLabel()).isEqualTo("Không cần thu");
            assertThat(receptionService.find(ids.appointment(0)).getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
        });
    }

    // ---------------------------------------------------------------- rollback

    @Test
    void failureAfterTheFirstWritesRollsEverythingBack() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            ReceptionItFixture.Ids ids = start(run, S);
            actAsStaff(ids);
            // lỗi GIẢ LẬP khi lấy phòng khoa cho chỉ định KB001: xảy ra SAU khi phiếu/hóa đơn/dòng phí đã ghi trong
            // transaction (không phải mã lỗi production; @BeforeEach đặt lại stub cho ca sau)
            IllegalStateException simulated = new IllegalStateException("IT: loi gia lap khi lay phong khoa");
            when(departmentService.getRoomFromDepartment(any())).thenThrow(simulated);

            Throwable error = catchThrowable(() -> receptionService.receive(ids.appointment(0), confirmed(true)));

            assertThat(error).isSameAs(simulated);
            assertThat(fixture.writes(ids)).as("không còn phiếu/hóa đơn/dòng phí/chỉ định").allSatisfy((table, n) -> assertThat(n).isZero());
            assertThat(fixture.appointmentStatus(ids.appointment(0))).isEqualTo("DA_XAC_NHAN");
        });
    }

    @Test
    void missingPaymentConfirmationWritesNothing() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            ReceptionItFixture.Ids ids = start(run, S);
            actAsStaff(ids);

            Throwable error = catchThrowable(() -> receptionService.receive(ids.appointment(0), confirmed(false)));

            assertThat(error).isInstanceOf(AppException.class);
            assertThat(((AppException) error).getErrorCode()).isEqualTo(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED);
            assertThat(fixture.writes(ids)).allSatisfy((table, n) -> assertThat(n).isZero());
            assertThat(fixture.appointmentStatus(ids.appointment(0))).isEqualTo("DA_XAC_NHAN");
        });
    }

    // ---------------------------------------------------------------- gửi lặp và tranh khóa

    @Test
    void repeatedSubmissionReturnsTheStoredResultAndWritesNothingMore() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            ReceptionItFixture.Ids ids = start(run, S);
            actAsStaff(ids);
            ReceptionResponse first = receptionService.receive(ids.appointment(0), confirmed(true));
            Map<String, Long> afterFirst = fixture.writes(ids);

            ReceptionResponse again = receptionService.receive(ids.appointment(0), confirmed(false));

            assertThat(again.getOutcome()).isEqualTo(ReceptionResponse.Outcome.EXISTING);
            assertThat(again.getMedicalRecordId()).isEqualTo(first.getMedicalRecordId());
            assertThat(again.getInvoiceId()).isEqualTo(first.getInvoiceId());
            assertThat(fixture.writes(ids)).isEqualTo(afterFirst);
            assertThat(receptionService.find(ids.appointment(0)).getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
        });
    }

    /**
     * Tranh khóa THẬT: holder giữ khóa hàng bác sĩ trong transaction riêng; hai worker cùng tiếp nhận một lịch phải VÀO
     * lockById(bác sĩ) và KHÔNG vượt qua trong cửa sổ giữ khóa (đầu dò harness), rồi mới nhả. Không ép worker nào thắng:
     * đúng một CREATED, worker còn lại (chờ khóa của worker thắng tới khi nó commit) nhận EXISTING cùng phiếu/hóa đơn;
     * DB có đúng một phiếu/hóa đơn/dòng phí/chỉ định và số đã thu = S (không thu lặp).
     */
    @Test
    void concurrentReceptionOfTheSameAppointmentContendsOnTheLockAndCreatesExactlyOneResult() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            ReceptionItFixture.Ids ids = start(run, S);
            Integer appointment = ids.appointment(0);
            run.holder = Holder.start(transactionManager, () -> doctorRepository.lockById(ids.doctorId()));
            run.holder.awaitLocked();

            List<Worker> workers = List.of(new Worker("it-rcp-w1", ids.staffId(), appointment),
                    new Worker("it-rcp-w2", ids.staffId(), appointment));
            run.workers.addAll(workers);
            workers.forEach(Thread::start);
            Set<String> names = Set.of(workers.get(0).getName(), workers.get(1).getName());

            assertThat(probe.awaitEntered("doctor", names, ENTER_TIMEOUT)).as("hai worker đã vào lockById(bác sĩ)").isTrue();
            assertThat(probe.anyLeftWithin("doctor", names, HOLD_WINDOW)).as("không worker nào vượt khóa khi holder còn giữ").isFalse();
            assertThat(fixture.writes(ids)).as("chưa có ghi khi khóa còn bị giữ").allSatisfy((table, n) -> assertThat(n).isZero());
            long releasedAt = run.holder.release();
            List<Thread> alive = ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT);
            assertThat(alive).as("mọi luồng phải kết thúc").isEmpty();

            for (String name : names) {
                BookingItProbe.Event exit = probe.find(name, "doctor", BookingItProbe.Phase.EXIT)
                        .orElseThrow(() -> new AssertionError(name + " không lấy được khóa bác sĩ; sự kiện: " + probe.events()));
                assertThat(exit.nanos()).as(name + " chỉ lấy được khóa sau khi holder nhả").isGreaterThan(releasedAt);
                assertThat(exit.isolation()).as("isolation trong transaction tiếp nhận").isEqualTo("READ-COMMITTED");
            }
            for (Worker worker : workers) {
                assertThat(worker.error).as(worker.getName() + " không lỗi").isNull();
                assertThat(worker.response).as(worker.getName() + " có kết quả").isNotNull();
            }
            List<ReceptionResponse.Outcome> outcomes = workers.stream().map(w -> w.response.getOutcome()).toList();
            assertThat(outcomes).containsExactlyInAnyOrder(ReceptionResponse.Outcome.CREATED, ReceptionResponse.Outcome.EXISTING);
            assertThat(workers.get(0).response.getMedicalRecordId()).isEqualTo(workers.get(1).response.getMedicalRecordId());
            assertThat(workers.get(0).response.getInvoiceId()).isEqualTo(workers.get(1).response.getInvoiceId());

            List<Map<String, Object>> records = fixture.recordsLinkedTo(appointment);
            assertThat(records).hasSize(1);
            Map<String, Long> writes = fixture.writes(ids);
            assertThat(writes.get("phieu_kham_benh")).isEqualTo(1L);
            assertThat(writes.get("hoa_don_thanh_toan")).isEqualTo(1L);
            assertThat(writes.get("chi_tiet_hoa_don")).isEqualTo(1L);
            assertThat(writes.get("chi_dinh_xet_nghiem")).isEqualTo(1L);
            Map<String, Object> invoice = fixture.invoicesOf(integer(records.get(0).get("id_phieu_kham"))).get(0);
            assertThat(decimal(invoice.get("so_tien_thanh_toan"))).as("không thu lặp").isEqualByComparingTo(S);
            assertThat(fixture.appointmentStatus(appointment)).isEqualTo("HOAN_THANH");
        });
    }

    // ---------------------------------------------------------------- luồng (cùng mẫu DoctorBookingConcurrencyIT)

    /** Tiếp nhận bằng tài khoản lễ tân của fixture (SecurityContext riêng của luồng). */
    private final class Worker extends Thread {
        final int staffId;
        final int appointmentId;
        volatile ReceptionResponse response;
        volatile Throwable error;

        Worker(String name, int staffId, int appointmentId) {
            super(name);
            this.staffId = staffId;
            this.appointmentId = appointmentId;
        }

        @Override
        public void run() {
            SecurityContextHolder.getContext().setAuthentication(
                    new TestingAuthenticationToken(String.valueOf(staffId), null, "ROLE_LE_TAN"));
            try {
                response = receptionService.receive(appointmentId, confirmed(true));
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
            super("it-rcp-holder");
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
