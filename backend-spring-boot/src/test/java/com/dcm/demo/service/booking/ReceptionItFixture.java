package com.dcm.demo.service.booking;

import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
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
 * Dữ liệu thử của MỘT ca IT tiếp nhận D8-R1, gắn nhãn {@code tag}: 1 bằng cấp, 1 bác sĩ, 1 bệnh nhân, 1 lễ tân và các
 * lịch hẹn nhánh bác sĩ trong NGÀY HÔM NAY (giờ VN) với giá snapshot cho trước; KB001 dùng lại nếu schema đã có, chỉ
 * tạo (và chỉ xóa) khi lượt này tạo ra. Ghi/dọn trong transaction riêng (commit thật); đọc kiểm tra bằng JDBC độc lập.
 * Không TRUNCATE, không xóa theo điều kiện rộng: mọi DELETE giới hạn theo ID của lượt.
 */
public class ReceptionItFixture {
    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate tx;
    private final NamedParameterJdbcTemplate jdbc;

    public ReceptionItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public record Ids(String tag, Integer examFeeId, boolean examFeeOwned, Integer degreeId, Integer doctorId,
                      Integer patientId, Integer staffId, List<Integer> appointments) {
        Integer appointment(int index) {
            return appointments.get(index);
        }
    }

    /** Tạo và COMMIT dữ liệu của lượt; mỗi phần tử {@code amounts} là một lịch DA_XAC_NHAN hôm nay, giờ 07:00 + i. */
    public Ids create(String tag, LocalDate today, BigDecimal... amounts) {
        return tx.execute(status -> {
            List<HealthPlan> existing = entityManager.createQuery("SELECT h FROM HealthPlan h WHERE h.code = :code", HealthPlan.class)
                    .setParameter("code", HealthPlan.EXAM_FEE_CODE).getResultList();
            HealthPlan examFee;
            boolean owned = existing.isEmpty();
            if (owned) {
                examFee = new HealthPlan();
                examFee.setCode(HealthPlan.EXAM_FEE_CODE);
                examFee.setName("Phí khám bệnh");
                examFee.setType(HealthPlan.ServiceType.KHAC);
                examFee.setPrice(BigDecimal.ZERO);
                examFee.setStatus(false);
                entityManager.persist(examFee);
            } else {
                examFee = existing.get(0);
            }
            Degree degree = new Degree();
            degree.setDegreeName("IT-RCP-" + tag);
            degree.setExaminationFee(new BigDecimal("100000")); // khác S: chứng minh tiếp nhận dùng snapshot trên lịch
            entityManager.persist(degree);
            Doctor doctor = new Doctor();
            doctor.setFullName("IT RCP bac si " + tag);
            doctor.setDegree(degree);
            doctor.setStatus(true);
            entityManager.persist(doctor);
            Patient patient = new Patient();
            patient.setCode("RCP-" + tag);
            patient.setFullName("IT RCP benh nhan " + tag);
            entityManager.persist(patient);
            User staff = new User();
            staff.setEmail("it-rcp-" + tag + "@pk-booking-it.test");
            staff.setName("IT RCP le tan " + tag);
            staff.setRole(User.Role.LE_TAN);
            staff.setStatus(true);
            entityManager.persist(staff);
            List<Integer> appointments = new ArrayList<>();
            for (int i = 0; i < amounts.length; i++) {
                Appointment appointment = new Appointment();
                appointment.setDoctor(doctor);
                appointment.setPatient(patient);
                appointment.setDate(today);
                appointment.setTime(LocalTime.of(7 + i, 0));
                appointment.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
                appointment.setTotalAmount(amounts[i]);
                appointment.setSymptoms("IT RCP trieu chung " + i);
                entityManager.persist(appointment);
                appointments.add(appointment.getId());
            }
            entityManager.flush();
            return new Ids(tag, examFee.getId(), owned, degree.getDegreeId(), doctor.getId(), patient.getId(), staff.getId(),
                    List.copyOf(appointments));
        });
    }

    // ---------------------------------------------------------------- đọc độc lập (ngoài transaction của ca)

    private static MapSqlParameterSource scope(Ids ids) {
        return new MapSqlParameterSource().addValue("patient", ids.patientId()).addValue("doctor", ids.doctorId())
                .addValue("appointments", ids.appointments()).addValue("staff", ids.staffId())
                .addValue("degree", ids.degreeId()).addValue("examFee", ids.examFeeId());
    }

    public String appointmentStatus(Integer appointmentId) {
        return jdbc.queryForObject("SELECT trang_thai FROM dat_lich_kham WHERE id_dat_lich = :id",
                new MapSqlParameterSource("id", appointmentId), String.class);
    }

    /** Phiếu liên kết với lịch (0 hoặc 1 dòng theo UNIQUE): id, mã, bệnh nhân, bác sĩ, dịch vụ, phí, tổng. */
    public List<Map<String, Object>> recordsLinkedTo(Integer appointmentId) {
        return jdbc.queryForList("SELECT id_phieu_kham, ma_phieu_kham, id_benh_nhan, id_bac_si, id_goi_kham, phi_kham, tong_chi_phi"
                + " FROM phieu_kham_benh WHERE id_dat_lich = :id ORDER BY id_phieu_kham", new MapSqlParameterSource("id", appointmentId));
    }

    public List<Map<String, Object>> invoicesOf(Integer recordId) {
        return jdbc.queryForList("SELECT id_hoa_don, ma_hoa_don, id_benh_nhan, tong_tien, so_tien_thanh_toan, trang_thai, phuong_thuc,"
                + " nguoi_thu_tien FROM hoa_don_thanh_toan WHERE id_phieu_kham = :id", new MapSqlParameterSource("id", recordId));
    }

    public List<Map<String, Object>> detailsOf(Integer invoiceId) {
        return jdbc.queryForList("SELECT id_dich_vu, phi_dich_vu, so_tien_thanh_toan, trang_thai, phuong_thuc_thanh_toan"
                + " FROM chi_tiet_hoa_don WHERE id_hoa_don = :id", new MapSqlParameterSource("id", invoiceId));
    }

    public List<Map<String, Object>> labOrdersOf(Integer recordId) {
        return jdbc.queryForList("SELECT id_dich_vu, gia, trang_thai, id_bac_si_thuc_hien FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = :id",
                new MapSqlParameterSource("id", recordId));
    }

    /** Tổng phiếu/hóa đơn/dòng phí/chỉ định gắn với bệnh nhân hoặc lịch của lượt (dùng so trước/sau). */
    public Map<String, Long> writes(Ids ids) {
        MapSqlParameterSource params = scope(ids);
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("phieu_kham_benh", count("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan = :patient OR id_dat_lich IN (:appointments)", params));
        counts.put("hoa_don_thanh_toan", count("SELECT COUNT(*) FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient", params));
        counts.put("chi_tiet_hoa_don", count("SELECT COUNT(*) FROM chi_tiet_hoa_don WHERE id_hoa_don IN"
                + " (SELECT id_hoa_don FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient)", params));
        counts.put("chi_dinh_xet_nghiem", count("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham IN"
                + " (SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_benh_nhan = :patient OR id_dat_lich IN (:appointments))", params));
        return counts;
    }

    /** Trạng thái ban đầu: lịch của lượt đã commit, chưa có phiếu/hóa đơn/chỉ định nào của bệnh nhân hoặc trỏ tới lịch. */
    public List<String> startProblems(Ids ids) {
        List<String> problems = new ArrayList<>();
        if (count("SELECT COUNT(*) FROM dat_lich_kham WHERE id_dat_lich IN (:appointments) AND id_benh_nhan = :patient"
                + " AND trang_thai = 'DA_XAC_NHAN'", scope(ids)) != ids.appointments().size()) {
            problems.add("lịch của lượt không đủ hoặc không ở DA_XAC_NHAN");
        }
        if (writes(ids).values().stream().anyMatch(v -> v != 0)) {
            problems.add("đã có phiếu/hóa đơn/chỉ định của lượt");
        }
        if (count("SELECT COUNT(*) FROM dich_vu_kham WHERE ma_dich_vu = 'KB001'", scope(ids)) != 1) {
            problems.add("phải có đúng một KB001");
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

    /** Dọn theo thứ tự khóa ngoại, chỉ theo ID của lượt; KB001 chỉ xóa khi lượt này tạo ra nó. */
    public Map<String, Integer> cleanup(Ids ids) {
        return tx.execute(status -> {
            MapSqlParameterSource params = scope(ids);
            Map<String, Integer> deleted = new LinkedHashMap<>();
            deleted.put("chi_dinh_xet_nghiem", jdbc.update("DELETE FROM chi_dinh_xet_nghiem WHERE id_phieu_kham IN"
                    + " (SELECT id_phieu_kham FROM (" + RECORDS + ") r)", params));
            deleted.put("chi_tiet_hoa_don", jdbc.update("DELETE FROM chi_tiet_hoa_don WHERE id_hoa_don IN"
                    + " (SELECT id_hoa_don FROM (SELECT id_hoa_don FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient) i)", params));
            deleted.put("hoa_don_thanh_toan", jdbc.update("DELETE FROM hoa_don_thanh_toan WHERE id_benh_nhan = :patient", params));
            deleted.put("phieu_kham_benh", jdbc.update("DELETE FROM phieu_kham_benh WHERE id_benh_nhan = :patient"
                    + " OR id_dat_lich IN (:appointments)", params));
            deleted.put("dat_lich_kham", jdbc.update("DELETE FROM dat_lich_kham WHERE id_dat_lich IN (:appointments)", params));
            deleted.put("bac_si", jdbc.update("DELETE FROM bac_si WHERE id_bac_si = :doctor", params));
            deleted.put("loai_bang_cap", jdbc.update("DELETE FROM loai_bang_cap WHERE id_bang_cap = :degree", params));
            deleted.put("nguoi_dung", jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung = :staff", params));
            deleted.put("benh_nhan", jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan = :patient", params));
            if (ids.examFeeOwned()) {
                deleted.put("dich_vu_kham", jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu = :examFee", params));
            }
            return deleted;
        });
    }

    /** Số dòng còn sót của lượt sau cleanup (phải bằng 0). */
    public long remaining(Ids ids) {
        MapSqlParameterSource params = scope(ids);
        long total = writes(ids).values().stream().mapToLong(Long::longValue).sum();
        total += count("SELECT (SELECT COUNT(*) FROM dat_lich_kham WHERE id_dat_lich IN (:appointments))"
                + " + (SELECT COUNT(*) FROM bac_si WHERE id_bac_si = :doctor)"
                + " + (SELECT COUNT(*) FROM loai_bang_cap WHERE id_bang_cap = :degree)"
                + " + (SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung = :staff)"
                + " + (SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan = :patient)", params);
        if (ids.examFeeOwned()) {
            total += count("SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu = :examFee", params);
        }
        return total;
    }
}
