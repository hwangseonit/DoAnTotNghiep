package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AffectedResourceException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.medical.RowLocks;
import com.dcm.demo.service.pkg.PackageAdminService;
import com.dcm.demo.service.pkg.PackageCancelCommand;
import com.dcm.demo.service.pkg.PackageSlotQuery;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MySQL IT gói khám D8-PKG ngoài hai nhóm N1/N2: tranh suất/nguồn lực (T1, T4, D1, D2), mất nguồn lực (D4, A1, E2), hủy
 * (C1 đồng thời với tiếp nhận, C2), tiếp nhận lặp và thu một lần (R1–R4, P1), đổi phiên bản (G1), hồi quy nhánh bác sĩ
 * (H2, H3), khóa hàng loạt (L2) và hình dạng DTO (X1). Ca đồng thời chạy {@value PackageItSupport#ROUNDS} vòng.
 */
@SpringJUnitConfig(PackageItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PackageMysqlIT extends PackageItSupport {
    static final LocalTime T = LocalTime.of(8, 0);

    @Autowired
    PackageSlotQuery slotQuery;
    @Autowired
    RowLocks rowLocks;
    @Autowired
    InvoiceService invoiceService;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    JdbcTemplate jdbcTemplate;

    private PackageItFixture.World w;
    private ExecutorService pool;

    @BeforeAll
    void setUp() {
        w = fixture.create(String.format("%04d", ThreadLocalRandom.current().nextInt(10_000)));
        pool = pool(3);
    }

    @AfterAll
    void tearDown() {
        if (pool != null) {
            pool.shutdownNow();
        }
        if (w == null) {
            return;
        }
        fixture.cleanup(w);
        assertEquals(0, fixture.remaining(w), "dọn dữ liệu lượt");
    }

    @AfterEach
    void reset() {
        fixture.resetBusiness(w);
    }

    private void invariants() {
        assertEquals(0, fixture.overbookedCells(w), "không ô nguồn lực nào vượt sức chứa");
        assertEquals(0, fixture.holdAnomalies(w), "giữ chỗ khớp trạng thái lịch");
    }

    // ------------------------------------------------------------------------------------------------ tranh chỗ

    @Test
    void t1_twoPackagesCompeteForLastResourceSeat() throws Exception {
        LocalDate day = tomorrow();
        for (int round = 0; round < ROUNDS; round++) {
            fixture.allocate(w, day, T.plusMinutes(30), 3);
            fixture.roomCapacity(w.resB(), 1);
            fixture.openSlot(w.p1(), day, T, 5);
            fixture.openSlot(w.p2(), day, T, 5);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> book(w, w.staffId(), w.patient(0), w.p1(), day, T),
                    () -> book(w, w.staff2Id(), w.patient(1), w.p2(), day, T)));
            assertEquals(1, count(r, OK), "đúng một lịch thắng (vòng " + round + ") " + r);
            assertEquals(1, count(r, ErrorCode.PACKAGE_RESOURCE_FULL.getCode()), "vòng " + round);
            invariants();
            fixture.resetBusiness(w);
        }
    }

    @Test
    void t2_sameResourceDifferentBucketsBothSucceed() {
        LocalDate day = tomorrow();
        fixture.allocate(w, day, T.plusMinutes(30), 3);
        fixture.allocate(w, day, T.plusMinutes(90), 3);
        fixture.roomCapacity(w.resB(), 1);
        fixture.openSlot(w.p1(), day, T, 5);
        fixture.openSlot(w.p2(), day, T.plusHours(1), 5);
        assertEquals(OK, book(w, w.staffId(), w.patient(0), w.p1(), day, T).code());
        assertEquals(OK, book(w, w.staffId(), w.patient(1), w.p2(), day, T.plusHours(1)).code());
        invariants();
    }

    @Test
    void t4_lastSeatsOfSlotNPlusOne() throws Exception {
        LocalDate day = tomorrow();
        for (int round = 0; round < ROUNDS; round++) {
            fixture.allocate(w, day, T.plusMinutes(30), 3);
            Integer slot = fixture.openSlot(w.p1(), day, T, 2);
            int base = (round * 3) % 57;
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> book(w, w.staffId(), w.patient(base), w.p1(), day, T),
                    () -> book(w, w.staffId(), w.patient(base + 1), w.p1(), day, T),
                    () -> book(w, w.staff2Id(), w.patient(base + 2), w.p1(), day, T)));
            assertEquals(2, count(r, OK), "vòng " + round + " " + r);
            assertEquals(1, count(r, ErrorCode.PACKAGE_FULL.getCode()), "vòng " + round);
            assertEquals(2, fixture.appointmentsOfSlot(slot).size());
            invariants();
            fixture.resetBusiness(w);
        }
    }

    @Test
    void d1_twoRoomsShareOneDoctorGroupSeat() throws Exception {
        LocalDate day = tomorrow();
        for (int round = 0; round < ROUNDS; round++) {
            fixture.allocate(w, day, T.plusMinutes(30), 1);
            fixture.openSlot(w.p1(), day, T, 5);
            fixture.openSlot(w.p2(), day, T, 5);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> book(w, w.staffId(), w.patient(0), w.p1(), day, T),
                    () -> book(w, w.staff2Id(), w.patient(1), w.p2(), day, T)));
            assertEquals(1, count(r, OK), "vòng " + round + " " + r);
            assertEquals(1, count(r, ErrorCode.PACKAGE_RESOURCE_FULL.getCode()), "vòng " + round);
            invariants();
            fixture.resetBusiness(w);
        }
    }

    @Test
    void d2_doctorCannotJoinTwoGroupsInSameBucket() {
        Result created = admin(w, () -> adminService.createResource("NHAN_LUC", w.departmentId(), "IT PKG nhom 2 " + w.tag(), true, null));
        assertEquals(OK, created.code());
        Integer group2 = ((PackageAdminService.ResourceView) created.value()).id();
        try {
            java.time.LocalDateTime bucket = tomorrow().atTime(T);
            Integer doctor = w.groupDoctors().get(0);
            assertEquals(OK, admin(w, () -> adminService.allocate(doctor, bucket, w.group())).code());
            assertEquals(OK, admin(w, () -> adminService.allocate(doctor, bucket, w.group())).code(), "lặp trả kết quả hiện tại");
            assertEquals(ErrorCode.ADM_ALLOCATION_CONFLICT.getCode(), admin(w, () -> adminService.allocate(doctor, bucket, group2)).code());
            assertEquals(1, fixture.count("SELECT COUNT(*) FROM phan_bo_bac_si WHERE id_bac_si = :d",
                    new MapSqlParameterSource("d", doctor)), "không tính đôi");
            assertEquals(ErrorCode.ADM_FORBIDDEN.getCode(),
                    as(w.staffId(), "LE_TAN", () -> adminService.allocate(doctor, bucket, null)).code(), "lễ tân không quản trị");
        } finally {
            fixture.resetBusiness(w);
            jdbcTemplate.update("DELETE FROM nguon_luc WHERE id_nguon_luc = ?", group2);
        }
    }

    // ------------------------------------------------------------------------------------------------ mất nguồn lực

    @Test
    void d4_doctorLeaveAfterBookingBlocksReceptionWithoutWrites() {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 1);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer appointment = bookOk(w, w.patient(0), w.p1(), today(), t);
        fixture.approvedLeave(w.groupDoctors().get(0), today());
        Result r = receive(w.staffId(), appointment, true);
        assertEquals(ErrorCode.RECEPTION_RESOURCE_UNAVAILABLE.getCode(), r.code());
        AffectedResourceException.Affected affected = ((AffectedResourceException) r.value()).getAffected().get(0);
        assertEquals(w.group(), affected.resourceId());
        assertEquals("CAPACITY", affected.reason());
        assertEquals("DA_XAC_NHAN", fixture.status(appointment));
        assertEquals(PackageReceptionResourceConcurrencyIT.NO_WRITES, fixture.writesOf(appointment));
    }

    @Test
    void a1_salesOffBlocksNewBookingButKeepsExistingReception() {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 3);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer appointment = bookOk(w, w.patient(0), w.p1(), today(), t);
        int version = (int) fixture.count("SELECT version_goi FROM dich_vu_kham WHERE id_dich_vu = :p", new MapSqlParameterSource("p", w.p1()));
        assertEquals(OK, admin(w, () -> adminService.setSales(w.p1(), false, version)).code());
        assertEquals(ErrorCode.ADM_STALE.getCode(), admin(w, () -> adminService.setSales(w.p1(), true, version)).code(), "S3 expectedVersion lệch");
        assertEquals(ErrorCode.PACKAGE_NOT_ON_SALE.getCode(), book(w, w.staffId(), w.patient(1), w.p1(), today(), t).code());
        List<PackageSlotQuery.SlotView> slots = as(w.staffId(), "LE_TAN", () -> slotQuery.slots(w.p1(), today())).value() instanceof List<?> l
                ? castSlots(l) : List.of();
        assertEquals("CLOSED", slots.get(0).state());
        assertEquals(ErrorCode.PACKAGE_NOT_ON_SALE.getCode(), slots.get(0).reasonCode());
        assertEquals(OK, receive(w.staffId(), appointment, true).code(), "lịch cũ vẫn tiếp nhận theo phiên bản đã chốt");
    }

    @Test
    void e2_closedSlotKeepsBookingAndReception() {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 3);
        Integer slot = fixture.openSlot(w.p1(), today(), t, 5);
        Integer appointment = bookOk(w, w.patient(0), w.p1(), today(), t);
        Result close = admin(w, () -> adminService.updateSlot(slot, null, PackageAdminService.CLOSED, 0));
        assertEquals(OK, close.code());
        assertEquals(OK, admin(w, () -> adminService.updateSlot(slot, null, PackageAdminService.CLOSED, 0)).code(), "đóng lặp");
        assertEquals(ErrorCode.ADM_CAPACITY_BELOW_HELD.getCode(), admin(w, () -> adminService.updateSlot(slot, 0, null, 1)).code(), "E1");
        assertEquals(ErrorCode.PACKAGE_SLOT_CLOSED.getCode(), book(w, w.staffId(), w.patient(1), w.p1(), today(), t).code());
        assertEquals(OK, receive(w.staffId(), appointment, true).code());
    }

    // ------------------------------------------------------------------------------------------------ hủy

    @Test
    void c1_cancelVersusReception() throws Exception {
        int cancelWins = 0;
        int receptionWins = 0;
        for (int round = 0; round < ROUNDS; round++) {
            LocalTime t = nextTodayBucket();
            fixture.allocate(w, today(), t.plusMinutes(30), 1);
            Integer slot = fixture.openSlot(w.p1(), today(), t, 1);
            Integer appointment = bookOk(w, w.patient(round % 50), w.p1(), today(), t);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> cancel(w.staff2Id(), "LE_TAN", appointment, "khach bao huy"),
                    () -> receive(w.staffId(), appointment, true)));
            Result cancel = r.get(0);
            Result reception = r.get(1);
            String status = fixture.status(appointment);
            if (cancel.ok()) {
                cancelWins++;
                assertEquals(PackageCancelCommand.Outcome.CANCELLED, ((PackageCancelCommand.Result) cancel.value()).outcome());
                assertEquals(ErrorCode.RECEPTION_STATUS_INVALID.getCode(), reception.code(), "vòng " + round);
                assertEquals("HUY", status);
                assertEquals(0, fixture.holds(appointment), "chỗ được trả");
                assertEquals(PackageReceptionResourceConcurrencyIT.NO_WRITES, fixture.writesOf(appointment));
                // chỗ trả lại dùng được ngay, không vượt sức chứa
                assertEquals(OK, book(w, w.staffId(), w.patient(55), w.p1(), today(), t).code(), "đặt lại sau hủy");
            } else {
                receptionWins++;
                assertEquals(ErrorCode.PACKAGE_CANCEL_AFTER_RECEPTION.getCode(), cancel.code(), "vòng " + round);
                assertEquals(OK, reception.code());
                assertEquals("HOAN_THANH", status);
                assertEquals(PackageReceptionResourceConcurrencyIT.FULL_SET, fixture.writesOf(appointment));
            }
            assertTrue(fixture.appointmentsOfSlot(slot).stream().filter(a -> !"HUY".equals(fixture.status(a))).count() <= 1);
            invariants();
            fixture.resetBusiness(w);
        }
        PackageSlotCloseConcurrencyIT.report("c1_cancelVersusReception", Map.of("huy-thang", cancelWins, "tiep-nhan-thang", receptionWins));
    }

    @Test
    void c2_cancelRules() {
        LocalDate day = tomorrow();
        fixture.allocate(w, day, T.plusMinutes(30), 3);
        fixture.openSlot(w.p1(), day, T, 5);
        Integer appointment = bookOk(w, w.patient(0), w.p1(), day, T);
        assertEquals(ErrorCode.PACKAGE_CANCEL_REASON_REQUIRED.getCode(), cancel(w.staffId(), "LE_TAN", appointment, "  ").code(), "lễ tân phải có lý do (400)");
        assertEquals(OK, cancel(w.adminId(), "ADMIN", appointment, "admin huy").code());
        Result again = cancel(w.staffId(), "LE_TAN", appointment, "lan hai");
        assertEquals(OK, again.code());
        assertEquals(PackageCancelCommand.Outcome.EXISTING, ((PackageCancelCommand.Result) again.value()).outcome());
        assertEquals(0, fixture.holds(appointment));
        assertEquals("admin huy", fixture.jdbcString("SELECT ly_do_huy FROM dat_lich_kham WHERE id_dat_lich = :s", appointment));
    }

    // ------------------------------------------------------------------------------------------------ tiếp nhận, thu tiền

    @Test
    void r1_doubleReceptionChargesOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            LocalTime t = nextTodayBucket();
            fixture.allocate(w, today(), t.plusMinutes(30), 1);
            fixture.openSlot(w.p1(), today(), t, 5);
            Integer appointment = bookOk(w, w.patient(round % 50), w.p1(), today(), t);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> receive(w.staffId(), appointment, true),
                    () -> receive(w.staff2Id(), appointment, true)));
            assertEquals(2, count(r, OK), "vòng " + round + " " + r);
            long created = r.stream().filter(x -> ((ReceptionResponse) x.value()).getOutcome() == ReceptionResponse.Outcome.CREATED).count();
            assertEquals(1, created, "đúng một lần tạo, lần kia EXISTING (vòng " + round + ")");
            assertEquals(PackageReceptionResourceConcurrencyIT.FULL_SET, fixture.writesOf(appointment));
            assertEquals(0, PackageItFixture.P1_PRICE.compareTo(fixture.paidOf(appointment)), "thu một lần");
            Result retry = receive(w.staffId(), appointment, false);
            assertEquals(OK, retry.code(), "thử lại sau: không áp lại xác nhận thu");
            assertEquals(ReceptionResponse.Outcome.EXISTING, ((ReceptionResponse) retry.value()).getOutcome());
            fixture.resetBusiness(w);
        }
    }

    @Test
    void r2_existingAfterExtrasAndInconsistentWhenPackageLineRemoved() {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 1);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer appointment = bookOk(w, w.patient(0), w.p1(), today(), t);
        ReceptionResponse first = (ReceptionResponse) receive(w.staffId(), appointment, true).value();
        Integer invoice = first.getInvoice().getId();
        addExtraLine(invoice, new BigDecimal("80000"));
        jdbcTemplate.update("UPDATE tien_trinh_buoc SET trang_thai = 'DANG_THUC_HIEN' WHERE id_phieu_kham = ? AND thu_tu = 2", first.getRecordId());
        Result again = receive(w.staffId(), appointment, true);
        assertEquals(OK, again.code());
        ReceptionResponse response = (ReceptionResponse) again.value();
        assertEquals(ReceptionResponse.Outcome.EXISTING, response.getOutcome());
        assertEquals(1, response.getExtras().size(), "dịch vụ phát sinh hiển thị EXTRA");
        assertEquals("DANG_THUC_HIEN", response.getSteps().get(1).getState(), "không đặt lại bước");
        assertEquals(List.of("PACKAGE", "EXTRA"), response.getInvoice().getLines().stream().map(ReceptionResponse.InvoiceLineView::getKind).toList());
        assertEquals(PackageReceptionResourceConcurrencyIT.FULL_SET.get("tien_trinh"), fixture.writesOf(appointment).get("tien_trinh"));
        jdbcTemplate.update("DELETE FROM tien_trinh_buoc WHERE id_phieu_kham = ? AND thu_tu = 3", first.getRecordId());
        assertEquals(ErrorCode.RECEPTION_INCONSISTENT.getCode(), receive(w.staffId(), appointment, true).code(), "thiếu dòng tiến trình");
    }

    @Test
    void r3_failureMidWriteRollsBackEverything() {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 3);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer a1 = bookOk(w, w.patient(0), w.p1(), today(), t);
        Integer a2 = bookOk(w, w.patient(1), w.p1(), today(), t);
        // mã phiếu PKL{id} đã bị dùng → lỗi ngay lần ghi đầu; mã hóa đơn HDL{id} đã bị dùng → lỗi ở lần ghi thứ hai (sau phiếu)
        jdbcTemplate.update("INSERT INTO phieu_kham_benh (id_benh_nhan, ma_phieu_kham, trang_thai) VALUES (?, ?, 'CHO_KHAM')", w.patient(2), "PKL" + a1);
        Integer blocker = jdbcTemplate.queryForObject("SELECT id_phieu_kham FROM phieu_kham_benh WHERE ma_phieu_kham = ?", Integer.class, "PKL" + a1);
        jdbcTemplate.update("INSERT INTO hoa_don_thanh_toan (id_benh_nhan, id_phieu_kham, ma_hoa_don, tong_tien, so_tien_thanh_toan, trang_thai)"
                + " VALUES (?, ?, ?, 0, 0, 'CHUA_THANH_TOAN')", w.patient(2), blocker, "HDL" + a2);
        for (Integer appointment : List.of(a1, a2)) {
            Result r = receive(w.staffId(), appointment, true);
            assertEquals(ErrorCode.RECEPTION_CONFLICT.getCode(), r.code(), "lịch " + appointment + " " + r);
            assertEquals("DA_XAC_NHAN", fixture.status(appointment));
            assertEquals(PackageReceptionResourceConcurrencyIT.NO_WRITES, fixture.writesOf(appointment), "không phiếu/hóa đơn/chỉ định/tiến trình mồ côi");
            assertEquals(4, fixture.holds(appointment), "giữ chỗ giữ nguyên");
        }
    }

    @Test
    void r4_receptionPreconditions() {
        LocalDate day = tomorrow();
        fixture.allocate(w, day, T.plusMinutes(30), 3);
        fixture.openSlot(w.p1(), day, T, 5);
        Integer future = bookOk(w, w.patient(0), w.p1(), day, T);
        assertEquals(ErrorCode.RECEPTION_NOT_TODAY.getCode(), receive(w.staffId(), future, true).code());
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 3);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer unpaid = bookOk(w, w.patient(1), w.p1(), today(), t);
        assertEquals(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED.getCode(), receive(w.staffId(), unpaid, false).code());
        assertEquals(PackageReceptionResourceConcurrencyIT.NO_WRITES, fixture.writesOf(unpaid));
        Integer cancelled = bookOk(w, w.patient(2), w.p1(), today(), t);
        assertEquals(OK, cancel(w.staffId(), "LE_TAN", cancelled, "huy").code());
        assertEquals(ErrorCode.RECEPTION_STATUS_INVALID.getCode(), receive(w.staffId(), cancelled, true).code());
    }

    @Test
    void p1_packageLineIsPaidOnceAndExtraPaidOnce() throws Exception {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 1);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer appointment = bookOk(w, w.patient(0), w.p1(), today(), t);
        ReceptionResponse received = (ReceptionResponse) receive(w.staffId(), appointment, true).value();
        Integer record = received.getRecordId();
        assertEquals(ErrorCode.PAY_ALREADY_PAID.getCode(), payCash(record, List.of(w.p1()), PackageItFixture.P1_PRICE).code());
        addExtraLine(received.getInvoice().getId(), new BigDecimal("80000"));
        for (int round = 0; round < 1; round++) {
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> payCash(record, List.of(w.labServiceId()), new BigDecimal("80000")),
                    () -> payCash(record, List.of(w.labServiceId()), new BigDecimal("80000"))));
            assertEquals(1, count(r, OK), r.toString());
            assertEquals(1, count(r, ErrorCode.PAY_ALREADY_PAID.getCode()), r.toString());
        }
        assertEquals(0, PackageItFixture.P1_PRICE.add(new BigDecimal("80000")).compareTo(fixture.paidOf(appointment)));
        ReceptionResponse after = (ReceptionResponse) receive(w.staffId(), appointment, true).value();
        assertEquals(BigDecimal.ZERO.compareTo(after.getInvoice().getDue()), 0);
    }

    // ------------------------------------------------------------------------------------------------ phiên bản

    @Test
    void g1_versionChangeAfterBookingKeepsLockedPriceAndSteps() {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t, 3);
        fixture.allocate(w, today(), t.plusMinutes(30), 3);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer oldBooking = bookOk(w, w.patient(0), w.p1(), today(), t);
        BigDecimal newPrice = new BigDecimal("350000");
        List<PackageAdminService.StepInput> steps = List.of(
                new PackageAdminService.StepInput(1, "TIEP_NHAN", "Tiep nhan", true, w.resA(), null, null, 0, 10, List.of()),
                new PackageAdminService.StepInput(2, "KHAM", "Kham", true, w.resA(), w.group(), null, 10, 30, List.of(1)));
        try {
            assertEquals(ErrorCode.ADM_STEP_GRAPH_INVALID.getCode(), admin(w, () -> adminService.createVersion(w.p1(), newPrice, List.of(
                    new PackageAdminService.StepInput(1, "TIEP_NHAN", "a", true, w.resA(), null, null, 0, 10, List.of(2)),
                    new PackageAdminService.StepInput(2, "KHAM", "b", true, w.resA(), null, null, 10, 10, List.of(1))))).code(), "S2 chu trình");
            assertEquals(ErrorCode.ADM_OFFSET_INVALID.getCode(), admin(w, () -> adminService.createVersion(w.p1(), newPrice, List.of(
                    new PackageAdminService.StepInput(1, "TIEP_NHAN", "a", true, w.resA(), null, null, 0, 10, List.of()),
                    new PackageAdminService.StepInput(2, "KHAM", "b", true, w.resA(), null, null, 5, 10, List.of(1))))).code());
            assertEquals(OK, admin(w, () -> adminService.createVersion(w.p1(), newPrice, steps)).code());
            Integer newBooking = bookOk(w, w.patient(1), w.p1(), today(), t);
            ReceptionResponse oldR = (ReceptionResponse) receive(w.staffId(), oldBooking, true).value();
            ReceptionResponse newR = (ReceptionResponse) receive(w.staffId(), newBooking, true).value();
            assertEquals(0, PackageItFixture.P1_PRICE.compareTo(oldR.getInvoice().getTotal()), "giá chốt cũ");
            assertEquals(3, oldR.getSteps().size(), "bước cũ");
            assertEquals(0, newPrice.compareTo(newR.getInvoice().getTotal()), "giá phiên bản mới");
            assertEquals(2, newR.getSteps().size());
            assertEquals(1L, fixture.writesOf(oldBooking).get("chi_dinh"));
            assertEquals(0L, fixture.writesOf(newBooking).get("chi_dinh"));
        } finally {
            fixture.resetBusiness(w);
            jdbcTemplate.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = ? WHERE id_dich_vu = ?", w.p1Version(), w.p1());
        }
    }

    // ------------------------------------------------------------------------------------------------ hồi quy nhánh bác sĩ

    @Test
    void h2_bodyWithDoctorAndPackageIsRejected() {
        AppointmentRequest request = new AppointmentRequest();
        request.setPatientId(w.patient(0));
        request.setDoctorId(w.scheduledDoctor());
        request.setHealthPlanId(w.p1());
        request.setDate(tomorrow());
        request.setTime(T);
        assertEquals(ErrorCode.APPOINTMENT_TARGET_INVALID.getCode(),
                as(w.staffId(), "LE_TAN", () -> appointmentService.createAppointment(request)).code());
    }

    @Test
    void h3_doctorAndPackageBookingSamePatientConcurrently() throws Exception {
        LocalDate day = tomorrow();
        fixture.schedule(w, day);
        int doctorWins = 0;
        int packageWins = 0;
        for (int round = 0; round < ROUNDS; round++) {
            fixture.allocate(w, day, T.plusMinutes(30), 3);
            fixture.openSlot(w.p1(), day, T, 5);
            Integer patient = w.patient(round % 50);
            AppointmentRequest doctorRequest = new AppointmentRequest();
            doctorRequest.setPatientId(patient);
            doctorRequest.setDoctorId(w.scheduledDoctor());
            doctorRequest.setDate(day);
            doctorRequest.setTime(T);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> as(w.staffId(), "LE_TAN", () -> appointmentService.createAppointment(doctorRequest)),
                    () -> book(w, w.staff2Id(), patient, w.p1(), day, T)));
            assertEquals(1, count(r, OK), "vòng " + round + " " + r);
            assertEquals(1, count(r, ErrorCode.APPOINTMENT_PATIENT_BUSY.getCode()), "không treo, không APPT_409_LOCK (vòng " + round + ")");
            if (r.get(0).ok()) {
                doctorWins++;
            } else {
                packageWins++;
            }
            invariants();
            fixture.resetSlotsKeepAllocation(w);
        }
        PackageSlotCloseConcurrencyIT.report("h3_doctorAndPackageBookingSamePatientConcurrently",
                Map.of("bac-si-thang", doctorWins, "goi-thang", packageWins));
    }

    // ------------------------------------------------------------------------------------------------ khóa hàng loạt, DTO

    @Test
    void l2_overlappingBulkClosesDoNotDeadlock() throws Exception {
        LocalDate day = tomorrow();
        List<LocalTime> first = List.of(LocalTime.of(8, 0), LocalTime.of(8, 30), LocalTime.of(9, 0), LocalTime.of(9, 30));
        List<LocalTime> second = List.of(LocalTime.of(9, 30), LocalTime.of(9, 0), LocalTime.of(10, 0), LocalTime.of(10, 30));
        for (int round = 0; round < ROUNDS; round++) {
            for (LocalTime t : List.of(LocalTime.of(8, 0), LocalTime.of(8, 30), LocalTime.of(9, 0), LocalTime.of(9, 30),
                    LocalTime.of(10, 0), LocalTime.of(10, 30))) {
                fixture.openSlot(w.p1(), day, t, 5);
            }
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> admin(w, () -> adminService.bulk(w.p1(), day, day, first, null, PackageAdminService.CLOSED)),
                    () -> admin(w, () -> adminService.bulk(w.p1(), day, day, second, null, PackageAdminService.CLOSED))));
            assertEquals(2, count(r, OK), "vòng " + round + " " + r);
            assertEquals(6, fixture.count("SELECT COUNT(*) FROM suat_goi_kham WHERE id_dich_vu = :p AND trang_thai = 'CLOSED'",
                    new MapSqlParameterSource("p", w.p1())));
            fixture.resetBusiness(w);
        }
    }

    @Test
    void x1_dtoShapes() throws Exception {
        LocalTime t = nextTodayBucket();
        fixture.allocate(w, today(), t.plusMinutes(30), 1);
        fixture.openSlot(w.p1(), today(), t, 5);
        Integer appointment = bookOk(w, w.patient(0), w.p1(), today(), t);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        JsonNode reception = mapper.valueToTree(receive(w.staffId(), appointment, true).value());
        for (String key : List.of("outcome", "recordId", "recordCode", "invoice", "steps", "extras")) {
            assertTrue(reception.has(key), "thiếu " + key);
        }
        JsonNode step = reception.get("steps").get(0);
        for (String key : List.of("stepId", "order", "type", "name", "required", "state", "startedAt", "finishedAt", "performedBy",
                "labOrderId", "skipReason", "canStart", "blockedBy", "version")) {
            assertTrue(step.has(key), "bước thiếu " + key);
        }
        assertEquals("HOAN_THANH", step.get("state").asText(), "bước tiếp nhận tự hoàn thành");
        assertTrue(reception.get("steps").get(1).get("canStart").asBoolean());
        assertEquals(1, reception.get("steps").get(2).get("blockedBy").size());
        JsonNode line = reception.get("invoice").get("lines").get(0);
        assertEquals("PACKAGE", line.get("kind").asText());
        JsonNode slots = mapper.valueToTree(as(w.staffId(), "LE_TAN", () -> slotQuery.slots(w.p1(), today())).value());
        JsonNode slot = slots.get(0);
        for (String key : List.of("slotId", "time", "shift", "remaining", "state", "reasonCode")) {
            assertTrue(slot.has(key), "suất thiếu " + key);
        }
        assertEquals(t + ":00", slot.get("time").asText());
        // nhóm G chỉ có 1 bác sĩ ở khung khám và lịch vừa đặt đã giữ chỗ đó: suất hết theo nguồn lực, không theo sức chứa suất
        assertEquals("FULL", slot.get("state").asText());
        assertEquals(ErrorCode.PACKAGE_RESOURCE_FULL.getCode(), slot.get("reasonCode").asText());
        assertEquals(0, slot.get("remaining").asInt());
    }

    // ------------------------------------------------------------------------------------------------ tiện ích

    private void addExtraLine(Integer invoice, BigDecimal fee) {
        jdbcTemplate.update("INSERT INTO chi_tiet_hoa_don (id_hoa_don, id_dich_vu, phi_dich_vu, so_tien_thanh_toan, trang_thai, mo_ta)"
                + " VALUES (?, ?, ?, 0, 'CHUA_THANH_TOAN', 'IT PKG phat sinh')", invoice, w.labServiceId(), fee);
        jdbcTemplate.update("UPDATE hoa_don_thanh_toan SET tong_tien = tong_tien + ?, trang_thai = 'THANH_TOAN_MOT_PHAN'"
                + " WHERE id_hoa_don = ?", fee, invoice);
    }

    /** Thu tiền mặt như MedicalRecordWorkflow.payCash: khóa phiếu → hóa đơn → dòng phí rồi InvoiceServiceImpl.payCash. */
    private Result payCash(Integer record, List<Integer> services, BigDecimal amount) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        return as(w.staffId(), "LE_TAN", () -> template.execute(s -> {
            rowLocks.record(record);
            Invoice invoice = rowLocks.invoiceOfRecord(record).orElseThrow();
            List<InvoiceDetail> lines = rowLocks.invoiceLines(invoice.getId());
            invoiceService.payCash(invoice, lines, services, amount);
            return null;
        }));
    }

    @SuppressWarnings("unchecked")
    private static List<PackageSlotQuery.SlotView> castSlots(List<?> list) {
        return (List<PackageSlotQuery.SlotView>) list;
    }
}
