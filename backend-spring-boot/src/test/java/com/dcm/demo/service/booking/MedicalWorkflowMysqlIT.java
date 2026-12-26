package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.request.LabOrderRequest;
import com.dcm.demo.dto.request.MedicalRequest;
import com.dcm.demo.dto.request.PresDetailRequest;
import com.dcm.demo.dto.request.PrescriptionRequest;
import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.request.ResultDetailRequest;
import com.dcm.demo.dto.response.LabOrderResponse;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.dto.response.WorkflowResultResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabResultDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.MedicalRecord.RecordStatus;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.PrescriptionDetail;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.service.medical.ContentVersion;
import com.dcm.demo.service.medical.LabWorkflow;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import com.dcm.demo.service.medical.PatientOwnershipGuard;
import com.dcm.demo.service.medical.PrescriptionWorkflow;
import com.dcm.demo.service.medical.RowLocks;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.EntityManagerProxy;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.assertj.core.api.SoftAssertions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * MySQL IT của MEDICAL-WORKFLOW-1 (qua fix3) — CHUẨN BỊ, CHƯA CHẠY. Chỉ chạy khi chọn trực tiếp lớp này kèm
 * {@code -Dpk.booking.it=true}; đích bị khóa vào 127.0.0.1:13306/pk_booking_it, user pk_booking_it ({@link BookingItTarget})
 * trước khi tạo DataSource; context {@link MedicalWorkflowItConfig} (workflow, RowLocks, service, repository, transaction
 * THẬT; mock chỉ ở adapter ngoài phạm vi), schema chỉ validate.
 * <p>
 * Mẫu tranh chấp chính (xác định, không dựa vào thứ tự cấp khóa của InnoDB): luồng W mở transaction, NẠP TRƯỚC dữ liệu
 * (đưa entity vào persistence context, tạo snapshot REPEATABLE_READ) rồi chờ; luồng H chạy một lệnh production, giữ khóa
 * và thay đổi CHƯA commit; W gọi lệnh của mình (rào quan sát: đầu dò thấy W đã vào lời khóa và chưa ra trong cửa sổ —
 * phù hợp với đang chờ khóa, không tự nó chứng minh chắc chắn W chờ tại DB); H commit; W phải quyết định theo dữ liệu H
 * vừa commit. Ca "không chờ vòng" dùng holder trung tính giữ một khóa rồi thả.
 * <p>
 * Mọi kết luận đọc lại bằng JDBC độc lập (nội dung mã hóa: transaction JPA mới) TRƯỚC cleanup. Dọn theo mẫu
 * {@link ReceptionMysqlIT}: nhả holder → dừng mọi luồng (chờ/interrupt/chờ lại) → CHỈ dọn khi đã xác nhận mọi luồng
 * dừng. Còn luồng sống, bước dừng lỗi, hoặc (fix1) bước dọn/kiểm {@code remaining == 0} lỗi → abandoned, ca sau bị chặn.
 * Một ca FAIL do oracle nghiệp vụ mà dừng + dọn sạch thì KHÔNG chặn ca sau.
 * <p>
 * Không biểu diễn được trên schema hiện hành (ghi ở kế hoạch, giữ bằng chứng unit): hóa đơn chưa gắn phiếu, hóa đơn bệnh
 * nhân NULL, và tranh chấp hai request ghép cùng một hóa đơn chưa gắn ({@code hoa_don_thanh_toan.id_phieu_kham}/
 * {@code id_benh_nhan} NOT NULL, {@code id_phieu_kham} UNIQUE).
 */
@SpringJUnitConfig(MedicalWorkflowItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class MedicalWorkflowMysqlIT {
    static final Duration ENTER_TIMEOUT = Duration.ofSeconds(30);
    static final Duration HOLD_WINDOW = Duration.ofMillis(1500);
    /** innodb_lock_wait_timeout mặc định 50 s (lệnh khám không đặt timeout transaction) + biên. */
    static final Duration FIRST_WAIT = Duration.ofSeconds(90);
    static final Duration SECOND_WAIT = Duration.ofSeconds(10);
    static final BigDecimal S = new BigDecimal("120000");
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MedicalRecordWorkflow records;
    @Autowired private LabWorkflow labs;
    @Autowired private PrescriptionWorkflow prescriptions;
    @Autowired private PatientOwnershipGuard patientGuard;
    @Autowired private RowLocks rowLocks;
    @Autowired private AppointmentReceptionService reception;
    @Autowired private ServiceAppointmentBooking serviceBooking;
    @Autowired private DoctorRepository doctorRepository;
    @Autowired private ExaminationServiceRepository serviceRepository;
    @Autowired private AppointmentRepository appointmentRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MedicalWorkflowItFixture fixture;
    @Autowired private MedicalWorkflowItProbe probe;
    @Autowired private BookingItProbe bookingProbe;
    @Autowired private JdbcTemplate jdbcTemplate;
    @PersistenceContext private EntityManager entityManager;

    @BeforeEach
    void prepare() {
        ItThreadControl.requireNoAbandoned(); // trước mọi thao tác trên trạng thái dùng chung
        probe.clear();
        bookingProbe.clear();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    // ================================================================ hạ tầng của ca

    static final class Run {
        MedicalWorkflowItFixture.Ids ids;
        final List<Actor> actors = new ArrayList<>();
        boolean allStopped;

        Actor add(Actor actor) {
            actors.add(actor);
            return actor;
        }

        List<Thread> threads() {
            return new ArrayList<>(actors);
        }
    }

    @FunctionalInterface
    interface StopStep {
        List<Thread> stop(List<Thread> threads) throws InterruptedException;
    }

    /** Điểm tiêm của bước đánh dấu abandoned (mặc định {@link ItThreadControl#markAbandoned}); chỉ test offline thay. */
    @FunctionalInterface
    interface AbandonMarker {
        String mark(String description);
    }

    private void withTeardown(Run run, ItThreadControl.Step body) throws Throwable {
        runWithTeardown(run, body, threads -> ItThreadControl.stopAll(threads, FIRST_WAIT, SECOND_WAIT),
                // fix2: kiểm chẩn đoán của đầu dò là bước teardown riêng — chạy cả khi thân test lỗi
                () -> assertThat(probe.diagnostics()).as("lỗi chẩn đoán của đầu dò RowLocks (không phải lỗi production)").isEmpty(),
                () -> {
                    Map<String, Integer> deleted = fixture.cleanup(run.ids);
                    assertThat(fixture.remaining(run.ids)).as("còn sót dữ liệu của lượt " + run.ids.tag() + " sau cleanup " + deleted).isZero();
                }, ItThreadControl::markAbandoned);
    }

    static void runWithTeardown(Run run, ItThreadControl.Step body, StopStep stopStep, ItThreadControl.Step cleanup)
            throws Throwable {
        runWithTeardown(run, body, stopStep, () -> { }, cleanup, ItThreadControl::markAbandoned);
    }

    static void runWithTeardown(Run run, ItThreadControl.Step body, StopStep stopStep, ItThreadControl.Step cleanup,
                                AbandonMarker marker) throws Throwable {
        runWithTeardown(run, body, stopStep, () -> { }, cleanup, marker);
    }

    /**
     * Cùng ngữ nghĩa teardown đã review ở {@link ReceptionMysqlIT#runWithTeardown}: nhả mọi holder → dừng luồng → chỉ dọn
     * khi XÁC NHẬN mọi luồng dừng; còn luồng sống hoặc bước dừng ném lỗi → abandoned, giữ allStopped=false, không dọn.
     * fix1: bước dọn (gồm kiểm {@code remaining == 0}) lỗi — kể cả {@link Error} — cũng → abandoned kèm tag/ID, vì schema
     * có thể còn dữ liệu sót. Luôn ném lại lỗi gốc nguyên instance (thân test lỗi thì thân là primary, lỗi dừng/dọn là
     * suppressed theo {@link ItThreadControl#runWithTeardown}); lỗi khi đánh dấu chỉ thêm suppressed vào lỗi đang ném.
     * <p>
     * fix2: thứ tự nhả → dừng → {@code diagnostics} → dọn. Bước {@code diagnostics} (kiểm lỗi chẩn đoán của đầu dò) chỉ chạy
     * khi đã XÁC NHẬN mọi luồng dừng — ảnh chụp lúc còn luồng sống không được coi là kết quả cuối — và chạy cả khi thân
     * test lỗi. Lỗi của nó: suppressed nếu thân đã lỗi, primary nếu thân thành công; không chặn bước dọn (helper chung luôn
     * chạy bước sau). Không đặt abandoned vì lỗi chẩn đoán (trạng thái DB/luồng vẫn an toàn); dọn lỗi vẫn → abandoned.
     */
    static void runWithTeardown(Run run, ItThreadControl.Step body, StopStep stopStep, ItThreadControl.Step diagnostics,
                                ItThreadControl.Step cleanup, AbandonMarker marker) throws Throwable {
        ItThreadControl.runWithTeardown(body,
                () -> run.actors.forEach(Actor::releaseQuietly),
                () -> {
                    run.allStopped = false;
                    List<Thread> alive;
                    try {
                        alive = stopStep.stop(run.threads());
                    } catch (Throwable stopFailure) {
                        abandon(marker, "bước dừng luồng lỗi (" + stopFailure.getClass().getSimpleName()
                                + "), luồng chưa xác nhận dừng=" + run.threads().stream().map(Thread::getName).toList()
                                + ", mốc=" + run.actors.stream().map(Actor::milestone).toList()
                                + ", dữ liệu giữ lại: " + run.ids, stopFailure);
                        throw stopFailure;
                    }
                    run.allStopped = alive.isEmpty();
                    if (!run.allStopped) {
                        AssertionError aliveFailure = new AssertionError("Còn luồng IT chưa dừng — KHÔNG dọn dữ liệu; luồng còn sống="
                                + alive.stream().map(t -> t.getName() + "@" + ((Actor) t).milestone()).toList()
                                + ", dữ liệu giữ lại: " + run.ids);
                        abandon(marker, aliveFailure.getMessage(), aliveFailure);
                        throw aliveFailure;
                    }
                },
                () -> {
                    if (run.allStopped) {
                        diagnostics.run();
                    }
                },
                () -> {
                    if (run.ids == null || !run.allStopped) {
                        return;
                    }
                    try {
                        cleanup.run();
                    } catch (Throwable cleanupFailure) {
                        abandon(marker, "cleanup lỗi (" + cleanupFailure.getClass().getSimpleName()
                                + ") sau khi mọi luồng đã dừng; schema có thể còn dữ liệu của lượt tag=" + run.ids.tag()
                                + ", ID: " + run.ids, cleanupFailure);
                        throw cleanupFailure;
                    }
                });
    }

    /**
     * Đặt abandoned; nếu bộ đánh dấu được tiêm lỗi thì lỗi đó chỉ là suppressed của {@code failure} và vẫn đặt cờ chung
     * bằng {@link ItThreadControl#markAbandoned} (mô tả tối thiểu), để ca sau luôn bị chặn.
     */
    private static void abandon(AbandonMarker marker, String description, Throwable failure) {
        try {
            marker.mark(description);
            return;
        } catch (Throwable markFailure) {
            failure.addSuppressed(markFailure);
        }
        try {
            ItThreadControl.markAbandoned("đánh dấu chính lỗi; " + description);
        } catch (Throwable fallbackFailure) {
            failure.addSuppressed(fallbackFailure);
        }
    }

    /**
     * Một luồng thực hiện lệnh với danh tính riêng. Tùy chọn: transaction ngoài (REQUIRES_NEW, isolation mặc định của DB)
     * để NẠP TRƯỚC trong CÙNG transaction rồi chờ {@code go}; giữ trước commit tới khi {@code release} (holder).
     * Lỗi của lệnh được giữ ở {@link #error}; lỗi commit (vd. rollback-only sau lỗi nghiệp vụ) ở {@link #commitError}.
     */
    static final class Actor extends Thread {
        private final TransactionTemplate tx;
        private final String userId;
        private final String role;
        private final Callable<Object> preload;
        private final Callable<Object> action;
        private final boolean hold;
        final CountDownLatch preloaded = new CountDownLatch(1);
        final CountDownLatch go = new CountDownLatch(1);
        final CountDownLatch acted = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        volatile Object preloadResult;
        volatile Object result;
        volatile Throwable error;
        volatile Throwable commitError;
        volatile String milestone = "tao";

        Actor(String name, PlatformTransactionManager tm, Integer userId, User.Role role, boolean outerTx,
              Callable<Object> preload, Callable<Object> action, boolean hold) {
            super(name);
            this.userId = String.valueOf(userId);
            this.role = role.name();
            this.preload = preload;
            this.action = action;
            this.hold = hold;
            if (outerTx) {
                this.tx = new TransactionTemplate(tm);
                this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            } else {
                this.tx = null;
            }
        }

        String milestone() {
            return getName() + ":" + milestone;
        }

        @Override
        public void run() {
            SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(userId, null, "ROLE_" + role));
            try {
                if (tx != null) {
                    tx.executeWithoutResult(status -> body());
                } else {
                    body();
                }
            } catch (Throwable t) {
                if (error == null) {
                    error = t;
                } else if (t != error) {
                    commitError = t;
                }
            } finally {
                milestone = "ket thuc";
                preloaded.countDown();
                acted.countDown();
                SecurityContextHolder.clearContext();
            }
        }

        private void body() {
            try {
                if (preload != null) {
                    milestone = "nap truoc";
                    preloadResult = preload.call();
                    preloaded.countDown();
                    milestone = "cho go";
                    if (!go.await(FIRST_WAIT.toSeconds(), TimeUnit.SECONDS)) {
                        throw new IllegalStateException("hết thời gian chờ go");
                    }
                }
                milestone = "goi lenh";
                try {
                    result = action.call();
                } catch (Throwable t) {
                    error = t;
                }
                milestone = "da goi lenh";
                acted.countDown();
                if (hold) {
                    milestone = "giu truoc commit";
                    if (!release.await(FIRST_WAIT.toSeconds() * 2, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("holder hết thời gian chờ nhả");
                    }
                }
                milestone = "commit";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("bị ngắt ở " + milestone, e);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        void awaitPreloaded() throws InterruptedException {
            assertThat(preloaded.await(ENTER_TIMEOUT.toSeconds(), TimeUnit.SECONDS)).as(getName() + " đã nạp trước").isTrue();
            assertThat(error).as(getName() + " nạp trước không lỗi").isNull();
        }

        void awaitActed() throws InterruptedException {
            assertThat(acted.await(ENTER_TIMEOUT.toSeconds(), TimeUnit.SECONDS)).as(getName() + " đã gọi lệnh").isTrue();
        }

        void releaseQuietly() {
            go.countDown();
            release.countDown();
        }
    }

    private Actor actor(Run run, String name, Integer userId, User.Role role, boolean outerTx, Callable<Object> preload,
                        Callable<Object> action, boolean hold) {
        return run.add(new Actor(name, transactionManager, userId, role, outerTx, preload, action, hold));
    }

    /** Holder: chạy lệnh production trong transaction riêng và GIỮ (khóa + thay đổi chưa commit) tới khi nhả. */
    private Actor holdAfter(Run run, String name, Integer userId, User.Role role, Callable<Object> action) throws InterruptedException {
        Actor holder = actor(run, name, userId, role, true, null, action, true);
        holder.start();
        holder.awaitActed();
        assertThat(holder.error).as(name + " (holder) chạy lệnh không lỗi").isNull();
        return holder;
    }

    /** W: nạp trước trong transaction của chính nó, rồi chờ go. */
    private Actor preloaded(Run run, String name, Integer userId, User.Role role, Callable<Object> preload,
                            Callable<Object> action) throws InterruptedException {
        Actor worker = actor(run, name, userId, role, true, preload, action, false);
        worker.start();
        worker.awaitPreloaded();
        return worker;
    }

    /**
     * Rào quan sát: luồng đã VÀO lời khóa và chưa RA trong {@link #HOLD_WINDOW} khi khóa còn bị giữ. Điều này PHÙ HỢP với
     * việc đang chờ khóa nhưng tự nó không chứng minh chắc chắn luồng đang chờ tại DB; kết luận của ca dựa vào oracle sau
     * khi nhả (quyết định theo dữ liệu đã commit, thứ tự lời khóa, trạng thái DB).
     */
    private void assertBlockedOnRowLock(Actor worker, String method, Integer arg) throws InterruptedException {
        assertThat(probe.awaitEntered(worker.getName(), method, arg, ENTER_TIMEOUT))
                .as(worker.getName() + " đã vào RowLocks." + method + "(" + arg + ")").isTrue();
        assertThat(probe.leftWithin(worker.getName(), method, arg, HOLD_WINDOW))
                .as(worker.getName() + " chưa ra khỏi RowLocks." + method + "(" + arg + ") trong cửa sổ khi khóa còn bị giữ").isFalse();
    }

    /** fix1 #2: trước khi nhả holder, tạo trực tiếp CHƯA vào khóa bệnh nhân (đang ở bước khóa tài nguyên). */
    private void assertPatientNotEntered(Actor worker, Integer patient) {
        assertThat(probe.events()).as(worker.getName() + " chưa vào RowLocks.patient khi còn chờ tài nguyên")
                .noneMatch(e -> e.thread().equals(worker.getName()) && e.method().equals("patient"));
        assertThat(probe.find(worker.getName(), "patient", patient, MedicalWorkflowItProbe.Phase.ENTER)).isEmpty();
    }

    /**
     * fix1 #2: sau khi luồng kết thúc, mọi lời khóa tài nguyên ("method:arg") đã RA trước khi luồng VÀO khóa bệnh nhân,
     * và bệnh nhân chỉ được khóa một lần — không phụ thuộc luồng nào được cấp khóa trước sau khi nhả holder.
     */
    private void assertResourcesLockedBeforePatient(Actor worker, Integer patient, String... resources) {
        String thread = worker.getName();
        List<MedicalWorkflowItProbe.Event> patientEnters = probe.events().stream()
                .filter(e -> e.thread().equals(thread) && e.method().equals("patient")
                        && e.phase() == MedicalWorkflowItProbe.Phase.ENTER).toList();
        assertThat(patientEnters).as(thread + " vào khóa bệnh nhân đúng một lần, đúng bệnh nhân").singleElement()
                .satisfies(e -> assertThat(e.arg()).isEqualTo(patient));
        long patientEnteredAt = patientEnters.get(0).nanos();
        for (String resource : resources) {
            String[] parts = resource.split(":");
            MedicalWorkflowItProbe.Event exit = probe.find(thread, parts[0], Integer.valueOf(parts[1]),
                    MedicalWorkflowItProbe.Phase.EXIT).orElse(null);
            assertThat(exit).as(thread + " đã khóa " + resource).isNotNull();
            assertThat(exit.nanos()).as(resource + " được khóa TRƯỚC bệnh nhân " + patient).isLessThan(patientEnteredAt);
        }
        List<String> sequence = probe.exitSequence(thread);
        assertThat(sequence.indexOf("patient:" + patient)).as("thứ tự RA: " + sequence)
                .isGreaterThan(java.util.Arrays.stream(resources).mapToInt(sequence::indexOf).max().orElse(-1));
    }

    private void finish(Run run, Actor... holders) throws InterruptedException {
        for (Actor holder : holders) {
            holder.release.countDown();
        }
        List<Thread> alive = ItThreadControl.stopAll(run.threads(), FIRST_WAIT, SECOND_WAIT);
        assertThat(alive).as("mọi luồng phải kết thúc").isEmpty();
        for (Actor holder : holders) {
            assertThat(holder.error).as(holder.getName() + " không lỗi").isNull();
            assertThat(holder.commitError).as(holder.getName() + " commit không lỗi").isNull();
        }
        assertThat(probe.lockFailures()).as("không deadlock/hết thời gian chờ khóa ở RowLocks").isEmpty();
    }

    private MedicalWorkflowItFixture.Ids start(Run run) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("không có transaction bao ngoài test").isFalse();
        run.ids = fixture.create(UUID.randomUUID().toString().substring(0, 8));
        assertThat(fixture.startProblems(run.ids)).as("trạng thái ban đầu").isEmpty();
        return run.ids;
    }

    private static ErrorCode code(Throwable t) {
        return t instanceof AppException app ? app.getErrorCode() : null;
    }

    private static Integer integer(Object v) {
        return v == null ? null : ((Number) v).intValue();
    }

    private void actAs(Integer userId, User.Role role) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(String.valueOf(userId), null,
                "ROLE_" + role.name()));
    }

    private String versionOf(Integer recordId) {
        return new TransactionTemplate(transactionManager).execute(st -> {
            MedicalRecord record = entityManager.find(MedicalRecord.class, recordId);
            return ContentVersion.of(record);
        });
    }

    private static JsonNode content(String exam, String diagnosis, String plan, String version) {
        ObjectNode body = JSON.createObjectNode();
        body.putNull("symptoms");
        body.put("clinicalExamination", exam);
        body.put("diagnosis", diagnosis);
        body.put("treatmentPlan", plan);
        body.putNull("note");
        body.put("expectedVersion", version);
        return body;
    }

    /** Nội dung hiện tại của phiếu (để complete không đổi nội dung) kèm phiên bản hiện tại. */
    private JsonNode currentContent(Integer recordId) {
        List<String> c = fixture.clinicalContent(recordId);
        ObjectNode body = JSON.createObjectNode();
        body.put("symptoms", c.get(0));
        body.put("clinicalExamination", c.get(1));
        body.put("diagnosis", c.get(2));
        body.put("treatmentPlan", c.get(3));
        body.put("note", c.get(4));
        body.put("expectedVersion", versionOf(recordId));
        return body;
    }

    private static MedicalRequest direct(Integer patientId, Integer doctorId, Integer planId, Integer invoiceId) {
        MedicalRequest request = new MedicalRequest();
        request.setPatientId(patientId);
        request.setDoctorId(doctorId);
        request.setHealthPlanId(planId);
        request.setInvoiceId(invoiceId);
        request.setSymptoms("IT MW tao truc tiep");
        return request;
    }

    private static LabOrderRequest labRequest(Integer recordId, Integer planId) {
        LabOrderRequest request = new LabOrderRequest();
        request.setRecordId(recordId);
        request.setHealthPlanId(planId);
        return request;
    }

    private static ReceptionRequest confirmed() {
        ReceptionRequest request = new ReceptionRequest();
        request.setPaymentCollected(true);
        request.setSymptoms("IT MW D8");
        return request;
    }

    // ---- nạp trước trong transaction của luồng (entity vào persistence context + snapshot) ----

    private Callable<Object> preloadRecord(Integer recordId) {
        return () -> {
            MedicalRecord r = entityManager.find(MedicalRecord.class, recordId);
            return List.of(String.valueOf(r.getDoctor() == null ? null : r.getDoctor().getId()), String.valueOf(r.getStatus()));
        };
    }

    private Callable<Object> preloadLabsOf(Integer recordId) {
        return () -> entityManager.createQuery("select l from LabOrder l where l.medicalRecord.id = :r order by l.id", LabOrder.class)
                .setParameter("r", recordId).getResultList().stream().map(l -> l.getStatus().name()).toList();
    }

    // ================================================================ A. nhận phiếu chung

    @Test
    void a_claimWaitsForTheCommittedClaimAndDecidesOnCurrentAssignment() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, null, RecordStatus.CHO_KHAM, ids.s10(), "A", null);
            Actor w = preloaded(run, "it-mw-a-w", ids.userOf(ids.doctorA()), User.Role.BAC_SI, preloadRecord(rec),
                    () -> records.start(rec));
            assertThat(w.preloadResult).as("snapshot trước: chưa có bác sĩ").isEqualTo(List.of("null", "CHO_KHAM"));
            Actor h = holdAfter(run, "it-mw-a-h", ids.userOf(ids.doctorB()), User.Role.BAC_SI, () -> records.start(rec));
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.MR_CLAIMED);
            Map<String, Object> row = fixture.recordRow(rec);
            assertThat(integer(row.get("id_bac_si"))).isEqualTo(ids.doctorB());
            assertThat(row.get("trang_thai")).isEqualTo("DANG_KHAM");
            // isolation thực tế của transaction lệnh khám (mặc định DB) được ghi ở lần đọc khóa
            assertThat(probe.find("it-mw-a-h", "record", rec, MedicalWorkflowItProbe.Phase.EXIT).orElseThrow().isolation())
                    .isEqualTo("REPEATABLE-READ");
        });
    }

    /**
     * Lịch chờ vòng Codex nêu ở review IT-R: A (bác sĩ D) nhận phiếu chung thuộc dịch vụ S và GIỮ trước commit (gán bác sĩ
     * chỉ flush khi commit → kiểm FK cần khóa chia sẻ trên D); B (lễ tân) tạo trực tiếp với D + S (khóa D rồi S). Bản cũ:
     * khóa phiếu của A lan sang S nên B giữ D chờ S, A commit chờ D → vòng.
     * <p>
     * LOCK-FIX-2 (giao thức mới): A lấy khóa căn cứ theo thứ tự chung bác sĩ D (chia sẻ) → S (chia sẻ) → phòng → phiếu, nên B
     * HỢP LỆ phải chờ ngay ở lời khóa ĐẦU TIÊN (bác sĩ D) mà không giữ khóa nào. Rào xác định: B đã vào và còn ở
     * {@code RowLocks.doctor(D)}, chưa vào {@code healthPlan(S)}; A nhả → cả hai commit, không 1205/1213. Bắt hồi quy: nếu A
     * không khóa D trước (vd. khóa lan sang S như bản cũ), B sẽ qua D và kẹt ở S → assertion "chưa vào healthPlan" hỏng.
     */
    @Test
    void a2_claimAndDirectCreateForTheSameDoctorAndServiceWaitInTheCommonLockOrder() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, null, RecordStatus.CHO_KHAM, ids.s10(), "A2", null);
            Integer patientB = ids.patient(1);
            Actor a = holdAfter(run, "it-mw-a2-claim", ids.userOf(ids.doctorA()), User.Role.BAC_SI, () -> records.start(rec));
            assertThat(probe.exitSequence(a.getName())).as("A khóa căn cứ trước phiếu").containsSubsequence(
                    "doctorBasis:" + ids.doctorA(), "serviceBasis:" + ids.s10(), "record:" + rec);
            Actor b = actor(run, "it-mw-a2-direct", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> records.createDirect(direct(patientB, ids.doctorA(), ids.s10(), null)), false);
            b.start();
            assertBlockedOnRowLock(b, "doctor", ids.doctorA());
            assertThat(probe.find(b.getName(), "healthPlan", ids.s10(), MedicalWorkflowItProbe.Phase.ENTER))
                    .as("B chờ ở lời khóa đầu tiên (bác sĩ), không giữ bác sĩ rồi chờ dịch vụ").isEmpty();
            finish(run, a);

            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(b.error).as("B tạo trực tiếp — lỗi thực tế").isNull();
            soft.assertThat(a.result).as("A nhận phiếu").isInstanceOf(WorkflowResultResponse.class);
            if (a.result instanceof WorkflowResultResponse claimed) {
                soft.assertThat(claimed.outcome()).isEqualTo("DONE");
            }
            Map<String, Object> claimedRow = fixture.recordRow(rec);
            soft.assertThat(integer(claimedRow.get("id_bac_si"))).isEqualTo(ids.doctorA());
            soft.assertThat(claimedRow.get("trang_thai")).isEqualTo("DANG_KHAM");
            soft.assertThat(fixture.recordsOfPatient(patientB)).as("B tạo đúng một phiếu cho bác sĩ D, dịch vụ S").singleElement()
                    .satisfies(r -> {
                        assertThat(integer(r.get("id_bac_si"))).isEqualTo(ids.doctorA());
                        assertThat(integer(r.get("id_goi_kham"))).isEqualTo(ids.s10());
                    });
            soft.assertThat(fixture.invoicesOfPatient(patientB)).hasSize(1);
            soft.assertAll();
        });
    }

    private Integer roomOf(Integer serviceId) {
        return jdbcTemplate.queryForObject("SELECT id_phong FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, serviceId);
    }

    /** Nạp trước quan hệ căn cứ khoa của phiếu (dịch vụ → phòng → khoa) vào persistence context + snapshot. */
    private Callable<Object> preloadRecordDepartment(Integer recordId) {
        return () -> {
            MedicalRecord r = entityManager.find(MedicalRecord.class, recordId);
            return r.getHealthPlan().getRoom().getDepartment().getId();
        };
    }

    /**
     * LOCK-FIX-2 — căn cứ đổi SAU snapshot: W (bác sĩ A, khoa X) nạp trước phiếu chung + dịch vụ → phòng → khoa (X); kết nối
     * độc lập commit phòng của dịch vụ sang "không khoa"; W nhận phiếu → phải quyết định theo căn cứ hiện hành → từ chối,
     * không ghi. Đối chứng: phiếu chung dịch vụ s40 (phòng vẫn khoa X) vẫn nhận được.
     */
    @Test
    void a3_claimUsesTheCurrentDepartmentNotThePreloadedOne() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, null, RecordStatus.CHO_KHAM, ids.s10(), "A3", null);
            Integer control = fixture.record(ids, 1, null, RecordStatus.CHO_KHAM, ids.s40(), "A3C", null);
            Actor w = preloaded(run, "it-mw-a3-w", ids.userOf(ids.doctorA()), User.Role.BAC_SI, preloadRecordDepartment(rec),
                    () -> records.start(rec));
            assertThat(w.preloadResult).as("snapshot: khoa X").isEqualTo(ids.departmentId());
            jdbcTemplate.update("UPDATE phong_kham SET id_khoa = NULL WHERE id_phong_kham = ?", roomOf(ids.s10()));
            w.go.countDown();
            finish(run);

            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(code(w.error)).as("lỗi thực tế: " + w.error).isEqualTo(ErrorCode.MR_FORBIDDEN);
            Map<String, Object> row = fixture.recordRow(rec);
            soft.assertThat(row.get("id_bac_si")).as("phiếu chưa có bác sĩ").isNull();
            soft.assertThat(row.get("trang_thai")).isEqualTo("CHO_KHAM");
            actAs(ids.userOf(ids.doctorA()), User.Role.BAC_SI);
            soft.assertThat(records.start(control).outcome()).as("đối chứng: phòng còn khoa X").isEqualTo("DONE");
            soft.assertThat(integer(fixture.recordRow(control).get("id_bac_si"))).isEqualTo(ids.doctorA());
            soft.assertAll();
        });
    }

    /**
     * LOCK-FIX-2 — căn cứ đổi TRONG LÚC CHỜ: H (transaction riêng) đổi phòng của dịch vụ sang "không khoa" và GIỮ; W (đã nạp
     * trước phòng/khoa) nhận phiếu, phải chờ ở khóa căn cứ dịch vụ/phòng (không được quyết định theo bản nạp); H commit →
     * W đọc khóa thấy phòng đã đổi → từ chối, không ghi.
     */
    @Test
    void a4_claimWaitingOnADepartmentChangeDecidesOnTheCommittedChange() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, null, RecordStatus.CHO_KHAM, ids.s10(), "A4", null);
            Integer room = roomOf(ids.s10());
            Actor w = preloaded(run, "it-mw-a4-w", ids.userOf(ids.doctorA()), User.Role.BAC_SI, preloadRecordDepartment(rec),
                    () -> records.start(rec));
            Actor h = holdAfter(run, "it-mw-a4-h", ids.adminUser(), User.Role.ADMIN, () -> entityManager
                    .createNativeQuery("UPDATE phong_kham SET id_khoa = NULL WHERE id_phong_kham = ?").setParameter(1, room).executeUpdate());
            w.go.countDown();
            assertBlockedOnRowLock(w, "serviceBasis", ids.s10());
            assertThat(probe.find(w.getName(), "record", rec, MedicalWorkflowItProbe.Phase.ENTER)).as("chưa khóa phiếu").isEmpty();
            finish(run, h);

            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(code(w.error)).as("lỗi thực tế: " + w.error).isEqualTo(ErrorCode.MR_FORBIDDEN);
            soft.assertThat(fixture.recordRow(rec).get("id_bac_si")).isNull();
            soft.assertThat(jdbcTemplate.queryForObject("SELECT id_khoa FROM phong_kham WHERE id_phong_kham = ?", Integer.class, room))
                    .as("thay đổi của H đã commit").isNull();
            soft.assertAll();
        });
    }

    // ================================================================ B. nhận chỉ định

    @Test
    void b_acceptWaitsAndRejectsWhenAnotherPerformerCommitted() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.CHO_XET_NGHIEM, null, "B", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, "ghi chu");
            Actor w = preloaded(run, "it-mw-b-w", ids.userOf(ids.lab2()), User.Role.BAC_SI, () -> {
                LabOrder l = entityManager.find(LabOrder.class, lab);
                return String.valueOf(l.getPerformingDoctor() == null ? null : l.getPerformingDoctor().getId());
            }, () -> labs.accept(lab));
            assertThat(w.preloadResult).isEqualTo("null");
            Actor h = holdAfter(run, "it-mw-b-h", ids.userOf(ids.lab1()), User.Role.BAC_SI, () -> labs.accept(lab));
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.LAB_TAKEN);
            Map<String, Object> row = fixture.labRow(lab);
            assertThat(integer(row.get("id_bac_si_thuc_hien"))).isEqualTo(ids.lab1());
            assertThat(row.get("trang_thai")).isEqualTo("DANG_THUC_HIEN");
        });
    }

    /**
     * LOCK-FIX-2 — nhận chỉ định chưa có người thực hiện khi KHOA CỦA BÁC SĨ đổi sau snapshot: W (L1) nạp trước chỉ định +
     * dịch vụ → phòng → khoa và chính bác sĩ L1 (khoa X); kết nối độc lập commit L1 sang "không khoa"; W nhận → từ chối theo
     * căn cứ hiện hành, không ghi. Đối chứng: L2 (vẫn khoa X) nhận được chính chỉ định đó.
     */
    @Test
    void b2_acceptUsesThePerformersCurrentDepartmentNotThePreloadedOne() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.CHO_XET_NGHIEM, null, "B2", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            Actor w = preloaded(run, "it-mw-b2-w", ids.userOf(ids.lab1()), User.Role.BAC_SI, () -> {
                LabOrder l = entityManager.find(LabOrder.class, lab);
                Doctor me = entityManager.find(Doctor.class, ids.lab1());
                return List.of(l.getHealthPlan().getRoom().getDepartment().getId(), me.getDepartment().getId());
            }, () -> labs.accept(lab));
            assertThat(w.preloadResult).as("snapshot: cùng khoa X").isEqualTo(List.of(ids.departmentId(), ids.departmentId()));
            jdbcTemplate.update("UPDATE bac_si SET id_khoa = NULL WHERE id_bac_si = ?", ids.lab1());
            w.go.countDown();
            finish(run);

            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(code(w.error)).as("lỗi thực tế: " + w.error).isEqualTo(ErrorCode.LAB_FORBIDDEN);
            Map<String, Object> afterReject = fixture.labRow(lab);
            soft.assertThat(afterReject.get("id_bac_si_thuc_hien")).as("không gán người thực hiện").isNull();
            soft.assertThat(afterReject.get("trang_thai")).isEqualTo("CHO_THUC_HIEN");
            actAs(ids.userOf(ids.lab2()), User.Role.BAC_SI);
            labs.accept(lab);
            Map<String, Object> afterControl = fixture.labRow(lab);
            soft.assertThat(integer(afterControl.get("id_bac_si_thuc_hien"))).as("đối chứng: L2 cùng khoa nhận được").isEqualTo(ids.lab2());
            soft.assertThat(afterControl.get("trang_thai")).isEqualTo("DANG_THUC_HIEN");
            soft.assertAll();
        });
    }

    // ================================================================ C. nháp – nháp

    @Test
    void c_draftWithTheSameVersionAfterAnotherCommitIsStaleAndDoesNotOverwrite() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "C", "cd0");
            String v0 = versionOf(rec);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Actor w = preloaded(run, "it-mw-c-w", doctorUser, User.Role.BAC_SI, preloadRecord(rec),
                    () -> records.draft(rec, content("kham Y", "cd Y", "kh Y", v0)));
            Actor h = holdAfter(run, "it-mw-c-h", doctorUser, User.Role.BAC_SI,
                    () -> records.draft(rec, content("kham X", "cd X", "kh X", v0)));
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(((WorkflowResultResponse) h.result).outcome()).isEqualTo("DONE");
            assertThat(code(w.error)).isEqualTo(ErrorCode.MR_STALE);
            assertThat(fixture.clinicalContent(rec).subList(1, 4)).containsExactly("kham X", "cd X", "kh X");
        });
    }

    // ================================================================ D. hoàn tất – writer con

    @Test
    void d1_completeSeesTheLabCompletedByThePerformerWhileItWaited() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.CHO_XET_NGHIEM, null, "D1", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_KET_QUA, ids.lab1(), null);
            fixture.result(lab);
            JsonNode body = currentContent(rec);
            Actor w = preloaded(run, "it-mw-d1-w", ids.userOf(ids.doctorA()), User.Role.BAC_SI, preloadLabsOf(rec),
                    () -> records.complete(rec, body));
            assertThat(w.preloadResult).as("snapshot trước: chỉ định còn chờ kết quả").isEqualTo(List.of("CHO_KET_QUA"));
            Actor h = holdAfter(run, "it-mw-d1-h", ids.userOf(ids.lab1()), User.Role.BAC_SI, () -> {
                labs.updateStatus(lab, LabOrder.TestStatus.HOAN_THANH);
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(w.error).as("complete thấy chỉ định đã xong (đọc khóa hiện hành, không theo snapshot)").isNull();
            assertThat(((WorkflowResultResponse) w.result).outcome()).isEqualTo("DONE");
            assertThat(fixture.recordRow(rec).get("trang_thai")).isEqualTo("HOAN_THANH");
            assertThat(fixture.labRow(lab).get("trang_thai")).isEqualTo("HOAN_THANH");
        });
    }

    @Test
    void d2_childWritersAfterACommittedCompleteAreRejectedAndWriteNothing() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "D2", "cd");
            List<Integer> pres = fixture.prescription(ids, rec, 3);
            JsonNode body = currentContent(rec);
            Actor w1 = preloaded(run, "it-mw-d2-lab", doctorUser, User.Role.BAC_SI, preloadRecord(rec), () -> {
                labs.create(labRequest(rec, ids.s10()));
                return null;
            });
            Actor w2 = preloaded(run, "it-mw-d2-pres", doctorUser, User.Role.BAC_SI, preloadRecord(rec), () -> {
                PrescriptionRequest request = new PrescriptionRequest();
                request.setMedicalRecordId(rec);
                return prescriptions.create(request);
            });
            Actor w3 = preloaded(run, "it-mw-d2-detail", doctorUser, User.Role.BAC_SI,
                    () -> entityManager.find(PrescriptionDetail.class, pres.get(1)).getQuantity(), () -> {
                        PresDetailRequest request = new PresDetailRequest();
                        request.setId(pres.get(1));
                        request.setMedicineId(ids.medicineId());
                        request.setQuantity(9);
                        return prescriptions.updateDetail(request);
                    });
            Actor h = holdAfter(run, "it-mw-d2-h", doctorUser, User.Role.BAC_SI, () -> records.complete(rec, body));
            for (Actor w : List.of(w1, w2, w3)) {
                w.go.countDown();
            }
            for (Actor w : List.of(w1, w2, w3)) {
                assertBlockedOnRowLock(w, "record", rec);
            }
            finish(run, h);

            for (Actor w : List.of(w1, w2, w3)) {
                assertThat(code(w.error)).as(w.getName()).isEqualTo(ErrorCode.MR_COMPLETED);
            }
            assertThat(fixture.recordRow(rec).get("trang_thai")).isEqualTo("HOAN_THANH");
            assertThat(fixture.labsOfRecord(rec)).as("không có chỉ định mới sau hoàn tất").isEmpty();
            assertThat(fixture.prescriptionsOfRecord(rec)).isEqualTo(1);
            assertThat(fixture.detailQuantity(pres.get(1))).as("chi tiết đơn không bị sửa").isEqualTo(3);
        });
    }

    @Test
    void d4_resultDetailWriterAfterACommittedCompleteIsRejectedAndValueKept() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.CHO_XET_NGHIEM, null, "D4", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.HOAN_THANH, ids.lab1(), null);
            Integer detail = fixture.resultDetail(fixture.result(lab), "5");
            JsonNode body = currentContent(rec);
            Actor w = preloaded(run, "it-mw-d4-w", ids.userOf(ids.lab1()), User.Role.BAC_SI,
                    () -> entityManager.find(LabResultDetail.class, detail).getValue(), () -> {
                        ResultDetailRequest request = new ResultDetailRequest();
                        request.setId(detail);
                        request.setValue("9");
                        labs.updateResultDetail(request);
                        return null;
                    });
            assertThat(w.preloadResult).isEqualTo("5");
            Actor h = holdAfter(run, "it-mw-d4-h", ids.userOf(ids.doctorA()), User.Role.BAC_SI, () -> records.complete(rec, body));
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(((WorkflowResultResponse) h.result).outcome()).isEqualTo("DONE");
            assertThat(code(w.error)).isEqualTo(ErrorCode.MR_COMPLETED);
            assertThat(fixture.recordRow(rec).get("trang_thai")).isEqualTo("HOAN_THANH");
            assertThat(fixture.resultDetailValue(detail)).as("chỉ số không bị sửa sau hoàn tất").isEqualTo("5");
        });
    }

    @Test
    void d3_completeAfterACommittedNewLabIsLabsPending() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "D3", "cd");
            JsonNode body = currentContent(rec);
            Actor w = preloaded(run, "it-mw-d3-w", doctorUser, User.Role.BAC_SI, preloadLabsOf(rec),
                    () -> records.complete(rec, body));
            assertThat(w.preloadResult).as("snapshot trước: chưa có chỉ định").isEqualTo(List.of());
            Actor h = holdAfter(run, "it-mw-d3-h", doctorUser, User.Role.BAC_SI, () -> {
                labs.create(labRequest(rec, ids.s10()));
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.MR_LABS_PENDING);
            assertThat(fixture.recordRow(rec).get("trang_thai")).isEqualTo("DANG_KHAM");
            assertThat(fixture.labsOfRecord(rec)).singleElement()
                    .satisfies(l -> assertThat(l.get("trang_thai")).isEqualTo("CHO_THUC_HIEN"));
        });
    }

    // ================================================================ L. MW-LAB-DUPLICATE-1 (CHUẨN BỊ, CHƯA CHẠY)

    private long chargeLinesOf(Integer invoiceId, Integer planId) {
        return jdbcTemplate.queryForObject("select count(*) from chi_tiet_hoa_don where id_hoa_don = ? and id_dich_vu = ?",
                Long.class, invoiceId, planId);
    }

    private BigDecimal invoiceTotalOf(Integer invoiceId) {
        return jdbcTemplate.queryForObject("select tong_tien from hoa_don_thanh_toan where id_hoa_don = ?", BigDecimal.class, invoiceId);
    }

    /**
     * Hai yêu cầu tạo CÙNG phiếu–dịch vụ: W nạp trước (snapshot chưa có chỉ định), H tạo chỉ định và giữ trước commit, W chờ khóa
     * phiếu; sau khi H commit W phải thấy chỉ định đã commit (đọc khóa hiện hành, không theo snapshot) → 409 LAB_409_DUPLICATE.
     * Tiêu chí: một thành công, một 409, ĐÚNG MỘT chỉ định và MỘT dòng phí; tổng hóa đơn chỉ cộng một lần.
     */
    @Test
    void l1_twoConcurrentCreatesOfTheSameServiceYieldOneLabAndOneCharge() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "L1", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            BigDecimal total0 = invoiceTotalOf(invoice);
            Actor w = preloaded(run, "it-mw-l1-w", doctorUser, User.Role.BAC_SI, preloadLabsOf(rec), () -> {
                labs.create(labRequest(rec, ids.s10()));
                return null;
            });
            assertThat(w.preloadResult).as("snapshot trước: chưa có chỉ định").isEqualTo(List.of());
            Actor h = holdAfter(run, "it-mw-l1-h", doctorUser, User.Role.BAC_SI, () -> {
                labs.create(labRequest(rec, ids.s10()));
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.LAB_DUPLICATE);
            assertThat(fixture.labsOfRecord(rec)).as("đúng một chỉ định").hasSize(1);
            assertThat(chargeLinesOf(invoice, ids.s10())).as("đúng một dòng phí").isEqualTo(1);
            assertThat(invoiceTotalOf(invoice)).as("tổng chỉ cộng một lần").isEqualByComparingTo(total0.add(new BigDecimal("50000")));
        });
    }

    /** Gói thêm thủ công có thành phần trùng chỉ định vừa commit → 409; không thêm chỉ định hay dòng phí cho gói. */
    @Test
    void l2_packageOverlappingACommittedLabIsRejectedAfterWaiting() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "L2", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Actor w = preloaded(run, "it-mw-l2-w", doctorUser, User.Role.BAC_SI, preloadLabsOf(rec), () -> {
                labs.create(labRequest(rec, ids.p20()));      // p20 chứa {s10}
                return null;
            });
            Actor h = holdAfter(run, "it-mw-l2-h", doctorUser, User.Role.BAC_SI, () -> {
                labs.create(labRequest(rec, ids.s10()));
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.LAB_DUPLICATE);
            assertThat(fixture.labsOfRecord(rec)).hasSize(1);
            assertThat(chargeLinesOf(invoice, ids.p20())).isZero();
            assertThat(chargeLinesOf(invoice, ids.s10())).isEqualTo(1);
        });
    }

    /**
     * Dữ liệu CŨ đã trùng (chèn trực tiếp, mô phỏng trước bản vá): đọc chi tiết không lỗi (trước đây truy vấn Optional theo
     * (phiếu, dịch vụ) ném lỗi → 500), dòng phí được đánh dấu xung đột, danh sách cấp phiếu đủ hai chỉ định; xóa bị từ chối
     * mà không ghi gì (số chỉ định, số dòng phí, tổng hóa đơn giữ nguyên).
     */
    @Test
    void l3_legacyDuplicateDataIsReadableAndDeleteIsRejectedWithoutWrites() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "L3", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Integer labA = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            Integer labB = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.HOAN_THANH, ids.lab1(), null);
            jdbcTemplate.update("insert into chi_tiet_hoa_don (id_hoa_don, id_dich_vu, phi_dich_vu, so_tien_thanh_toan, trang_thai, mo_ta)"
                    + " values (?, ?, 50000, 0, 'CHUA_THANH_TOAN', 'IT L3')", invoice, ids.s10());
            jdbcTemplate.update("update hoa_don_thanh_toan set tong_tien = 50000 where id_hoa_don = ?", invoice);

            actAs(ids.userOf(ids.doctorA()), User.Role.BAC_SI);
            com.dcm.demo.dto.response.MedicalResponse detail = records.detail(rec);

            assertThat(detail.getLabOrders()).extracting(l -> l.getId()).containsExactly(labA, labB);
            assertThat(detail.getInvoiceDetailsResponse()).singleElement().satisfies(line -> {
                assertThat(line.getSingleLab()).isNull();
                assertThat(line.isLabLinkConflict()).isTrue();
                assertThat(line.getTypeService()).isEqualTo("SINGLE");
            });

            assertThat(code(catchThrowable(() -> labs.delete(labA)))).isEqualTo(ErrorCode.LAB_UNRECONCILED);
            assertThat(fixture.labsOfRecord(rec)).hasSize(2);
            assertThat(chargeLinesOf(invoice, ids.s10())).isEqualTo(1);
            assertThat(invoiceTotalOf(invoice)).isEqualByComparingTo("50000");
        });
    }

    /** fix1: chèn trực tiếp một dòng phí (hóa đơn của ca) và trả id dòng. */
    private Integer insertChargeLine(Integer invoiceId, Integer planId, String fee, String paid, String status) {
        jdbcTemplate.update("insert into chi_tiet_hoa_don (id_hoa_don, id_dich_vu, phi_dich_vu, so_tien_thanh_toan, trang_thai, mo_ta)"
                + " values (?, ?, ?, ?, ?, 'IT L-DEL')", invoiceId, planId, new BigDecimal(fee), new BigDecimal(paid), status);
        return jdbcTemplate.queryForObject("select max(id) from chi_tiet_hoa_don where id_hoa_don = ? and id_dich_vu = ?",
                Integer.class, invoiceId, planId);
    }

    private long rowsWhere(String table, String idColumn, Integer id) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where " + idColumn + " = ?", Long.class, id);
    }

    private Map<String, Object> chargeRow(Integer lineId) {
        return jdbcTemplate.queryForMap("select phi_dich_vu, so_tien_thanh_toan, trang_thai, id_dich_vu from chi_tiet_hoa_don where id = ?", lineId);
    }

    /**
     * fix1 — XÓA HỢP LỆ: phiếu có chỉ định s10 (50.000, chưa thu) và chỉ định s40 đã hoàn tất, đã thu (40.000); hóa đơn tổng 90.000,
     * đã thu 40.000. Xóa chỉ định s10 → đúng chỉ định và đúng dòng phí s10 mất; chỉ định/dòng s40 còn nguyên giá trị; tổng giảm
     * đúng một lần (còn 40.000), số đã thu giữ nguyên.
     */
    @Test
    void l4_validDeleteRemovesTheExactLabAndChargeLineAndKeepsEverythingElse() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "L4", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Integer targetLab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            Integer keptLab = fixture.lab(rec, ids.s40(), LabOrder.TestStatus.HOAN_THANH, ids.lab1(), null);
            jdbcTemplate.update("update chi_dinh_xet_nghiem set gia = 50000 where id_chi_dinh = ?", targetLab);
            jdbcTemplate.update("update chi_dinh_xet_nghiem set gia = 40000 where id_chi_dinh = ?", keptLab);
            Integer targetLine = insertChargeLine(invoice, ids.s10(), "50000", "0", "CHUA_THANH_TOAN");
            Integer keptLine = insertChargeLine(invoice, ids.s40(), "40000", "40000", "DA_THANH_TOAN");
            jdbcTemplate.update("update hoa_don_thanh_toan set tong_tien = 90000, so_tien_thanh_toan = 40000 where id_hoa_don = ?", invoice);

            actAs(ids.userOf(ids.doctorA()), User.Role.BAC_SI);
            labs.delete(targetLab);

            assertThat(rowsWhere("chi_dinh_xet_nghiem", "id_chi_dinh", targetLab)).as("đúng chỉ định bị xóa").isZero();
            assertThat(rowsWhere("chi_tiet_hoa_don", "id", targetLine)).as("đúng dòng phí bị xóa").isZero();
            assertThat(rowsWhere("chi_dinh_xet_nghiem", "id_chi_dinh", keptLab)).isEqualTo(1);
            Map<String, Object> kept = chargeRow(keptLine);
            assertThat((BigDecimal) kept.get("phi_dich_vu")).isEqualByComparingTo("40000");
            assertThat((BigDecimal) kept.get("so_tien_thanh_toan")).isEqualByComparingTo("40000");
            assertThat(kept.get("trang_thai")).isEqualTo("DA_THANH_TOAN");
            assertThat(invoiceTotalOf(invoice)).as("tổng giảm đúng một lần").isEqualByComparingTo("40000");
            assertThat(jdbcTemplate.queryForObject("select so_tien_thanh_toan from hoa_don_thanh_toan where id_hoa_don = ?",
                    BigDecimal.class, invoice)).as("số đã thu giữ nguyên").isEqualByComparingTo("40000");
        });
    }

    /**
     * fix1 — XÓA HỢP LỆ với SNAPSHOT CŨ: W nạp trước (plain read) chỉ định và dòng phí của phiếu rồi chờ khóa phiếu; H tạo chỉ định
     * s40 (thêm dòng phí 40.000, tổng 50.000 → 90.000) và commit. W phải đối soát trên bản đọc khóa (thấy cả s40): xóa đúng chỉ định
     * và dòng phí s10, giữ nguyên chỉ định/dòng s40, tổng 40.000. Nếu dùng snapshot/collection cũ, tổng các dòng (50.000) khác tổng
     * hóa đơn (90.000) và lệnh bị từ chối nhầm.
     */
    @Test
    void l5_validDeleteAfterWaitingReconcilesOnTheLockedReadsNotTheOldSnapshot() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "L5", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Integer targetLab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            jdbcTemplate.update("update chi_dinh_xet_nghiem set gia = 50000 where id_chi_dinh = ?", targetLab);
            Integer targetLine = insertChargeLine(invoice, ids.s10(), "50000", "0", "CHUA_THANH_TOAN");
            jdbcTemplate.update("update hoa_don_thanh_toan set tong_tien = 50000 where id_hoa_don = ?", invoice);

            Actor w = preloaded(run, "it-mw-l5-w", doctorUser, User.Role.BAC_SI, () -> {
                int lines = entityManager.createQuery("select d from InvoiceDetail d where d.invoice.id = :i",
                        com.dcm.demo.model.InvoiceDetail.class).setParameter("i", invoice).getResultList().size();
                int labCount = entityManager.createQuery("select l from LabOrder l where l.medicalRecord.id = :r", LabOrder.class)
                        .setParameter("r", rec).getResultList().size();
                return List.of(lines, labCount);
            }, () -> {
                labs.delete(targetLab);
                return null;
            });
            assertThat(w.preloadResult).as("snapshot trước: một dòng phí, một chỉ định").isEqualTo(List.of(1, 1));
            Actor h = holdAfter(run, "it-mw-l5-h", doctorUser, User.Role.BAC_SI, () -> {
                labs.create(labRequest(rec, ids.s40()));
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(w.error).as("xóa hợp lệ trên dữ liệu đã commit của H, không bị từ chối nhầm").isNull();
            assertThat(rowsWhere("chi_dinh_xet_nghiem", "id_chi_dinh", targetLab)).isZero();
            assertThat(rowsWhere("chi_tiet_hoa_don", "id", targetLine)).isZero();
            assertThat(fixture.labsOfRecord(rec)).as("còn đúng chỉ định s40 do H tạo").hasSize(1);
            assertThat(chargeLinesOf(invoice, ids.s40())).isEqualTo(1);
            assertThat(chargeLinesOf(invoice, ids.s10())).isZero();
            assertThat(invoiceTotalOf(invoice)).as("50.000 + 40.000 − 50.000, giảm đúng một lần").isEqualByComparingTo("40000");
        });
    }

    // ================================================================ M. MW-CASH-PAYMENT-F2 (CHUẨN BỊ, CHƯA CHẠY)

    private static com.dcm.demo.dto.request.PaymentRequest cash(Integer recordId, String amount, Integer... serviceIds) {
        com.dcm.demo.dto.request.PaymentRequest request = new com.dcm.demo.dto.request.PaymentRequest();
        request.setMedicalRecordId(recordId);
        request.setHealthPlanIds(List.of(serviceIds));
        request.setTotalAmount(Integer.valueOf(amount));
        return request;
    }

    private Map<String, Object> invoiceRow(Integer invoiceId) {
        return jdbcTemplate.queryForMap("select tong_tien, so_tien_thanh_toan, trang_thai from hoa_don_thanh_toan where id_hoa_don = ?",
                invoiceId);
    }

    private void invoiceTotals(Integer invoiceId, String total, String paid) {
        jdbcTemplate.update("update hoa_don_thanh_toan set tong_tien = ?, so_tien_thanh_toan = ?, trang_thai = 'THANH_TOAN_MOT_PHAN'"
                + " where id_hoa_don = ?", new BigDecimal(total), new BigDecimal(paid), invoiceId);
    }

    /** W: nạp trước (đọc thường) trạng thái các dòng phí của hóa đơn — snapshot trước khi chờ khóa phiếu. */
    private Callable<Object> preloadLineStates(Integer invoiceId) {
        return () -> entityManager.createQuery("select d.status from InvoiceDetail d where d.invoice.id = :i order by d.id",
                        com.dcm.demo.model.InvoiceDetail.Status.class).setParameter("i", invoiceId).getResultList()
                .stream().map(Enum::name).toList();
    }

    /**
     * Hai yêu cầu thu CÙNG dòng (bấm hai lần / hai quầy): W nạp trước thấy dòng chưa thu rồi chờ khóa phiếu; H thu và giữ trước
     * commit. Sau khi H commit, W phải quyết định trên dòng đọc khóa (đã thu) → 409 PAY_409_ALREADY_PAID. Tiêu chí: đã thu cấp hóa
     * đơn chỉ cộng MỘT lần, dòng DA_THANH_TOAN/TIEN_MAT, trạng thái hóa đơn DA_THANH_TOAN; không deadlock.
     */
    @Test
    void m1_twoConcurrentCashPaymentsOfTheSameLineCollectOnce() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "M1", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Integer line = insertChargeLine(invoice, ids.s10(), "50000", "0", "CHUA_THANH_TOAN");
            invoiceTotals(invoice, "50000", "0");

            Actor w = preloaded(run, "it-mw-m1-w", ids.staffUser(), User.Role.LE_TAN, preloadLineStates(invoice), () -> {
                records.payCash(cash(rec, "50000", ids.s10()));
                return null;
            });
            assertThat(w.preloadResult).as("snapshot trước: dòng chưa thu").isEqualTo(List.of("CHUA_THANH_TOAN"));
            Actor h = holdAfter(run, "it-mw-m1-h", ids.staffUser(), User.Role.LE_TAN, () -> {
                records.payCash(cash(rec, "50000", ids.s10()));
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.PAY_ALREADY_PAID);
            Map<String, Object> row = chargeRow(line);
            assertThat((BigDecimal) row.get("so_tien_thanh_toan")).isEqualByComparingTo("50000");
            assertThat(row.get("trang_thai")).isEqualTo("DA_THANH_TOAN");
            assertThat(jdbcTemplate.queryForObject("select phuong_thuc_thanh_toan from chi_tiet_hoa_don where id = ?", String.class, line))
                    .isEqualTo("TIEN_MAT");
            Map<String, Object> inv = invoiceRow(invoice);
            assertThat((BigDecimal) inv.get("so_tien_thanh_toan")).as("đã thu cộng đúng một lần").isEqualByComparingTo("50000");
            assertThat((BigDecimal) inv.get("tong_tien")).isEqualByComparingTo("50000");
            assertThat(inv.get("trang_thai")).isEqualTo("DA_THANH_TOAN");
        });
    }

    /**
     * Thu tiền (H, giữ) trước, xóa chỉ định cùng dịch vụ (W, nạp trước dòng chưa thu) sau: W chờ khóa phiếu rồi thấy dòng đã thu
     * → 409 LAB_409_PAID; chỉ định và dòng phí còn nguyên, tổng không đổi, đã thu = 50.000.
     */
    @Test
    void m2_deleteWaitingOnACommittedCashPaymentIsRejectedAsPaid() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "M2", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            jdbcTemplate.update("update chi_dinh_xet_nghiem set gia = 50000 where id_chi_dinh = ?", lab);
            Integer line = insertChargeLine(invoice, ids.s10(), "50000", "0", "CHUA_THANH_TOAN");
            invoiceTotals(invoice, "50000", "0");

            Actor w = preloaded(run, "it-mw-m2-w", doctorUser, User.Role.BAC_SI, preloadLineStates(invoice), () -> {
                labs.delete(lab);
                return null;
            });
            Actor h = holdAfter(run, "it-mw-m2-h", ids.staffUser(), User.Role.LE_TAN, () -> {
                records.payCash(cash(rec, "50000", ids.s10()));
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.LAB_PAID);
            assertThat(rowsWhere("chi_dinh_xet_nghiem", "id_chi_dinh", lab)).isEqualTo(1);
            assertThat(rowsWhere("chi_tiet_hoa_don", "id", line)).isEqualTo(1);
            Map<String, Object> inv = invoiceRow(invoice);
            assertThat((BigDecimal) inv.get("tong_tien")).isEqualByComparingTo("50000");
            assertThat((BigDecimal) inv.get("so_tien_thanh_toan")).isEqualByComparingTo("50000");
        });
    }

    /**
     * Chiều ngược lại: xóa chỉ định (H, giữ) trước, thu tiền dịch vụ đó (W, nạp trước dòng chưa thu) sau: W thấy dòng không còn
     * → 409 PAY_409_STALE, không cộng đã thu; tổng chỉ giảm một lần do xóa (90.000 → 40.000), dòng s40 giữ nguyên chưa thu.
     */
    @Test
    void m3_cashPaymentWaitingOnACommittedLabDeleteIsStaleAndCollectsNothing() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer doctorUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "M3", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            jdbcTemplate.update("update chi_dinh_xet_nghiem set gia = 50000 where id_chi_dinh = ?", lab);
            Integer line = insertChargeLine(invoice, ids.s10(), "50000", "0", "CHUA_THANH_TOAN");
            Integer kept = insertChargeLine(invoice, ids.s40(), "40000", "0", "CHUA_THANH_TOAN");
            invoiceTotals(invoice, "90000", "0");

            Actor w = preloaded(run, "it-mw-m3-w", ids.staffUser(), User.Role.LE_TAN, preloadLineStates(invoice), () -> {
                records.payCash(cash(rec, "50000", ids.s10()));
                return null;
            });
            Actor h = holdAfter(run, "it-mw-m3-h", doctorUser, User.Role.BAC_SI, () -> {
                labs.delete(lab);
                return null;
            });
            w.go.countDown();
            assertBlockedOnRowLock(w, "record", rec);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.PAY_STALE);
            assertThat(rowsWhere("chi_tiet_hoa_don", "id", line)).isZero();
            Map<String, Object> keptRow = chargeRow(kept);
            assertThat(keptRow.get("trang_thai")).isEqualTo("CHUA_THANH_TOAN");
            assertThat((BigDecimal) keptRow.get("so_tien_thanh_toan")).isEqualByComparingTo("0");
            Map<String, Object> inv = invoiceRow(invoice);
            assertThat((BigDecimal) inv.get("tong_tien")).as("tổng giảm đúng một lần do xóa").isEqualByComparingTo("40000");
            assertThat((BigDecimal) inv.get("so_tien_thanh_toan")).as("không thu gì").isEqualByComparingTo("0");
        });
    }

    /**
     * Dữ liệu CŨ trùng: hai dòng phí s10 chưa thu trên cùng hóa đơn (chèn trực tiếp). Thu theo id dịch vụ (một lần hoặc lặp id
     * như dashboard gửi) → 409 PAY_409_AMBIGUOUS; không dòng nào đổi, đã thu/trạng thái hóa đơn giữ nguyên, không dọn dữ liệu.
     */
    @Test
    void m4_legacyDuplicateChargeLinesAreAmbiguousAndNothingIsCollected() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "M4", "cd");
            Integer invoice = fixture.invoiceOf(rec);
            Integer first = insertChargeLine(invoice, ids.s10(), "50000", "0", "CHUA_THANH_TOAN");
            Integer second = insertChargeLine(invoice, ids.s10(), "50000", "0", "CHUA_THANH_TOAN");
            invoiceTotals(invoice, "100000", "0");

            actAs(ids.staffUser(), User.Role.LE_TAN);
            assertThat(code(catchThrowable(() -> records.payCash(cash(rec, "50000", ids.s10()))))).isEqualTo(ErrorCode.PAY_AMBIGUOUS);
            assertThat(code(catchThrowable(() -> records.payCash(cash(rec, "100000", ids.s10(), ids.s10())))))
                    .isEqualTo(ErrorCode.PAY_AMBIGUOUS);

            for (Integer lineId : List.of(first, second)) {
                Map<String, Object> row = chargeRow(lineId);
                assertThat(row.get("trang_thai")).isEqualTo("CHUA_THANH_TOAN");
                assertThat((BigDecimal) row.get("so_tien_thanh_toan")).isEqualByComparingTo("0");
            }
            Map<String, Object> inv = invoiceRow(invoice);
            assertThat((BigDecimal) inv.get("so_tien_thanh_toan")).isEqualByComparingTo("0");
            assertThat(inv.get("trang_thai")).isEqualTo("THANH_TOAN_MOT_PHAN");
        });
    }

    // ================================================================ E. đổi bác sĩ – writer của bác sĩ cũ

    @Test
    void e_reassignWhileTheOldDoctorWaitsRejectsTheOldDoctorAndLetsTheNewOneWrite() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer oldUser = ids.userOf(ids.doctorA());
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "E", "cd0");
            String v0 = versionOf(rec);
            Actor w1 = preloaded(run, "it-mw-e-draft", oldUser, User.Role.BAC_SI, preloadRecord(rec),
                    () -> records.draft(rec, content("kham cu", "cd cu", "kh cu", v0)));
            Actor w2 = preloaded(run, "it-mw-e-lab", oldUser, User.Role.BAC_SI, preloadRecord(rec), () -> {
                labs.create(labRequest(rec, ids.s10()));
                return null;
            });
            ObjectNode reassign = JSON.createObjectNode().put("doctorId", ids.doctorB()).put("expectedDoctorId", ids.doctorA());
            Actor h = holdAfter(run, "it-mw-e-h", ids.adminUser(), User.Role.ADMIN, () -> records.reassign(rec, reassign));
            w1.go.countDown();
            w2.go.countDown();
            assertBlockedOnRowLock(w1, "record", rec);
            assertBlockedOnRowLock(w2, "record", rec);
            finish(run, h);

            assertThat(code(w1.error)).isEqualTo(ErrorCode.MR_FORBIDDEN);
            assertThat(code(w2.error)).isEqualTo(ErrorCode.MR_FORBIDDEN);
            assertThat(integer(fixture.recordRow(rec).get("id_bac_si"))).isEqualTo(ids.doctorB());
            assertThat(fixture.clinicalContent(rec).get(2)).isEqualTo("cd0");
            assertThat(fixture.labsOfRecord(rec)).isEmpty();

            // bác sĩ mới nhận nháp và ghi được bằng phiên bản hiện hành
            actAs(ids.userOf(ids.doctorB()), User.Role.BAC_SI);
            WorkflowResultResponse done = records.draft(rec, content("kham moi", "cd moi", "kh moi", versionOf(rec)));
            assertThat(done.outcome()).isEqualTo("DONE");
            assertThat(fixture.clinicalContent(rec).get(2)).isEqualTo("cd moi");
        });
    }

    /**
     * LOCK-FIX-2 — đổi bác sĩ khi KHOA CỦA BÁC SĨ ĐÍCH đổi sau snapshot: ADMIN nạp trước bác sĩ B (khoa X) và phiếu (dịch vụ s10,
     * khoa X); kết nối độc lập commit B sang "không khoa"; đổi A→B → 409 khác khoa theo căn cứ hiện hành, phiếu giữ bác sĩ A.
     * Đối chứng: đổi A→L1 (vẫn khoa X) được.
     */
    @Test
    void e2_reassignUsesTheTargetsCurrentDepartmentNotThePreloadedOne() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, ids.s10(), "E2", "cd");
            ObjectNode toB = JSON.createObjectNode().put("doctorId", ids.doctorB()).put("expectedDoctorId", ids.doctorA());
            Actor w = preloaded(run, "it-mw-e2-w", ids.adminUser(), User.Role.ADMIN, () -> {
                Doctor target = entityManager.find(Doctor.class, ids.doctorB());
                MedicalRecord r = entityManager.find(MedicalRecord.class, rec);
                return List.of(target.getDepartment().getId(), r.getHealthPlan().getRoom().getDepartment().getId());
            }, () -> records.reassign(rec, toB));
            assertThat(w.preloadResult).isEqualTo(List.of(ids.departmentId(), ids.departmentId()));
            jdbcTemplate.update("UPDATE bac_si SET id_khoa = NULL WHERE id_bac_si = ?", ids.doctorB());
            w.go.countDown();
            finish(run);

            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(code(w.error)).as("lỗi thực tế: " + w.error).isEqualTo(ErrorCode.MR_DOCTOR_DEPARTMENT);
            soft.assertThat(integer(fixture.recordRow(rec).get("id_bac_si"))).as("phiếu giữ bác sĩ A").isEqualTo(ids.doctorA());
            actAs(ids.adminUser(), User.Role.ADMIN);
            ObjectNode toL1 = JSON.createObjectNode().put("doctorId", ids.lab1()).put("expectedDoctorId", ids.doctorA());
            soft.assertThat(records.reassign(rec, toL1).outcome()).as("đối chứng: bác sĩ cùng khoa").isEqualTo("DONE");
            soft.assertThat(integer(fixture.recordRow(rec).get("id_bac_si"))).isEqualTo(ids.lab1());
            soft.assertAll();
        });
    }

    /**
     * LOCK-FIX-2 — đổi người thực hiện khi KHOA CỦA NGƯỜI ĐÍCH đổi sau snapshot: bác sĩ khám A nạp trước L2 (khoa X) và chỉ
     * định (dịch vụ s10, khoa X); kết nối độc lập commit L2 sang "không khoa"; đổi sang L2 → 409 khác khoa, chỉ định không
     * đổi. Đối chứng: đổi sang L1 (vẫn khoa X) được.
     */
    @Test
    void e3_performerChangeUsesTheTargetsCurrentDepartmentNotThePreloadedOne() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.CHO_XET_NGHIEM, null, "E3", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            Actor w = preloaded(run, "it-mw-e3-w", ids.userOf(ids.doctorA()), User.Role.BAC_SI, () -> {
                Doctor target = entityManager.find(Doctor.class, ids.lab2());
                LabOrder l = entityManager.find(LabOrder.class, lab);
                return List.of(target.getDepartment().getId(), l.getHealthPlan().getRoom().getDepartment().getId());
            }, () -> {
                labs.updatePerformer(performerChange(lab, ids.lab2()));
                return null;
            });
            assertThat(w.preloadResult).isEqualTo(List.of(ids.departmentId(), ids.departmentId()));
            jdbcTemplate.update("UPDATE bac_si SET id_khoa = NULL WHERE id_bac_si = ?", ids.lab2());
            w.go.countDown();
            finish(run);

            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(code(w.error)).as("lỗi thực tế: " + w.error).isEqualTo(ErrorCode.MR_DOCTOR_DEPARTMENT);
            soft.assertThat(fixture.labRow(lab).get("id_bac_si_thuc_hien")).as("chỉ định không đổi người thực hiện").isNull();
            actAs(ids.userOf(ids.doctorA()), User.Role.BAC_SI);
            labs.updatePerformer(performerChange(lab, ids.lab1()));
            soft.assertThat(integer(fixture.labRow(lab).get("id_bac_si_thuc_hien"))).as("đối chứng: người cùng khoa").isEqualTo(ids.lab1());
            soft.assertAll();
        });
    }

    private static LabOrderRequest performerChange(Integer labId, Integer performerId) {
        LabOrderRequest request = new LabOrderRequest();
        request.setId(labId);
        request.setPerformingDoctorId(performerId);
        return request;
    }

    // ================================================================ F. ghép hóa đơn (trạng thái hợp schema)

    @Test
    void f_directCreateWithAnAlreadyLinkedInvoiceWritesNothingInLockOrder() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer ownRecord = fixture.record(ids, 0, ids.doctorA(), RecordStatus.HOAN_THANH, null, "F0", "cd");
            Integer otherRecord = fixture.record(ids, 1, ids.doctorA(), RecordStatus.HOAN_THANH, null, "F1", "cd");
            Integer ownInvoice = fixture.invoiceOf(ownRecord);
            Integer otherInvoice = fixture.invoiceOf(otherRecord);
            actAs(ids.staffUser(), User.Role.LE_TAN);
            for (Integer invoice : List.of(ownInvoice, otherInvoice)) {
                Throwable error = catchThrowable(() -> records.createDirect(direct(ids.patient(0), ids.doctorA(), 0, invoice)));
                assertThat(code(error)).as("hóa đơn " + invoice).isEqualTo(ErrorCode.MR_INVOICE_LINKED);
            }
            assertThat(fixture.recordsOfPatient(ids.patient(0))).hasSize(1);
            assertThat(fixture.invoicesOfPatient(ids.patient(0))).singleElement()
                    .satisfies(i -> assertThat(integer(i.get("id_phieu_kham"))).isEqualTo(ownRecord));
            assertThat(fixture.invoicesOfPatient(ids.patient(1))).singleElement()
                    .satisfies(i -> assertThat(integer(i.get("id_phieu_kham"))).isEqualTo(otherRecord));
            assertThat(probe.exitSequence(Thread.currentThread().getName())).startsWith(
                    "doctor:" + ids.doctorA(), "patient:" + ids.patient(0), "invoice:" + ownInvoice);
        });
    }

    // ================================================================ G. xóa bệnh nhân – tạo phiếu

    @Test
    void g1_deleteAfterACommittedDirectCreateSeesTheNewRecord() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(1);
            Actor w = preloaded(run, "it-mw-g1-w", ids.staffUser(), User.Role.LE_TAN, () -> {
                entityManager.find(Patient.class, patient);
                return ((Number) entityManager.createNativeQuery("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan = ?")
                        .setParameter(1, patient).getSingleResult()).intValue();
            }, () -> {
                patientGuard.delete(patient);
                return null;
            });
            assertThat(w.preloadResult).as("snapshot trước: chưa có phiếu").isEqualTo(0);
            Actor h = holdAfter(run, "it-mw-g1-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> records.createDirect(direct(patient, ids.doctorA(), 0, null)));
            w.go.countDown();
            assertBlockedOnRowLock(w, "patient", patient);
            finish(run, h);

            assertThat(code(w.error)).isEqualTo(ErrorCode.PATIENT_HAS_RECORDS);
            assertThat(fixture.patientExists(patient)).isTrue();
            assertThat(fixture.recordsOfPatient(patient)).hasSize(1);
        });
    }

    /**
     * Tạo phiếu chờ khóa bệnh nhân đang bị xóa. W1 đã NẠP entity bệnh nhân trước (persistence context), W2 không nạp. Kỳ
     * vọng hợp đồng: cả hai nhận MR_404_PATIENT, không ghi. IT-R (28/10) bắt lỗi production: W1 nhận
     * {@code OptimisticLockException} (find có khóa trên entity đang quản lý mà dòng đã xóa) → LOCK-FIX-1 khóa đúng dòng mục
     * tiêu trước khi nâng khóa entity. LOCK-FIX-1 cũng kiểm ĐỘC LẬP (soft assertion) kết quả W1, W2 và trạng thái DB trước
     * cleanup, gồm oracle "không ghi" toàn bảng (phiếu, hóa đơn, chi tiết hóa đơn, chỉ định), để một assertion lỗi không che
     * các kết quả còn lại.
     */
    @Test
    void g2_directCreateWaitingOnADeletedPatientFindsNoPatientAndWritesNothing() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(2);
            Map<String, Long> footprintBefore = fixture.writeFootprint();
            Actor h = holdAfter(run, "it-mw-g2-h", ids.staffUser(), User.Role.LE_TAN, () -> {
                patientGuard.delete(patient);
                return null;
            });
            Actor w1 = actor(run, "it-mw-g2-pre", ids.staffUser(), User.Role.LE_TAN, true,
                    () -> entityManager.find(Patient.class, patient) != null,
                    () -> records.createDirect(direct(patient, ids.doctorA(), 0, null)), false);
            w1.start();
            w1.awaitPreloaded();
            assertThat(w1.preloadResult).as("bản nạp trước còn thấy bệnh nhân (chưa commit xóa)").isEqualTo(true);
            w1.go.countDown();
            assertBlockedOnRowLock(w1, "patient", patient);
            // W2 không nạp trước; bị chặn ở khóa bác sĩ do W1 đang giữ (thứ tự bác sĩ → bệnh nhân)
            Actor w2 = actor(run, "it-mw-g2-plain", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> records.createDirect(direct(patient, ids.doctorA(), 0, null)), false);
            w2.start();
            assertBlockedOnRowLock(w2, "doctor", ids.doctorA());
            finish(run, h);

            // mọi luồng đã dừng; đọc DB độc lập TRƯỚC cleanup, kiểm từng kết quả độc lập
            Map<String, Long> footprintAfter = fixture.writeFootprint();
            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(code(w1.error)).as("W1 (đã nạp trước) — lỗi thực tế: " + w1.error).isEqualTo(ErrorCode.MR_PATIENT_NOT_FOUND);
            soft.assertThat(w1.result).as("W1 không tạo phiếu").isNull();
            soft.assertThat(code(w2.error)).as("W2 (không nạp trước) — lỗi thực tế: " + w2.error).isEqualTo(ErrorCode.MR_PATIENT_NOT_FOUND);
            soft.assertThat(w2.result).as("W2 không tạo phiếu").isNull();
            soft.assertThat(fixture.patientExists(patient)).as("bệnh nhân đã bị xóa").isFalse();
            soft.assertThat(fixture.recordsOfPatient(patient)).as("không phiếu của bệnh nhân").isEmpty();
            soft.assertThat(fixture.invoicesOfPatient(patient)).as("không hóa đơn của bệnh nhân").isEmpty();
            soft.assertThat(footprintAfter).as("không ghi phiếu/hóa đơn/chi tiết hóa đơn/chỉ định nào (toàn bảng)").isEqualTo(footprintBefore);
            soft.assertAll();
        });
    }

    @Test
    void g3_deleteWaitsForD8ReceptionHoldingThePatientAndSeesItsRecord() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(3);
            Integer appointment = fixture.appointment(ids, 3, ids.doctorA(), LocalDate.now(ClockConfig.CLINIC_ZONE),
                    LocalTime.of(7, 0), S);
            // holder trung tính giữ khóa lịch: tiếp nhận D8 sẽ giữ bác sĩ + bệnh nhân rồi chờ ở lịch
            Actor holder = holdAfter(run, "it-mw-g3-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> appointmentRepository.lockById(appointment).orElseThrow());
            Actor d8 = actor(run, "it-mw-g3-d8", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> reception.receive(appointment, confirmed()), false);
            d8.start();
            assertThat(bookingProbe.awaitEntered("appointment", Set.of(d8.getName()), ENTER_TIMEOUT)).isTrue();
            assertThat(bookingProbe.find(d8.getName(), "patient", BookingItProbe.Phase.EXIT)).as("D8 đã giữ bệnh nhân").isPresent();
            Actor del = actor(run, "it-mw-g3-del", ids.staffUser(), User.Role.LE_TAN, false, null, () -> {
                patientGuard.delete(patient);
                return null;
            }, false);
            del.start();
            assertBlockedOnRowLock(del, "patient", patient);
            finish(run, holder);

            assertThat(d8.error).as("tiếp nhận D8 không lỗi").isNull();
            assertThat(((ReceptionResponse) d8.result).getOutcome()).isEqualTo(ReceptionResponse.Outcome.CREATED);
            assertThat(code(del.error)).isEqualTo(ErrorCode.PATIENT_HAS_RECORDS);
            assertThat(fixture.patientExists(patient)).isTrue();
            assertThat(fixture.recordsOfPatient(patient)).singleElement()
                    .satisfies(r -> assertThat(integer(r.get("id_dat_lich"))).isEqualTo(appointment));
        });
    }

    // ================================================================ H. tạo trực tiếp – booking/tiếp nhận

    @Test
    void h1_directCreateAndD8ReceptionOnTheSameDoctorAndPatientBothCommitWithoutDeadlock() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(0);
            Integer appointment = fixture.appointment(ids, 0, ids.doctorA(), LocalDate.now(ClockConfig.CLINIC_ZONE),
                    LocalTime.of(8, 0), S);
            Actor holder = holdAfter(run, "it-mw-h1-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> doctorRepository.lockById(ids.doctorA()).orElseThrow());
            Actor d8 = actor(run, "it-mw-h1-d8", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> reception.receive(appointment, confirmed()), false);
            Actor cd = actor(run, "it-mw-h1-cd", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> records.createDirect(direct(patient, ids.doctorA(), 0, null)), false);
            d8.start();
            cd.start();
            assertThat(bookingProbe.awaitEntered("doctor", Set.of(d8.getName()), ENTER_TIMEOUT)).isTrue();
            assertBlockedOnRowLock(cd, "doctor", ids.doctorA());
            assertThat(bookingProbe.anyLeftWithin("doctor", Set.of(d8.getName()), HOLD_WINDOW)).isFalse();
            assertPatientNotEntered(cd, patient);
            finish(run, holder);

            assertThat(d8.error).as("D8: " + d8.error).isNull();
            assertThat(cd.error).as("tạo trực tiếp: " + cd.error).isNull();
            assertResourcesLockedBeforePatient(cd, patient, "doctor:" + ids.doctorA());
            assertThat(bookingProbe.events()).noneMatch(e -> e.phase() == BookingItProbe.Phase.FAIL);
            List<Map<String, Object>> rows = fixture.recordsOfPatient(patient);
            assertThat(rows).hasSize(2);
            assertThat(rows.stream().filter(r -> appointment.equals(integer(r.get("id_dat_lich")))).count()).isEqualTo(1);
            assertThat(fixture.invoicesOfPatient(patient)).hasSize(2);
        });
    }

    @Test
    void h2_directCreateOfAPackageAndServiceBookingOfItsComponentBothCommitWithoutDeadlock() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(1);
            Actor holder = holdAfter(run, "it-mw-h2-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> serviceRepository.lockById(ids.p20()).orElseThrow());
            Actor cd = actor(run, "it-mw-h2-cd", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> records.createDirect(direct(patient, null, ids.p30(), null)), false);
            AppointmentRequest booking = new AppointmentRequest();
            booking.setPatientId(patient);
            booking.setHealthPlanId(ids.p20());
            booking.setDate(LocalDate.now(ClockConfig.CLINIC_ZONE).plusDays(1));
            booking.setTime(LocalTime.of(8, 0));
            Actor bk = actor(run, "it-mw-h2-bk", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> BookingTransactions.run(transactionManager, "it-mw-booking", () -> serviceBooking.book(booking)), false);
            cd.start();
            assertBlockedOnRowLock(cd, "healthPlan", ids.p20());
            bk.start();
            assertThat(bookingProbe.awaitEntered("service", Set.of(bk.getName()), ENTER_TIMEOUT)).isTrue();
            assertThat(bookingProbe.anyLeftWithin("service", Set.of(bk.getName()), HOLD_WINDOW)).isFalse();
            assertPatientNotEntered(cd, patient);
            finish(run, holder);

            assertThat(cd.error).as("tạo trực tiếp: " + cd.error).isNull();
            assertThat(bk.error).as("đặt lịch dịch vụ: " + bk.error).isNull();
            assertThat(probe.exitedArgs(cd.getName(), "healthPlan")).containsExactly(ids.s10(), ids.p20(), ids.p30());
            assertResourcesLockedBeforePatient(cd, patient, "healthPlan:" + ids.s10(), "healthPlan:" + ids.p20(),
                    "healthPlan:" + ids.p30(), "lockedComponentIdsOf:" + ids.p30());
            List<Map<String, Object>> rows = fixture.recordsOfPatient(patient);
            assertThat(rows).singleElement().satisfies(r -> assertThat(integer(r.get("id_goi_kham"))).isEqualTo(ids.p30()));
            assertThat(fixture.labsOfRecord(integer(rows.get(0).get("id_phieu_kham"))).stream()
                    .map(l -> integer(l.get("id_dich_vu"))).collect(Collectors.toSet()))
                    .containsExactlyInAnyOrder(ids.s10(), ids.p20());
            assertThat(fixture.appointmentsOfPatient(patient)).singleElement()
                    .satisfies(a -> assertThat(integer(a.get("id_dich_vu_kham"))).isEqualTo(ids.p20()));
        });
    }

    // ================================================================ I. gói lồng 30 ⊃ {10, 20}, 20 ⊃ {10}

    @Test
    void i_nestedPackagesLockTheWholeServiceSetAscendingAndWriteOneLevelLabs() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Actor h = holdAfter(run, "it-mw-i-h20", ids.staffUser(), User.Role.LE_TAN,
                    () -> records.createDirect(direct(ids.patient(0), null, ids.p20(), null)));
            Actor w = actor(run, "it-mw-i-w30", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> records.createDirect(direct(ids.patient(1), null, ids.p30(), null)), false);
            w.start();
            assertBlockedOnRowLock(w, "healthPlan", ids.s10());
            assertThat(probe.find(w.getName(), "healthPlan", ids.p30(), MedicalWorkflowItProbe.Phase.ENTER))
                    .as("không khóa gói 30 trước thành phần 10/20").isEmpty();
            finish(run, h);

            assertThat(w.error).as("tạo theo gói 30: " + w.error).isNull();
            assertThat(probe.exitedArgs(h.getName(), "healthPlan")).containsExactly(ids.s10(), ids.p20());
            assertThat(probe.exitedArgs(w.getName(), "healthPlan")).containsExactly(ids.s10(), ids.p20(), ids.p30());
            Map<String, Object> rec20 = fixture.recordsOfPatient(ids.patient(0)).get(0);
            Map<String, Object> rec30 = fixture.recordsOfPatient(ids.patient(1)).get(0);
            assertThat(integer(rec20.get("id_goi_kham"))).isEqualTo(ids.p20());
            assertThat(integer(rec30.get("id_goi_kham"))).isEqualTo(ids.p30());
            assertThat(fixture.labsOfRecord(integer(rec20.get("id_phieu_kham"))).stream().map(l -> integer(l.get("id_dich_vu"))))
                    .containsExactly(ids.s10());
            assertThat(fixture.labsOfRecord(integer(rec30.get("id_phieu_kham"))).stream().map(l -> integer(l.get("id_dich_vu"))))
                    .as("một cấp: đúng 2 chỉ định {10, 20}, không trải gói 20").containsExactlyInAnyOrder(ids.s10(), ids.p20());
            assertThat(fixture.invoicesOfPatient(ids.patient(0))).hasSize(1);
            assertThat(fixture.invoicesOfPatient(ids.patient(1))).hasSize(1);
        });
    }

    // ================================================================ J. thành phần đổi sau định tuyến

    @Test
    void j_componentAddedWhileWaitingIsRejectedBeforeAnyWriteAndNotLocked() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(0);
            Actor holder = holdAfter(run, "it-mw-j-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> serviceRepository.lockById(ids.s10()).orElseThrow());
            Actor w = actor(run, "it-mw-j-w", ids.staffUser(), User.Role.LE_TAN, false, null,
                    () -> records.createDirect(direct(patient, null, ids.p30(), null)), false);
            w.start();
            assertBlockedOnRowLock(w, "healthPlan", ids.s10());
            assertThat(probe.find(w.getName(), "componentIdsOf", ids.p30(), MedicalWorkflowItProbe.Phase.EXIT))
                    .as("đã định tuyến trước khi chờ").isPresent();
            fixture.addComponent(ids, ids.p30(), ids.s40()); // commit ngay, kết nối độc lập
            finish(run, holder);

            assertThat(code(w.error)).isEqualTo(ErrorCode.MR_SERVICE_CHANGED);
            assertThat(probe.find(w.getName(), "healthPlan", ids.s40(), MedicalWorkflowItProbe.Phase.ENTER))
                    .as("không khóa bổ sung thành phần mới").isEmpty();
            assertThat(probe.find(w.getName(), "patient", patient, MedicalWorkflowItProbe.Phase.ENTER)).isEmpty();
            assertThat(fixture.recordsOfPatient(patient)).isEmpty();
            assertThat(fixture.invoicesOfPatient(patient)).isEmpty();
        });
    }

    /**
     * Biến thể NẠP TRƯỚC của J (hợp đồng E.5.13): W mở transaction, đưa gói 30 và collection chi tiết của nó vào persistence
     * context (snapshot REPEATABLE_READ) rồi mới tạo phiếu và chờ khóa; thành phần mới commit trong lúc chờ vẫn phải bị
     * phát hiện bằng đọc khóa hiện hành ({@code FOR SHARE}), không theo collection đã nạp.
     */
    @Test
    void j2_componentAddedWhileAPreloadedPackageWaitsIsStillRejected() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(1);
            Actor w = preloaded(run, "it-mw-j2-w", ids.staffUser(), User.Role.LE_TAN,
                    () -> entityManager.find(HealthPlan.class, ids.p30()).getHealthPlanDetails().size(),
                    () -> records.createDirect(direct(patient, null, ids.p30(), null)));
            assertThat(w.preloadResult).as("collection đã nạp: 2 thành phần").isEqualTo(2);
            Actor holder = holdAfter(run, "it-mw-j2-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> serviceRepository.lockById(ids.s10()).orElseThrow());
            w.go.countDown();
            assertBlockedOnRowLock(w, "healthPlan", ids.s10());
            fixture.addComponent(ids, ids.p30(), ids.s40());
            finish(run, holder);

            assertThat(code(w.error)).as("lỗi thực tế: " + w.error).isEqualTo(ErrorCode.MR_SERVICE_CHANGED);
            assertThat(probe.find(w.getName(), "healthPlan", ids.s40(), MedicalWorkflowItProbe.Phase.ENTER)).isEmpty();
            assertThat(probe.find(w.getName(), "patient", patient, MedicalWorkflowItProbe.Phase.ENTER)).isEmpty();
            assertThat(fixture.recordsOfPatient(patient)).isEmpty();
            assertThat(fixture.invoicesOfPatient(patient)).isEmpty();
        });
    }

    // ================================================================ K. SQL native, wiring, hàng đợi

    @Test
    void k1_productionRowLocksIsWiredWithTheSharedEntityManagerAndItsQueriesRunOnMysql() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            assertThat(AopUtils.getTargetClass(rowLocks)).isEqualTo(RowLocks.class);
            Object target = ((Advised) rowLocks).getTargetSource().getTarget();
            Field em = ReflectionUtils.findField(RowLocks.class, "em");
            ReflectionUtils.makeAccessible(em);
            assertThat(em.get(target)).as("EntityManager dùng chung do Spring Data JPA tiêm").isInstanceOf(EntityManagerProxy.class);

            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, null, "K1", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_KET_QUA, ids.lab1(), null);
            Integer result = fixture.result(lab);
            List<Integer> pres = fixture.prescription(ids, rec, 1);
            new TransactionTemplate(transactionManager).executeWithoutResult(st -> {
                assertThat(String.valueOf(entityManager.createNativeQuery("SELECT @@transaction_isolation").getSingleResult()))
                        .isEqualTo("REPEATABLE-READ");
                assertThat(rowLocks.componentIdsOf(ids.p30())).containsExactlyInAnyOrder(ids.s10(), ids.p20());
                assertThat(rowLocks.lockedComponentIdsOf(ids.p30())).containsExactlyInAnyOrder(ids.s10(), ids.p20());
                assertThat(rowLocks.lockedComponentIdsOf(ids.p20())).containsExactly(ids.s10());
                assertThat(rowLocks.recordCountOfPatient(ids.patient(0))).isEqualTo(1);
                assertThat(rowLocks.recordCountOfPatient(ids.patient(1))).isZero();
                assertThat(rowLocks.recordIdOfLab(lab)).contains(rec);
                assertThat(rowLocks.recordIdOfPrescription(pres.get(0))).contains(rec);
                assertThat(rowLocks.recordIdOfPrescriptionDetail(pres.get(1))).contains(rec);
                assertThat(rowLocks.labsOfRecord(rec)).extracting(LabOrder::getId).containsExactly(lab);
                assertThat(rowLocks.resultOfLab(lab)).hasValueSatisfying(r -> assertThat(r.getId()).isEqualTo(result));
                assertThat(rowLocks.prescriptionOfRecord(rec)).hasValueSatisfying(p -> assertThat(p.getId()).isEqualTo(pres.get(0)));
                assertThat(rowLocks.record(rec)).isNotNull();
                assertThat(rowLocks.healthPlan(ids.p30())).isNotNull();
                assertThat(rowLocks.doctor(ids.doctorA())).extracting(Doctor::getId).isEqualTo(ids.doctorA());
            });
        });
    }

    /**
     * Phạm vi khóa của {@code COUNT … FOR UPDATE}: holder chỉ đếm phiếu của bệnh nhân (KHÔNG khóa dòng bệnh nhân); một
     * INSERT phiếu mới cho bệnh nhân đó từ kết nối độc lập phải bị chặn (khóa khoảng trên chỉ mục id_benh_nhan) tới hết
     * innodb_lock_wait_timeout phiên (3 s) → lỗi 1205. Nếu INSERT lọt qua, ca FAIL (dòng thừa bị dọn theo bệnh nhân).
     */
    @Test
    void k2_recordCountForUpdateBlocksAnInsertOfANewRecordForThatPatient() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer patient = ids.patient(0);
            Actor holder = holdAfter(run, "it-mw-k2-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> rowLocks.recordCountOfPatient(patient));
            assertThat(holder.result).isEqualTo(0L);
            Integer vendorCode = jdbcTemplate.execute((ConnectionCallback<Integer>) con -> {
                try (Statement s = con.createStatement()) {
                    s.execute("SET SESSION innodb_lock_wait_timeout = 3");
                }
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO phieu_kham_benh (ma_phieu_kham, id_benh_nhan, trang_thai) VALUES (?, ?, 'CHO_KHAM')")) {
                    ps.setString(1, "IT-" + ids.tag() + "-K2");
                    ps.setInt(2, patient);
                    ps.executeUpdate();
                    return null;
                } catch (SQLException e) {
                    return e.getErrorCode();
                }
            });
            finish(run, holder);
            assertThat(vendorCode).as("INSERT phải bị chặn bởi khóa của COUNT … FOR UPDATE (1205)").isEqualTo(1205);
            assertThat(fixture.recordsOfPatient(patient)).isEmpty();
        });
    }

    /**
     * Phạm vi khóa (hợp đồng E.5.8/E.5.12). IT-R (28/10) quan sát: câu khóa phiếu/dịch vụ join EAGER và {@code FOR UPDATE}
     * khóa luôn bác sĩ, dịch vụ KB001 dùng chung, hóa đơn, đơn thuốc, phòng. LOCK-FIX-1: ASSERT — dòng mục tiêu bị khóa; mọi
     * dòng liên kết đã thử (bác sĩ, bằng cấp, khoa của bác sĩ, KB001, hóa đơn, đơn thuốc, bệnh nhân, phòng, chi tiết gói)
     * lấy được khóa từ kết nối độc lập ({@code FOR UPDATE NOWAIT}: 3572 = BI_KHOA, có dòng = LAY_DUOC_KHOA, mã khác = lỗi
     * làm ca FAIL); mọi câu {@code for update} của holder không join. Khóa con cần thiết (hóa đơn khi đổi tổng) là lời khóa
     * tường minh riêng ({@code invoiceOfRecord}, ca k5), không phải khóa lan. Một lịch thực thi, không chứng minh không
     * deadlock trong mọi lịch.
     */
    @Test
    void k4_rowLockLocksOnlyTheTargetRowsNotEagerOrCascadedRows() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            // phiếu có gói KB001 như phiếu thật (healthPlan EAGER trỏ dòng dịch vụ dùng chung)
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, ids.examFeeId(), "K4", "cd");
            fixture.prescription(ids, rec, 1);
            Map<String, Object> row = fixture.recordRow(rec);
            Integer recordPlan = integer(row.get("id_goi_kham"));
            Integer invoice = fixture.invoiceOf(rec);
            Integer prescription = jdbcTemplate.queryForObject("SELECT id_don_thuoc FROM don_thuoc WHERE id_phieu_kham = ?",
                    Integer.class, rec);
            Integer room = jdbcTemplate.queryForObject("SELECT id_phong FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, ids.p20());
            List<Integer> details = jdbcTemplate.queryForList("SELECT id FROM chi_tiet_dich_vu WHERE id_goi_kham = ?", Integer.class, ids.p20());
            int from = BookingItSqlLog.STATEMENTS.size();
            Actor holder = holdAfter(run, "it-mw-k4-h", ids.staffUser(), User.Role.LE_TAN, () -> {
                rowLocks.record(rec);
                rowLocks.healthPlan(ids.p20());
                return null;
            });
            List<String> sql = List.copyOf(BookingItSqlLog.STATEMENTS.subList(from, BookingItSqlLog.STATEMENTS.size()));
            assertThat(recordPlan).as("phiếu K4 có gói KB001").isEqualTo(ids.examFeeId());
            Map<String, LockObservation> targets = new java.util.LinkedHashMap<>();
            targets.put("phieu_kham_benh#" + rec, nowait("phieu_kham_benh", "id_phieu_kham", rec));
            targets.put("dich_vu_kham#" + ids.p20(), nowait("dich_vu_kham", "id_dich_vu", ids.p20()));
            Map<String, LockObservation> related = new java.util.LinkedHashMap<>();
            related.put("bac_si#" + ids.doctorA() + " (EAGER doctor cua phieu)", nowait("bac_si", "id_bac_si", ids.doctorA()));
            related.put("loai_bang_cap#" + ids.degreeId() + " (EAGER degree cua bac si)", nowait("loai_bang_cap", "id_bang_cap", ids.degreeId()));
            related.put("khoa_bac_si#" + ids.departmentId() + " (EAGER department cua bac si)", nowait("khoa_bac_si", "id_khoa", ids.departmentId()));
            related.put("dich_vu_kham#" + recordPlan + " (EAGER healthPlan KB001 cua phieu)", nowait("dich_vu_kham", "id_dich_vu", recordPlan));
            related.put("hoa_don_thanh_toan#" + invoice + " (EAGER invoice cua phieu)", nowait("hoa_don_thanh_toan", "id_hoa_don", invoice));
            related.put("don_thuoc#" + prescription + " (EAGER prescription cua phieu)", nowait("don_thuoc", "id_don_thuoc", prescription));
            related.put("benh_nhan#" + ids.patient(0) + " (LAZY patient cua phieu)", nowait("benh_nhan", "id_benh_nhan", ids.patient(0)));
            related.put("phong_kham#" + room + " (EAGER room cua dich vu)", nowait("phong_kham", "id_phong_kham", room));
            for (Integer d : details) {
                related.put("chi_tiet_dich_vu#" + d + " (cascade cua dich vu)", nowait("chi_tiet_dich_vu", "id", d));
            }
            finish(run, holder);

            System.out.println("[IT-MW-K4] SQL cua holder (" + sql.size() + " cau):");
            sql.forEach(s -> System.out.println("[IT-MW-K4]   " + s));
            targets.forEach((k, v) -> System.out.println("[IT-MW-K4] (dich) " + k + " -> " + v));
            related.forEach((k, v) -> System.out.println("[IT-MW-K4] " + k + " -> " + v));
            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(targets).as("dòng mục tiêu bị khóa").allSatisfy((k, v) -> assertThat(v).as(k).isEqualTo(LockObservation.BI_KHOA));
            soft.assertThat(related).as("không khóa lan sang dòng liên kết").allSatisfy((k, v) -> assertThat(v).as(k).isEqualTo(LockObservation.LAY_DUOC_KHOA));
            soft.assertThat(lockingStatements(sql)).as("có câu khóa; mọi câu khóa chỉ một bảng (không join)").isNotEmpty()
                    .allSatisfy(s -> assertThat(s.toLowerCase()).doesNotContain(" join "));
            soft.assertAll();
        });
    }

    private static List<String> lockingStatements(List<String> sql) {
        return sql.stream().filter(s -> s.toLowerCase().contains("for update")).toList();
    }

    /**
     * LOCK-FIX-1 — biến thể NẠP TRƯỚC của phạm vi khóa và dữ liệu hiện hành: holder mở transaction, nạp phiếu (kèm bác sĩ,
     * KB001…), chỉ định và gói p30 KÈM collection chi tiết (tạo snapshot REPEATABLE_READ + entity trong persistence
     * context); sau đó kết nối độc lập COMMIT thay đổi trạng thái/bác sĩ của phiếu, trạng thái chỉ định, tổng hóa đơn; holder
     * mới khóa phiếu, chỉ định của phiếu, gói p30 và hóa đơn (khóa con tường minh). Kỳ vọng: giá trị đọc dưới khóa là bản
     * vừa commit (không theo snapshot/persistence context); chỉ các dòng mục tiêu bị khóa, dòng liên kết và chi tiết gói
     * (refresh cascade) không bị khóa.
     */
    @Test
    void k5_preloadedEntitiesAreReadCurrentUnderATargetOnlyLock() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.DANG_KHAM, ids.examFeeId(), "K5", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, ids.lab1(), null);
            Integer invoice = fixture.invoiceOf(rec);
            List<Integer> p30Details = jdbcTemplate.queryForList("SELECT id FROM chi_tiet_dich_vu WHERE id_goi_kham = ?", Integer.class, ids.p30());
            Integer s10Room = jdbcTemplate.queryForObject("SELECT id_phong FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, ids.s10());
            Actor h = actor(run, "it-mw-k5-h", ids.staffUser(), User.Role.LE_TAN, true, () -> {
                MedicalRecord r = entityManager.find(MedicalRecord.class, rec);
                LabOrder l = entityManager.find(LabOrder.class, lab);
                int n = entityManager.find(HealthPlan.class, ids.p30()).getHealthPlanDetails().size();
                return List.of(String.valueOf(r.getStatus()), String.valueOf(r.getDoctor().getId()), String.valueOf(l.getStatus()),
                        String.valueOf(n));
            }, () -> {
                MedicalRecord r = rowLocks.record(rec);
                List<LabOrder> ls = rowLocks.labsOfRecord(rec);
                HealthPlan p = rowLocks.healthPlan(ids.p30());
                Optional<Invoice> inv = rowLocks.invoiceOfRecord(rec);
                return List.of(String.valueOf(r.getStatus()), String.valueOf(r.getDoctor() == null ? null : r.getDoctor().getId()),
                        ls.stream().map(x -> x.getStatus().name()).toList().toString(), String.valueOf(p.getId()),
                        inv.map(i -> i.getTotalAmount().stripTrailingZeros().toPlainString()).orElse("none"));
            }, true);
            h.start();
            h.awaitPreloaded();
            assertThat(h.preloadResult).as("snapshot trước").isEqualTo(List.of("DANG_KHAM", String.valueOf(ids.doctorA()), "CHO_THUC_HIEN", "2"));
            // kết nối độc lập (luồng chính không có transaction): commit thay đổi SAU snapshot của holder
            jdbcTemplate.update("UPDATE phieu_kham_benh SET trang_thai = 'CHO_XET_NGHIEM', id_bac_si = ? WHERE id_phieu_kham = ?", ids.doctorB(), rec);
            jdbcTemplate.update("UPDATE chi_dinh_xet_nghiem SET trang_thai = 'DANG_THUC_HIEN' WHERE id_chi_dinh = ?", lab);
            jdbcTemplate.update("UPDATE hoa_don_thanh_toan SET tong_tien = 777 WHERE id_hoa_don = ?", invoice);
            int from = BookingItSqlLog.STATEMENTS.size();
            h.go.countDown();
            h.awaitActed();
            assertThat(h.error).as("holder khóa không lỗi").isNull();
            List<String> sql = List.copyOf(BookingItSqlLog.STATEMENTS.subList(from, BookingItSqlLog.STATEMENTS.size()));
            Map<String, LockObservation> targets = new java.util.LinkedHashMap<>();
            targets.put("phieu_kham_benh#" + rec, nowait("phieu_kham_benh", "id_phieu_kham", rec));
            targets.put("chi_dinh_xet_nghiem#" + lab, nowait("chi_dinh_xet_nghiem", "id_chi_dinh", lab));
            targets.put("dich_vu_kham#" + ids.p30(), nowait("dich_vu_kham", "id_dich_vu", ids.p30()));
            targets.put("hoa_don_thanh_toan#" + invoice + " (khoa con tuong minh)", nowait("hoa_don_thanh_toan", "id_hoa_don", invoice));
            Map<String, LockObservation> related = new java.util.LinkedHashMap<>();
            related.put("bac_si#" + ids.doctorA() + " (bac si cu da nap)", nowait("bac_si", "id_bac_si", ids.doctorA()));
            related.put("bac_si#" + ids.doctorB() + " (bac si hien hanh)", nowait("bac_si", "id_bac_si", ids.doctorB()));
            related.put("bac_si#" + ids.lab1() + " (performer cua chi dinh)", nowait("bac_si", "id_bac_si", ids.lab1()));
            related.put("dich_vu_kham#" + ids.examFeeId() + " (KB001 cua phieu)", nowait("dich_vu_kham", "id_dich_vu", ids.examFeeId()));
            related.put("dich_vu_kham#" + ids.s10() + " (dich vu cua chi dinh, thanh phan p30)", nowait("dich_vu_kham", "id_dich_vu", ids.s10()));
            related.put("dich_vu_kham#" + ids.p20() + " (thanh phan p30)", nowait("dich_vu_kham", "id_dich_vu", ids.p20()));
            related.put("phong_kham#" + s10Room + " (room cua s10)", nowait("phong_kham", "id_phong_kham", s10Room));
            for (Integer d : p30Details) {
                related.put("chi_tiet_dich_vu#" + d + " (collection p30 da nap, refresh cascade)", nowait("chi_tiet_dich_vu", "id", d));
            }
            finish(run, h);

            sql.forEach(s -> System.out.println("[IT-MW-K5]   " + s));
            targets.forEach((k, v) -> System.out.println("[IT-MW-K5] (dich) " + k + " -> " + v));
            related.forEach((k, v) -> System.out.println("[IT-MW-K5] " + k + " -> " + v));
            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(h.result).as("đọc dưới khóa là bản vừa commit (không theo snapshot/persistence context)")
                    .isEqualTo(List.of("CHO_XET_NGHIEM", String.valueOf(ids.doctorB()), "[DANG_THUC_HIEN]", String.valueOf(ids.p30()), "777"));
            soft.assertThat(targets).as("dòng mục tiêu bị khóa").allSatisfy((k, v) -> assertThat(v).as(k).isEqualTo(LockObservation.BI_KHOA));
            soft.assertThat(related).as("không khóa lan").allSatisfy((k, v) -> assertThat(v).as(k).isEqualTo(LockObservation.LAY_DUOC_KHOA));
            soft.assertThat(lockingStatements(sql)).as("mọi câu khóa chỉ một bảng").isNotEmpty()
                    .allSatisfy(s -> assertThat(s.toLowerCase()).doesNotContain(" join "));
            soft.assertAll();
        });
    }

    /**
     * Quan sát (không sửa booking/D8) — phạm vi khóa của {@code doctorRepository.lockById} (JPQL {@code @Lock}
     * PESSIMISTIC_WRITE, dùng bởi đặt lịch bác sĩ/D8) để đánh giá tương tác với RowLocks. Không giả định JPQL {@code @Lock}
     * cùng hay khác phạm vi với {@code em.find}. ASSERT duy nhất: dòng bác sĩ mục tiêu bị khóa (kiểm đầu dò). Bằng cấp, khoa,
     * tài khoản của bác sĩ và SQL thực sinh chỉ in log {@code [IT-MW-K6]} để review.
     */
    @Test
    void k6_bookingDoctorLockByIdScopeIsObserved() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            int from = BookingItSqlLog.STATEMENTS.size();
            Actor holder = holdAfter(run, "it-mw-k6-h", ids.staffUser(), User.Role.LE_TAN,
                    () -> doctorRepository.lockById(ids.doctorA()).orElseThrow());
            List<String> sql = List.copyOf(BookingItSqlLog.STATEMENTS.subList(from, BookingItSqlLog.STATEMENTS.size()));
            LockObservation target = nowait("bac_si", "id_bac_si", ids.doctorA());
            Map<String, LockObservation> related = new java.util.LinkedHashMap<>();
            related.put("loai_bang_cap#" + ids.degreeId() + " (EAGER degree)", nowait("loai_bang_cap", "id_bang_cap", ids.degreeId()));
            related.put("khoa_bac_si#" + ids.departmentId() + " (EAGER department)", nowait("khoa_bac_si", "id_khoa", ids.departmentId()));
            related.put("nguoi_dung#" + ids.userOf(ids.doctorA()) + " (LAZY user)", nowait("nguoi_dung", "id_nguoi_dung", ids.userOf(ids.doctorA())));
            finish(run, holder);

            sql.forEach(s -> System.out.println("[IT-MW-K6]   " + s));
            System.out.println("[IT-MW-K6] (dich) bac_si#" + ids.doctorA() + " -> " + target);
            related.forEach((k, v) -> System.out.println("[IT-MW-K6] " + k + " -> " + v));
            assertThat(target).as("doctorRepository.lockById khóa dòng bác sĩ").isEqualTo(LockObservation.BI_KHOA);
        });
    }

    /** Kết quả hợp lệ duy nhất của một lần thử NOWAIT; mọi kết quả khác là lỗi (ném ra), không phải quan sát khóa. */
    enum LockObservation { LAY_DUOC_KHOA, BI_KHOA }

    /** MySQL ER_LOCK_NOWAIT: dòng đang bị giao dịch khác khóa. */
    static final int ER_LOCK_NOWAIT = 3572;

    /** {@code SELECT … FOR UPDATE NOWAIT} trên kết nối độc lập (autocommit: lấy được thì nhả ngay khi câu kết thúc). */
    private LockObservation nowait(String table, String idColumn, Integer id) {
        return jdbcTemplate.execute((ConnectionCallback<LockObservation>) con -> observeNowait(con, table, idColumn, id));
    }

    /**
     * Phân loại theo GIAI ĐOẠN (fix1 #4, fix2): giai đoạn truy vấn — thành công VÀ có đúng dòng → dự kiến
     * {@link LockObservation#LAY_DUOC_KHOA}; SQLException mã 3572 → dự kiến {@link LockObservation#BI_KHOA}; mã khác hoặc
     * không có dòng → lỗi. Giai đoạn đóng ResultSet/Statement luôn chạy; kết quả dự kiến CHỈ được trả khi đóng thành công —
     * mọi lỗi đóng (kể cả mang mã 3572) là lỗi, không bao giờ thành quan sát khóa. Lỗi ném ra là
     * {@link IllegalStateException} chỉ kèm mã lỗi/SQLState (không message/SQL); lỗi đóng đi kèm lỗi truy vấn là suppressed.
     * Kết nối do người gọi quản lý.
     */
    static LockObservation observeNowait(Connection con, String table, String idColumn, Integer id) throws SQLException {
        String target = "NOWAIT " + table + "#" + id;
        PreparedStatement ps;
        try {
            ps = con.prepareStatement("SELECT " + idColumn + " FROM " + table + " WHERE " + idColumn + " = ? FOR UPDATE NOWAIT");
        } catch (SQLException e) {
            throw new IllegalStateException(target + ": lỗi chuẩn bị câu (" + codes(e) + ")", e);
        }
        ResultSet rs = null;
        LockObservation expected = null;
        RuntimeException queryFailure = null;
        try {
            ps.setInt(1, id);
            rs = ps.executeQuery();
            if (rs.next()) {
                expected = LockObservation.LAY_DUOC_KHOA;
            } else {
                queryFailure = new IllegalStateException(target + ": không có dòng — không phải quan sát khóa");
            }
        } catch (SQLException e) {
            if (e.getErrorCode() == ER_LOCK_NOWAIT) {
                expected = LockObservation.BI_KHOA;
            } else {
                queryFailure = new IllegalStateException(target + ": lỗi SQL không phải 3572 (" + codes(e)
                        + ") — không phải quan sát khóa", e);
            }
        } catch (RuntimeException e) {
            queryFailure = e;
        }
        SQLException closeFailure = null;
        if (rs != null) {
            try {
                rs.close();
            } catch (SQLException e) {
                closeFailure = e;
            }
        }
        try {
            ps.close();
        } catch (SQLException e) {
            if (closeFailure == null) {
                closeFailure = e;
            } else {
                closeFailure.addSuppressed(e);
            }
        }
        if (queryFailure != null) {
            if (closeFailure != null) {
                queryFailure.addSuppressed(closeFailure);
            }
            throw queryFailure;
        }
        if (closeFailure != null) {
            throw new IllegalStateException(target + ": lỗi đóng ResultSet/Statement (" + codes(closeFailure)
                    + ") — bỏ kết quả dự kiến " + expected + ", không phải quan sát khóa", closeFailure);
        }
        return expected;
    }

    private static String codes(SQLException e) {
        return "vendorCode=" + e.getErrorCode() + ", SQLState=" + e.getSQLState();
    }

    /**
     * LOCK-FIX-2 — phạm vi khóa của writer có căn cứ quyền: holder nhận chỉ định (L1) và GIỮ. ASSERT: bị khóa — phiếu, chỉ
     * định (khóa ghi mục tiêu), bác sĩ L1, dịch vụ s10, phòng của s10 (khóa CHIA SẺ căn cứ; NOWAIT FOR UPDATE thấy 3572);
     * KHÔNG bị khóa — khoa, bằng cấp, bác sĩ của phiếu, KB001 của phiếu, hóa đơn, bệnh nhân. Mọi câu khóa một bảng.
     */
    @Test
    void k7_permissionBasisLocksAreExplicitSharedLocksWithoutSpread() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.CHO_XET_NGHIEM, ids.examFeeId(), "K7", "cd");
            Integer lab = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            Integer invoice = fixture.invoiceOf(rec);
            Integer room = roomOf(ids.s10());
            int from = BookingItSqlLog.STATEMENTS.size();
            Actor holder = holdAfter(run, "it-mw-k7-h", ids.userOf(ids.lab1()), User.Role.BAC_SI, () -> labs.accept(lab));
            List<String> sql = List.copyOf(BookingItSqlLog.STATEMENTS.subList(from, BookingItSqlLog.STATEMENTS.size()));
            Map<String, LockObservation> locked = new java.util.LinkedHashMap<>();
            locked.put("phieu_kham_benh#" + rec + " (muc tieu)", nowait("phieu_kham_benh", "id_phieu_kham", rec));
            locked.put("chi_dinh_xet_nghiem#" + lab + " (muc tieu)", nowait("chi_dinh_xet_nghiem", "id_chi_dinh", lab));
            locked.put("bac_si#" + ids.lab1() + " (can cu: nguoi nhan)", nowait("bac_si", "id_bac_si", ids.lab1()));
            locked.put("dich_vu_kham#" + ids.s10() + " (can cu: dich vu)", nowait("dich_vu_kham", "id_dich_vu", ids.s10()));
            locked.put("phong_kham#" + room + " (can cu: phong)", nowait("phong_kham", "id_phong_kham", room));
            Map<String, LockObservation> free = new java.util.LinkedHashMap<>();
            free.put("khoa_bac_si#" + ids.departmentId(), nowait("khoa_bac_si", "id_khoa", ids.departmentId()));
            free.put("loai_bang_cap#" + ids.degreeId(), nowait("loai_bang_cap", "id_bang_cap", ids.degreeId()));
            free.put("bac_si#" + ids.doctorA() + " (bac si cua phieu)", nowait("bac_si", "id_bac_si", ids.doctorA()));
            free.put("dich_vu_kham#" + ids.examFeeId() + " (KB001 cua phieu)", nowait("dich_vu_kham", "id_dich_vu", ids.examFeeId()));
            free.put("hoa_don_thanh_toan#" + invoice, nowait("hoa_don_thanh_toan", "id_hoa_don", invoice));
            free.put("benh_nhan#" + ids.patient(0), nowait("benh_nhan", "id_benh_nhan", ids.patient(0)));
            finish(run, holder);

            sql.forEach(s -> System.out.println("[IT-MW-K7]   " + s));
            locked.forEach((k, v) -> System.out.println("[IT-MW-K7] (bi khoa) " + k + " -> " + v));
            free.forEach((k, v) -> System.out.println("[IT-MW-K7] " + k + " -> " + v));
            SoftAssertions soft = new SoftAssertions();
            soft.assertThat(locked).as("mục tiêu + căn cứ quyền bị khóa").allSatisfy((k, v) -> assertThat(v).as(k).isEqualTo(LockObservation.BI_KHOA));
            soft.assertThat(free).as("không khóa lan").allSatisfy((k, v) -> assertThat(v).as(k).isEqualTo(LockObservation.LAY_DUOC_KHOA));
            soft.assertThat(sql.stream().filter(s -> s.toLowerCase().contains("for share")).toList()).as("có khóa chia sẻ căn cứ").isNotEmpty();
            soft.assertThat(sql.stream().filter(s -> s.toLowerCase().matches("(?s).*for (update|share).*")).toList())
                    .as("mọi câu khóa một bảng").allSatisfy(s -> assertThat(s.toLowerCase()).doesNotContain(" join "));
            soft.assertAll();
        });
    }

    @Test
    void k3_performerQueueOnMysqlReturnsOnlyUnassignedAndOwnLabsWithAWorkingCountQuery() throws Throwable {
        Run run = new Run();
        withTeardown(run, () -> {
            MedicalWorkflowItFixture.Ids ids = start(run);
            Integer rec = fixture.record(ids, 0, ids.doctorA(), RecordStatus.CHO_XET_NGHIEM, null, "K3", "cd");
            Integer unassigned = fixture.lab(rec, ids.s10(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);
            Integer mine = fixture.lab(rec, ids.s40(), LabOrder.TestStatus.DANG_THUC_HIEN, ids.lab1(), null);
            Integer others = fixture.lab(rec, ids.p20(), LabOrder.TestStatus.DANG_THUC_HIEN, ids.lab2(), null);
            fixture.lab(rec, ids.ck(), LabOrder.TestStatus.CHO_THUC_HIEN, null, null);           // CHUYEN_KHOA: loại
            fixture.lab(rec, ids.examFeeId(), LabOrder.TestStatus.HOAN_THANH, null, null);       // KB001: loại

            actAs(ids.userOf(ids.lab1()), User.Role.BAC_SI);
            Page<LabOrderResponse> forLab1 = labs.performerQueue(null, null, null, PageRequest.of(0, 50));
            assertThat(forLab1.getContent()).extracting(LabOrderResponse::getId).containsExactlyInAnyOrder(unassigned, mine);
            assertThat(forLab1.getTotalElements()).isEqualTo(2);

            actAs(ids.userOf(ids.lab2()), User.Role.BAC_SI);
            Page<LabOrderResponse> forLab2 = labs.performerQueue(null, null, null, PageRequest.of(0, 1));
            assertThat(forLab2.getTotalElements()).as("count query").isEqualTo(2);
            Page<LabOrderResponse> all2 = labs.performerQueue(null, null, null, PageRequest.of(0, 50));
            assertThat(all2.getContent()).extracting(LabOrderResponse::getId).containsExactlyInAnyOrder(unassigned, others);
        });
    }
}
