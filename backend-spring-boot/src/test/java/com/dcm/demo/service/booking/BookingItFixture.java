package com.dcm.demo.service.booking;

import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Schedule;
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
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dữ liệu tổng hợp của MỘT lượt IT, gắn nhãn {@code tag}. Mọi truy vấn kiểm tra/dọn chỉ theo ID đã tạo ở lượt này;
 * không TRUNCATE, không xóa theo điều kiện rộng.
 */
public class BookingItFixture {
    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate tx;
    private final NamedParameterJdbcTemplate jdbc;

    public BookingItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public record Ids(String tag, Integer departmentId, Integer degreeId, Integer doctorA, Integer doctorB,
                      Integer patient1, Integer patient2, Integer staffUser) {
        List<Integer> doctors() {
            return List.of(doctorA, doctorB);
        }

        List<Integer> patients() {
            return List.of(patient1, patient2);
        }
    }

    /** Hai bác sĩ cùng lịch ca sáng 07:00–11:30 ngày {@code date}, hai bệnh nhân khác nhau, một tài khoản lễ tân. */
    public Ids create(String tag, LocalDate date) {
        return tx.execute(status -> {
            Department department = new Department();
            department.setName("IT " + tag);
            department.setPhone("0000000000");
            department.setStatus(true);
            entityManager.persist(department);
            Degree degree = new Degree();
            degree.setDegreeName("IT " + tag);
            degree.setExaminationFee(new BigDecimal("100000"));
            degree.setCode("IT");
            entityManager.persist(degree);
            Doctor doctorA = doctor(tag + "-A", degree, department);
            Doctor doctorB = doctor(tag + "-B", degree, department);
            Patient patient1 = patient(tag + "-1");
            Patient patient2 = patient(tag + "-2");
            User staff = new User();
            staff.setEmail("it-" + tag + "@pk-booking-it.test");
            staff.setName("IT " + tag);
            staff.setRole(User.Role.LE_TAN);
            staff.setStatus(true);
            entityManager.persist(staff);
            for (Doctor doctor : List.of(doctorA, doctorB)) {
                Schedule schedule = new Schedule();
                schedule.setDoctor(doctor);
                schedule.setDepartmentId(department.getId());
                schedule.setDay(date.getDayOfWeek());
                schedule.setShift(Schedule.Shift.SANG);
                schedule.setStartTime(LocalTime.of(7, 0));
                schedule.setEndTime(LocalTime.of(11, 30));
                entityManager.persist(schedule);
            }
            entityManager.flush();
            return new Ids(tag, department.getId(), degree.getDegreeId(), doctorA.getId(), doctorB.getId(),
                    patient1.getId(), patient2.getId(), staff.getId());
        });
    }

    private Doctor doctor(String name, Degree degree, Department department) {
        Doctor doctor = new Doctor();
        doctor.setFullName("IT " + name);
        doctor.setDegree(degree);
        doctor.setDepartment(department);
        doctor.setStatus(true);
        entityManager.persist(doctor);
        return doctor;
    }

    private Patient patient(String code) {
        Patient patient = new Patient();
        patient.setCode(code);
        patient.setFullName("IT benh nhan " + code);
        entityManager.persist(patient);
        return patient;
    }

    private MapSqlParameterSource scope(Ids ids) {
        return new MapSqlParameterSource()
                .addValue("doctors", ids.doctors())
                .addValue("patients", ids.patients());
    }

    /** Số lịch hẹn ĐÃ COMMIT thuộc lượt này (đọc bằng kết nối riêng, ngoài transaction đặt lịch). */
    public long committedAppointments(Ids ids) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham WHERE id_bac_si IN (:doctors)"
                + " OR id_benh_nhan IN (:patients)", scope(ids), Long.class);
        return count == null ? 0 : count;
    }

    public List<Map<String, Object>> committedRows(Ids ids) {
        return jdbc.queryForList("SELECT id_dat_lich, id_bac_si, id_benh_nhan, ngay_kham, gio_kham, trang_thai, tong_tien"
                + " FROM dat_lich_kham WHERE id_bac_si IN (:doctors) OR id_benh_nhan IN (:patients)", scope(ids));
    }

    /** Trạng thái ban đầu hợp lệ và không xung đột cho ngày đích. */
    public List<String> startProblems(Ids ids, LocalDate date) {
        List<String> problems = new ArrayList<>();
        if (ids.patient1().equals(ids.patient2()) || ids.doctorA().equals(ids.doctorB())) {
            problems.add("fixture phải có 2 bác sĩ và 2 bệnh nhân khác nhau");
        }
        if (committedAppointments(ids) != 0) {
            problems.add("đã có lịch hẹn của fixture trước khi chạy");
        }
        MapSqlParameterSource params = scope(ids).addValue("date", date).addValue("day", date.getDayOfWeek().name());
        Long schedules = jdbc.queryForObject("SELECT COUNT(*) FROM lich_lam_viec_bac_si WHERE id_bac_si IN (:doctors)"
                + " AND thu_trong_tuan = :day", params, Long.class);
        if (schedules == null || schedules != 2) {
            problems.add("mỗi bác sĩ phải có đúng 1 lịch làm việc ngày đích");
        }
        Long leaves = jdbc.queryForObject("SELECT COUNT(*) FROM nghi_phep WHERE id_bac_si IN (:doctors)"
                + " AND ngay_nghi = :date", params, Long.class);
        if (leaves == null || leaves != 0) {
            problems.add("không được có nghỉ phép ngày đích");
        }
        return problems;
    }

    /** Dọn đúng phạm vi lượt này, theo thứ tự khóa ngoại. Trả về số dòng xóa theo bảng. */
    public Map<String, Integer> cleanup(Ids ids) {
        return tx.execute(status -> {
            MapSqlParameterSource params = scope(ids)
                    .addValue("staff", ids.staffUser())
                    .addValue("degree", ids.degreeId())
                    .addValue("department", ids.departmentId());
            Map<String, Integer> deleted = new LinkedHashMap<>();
            deleted.put("dat_lich_kham", jdbc.update("DELETE FROM dat_lich_kham WHERE id_bac_si IN (:doctors)"
                    + " OR id_benh_nhan IN (:patients)", params));
            deleted.put("lich_lam_viec_bac_si", jdbc.update("DELETE FROM lich_lam_viec_bac_si WHERE id_bac_si IN (:doctors)", params));
            deleted.put("nghi_phep", jdbc.update("DELETE FROM nghi_phep WHERE id_bac_si IN (:doctors)", params));
            deleted.put("bac_si", jdbc.update("DELETE FROM bac_si WHERE id_bac_si IN (:doctors)", params));
            deleted.put("benh_nhan", jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan IN (:patients)", params));
            deleted.put("nguoi_dung", jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung = :staff", params));
            deleted.put("loai_bang_cap", jdbc.update("DELETE FROM loai_bang_cap WHERE id_bang_cap = :degree", params));
            deleted.put("khoa_bac_si", jdbc.update("DELETE FROM khoa_bac_si WHERE id_khoa = :department", params));
            return deleted;
        });
    }

    // ================================================================ fixture nhánh dịch vụ (S1)

    public record ServiceIds(String tag, Integer departmentId, Integer degreeId, Integer doctor, Integer staffUser,
                             Integer packageId, Integer componentId, Integer otherServiceId,
                             Integer inactivePackageId, Integer inactiveComponentId, List<Integer> patients) {
        List<Integer> services() {
            return List.of(packageId, componentId, otherServiceId, inactivePackageId, inactiveComponentId);
        }

        Integer patient(int index) {
            return patients.get(index);
        }
    }

    public static final int SERVICE_PATIENTS = 7;

    /**
     * Lượt dịch vụ: 1 bác sĩ (ca sáng 07:00–11:30 ngày {@code date}), 1 lễ tân, {@value #SERVICE_PATIENTS} bệnh nhân,
     * gói DICH_VU 150000 có 1 thành phần XET_NGHIEM đang hoạt động (đọc lazy), dịch vụ XET_NGHIEM khác 80000,
     * và gói có thành phần ngừng hoạt động. Không gắn phòng. Mã dịch vụ mang tag để không trùng.
     */
    public ServiceIds createServiceFixture(String tag, LocalDate date) {
        return tx.execute(status -> {
            Department department = new Department();
            department.setName("IT " + tag);
            department.setPhone("0000000000");
            department.setStatus(true);
            entityManager.persist(department);
            Degree degree = new Degree();
            degree.setDegreeName("IT " + tag);
            degree.setExaminationFee(new BigDecimal("100000"));
            degree.setCode("IT");
            entityManager.persist(degree);
            Doctor doctor = doctor(tag + "-D", degree, department);
            Schedule schedule = new Schedule();
            schedule.setDoctor(doctor);
            schedule.setDepartmentId(department.getId());
            schedule.setDay(date.getDayOfWeek());
            schedule.setShift(Schedule.Shift.SANG);
            schedule.setStartTime(LocalTime.of(7, 0));
            schedule.setEndTime(LocalTime.of(11, 30));
            entityManager.persist(schedule);
            User staff = new User();
            staff.setEmail("it-" + tag + "@pk-booking-it.test");
            staff.setName("IT " + tag);
            staff.setRole(User.Role.LE_TAN);
            staff.setStatus(true);
            entityManager.persist(staff);
            List<Integer> patients = new ArrayList<>();
            for (int i = 1; i <= SERVICE_PATIENTS; i++) {
                patients.add(patient(tag + "-" + i).getId());
            }
            HealthPlan component = healthPlan("IT-" + tag + "-XN", HealthPlan.ServiceType.XET_NGHIEM, "50000", true);
            HealthPlan pkg = new HealthPlan();
            pkg.setCode("IT-" + tag + "-GOI");
            pkg.setName("IT goi " + tag);
            pkg.setType(HealthPlan.ServiceType.DICH_VU);
            pkg.setPrice(new BigDecimal("150000"));
            pkg.setStatus(true);
            pkg.getHealthPlanDetails().add(new healthPlanDetail(null, pkg, component));
            entityManager.persist(pkg);
            HealthPlan other = healthPlan("IT-" + tag + "-XN2", HealthPlan.ServiceType.XET_NGHIEM, "80000", true);
            HealthPlan inactiveComponent = healthPlan("IT-" + tag + "-XN0", HealthPlan.ServiceType.XET_NGHIEM, "50000", false);
            HealthPlan inactivePkg = new HealthPlan();
            inactivePkg.setCode("IT-" + tag + "-GOI0");
            inactivePkg.setName("IT goi ngung " + tag);
            inactivePkg.setType(HealthPlan.ServiceType.DICH_VU);
            inactivePkg.setPrice(new BigDecimal("150000"));
            inactivePkg.setStatus(true);
            inactivePkg.getHealthPlanDetails().add(new healthPlanDetail(null, inactivePkg, inactiveComponent));
            entityManager.persist(inactivePkg);
            entityManager.flush();
            return new ServiceIds(tag, department.getId(), degree.getDegreeId(), doctor.getId(), staff.getId(),
                    pkg.getId(), component.getId(), other.getId(), inactivePkg.getId(), inactiveComponent.getId(),
                    List.copyOf(patients));
        });
    }

    private HealthPlan healthPlan(String code, HealthPlan.ServiceType type, String price, boolean active) {
        HealthPlan plan = new HealthPlan();
        plan.setCode(code);
        plan.setName("IT dich vu " + code);
        plan.setType(type);
        plan.setPrice(new BigDecimal(price));
        plan.setStatus(active);
        entityManager.persist(plan);
        return plan;
    }

    private MapSqlParameterSource scope(ServiceIds ids) {
        return new MapSqlParameterSource()
                .addValue("doctor", ids.doctor())
                .addValue("patients", ids.patients())
                .addValue("services", ids.services());
    }

    private static final String SERVICE_SCOPE =
            " FROM dat_lich_kham WHERE id_bac_si = :doctor OR id_benh_nhan IN (:patients) OR id_dich_vu_kham IN (:services)";

    /** Lịch hẹn ĐÃ COMMIT thuộc lượt dịch vụ (kết nối riêng, ngoài transaction đặt lịch). */
    public List<Map<String, Object>> committedServiceRows(ServiceIds ids) {
        return jdbc.queryForList("SELECT id_dat_lich, id_bac_si, id_dich_vu_kham, id_benh_nhan, ngay_kham, gio_kham,"
                + " trang_thai, tong_tien" + SERVICE_SCOPE, scope(ids));
    }

    /**
     * Ghi trực tiếp một lịch "cũ" thuộc lượt này (trạng thái có thể NULL) để kiểm truy vấn chiếm chỗ thật. Chỉ nhận
     * bác sĩ/dịch vụ/bệnh nhân của fixture; không đi qua đường đặt lịch nên không khóa, không phát thông báo.
     */
    public void insertLegacyAppointment(ServiceIds ids, Integer doctorId, Integer serviceId, Integer patientId,
                                        LocalDate date, LocalTime time, String status) {
        if ((doctorId != null && !doctorId.equals(ids.doctor())) || (serviceId != null && !ids.services().contains(serviceId))
                || !ids.patients().contains(patientId)) {
            throw new IllegalArgumentException("chỉ ghi dữ liệu thuộc fixture của lượt này");
        }
        jdbc.update("INSERT INTO dat_lich_kham (id_bac_si, id_dich_vu_kham, id_benh_nhan, ngay_kham, gio_kham, trang_thai,"
                        + " tong_tien) VALUES (:doctor, :service, :patient, :date, :time, :status, 0)",
                new MapSqlParameterSource().addValue("doctor", doctorId).addValue("service", serviceId)
                        .addValue("patient", patientId).addValue("date", date).addValue("time", time)
                        .addValue("status", status));
    }

    /** Trạng thái ban đầu hợp lệ của lượt dịch vụ. */
    public List<String> startServiceProblems(ServiceIds ids, LocalDate date) {
        List<String> problems = new ArrayList<>();
        if (ids.patients().stream().distinct().count() != SERVICE_PATIENTS) {
            problems.add("fixture phải có " + SERVICE_PATIENTS + " bệnh nhân khác nhau");
        }
        Long rows = jdbc.queryForObject("SELECT COUNT(*)" + SERVICE_SCOPE, scope(ids), Long.class);
        if (rows == null || rows != 0) {
            problems.add("đã có lịch hẹn của fixture trước khi chạy");
        }
        MapSqlParameterSource params = scope(ids).addValue("day", date.getDayOfWeek().name());
        Long schedules = jdbc.queryForObject("SELECT COUNT(*) FROM lich_lam_viec_bac_si WHERE id_bac_si = :doctor"
                + " AND thu_trong_tuan = :day", params, Long.class);
        if (schedules == null || schedules != 1) {
            problems.add("bác sĩ phải có đúng 1 lịch làm việc ngày đích");
        }
        Long active = jdbc.queryForObject("SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu IN (:services)"
                + " AND trang_thai = 1", params, Long.class);
        if (active == null || active != 4) {
            problems.add("phải có đúng 4 dịch vụ hoạt động và 1 thành phần ngừng hoạt động");
        }
        Long details = jdbc.queryForObject("SELECT COUNT(*) FROM chi_tiet_dich_vu WHERE id_goi_kham IN (:services)",
                params, Long.class);
        if (details == null || details != 2) {
            problems.add("mỗi gói phải có đúng 1 thành phần");
        }
        return problems;
    }

    /** Dọn đúng phạm vi lượt dịch vụ, theo thứ tự khóa ngoại. Chỉ gọi khi mọi worker đã dừng. */
    public Map<String, Integer> cleanupService(ServiceIds ids) {
        return tx.execute(status -> {
            MapSqlParameterSource params = scope(ids)
                    .addValue("staff", ids.staffUser())
                    .addValue("degree", ids.degreeId())
                    .addValue("department", ids.departmentId());
            Map<String, Integer> deleted = new LinkedHashMap<>();
            deleted.put("dat_lich_kham", jdbc.update("DELETE" + SERVICE_SCOPE, params));
            deleted.put("chi_tiet_dich_vu", jdbc.update("DELETE FROM chi_tiet_dich_vu WHERE id_goi_kham IN (:services)"
                    + " OR id_xet_nghiem IN (:services)", params));
            deleted.put("dich_vu_kham", jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu IN (:services)", params));
            deleted.put("lich_lam_viec_bac_si", jdbc.update("DELETE FROM lich_lam_viec_bac_si WHERE id_bac_si = :doctor", params));
            deleted.put("nghi_phep", jdbc.update("DELETE FROM nghi_phep WHERE id_bac_si = :doctor", params));
            deleted.put("bac_si", jdbc.update("DELETE FROM bac_si WHERE id_bac_si = :doctor", params));
            deleted.put("benh_nhan", jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan IN (:patients)", params));
            deleted.put("nguoi_dung", jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung = :staff", params));
            deleted.put("loai_bang_cap", jdbc.update("DELETE FROM loai_bang_cap WHERE id_bang_cap = :degree", params));
            deleted.put("khoa_bac_si", jdbc.update("DELETE FROM khoa_bac_si WHERE id_khoa = :department", params));
            return deleted;
        });
    }

    /** Số dòng còn sót của lượt dịch vụ sau cleanup (phải bằng 0). */
    public long remainingService(ServiceIds ids) {
        MapSqlParameterSource params = scope(ids).addValue("staff", ids.staffUser());
        Long count = jdbc.queryForObject("SELECT (SELECT COUNT(*)" + SERVICE_SCOPE + ")"
                + " + (SELECT COUNT(*) FROM chi_tiet_dich_vu WHERE id_goi_kham IN (:services) OR id_xet_nghiem IN (:services))"
                + " + (SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu IN (:services))"
                + " + (SELECT COUNT(*) FROM bac_si WHERE id_bac_si = :doctor)"
                + " + (SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan IN (:patients))"
                + " + (SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung = :staff)", params, Long.class);
        return count == null ? 0 : count;
    }

    /** Số dòng còn sót của lượt này sau cleanup (phải bằng 0). */
    public long remaining(Ids ids) {
        MapSqlParameterSource params = scope(ids).addValue("staff", ids.staffUser());
        Long count = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM dat_lich_kham WHERE id_bac_si IN (:doctors) OR id_benh_nhan IN (:patients))"
                + " + (SELECT COUNT(*) FROM bac_si WHERE id_bac_si IN (:doctors))"
                + " + (SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan IN (:patients))"
                + " + (SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung = :staff)", params, Long.class);
        return count == null ? 0 : count;
    }
}
