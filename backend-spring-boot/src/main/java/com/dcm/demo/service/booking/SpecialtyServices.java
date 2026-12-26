package com.dcm.demo.service.booking;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Dịch vụ KHÁM CHUYÊN KHOA đặt trực tuyến (đặt lịch theo dịch vụ, mỗi dịch vụ gắn một phòng thuộc một khoa; bác sĩ cùng khoa nhận
 * phiếu chung). Quy tắc nghiệp vụ đã chốt 11/11/2026:
 * <ul>
 *   <li>Dịch vụ khám chuyên khoa = dịch vụ loại DICH_VU đang hoạt động, CÓ phòng, KHÔNG có thành phần
 *       ({@code chi_tiet_dich_vu}), KHÔNG có phiên bản gói hiện hành (gói khám đi nhánh gói), không phải KB001.</li>
 *   <li>Mở đặt trực tuyến theo TỪNG dịch vụ bằng cờ {@code dich_vu_kham.dang_ban} (mặc định đóng: NULL/0). Chỉ admin bật/tắt.</li>
 *   <li>Từ 14/11/2026 (quyết định người dùng): XÉT NGHIỆM LẺ (XET_NGHIEM) cũng đặt trực tuyến qua đường này, cùng quy tắc (có phòng,
 *       không thành phần, mở theo từng xét nghiệm, mặc định đóng); tiếp nhận tạo thêm chỉ định xét nghiệm như phiếu tạo tại quầy.
 *       Gói cũ có thành phần vẫn KHÔNG mở qua đường này.</li>
 *   <li>Thu tiền mặt tại quầy khi tiếp nhận (một phiếu, một hóa đơn theo giá chốt lúc đặt).</li>
 * </ul>
 * Loại CHUYEN_KHOA CHƯA mở ở đợt này (review 13/11/2026): bộ kiểm đặt lịch chung ({@link ServiceSlotPolicy#BOOKABLE_TYPES}) chỉ nhận
 * DICH_VU/XET_NGHIEM, và tiếp nhận tại quầy của CHUYEN_KHOA tạo chỉ định theo giá danh mục và cần KB001; mở loại này là bước riêng.
 * Cột {@code dang_ban} có từ migration V2 của D8-PKG, nên tính năng chỉ bật khi {@code pk.d8pkg.enabled=true}; tắt thì mọi hàm coi
 * như không có dịch vụ chuyên khoa nào (hành vi cũ: đặt theo dịch vụ đóng).
 */
@Component
public class SpecialtyServices {
    static final Set<String> TYPES = Set.of(HealthPlan.ServiceType.DICH_VU.name(), HealthPlan.ServiceType.XET_NGHIEM.name());
    private static final String COLUMNS = "SELECT d.id_dich_vu, d.ma_dich_vu, d.ten_dich_vu, d.loai, d.gia, d.mo_ta, d.trang_thai, d.dang_ban,"
            + " d.id_phong, d.id_phien_ban_hien_hanh, d.version_goi, p.so_phong, p.ten_phong_kham, k.ten_khoa,"
            + " (SELECT COUNT(*) FROM chi_tiet_dich_vu c WHERE c.id_goi_kham = d.id_dich_vu) AS so_thanh_phan"
            + " FROM dich_vu_kham d LEFT JOIN phong_kham p ON p.id_phong_kham = d.id_phong LEFT JOIN khoa_bac_si k ON k.id_khoa = p.id_khoa";

    private final NamedParameterJdbcTemplate jdbc;
    private final BookingActorResolver actorResolver;
    private final PlatformTransactionManager transactionManager;

    public SpecialtyServices(org.springframework.jdbc.core.JdbcTemplate jdbcTemplate, BookingActorResolver actorResolver,
                             PlatformTransactionManager transactionManager) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
        this.actorResolver = actorResolver;
        this.transactionManager = transactionManager;
    }
    @Value("${pk.d8pkg.enabled:false}")
    private boolean enabled;

    public record Row(Integer id, String code, String name, String type, BigDecimal price, String description, boolean active,
                      boolean salesOpen, Integer roomId, Integer currentVersionId, int version, String roomNumber, String roomName,
                      String departmentName, int components) {
        /** Có đủ điều kiện là dịch vụ khám chuyên khoa (chưa xét đang bán). */
        public boolean isSpecialty() {
            // Set.of(...).contains(null) ném NullPointerException: loại NULL (schema cho phép) phải bị loại trước
            return type != null && TYPES.contains(type) && active && roomId != null && currentVersionId == null && components == 0
                    && !HealthPlan.isExamFeeCode(code);
        }
    }

    /** Thông tin công khai của một dịch vụ khám chuyên khoa (danh mục cho trang đặt lịch). */
    /** {@code type}: DICH_VU (khám theo dịch vụ) hoặc XET_NGHIEM (xét nghiệm lẻ), để giao diện tách hai nhóm. */
    public record View(Integer id, String code, String name, String type, BigDecimal price, String description, String roomNumber,
                       String roomName, String departmentName, boolean salesOpen, int version) {
    }

    public boolean enabled() {
        return enabled;
    }

    public Optional<Row> find(Integer id) {
        return query(COLUMNS + " WHERE d.id_dich_vu = :id", id);
    }

    /** Đọc dưới khóa chia sẻ dòng dịch vụ (caller đã/đang ở trong transaction). */
    Optional<Row> lockShared(Integer id) {
        return query(COLUMNS + " WHERE d.id_dich_vu = :id FOR SHARE", id);
    }

    /**
     * Lịch đã được tiếp nhận theo đường khám chuyên khoa: không bác sĩ, không phiên bản gói, có phiếu PKL{id} trỏ đúng dịch vụ của lịch.
     * Căn cứ lịch sử ổn định, KHÔNG phụ thuộc cấu hình hiện tại của dịch vụ (dịch vụ có thể đã được chuyển thành gói sau đó) để đọc lại
     * kết quả và trả EXISTING khi tiếp nhận lặp. Tính năng tắt → false.
     */
    public boolean receivedAsSpecialty(Integer appointmentId) {
        if (!enabled || appointmentId == null) {
            return false;
        }
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham a JOIN phieu_kham_benh r ON r.id_dat_lich = a.id_dat_lich"
                + " WHERE a.id_dat_lich = :id AND a.id_bac_si IS NULL AND a.id_phien_ban_goi IS NULL AND r.id_goi_kham = a.id_dich_vu_kham"
                + " AND r.ma_phieu_kham = CONCAT('PKL', a.id_dat_lich)", new MapSqlParameterSource("id", appointmentId), Long.class);
        return n != null && n > 0;
    }

    /**
     * Lịch đã được HỦY bằng lệnh hủy theo dịch vụ (`POST /api/appointments/{id}/cancel`): trạng thái HUY, không bác sĩ, không phiên bản gói và
     * có dấu vết `thoi_diem_huy` mà chỉ lệnh hủy đó ghi. Căn cứ lịch sử ổn định như {@link #receivedAsSpecialty}, để gửi lại lệnh hủy (mất phản
     * hồi) vẫn trả EXISTING kể cả khi dịch vụ đã được chuyển thành gói sau đó. Tính năng tắt → false.
     */
    public boolean cancelledAsService(Integer appointmentId) {
        if (!enabled || appointmentId == null) {
            return false;
        }
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM dat_lich_kham a WHERE a.id_dat_lich = :id AND a.trang_thai = 'HUY'"
                + " AND a.id_bac_si IS NULL AND a.id_phien_ban_goi IS NULL AND a.thoi_diem_huy IS NOT NULL",
                new MapSqlParameterSource("id", appointmentId), Long.class);
        return n != null && n > 0;
    }

    /** Đọc nhanh, không khóa: dịch vụ này là dịch vụ khám chuyên khoa (dù đang đóng hay mở). Tính năng tắt → false. */
    public boolean isSpecialty(Integer serviceId) {
        return enabled && serviceId != null && serviceId > 0 && find(serviceId).map(Row::isSpecialty).orElse(false);
    }

    /**
     * Kiểm tra đang bán của dịch vụ chuyên khoa, dùng ở POST đặt lịch (sau khi đã khóa dịch vụ) và ở GET giờ khả dụng.
     * Không phải dịch vụ chuyên khoa hoặc tính năng tắt → không làm gì (nhánh khác tự quyết định). Đóng bán → APPT_409_SERVICE_NOT_ON_SALE.
     */
    public void requireOnSale(Integer serviceId) {
        if (!enabled || serviceId == null) {
            return;
        }
        Row row = find(serviceId).orElse(null);
        if (row != null && row.isSpecialty() && !row.salesOpen()) {
            throw new AppException(ErrorCode.SERVICE_NOT_ON_SALE);
        }
    }

    /** Danh mục dịch vụ khám chuyên khoa (cả đang mở và đang đóng, để trang đặt lịch hiện trạng thái), theo khoa rồi tên. */
    public List<View> catalog() {
        if (!enabled) {
            return List.of();
        }
        return jdbc.query(COLUMNS + " ORDER BY k.ten_khoa, d.ten_dich_vu", new MapSqlParameterSource(), (rs, i) -> row(rs))
                .stream().filter(Row::isSpecialty).map(SpecialtyServices::view).toList();
    }

    /**
     * Admin bật/tắt đặt trực tuyến một dịch vụ khám chuyên khoa (khóa EXCLUSIVE dòng dịch vụ, kiểm phiên bản lạc quan
     * {@code version_goi}). Gói khám, xét nghiệm, dịch vụ không phòng/có thành phần, KB001 → ADM_400_REQUEST.
     * Lệnh lặp cùng trạng thái trả hiện trạng, không tăng phiên bản.
     */
    public View setSales(Integer serviceId, Boolean salesOpen, Integer expectedVersion) {
        return BookingTransactions.run(transactionManager, "admin-specialty-sales", () -> {
            User actor = actorResolver.requireActor();
            if (actor.getRole() != User.Role.ADMIN) {
                throw new AppException(ErrorCode.ADM_FORBIDDEN);
            }
            if (!enabled || serviceId == null || salesOpen == null || expectedVersion == null) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            Row row = query(COLUMNS + " WHERE d.id_dich_vu = :id FOR UPDATE", serviceId)
                    .filter(Row::isSpecialty).orElseThrow(() -> new AppException(ErrorCode.ADM_REQUEST_INVALID));
            if (row.salesOpen() == salesOpen) {
                return view(row);
            }
            if (row.version() != expectedVersion) {
                throw new AppException(ErrorCode.ADM_STALE);
            }
            if (salesOpen && (row.price() == null || row.price().signum() < 0)) {
                throw new AppException(ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
            }
            jdbc.update("UPDATE dich_vu_kham SET dang_ban = :s, version_goi = version_goi + 1 WHERE id_dich_vu = :id",
                    new MapSqlParameterSource().addValue("s", salesOpen).addValue("id", serviceId));
            return view(find(serviceId).orElseThrow());
        });
    }

    private Optional<Row> query(String sql, Integer id) {
        if (!enabled || id == null) {
            return Optional.empty();
        }
        List<Row> rows = jdbc.query(sql, new MapSqlParameterSource("id", id), (rs, i) -> row(rs));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
        Object room = rs.getObject("id_phong");
        Object version = rs.getObject("id_phien_ban_hien_hanh");
        return new Row(rs.getInt("id_dich_vu"), rs.getString("ma_dich_vu"), rs.getString("ten_dich_vu"), rs.getString("loai"),
                rs.getBigDecimal("gia"), rs.getString("mo_ta"), rs.getBoolean("trang_thai"), rs.getBoolean("dang_ban"),
                room == null ? null : ((Number) room).intValue(), version == null ? null : ((Number) version).intValue(),
                rs.getInt("version_goi"), rs.getString("so_phong"), rs.getString("ten_phong_kham"), rs.getString("ten_khoa"),
                rs.getInt("so_thanh_phan"));
    }

    private static View view(Row r) {
        return new View(r.id(), r.code(), r.name(), r.type(), r.price(), r.description(), r.roomNumber(), r.roomName(), r.departmentName(),
                r.salesOpen(), r.version());
    }

}
