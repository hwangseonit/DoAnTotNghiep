package com.dcm.demo.service.booking;

import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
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
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dữ liệu thử của MỘT ca IT D8-link, gắn nhãn {@code tag}: 1 bệnh nhân, 1 dịch vụ DICH_VU, 4 lịch hẹn nhánh dịch vụ
 * (A, B, C, D) của bệnh nhân đó. Phiếu/hóa đơn được ghi trong transaction RIÊNG (REQUIRES_NEW, commit thật) theo yêu
 * cầu của từng ca. Kiểm tra/dọn chỉ theo ID của lượt; không TRUNCATE, không xóa theo điều kiện rộng.
 */
public class D8LinkItFixture {
    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate tx;
    private final NamedParameterJdbcTemplate jdbc;

    public D8LinkItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public record Ids(String tag, Integer patientId, Integer planId, List<Integer> appointments) {
        Integer appointment(int index) {
            return appointments.get(index);
        }
    }

    /** Tạo và COMMIT bệnh nhân, dịch vụ và 4 lịch hẹn của lượt (transaction riêng). */
    public Ids create(String tag, LocalDate date) {
        return tx.execute(status -> {
            Patient patient = new Patient();
            patient.setCode("D8L-" + tag);
            patient.setFullName("IT D8 link benh nhan " + tag);
            entityManager.persist(patient);
            HealthPlan plan = new HealthPlan();
            plan.setCode("IT-D8L-" + tag);
            plan.setName("IT D8 link dich vu " + tag);
            plan.setType(HealthPlan.ServiceType.DICH_VU);
            plan.setPrice(new BigDecimal("150000"));
            plan.setStatus(true);
            entityManager.persist(plan);
            List<Integer> appointments = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                Appointment appointment = new Appointment();
                appointment.setHealthPlan(plan);
                appointment.setPatient(patient);
                appointment.setDate(date);
                appointment.setTime(LocalTime.of(7 + i, 0));
                appointment.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
                appointment.setTotalAmount(new BigDecimal("150000"));
                entityManager.persist(appointment);
                appointments.add(appointment.getId());
            }
            entityManager.flush();
            return new Ids(tag, patient.getId(), plan.getId(), List.copyOf(appointments));
        });
    }

    /**
     * Ghi và COMMIT một phiếu của bệnh nhân lượt này qua mapping JPA (liên kết {@code appointmentId} có thể null).
     * Lỗi ràng buộc lan ra nguyên trạng để ca test chẩn đoán mã lỗi MySQL.
     */
    public Integer commitRecord(Ids ids, Integer appointmentId, String codeSuffix) {
        return tx.execute(status -> {
            MedicalRecord record = new MedicalRecord();
            record.setCode("D8L" + ids.tag() + codeSuffix);
            record.setPatient(entityManager.find(Patient.class, ids.patientId()));
            record.setHealthPlan(entityManager.find(HealthPlan.class, ids.planId()));
            if (appointmentId != null) {
                record.setAppointment(entityManager.find(Appointment.class, appointmentId));
            }
            entityManager.persist(record);
            entityManager.flush();
            return record.getId();
        });
    }

    /** Ghi và COMMIT một hóa đơn cho phiếu của lượt này. */
    public Integer commitInvoice(Ids ids, Integer recordId, String codeSuffix) {
        return tx.execute(status -> {
            Invoice invoice = new Invoice();
            invoice.setPatient(entityManager.find(Patient.class, ids.patientId()));
            invoice.setMedicalRecord(entityManager.find(MedicalRecord.class, recordId));
            invoice.setCode("D8LHD" + ids.tag() + codeSuffix);
            invoice.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
            entityManager.persist(invoice);
            entityManager.flush();
            return invoice.getId();
        });
    }

    /** INSERT trực tiếp (không qua mapping) một phiếu trỏ tới {@code appointmentId}: dùng để chứng minh FK của DB. */
    public void insertRecordRawLink(Ids ids, Integer appointmentId, String codeSuffix) {
        jdbc.update("INSERT INTO phieu_kham_benh (ma_phieu_kham, id_benh_nhan, id_dat_lich) VALUES (:code, :patient, :appointment)",
                new MapSqlParameterSource().addValue("code", "D8L" + ids.tag() + codeSuffix)
                        .addValue("patient", ids.patientId()).addValue("appointment", appointmentId));
    }

    // ---------------------------------------------------------------- đọc độc lập (ngoài transaction của ca)

    private MapSqlParameterSource scope(Ids ids) {
        return new MapSqlParameterSource().addValue("patient", ids.patientId()).addValue("plan", ids.planId())
                .addValue("appointments", ids.appointments());
    }

    public long recordsOfPatient(Ids ids) {
        return count("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan = :patient", scope(ids));
    }

    public long unlinkedRecordsOfPatient(Ids ids) {
        return count("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan = :patient AND id_dat_lich IS NULL", scope(ids));
    }

    public List<Integer> recordsLinkedTo(Integer appointmentId) {
        return jdbc.queryForList("SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_dat_lich = :appointment ORDER BY id_phieu_kham",
                new MapSqlParameterSource("appointment", appointmentId), Integer.class);
    }

    /** Một ID lịch chắc chắn không tồn tại tại thời điểm gọi (lớn hơn mọi ID hiện có). */
    public Integer missingAppointmentId() {
        Integer missing = jdbc.getJdbcTemplate().queryForObject("SELECT COALESCE(MAX(id_dat_lich), 0) + 1000000 FROM dat_lich_kham", Integer.class);
        Long exists = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham WHERE id_dat_lich = :id",
                new MapSqlParameterSource("id", missing), Long.class);
        if (exists == null || exists != 0) {
            throw new IllegalStateException("không chọn được ID lịch không tồn tại");
        }
        return missing;
    }

    /** Trạng thái ban đầu: 4 lịch của lượt đã commit, chưa có phiếu/hóa đơn nào của bệnh nhân hoặc trỏ tới các lịch đó. */
    public List<String> startProblems(Ids ids) {
        List<String> problems = new ArrayList<>();
        MapSqlParameterSource params = scope(ids);
        if (count("SELECT COUNT(*) FROM dat_lich_kham WHERE id_dat_lich IN (:appointments) AND id_benh_nhan = :patient", params) != 4) {
            problems.add("phải có đúng 4 lịch của lượt");
        }
        if (count("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan = :patient OR id_dat_lich IN (:appointments)", params) != 0) {
            problems.add("đã có phiếu gắn bệnh nhân/lịch của lượt");
        }
        if (count("SELECT COUNT(*) FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient", params) != 0) {
            problems.add("đã có hóa đơn của bệnh nhân lượt này");
        }
        return problems;
    }

    private long count(String sql, MapSqlParameterSource params) {
        Long value = jdbc.queryForObject(sql, params, Long.class);
        return value == null ? 0 : value;
    }

    // ---------------------------------------------------------------- dọn đúng phạm vi lượt

    private static final String RECORDS = "SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_benh_nhan = :patient"
            + " OR id_dat_lich IN (:appointments)";

    /** Dọn theo thứ tự khóa ngoại (hóa đơn → phiếu → lịch → dịch vụ → bệnh nhân), chỉ theo ID của lượt. */
    public Map<String, Integer> cleanup(Ids ids) {
        return tx.execute(status -> {
            MapSqlParameterSource params = scope(ids);
            Map<String, Integer> deleted = new LinkedHashMap<>();
            deleted.put("hoa_don_thanh_toan", jdbc.update("DELETE FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient"
                    + " OR id_phieu_kham IN (SELECT id_phieu_kham FROM (" + RECORDS + ") r)", params));
            deleted.put("phieu_kham_benh", jdbc.update("DELETE FROM phieu_kham_benh WHERE id_benh_nhan = :patient"
                    + " OR id_dat_lich IN (:appointments)", params));
            deleted.put("dat_lich_kham", jdbc.update("DELETE FROM dat_lich_kham WHERE id_dat_lich IN (:appointments)", params));
            deleted.put("dich_vu_kham", jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu = :plan", params));
            deleted.put("benh_nhan", jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan = :patient", params));
            return deleted;
        });
    }

    /** Số dòng còn sót của lượt sau cleanup (phải bằng 0). */
    public long remaining(Ids ids) {
        MapSqlParameterSource params = scope(ids);
        return count("SELECT (SELECT COUNT(*) FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient)"
                + " + (SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan = :patient OR id_dat_lich IN (:appointments))"
                + " + (SELECT COUNT(*) FROM dat_lich_kham WHERE id_dat_lich IN (:appointments))"
                + " + (SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu = :plan)"
                + " + (SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan = :patient)", params);
    }
}
