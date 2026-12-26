package com.dcm.demo.service.booking;

import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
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
 * Dữ liệu thử của MỘT lớp MySQL IT gói khám, gắn nhãn {@code tag} (4 ký tự số) và chỉ dọn theo ID của lượt.
 * <p>
 * Thế giới: 1 khoa, 1 bằng cấp, 4 bác sĩ (3 trong nhóm nhân lực, 1 có lịch làm việc cho ca hồi quy nhánh bác sĩ), admin,
 * 2 lễ tân, 60 bệnh nhân, phòng A/B/C (nguồn lực PHONG) + nhóm nhân lực G (NHAN_LUC), 1 dịch vụ xét nghiệm, hai gói:
 * <ul>
 *   <li>P1 = TIEP_NHAN(A, 0', 10') → XET_NGHIEM(B, 10', 20') → KHAM(A + G, 30', 30'), giá 300.000;</li>
 *   <li>P2 = TIEP_NHAN(C, 0', 10') → XET_NGHIEM(B, 10', 20') → KHAM(C + G, 30', 30'), giá 200.000.</li>
 * </ul>
 * Với giờ đến t (đầu khung 30'), P1 giữ A@t, B@t, A@t+30, G@t+30; P2 giữ C@t, B@t, C@t+30, G@t+30: hai gói tranh B ở t
 * và G ở t+30. Mọi ghi chạy trong transaction riêng (commit thật); đọc kiểm bằng JDBC độc lập.
 */
public class PackageItFixture {
    public static final BigDecimal P1_PRICE = new BigDecimal("300000.00");
    public static final BigDecimal P2_PRICE = new BigDecimal("200000.00");

    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate tx;
    private final NamedParameterJdbcTemplate jdbc;

    public PackageItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public record World(String tag, Integer departmentId, Integer degreeId, List<Integer> groupDoctors, Integer scheduledDoctor,
                        Integer adminId, Integer staffId, Integer staff2Id, List<Integer> patients, Integer labServiceId,
                        Map<String, Integer> rooms, Integer resA, Integer resB, Integer resC, Integer group,
                        Integer p1, Integer p2, Integer p1Version, Integer p2Version, Integer p3, Integer p3Version,
                        List<Integer> doctorUsers, Integer patientUser) {
        public Integer patient(int index) {
            return patients.get(index);
        }
    }

    public World create(String tag) {
        return tx.execute(status -> {
            Integer dept = insert("INSERT INTO khoa_bac_si (ten_khoa, sdt, trang_thai) VALUES (:n, '0000000000', b'1')", p("n", "IT PKG khoa " + tag));
            Integer degree = insert("INSERT INTO loai_bang_cap (ten_bang_cap, phi_kham) VALUES (:n, 100000)", p("n", "IT-PKG-" + tag));
            List<Integer> group = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                group.add(doctor("IT PKG bac si " + tag + "-" + i, dept, degree));
            }
            Integer scheduled = doctor("IT PKG bac si lich " + tag, dept, degree);
            Integer admin = user("admin", tag, User.Role.ADMIN);
            Integer staff = user("letan", tag, User.Role.LE_TAN);
            Integer staff2 = user("letan2", tag, User.Role.LE_TAN);
            List<Integer> patients = new ArrayList<>();
            for (int i = 0; i < 60; i++) {
                Patient patient = new Patient();
                patient.setCode("PKG-" + tag + "-" + i);
                patient.setFullName("IT PKG benh nhan " + tag + "-" + i);
                entityManager.persist(patient);
                patients.add(patient.getId());
            }
            entityManager.flush();
            Map<String, Integer> rooms = new LinkedHashMap<>();
            for (String r : List.of("A", "B", "C", "1", "2", "3")) {
                rooms.put(r, insert("INSERT INTO phong_kham (ten_phong_kham, so_phong, id_khoa) VALUES (:n, :s, :d)",
                        p("n", "IT PKG phong " + r + " " + tag).addValue("s", "K" + tag + r).addValue("d", dept)));
            }
            // dịch vụ xét nghiệm có phòng B (cùng khoa) để bác sĩ nhóm đủ điều kiện nhận chỉ định qua API xét nghiệm
            Integer lab = insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, version_goi)"
                    + " VALUES (:c, :n, 'XET_NGHIEM', 0, b'1', :r, 0)", p("c", "ITPKG-XN-" + tag).addValue("n", "IT PKG xet nghiem " + tag)
                    .addValue("r", rooms.get("B")));
            Integer resA = resource("PHONG", rooms.get("A"), null, "IT PKG A " + tag);
            Integer resB = resource("PHONG", rooms.get("B"), null, "IT PKG B " + tag);
            Integer resC = resource("PHONG", rooms.get("C"), null, "IT PKG C " + tag);
            Integer g = resource("NHAN_LUC", null, dept, "IT PKG nhom " + tag);
            for (Integer r : List.of(resA, resB, resC)) {
                setRoomCapacityAllDay(r, 5);
            }
            Integer p1 = insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, dang_ban, version_goi)"
                    + " VALUES (:c, :n, 'DICH_VU', :g, b'1', :r, b'1', 0)", p("c", "ITPKG-P1-" + tag)
                    .addValue("n", "IT PKG goi 1 " + tag).addValue("g", P1_PRICE).addValue("r", rooms.get("1")));
            Integer p2 = insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, dang_ban, version_goi)"
                    + " VALUES (:c, :n, 'DICH_VU', :g, b'1', :r, b'1', 0)", p("c", "ITPKG-P2-" + tag)
                    .addValue("n", "IT PKG goi 2 " + tag).addValue("g", P2_PRICE).addValue("r", rooms.get("2")));
            Integer v1 = version(p1, 1, P1_PRICE, resA, resB, g, lab);
            Integer v2 = version(p2, 1, P2_PRICE, resC, resB, g, lab);
            Integer p3 = insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, dang_ban, version_goi)"
                    + " VALUES (:c, :n, 'DICH_VU', :g, b'1', :r, b'1', 0)", p("c", "ITPKG-P3-" + tag)
                    .addValue("n", "IT PKG goi 3 " + tag).addValue("g", P1_PRICE).addValue("r", rooms.get("3")));
            Integer v3 = parallelLabsVersion(p3, resA, resB, g, lab);
            List<Integer> doctorUsers = new ArrayList<>();
            for (int i = 0; i < group.size(); i++) {
                Integer u = user("bacsi" + i, tag, User.Role.BAC_SI);
                jdbc.update("UPDATE bac_si SET id_nguoi_dung = :u WHERE id_bac_si = :d", p("u", u).addValue("d", group.get(i)));
                doctorUsers.add(u);
            }
            Integer patientUser = user("benhnhan", tag, User.Role.BENH_NHAN);
            jdbc.update("INSERT INTO lien_ket_benh_nhan (id_benh_nhan, id_nguoi_dung, vai_tro, da_xac_thuc) VALUES (:p, :u, 'BAN_THAN', b'1')",
                    p("p", patients.get(0)).addValue("u", patientUser));
            return new World(tag, dept, degree, List.copyOf(group), scheduled, admin, staff, staff2, List.copyOf(patients), lab,
                    rooms, resA, resB, resC, g, p1, p2, v1, v2, p3, v3, List.copyOf(doctorUsers), patientUser);
        });
    }

    private Integer doctor(String name, Integer dept, Integer degree) {
        return insert("INSERT INTO bac_si (ho_ten, id_khoa, id_bang_cap, trang_thai) VALUES (:n, :d, :g, b'1')",
                p("n", name).addValue("d", dept).addValue("g", degree));
    }

    private Integer user(String role, String tag, User.Role value) {
        User user = new User();
        user.setEmail("it-pkg-" + role + "-" + tag + "@pk-booking-it.test");
        user.setName("IT PKG " + role + " " + tag);
        user.setRole(value);
        user.setStatus(true);
        entityManager.persist(user);
        entityManager.flush();
        return user.getId();
    }

    private Integer resource(String type, Integer room, Integer dept, String name) {
        return insert("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES (:t, :r, :d, :n, b'1')",
                p("t", type).addValue("r", room).addValue("d", dept).addValue("n", name));
    }

    /** Phiên bản: TIEP_NHAN(room) → XET_NGHIEM(lab room) → KHAM(room + group); hai bước sau phụ thuộc bước trước. */
    private Integer version(Integer pkg, int number, BigDecimal price, Integer room, Integer labRoom, Integer group, Integer lab) {
        Integer v = insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia) VALUES (:p, :n, :g)",
                p("p", pkg).addValue("n", number).addValue("g", price));
        Integer s1 = step(v, 1, "TIEP_NHAN", "Tiep nhan", room, null, null, 0, 10);
        Integer s2 = step(v, 2, "XET_NGHIEM", "Xet nghiem", labRoom, null, lab, 10, 20);
        Integer s3 = step(v, 3, "KHAM", "Kham", room, group, null, 30, 30);
        jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (:a, :b)", p("a", s2).addValue("b", s1));
        jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (:a, :b)", p("a", s3).addValue("b", s2));
        jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = :v WHERE id_dich_vu = :p", p("v", v).addValue("p", pkg));
        return v;
    }

    /**
     * P3: TIEP_NHAN(A) → XN1(B); TIEP_NHAN → SINH_HIEU không bắt buộc(A) → XN2(B); KHAM(A + G) sau XN1 và XN2. XN2 bị chặn tới
     * khi SINH_HIEU xong hoặc bị bỏ qua (dùng cho ca vượt bước qua API xét nghiệm); hai xét nghiệm độc lập với nhau.
     */
    private Integer parallelLabsVersion(Integer pkg, Integer room, Integer labRoom, Integer group, Integer lab) {
        Integer v = insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia) VALUES (:p, 1, :g)", p("p", pkg).addValue("g", P1_PRICE));
        Integer s1 = step(v, 1, "TIEP_NHAN", "Tiep nhan", room, null, null, 0, 10);
        Integer s2 = step(v, 2, "XET_NGHIEM", "Xet nghiem 1", labRoom, null, lab, 10, 20);
        Integer s3 = step(v, 3, "XET_NGHIEM", "Xet nghiem 2", labRoom, null, lab, 10, 20);
        Integer s4 = step(v, 4, "SINH_HIEU", "Sinh hieu", room, null, null, 10, 10, false);
        Integer s5 = step(v, 5, "KHAM", "Kham", room, group, null, 30, 30);
        for (int[] pair : new int[][]{{s2, s1}, {s3, s4}, {s4, s1}, {s5, s2}, {s5, s3}}) {
            jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (:a, :b)", p("a", pair[0]).addValue("b", pair[1]));
        }
        jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = :v WHERE id_dich_vu = :p", p("v", v).addValue("p", pkg));
        return v;
    }

    private Integer step(Integer v, int order, String type, String name, Integer room, Integer staff, Integer lab, int offset, int duration) {
        return step(v, order, type, name, room, staff, lab, offset, duration, true);
    }

    private Integer step(Integer v, int order, String type, String name, Integer room, Integer staff, Integer lab, int offset, int duration,
                         boolean required) {
        return insert("INSERT INTO buoc_goi (id_phien_ban, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong, id_nguon_luc_nhan_luc,"
                + " id_dich_vu_xet_nghiem, offset_phut, thoi_luong_phut) VALUES (:v, :o, :t, :n, :req, :r, :s, :l, :off, :dur)",
                p("req", required).addValue("v", v).addValue("o", order).addValue("t", type).addValue("n", name).addValue("r", room).addValue("s", staff)
                        .addValue("l", lab).addValue("off", offset).addValue("dur", duration));
    }

    // ------------------------------------------------------------------------------------------------ cấu hình theo ca

    public void setRoomCapacityAllDay(Integer resource, int capacity) {
        jdbc.update("DELETE FROM suc_chua_nguon_luc WHERE id_nguon_luc = :r", p("r", resource));
        StringBuilder values = new StringBuilder();
        for (int m = 0; m < 24 * 60; m += 30) {
            values.append(values.length() == 0 ? "" : ", ").append("(:r, '").append(LocalTime.of(m / 60, m % 60)).append(":00', :c)");
        }
        jdbc.update("INSERT INTO suc_chua_nguon_luc (id_nguon_luc, khung, suc_chua) VALUES " + values,
                p("r", resource).addValue("c", capacity));
    }

    public void roomCapacity(Integer resource, int capacity) {
        tx.executeWithoutResult(s -> setRoomCapacityAllDay(resource, capacity));
    }

    /** Phân bổ đúng {@code doctors} bác sĩ đầu tiên của nhóm vào (ngày, khung); xóa phân bổ cũ của khung đó. */
    public void allocate(World w, LocalDate date, LocalTime bucket, int doctors) {
        tx.executeWithoutResult(s -> {
            jdbc.update("DELETE FROM phan_bo_bac_si WHERE id_nguon_luc = :g AND ngay = :d AND khung = :k",
                    p("g", w.group()).addValue("d", date).addValue("k", bucket));
            for (int i = 0; i < doctors; i++) {
                jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES (:doc, :d, :k, :g)",
                        p("doc", w.groupDoctors().get(i)).addValue("d", date).addValue("k", bucket).addValue("g", w.group()));
            }
        });
    }

    public Integer openSlot(Integer pkg, LocalDate date, LocalTime time, int capacity) {
        return tx.execute(s -> insert("INSERT INTO suat_goi_kham (id_dich_vu, ngay, gio_den, suc_chua, trang_thai)"
                + " VALUES (:p, :d, :t, :c, 'OPEN')", p("p", pkg).addValue("d", date).addValue("t", time).addValue("c", capacity)));
    }

    public void setResourceActive(Integer resource, boolean active) {
        tx.executeWithoutResult(s -> jdbc.update("UPDATE nguon_luc SET hoat_dong = :a, version = version + 1 WHERE id_nguon_luc = :r",
                p("a", active).addValue("r", resource)));
    }

    public void setSales(Integer pkg, boolean open) {
        tx.executeWithoutResult(s -> jdbc.update("UPDATE dich_vu_kham SET dang_ban = :a, version_goi = version_goi + 1"
                + " WHERE id_dich_vu = :p", p("a", open).addValue("p", pkg)));
    }

    /** Lịch làm việc của bác sĩ hồi quy (nhánh bác sĩ) cho thứ của {@code date}, 07:00–11:30. */
    public void schedule(World w, LocalDate date) {
        tx.executeWithoutResult(s -> jdbc.update("INSERT INTO lich_lam_viec_bac_si (id_bac_si, id_khoa, khung_gio_bat_dau,"
                        + " khung_gio_ket_thuc, ca_lam_viec, thu_trong_tuan) VALUES (:doc, :d, '07:00:00', '11:30:00', 'SANG', :day)",
                p("doc", w.scheduledDoctor()).addValue("d", w.departmentId()).addValue("day", date.getDayOfWeek().name())));
    }

    public void approvedLeave(Integer doctor, LocalDate date) {
        tx.executeWithoutResult(s -> jdbc.update("INSERT INTO nghi_phep (id_bac_si, ngay_nghi, bat_dau, ket_thuc, trang_thai_nghi,"
                + " ngay_gui) VALUES (:doc, :d, NULL, NULL, 'DA_DUYET', :d)", p("doc", doctor).addValue("d", date)));
    }

    // ------------------------------------------------------------------------------------------------ đọc độc lập

    public String status(Integer appointment) {
        return jdbc.queryForObject("SELECT trang_thai FROM dat_lich_kham WHERE id_dat_lich = :id", p("id", appointment), String.class);
    }

    public long count(String sql, MapSqlParameterSource params) {
        Long value = jdbc.queryForObject(sql, params, Long.class);
        return value == null ? 0 : value;
    }

    public String jdbcString(String sql, Integer id) {
        return jdbc.queryForObject(sql, p("s", id), String.class);
    }

    public long holds(Integer appointment) {
        return count("SELECT COUNT(*) FROM giu_cho WHERE id_dat_lich = :id", p("id", appointment));
    }

    public List<Integer> appointmentsOfSlot(Integer slot) {
        return jdbc.queryForList("SELECT id_dat_lich FROM dat_lich_kham WHERE id_suat = :s ORDER BY id_dat_lich", p("s", slot),
                Integer.class);
    }

    public Map<String, Long> writesOf(Integer appointment) {
        Map<String, Long> counts = new LinkedHashMap<>();
        MapSqlParameterSource a = p("a", appointment);
        counts.put("phieu", count("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_dat_lich = :a", a));
        counts.put("hoa_don", count("SELECT COUNT(*) FROM hoa_don_thanh_toan h JOIN phieu_kham_benh r ON r.id_phieu_kham = h.id_phieu_kham"
                + " WHERE r.id_dat_lich = :a", a));
        counts.put("dong_phi", count("SELECT COUNT(*) FROM chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don"
                + " JOIN phieu_kham_benh r ON r.id_phieu_kham = h.id_phieu_kham WHERE r.id_dat_lich = :a", a));
        counts.put("chi_dinh", count("SELECT COUNT(*) FROM chi_dinh_xet_nghiem c JOIN phieu_kham_benh r ON r.id_phieu_kham = c.id_phieu_kham"
                + " WHERE r.id_dat_lich = :a", a));
        counts.put("tien_trinh", count("SELECT COUNT(*) FROM tien_trinh_buoc t JOIN phieu_kham_benh r ON r.id_phieu_kham = t.id_phieu_kham"
                + " WHERE r.id_dat_lich = :a", a));
        return counts;
    }

    public BigDecimal paidOf(Integer appointment) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(h.so_tien_thanh_toan), 0) FROM hoa_don_thanh_toan h"
                + " JOIN phieu_kham_benh r ON r.id_phieu_kham = h.id_phieu_kham WHERE r.id_dat_lich = :a", p("a", appointment), BigDecimal.class);
    }

    /** Ô (nguồn lực, ngày, khung) nào có số giữ vượt sức chứa hiệu lực hiện tại trong phạm vi lượt. */
    public long overbookedCells(World w) {
        return count("SELECT COUNT(*) FROM (SELECT g.id_nguon_luc, g.ngay, g.khung, COUNT(*) n FROM giu_cho g"
                + " WHERE g.id_nguon_luc IN (:rs) GROUP BY g.id_nguon_luc, g.ngay, g.khung) x JOIN nguon_luc r ON r.id_nguon_luc = x.id_nguon_luc"
                + " WHERE x.n > CASE WHEN r.loai = 'PHONG' THEN COALESCE((SELECT c.suc_chua FROM suc_chua_nguon_luc c"
                + " WHERE c.id_nguon_luc = r.id_nguon_luc AND c.khung = x.khung), 0)"
                + " ELSE (SELECT COUNT(*) FROM phan_bo_bac_si a WHERE a.id_nguon_luc = r.id_nguon_luc AND a.ngay = x.ngay AND a.khung = x.khung) END",
                p("rs", List.of(w.resA(), w.resB(), w.resC(), w.group())));
    }

    /** Lịch chờ tiếp nhận thiếu giữ chỗ, hoặc lịch hủy còn giữ chỗ, trong phạm vi lượt. */
    public long holdAnomalies(World w) {
        MapSqlParameterSource s = p("pk", List.of(w.p1(), w.p2(), w.p3()));
        return count("SELECT COUNT(*) FROM dat_lich_kham a WHERE a.id_dich_vu_kham IN (:pk) AND ((a.trang_thai = 'DA_XAC_NHAN'"
                + " AND NOT EXISTS (SELECT 1 FROM giu_cho g WHERE g.id_dat_lich = a.id_dat_lich))"
                + " OR (a.trang_thai = 'HUY' AND EXISTS (SELECT 1 FROM giu_cho g WHERE g.id_dat_lich = a.id_dat_lich)))", s);
    }

    // ------------------------------------------------------------------------------------------------ dọn

    /** Xóa dữ liệu nghiệp vụ phát sinh (lịch, giữ chỗ, phiếu, hóa đơn, chỉ định, tiến trình, suất, phân bổ, nghỉ phép). */
    public void resetBusiness(World w) {
        reset(w, false);
    }

    /** Như resetBusiness nhưng giữ phân bổ bác sĩ (dùng giữa các vòng của cùng một ca). */
    public void resetSlotsKeepAllocation(World w) {
        reset(w, true);
    }

    private void reset(World w, boolean keepAllocations) {
        tx.executeWithoutResult(s -> {
            MapSqlParameterSource pk = p("pk", List.of(w.p1(), w.p2(), w.p3())).addValue("pt", w.patients())
                    .addValue("docs", allDoctors(w));
            String records = "SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_benh_nhan IN (:pt)";
            jdbc.update("DELETE FROM tien_trinh_buoc WHERE id_phieu_kham IN (SELECT id_phieu_kham FROM (" + records + ") r)", pk);
            jdbc.update("DELETE FROM chi_dinh_xet_nghiem WHERE id_phieu_kham IN (SELECT id_phieu_kham FROM (" + records + ") r)", pk);
            jdbc.update("DELETE FROM chi_tiet_hoa_don WHERE id_hoa_don IN (SELECT id_hoa_don FROM (SELECT id_hoa_don FROM"
                    + " hoa_don_thanh_toan WHERE id_benh_nhan IN (:pt)) h)", pk);
            jdbc.update("DELETE FROM hoa_don_thanh_toan WHERE id_benh_nhan IN (:pt)", pk);
            jdbc.update("DELETE FROM phieu_kham_benh WHERE id_benh_nhan IN (:pt)", pk);
            jdbc.update("DELETE FROM dieu_chinh_nguon_luc WHERE id_dat_lich IN (SELECT id_dat_lich FROM (SELECT id_dat_lich FROM dat_lich_kham"
                    + " WHERE id_benh_nhan IN (:pt)) a)", pk);
            jdbc.update("DELETE FROM giu_cho WHERE id_dat_lich IN (SELECT id_dat_lich FROM (SELECT id_dat_lich FROM dat_lich_kham"
                    + " WHERE id_benh_nhan IN (:pt)) a)", pk);
            jdbc.update("DELETE FROM dat_lich_kham WHERE id_benh_nhan IN (:pt)", pk);
            jdbc.update("DELETE FROM suat_goi_kham WHERE id_dich_vu IN (:pk)", pk);
            if (!keepAllocations) {
                jdbc.update("DELETE FROM phan_bo_bac_si WHERE id_bac_si IN (:docs)", pk);
            }
            jdbc.update("DELETE FROM nghi_phep WHERE id_bac_si IN (:docs)", pk);
            jdbc.update("UPDATE nguon_luc SET hoat_dong = b'1' WHERE id_nguon_luc IN (:rs)",
                    p("rs", List.of(w.resA(), w.resB(), w.resC(), w.group())));
            jdbc.update("UPDATE dich_vu_kham SET dang_ban = b'1' WHERE id_dich_vu IN (:pk)", pk);
            jdbc.update("UPDATE bac_si SET trang_thai = b'1' WHERE id_bac_si IN (:docs)", pk);
            for (Integer r : List.of(w.resA(), w.resB(), w.resC())) {
                setRoomCapacityAllDay(r, 5);
            }
        });
    }

    /** Dọn toàn bộ dữ liệu của lượt theo thứ tự khóa ngoại; chỉ theo ID của lượt. */
    public void cleanup(World w) {
        resetBusiness(w);
        tx.executeWithoutResult(s -> {
            MapSqlParameterSource ids = p("pk", List.of(w.p1(), w.p2(), w.p3())).addValue("docs", allDoctors(w))
                    .addValue("rs", List.of(w.resA(), w.resB(), w.resC(), w.group())).addValue("rooms", List.copyOf(w.rooms().values()))
                    .addValue("users", users(w)).addValue("pt", w.patients())
                    .addValue("lab", w.labServiceId()).addValue("dept", w.departmentId()).addValue("degree", w.degreeId());
            jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = NULL WHERE id_dich_vu IN (:pk)", ids);
            jdbc.update("DELETE FROM buoc_goi_tien_quyet WHERE id_buoc IN (SELECT id_buoc FROM (SELECT b.id_buoc FROM buoc_goi b"
                    + " JOIN phien_ban_goi v ON v.id_phien_ban = b.id_phien_ban WHERE v.id_dich_vu IN (:pk)) x)", ids);
            jdbc.update("DELETE FROM buoc_goi WHERE id_phien_ban IN (SELECT id_phien_ban FROM (SELECT id_phien_ban FROM phien_ban_goi"
                    + " WHERE id_dich_vu IN (:pk)) x)", ids);
            jdbc.update("DELETE FROM phien_ban_goi WHERE id_dich_vu IN (:pk)", ids);
            jdbc.update("DELETE FROM suc_chua_nguon_luc WHERE id_nguon_luc IN (:rs)", ids);
            jdbc.update("DELETE FROM nguon_luc WHERE id_nguon_luc IN (:rs)", ids);
            jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu IN (:pk) OR id_dich_vu = :lab", ids);
            jdbc.update("DELETE FROM lien_ket_benh_nhan WHERE id_nguoi_dung IN (:users) OR id_benh_nhan IN (:pt)", ids);
            jdbc.update("DELETE FROM lich_lam_viec_bac_si WHERE id_bac_si IN (:docs)", ids);
            jdbc.update("DELETE FROM bac_si WHERE id_bac_si IN (:docs)", ids);
            jdbc.update("DELETE FROM phong_kham WHERE id_phong_kham IN (:rooms)", ids);
            jdbc.update("DELETE FROM loai_bang_cap WHERE id_bang_cap = :degree", ids);
            jdbc.update("DELETE FROM khoa_bac_si WHERE id_khoa = :dept", ids);
            jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung IN (:users)", ids);
            jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan IN (:pt)", ids);
        });
    }

    /** Số dòng còn sót của lượt (phải bằng 0 sau cleanup). */
    public long remaining(World w) {
        MapSqlParameterSource ids = p("pk", List.of(w.p1(), w.p2(), w.p3())).addValue("pt", w.patients()).addValue("docs", allDoctors(w))
                .addValue("rs", List.of(w.resA(), w.resB(), w.resC(), w.group())).addValue("lab", w.labServiceId())
                .addValue("users", users(w));
        return count("SELECT (SELECT COUNT(*) FROM dat_lich_kham WHERE id_benh_nhan IN (:pt))"
                + " + (SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan IN (:pt))"
                + " + (SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan IN (:pt))"
                + " + (SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu IN (:pk) OR id_dich_vu = :lab)"
                + " + (SELECT COUNT(*) FROM nguon_luc WHERE id_nguon_luc IN (:rs))"
                + " + (SELECT COUNT(*) FROM bac_si WHERE id_bac_si IN (:docs))"
                + " + (SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung IN (:users))", ids);
    }

    private static List<Integer> users(World w) {
        List<Integer> all = new ArrayList<>(List.of(w.adminId(), w.staffId(), w.staff2Id(), w.patientUser()));
        all.addAll(w.doctorUsers());
        return all;
    }

    private static List<Integer> allDoctors(World w) {
        List<Integer> all = new ArrayList<>(w.groupDoctors());
        all.add(w.scheduledDoctor());
        return all;
    }

    private Integer insert(String sql, MapSqlParameterSource params) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(sql, params, keys, new String[]{"GENERATED_KEY"});
        return keys.getKey().intValue();
    }

    private static MapSqlParameterSource p(String name, Object value) {
        return new MapSqlParameterSource(name, value);
    }
}
