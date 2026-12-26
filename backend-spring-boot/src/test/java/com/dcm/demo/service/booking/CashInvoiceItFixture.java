package com.dcm.demo.service.booking;

import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Patient;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dữ liệu thử của MỘT ca IT hóa đơn tiền mặt, gắn nhãn {@code tag}: 1 bệnh nhân, 1 dịch vụ DICH_VU giá 150000 (không
 * phòng, không thành phần). Phiếu khám và hóa đơn KHÔNG được tạo ở đây — chúng thuộc transaction của ca test.
 * Kiểm tra/dọn chỉ theo ID của lượt này; không TRUNCATE, không xóa theo điều kiện rộng.
 */
public class CashInvoiceItFixture {
    static final BigDecimal PRICE = new BigDecimal("150000");

    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate tx;
    private final NamedParameterJdbcTemplate jdbc;

    public CashInvoiceItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public record Ids(String tag, Integer patientId, Integer planId, String planName) {
    }

    /** Tạo và COMMIT bệnh nhân + dịch vụ của lượt (transaction riêng, trước transaction của ca test). */
    public Ids create(String tag) {
        return tx.execute(status -> {
            Patient patient = new Patient();
            patient.setCode("ITE4-" + tag);
            patient.setFullName("IT E4 benh nhan " + tag);
            entityManager.persist(patient);
            HealthPlan plan = new HealthPlan();
            plan.setCode("IT-E4-" + tag);
            plan.setName("IT E4 dich vu " + tag);
            plan.setType(HealthPlan.ServiceType.DICH_VU);
            plan.setPrice(PRICE);
            plan.setStatus(true);
            entityManager.persist(plan);
            entityManager.flush();
            return new Ids(tag, patient.getId(), plan.getId(), plan.getName());
        });
    }

    /**
     * Lưu phiếu khám trong transaction ĐANG MỞ của ca test (không mở transaction riêng): bệnh nhân và dịch vụ của
     * lượt, không bác sĩ. Trả về phiếu đã được quản lý, có ID.
     */
    public MedicalRecord persistRecordInCurrentTransaction(Ids ids) {
        MedicalRecord record = new MedicalRecord();
        record.setCode("ITE4" + ids.tag());
        record.setPatient(entityManager.find(Patient.class, ids.patientId()));
        record.setHealthPlan(entityManager.find(HealthPlan.class, ids.planId()));
        entityManager.persist(record);
        entityManager.flush();
        return record;
    }

    /** Đẩy mọi thay đổi đang chờ của transaction hiện tại xuống MySQL (chưa commit). */
    public void flushCurrentTransaction() {
        entityManager.flush();
    }

    /**
     * Đếm trong CHÍNH transaction đang mở (cùng kết nối) để chứng minh flush đã ghi xuống DB trước commit/rollback.
     * Câu SQL dùng tham số vị trí {@code ?1}.
     */
    public long countInCurrentTransaction(String sql, Integer id) {
        Object value = entityManager.createNativeQuery(sql).setParameter(1, id).getSingleResult();
        return ((Number) value).longValue();
    }

    /** ID hóa đơn của phiếu, đọc trong CHÍNH transaction đang mở (sau flush). Lỗi nếu không có đúng một hóa đơn. */
    public Integer invoiceIdInCurrentTransaction(Integer recordId) {
        List<?> rows = entityManager.createNativeQuery(
                "SELECT id_hoa_don FROM hoa_don_thanh_toan WHERE id_phieu_kham = ?1").setParameter(1, recordId).getResultList();
        if (rows.size() != 1) {
            throw new IllegalStateException("phiếu " + recordId + " phải có đúng 1 hóa đơn trong transaction, có " + rows.size());
        }
        return ((Number) rows.get(0)).intValue();
    }

    // ---------------------------------------------------------------- đọc độc lập (ngoài transaction của ca)

    private MapSqlParameterSource scope(Ids ids) {
        return new MapSqlParameterSource().addValue("patient", ids.patientId()).addValue("plan", ids.planId());
    }

    private static final String RECORDS = "SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_benh_nhan = :patient OR id_goi_kham = :plan";
    private static final String INVOICES = "SELECT id_hoa_don FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient"
            + " OR id_phieu_kham IN (" + RECORDS + ")";

    /** Phiếu khám, hóa đơn, dòng hóa đơn của lượt đã COMMIT (đếm theo bệnh nhân/dịch vụ của lượt). */
    public Map<String, Long> committedBusinessRows(Ids ids) {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("phieu_kham_benh", count("SELECT COUNT(*) FROM (" + RECORDS + ") r", ids));
        counts.put("hoa_don_thanh_toan", count("SELECT COUNT(*) FROM (" + INVOICES + ") i", ids));
        counts.put("chi_tiet_hoa_don", count("SELECT COUNT(*) FROM chi_tiet_hoa_don WHERE id_dich_vu = :plan"
                + " OR id_hoa_don IN (" + INVOICES + ")", ids));
        return counts;
    }

    public List<Map<String, Object>> committedRecord(Integer recordId) {
        return jdbc.queryForList("SELECT id_phieu_kham, id_benh_nhan, id_goi_kham, id_bac_si FROM phieu_kham_benh"
                + " WHERE id_phieu_kham = :id", new MapSqlParameterSource("id", recordId));
    }

    public List<Map<String, Object>> committedInvoicesOfRecord(Integer recordId) {
        return jdbc.queryForList("SELECT id_hoa_don, id_benh_nhan, id_phieu_kham, ma_hoa_don, phuong_thuc, tong_tien,"
                + " so_tien_thanh_toan, trang_thai FROM hoa_don_thanh_toan WHERE id_phieu_kham = :id",
                new MapSqlParameterSource("id", recordId));
    }

    public List<Map<String, Object>> committedDetailsOfInvoice(Integer invoiceId) {
        return jdbc.queryForList("SELECT id, id_hoa_don, id_dich_vu, phi_dich_vu, so_tien_thanh_toan,"
                + " phuong_thuc_thanh_toan, trang_thai, mo_ta FROM chi_tiet_hoa_don WHERE id_hoa_don = :id",
                new MapSqlParameterSource("id", invoiceId));
    }

    /** Số dòng đã commit theo đúng ID bắt được trong transaction đã rollback (phải bằng 0). */
    public long committedByIds(Integer recordId, Integer invoiceId) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("record", recordId).addValue("invoice", invoiceId);
        Long total = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = :record)"
                + " + (SELECT COUNT(*) FROM hoa_don_thanh_toan WHERE id_hoa_don = :invoice OR id_phieu_kham = :record)"
                + " + (SELECT COUNT(*) FROM chi_tiet_hoa_don WHERE id_hoa_don = :invoice)", params, Long.class);
        return total == null ? 0 : total;
    }

    /** Trạng thái ban đầu: fixture vừa tạo, chưa có phiếu/hóa đơn nào gắn với bệnh nhân hoặc dịch vụ của lượt. */
    public List<String> startProblems(Ids ids) {
        List<String> problems = new java.util.ArrayList<>();
        if (count("SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan = :patient", ids) != 1) {
            problems.add("bệnh nhân của lượt chưa được commit");
        }
        if (count("SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu = :plan AND trang_thai = 1", ids) != 1) {
            problems.add("dịch vụ của lượt chưa được commit hoặc không hoạt động");
        }
        if (committedBusinessRows(ids).values().stream().anyMatch(n -> n != 0)) {
            problems.add("đã có phiếu/hóa đơn gắn với fixture trước khi chạy");
        }
        return problems;
    }

    private long count(String sql, Ids ids) {
        Long value = jdbc.queryForObject(sql, scope(ids), Long.class);
        return value == null ? 0 : value;
    }

    // ---------------------------------------------------------------- dọn đúng phạm vi lượt

    /** Dọn theo thứ tự khóa ngoại, chỉ theo bệnh nhân/dịch vụ của lượt. Trả về số dòng xóa theo bảng. */
    public Map<String, Integer> cleanup(Ids ids) {
        return tx.execute(status -> {
            MapSqlParameterSource params = scope(ids);
            Map<String, Integer> deleted = new LinkedHashMap<>();
            deleted.put("chi_tiet_hoa_don", jdbc.update("DELETE FROM chi_tiet_hoa_don WHERE id_dich_vu = :plan"
                    + " OR id_hoa_don IN (SELECT id_hoa_don FROM (" + INVOICES + ") i)", params));
            deleted.put("hoa_don_thanh_toan", jdbc.update("DELETE FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient"
                    + " OR id_phieu_kham IN (SELECT id_phieu_kham FROM (" + RECORDS + ") r)", params));
            deleted.put("phieu_kham_benh", jdbc.update("DELETE FROM phieu_kham_benh WHERE id_benh_nhan = :patient"
                    + " OR id_goi_kham = :plan", params));
            deleted.put("dich_vu_kham", jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu = :plan", params));
            deleted.put("benh_nhan", jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan = :patient", params));
            return deleted;
        });
    }

    /** Số dòng còn sót của lượt sau cleanup (phải bằng 0). */
    public long remaining(Ids ids) {
        return committedBusinessRows(ids).values().stream().mapToLong(Long::longValue).sum()
                + count("SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu = :plan", ids)
                + count("SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan = :patient", ids);
    }
}
