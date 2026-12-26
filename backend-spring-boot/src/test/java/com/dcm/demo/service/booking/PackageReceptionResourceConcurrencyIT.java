package com.dcm.demo.service.booking;

import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AffectedResourceException;
import com.dcm.demo.exception.ErrorCode;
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
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * N2 (hợp đồng D8-PKG mục 9.4, 15): tiếp nhận lịch gói đồng thời với (a) tắt nguồn lực qua API, (b) gỡ phân bổ bác sĩ,
 * (c) giảm sức chứa nguồn lực, (d) đổi trạng thái nguồn lực ngoài lệnh quản trị (giao dịch giữ cùng khóa FOR UPDATE, mô
 * phỏng "dữ liệu bị đổi thẳng" của mục 6/A2). Mỗi tổ hợp {@value PackageItSupport#ROUNDS} vòng đảo thứ tự. Cuối mỗi vòng:
 * hoặc (i) đủ bộ 1 phiếu PKL, 1 hóa đơn, 1 dòng phí, 1 chỉ định, 3 dòng tiến trình, lịch HOAN_THANH, thu đúng S một lần;
 * hoặc (ii) RCP_409_RESOURCE_UNAVAILABLE, không có ghi nào, lịch vẫn DA_XAC_NHAN. Không bao giờ có trạng thái nửa vời.
 */
@SpringJUnitConfig(PackageItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PackageReceptionResourceConcurrencyIT extends PackageItSupport {
    static final Map<String, Long> FULL_SET = Map.of("phieu", 1L, "hoa_don", 1L, "dong_phi", 1L, "chi_dinh", 1L, "tien_trinh", 3L);
    static final Map<String, Long> NO_WRITES = Map.of("phieu", 0L, "hoa_don", 0L, "dong_phi", 0L, "chi_dinh", 0L, "tien_trinh", 0L);

    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    JdbcTemplate jdbcTemplate;

    private PackageItFixture.World w;
    private ExecutorService pool;
    private LocalTime t;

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

    /** Một lịch P1 hôm nay ở khung kế tiếp, nhóm G có {@code doctors} bác sĩ ở khung khám (t+30). */
    private Integer prepare(int round, int doctors) {
        t = nextTodayBucket();
        LocalDate today = today();
        fixture.allocate(w, today, t.plusMinutes(30), doctors);
        fixture.openSlot(w.p1(), today, t, 5);
        return bookOk(w, w.patient(round % w.patients().size()), w.p1(), today, t);
    }

    private void assertReceived(Integer appointment, Result reception, int round) {
        assertEquals(OK, reception.code(), "vòng " + round);
        assertEquals(ReceptionResponse.Outcome.CREATED, ((ReceptionResponse) reception.value()).getOutcome());
        assertEquals("HOAN_THANH", fixture.status(appointment));
        assertEquals(FULL_SET, fixture.writesOf(appointment), "đủ bộ ghi (vòng " + round + ")");
        assertEquals(0, PackageItFixture.P1_PRICE.compareTo(fixture.paidOf(appointment)), "thu đúng S một lần");
    }

    private void assertUntouched(Integer appointment, Result reception, int round) {
        assertEquals(ErrorCode.RECEPTION_RESOURCE_UNAVAILABLE.getCode(), reception.code(), "vòng " + round);
        assertFalse(((AffectedResourceException) reception.value()).getAffected().isEmpty(), "kèm danh sách ảnh hưởng");
        assertEquals("DA_XAC_NHAN", fixture.status(appointment));
        assertEquals(NO_WRITES, fixture.writesOf(appointment), "không ghi gì (vòng " + round + ")");
    }

    private void cleanRound() {
        fixture.resetBusiness(w);
    }

    @Test
    void n2a_receptionVersusDeactivateRoomViaApi() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Integer appointment = prepare(round, 1);
            int version = version(w.resA());
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> receive(w.staffId(), appointment, true),
                    () -> admin(w, () -> adminService.updateResource(w.resA(), false, null, version))));
            // rào mục 6: trước tiếp nhận còn lịch chờ giữ chỗ, sau tiếp nhận còn tiến trình chưa xong → admin luôn bị từ chối
            assertEquals(ErrorCode.ADM_RESOURCE_HAS_BOOKINGS.getCode(), r.get(1).code(), "vòng " + round);
            assertReceived(appointment, r.get(0), round);
            assertTrue(active(w.resA()));
            cleanRound();
        }
    }

    @Test
    void n2b_receptionVersusRemoveDoctorAllocation() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Integer appointment = prepare(round, 1);
            LocalDateTime bucket = LocalDateTime.of(today(), t.plusMinutes(30));
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> receive(w.staffId(), appointment, true),
                    () -> admin(w, () -> adminService.allocate(w.groupDoctors().get(0), bucket, null))));
            assertEquals(ErrorCode.ADM_CAPACITY_BELOW_HELD.getCode(), r.get(1).code(), "gỡ bác sĩ duy nhất đang giữ chỗ (vòng " + round + ")");
            assertReceived(appointment, r.get(0), round);
            cleanRound();
        }
    }

    @Test
    void n2c_receptionVersusReduceRoomCapacity() throws Exception {
        int reduceOk = 0;
        for (int round = 0; round < ROUNDS; round++) {
            Integer appointment = prepare(round, 1);
            int version = version(w.resA());
            // vòng chẵn: giảm xuống đúng số đang giữ (1) — hợp lệ; vòng lẻ: xuống 0 — dưới số giữ
            int target = round % 2 == 0 ? 1 : 0;
            Map<LocalTime, Integer> capacities = new LinkedHashMap<>();
            for (int m = 0; m < 24 * 60; m += 30) {
                capacities.put(LocalTime.of(m / 60, m % 60), 5);
            }
            capacities.put(t, target);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> receive(w.staffId(), appointment, true),
                    () -> admin(w, () -> adminService.updateResource(w.resA(), null, capacities, version))));
            if (target == 1) {
                assertEquals(OK, r.get(1).code(), "vòng " + round);
                reduceOk++;
            } else {
                assertEquals(ErrorCode.ADM_CAPACITY_BELOW_HELD.getCode(), r.get(1).code(), "vòng " + round);
            }
            assertReceived(appointment, r.get(0), round);
            cleanRound();
        }
        PackageSlotCloseConcurrencyIT.report("n2c_receptionVersusReduceRoomCapacity", Map.of("giam-hop-le", reduceOk));
    }

    @Test
    void n2d_receptionVersusOutOfBandDeactivation() throws Exception {
        int receptionFirst = 0;
        int changeFirst = 0;
        for (int round = 0; round < ROUNDS; round++) {
            Integer appointment = prepare(round, 1);
            List<Result> r = race(pool, round, List.<Callable<Result>>of(
                    () -> receive(w.staffId(), appointment, true),
                    () -> directDeactivate(w.resB())));
            assertEquals(OK, r.get(1).code(), "đổi ngoài lệnh luôn commit (vòng " + round + ")");
            if (r.get(0).ok()) {
                receptionFirst++;
                assertReceived(appointment, r.get(0), round);
            } else {
                changeFirst++;
                assertUntouched(appointment, r.get(0), round);
            }
            assertFalse(active(w.resB()));
            cleanRound();
        }
        PackageSlotCloseConcurrencyIT.report("n2d_receptionVersusOutOfBandDeactivation",
                Map.of("tiep-nhan-truoc", receptionFirst, "doi-truoc", changeFirst));
        assertTrue(receptionFirst + changeFirst == ROUNDS);
    }

    /** Giao dịch riêng giữ FOR UPDATE trên nguồn lực (cùng thứ tự khóa của lệnh admin) rồi tắt thẳng, không qua rào. */
    private Result directDeactivate(Integer resource) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        template.setTimeout(10);
        try {
            template.executeWithoutResult(s -> {
                jdbcTemplate.queryForObject("SELECT id_nguon_luc FROM nguon_luc WHERE id_nguon_luc = ? FOR UPDATE", Integer.class, resource);
                jdbcTemplate.update("UPDATE nguon_luc SET hoat_dong = b'0', version = version + 1 WHERE id_nguon_luc = ?", resource);
            });
            return new Result(OK, null);
        } catch (RuntimeException e) {
            return new Result("EXCEPTION:" + e.getClass().getSimpleName(), e);
        }
    }

    private int version(Integer resource) {
        return (int) fixture.count("SELECT version FROM nguon_luc WHERE id_nguon_luc = :r", new MapSqlParameterSource("r", resource));
    }

    private boolean active(Integer resource) {
        return fixture.count("SELECT hoat_dong + 0 FROM nguon_luc WHERE id_nguon_luc = :r", new MapSqlParameterSource("r", resource)) == 1;
    }
}
