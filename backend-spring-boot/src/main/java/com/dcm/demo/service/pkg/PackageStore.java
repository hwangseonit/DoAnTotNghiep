package com.dcm.demo.service.pkg;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Truy cập dữ liệu gói khám D8-PKG (bảng V2) bằng JDBC trên cùng kết nối của transaction JPA hiện hành.
 * <p>
 * Mọi hàm {@code lock*} là đọc khóa một bảng ({@code FOR UPDATE} hoặc {@code FOR SHARE}); khóa nhiều nguồn lực luôn đi
 * từng dòng theo id tăng dần (hợp đồng mục 4), không dựa vào thứ tự quét của câu IN. Các hàm đếm/đọc còn lại là đọc
 * thường: gọi SAU khi đã lấy đủ khóa, dưới READ_COMMITTED của {@code BookingTransactions} nên thấy bản đã commit mới nhất.
 */
@Component
public class PackageStore {
    /** Tập trạng thái lịch chiếm suất (giữ nguyên tập hiện hành; NULL cũng coi là chiếm). */
    static final String OCCUPYING = "(a.trang_thai IN ('DA_XAC_NHAN', 'HOAN_THANH', 'KHONG_DEN') OR a.trang_thai IS NULL)";

    private final NamedParameterJdbcTemplate jdbc;

    public PackageStore(JdbcTemplate jdbcTemplate) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    // ------------------------------------------------------------------------------------------------ bản ghi

    public record PackageRow(Integer id, String code, String name, String type, Boolean status, Boolean salesOpen,
                             Integer currentVersionId, int version) {
        public boolean isOnlinePackage() {
            return currentVersionId != null;
        }
    }

    public record VersionRow(Integer id, Integer packageId, int number, BigDecimal price) {
    }

    public record StepRow(Integer id, Integer versionId, int order, String type, String name, boolean required,
                          Integer roomResourceId, Integer staffResourceId, Integer labServiceId, int offsetMinutes,
                          int durationMinutes) {
    }

    public record ResourceRow(Integer id, String type, Integer roomId, Integer departmentId, String name, boolean active,
                              int version) {
        public boolean isRoom() {
            return "PHONG".equals(type);
        }
    }

    public record SlotRow(Integer id, Integer packageId, LocalDate date, LocalTime time, int capacity, String state,
                          int version) {
        public boolean isOpen() {
            return "OPEN".equals(state);
        }
    }

    public record HoldRow(Integer appointmentId, Integer stepId, Integer resourceId, LocalDate date, LocalTime bucket) {
    }

    public record ProgressRow(Integer id, Integer recordId, Integer stepId, int order, String type, String name,
                              boolean required, String prerequisites, Integer roomResourceId, Integer staffResourceId,
                              String state, Integer performedBy, LocalDateTime startedAt, LocalDateTime finishedAt,
                              String skipReason, Integer labOrderId, int version, String performedByName) {
    }

    private static final RowMapper<PackageRow> PACKAGE = (rs, i) -> new PackageRow(rs.getInt("id_dich_vu"),
            rs.getString("ma_dich_vu"), rs.getString("ten_dich_vu"), rs.getString("loai"), bool(rs, "trang_thai"),
            bool(rs, "dang_ban"), integer(rs, "id_phien_ban_hien_hanh"), rs.getInt("version_goi"));

    private static final RowMapper<StepRow> STEP = (rs, i) -> new StepRow(rs.getInt("id_buoc"), rs.getInt("id_phien_ban"),
            rs.getInt("thu_tu"), rs.getString("loai"), rs.getString("ten"), rs.getBoolean("bat_buoc"),
            rs.getInt("id_nguon_luc_phong"), integer(rs, "id_nguon_luc_nhan_luc"), integer(rs, "id_dich_vu_xet_nghiem"),
            rs.getInt("offset_phut"), rs.getInt("thoi_luong_phut"));

    private static final RowMapper<ResourceRow> RESOURCE = (rs, i) -> new ResourceRow(rs.getInt("id_nguon_luc"),
            rs.getString("loai"), integer(rs, "id_phong"), integer(rs, "id_khoa"), rs.getString("ten"),
            rs.getBoolean("hoat_dong"), rs.getInt("version"));

    private static final RowMapper<SlotRow> SLOT = (rs, i) -> new SlotRow(rs.getInt("id_suat"), rs.getInt("id_dich_vu"),
            rs.getObject("ngay", LocalDate.class), rs.getObject("gio_den", LocalTime.class), rs.getInt("suc_chua"),
            rs.getString("trang_thai"), rs.getInt("version"));

    private static final RowMapper<HoldRow> HOLD = (rs, i) -> new HoldRow(rs.getInt("id_dat_lich"), rs.getInt("id_buoc"),
            rs.getInt("id_nguon_luc"), rs.getObject("ngay", LocalDate.class), rs.getObject("khung", LocalTime.class));

    private static final RowMapper<ProgressRow> PROGRESS = (rs, i) -> new ProgressRow(rs.getInt("id"),
            rs.getInt("id_phieu_kham"), rs.getInt("id_buoc"), rs.getInt("thu_tu"), rs.getString("loai"), rs.getString("ten"),
            rs.getBoolean("bat_buoc"), rs.getString("tien_quyet"), rs.getInt("id_nguon_luc_phong"),
            integer(rs, "id_nguon_luc_nhan_luc"), rs.getString("trang_thai"), integer(rs, "nguoi_thuc_hien"),
            rs.getObject("bat_dau", LocalDateTime.class), rs.getObject("ket_thuc", LocalDateTime.class),
            rs.getString("ly_do_bo_qua"), integer(rs, "id_chi_dinh"), rs.getInt("version"), rs.getString("ten_nguoi"));

    private static final String PACKAGE_COLUMNS = "SELECT id_dich_vu, ma_dich_vu, ten_dich_vu, loai, trang_thai, dang_ban,"
            + " id_phien_ban_hien_hanh, version_goi FROM dich_vu_kham WHERE id_dich_vu = :id";
    private static final String RESOURCE_COLUMNS = "SELECT id_nguon_luc, loai, id_phong, id_khoa, ten, hoat_dong, version"
            + " FROM nguon_luc WHERE id_nguon_luc = :id";
    private static final String SLOT_COLUMNS = "SELECT id_suat, id_dich_vu, ngay, gio_den, suc_chua, trang_thai, version"
            + " FROM suat_goi_kham";

    // ------------------------------------------------------------------------------------------------ gói, phiên bản

    public Optional<PackageRow> findPackage(Integer id) {
        return single(PACKAGE_COLUMNS, params("id", id), PACKAGE);
    }

    /** Khóa dòng gói: SHARE cho đặt lịch, EXCLUSIVE cho lệnh admin trên gói (mục 4). */
    public Optional<PackageRow> lockPackage(Integer id, boolean exclusive) {
        return single(PACKAGE_COLUMNS + (exclusive ? " FOR UPDATE" : " FOR SHARE"), params("id", id), PACKAGE);
    }

    public Optional<VersionRow> findVersion(Integer versionId) {
        return single("SELECT id_phien_ban, id_dich_vu, so_phien_ban, gia FROM phien_ban_goi WHERE id_phien_ban = :id",
                params("id", versionId), (rs, i) -> new VersionRow(rs.getInt("id_phien_ban"), rs.getInt("id_dich_vu"),
                        rs.getInt("so_phien_ban"), rs.getBigDecimal("gia")));
    }

    public List<StepRow> steps(Integer versionId) {
        return jdbc.query("SELECT id_buoc, id_phien_ban, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong,"
                + " id_nguon_luc_nhan_luc, id_dich_vu_xet_nghiem, offset_phut, thoi_luong_phut FROM buoc_goi"
                + " WHERE id_phien_ban = :id ORDER BY thu_tu, id_buoc", params("id", versionId), STEP);
    }

    /** Tiên quyết theo bước: id bước → các id bước phải xong trước. */
    public Map<Integer, List<Integer>> prerequisites(Integer versionId) {
        Map<Integer, List<Integer>> result = new LinkedHashMap<>();
        jdbc.query("SELECT t.id_buoc, t.id_buoc_tien_quyet FROM buoc_goi_tien_quyet t JOIN buoc_goi b ON b.id_buoc = t.id_buoc"
                        + " WHERE b.id_phien_ban = :id ORDER BY t.id_buoc, t.id_buoc_tien_quyet", params("id", versionId),
                rs -> {
                    result.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>()).add(rs.getInt(2));
                });
        return result;
    }

    public Optional<Boolean> serviceActive(Integer serviceId) {
        return single("SELECT trang_thai FROM dich_vu_kham WHERE id_dich_vu = :id", params("id", serviceId),
                (rs, i) -> bool(rs, "trang_thai"));
    }

    /** Id dịch vụ xét nghiệm thành phần của MỘT phiên bản cụ thể (phiên bản đã chốt trên lịch), theo thứ tự bước. */
    public List<Integer> labServicesOfVersion(Integer versionId) {
        return jdbc.getJdbcTemplate().queryForList("SELECT id_dich_vu_xet_nghiem FROM buoc_goi WHERE id_phien_ban = ?"
                + " AND loai = 'XET_NGHIEM' AND id_dich_vu_xet_nghiem IS NOT NULL ORDER BY thu_tu, id_buoc", Integer.class, versionId);
    }

    /** Id dịch vụ xét nghiệm thành phần theo phiên bản HIỆN HÀNH của gói, theo thứ tự bước; rỗng nếu gói không có phiên bản/bước xét nghiệm. */
    public List<Integer> labServicesOfCurrentVersion(Integer packageId) {
        return jdbc.getJdbcTemplate().queryForList("SELECT b.id_dich_vu_xet_nghiem FROM dich_vu_kham d JOIN buoc_goi b"
                + " ON b.id_phien_ban = d.id_phien_ban_hien_hanh WHERE d.id_dich_vu = ? AND b.loai = 'XET_NGHIEM'"
                + " AND b.id_dich_vu_xet_nghiem IS NOT NULL ORDER BY b.thu_tu, b.id_buoc", Integer.class, packageId);
    }

    /**
     * Gói KHÔNG có phòng cấp gói (id_phong NULL) mà phòng của bước KHAM bắt buộc thuộc khoa này: dùng cho danh sách phiếu chung của
     * bác sĩ cùng khoa (gói có phòng cấp gói đã được JPQL xử lý theo phòng của dịch vụ).
     */
    public List<Integer> packageIdsOfExamDepartment(Integer departmentId) {
        return jdbc.getJdbcTemplate().queryForList("SELECT DISTINCT d.id_dich_vu FROM dich_vu_kham d JOIN buoc_goi b"
                + " ON b.id_phien_ban = d.id_phien_ban_hien_hanh AND b.loai = 'KHAM' AND b.bat_buoc = b'1'"
                + " JOIN nguon_luc r ON r.id_nguon_luc = b.id_nguon_luc_phong JOIN phong_kham p ON p.id_phong_kham = r.id_phong"
                + " WHERE d.id_phong IS NULL AND p.id_khoa = ?", Integer.class, departmentId);
    }

    /**
     * Số lịch đặt theo dịch vụ (không bác sĩ, KHÔNG phiên bản gói) của dịch vụ này còn đang chờ: DA_XAC_NHAN và chưa có phiếu.
     * Dùng để chặn tạo phiên bản gói đầu tiên cho một dịch vụ đang có lịch khám theo dịch vụ (lịch đó sẽ mất đường tiếp nhận/hủy).
     */
    public long pendingServiceAppointments(Integer serviceId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham a WHERE a.id_dich_vu_kham = :id AND a.id_bac_si IS NULL"
                + " AND a.id_phien_ban_goi IS NULL AND a.trang_thai = 'DA_XAC_NHAN'"
                + " AND NOT EXISTS (SELECT 1 FROM phieu_kham_benh r WHERE r.id_dat_lich = a.id_dat_lich)", params("id", serviceId), Long.class);
        return n == null ? 0 : n;
    }

    public int nextVersionNumber(Integer packageId) {
        Integer max = jdbc.queryForObject("SELECT MAX(so_phien_ban) FROM phien_ban_goi WHERE id_dich_vu = :id",
                params("id", packageId), Integer.class);
        return max == null ? 1 : max + 1;
    }

    public Integer insertVersion(Integer packageId, int number, BigDecimal price, LocalDateTime createdAt, Integer createdBy) {
        return insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia, ngay_tao, nguoi_tao)"
                + " VALUES (:p, :n, :price, :at, :by)", new MapSqlParameterSource().addValue("p", packageId)
                .addValue("n", number).addValue("price", price).addValue("at", createdAt).addValue("by", createdBy));
    }

    public Integer insertStep(Integer versionId, StepRow step) {
        return insert("INSERT INTO buoc_goi (id_phien_ban, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong,"
                + " id_nguon_luc_nhan_luc, id_dich_vu_xet_nghiem, offset_phut, thoi_luong_phut)"
                + " VALUES (:v, :o, :t, :name, :req, :room, :staff, :lab, :off, :dur)", new MapSqlParameterSource()
                .addValue("v", versionId).addValue("o", step.order()).addValue("t", step.type()).addValue("name", step.name())
                .addValue("req", step.required()).addValue("room", step.roomResourceId())
                .addValue("staff", step.staffResourceId()).addValue("lab", step.labServiceId())
                .addValue("off", step.offsetMinutes()).addValue("dur", step.durationMinutes()));
    }

    public void insertPrerequisite(Integer stepId, Integer prerequisiteStepId) {
        jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (:s, :p)",
                new MapSqlParameterSource().addValue("s", stepId).addValue("p", prerequisiteStepId));
    }

    public void setCurrentVersion(Integer packageId, Integer versionId) {
        jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = :v, version_goi = version_goi + 1 WHERE id_dich_vu = :p",
                new MapSqlParameterSource().addValue("v", versionId).addValue("p", packageId));
    }

    public void setSalesOpen(Integer packageId, boolean salesOpen) {
        jdbc.update("UPDATE dich_vu_kham SET dang_ban = :s, version_goi = version_goi + 1 WHERE id_dich_vu = :p",
                new MapSqlParameterSource().addValue("s", salesOpen).addValue("p", packageId));
    }

    // ------------------------------------------------------------------------------------------------ nguồn lực

    public Optional<ResourceRow> findResource(Integer id) {
        return single(RESOURCE_COLUMNS, params("id", id), RESOURCE);
    }

    /**
     * Khóa các nguồn lực theo id tăng dần, từng dòng một. Trả map id → dòng (đọc dưới khóa); id không tồn tại không có
     * trong map. Khóa hết tập trước khi caller kiểm điều kiện.
     */
    public Map<Integer, ResourceRow> lockResources(Collection<Integer> ids, boolean exclusive) {
        Map<Integer, ResourceRow> locked = new LinkedHashMap<>();
        for (Integer id : new TreeSet<>(ids)) {
            single(RESOURCE_COLUMNS + (exclusive ? " FOR UPDATE" : " FOR SHARE"), params("id", id), RESOURCE)
                    .ifPresent(row -> locked.put(id, row));
        }
        return locked;
    }

    public Integer insertResource(String type, Integer roomId, Integer departmentId, String name, boolean active) {
        return insert("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES (:t, :room, :dept, :name, :a)",
                new MapSqlParameterSource().addValue("t", type).addValue("room", roomId).addValue("dept", departmentId)
                        .addValue("name", name).addValue("a", active));
    }

    public void updateResource(Integer id, boolean active) {
        jdbc.update("UPDATE nguon_luc SET hoat_dong = :a, version = version + 1 WHERE id_nguon_luc = :id",
                new MapSqlParameterSource().addValue("a", active).addValue("id", id));
    }

    /** Sức chứa PHONG theo khung trong ngày; khung không có dòng = 0. */
    public Map<LocalTime, Integer> roomCapacities(Integer resourceId) {
        Map<LocalTime, Integer> result = new LinkedHashMap<>();
        jdbc.query("SELECT khung, suc_chua FROM suc_chua_nguon_luc WHERE id_nguon_luc = :id ORDER BY khung",
                params("id", resourceId), rs -> {
                    result.put(rs.getObject(1, LocalTime.class), rs.getInt(2));
                });
        return result;
    }

    public void replaceRoomCapacities(Integer resourceId, Map<LocalTime, Integer> capacities) {
        jdbc.update("DELETE FROM suc_chua_nguon_luc WHERE id_nguon_luc = :id", params("id", resourceId));
        for (Map.Entry<LocalTime, Integer> entry : capacities.entrySet()) {
            jdbc.update("INSERT INTO suc_chua_nguon_luc (id_nguon_luc, khung, suc_chua) VALUES (:id, :k, :c)",
                    new MapSqlParameterSource().addValue("id", resourceId).addValue("k", entry.getKey())
                            .addValue("c", entry.getValue()));
        }
    }

    /**
     * Sức chứa hiệu lực của nguồn lực ở (ngày, khung): PHONG theo bảng sức chứa; NHAN_LUC = số bác sĩ được phân bổ đang
     * hoạt động và không nghỉ phép đã duyệt giao khung (cùng quy tắc giao nhau với DoctorSlotPolicy.leaveOverlaps).
     */
    public int capacity(ResourceRow resource, LocalDate date, LocalTime bucket) {
        if (resource.isRoom()) {
            Integer value = queryInt("SELECT suc_chua FROM suc_chua_nguon_luc WHERE id_nguon_luc = :id AND khung = :k",
                    new MapSqlParameterSource().addValue("id", resource.id()).addValue("k", bucket));
            return value == null ? 0 : value;
        }
        return effectiveAllocations(resource.id(), date, bucket);
    }

    /**
     * DOCTOR-SCHEDULE-LEAVE: bác sĩ có đơn chặn (đã duyệt, hoặc chờ + tạm khóa) giao khung 30 phút. Khóa chia sẻ dòng bác sĩ
     * trước khi đọc để tuần tự với tạm khóa/duyệt (các lệnh đó khóa ghi dòng bác sĩ trước).
     */
    public boolean doctorBlockedAt(Integer doctorId, LocalDate date, LocalTime bucket) {
        jdbc.queryForList("SELECT id_bac_si FROM bac_si WHERE id_bac_si = :d FOR SHARE", params("d", doctorId), Integer.class);
        Integer value = queryInt("SELECT COUNT(*) FROM nghi_phep n WHERE n.id_bac_si = :d AND n.ngay_nghi = :n"
                + " AND (n.trang_thai_nghi = 'DA_DUYET' OR (n.trang_thai_nghi = 'CHO_DUYET' AND n.tam_khoa = b'1'))"
                + " AND COALESCE(n.bat_dau, '00:00:00') < ADDTIME(:k, '00:30:00')"
                + " AND (n.ket_thuc IS NULL OR n.ket_thuc = '00:00:00' OR n.ket_thuc > :k)",
                new MapSqlParameterSource().addValue("d", doctorId).addValue("n", date).addValue("k", bucket));
        return value != null && value > 0;
    }

    /**
     * DOCTOR-SCHEDULE-LEAVE FIX1: bác sĩ có lịch khám thường còn chiếm chỗ (cùng tập trạng thái với lệnh đặt:
     * {@link com.dcm.demo.service.booking.DoctorSlotPolicy#OCCUPYING} hoặc NULL) giao khung 30 phút — cùng phép giao 30 phút
     * với lệnh đặt ({@link com.dcm.demo.service.booking.DoctorSlotPolicy#overlapsSlot}). Gọi SAU {@link #doctorBlockedAt}
     * (đã khóa chia sẻ dòng bác sĩ) để tuần tự với lệnh đặt lịch (khóa ghi dòng bác sĩ).
     */
    public boolean doctorBookedAt(Integer doctorId, LocalDate date, LocalTime bucket) {
        List<LocalTime> times = jdbc.queryForList("SELECT gio_kham FROM dat_lich_kham WHERE id_bac_si = :d AND ngay_kham = :n"
                        + " AND (trang_thai IN ('DA_XAC_NHAN', 'HOAN_THANH', 'KHONG_DEN') OR trang_thai IS NULL)",
                new MapSqlParameterSource().addValue("d", doctorId).addValue("n", date), LocalTime.class);
        return com.dcm.demo.service.booking.DoctorSlotPolicy.overlapsSlot(bucket, times);
    }

    public int effectiveAllocations(Integer resourceId, LocalDate date, LocalTime bucket) {
        Integer value = queryInt("SELECT COUNT(*) FROM phan_bo_bac_si p JOIN bac_si b ON b.id_bac_si = p.id_bac_si"
                + " WHERE p.id_nguon_luc = :id AND p.ngay = :d AND p.khung = :k AND b.trang_thai = b'1'"
                + " AND NOT EXISTS (SELECT 1 FROM nghi_phep n WHERE n.id_bac_si = p.id_bac_si AND n.ngay_nghi = :d"
                + " AND (n.trang_thai_nghi = 'DA_DUYET' OR (n.trang_thai_nghi = 'CHO_DUYET' AND n.tam_khoa = b'1'))"
                + " AND COALESCE(n.bat_dau, '00:00:00') < ADDTIME(:k, '00:30:00')"
                + " AND (n.ket_thuc IS NULL OR n.ket_thuc = '00:00:00' OR n.ket_thuc > :k))",
                new MapSqlParameterSource().addValue("id", resourceId).addValue("d", date).addValue("k", bucket));
        return value == null ? 0 : value;
    }

    public long held(Integer resourceId, LocalDate date, LocalTime bucket) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM giu_cho WHERE id_nguon_luc = :id AND ngay = :d AND khung = :k",
                new MapSqlParameterSource().addValue("id", resourceId).addValue("d", date).addValue("k", bucket), Long.class);
        return value == null ? 0 : value;
    }

    /** Số giữ lớn nhất theo từng khung của nguồn lực, chỉ tính lịch còn chờ tiếp nhận từ {@code fromDate}. */
    public Map<LocalTime, Long> maxHeldByBucketFrom(Integer resourceId, LocalDate fromDate) {
        Map<LocalTime, Long> result = new LinkedHashMap<>();
        jdbc.query("SELECT khung, MAX(n) FROM (SELECT g.ngay, g.khung, COUNT(*) n FROM giu_cho g"
                        + " WHERE g.id_nguon_luc = :id AND g.ngay >= :d GROUP BY g.ngay, g.khung) x GROUP BY khung",
                new MapSqlParameterSource().addValue("id", resourceId).addValue("d", fromDate), rs -> {
                    result.put(rs.getObject(1, LocalTime.class), rs.getLong(2));
                });
        return result;
    }

    /** Lịch DA_XAC_NHAN từ {@code fromDate} đang giữ chỗ ở nguồn lực (rào quản trị mục 6). */
    public List<Map<String, Object>> pendingAppointmentsHolding(Integer resourceId, LocalDate fromDate) {
        return jdbc.queryForList("SELECT DISTINCT a.id_dat_lich AS id, a.ngay_kham AS date, a.gio_kham AS time FROM giu_cho g"
                        + " JOIN dat_lich_kham a ON a.id_dat_lich = g.id_dat_lich WHERE g.id_nguon_luc = :id AND g.ngay >= :d"
                        + " AND a.trang_thai = 'DA_XAC_NHAN' ORDER BY a.id_dat_lich",
                new MapSqlParameterSource().addValue("id", resourceId).addValue("d", fromDate));
    }

    /** Tiến trình bước CHO/DANG_THUC_HIEN dùng nguồn lực (rào quản trị mục 6). */
    public List<Map<String, Object>> openProgressUsing(Integer resourceId) {
        return jdbc.queryForList("SELECT id_phieu_kham AS recordId, id_buoc AS stepId FROM tien_trinh_buoc"
                        + " WHERE (id_nguon_luc_phong = :id OR id_nguon_luc_nhan_luc = :id)"
                        + " AND trang_thai IN ('CHO', 'DANG_THUC_HIEN') ORDER BY id_phieu_kham, id_buoc",
                params("id", resourceId));
    }

    /** Nhãn phòng "tên - số" của nguồn lực PHONG (dùng cho phòng thực hiện của chỉ định). */
    public Optional<String> roomLabel(Integer resourceId) {
        return single("SELECT CONCAT(p.ten_phong_kham, ' - ', p.so_phong) AS label FROM nguon_luc r"
                        + " JOIN phong_kham p ON p.id_phong_kham = r.id_phong WHERE r.id_nguon_luc = :id",
                params("id", resourceId), (rs, i) -> rs.getString("label"));
    }

    /** Khoa của phòng gắn với nguồn lực PHONG. */
    public Optional<Integer> departmentOfRoomResource(Integer resourceId) {
        return single("SELECT p.id_khoa FROM nguon_luc r JOIN phong_kham p ON p.id_phong_kham = r.id_phong WHERE r.id_nguon_luc = :id",
                params("id", resourceId), (rs, i) -> integer(rs, "id_khoa")).filter(java.util.Objects::nonNull);
    }

    /**
     * Khoa phụ trách của dịch vụ (gói): khoa của phòng cấp gói ({@code dich_vu_kham.id_phong}); khi phòng cấp gói trống (gói dùng
     * chung phòng với dịch vụ khác nên không thể gắn phòng: cột id_phong UNIQUE) thì là khoa của phòng của bước KHAM bắt buộc đầu tiên
     * của phiên bản hiện hành. Bước KHAM đã bị {@code requireExamStep} buộc cùng khoa với nhóm bác sĩ. Gói có phòng cấp gói giữ
     * nguyên quy tắc cũ (phòng không có khoa thì không rơi sang bước).
     */
    public Optional<Integer> departmentOfService(Integer serviceId) {
        return single("SELECT CASE WHEN d.id_phong IS NULL THEN (SELECT p2.id_khoa FROM buoc_goi b JOIN nguon_luc r ON r.id_nguon_luc = b.id_nguon_luc_phong JOIN phong_kham p2 ON p2.id_phong_kham = r.id_phong WHERE b.id_phien_ban = d.id_phien_ban_hien_hanh AND b.loai = 'KHAM' AND b.bat_buoc = b'1' ORDER BY b.thu_tu LIMIT 1) ELSE p.id_khoa END AS id_khoa"
                        + " FROM dich_vu_kham d LEFT JOIN phong_kham p ON p.id_phong_kham = d.id_phong WHERE d.id_dich_vu = :id",
                params("id", serviceId), (rs, i) -> integer(rs, "id_khoa")).filter(java.util.Objects::nonNull);
    }

    public record ExamRoomInfo(String roomNumber, String roomName, String departmentName) {
    }

    /** Phòng và khoa của bước KHAM bắt buộc đầu tiên của phiên bản hiện hành (dùng khi gói không có phòng cấp gói). */
    public Optional<ExamRoomInfo> examRoomOfPackage(Integer serviceId) {
        return single("SELECT p.so_phong, p.ten_phong_kham, k.ten_khoa FROM dich_vu_kham d JOIN buoc_goi b ON b.id_phien_ban = d.id_phien_ban_hien_hanh"
                        + " AND b.loai = 'KHAM' AND b.bat_buoc = b'1' JOIN nguon_luc r ON r.id_nguon_luc = b.id_nguon_luc_phong"
                        + " JOIN phong_kham p ON p.id_phong_kham = r.id_phong LEFT JOIN khoa_bac_si k ON k.id_khoa = p.id_khoa"
                        + " WHERE d.id_dich_vu = :id ORDER BY b.thu_tu LIMIT 1", params("id", serviceId),
                (rs, i) -> new ExamRoomInfo(rs.getString(1), rs.getString(2), rs.getString(3)));
    }

    public record RoomInfo(String roomNumber, String roomName) {
    }

    public Optional<RoomInfo> roomOf(Integer resourceId) {
        return single("SELECT p.so_phong, p.ten_phong_kham FROM nguon_luc r JOIN phong_kham p ON p.id_phong_kham = r.id_phong"
                        + " WHERE r.id_nguon_luc = :id", params("id", resourceId),
                (rs, i) -> new RoomInfo(rs.getString(1), rs.getString(2)));
    }

    // ------------------------------------------------------------------------------------------------ phân bổ bác sĩ

    public record AllocationRow(Integer id, Integer doctorId, LocalDate date, LocalTime bucket, Integer resourceId) {
    }

    public Optional<AllocationRow> lockAllocation(Integer doctorId, LocalDate date, LocalTime bucket) {
        return single("SELECT id, id_bac_si, ngay, khung, id_nguon_luc FROM phan_bo_bac_si"
                        + " WHERE id_bac_si = :doc AND ngay = :d AND khung = :k FOR UPDATE",
                new MapSqlParameterSource().addValue("doc", doctorId).addValue("d", date).addValue("k", bucket),
                (rs, i) -> new AllocationRow(rs.getInt("id"), rs.getInt("id_bac_si"), rs.getObject("ngay", LocalDate.class),
                        rs.getObject("khung", LocalTime.class), rs.getInt("id_nguon_luc")));
    }

    public Optional<AllocationRow> findAllocation(Integer doctorId, LocalDate date, LocalTime bucket) {
        return single("SELECT id, id_bac_si, ngay, khung, id_nguon_luc FROM phan_bo_bac_si"
                        + " WHERE id_bac_si = :doc AND ngay = :d AND khung = :k",
                new MapSqlParameterSource().addValue("doc", doctorId).addValue("d", date).addValue("k", bucket),
                (rs, i) -> new AllocationRow(rs.getInt("id"), rs.getInt("id_bac_si"), rs.getObject("ngay", LocalDate.class),
                        rs.getObject("khung", LocalTime.class), rs.getInt("id_nguon_luc")));
    }

    public Integer insertAllocation(Integer doctorId, LocalDate date, LocalTime bucket, Integer resourceId) {
        return insert("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES (:doc, :d, :k, :r)",
                new MapSqlParameterSource().addValue("doc", doctorId).addValue("d", date).addValue("k", bucket)
                        .addValue("r", resourceId));
    }

    public void deleteAllocation(Integer id) {
        jdbc.update("DELETE FROM phan_bo_bac_si WHERE id = :id", params("id", id));
    }

    public record DoctorInfo(Integer id, Integer departmentId, boolean active) {
    }

    /** Bác sĩ gắn với tài khoản (bac_si.id_nguoi_dung). */
    public Optional<DoctorInfo> doctorOfUser(Integer userId) {
        return single("SELECT id_bac_si, id_khoa, trang_thai FROM bac_si WHERE id_nguoi_dung = :u", params("u", userId),
                (rs, i) -> new DoctorInfo(rs.getInt("id_bac_si"), integer(rs, "id_khoa"), rs.getBoolean("trang_thai")));
    }

    /** Số bác sĩ đang hoạt động của khoa (điều kiện nhóm bác sĩ hợp lệ của bước Khám). */
    public long activeDoctorsInDepartment(Integer departmentId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM bac_si WHERE id_khoa = :d AND trang_thai = 1", params("d", departmentId), Long.class);
        return n == null ? 0 : n;
    }

    /** Các khung giữ nhóm nhân lực (NHAN_LUC) của một bước của lịch; đã theo nguồn lực sau điều chỉnh vì điều chỉnh đổi cả dòng giữ chỗ. */
    public List<HoldRow> staffHoldsOfStep(Integer appointmentId, Integer stepId) {
        return jdbc.query("SELECT g.id_dat_lich, g.id_buoc, g.id_nguon_luc, g.ngay, g.khung FROM giu_cho g"
                + " JOIN nguon_luc r ON r.id_nguon_luc = g.id_nguon_luc WHERE g.id_dat_lich = :a AND g.id_buoc = :s AND r.loai = 'NHAN_LUC'"
                + " ORDER BY g.khung", new MapSqlParameterSource().addValue("a", appointmentId).addValue("s", stepId), HOLD);
    }

    public Optional<Boolean> doctorActive(Integer doctorId) {
        return single("SELECT trang_thai FROM bac_si WHERE id_bac_si = :id", params("id", doctorId),
                (rs, i) -> bool(rs, "trang_thai"));
    }

    // ------------------------------------------------------------------------------------------------ suất

    public Optional<SlotRow> lockSlot(Integer packageId, LocalDate date, LocalTime time) {
        return single(SLOT_COLUMNS + " WHERE id_dich_vu = :p AND ngay = :d AND gio_den = :t FOR UPDATE",
                new MapSqlParameterSource().addValue("p", packageId).addValue("d", date).addValue("t", time), SLOT);
    }

    public Optional<SlotRow> lockSlotById(Integer slotId) {
        return single(SLOT_COLUMNS + " WHERE id_suat = :id FOR UPDATE", params("id", slotId), SLOT);
    }

    public Optional<SlotRow> findSlot(Integer slotId) {
        return single(SLOT_COLUMNS + " WHERE id_suat = :id", params("id", slotId), SLOT);
    }

    public List<SlotRow> slotsOf(Integer packageId, LocalDate date) {
        return jdbc.query(SLOT_COLUMNS + " WHERE id_dich_vu = :p AND ngay = :d ORDER BY gio_den",
                new MapSqlParameterSource().addValue("p", packageId).addValue("d", date), SLOT);
    }

    public List<Integer> slotIdsOf(Integer packageId, LocalDate fromDate, LocalDate toDate, Collection<LocalTime> times) {
        return jdbc.queryForList("SELECT id_suat FROM suat_goi_kham WHERE id_dich_vu = :p AND ngay BETWEEN :f AND :t"
                        + " AND gio_den IN (:times) ORDER BY id_suat",
                new MapSqlParameterSource().addValue("p", packageId).addValue("f", fromDate).addValue("t", toDate)
                        .addValue("times", times), Integer.class);
    }

    public Integer insertSlot(Integer packageId, LocalDate date, LocalTime time, int capacity, String state) {
        return insert("INSERT INTO suat_goi_kham (id_dich_vu, ngay, gio_den, suc_chua, trang_thai) VALUES (:p, :d, :t, :c, :s)",
                new MapSqlParameterSource().addValue("p", packageId).addValue("d", date).addValue("t", time)
                        .addValue("c", capacity).addValue("s", state));
    }

    public void updateSlot(Integer slotId, int capacity, String state) {
        jdbc.update("UPDATE suat_goi_kham SET suc_chua = :c, trang_thai = :s, version = version + 1 WHERE id_suat = :id",
                new MapSqlParameterSource().addValue("c", capacity).addValue("s", state).addValue("id", slotId));
    }

    /** Số lịch chiếm suất (tập chiếm chỗ hiện hành; HUY không chiếm). */
    public long slotOccupancy(Integer slotId) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham a WHERE a.id_suat = :id AND " + OCCUPYING,
                params("id", slotId), Long.class);
        return value == null ? 0 : value;
    }

    // ------------------------------------------------------------------------------------------------ giữ chỗ

    public void insertHold(HoldRow hold) {
        jdbc.update("INSERT INTO giu_cho (id_dat_lich, id_buoc, id_nguon_luc, ngay, khung) VALUES (:a, :s, :r, :d, :k)",
                new MapSqlParameterSource().addValue("a", hold.appointmentId()).addValue("s", hold.stepId())
                        .addValue("r", hold.resourceId()).addValue("d", hold.date()).addValue("k", hold.bucket()));
    }

    public List<HoldRow> holdsOf(Integer appointmentId) {
        return jdbc.query("SELECT id_dat_lich, id_buoc, id_nguon_luc, ngay, khung FROM giu_cho WHERE id_dat_lich = :id"
                + " ORDER BY id_nguon_luc, khung, id_buoc", params("id", appointmentId), HOLD);
    }

    public int deleteHolds(Integer appointmentId) {
        return jdbc.update("DELETE FROM giu_cho WHERE id_dat_lich = :id", params("id", appointmentId));
    }

    // ------------------------------------------------------------------------------------------------ tiến trình bước

    public Integer insertProgress(Integer recordId, StepRow step, String prerequisites, String state, Integer performedBy,
                                  LocalDateTime startedAt, LocalDateTime finishedAt, Integer labOrderId) {
        return insert("INSERT INTO tien_trinh_buoc (id_phieu_kham, id_buoc, thu_tu, loai, ten, bat_buoc, tien_quyet,"
                        + " id_nguon_luc_phong, id_nguon_luc_nhan_luc, trang_thai, nguoi_thuc_hien, bat_dau, ket_thuc, id_chi_dinh)"
                        + " VALUES (:rec, :step, :o, :t, :name, :req, :pre, :room, :staff, :state, :by, :start, :end, :lab)",
                new MapSqlParameterSource().addValue("rec", recordId).addValue("step", step.id()).addValue("o", step.order())
                        .addValue("t", step.type()).addValue("name", step.name()).addValue("req", step.required())
                        .addValue("pre", prerequisites).addValue("room", step.roomResourceId())
                        .addValue("staff", step.staffResourceId()).addValue("state", state).addValue("by", performedBy)
                        .addValue("start", startedAt).addValue("end", finishedAt).addValue("lab", labOrderId));
    }

    private static final String PROGRESS_COLUMNS = "SELECT t.id, t.id_phieu_kham, t.id_buoc, t.thu_tu, t.loai, t.ten, t.bat_buoc,"
            + " t.tien_quyet, t.id_nguon_luc_phong, t.id_nguon_luc_nhan_luc, t.trang_thai, t.nguoi_thuc_hien, t.bat_dau, t.ket_thuc,"
            + " t.ly_do_bo_qua, t.id_chi_dinh, t.version, u.name AS ten_nguoi FROM tien_trinh_buoc t"
            + " LEFT JOIN nguoi_dung u ON u.id_nguoi_dung = t.nguoi_thuc_hien";

    public List<ProgressRow> progressOf(Integer recordId) {
        return jdbc.query(PROGRESS_COLUMNS + " WHERE t.id_phieu_kham = :id ORDER BY t.thu_tu, t.id_buoc", params("id", recordId), PROGRESS);
    }

    /** Khóa mọi dòng tiến trình của phiếu theo id tăng dần (sau khóa phiếu; thứ tự phiếu → bước → chỉ định). */
    public List<ProgressRow> lockProgressOf(Integer recordId) {
        List<Integer> ids = jdbc.queryForList("SELECT id FROM tien_trinh_buoc WHERE id_phieu_kham = :id ORDER BY id",
                params("id", recordId), Integer.class);
        for (Integer id : ids) {
            jdbc.queryForList("SELECT id FROM tien_trinh_buoc WHERE id = :id FOR UPDATE", params("id", id), Integer.class);
        }
        return progressOf(recordId);
    }

    /** Dòng tiến trình gắn chỉ định (rỗng nếu chỉ định không thuộc bước gói). */
    public Optional<ProgressRow> progressOfLabOrder(Integer labOrderId) {
        return single(PROGRESS_COLUMNS + " WHERE t.id_chi_dinh = :id", params("id", labOrderId), PROGRESS);
    }

    /** D8-PKG-REVIEW3: bác sĩ đang/đã thực hiện (nhận) một chỉ định của phiếu. */
    public boolean isLabPerformer(Integer recordId, Integer doctorId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = :r AND id_bac_si_thuc_hien = :d",
                new MapSqlParameterSource().addValue("r", recordId).addValue("d", doctorId), Long.class);
        return n != null && n > 0;
    }

    /** Kết quả đối chiếu phân bổ bác sĩ ({@code phan_bo_bac_si}) với nhóm nhân lực của một bước. */
    public enum Allocation {
        /** Bác sĩ được phân bổ đúng nhóm nhân lực của bước ở khung giờ dự kiến của bước. */
        ASSIGNED,
        /** Bác sĩ được phân bổ sang nhóm nhân lực KHÁC ở khung giờ đó (và không vào nhóm của bước) → không nhận bước này. */
        ELSEWHERE,
        /** Không xác định được: bước không có nhóm nhân lực, hoặc bác sĩ chưa có phân bổ nào ở các khung đó. */
        UNKNOWN
    }

    /**
     * D8-PKG-REVIEW3B: nguồn phân công theo bước mà backend kiểm được. Khung giờ dự kiến của bước = giờ hẹn của lịch + offset của
     * bước ({@code buoc_goi.offset_phut}) kéo dài {@code thoi_luong_phut}, tách theo khung 30 phút ({@link PackageBuckets}). Phân bổ
     * là theo (bác sĩ, ngày, khung) → nhóm nhân lực; nhóm nhân lực của bước nằm ở dòng tiến trình. Kiểm TỪNG khung 30 phút trong
     * toàn bộ thời lượng: BẤT KỲ khung nào bác sĩ đã được phân bổ sang nhóm khác → {@link Allocation#ELSEWHERE} (bước dài 60 phút,
     * khung đầu đúng nhóm, khung sau khác nhóm → từ chối). Mọi khung đã phân bổ đều đúng nhóm → ASSIGNED; khung chưa phân bổ
     * không xét (không có phân bổ nào → UNKNOWN, giữ nhánh thiếu phân bổ hiện hành). Chỉ đọc.
     */
    public Allocation allocationOf(ProgressRow row, Integer doctorId) {
        if (row == null || row.staffResourceId() == null || doctorId == null) {
            return Allocation.UNKNOWN;
        }
        record Plan(LocalDate date, LocalTime arrival, int offset, int duration) {
        }
        Optional<Plan> plan = single("SELECT COALESCE(a.ngay_kham,DATE(r.ngay_kham)) AS ngay_kham, COALESCE(a.gio_kham,TIME(r.ngay_kham)) AS gio_kham, b.offset_phut, b.thoi_luong_phut FROM phieu_kham_benh r"
                        + " LEFT JOIN dat_lich_kham a ON a.id_dat_lich = r.id_dat_lich JOIN buoc_goi b ON b.id_buoc = :b WHERE r.id_phieu_kham = :r",
                params("r", row.recordId()).addValue("b", row.stepId()),
                (rs, i) -> new Plan(rs.getObject("ngay_kham", LocalDate.class), rs.getObject("gio_kham", LocalTime.class),
                        rs.getInt("offset_phut"), rs.getInt("thoi_luong_phut")));
        if (plan.isEmpty() || plan.get().date() == null) {
            return Allocation.UNKNOWN;
        }
        List<LocalTime> buckets = PackageBuckets.of(plan.get().arrival(), plan.get().offset(), plan.get().duration()).orElse(List.of());
        if (buckets.isEmpty()) {
            return Allocation.UNKNOWN;
        }
        // mỗi dòng = một khung đã phân bổ trong khoảng của bước (uk_phan_bo_bac_si_khung: một bác sĩ một nhóm mỗi khung)
        List<Integer> assigned = jdbc.queryForList("SELECT id_nguon_luc FROM phan_bo_bac_si WHERE id_bac_si = :d AND ngay = :n"
                        + " AND khung IN (:k)", params("d", doctorId).addValue("n", plan.get().date()).addValue("k", buckets), Integer.class);
        if (assigned.isEmpty()) {
            return Allocation.UNKNOWN;
        }
        return assigned.stream().allMatch(row.staffResourceId()::equals) ? Allocation.ASSIGNED : Allocation.ELSEWHERE;
    }

    /** D8-PKG-REVIEW3: các khoa có phòng thuộc một bước của phiếu (theo nguồn lực PHÒNG của dòng tiến trình). */
    public List<Integer> departmentsOfStepRooms(Integer recordId) {
        return jdbc.queryForList("SELECT DISTINCT p.id_khoa FROM tien_trinh_buoc t JOIN nguon_luc n ON n.id_nguon_luc = t.id_nguon_luc_phong"
                + " JOIN phong_kham p ON p.id_phong_kham = n.id_phong WHERE t.id_phieu_kham = :r AND p.id_khoa IS NOT NULL",
                params("r", recordId), Integer.class);
    }

    public boolean hasProgress(Integer recordId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM tien_trinh_buoc WHERE id_phieu_kham = :id", params("id", recordId), Long.class);
        return n != null && n > 0;
    }

    /** Chuyển trạng thái bước có điều kiện version (đã khóa); trả số dòng đổi. */
    public int updateProgress(Integer id, int expectedVersion, String state, Integer performedBy, LocalDateTime startedAt,
                              LocalDateTime finishedAt, String skipReason) {
        return jdbc.update("UPDATE tien_trinh_buoc SET trang_thai = :s, nguoi_thuc_hien = COALESCE(:by, nguoi_thuc_hien),"
                        + " bat_dau = COALESCE(bat_dau, :start), ket_thuc = :end, ly_do_bo_qua = :reason, version = version + 1"
                        + " WHERE id = :id AND version = :v",
                new MapSqlParameterSource().addValue("s", state).addValue("by", performedBy).addValue("start", startedAt)
                        .addValue("end", finishedAt).addValue("reason", skipReason).addValue("id", id).addValue("v", expectedVersion));
    }

    // ------------------------------------------------------------------------------------------------ điều chỉnh nguồn lực (V3)

    public void insertAdjustment(Integer appointmentId, Integer stepId, String type, Integer oldResource, Integer newResource,
                                 String reason, Integer approvedBy, LocalDateTime at) {
        jdbc.update("INSERT INTO dieu_chinh_nguon_luc (id_dat_lich, id_buoc, loai, id_nguon_luc_cu, id_nguon_luc_moi, ly_do,"
                        + " nguoi_duyet, thoi_diem) VALUES (:a, :s, :t, :o, :n, :r, :by, :at)",
                new MapSqlParameterSource().addValue("a", appointmentId).addValue("s", stepId).addValue("t", type)
                        .addValue("o", oldResource).addValue("n", newResource).addValue("r", reason).addValue("by", approvedBy)
                        .addValue("at", at));
    }

    /** Nguồn lực hiệu lực của (lịch, bước, loại): điều chỉnh mới nhất nếu có, ngược lại rỗng. */
    public Optional<Integer> adjustedResource(Integer appointmentId, Integer stepId, String type) {
        return single("SELECT id_nguon_luc_moi FROM dieu_chinh_nguon_luc WHERE id_dat_lich = :a AND id_buoc = :s AND loai = :t"
                        + " ORDER BY id DESC LIMIT 1", new MapSqlParameterSource().addValue("a", appointmentId).addValue("s", stepId)
                        .addValue("t", type), (rs, i) -> rs.getInt(1));
    }

    public int replaceHoldResource(Integer appointmentId, Integer stepId, Integer oldResource, Integer newResource) {
        return jdbc.update("UPDATE giu_cho SET id_nguon_luc = :n WHERE id_dat_lich = :a AND id_buoc = :s AND id_nguon_luc = :o",
                new MapSqlParameterSource().addValue("n", newResource).addValue("a", appointmentId).addValue("s", stepId)
                        .addValue("o", oldResource));
    }

    /** Chỉ định xét nghiệm của phiếu: id → id dịch vụ (đối chiếu liên kết bước–chỉ định). */
    public Map<Integer, Integer> labOrderServices(Integer recordId) {
        Map<Integer, Integer> result = new LinkedHashMap<>();
        jdbc.query("SELECT id_chi_dinh, id_dich_vu FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = :id ORDER BY id_chi_dinh",
                params("id", recordId), rs -> {
                    result.put(rs.getInt(1), integer(rs, "id_dich_vu"));
                });
        return result;
    }

    public record AppointmentRouting(Integer patientId, Integer slotId, Integer versionId) {
    }

    /** Định tuyến lịch đọc thường (không nạp entity trước khi khóa). */
    public Optional<AppointmentRouting> appointmentRouting(Integer appointmentId) {
        return single("SELECT id_benh_nhan, id_suat, id_phien_ban_goi FROM dat_lich_kham WHERE id_dat_lich = :id",
                params("id", appointmentId), (rs, i) -> new AppointmentRouting(integer(rs, "id_benh_nhan"),
                        integer(rs, "id_suat"), integer(rs, "id_phien_ban_goi")));
    }

    public List<Integer> allResourceIds() {
        return jdbc.getJdbcTemplate().queryForList("SELECT id_nguon_luc FROM nguon_luc ORDER BY id_nguon_luc", Integer.class);
    }

    public boolean hasRecordForAppointment(Integer appointmentId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_dat_lich = :id", params("id", appointmentId), Long.class);
        return n != null && n > 0;
    }

    /** Cột V2 của lịch (không ánh xạ entity): suất, phiên bản đã chốt, lý do hủy. */
    public record AppointmentPackageInfo(Integer slotId, Integer versionId, String cancelReason) {
    }

    public Optional<AppointmentPackageInfo> packageInfoOfAppointment(Integer appointmentId) {
        return single("SELECT id_suat, id_phien_ban_goi, ly_do_huy FROM dat_lich_kham WHERE id_dat_lich = :id", params("id", appointmentId),
                (rs, i) -> new AppointmentPackageInfo(integer(rs, "id_suat"), integer(rs, "id_phien_ban_goi"), rs.getString("ly_do_huy")));
    }

    public void setAppointmentPackage(Integer appointmentId, Integer slotId, Integer versionId) {
        jdbc.update("UPDATE dat_lich_kham SET id_suat = :s, id_phien_ban_goi = :v WHERE id_dat_lich = :id",
                new MapSqlParameterSource().addValue("s", slotId).addValue("v", versionId).addValue("id", appointmentId));
    }

    public void markAppointmentCancelled(Integer appointmentId, String reason, Integer by, LocalDateTime at) {
        jdbc.update("UPDATE dat_lich_kham SET ly_do_huy = :r, nguoi_huy = :by, thoi_diem_huy = :at WHERE id_dat_lich = :id",
                new MapSqlParameterSource().addValue("r", reason).addValue("by", by).addValue("at", at).addValue("id", appointmentId));
    }

    /** Version snapshot for a visit: appointment version, or the single immutable version referenced by its steps. */
    public Optional<Integer> packageVersionOfRecord(Integer recordId) {
        return single("SELECT COALESCE(a.id_phien_ban_goi, (SELECT MIN(b.id_phien_ban) FROM tien_trinh_buoc t"
                        + " JOIN buoc_goi b ON b.id_buoc=t.id_buoc JOIN phien_ban_goi v ON v.id_phien_ban=b.id_phien_ban"
                        + " WHERE t.id_phieu_kham=r.id_phieu_kham AND v.id_dich_vu=r.id_goi_kham"
                        + " HAVING COUNT(DISTINCT b.id_phien_ban)=1)) AS version_id FROM phieu_kham_benh r"
                        + " LEFT JOIN dat_lich_kham a ON a.id_dat_lich=r.id_dat_lich WHERE r.id_phieu_kham=:r",
                params("r", recordId), (rs, i) -> integer(rs, "version_id"));
    }

    public Optional<Integer> packageVersionOfAppointment(Integer appointmentId) {
        return single("SELECT id_phien_ban_goi FROM dat_lich_kham WHERE id_dat_lich = :id", params("id", appointmentId),
                (rs, i) -> integer(rs, "id_phien_ban_goi")).filter(java.util.Objects::nonNull);
    }

    // ------------------------------------------------------------------------------------------------ tiện ích

    private static MapSqlParameterSource params(String name, Object value) {
        return new MapSqlParameterSource(name, value);
    }

    private <T> Optional<T> single(String sql, MapSqlParameterSource params, RowMapper<T> mapper) {
        List<T> rows = jdbc.query(sql, params, mapper);
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
    }

    private Integer queryInt(String sql, MapSqlParameterSource params) {
        try {
            return jdbc.queryForObject(sql, params, Integer.class);
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private Integer insert(String sql, MapSqlParameterSource params) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(sql, params, keys, new String[]{"GENERATED_KEY"});
        Number key = keys.getKey();
        return key == null ? null : key.intValue();
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Boolean bool(ResultSet rs, String column) throws SQLException {
        boolean value = rs.getBoolean(column);
        return rs.wasNull() ? null : value;
    }
}
