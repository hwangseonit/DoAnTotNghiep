package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.request.LeaveRequest;
import com.dcm.demo.dto.response.LeaveResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.ScheduleImpactException;
import com.dcm.demo.model.Leave;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.interfaces.AppointmentService;
import com.dcm.demo.service.pkg.PackageStore;
import com.dcm.demo.service.schedule.DoctorLeaveWorkflow;
import com.dcm.demo.service.schedule.ScheduleImpact;
import com.dcm.demo.service.schedule.ScheduleImpactQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DOCTOR-SCHEDULE-LEAVE: đơn nghỉ, tạm ngừng nhận lịch, duyệt/từ chối trên MySQL thật ({@code pk_booking_it},
 * {@link BookingItTarget}; chạy riêng lớp này với -Dpk.booking.it=true). Đặt lịch đi qua {@link AppointmentService}
 * thật (khóa dòng bác sĩ, {@link DoctorSlotPolicy}); đơn đi qua {@link DoctorLeaveWorkflow} thật. Dọn đúng ID của lượt.
 */
@SpringJUnitConfig(DoctorLeaveConcurrencyIT.Config.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class DoctorLeaveConcurrencyIT {

    @Configuration
    @Import({BookingItConfig.class, DoctorLeaveWorkflow.class, ScheduleImpactQuery.class, AccountGuard.class,
            DoctorAllocationLookup.class, com.dcm.demo.service.schedule.ScheduleChangeWorkflow.class,
            com.dcm.demo.mapper.ScheduleMapperImpl.class})
    static class Config {
    }

    @Autowired private AppointmentService appointments;
    @Autowired private DoctorLeaveWorkflow leaves;
    @Autowired private DoctorSlotPolicy slotPolicy;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private BookingItFixture fixture;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired private BookingItProbe probe;
    @Autowired private com.dcm.demo.service.schedule.ScheduleChangeWorkflow scheduleChanges;
    @Autowired private com.dcm.demo.repository.DoctorRepository doctorRepository;

    private final List<String> report = new ArrayList<>();
    private BookingItFixture.Ids ids;
    private LocalDate date;
    private Integer admin1;
    private Integer admin2;
    private Integer doctorUserA;
    private Integer doctorUserB;
    private Integer resource;

    /** FIX2: mọi luồng worker của ca; @AfterEach chỉ dọn dữ liệu khi tất cả đã dừng ({@link ItThreadControl}). */
    private final List<Thread> workers = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.time.Duration FIRST_WAIT = java.time.Duration.ofSeconds(com.dcm.demo.service.impl.AppointmentServiceImpl.BOOKING_TX_TIMEOUT_SECONDS + 30);
    private static final java.time.Duration SECOND_WAIT = java.time.Duration.ofSeconds(10);
    /** Kết quả lệnh đặt của lần gọi {@link #bookAfterHeldLock} gần nhất (đọc được cả khi thân ca ném lỗi). */
    private volatile String lastHeldBooking;
    /** Kết quả lệnh ghi phân bổ của lần gọi {@link #allocationAfterHeldBooking} gần nhất. */
    private volatile Boolean lastAllocationBlocked;

    @BeforeEach
    void setUp() {
        ItThreadControl.requireNoAbandoned();   // ca trước để lại luồng sống thì không chạy trên trạng thái dùng chung
        workers.clear();
        date = LocalDate.now(ClockConfig.CLINIC_ZONE).plusDays(2);
        ids = fixture.create("L" + UUID.randomUUID().toString().substring(0, 6), date);
        admin1 = user("admin1", "ADMIN");
        admin2 = user("admin2", "ADMIN");
        doctorUserA = user("bsA", "BAC_SI");
        doctorUserB = user("bsB", "BAC_SI");
        jdbc.update("UPDATE bac_si SET id_nguoi_dung = ? WHERE id_bac_si = ?", doctorUserA, ids.doctorA());
        jdbc.update("UPDATE bac_si SET id_nguoi_dung = ? WHERE id_bac_si = ?", doctorUserB, ids.doctorB());
    }

    @AfterEach
    void clean() throws Exception {
        SecurityContextHolder.clearContext();
        try {
            // FIX2/FIX3: chỉ DELETE khi mọi worker (kể cả luồng pool của race) đã dừng VÀ không có lượt bỏ dở
            try {
                requireWorkersStoppedBeforeCleanup(FIRST_WAIT, SECOND_WAIT);
            } catch (AssertionError blocked) {
                report.add("FAIL\tW0 moi worker da ket thuc truoc khi don\t" + blocked.getMessage());
                throw blocked;
            }
            if (!workers.isEmpty()) {
                report.add("PASS\tW0 moi worker da ket thuc truoc khi don\tso worker=" + workers.size());
            }
            if (ids != null) {
                jdbc.update("DELETE FROM phan_bo_bac_si WHERE id_bac_si IN (?, ?)", ids.doctorA(), ids.doctorB());
                if (resource != null) {
                    jdbc.update("DELETE FROM nguon_luc WHERE id_nguon_luc = ?", resource);
                }
                fixture.cleanup(ids);
                for (Integer u : List.of(admin1, admin2, doctorUserA, doctorUserB)) {
                    jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung = ?", u);
                }
                long left = fixture.remaining(ids) + jdbc.queryForObject("SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung IN (?, ?, ?, ?)",
                        Long.class, admin1, admin2, doctorUserA, doctorUserB);
                note(left == 0, "Z don du lieu thu theo ID cua luot", "remaining=" + left);
            }
        } finally {
            String out = System.getProperty("pk.steps.report");
            if (out != null && !out.isBlank()) {
                Files.writeString(Path.of(out), String.join(System.lineSeparator(), report) + System.lineSeparator(),
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        }
    }

    // ---------------------------------------------------------------- tiện ích

    private Integer user(String name, String role) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO nguoi_dung (email, name, vai_tro, trang_thai) VALUES (?, ?, ?, b'1')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "it-leave-" + name + "-" + ids.tag() + "@pk-booking-it.test");
            ps.setString(2, "IT " + name + " " + ids.tag());
            ps.setString(3, role);
            return ps;
        }, keys);
        return keys.getKey().intValue();
    }

    private void note(boolean ok, String name, String detail) {
        report.add(String.join("\t", ok ? "PASS" : "FAIL", name, detail));
        assertTrue(ok, name + " " + detail);
    }

    private static void as(int userId) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(String.valueOf(userId), null, "ROLE_IT"));
    }

    private <T> T asUser(int userId, Callable<T> call) throws Exception {
        as(userId);
        try {
            return call.call();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /** Kết quả một lệnh: "OK" hoặc mã lỗi nghiệp vụ. */
    private String outcome(int userId, Callable<?> call) {
        try {
            asUser(userId, call);
            return "OK";
        } catch (AppException e) {
            return e.getErrorCode().getCode();
        } catch (Exception e) {
            return "EX:" + e.getClass().getSimpleName() + ":" + e.getMessage();
        }
    }

    private String book(LocalDate day, LocalTime time, int patient) {
        AppointmentRequest request = new AppointmentRequest();
        request.setDoctorId(ids.doctorA());
        request.setPatientId(patient);
        request.setDate(day);
        request.setTime(time);
        return outcome(ids.staffUser(), () -> appointments.createAppointment(request));
    }

    private LeaveResponse createLeave(int asUser, LocalDate day, Leave.type shift) throws Exception {
        LeaveRequest request = new LeaveRequest();
        request.setDoctorId(ids.doctorA());
        request.setDay(day);
        request.setShifts(List.of(shift));
        request.setReason("IT nghi");
        return asUser(asUser, () -> leaves.create(request)).get(0);
    }

    private void schedule(LocalDate day, String start, String end) {
        jdbc.update("INSERT INTO lich_lam_viec_bac_si (id_bac_si, id_khoa, thu_trong_tuan, ca_lam_viec, khung_gio_bat_dau,"
                        + " khung_gio_ket_thuc) VALUES (?, ?, ?, ?, ?, ?)", ids.doctorA(), ids.departmentId(), day.getDayOfWeek().name(),
                LocalTime.parse(start).isBefore(LocalTime.NOON) ? "SANG" : "CHIEU", start, end);
    }

    private List<LocalTime> openStarts(LocalDate day) {
        DoctorSlotPolicy.DoctorDay doctorDay = slotPolicy.loadDoctorDay(ids.doctorA(), day);
        List<LocalTime> starts = new ArrayList<>();
        for (Schedule s : doctorDay.schedules()) {
            starts.addAll(slotPolicy.availableStarts(s, DoctorSlotPolicy.Channel.STAFF, slotPolicy.now(), day, doctorDay));
        }
        return starts;
    }

    private Map<String, Object> leaveRow(int id) {
        return jdbc.queryForMap("SELECT trang_thai_nghi, tam_khoa + 0 AS tam_khoa, nguoi_duyet, ly_do_tu_choi FROM nghi_phep WHERE id = ?", id);
    }

    private String[] race(Callable<String> a, Callable<String> b) throws Exception {
        return race(a, b, java.time.Duration.ofSeconds(60), FIRST_WAIT.plus(SECOND_WAIT));
    }

    /**
     * FIX3: luồng của pool được ĐĂNG KÝ vào {@link #workers} ngay khi tạo, nên bước dọn luôn kiểm chúng. Chờ pool dừng sau
     * {@code shutdownNow}: hết hạn → đánh dấu bỏ dở; luồng gọi bị interrupt trong lúc chờ → khôi phục cờ interrupt, đánh dấu
     * bỏ dở. Cả hai trường hợp ném AssertionError và bước dọn sẽ KHÔNG DELETE.
     */
    private String[] race(Callable<String> a, Callable<String> b, java.time.Duration callTimeout, java.time.Duration poolWait) throws Exception {
        java.util.concurrent.atomic.AtomicInteger seq = new java.util.concurrent.atomic.AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "it-race-" + seq.incrementAndGet());
            workers.add(thread);
            return thread;
        });
        CyclicBarrier gate = new CyclicBarrier(2);
        try {
            Future<String> fa = pool.submit(() -> {
                gate.await();
                return a.call();
            });
            Future<String> fb = pool.submit(() -> {
                gate.await();
                return b.call();
            });
            return new String[]{fa.get(callTimeout.toMillis(), TimeUnit.MILLISECONDS), fb.get(callTimeout.toMillis(), TimeUnit.MILLISECONDS)};
        } finally {
            pool.shutdownNow();
            boolean terminated;
            try {
                terminated = pool.awaitTermination(poolWait.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();   // giữ tín hiệu interrupt cho người gọi
                throw new AssertionError(ItThreadControl.markAbandoned("bị interrupt khi chờ luồng race dừng, dữ liệu giữ lại: " + ids));
            }
            if (!terminated) {
                throw new AssertionError(ItThreadControl.markAbandoned("luồng race chưa dừng sau " + poolWait + ", dữ liệu giữ lại: " + ids));
            }
        }
    }

    /**
     * FIX3: chốt chặn trước mọi DELETE của lượt: dừng/chờ mọi worker; còn luồng sống → đánh dấu bỏ dở; đã có đánh dấu bỏ dở
     * (vd. từ race) → cũng chặn. Ném AssertionError, không xóa gì.
     */
    private void requireWorkersStoppedBeforeCleanup(java.time.Duration firstWait, java.time.Duration secondWait) throws InterruptedException {
        List<Thread> alive = ItThreadControl.stopAll(workers, firstWait, secondWait);
        if (!alive.isEmpty()) {
            throw new AssertionError(ItThreadControl.markAbandoned("luồng còn sống=" + alive.stream().map(Thread::getName).toList()
                    + ", dữ liệu giữ lại: " + ids));
        }
        if (ItThreadControl.isAbandoned()) {
            throw new AssertionError("Lượt đang bị đánh dấu bỏ dở — không dọn dữ liệu: " + ids);
        }
    }

    /** Công việc mô phỏng worker KHÔNG dừng: bỏ qua interrupt, chỉ kết thúc khi được nhả. */
    private static Callable<String> stubborn(java.util.concurrent.CountDownLatch release) {
        return () -> {
            while (true) {
                try {
                    release.await();
                    return "released";
                } catch (InterruptedException ignored) {
                    // cố ý bỏ qua để luồng không dừng khi bị interrupt
                }
            }
        };
    }

    /** Số dòng dữ liệu của lượt (fixture + tài khoản tạo thêm) — chứng minh chưa có DELETE nào chạy. */
    private long runRows() {
        return fixture.remaining(ids) + jdbc.queryForObject("SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung IN (?, ?, ?, ?)",
                Long.class, admin1, admin2, doctorUserA, doctorUserB);
    }

    /** Dừng các luồng (chờ → interrupt → chờ); còn sống thì đánh dấu bỏ dở và ném lỗi (không dọn dữ liệu). */
    private void stopOrAbandon(List<Thread> threads) throws InterruptedException {
        List<Thread> alive = ItThreadControl.stopAll(threads, FIRST_WAIT, SECOND_WAIT);
        if (!alive.isEmpty()) {
            throw new AssertionError(ItThreadControl.markAbandoned("luồng còn sống=" + alive.stream().map(Thread::getName).toList()
                    + ", dữ liệu giữ lại: " + ids));
        }
    }

    private void rollbackIfOpen(org.springframework.transaction.TransactionStatus status) {
        if (status != null && !status.isCompleted()) {
            transactionManager.rollback(status);
        }
    }

    private Integer createResource() {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES ('NHAN_LUC', NULL, NULL, ?, b'1')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, "IT nhom " + ids.tag());
            return ps;
        }, keys);
        resource = keys.getKey().intValue();
        return resource;
    }

    private org.springframework.transaction.TransactionStatus openReadCommitted() {
        org.springframework.transaction.support.DefaultTransactionDefinition def = new org.springframework.transaction.support.DefaultTransactionDefinition();
        def.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        def.setTimeout(30);
        return transactionManager.getTransaction(def);
    }

    /**
     * Thứ tự rõ: giao dịch {@code first} chạy trong luồng chính và GIỮ khóa (chưa commit); lệnh đặt lịch chạy ở luồng riêng
     * và phải VÀO lockById(bác sĩ) rồi bị chặn (probe) trước khi luồng chính commit. Trả kết quả lệnh đặt.
     */
    private String bookAfterHeldLock(String name, int actor, Runnable first, LocalDate day, LocalTime time, int patient) throws Throwable {
        return bookAfterHeldLock(name, actor, first, day, time, patient, null);
    }

    /**
     * FIX2: thân ca và các bước dọn qua {@link ItThreadControl#runWithTeardown}: lỗi ở bất kỳ đâu (assertion, probe, giao dịch
     * hoặc {@code faultWhileHeld} cố ý) đều dẫn tới — xóa ngữ cảnh bảo mật → rollback giao dịch đang giữ khóa (nhả khóa để worker
     * chạy tiếp) → dừng/chờ worker (còn sống thì đánh dấu bỏ dở, không dọn dữ liệu). Kết quả lệnh đặt lưu ở {@link #lastHeldBooking}.
     */
    private String bookAfterHeldLock(String name, int actor, Runnable first, LocalDate day, LocalTime time, int patient,
                                     ItThreadControl.Step faultWhileHeld) throws Throwable {
        probe.clear();
        lastHeldBooking = null;
        Thread worker = new Thread(() -> lastHeldBooking = book(day, time, patient), name);
        workers.add(worker);
        org.springframework.transaction.TransactionStatus[] held = new org.springframework.transaction.TransactionStatus[1];
        ItThreadControl.runWithTeardown(
                () -> {
                    held[0] = openReadCommitted();
                    as(actor);
                    first.run();
                    SecurityContextHolder.clearContext();
                    worker.start();
                    note(probe.awaitEntered("doctor", List.of(name), java.time.Duration.ofSeconds(30)), name + " lenh dat da vao lockById(bac si)", "");
                    note(!probe.anyLeftWithin("doctor", List.of(name), java.time.Duration.ofMillis(800)), name + " lenh dat bi chan cho toi khi lenh truoc commit", "");
                    if (faultWhileHeld != null) {
                        faultWhileHeld.run();
                    }
                    transactionManager.commit(held[0]);
                },
                SecurityContextHolder::clearContext,
                () -> rollbackIfOpen(held[0]),
                () -> stopOrAbandon(List.of(worker)));
        return lastHeldBooking;
    }

    /**
     * FIX2 (ca I): giao dịch luồng chính khóa ghi dòng bác sĩ + chèn lịch khám (như lệnh đặt) và GIỮ; lệnh ghi phân bổ ở luồng
     * riêng phải chờ khóa chia sẻ. Cùng giao thức dọn như {@link #bookAfterHeldLock}. Kết quả ở {@link #lastAllocationBlocked}.
     */
    private Boolean allocationAfterHeldBooking(LocalDate d, LocalTime time, ItThreadControl.Step faultWhileHeld) throws Throwable {
        PackageStore store = new PackageStore(jdbc);
        lastAllocationBlocked = null;
        Thread allocator = new Thread(() -> lastAllocationBlocked = new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .execute(s -> store.doctorBlockedAt(ids.doctorA(), d, time) || store.doctorBookedAt(ids.doctorA(), d, time)),
                "it-ord-allocator");
        workers.add(allocator);
        org.springframework.transaction.TransactionStatus[] held = new org.springframework.transaction.TransactionStatus[1];
        ItThreadControl.runWithTeardown(
                () -> {
                    held[0] = openReadCommitted();
                    doctorRepository.lockById(ids.doctorA());   // như lệnh đặt: khóa ghi dòng bác sĩ trước
                    jdbc.update("INSERT INTO dat_lich_kham (id_bac_si, id_benh_nhan, ngay_kham, gio_kham, tong_tien, ngay_dat_lich, trang_thai)"
                            + " VALUES (?, ?, ?, ?, 0, NOW(6), 'DA_XAC_NHAN')", ids.doctorA(), ids.patient1(), d, time);
                    allocator.start();
                    Thread.sleep(800);
                    note(allocator.isAlive(), "I1 lenh ghi phan bo cho khoa chia se dong bac si trong khi lenh dat chua commit", "");
                    if (faultWhileHeld != null) {
                        faultWhileHeld.run();
                    }
                    transactionManager.commit(held[0]);
                },
                () -> rollbackIfOpen(held[0]),
                () -> stopOrAbandon(List.of(allocator)));
        return lastAllocationBlocked;
    }

    // ---------------------------------------------------------------- các ca

    /** Chờ không chặn; tạm khóa chặn cả giờ đã hiện trên màn chọn; còn vướng chặn duyệt; từ chối chỉ gỡ khóa của đơn đó. */
    @Test
    void suspendBlocksEvenFromAnOpenScreenAndRejectReleasesOnlyItsOwnLock() throws Exception {
        schedule(date, "13:00", "14:00");
        LeaveResponse morning = createLeave(doctorUserA, date, Leave.type.SANG);
        note(morning.getLeaveStatus() == Leave.leaveStatus.CHO_DUYET && !morning.getBlocking(), "A1 don moi CHO_DUYET, chua chan", morning.getLeaveStatus().name());
        List<LocalTime> screen = openStarts(date);
        note(screen.contains(LocalTime.of(9, 0)) && screen.contains(LocalTime.of(8, 0)), "A2 man chon gio mo truoc tam khoa co 08:00 va 09:00", screen.toString());
        String first = book(date, LocalTime.of(8, 0), ids.patient1());
        note("OK".equals(first), "A3 don cho chua tam khoa van cho dat 08:00", first);

        LeaveResponse suspended = asUser(admin1, () -> leaves.suspend(morning.getId()));
        note(suspended.getSuspended() && suspended.getBlocking(), "A4 admin tam khoa don", "blocking=" + suspended.getBlocking());
        String stale = book(date, LocalTime.of(9, 0), ids.patient2());
        note("APPT_409_PAUSED".equals(stale), "A5 dat 09:00 tu man da mo truoc do bi tu choi duoi khoa", stale);
        note(!openStarts(date).contains(LocalTime.of(9, 0)), "A6 API gio trong khong con 09:00", openStarts(date).toString());
        Long appointments = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham WHERE id_bac_si = ?", Long.class, ids.doctorA());
        note(appointments == 1, "A7 lich cu 08:00 con nguyen", "so lich=" + appointments);

        LeaveResponse afternoon = createLeave(admin1, date, Leave.type.CHIEU);
        asUser(admin2, () -> leaves.suspend(afternoon.getId()));
        note("APPT_409_PAUSED".equals(book(date, LocalTime.of(13, 0), ids.patient2())), "A8 don chieu tam khoa chan 13:00", "");

        String approveBlocked;
        ScheduleImpact.Report impact = null;
        try {
            asUser(admin1, () -> leaves.approve(morning.getId()));
            approveBlocked = "OK";
        } catch (ScheduleImpactException e) {
            approveBlocked = e.getErrorCode().getCode();
            impact = e.getImpact();
        }
        ScheduleImpact.Report seen = impact;
        note("LEAVE_409_IMPACT".equals(approveBlocked) && seen != null && seen.appointmentCount() == 1
                        && seen.items().get(0).startTime().equals(LocalTime.of(8, 0)) && seen.items().get(0).patientName() != null
                        && "LE_TAN".equals(seen.items().get(0).handler()),
                "A9 duyet bi chan, tra lich 08:00 kem ten benh nhan cho le tan", approveBlocked + " " + seen);
        note("CHO_DUYET".equals(leaveRow(morning.getId()).get("trang_thai_nghi")), "A10 duyet bi chan khong ghi gi", leaveRow(morning.getId()).toString());
        ScheduleImpact.Report limited = asUser(doctorUserA, () -> leaves.impact(morning.getId()));
        note(limited.items().get(0).patientName() == null && limited.items().get(0).patientPhone() == null,
                "A11 bac si chu don xem anh huong khong thay thong tin benh nhan", "");

        LeaveResponse rejected = asUser(admin2, () -> leaves.reject(morning.getId(), "Khong co nguoi thay"));
        Map<String, Object> row = leaveRow(morning.getId());
        note(rejected.getLeaveStatus() == Leave.leaveStatus.TU_CHOI && Integer.valueOf(0).equals(((Number) row.get("tam_khoa")).intValue())
                        && admin2.equals(row.get("nguoi_duyet")) && "Khong co nguoi thay".equals(row.get("ly_do_tu_choi")),
                "A12 tu choi sau tam khoa: luu ly do, nguoi xu ly, go khoa cua don", row.toString());
        note("OK".equals(book(date, LocalTime.of(9, 0), ids.patient2())), "A13 sau tu choi: 09:00 mo lai", "");
        note("APPT_409_DOCTOR".equals(book(date, LocalTime.of(8, 0), ids.patient2())), "A14 08:00 van dong vi da co benh nhan", "");
        note("APPT_409_PAUSED".equals(book(date, LocalTime.of(13, 30), ids.patient2())), "A15 don chieu tam khoa van giu 13:30 dong", "");

        LeaveResponse approved = asUser(admin1, () -> leaves.approve(afternoon.getId()));
        note(approved.getLeaveStatus() == Leave.leaveStatus.DA_DUYET && approved.getBlocking(), "A16 duyet don chieu tu tam khoa sang da duyet", "");
        note("APPT_409_LEAVE".equals(book(date, LocalTime.of(13, 0), ids.patient2())), "A17 sau duyet: 13:00 bao nghi phep (khong ho)", "");
        note("LEAVE_409_DECIDED".equals(outcome(admin2, () -> leaves.reject(afternoon.getId(), "muon"))), "A18 xu ly lai don da duyet bi tu choi", "");
    }

    /** Hai admin duyệt và từ chối cùng một đơn đồng thời: đúng một quyết định có hiệu lực. */
    @Test
    void twoAdminsDecidingTheSameLeaveConcurrentlyOnlyOneTakesEffect() throws Exception {
        for (int i = 0; i < 3; i++) {
            LocalDate day = date.plusDays(i);
            LeaveResponse leave = createLeave(doctorUserA, day, Leave.type.TOI);
            if (i == 1) {
                asUser(admin1, () -> leaves.suspend(leave.getId()));
            }
            String[] r = race(() -> outcome(admin1, () -> leaves.approve(leave.getId())),
                    () -> outcome(admin2, () -> leaves.reject(leave.getId(), "song song " + day)));
            int wins = ("OK".equals(r[0]) ? 1 : 0) + ("OK".equals(r[1]) ? 1 : 0);
            String loser = "OK".equals(r[0]) ? r[1] : r[0];
            Map<String, Object> row = leaveRow(leave.getId());
            String expected = "OK".equals(r[0]) ? "DA_DUYET" : "TU_CHOI";
            Integer decider = "OK".equals(r[0]) ? admin1 : admin2;
            note(wins == 1 && "LEAVE_409_DECIDED".equals(loser) && expected.equals(row.get("trang_thai_nghi")) && decider.equals(row.get("nguoi_duyet")),
                    "B" + (i + 1) + " duyet || tu choi" + (i == 1 ? " (sau tam khoa)" : "") + ": 1 thang, nguoi thua LEAVE_409_DECIDED, DB khop",
                    "duyet=" + r[0] + " tuchoi=" + r[1] + " " + row);
        }
    }

    /** Đặt lịch và duyệt nghỉ đồng thời: không bao giờ cả hai cùng thành công. */
    @Test
    void bookingAndApprovalRaceNeverBothSucceed() throws Exception {
        for (int i = 1; i <= 3; i++) {
            LocalDate day = date.plusDays(i);
            schedule(day, "07:00", "08:00");
            LeaveResponse leave = createLeave(doctorUserA, day, Leave.type.SANG);
            int patient = i % 2 == 0 ? ids.patient1() : ids.patient2();
            String[] r = race(() -> book(day, LocalTime.of(7, 0), patient), () -> outcome(admin1, () -> leaves.approve(leave.getId())));
            boolean bookingWon = "OK".equals(r[0]) && "LEAVE_409_IMPACT".equals(r[1]);
            boolean approvalWon = "APPT_409_LEAVE".equals(r[0]) && "OK".equals(r[1]);
            Long booked = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham WHERE id_bac_si = ? AND ngay_kham = ?", Long.class,
                    ids.doctorA(), day);
            note((bookingWon && booked == 1) || (approvalWon && booked == 0),
                    "C" + i + " dat lich || duyet nghi: dung mot ben thang, DB nhat quan", "dat=" + r[0] + " duyet=" + r[1] + " lich=" + booked);
        }
    }

    /** Đặt lịch và tạm khóa đồng thời: tạm khóa luôn có hiệu lực; lịch chỉ còn nếu đặt xong trước; giờ đóng sau đó. */
    @Test
    void bookingAndSuspendRaceStaysConsistent() throws Exception {
        for (int i = 1; i <= 3; i++) {
            LocalDate day = date.plusDays(i);
            schedule(day, "07:00", "08:00");
            LeaveResponse leave = createLeave(doctorUserA, day, Leave.type.SANG);
            String[] r = race(() -> book(day, LocalTime.of(7, 30), ids.patient1()), () -> outcome(admin2, () -> leaves.suspend(leave.getId())));
            Long booked = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham WHERE id_bac_si = ? AND ngay_kham = ?", Long.class,
                    ids.doctorA(), day);
            boolean consistent = "OK".equals(r[1]) && (("OK".equals(r[0]) && booked == 1) || ("APPT_409_PAUSED".equals(r[0]) && booked == 0));
            String after = book(day, LocalTime.of(7, 0), ids.patient2());
            note(consistent && "APPT_409_PAUSED".equals(after),
                    "D" + i + " dat lich || tam khoa: tam khoa co hieu luc, lich chi co neu dat truoc, gio con lai dong", "dat=" + r[0]
                            + " tamkhoa=" + r[1] + " lich=" + booked + " sau=" + after);
        }
    }

    /** Phân bổ gói của bác sĩ trong khoảng nghỉ nằm trong danh sách ảnh hưởng; đơn chặn loại bác sĩ khỏi sức chứa và ghi phân bổ. */
    @Test
    void packageAllocationIsPartOfImpactAndCapacity() throws Exception {
        createResource();
        jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES (?, ?, '10:00:00', ?)", ids.doctorA(), date, resource);
        PackageStore store = new PackageStore(jdbc);
        note(store.effectiveAllocations(resource, date, LocalTime.of(10, 0)) == 1, "E1 truoc tam khoa: bac si tinh vao suc chua", "");

        LeaveResponse leave = createLeave(doctorUserA, date, Leave.type.SANG);
        note(!store.doctorBlockedAt(ids.doctorA(), date, LocalTime.of(10, 0)), "E2 don cho chua tam khoa khong chan ghi phan bo", "");
        asUser(admin1, () -> leaves.suspend(leave.getId()));
        note(store.effectiveAllocations(resource, date, LocalTime.of(10, 0)) == 0, "E3 tam khoa: bac si khong con tinh vao suc chua goi", "");
        note(store.doctorBlockedAt(ids.doctorA(), date, LocalTime.of(10, 0)) && !store.doctorBlockedAt(ids.doctorA(), date, LocalTime.of(12, 0)),
                "E4 tam khoa chan ghi phan bo 10:00, khong chan 12:00 (ngoai khoang nghi)", "");
        String result;
        ScheduleImpact.Report impact = null;
        try {
            asUser(admin1, () -> leaves.approve(leave.getId()));
            result = "OK";
        } catch (ScheduleImpactException e) {
            result = e.getErrorCode().getCode();
            impact = e.getImpact();
        }
        ScheduleImpact.Report seen = impact;
        note("LEAVE_409_IMPACT".equals(result) && seen != null && seen.allocationCount() == 1
                        && resource.equals(seen.items().get(0).resourceId()) && "ADMIN".equals(seen.items().get(0).handler()),
                "E5 duyet bi chan boi phan bo goi trong khoang nghi (admin xu ly)", result + " " + seen);
        jdbc.update("DELETE FROM phan_bo_bac_si WHERE id_bac_si = ? AND ngay = ?", ids.doctorA(), date);
        note("OK".equals(outcome(admin1, () -> leaves.approve(leave.getId()))), "E6 go phan bo xong thi duyet duoc", "");
    }


    /** FIX1 — hai chiều: khung đã phân bổ gói bị loại khỏi khám thường; lịch khám thường chặn ghi phân bổ (cùng phép giao 30'). */
    @Test
    void regularBookingAndPackageAllocationBlockEachOtherBothWays() throws Exception {
        createResource();
        jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES (?, ?, '10:00:00', ?)", ids.doctorA(), date, resource);
        List<LocalTime> open = openStarts(date);
        note(!open.contains(LocalTime.of(10, 0)) && open.contains(LocalTime.of(10, 30)) && open.contains(LocalTime.of(9, 30)),
                "G1 khung 10:00 da phan bo goi bi loai khoi gio kham thuong, khung lien ke con", open.toString());
        note("APPT_409_PACKAGE".equals(book(date, LocalTime.of(10, 0), ids.patient1())), "G2 dat kham thuong vao khung da phan bo bi chan", "");
        note("OK".equals(book(date, LocalTime.of(10, 30), ids.patient1())), "G3 khung lien ke 10:30 dat duoc", "");
        note("OK".equals(book(date, LocalTime.of(8, 0), ids.patient2())), "G4 dat kham thuong 08:00", "");
        PackageStore store = new PackageStore(jdbc);
        boolean booked = new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(s ->
                store.doctorBlockedAt(ids.doctorA(), date, LocalTime.of(8, 0)) || store.doctorBookedAt(ids.doctorA(), date, LocalTime.of(8, 0)));
        note(booked && !store.doctorBookedAt(ids.doctorA(), date, LocalTime.of(7, 30)) && !store.doctorBookedAt(ids.doctorA(), date, LocalTime.of(8, 30)),
                "G5 ghi phan bo 08:00 bi chan boi lich kham thuong; 07:30 va 08:30 (lien ke) khong", "");
        List<Map<String, Object>> conflicts = jdbc.queryForList(CONFLICT_REPORT_SQL, ids.doctorA());
        note(conflicts.isEmpty(), "G6 bao cao xung dot du lieu cu (cung quy tac) khong thay xung dot moi tao", conflicts.toString());
        jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES (?, ?, '08:00:00', ?)", ids.doctorA(), date, resource);
        List<Map<String, Object>> legacy = jdbc.queryForList(CONFLICT_REPORT_SQL, ids.doctorA());
        note(legacy.size() == 1, "G7 du lieu xung dot cu (chen thang DB) duoc bao cao de xu ly", legacy.toString());
    }

    /** Cùng câu của local-dev/migrations/DOCTOR-SCHEDULE-LEAVE/report_allocation_appointment_conflicts_readonly.sql, lọc theo bác sĩ. */
    private static final String CONFLICT_REPORT_SQL = "SELECT p.id AS id_phan_bo, a.id_dat_lich FROM phan_bo_bac_si p"
            + " JOIN dat_lich_kham a ON a.id_bac_si = p.id_bac_si AND a.ngay_kham = p.ngay"
            + " AND (a.trang_thai IN ('DA_XAC_NHAN', 'HOAN_THANH', 'KHONG_DEN') OR a.trang_thai IS NULL)"
            + " AND a.gio_kham < ADDTIME(p.khung, '00:30:00') AND ADDTIME(a.gio_kham, '00:30:00') > p.khung"
            + " WHERE p.id_bac_si = ?";

    /** FIX1 — thứ tự điều khiển rõ: tạm khóa / duyệt / ghi phân bổ LẤY KHÓA TRƯỚC lệnh đặt → lệnh đặt thấy trạng thái mới. */
    @Test
    void decisionsThatTakeTheDoctorLockFirstWinOverBooking() throws Throwable {
        LocalDate d1 = date.plusDays(1);
        schedule(d1, "07:00", "08:00");
        LeaveResponse pending = createLeave(doctorUserA, d1, Leave.type.SANG);
        String r1 = bookAfterHeldLock("it-ord-suspend", admin1, () -> leaves.suspend(pending.getId()), d1, LocalTime.of(7, 0), ids.patient1());
        note("APPT_409_PAUSED".equals(r1), "H1 tam khoa giu khoa truoc: lenh dat sau do bi APPT_409_PAUSED", r1);

        LocalDate d2 = date.plusDays(2);
        schedule(d2, "07:00", "08:00");
        LeaveResponse toApprove = createLeave(doctorUserA, d2, Leave.type.SANG);
        String r2 = bookAfterHeldLock("it-ord-approve", admin2, () -> leaves.approve(toApprove.getId()), d2, LocalTime.of(7, 0), ids.patient1());
        note("APPT_409_LEAVE".equals(r2), "H2 duyet giu khoa truoc: lenh dat sau do bi APPT_409_LEAVE", r2);

        LocalDate d3 = date.plusDays(3);
        schedule(d3, "07:00", "08:00");
        createResource();
        PackageStore store = new PackageStore(jdbc);
        String r3 = bookAfterHeldLock("it-ord-allocate", admin1, () -> {
            store.doctorBlockedAt(ids.doctorA(), d3, LocalTime.of(7, 0));   // khóa chia sẻ dòng bác sĩ như lệnh ghi phân bổ
            jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES (?, ?, '07:00:00', ?)", ids.doctorA(), d3, resource);
        }, d3, LocalTime.of(7, 0), ids.patient1());
        note("APPT_409_PACKAGE".equals(r3), "H3 ghi phan bo giu khoa truoc: lenh dat sau do bi APPT_409_PACKAGE", r3);
    }

    /** FIX1 — chiều ngược lại: lệnh đặt (khóa ghi dòng bác sĩ) xong trước → lệnh ghi phân bổ chờ khóa rồi thấy lịch khám. */
    @Test
    void bookingThatHoldsTheDoctorLockFirstBlocksAllocationWrite() throws Throwable {
        Boolean blocked = allocationAfterHeldBooking(date.plusDays(4), LocalTime.of(9, 0), null);
        note(Boolean.TRUE.equals(blocked), "I2 sau commit: lenh ghi phan bo thay lich kham 09:00 va bi chan", String.valueOf(blocked));
    }

    /**
     * FIX2 — teardown khi lỗi GIỮA CHỪNG: lỗi cố ý ném ra lúc giao dịch luồng chính còn giữ khóa và worker đang bị chặn. Phải:
     * rollback (lệnh tạm khóa/chèn lịch không còn), nhả khóa, worker chạy xong và đã dừng TRƯỚC khi ca kết thúc; @AfterEach dọn
     * dữ liệu sau đó (dòng Z).
     */
    @Test
    void teardownRollsBackAndStopsWorkersWhenAStepFailsMidway() throws Throwable {
        LocalDate d = date.plusDays(5);
        schedule(d, "07:00", "08:00");
        LeaveResponse pending = createLeave(doctorUserA, d, Leave.type.SANG);
        AssertionError injected = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> bookAfterHeldLock("it-fault-book", admin1, () -> leaves.suspend(pending.getId()), d, LocalTime.of(7, 0), ids.patient1(),
                        () -> { throw new AssertionError("LOI CO Y giua chung (giu khoa)"); }));
        Thread bookWorker = workers.stream().filter(t -> t.getName().equals("it-fault-book")).findFirst().orElseThrow();
        Map<String, Object> row = leaveRow(pending.getId());
        Long booked = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham WHERE id_bac_si = ? AND ngay_kham = ?", Long.class, ids.doctorA(), d);
        note(injected.getMessage().contains("LOI CO Y") && !bookWorker.isAlive() && "OK".equals(lastHeldBooking)
                        && Integer.valueOf(0).equals(((Number) row.get("tam_khoa")).intValue()) && booked == 1,
                "K1 loi giua chung khi tam khoa giu khoa: rollback tam khoa, worker dat lich chay xong va da dung truoc khi ca ket thuc",
                "worker=" + lastHeldBooking + " alive=" + bookWorker.isAlive() + " " + row + " lich=" + booked);

        LocalDate d2 = date.plusDays(6);
        AssertionError injected2 = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> allocationAfterHeldBooking(d2, LocalTime.of(9, 0), () -> { throw new AssertionError("LOI CO Y giua chung (ca I)"); }));
        Thread allocator = workers.stream().filter(t -> t.getName().equals("it-ord-allocator")).findFirst().orElseThrow();
        Long inserted = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham WHERE id_bac_si = ? AND ngay_kham = ?", Long.class, ids.doctorA(), d2);
        note(injected2.getMessage().contains("LOI CO Y") && !allocator.isAlive() && Boolean.FALSE.equals(lastAllocationBlocked) && inserted == 0,
                "K2 loi giua chung o ca I: rollback lich chen, lenh ghi phan bo chay xong (khong bi chan) va da dung",
                "allocator=" + lastAllocationBlocked + " alive=" + allocator.isAlive() + " lich=" + inserted);
        // khóa đã nhả: lệnh đặt mới chạy ngay
        note("OK".equals(book(d, LocalTime.of(7, 30), ids.patient2())), "K3 sau teardown khong con khoa treo: dat 07:30 thanh cong", "");
    }

    /** FIX1 — sửa/xóa ca trên MySQL: còn lịch hẹn tương lai trong phần giờ bị bỏ thì chặn kèm danh sách; hết vướng thì ghi. */
    @Test
    void scheduleUpdateAndDeleteOnMySqlRespectFutureAppointments() throws Exception {
        Integer scheduleId = jdbc.queryForObject("SELECT id FROM lich_lam_viec_bac_si WHERE id_bac_si = ? AND thu_trong_tuan = ?", Integer.class,
                ids.doctorA(), date.getDayOfWeek().name());
        note("OK".equals(book(date, LocalTime.of(10, 0), ids.patient1())), "J1 dat 10:00 trong ca 07:00-11:30", "");
        com.dcm.demo.dto.request.ScheduleRequest shorter = new com.dcm.demo.dto.request.ScheduleRequest();
        shorter.setDay(date.getDayOfWeek());
        shorter.setStartTime(LocalTime.of(7, 0));
        shorter.setEndTime(LocalTime.of(8, 0));
        ScheduleImpact.Report preview = asUser(admin1, () -> scheduleChanges.preview(scheduleId, shorter.getDay(), shorter.getStartTime(), shorter.getEndTime()));
        note(preview.appointmentCount() == 1 && preview.items().get(0).startTime().equals(LocalTime.of(10, 0)), "J2 xem truoc sua ca thay lich 10:00", preview.toString());
        String update = outcomeImpact(admin1, () -> scheduleChanges.update(scheduleId, shorter));
        String delete = outcomeImpact(admin1, () -> { scheduleChanges.delete(scheduleId); return null; });
        Map<String, Object> row = jdbc.queryForMap("SELECT khung_gio_bat_dau, khung_gio_ket_thuc FROM lich_lam_viec_bac_si WHERE id = ?", scheduleId);
        note(update.startsWith("SCH_409_IMPACT:1") && delete.startsWith("SCH_409_IMPACT:1") && "11:30".equals(row.get("khung_gio_ket_thuc").toString().substring(0, 5)),
                "J3 sua/xoa ca bi chan kem danh sach, ca giu nguyen", update + " | " + delete + " | " + row);
        jdbc.update("UPDATE dat_lich_kham SET trang_thai = 'HUY' WHERE id_bac_si = ? AND ngay_kham = ?", ids.doctorA(), date);
        note("OK".equals(outcomeImpact(admin1, () -> scheduleChanges.update(scheduleId, shorter))), "J4 huy lich xong: sua ca duoc", "");
        note("APPT_400_SLOT".equals(book(date, LocalTime.of(10, 0), ids.patient2())), "J5 sau sua: 10:00 khong con thuoc ca", "");
        note("OK".equals(outcomeImpact(admin1, () -> { scheduleChanges.delete(scheduleId); return null; })), "J6 xoa ca duoc", "");
        note("REC_404".equals(outcome(admin1, () -> scheduleChanges.preview(scheduleId, null, null, null))), "J7 ca da xoa", "");
    }

    /** Như outcome, thêm số mục ảnh hưởng: "MÃ:số". */
    private String outcomeImpact(int userId, Callable<?> call) {
        try {
            asUser(userId, call);
            return "OK";
        } catch (ScheduleImpactException e) {
            return e.getErrorCode().getCode() + ":" + e.getImpact().items().size();
        } catch (AppException e) {
            return e.getErrorCode().getCode();
        } catch (Exception e) {
            return "EX:" + e.getClass().getSimpleName() + ":" + e.getMessage();
        }
    }


    /**
     * FIX3 — race hết hạn: luồng pool không dừng được → AssertionError, luồng được đăng ký, lượt bị đánh dấu bỏ dở và bước dọn
     * KHÔNG DELETE (số dòng của lượt giữ nguyên). Sau đó ca tự nhả luồng, xác nhận đã dừng, gỡ đánh dấu để dọn bình thường.
     */
    @Test
    void raceTimeoutKeepsThreadsRegisteredAndBlocksCleanup() throws Throwable {
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        long before = runRows();
        AssertionError timeout = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> race(stubborn(release), () -> "ok", java.time.Duration.ofMillis(300), java.time.Duration.ofMillis(500)));
        List<Thread> raceThreads = workers.stream().filter(t -> t.getName().startsWith("it-race-")).toList();
        note(timeout.getMessage().contains("chưa dừng") && raceThreads.size() == 2 && raceThreads.stream().anyMatch(Thread::isAlive)
                        && ItThreadControl.isAbandoned(),
                "R1 race het han: luong pool duoc dang ky, con song, luot bi danh dau bo do", timeout.getMessage());
        AssertionError blocked = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> requireWorkersStoppedBeforeCleanup(java.time.Duration.ofMillis(200), java.time.Duration.ofMillis(200)));
        note(runRows() == before && before > 0, "R2 cleanup bi chan khi worker chua ket thuc: khong DELETE dong nao", blocked.getMessage());
        release.countDown();
        note(ItThreadControl.stopAll(raceThreads, FIRST_WAIT, SECOND_WAIT).isEmpty(), "R3 nha worker: moi luong race da dung", "");
        ItThreadControl.clearAfterVerifiedStop(workers);
        note(!ItThreadControl.isAbandoned(), "R4 go danh dau bo do chi sau khi xac nhan luong da dung; @AfterEach don binh thuong", "");
    }

    /**
     * FIX3 — luồng gọi race bị interrupt khi đang chờ pool dừng: khôi phục cờ interrupt, đánh dấu bỏ dở, cleanup bị chặn.
     */
    @Test
    void raceInterruptedWhileWaitingForThePoolBlocksCleanup() throws Throwable {
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        long before = runRows();
        AssertionError[] thrown = new AssertionError[1];
        boolean[] interruptKept = new boolean[1];
        Thread caller = new Thread(() -> {
            try {
                race(stubborn(release), () -> "ok", java.time.Duration.ofMillis(100), java.time.Duration.ofSeconds(30));
            } catch (AssertionError e) {
                thrown[0] = e;
                interruptKept[0] = Thread.currentThread().isInterrupted();
            } catch (Exception e) {
                thrown[0] = new AssertionError("ngoai le khac: " + e);
            }
        }, "it-race-caller");
        workers.add(caller);
        caller.start();
        Thread.sleep(1_000);   // caller đã qua fa.get (hết hạn 100 ms) và đang chờ pool dừng (30 s)
        note(caller.isAlive(), "S1 luong goi dang cho pool dung", "");
        caller.interrupt();
        caller.join(10_000);
        note(!caller.isAlive() && thrown[0] != null && thrown[0].getMessage().contains("interrupt") && interruptKept[0]
                        && ItThreadControl.isAbandoned(),
                "S2 interrupt khi cho pool: khoi phuc co interrupt, danh dau bo do", thrown[0] == null ? "null" : thrown[0].getMessage());
        AssertionError blocked = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> requireWorkersStoppedBeforeCleanup(java.time.Duration.ofMillis(200), java.time.Duration.ofMillis(200)));
        note(runRows() == before && before > 0, "S3 cleanup bi chan: khong DELETE dong nao", blocked.getMessage());
        release.countDown();
        note(ItThreadControl.stopAll(workers, FIRST_WAIT, SECOND_WAIT).isEmpty(), "S4 nha worker: moi luong da dung", "");
        ItThreadControl.clearAfterVerifiedStop(workers);
        note(!ItThreadControl.isAbandoned(), "S5 go danh dau bo do sau khi xac nhan; @AfterEach don binh thuong", "");
    }

    /** FIX3 — trạng thái bỏ dở (không còn luồng sống) vẫn chặn DELETE. */
    @Test
    void abandonedStateAloneBlocksCleanup() throws Throwable {
        long before = runRows();
        ItThreadControl.markAbandoned("ca kiem co y: danh dau bo do khong kem luong song, lượt " + ids.tag());
        AssertionError blocked = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> requireWorkersStoppedBeforeCleanup(java.time.Duration.ofMillis(100), java.time.Duration.ofMillis(100)));
        note(runRows() == before && blocked.getMessage().contains("bỏ dở"), "T1 danh dau bo do chan DELETE du khong con luong song",
                blocked.getMessage());
        ItThreadControl.clearAfterVerifiedStop(workers);
        note(!ItThreadControl.isAbandoned(), "T2 go danh dau sau khi xac nhan khong con luong", "");
    }

    /** Quyền sở hữu: bác sĩ khác không sửa/rút; chủ đơn không sửa khi đang tạm khóa nhưng rút được và giờ mở lại. */
    @Test
    void ownershipAndWithdrawReleaseTheLock() throws Exception {
        LeaveResponse leave = createLeave(doctorUserA, date, Leave.type.SANG);
        note("LEAVE_403_OWNER".equals(outcome(doctorUserB, () -> { leaves.withdraw(leave.getId()); return null; })), "F1 bac si khac khong rut", "");
        note("LEAVE_403_OWNER".equals(outcome(doctorUserB, () -> leaves.update(leave.getId(), new LeaveRequest()))), "F2 bac si khac khong sua", "");
        asUser(admin1, () -> leaves.suspend(leave.getId()));
        LeaveRequest edit = new LeaveRequest();
        edit.setReason("doi");
        note("LEAVE_409_LOCKED".equals(outcome(doctorUserA, () -> leaves.update(leave.getId(), edit))), "F3 chu don khong sua khi tam khoa", "");
        note("APPT_409_PAUSED".equals(book(date, LocalTime.of(10, 0), ids.patient1())), "F4 truoc khi rut: 10:00 dong", "");
        note("OK".equals(outcome(doctorUserA, () -> { leaves.withdraw(leave.getId()); return null; })), "F5 chu don rut don dang tam khoa", "");
        note("OK".equals(book(date, LocalTime.of(10, 0), ids.patient1())), "F6 sau khi rut: 10:00 mo lai", "");
        LocalDateTime now = LocalDateTime.now(ClockConfig.CLINIC_ZONE);
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM nghi_phep WHERE id = ?", Long.class, leave.getId()), "rút = xóa đơn " + now);
    }
}
