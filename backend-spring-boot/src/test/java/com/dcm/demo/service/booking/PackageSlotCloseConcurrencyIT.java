package com.dcm.demo.service.booking;

import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.service.pkg.PackageAdminService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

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
 * N1 (hợp đồng D8-PKG mục 15): đặt lịch gói đồng thời với đóng suất, giảm sức chứa suất và giảm sức chứa nguồn lực.
 * Mỗi tổ hợp {@value PackageItSupport#ROUNDS} vòng, đảo thứ tự xuất phát; cuối mỗi vòng kiểm bất biến: kết quả là một trong
 * hai thứ tự tuần tự hợp lệ, không giữ chỗ mồ côi/thiếu, không ô nào vượt sức chứa.
 */
@SpringJUnitConfig(PackageItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PackageSlotCloseConcurrencyIT extends PackageItSupport {
    /** P1 tại giờ đến t giữ A@t, B@t, A@t+30, G@t+30. */
    static final int P1_HOLDS = 4;
    static final LocalTime T = LocalTime.of(8, 0);

    private PackageItFixture.World w;
    private ExecutorService pool;

    @BeforeAll
    void setUp() {
        w = fixture.create(String.format("%04d", ThreadLocalRandom.current().nextInt(10_000)));
        pool = pool(2);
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

    private LocalDate day() {
        return tomorrow();
    }

    private void invariants(Integer slot) {
        assertEquals(0, fixture.overbookedCells(w), "không ô nguồn lực nào vượt sức chứa");
        assertEquals(0, fixture.holdAnomalies(w), "không lịch chờ thiếu giữ chỗ, không lịch hủy còn giữ chỗ");
        long booked = fixture.count("SELECT COUNT(*) FROM dat_lich_kham WHERE id_suat = :s AND trang_thai = 'DA_XAC_NHAN'",
                new MapSqlParameterSource("s", slot));
        long capacity = fixture.count("SELECT suc_chua FROM suat_goi_kham WHERE id_suat = :s", new MapSqlParameterSource("s", slot));
        assertTrue(booked <= capacity, "số lịch không vượt sức chứa suất");
    }

    @Test
    void n1_bookVersusCloseSlot() throws Exception {
        fixture.allocate(w, day(), T.plusMinutes(30), 3);
        int bookFirst = 0;
        int closeFirst = 0;
        for (int round = 0; round < ROUNDS; round++) {
            Integer slot = fixture.openSlot(w.p1(), day(), T, 5);
            Integer patient = w.patient(round % w.patients().size());
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> book(w, w.staffId(), patient, w.p1(), day(), T),
                    () -> admin(w, () -> adminService.updateSlot(slot, null, PackageAdminService.CLOSED, 0))));
            Result booking = r.get(0);
            Result close = r.get(1);
            assertEquals(OK, close.code(), "đóng suất luôn thành công (vòng " + round + ")");
            List<Integer> appointments = fixture.appointmentsOfSlot(slot);
            if (booking.ok()) {
                bookFirst++;
                assertEquals(1, appointments.size());
                assertEquals(P1_HOLDS, fixture.holds(appointments.get(0)));
                assertEquals(1L, ((PackageAdminService.SlotView) close.value()).booked(), "đóng sau đặt trả số lịch đã giữ");
            } else {
                closeFirst++;
                assertEquals(ErrorCode.PACKAGE_SLOT_CLOSED.getCode(), booking.code(), "vòng " + round);
                assertEquals(0, appointments.size());
            }
            assertEquals("CLOSED", fixture.jdbcString("SELECT trang_thai FROM suat_goi_kham WHERE id_suat = :s", slot));
            invariants(slot);
            fixture.resetSlotsKeepAllocation(w);
        }
        report("n1_bookVersusCloseSlot", Map.of("dat-truoc", bookFirst, "dong-truoc", closeFirst));
    }

    @Test
    void n1_bookVersusReduceSlotCapacity() throws Exception {
        fixture.allocate(w, day(), T.plusMinutes(30), 3);
        int bookFirst = 0;
        int reduceFirst = 0;
        for (int round = 0; round < ROUNDS; round++) {
            Integer slot = fixture.openSlot(w.p1(), day(), T, 1);
            Integer patient = w.patient(round % w.patients().size());
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> book(w, w.staffId(), patient, w.p1(), day(), T),
                    () -> admin(w, () -> adminService.updateSlot(slot, 0, null, 0))));
            Result booking = r.get(0);
            Result reduce = r.get(1);
            long capacity = fixture.count("SELECT suc_chua FROM suat_goi_kham WHERE id_suat = :s", new MapSqlParameterSource("s", slot));
            if (booking.ok()) {
                bookFirst++;
                assertEquals(ErrorCode.ADM_CAPACITY_BELOW_HELD.getCode(), reduce.code(), "vòng " + round);
                assertEquals(1, capacity);
                assertEquals(P1_HOLDS, fixture.holds(fixture.appointmentsOfSlot(slot).get(0)));
            } else {
                reduceFirst++;
                assertEquals(OK, reduce.code(), "vòng " + round);
                assertEquals(ErrorCode.PACKAGE_FULL.getCode(), booking.code(), "vòng " + round);
                assertEquals(0, capacity);
                assertEquals(0, fixture.appointmentsOfSlot(slot).size());
            }
            invariants(slot);
            fixture.resetSlotsKeepAllocation(w);
        }
        report("n1_bookVersusReduceSlotCapacity", Map.of("dat-truoc", bookFirst, "giam-truoc", reduceFirst));
    }

    @Test
    void n1_bookVersusReduceResourceCapacity() throws Exception {
        fixture.allocate(w, day(), T.plusMinutes(30), 3);
        int bookFirst = 0;
        int reduceFirst = 0;
        for (int round = 0; round < ROUNDS; round++) {
            fixture.roomCapacity(w.resB(), 1);
            Integer slot = fixture.openSlot(w.p1(), day(), T, 5);
            Integer patient = w.patient(round % w.patients().size());
            int version = (int) fixture.count("SELECT version FROM nguon_luc WHERE id_nguon_luc = :r",
                    new MapSqlParameterSource("r", w.resB()));
            Map<LocalTime, Integer> reduced = new java.util.LinkedHashMap<>();
            for (int m = 0; m < 24 * 60; m += 30) {
                reduced.put(LocalTime.of(m / 60, m % 60), 1);
            }
            reduced.put(T, 0);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> book(w, w.staffId(), patient, w.p1(), day(), T),
                    () -> admin(w, () -> adminService.updateResource(w.resB(), null, reduced, version))));
            Result booking = r.get(0);
            Result reduce = r.get(1);
            if (booking.ok()) {
                bookFirst++;
                assertEquals(ErrorCode.ADM_CAPACITY_BELOW_HELD.getCode(), reduce.code(), "vòng " + round);
                assertEquals(P1_HOLDS, fixture.holds(fixture.appointmentsOfSlot(slot).get(0)));
            } else {
                reduceFirst++;
                assertEquals(OK, reduce.code(), "vòng " + round);
                assertEquals(ErrorCode.PACKAGE_RESOURCE_FULL.getCode(), booking.code(), "vòng " + round);
                assertEquals(0, fixture.appointmentsOfSlot(slot).size());
            }
            invariants(slot);
            fixture.resetSlotsKeepAllocation(w);
        }
        report("n1_bookVersusReduceResourceCapacity", Map.of("dat-truoc", bookFirst, "giam-truoc", reduceFirst));
    }

    static void report(String name, Map<String, Integer> counts) {
        System.out.println("[IT-PKG] " + name + " " + counts);
    }
}
