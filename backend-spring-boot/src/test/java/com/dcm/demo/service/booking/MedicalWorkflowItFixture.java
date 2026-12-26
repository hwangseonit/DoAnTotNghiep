package com.dcm.demo.service.booking;

import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.LabResultDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Medicine;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Prescription;
import com.dcm.demo.model.PrescriptionDetail;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.User;
import com.dcm.demo.model.healthPlanDetail;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MEDICAL-WORKFLOW-IT-PREP: dữ liệu thử của MỘT ca IT, gắn nhãn {@code tag} (8 ký tự). Mọi bản ghi tuân thủ FK/UNIQUE/
 * NOT NULL của baseline: mỗi dịch vụ có phòng RIÊNG (UNIQUE {@code dich_vu_kham.id_phong}) hoặc không phòng; hóa đơn
 * luôn có bệnh nhân và phiếu (NOT NULL + UNIQUE {@code id_phieu_kham}); mã phiếu/hóa đơn/đơn/bệnh nhân/dịch vụ mang tag.
 * KHÔNG tạo hóa đơn rời (chưa gắn phiếu) hay hóa đơn bệnh nhân NULL — schema không biểu diễn được.
 * <p>
 * Ghi trong transaction riêng (REQUIRES_NEW, commit thật). Đọc kiểm tra bằng JDBC độc lập; nội dung mã hóa (chẩn đoán…)
 * đọc lại qua JPA trong transaction MỚI (EntityManager mới, sau commit). KB001 dùng lại nếu schema đã có, chỉ tạo và chỉ
 * xóa khi lượt này tạo. Dọn theo thứ tự FK, mọi DELETE giới hạn theo ID của lượt; không TRUNCATE, không tắt FK.
 */
public class MedicalWorkflowItFixture {
    public static final int PATIENTS = 4;

    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate tx;
    private final NamedParameterJdbcTemplate jdbc;

    public MedicalWorkflowItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    /**
     * Tài nguyên của lượt. Dịch vụ tạo theo thứ tự {@code s10 < p20 < p30} (id tăng) để mô phỏng cấu hình review: gói p30
     * chứa {s10, p20}, gói p20 chứa {s10}; {@code s40} chưa thuộc gói nào (dùng cho ca thay đổi thành phần);
     * {@code ck} loại CHUYEN_KHOA (bị loại khỏi hàng đợi xét nghiệm).
     */
    public record Ids(String tag, Integer examFeeId, boolean examFeeOwned, Integer departmentId, Integer degreeId,
                      Integer staffUser, Integer adminUser, Integer doctorA, Integer doctorB, Integer lab1, Integer lab2,
                      Map<Integer, Integer> doctorUsers, List<Integer> rooms, Integer s10, Integer p20, Integer p30,
                      Integer s40, Integer ck, Integer medicineId, List<Integer> patients) {
        Integer patient(int index) {
            return patients.get(index);
        }

        Integer userOf(Integer doctorId) {
            return doctorUsers.get(doctorId);
        }

        List<Integer> doctors() {
            return List.of(doctorA, doctorB, lab1, lab2);
        }

        List<Integer> users() {
            List<Integer> users = new ArrayList<>(doctorUsers.values());
            users.add(staffUser);
            users.add(adminUser);
            return users;
        }

        List<Integer> services() {
            return List.of(s10, p20, p30, s40, ck);
        }
    }

    public Ids create(String tag) {
        return tx.execute(status -> {
            List<HealthPlan> existing = entityManager.createQuery("SELECT h FROM HealthPlan h WHERE h.code = :code", HealthPlan.class)
                    .setParameter("code", HealthPlan.EXAM_FEE_CODE).getResultList();
            boolean owned = existing.isEmpty();
            HealthPlan examFee;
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
            Department department = new Department();
            department.setName("IT MW " + tag);
            department.setPhone("0000000000");
            department.setStatus(true);
            entityManager.persist(department);
            Degree degree = new Degree();
            degree.setDegreeName("IT MW " + tag);
            degree.setExaminationFee(new BigDecimal("100000"));
            entityManager.persist(degree);

            Map<Integer, Integer> doctorUsers = new LinkedHashMap<>();
            Doctor doctorA = doctor(tag, "A", degree, department, doctorUsers);
            Doctor doctorB = doctor(tag, "B", degree, department, doctorUsers);
            Doctor lab1 = doctor(tag, "L1", degree, department, doctorUsers);
            Doctor lab2 = doctor(tag, "L2", degree, department, doctorUsers);
            User staff = user(tag, "LT", User.Role.LE_TAN);
            User admin = user(tag, "AD", User.Role.ADMIN);

            List<Integer> rooms = new ArrayList<>();
            HealthPlan s10 = plan(tag, "S10", HealthPlan.ServiceType.XET_NGHIEM, "50000", room(tag, "10", department, rooms));
            HealthPlan p20 = plan(tag, "P20", HealthPlan.ServiceType.DICH_VU, "120000", room(tag, "20", department, rooms));
            p20.getHealthPlanDetails().add(new healthPlanDetail(null, p20, s10));
            HealthPlan p30 = plan(tag, "P30", HealthPlan.ServiceType.DICH_VU, "200000", null);
            p30.getHealthPlanDetails().add(new healthPlanDetail(null, p30, s10));
            p30.getHealthPlanDetails().add(new healthPlanDetail(null, p30, p20));
            HealthPlan s40 = plan(tag, "S40", HealthPlan.ServiceType.XET_NGHIEM, "40000", room(tag, "40", department, rooms));
            HealthPlan ck = plan(tag, "CK", HealthPlan.ServiceType.CHUYEN_KHOA, "70000", room(tag, "CK", department, rooms));

            Medicine medicine = new Medicine();
            medicine.setName("IT MW thuoc " + tag);
            entityManager.persist(medicine);

            List<Integer> patients = new ArrayList<>();
            for (int i = 0; i < PATIENTS; i++) {
                Patient patient = new Patient();
                patient.setCode("MW-" + tag + "-" + i);
                patient.setFullName("IT MW benh nhan " + tag + " " + i);
                entityManager.persist(patient);
                patients.add(patient.getId());
            }
            entityManager.flush();
            return new Ids(tag, examFee.getId(), owned, department.getId(), degree.getDegreeId(), staff.getId(),
                    admin.getId(), doctorA.getId(), doctorB.getId(), lab1.getId(), lab2.getId(), Map.copyOf(doctorUsers),
                    List.copyOf(rooms), s10.getId(), p20.getId(), p30.getId(), s40.getId(), ck.getId(), medicine.getId(),
                    List.copyOf(patients));
        });
    }

    private User user(String tag, String suffix, User.Role role) {
        User user = new User();
        user.setEmail("it-mw-" + tag + "-" + suffix.toLowerCase() + "@pk-booking-it.test");
        user.setName("IT MW " + suffix + " " + tag);
        user.setRole(role);
        user.setStatus(true);
        entityManager.persist(user);
        return user;
    }

    private Doctor doctor(String tag, String suffix, Degree degree, Department department, Map<Integer, Integer> users) {
        User user = user(tag, suffix, User.Role.BAC_SI);
        Doctor doctor = new Doctor();
        doctor.setFullName("IT MW bac si " + suffix + " " + tag);
        doctor.setDegree(degree);
        doctor.setDepartment(department);
        doctor.setStatus(true);
        doctor.setUser(user);
        user.setDoctor(doctor);
        entityManager.persist(doctor);
        users.put(doctor.getId(), user.getId());
        return doctor;
    }

    private Room room(String tag, String suffix, Department department, List<Integer> rooms) {
        Room room = new Room();
        room.setRoomName("IT MW phong " + suffix + " " + tag);
        room.setRoomNumber(("M" + suffix).length() > 10 ? suffix : "M" + suffix);
        room.setDepartment(department);
        entityManager.persist(room);
        rooms.add(room.getRoomId());
        return room;
    }

    private HealthPlan plan(String tag, String suffix, HealthPlan.ServiceType type, String price, Room room) {
        HealthPlan plan = new HealthPlan();
        plan.setCode("IT-MW-" + tag + "-" + suffix);
        plan.setName("IT MW dich vu " + suffix + " " + tag);
        plan.setType(type);
        plan.setPrice(new BigDecimal(price));
        plan.setStatus(true);
        plan.setRoom(room);
        entityManager.persist(plan);
        return plan;
    }

    // ---------------------------------------------------------------- dữ liệu theo ca (commit thật)

    /** Phiếu + hóa đơn tiền mặt (tổng/đã thu 0, đủ NOT NULL) của bệnh nhân lượt này. Trả id phiếu. */
    public Integer record(Ids ids, int patientIndex, Integer doctorId, MedicalRecord.RecordStatus status, Integer planId,
                          String suffix, String diagnosis) {
        return tx.execute(st -> {
            MedicalRecord record = new MedicalRecord();
            record.setCode("IT-" + ids.tag() + "-" + suffix);
            record.setPatient(entityManager.getReference(Patient.class, ids.patient(patientIndex)));
            record.setDoctor(doctorId == null ? null : entityManager.getReference(Doctor.class, doctorId));
            record.setHealthPlan(planId == null ? null : entityManager.getReference(HealthPlan.class, planId));
            record.setStatus(status);
            record.setDate(LocalDateTime.now());
            record.setSymptoms("IT MW trieu chung " + suffix);
            record.setClinicalExamination("kham " + suffix);
            record.setDiagnosis(diagnosis);
            record.setTreatmentPlan("ke hoach " + suffix);
            entityManager.persist(record);
            Invoice invoice = new Invoice();
            invoice.setCode("IT-HD-" + ids.tag() + "-" + suffix);
            invoice.setPatient(record.getPatient());
            invoice.setMedicalRecord(record);
            invoice.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
            entityManager.persist(invoice);
            entityManager.flush();
            return record.getId();
        });
    }

    public Integer invoiceOf(Integer recordId) {
        return jdbc.queryForObject("SELECT id_hoa_don FROM hoa_don_thanh_toan WHERE id_phieu_kham = :id",
                new MapSqlParameterSource("id", recordId), Integer.class);
    }

    public Integer lab(Integer recordId, Integer planId, LabOrder.TestStatus status, Integer performerId, String note) {
        return tx.execute(st -> {
            LabOrder lab = new LabOrder();
            lab.setCode("IT-XN-" + recordId + "-" + planId + "-" + System.nanoTime() % 100000);
            lab.setMedicalRecord(entityManager.getReference(MedicalRecord.class, recordId));
            lab.setHealthPlan(entityManager.getReference(HealthPlan.class, planId));
            lab.setStatus(status);
            lab.setPerformingDoctor(performerId == null ? null : entityManager.getReference(Doctor.class, performerId));
            lab.setDiagnosis(note);
            lab.setOrderDate(LocalDateTime.now());
            entityManager.persist(lab);
            entityManager.flush();
            return lab.getId();
        });
    }

    public Integer result(Integer labId) {
        return tx.execute(st -> {
            LabResult result = new LabResult();
            result.setLabOrder(entityManager.getReference(LabOrder.class, labId));
            result.setSummary("IT MW ket qua " + labId);
            result.setDate(LocalDateTime.now());
            entityManager.persist(result);
            entityManager.flush();
            return result.getId();
        });
    }

    /** Một chỉ số của phiếu kết quả (không gắn chi_so_do; id_chi_so cho phép NULL), khoảng tham chiếu "1-10". */
    public Integer resultDetail(Integer resultId, String value) {
        return tx.execute(st -> {
            LabResultDetail detail = new LabResultDetail();
            detail.setLabResult(entityManager.getReference(LabResult.class, resultId));
            detail.setName("IT MW chi so");
            detail.setValue(value);
            detail.setUnit("u");
            detail.setRange("1-10");
            entityManager.persist(detail);
            entityManager.flush();
            return detail.getId();
        });
    }

    public String resultDetailValue(Integer detailId) {
        return jdbc.queryForObject("SELECT gia_tri_thuc_te FROM chi_tiet_ket_qua WHERE id = :id",
                new MapSqlParameterSource("id", detailId), String.class);
    }

    /** Đơn thuốc + một chi tiết (số lượng {@code quantity}); trả [id đơn, id chi tiết]. */
    public List<Integer> prescription(Ids ids, Integer recordId, int quantity) {
        return tx.execute(st -> {
            Prescription prescription = new Prescription();
            prescription.setCode("IT-DT-" + ids.tag());
            prescription.setMedicalRecord(entityManager.getReference(MedicalRecord.class, recordId));
            prescription.setGeneralInstructions("IT MW dan do");
            entityManager.persist(prescription);
            PrescriptionDetail detail = new PrescriptionDetail();
            detail.setPrescription(prescription);
            detail.setMedicine(entityManager.getReference(Medicine.class, ids.medicineId()));
            detail.setQuantity(quantity);
            detail.setUsageInstructions("IT MW cach dung");
            entityManager.persist(detail);
            entityManager.flush();
            return List.of(prescription.getId(), detail.getId());
        });
    }

    /** Lịch hẹn nhánh bác sĩ DA_XAC_NHAN (cho tiếp nhận D8). */
    public Integer appointment(Ids ids, int patientIndex, Integer doctorId, LocalDate date, LocalTime time, BigDecimal amount) {
        return tx.execute(st -> {
            Appointment appointment = new Appointment();
            appointment.setDoctor(entityManager.getReference(Doctor.class, doctorId));
            appointment.setPatient(entityManager.getReference(Patient.class, ids.patient(patientIndex)));
            appointment.setDate(date);
            appointment.setTime(time);
            appointment.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
            appointment.setTotalAmount(amount);
            appointment.setSymptoms("IT MW D8 " + ids.tag());
            entityManager.persist(appointment);
            entityManager.flush();
            return appointment.getId();
        });
    }

    /** Thay đổi danh mục giữa chừng (ca J): thêm một thành phần vào gói của lượt, commit ngay (kết nối độc lập). */
    public void addComponent(Ids ids, Integer packageId, Integer componentId) {
        if (!ids.services().contains(packageId) || !ids.services().contains(componentId)) {
            throw new IllegalArgumentException("chỉ sửa danh mục thuộc lượt này");
        }
        jdbc.update("INSERT INTO chi_tiet_dich_vu (id_goi_kham, id_xet_nghiem) VALUES (:p, :c)",
                new MapSqlParameterSource().addValue("p", packageId).addValue("c", componentId));
    }

    // ---------------------------------------------------------------- đọc độc lập

    public Map<String, Object> recordRow(Integer recordId) {
        return jdbc.queryForMap("SELECT id_phieu_kham, id_benh_nhan, id_bac_si, id_goi_kham, trang_thai, id_dat_lich"
                + " FROM phieu_kham_benh WHERE id_phieu_kham = :id", new MapSqlParameterSource("id", recordId));
    }

    /** Nội dung chuyên môn đã giải mã, đọc trong transaction MỚI sau commit: [triệu chứng, khám, chẩn đoán, kế hoạch, ghi chú]. */
    public List<String> clinicalContent(Integer recordId) {
        return tx.execute(st -> {
            MedicalRecord record = entityManager.find(MedicalRecord.class, recordId);
            List<String> content = new ArrayList<>();
            content.add(record.getSymptoms());
            content.add(record.getClinicalExamination());
            content.add(record.getDiagnosis());
            content.add(record.getTreatmentPlan());
            content.add(record.getNote());
            return content;
        });
    }

    public List<Map<String, Object>> recordsOfPatient(Integer patientId) {
        return jdbc.queryForList("SELECT id_phieu_kham, id_bac_si, id_goi_kham, trang_thai, id_dat_lich FROM phieu_kham_benh"
                + " WHERE id_benh_nhan = :p ORDER BY id_phieu_kham", new MapSqlParameterSource("p", patientId));
    }

    public List<Map<String, Object>> labsOfRecord(Integer recordId) {
        return jdbc.queryForList("SELECT id_chi_dinh, id_dich_vu, trang_thai, id_bac_si_thuc_hien FROM chi_dinh_xet_nghiem"
                + " WHERE id_phieu_kham = :r ORDER BY id_chi_dinh", new MapSqlParameterSource("r", recordId));
    }

    public Map<String, Object> labRow(Integer labId) {
        return jdbc.queryForMap("SELECT id_chi_dinh, trang_thai, id_bac_si_thuc_hien FROM chi_dinh_xet_nghiem"
                + " WHERE id_chi_dinh = :id", new MapSqlParameterSource("id", labId));
    }

    public long prescriptionsOfRecord(Integer recordId) {
        return count("SELECT COUNT(*) FROM don_thuoc WHERE id_phieu_kham = :id", new MapSqlParameterSource("id", recordId));
    }

    public Integer detailQuantity(Integer detailId) {
        return jdbc.queryForObject("SELECT so_luong FROM chi_tiet_don_thuoc WHERE id_chi_tiet = :id",
                new MapSqlParameterSource("id", detailId), Integer.class);
    }

    public List<Map<String, Object>> invoicesOfPatient(Integer patientId) {
        return jdbc.queryForList("SELECT id_hoa_don, id_phieu_kham, tong_tien FROM hoa_don_thanh_toan WHERE id_benh_nhan = :p"
                + " ORDER BY id_hoa_don", new MapSqlParameterSource("p", patientId));
    }

    public List<Map<String, Object>> appointmentsOfPatient(Integer patientId) {
        return jdbc.queryForList("SELECT id_dat_lich, id_dich_vu_kham, trang_thai FROM dat_lich_kham WHERE id_benh_nhan = :p",
                new MapSqlParameterSource("p", patientId));
    }

    /**
     * LOCK-FIX-1: số dòng TOÀN BẢNG của các bảng mà lệnh tạo phiếu trực tiếp có thể ghi (phiếu, hóa đơn, chi tiết hóa đơn,
     * chỉ định). Schema IT riêng, các ca chạy tuần tự nên so trước/sau một ca là oracle "không ghi" độc lập với bệnh nhân.
     */
    public Map<String, Long> writeFootprint() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String table : List.of("phieu_kham_benh", "hoa_don_thanh_toan", "chi_tiet_hoa_don", "chi_dinh_xet_nghiem")) {
            counts.put(table, jdbc.getJdbcTemplate().queryForObject("SELECT COUNT(*) FROM " + table, Long.class));
        }
        return counts;
    }

    public boolean patientExists(Integer patientId) {
        return count("SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan = :p", new MapSqlParameterSource("p", patientId)) == 1;
    }

    public List<Integer> components(Integer packageId) {
        return jdbc.queryForList("SELECT id_xet_nghiem FROM chi_tiet_dich_vu WHERE id_goi_kham = :p ORDER BY id_xet_nghiem",
                new MapSqlParameterSource("p", packageId), Integer.class);
    }

    /** Trạng thái ban đầu: thứ tự id dịch vụ đúng giả định của ca gói lồng, cấu hình gói đúng, chưa có phiếu của lượt. */
    public List<String> startProblems(Ids ids) {
        List<String> problems = new ArrayList<>();
        if (!(ids.s10() < ids.p20() && ids.p20() < ids.p30())) {
            problems.add("id dịch vụ phải tăng dần s10 < p20 < p30 (giả định của ca thứ tự khóa)");
        }
        if (!components(ids.p30()).equals(sorted(List.of(ids.s10(), ids.p20())))) {
            problems.add("gói p30 phải chứa đúng {s10, p20}");
        }
        if (!components(ids.p20()).equals(List.of(ids.s10()))) {
            problems.add("gói p20 phải chứa đúng {s10}");
        }
        MapSqlParameterSource params = scope(ids);
        if (count("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan IN (:patients)", params) != 0) {
            problems.add("đã có phiếu của bệnh nhân lượt này");
        }
        if (count("SELECT COUNT(*) FROM dich_vu_kham WHERE ma_dich_vu = 'KB001'", params) != 1) {
            problems.add("phải có đúng một KB001");
        }
        return problems;
    }

    private static List<Integer> sorted(List<Integer> ids) {
        return ids.stream().sorted().toList();
    }

    private long count(String sql, MapSqlParameterSource params) {
        Long value = jdbc.queryForObject(sql, params, Long.class);
        return value == null ? 0 : value;
    }

    // ---------------------------------------------------------------- dọn đúng phạm vi lượt

    private static MapSqlParameterSource scope(Ids ids) {
        return new MapSqlParameterSource().addValue("patients", ids.patients()).addValue("doctors", ids.doctors())
                .addValue("users", ids.users()).addValue("services", ids.services()).addValue("rooms", ids.rooms())
                .addValue("department", ids.departmentId()).addValue("degree", ids.degreeId())
                .addValue("medicine", ids.medicineId()).addValue("examFee", ids.examFeeId());
    }

    private static final String RECORDS = "SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_benh_nhan IN (:patients)";
    private static final String LABS = "SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham IN (" + RECORDS + ")";
    private static final String RESULTS = "SELECT id_ket_qua FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN (" + LABS + ")";
    private static final String PRESCRIPTIONS = "SELECT id_don_thuoc FROM don_thuoc WHERE id_phieu_kham IN (" + RECORDS + ")";
    private static final String INVOICES = "SELECT id_hoa_don FROM hoa_don_thanh_toan WHERE id_benh_nhan IN (:patients)";

    /** Dọn theo thứ tự FK, chỉ theo ID của lượt. CHỈ gọi khi mọi luồng của ca đã được xác nhận dừng. */
    public Map<String, Integer> cleanup(Ids ids) {
        return tx.execute(status -> {
            MapSqlParameterSource p = scope(ids);
            Map<String, Integer> deleted = new LinkedHashMap<>();
            deleted.put("chi_tiet_don_thuoc", jdbc.update("DELETE FROM chi_tiet_don_thuoc WHERE id_don_thuoc IN"
                    + " (SELECT x.id_don_thuoc FROM (" + PRESCRIPTIONS + ") x)", p));
            deleted.put("don_thuoc", jdbc.update("DELETE FROM don_thuoc WHERE id_phieu_kham IN (SELECT x.id_phieu_kham FROM ("
                    + RECORDS + ") x)", p));
            deleted.put("chi_tiet_ket_qua", jdbc.update("DELETE FROM chi_tiet_ket_qua WHERE id_ket_qua IN"
                    + " (SELECT x.id_ket_qua FROM (" + RESULTS + ") x)", p));
            deleted.put("anh_xet_nghiem", jdbc.update("DELETE FROM anh_xet_nghiem WHERE id_ket_qua IN"
                    + " (SELECT x.id_ket_qua FROM (" + RESULTS + ") x)", p));
            deleted.put("ket_qua_xet_nghiem", jdbc.update("DELETE FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN"
                    + " (SELECT x.id_chi_dinh FROM (" + LABS + ") x)", p));
            deleted.put("chi_dinh_xet_nghiem", jdbc.update("DELETE FROM chi_dinh_xet_nghiem WHERE id_phieu_kham IN"
                    + " (SELECT x.id_phieu_kham FROM (" + RECORDS + ") x)", p));
            deleted.put("chi_tiet_hoa_don", jdbc.update("DELETE FROM chi_tiet_hoa_don WHERE id_hoa_don IN"
                    + " (SELECT x.id_hoa_don FROM (" + INVOICES + ") x)", p));
            deleted.put("hoa_don_thanh_toan", jdbc.update("DELETE FROM hoa_don_thanh_toan WHERE id_benh_nhan IN (:patients)", p));
            deleted.put("phieu_kham_benh", jdbc.update("DELETE FROM phieu_kham_benh WHERE id_benh_nhan IN (:patients)", p));
            deleted.put("dat_lich_kham", jdbc.update("DELETE FROM dat_lich_kham WHERE id_benh_nhan IN (:patients)", p));
            deleted.put("lien_ket_benh_nhan", jdbc.update("DELETE FROM lien_ket_benh_nhan WHERE id_benh_nhan IN (:patients)", p));
            deleted.put("chi_tiet_dich_vu", jdbc.update("DELETE FROM chi_tiet_dich_vu WHERE id_goi_kham IN (:services)"
                    + " OR id_xet_nghiem IN (:services)", p));
            deleted.put("dich_vu_kham", jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu IN (:services)", p));
            deleted.put("phong_kham", jdbc.update("DELETE FROM phong_kham WHERE id_phong_kham IN (:rooms)", p));
            deleted.put("bac_si", jdbc.update("DELETE FROM bac_si WHERE id_bac_si IN (:doctors)", p));
            deleted.put("nguoi_dung", jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung IN (:users)", p));
            deleted.put("benh_nhan", jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan IN (:patients)", p));
            deleted.put("thuoc", jdbc.update("DELETE FROM thuoc WHERE id_thuoc = :medicine", p));
            deleted.put("loai_bang_cap", jdbc.update("DELETE FROM loai_bang_cap WHERE id_bang_cap = :degree", p));
            deleted.put("khoa_bac_si", jdbc.update("DELETE FROM khoa_bac_si WHERE id_khoa = :department", p));
            if (ids.examFeeOwned()) {
                deleted.put("dich_vu_kham(KB001)", jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu = :examFee", p));
            }
            return deleted;
        });
    }

    /** Số dòng còn sót của lượt sau cleanup (phải bằng 0). */
    public long remaining(Ids ids) {
        MapSqlParameterSource p = scope(ids);
        long total = count("SELECT (SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan IN (:patients))"
                + " + (SELECT COUNT(*) FROM hoa_don_thanh_toan WHERE id_benh_nhan IN (:patients))"
                + " + (SELECT COUNT(*) FROM dat_lich_kham WHERE id_benh_nhan IN (:patients))"
                + " + (SELECT COUNT(*) FROM chi_tiet_dich_vu WHERE id_goi_kham IN (:services) OR id_xet_nghiem IN (:services))"
                + " + (SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu IN (:services))"
                + " + (SELECT COUNT(*) FROM phong_kham WHERE id_phong_kham IN (:rooms))"
                + " + (SELECT COUNT(*) FROM bac_si WHERE id_bac_si IN (:doctors))"
                + " + (SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung IN (:users))"
                + " + (SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan IN (:patients))"
                + " + (SELECT COUNT(*) FROM thuoc WHERE id_thuoc = :medicine)"
                + " + (SELECT COUNT(*) FROM loai_bang_cap WHERE id_bang_cap = :degree)"
                + " + (SELECT COUNT(*) FROM khoa_bac_si WHERE id_khoa = :department)", p);
        if (ids.examFeeOwned()) {
            total += count("SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu = :examFee", p);
        }
        return total;
    }
}
