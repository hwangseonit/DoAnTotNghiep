package com.dcm.demo.service.pkg;

import com.dcm.demo.service.pkg.PackageStore.PackageRow;
import com.dcm.demo.service.pkg.PackageStore.StepRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Đọc danh mục gói (hợp đồng mục 14; API chốt cho A mục 2): {@code PackageDto} và trường gói của chi tiết dịch vụ. Đọc trực
 * tiếp DB ở mỗi request (không qua cache healthPlans2 30 phút) để trạng thái bán, version và bước không cũ.
 */
@Service
@RequiredArgsConstructor
public class PackageCatalogQuery {
    /** Cờ D8-PKG (mặc định TẮT): tắt thì không chạm bảng/cột V2, backend chạy được trên schema chưa áp migration. */
    @org.springframework.beans.factory.annotation.Value("${pk.d8pkg.enabled:false}")
    private boolean d8pkgEnabled;

    public record StepView(Integer id, int order, String type, String name, boolean required, String roomNumber,
                           String roomName, int offsetMinutes, int durationMinutes, List<Integer> prerequisiteStepIds,
                           Integer roomResourceId, Integer staffResourceId) {
    }

    /** {@code version} = phiên bản bản ghi gói (expectedVersion của bật/tắt bán); {@code price} = giá phiên bản hiện hành. */
    /** Thành phần xét nghiệm của gói = dịch vụ xét nghiệm của các bước (cùng dữ liệu với quy trình), theo thứ tự bước. */
    public record ComponentView(Integer serviceId, String code, String name, String type, BigDecimal price, String roomNumber,
                                String roomName) {
    }

    /**
     * Một nguồn dữ liệu cho cả API Gói khám và API Dịch vụ y tế: tên, mã, giá (phiên bản hiện hành), phòng gói, thành phần,
     * quy trình (steps) và trạng thái mở bán. {@code active} = dịch vụ đang hoạt động; {@code roomNumber/roomName/components}
     * thêm ở cuối (additive).
     */
    public record PackageDto(Integer id, String code, String name, BigDecimal price, String description, String type,
                             boolean salesOpen, int version, Integer versionId, List<StepView> steps, boolean active,
                             String roomNumber, String roomName, List<ComponentView> components) {
    }

    private final PackageStore store;
    private final JdbcTemplate jdbcTemplate;
    private final PlatformTransactionManager transactionManager;

    /** Trường gói gộp vào GET /api/services/optional/{id}; dịch vụ không phải gói: salesOpen/version/versionId null, steps rỗng. */
    public Map<String, Object> packageFields(Integer serviceId) {
        if (!d8pkgEnabled) {
            return new LinkedHashMap<>(); // D8-PKG tắt: chi tiết dịch vụ giữ nguyên như trước (không thêm trường gói)
        }
        return read(() -> {
            Map<String, Object> fields = new LinkedHashMap<>();
            Optional<PackageDto> dto = build(serviceId);
            fields.put("salesOpen", dto.map(PackageDto::salesOpen).orElse(null));
            fields.put("versionId", dto.map(PackageDto::versionId).orElse(null));
            fields.put("version", dto.map(PackageDto::version).orElse(null));
            fields.put("steps", dto.map(PackageDto::steps).orElse(List.of()));
            fields.put("onlinePackage", dto.isPresent());
            dto.ifPresent(d -> fields.putAll(serviceViewFields(d)));
            return fields;
        });
    }

    /**
     * Trường ghi đè/bổ sung vào mục của API Dịch vụ y tế cho gói đặt online để hai API cùng dữ liệu: giá phiên bản hiện hành,
     * phòng gói, thành phần ({@code subPlans}), quy trình, trạng thái mở bán. Gói không phải gói online không dùng hàm này.
     */
    public static Map<String, Object> serviceViewFields(PackageDto d) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("onlinePackage", true);
        fields.put("price", d.price());
        fields.put("salesOpen", d.salesOpen());
        fields.put("versionId", d.versionId());
        fields.put("version", d.version());
        fields.put("steps", d.steps());
        if (d.roomNumber() != null) {
            fields.put("roomNumber", d.roomNumber());
            fields.put("roomName", d.roomName());
        }
        List<Map<String, Object>> subPlans = new ArrayList<>();
        for (ComponentView c : d.components()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.serviceId());
            m.put("code", c.code());
            m.put("name", c.name());
            m.put("price", c.price());
            m.put("type", c.type());
            if (c.roomNumber() != null) {
                m.put("roomNumber", c.roomNumber());
                m.put("roomName", c.roomName());
            }
            subPlans.add(m);
        }
        fields.put("subPlans", subPlans);
        return fields;
    }

    public Optional<PackageDto> packageDto(Integer packageId) {
        return read(() -> build(packageId));
    }

    /** Các gói đặt trực tuyến (dịch vụ DICH_VU có phiên bản hiện hành), theo id. */
    public List<PackageDto> packages() {
        if (!d8pkgEnabled) {
            return List.of();
        }
        return read(() -> {
            List<PackageDto> result = new ArrayList<>();
            for (Integer id : jdbcTemplate.queryForList("SELECT id_dich_vu FROM dich_vu_kham WHERE id_phien_ban_hien_hanh IS NOT NULL"
                    + " AND loai = 'DICH_VU' ORDER BY id_dich_vu", Integer.class)) {
                build(id).ifPresent(result::add);
            }
            return result;
        });
    }

    /** Dựng trong transaction hiện hành của caller (dùng được cả trong lệnh ghi). */
    Optional<PackageDto> build(Integer packageId) {
        PackageRow pkg = store.findPackage(packageId).filter(PackageRow::isOnlinePackage).orElse(null);
        if (pkg == null) {
            return Optional.empty();
        }
        BigDecimal price = store.findVersion(pkg.currentVersionId()).map(PackageStore.VersionRow::price).orElse(null);
        String description = jdbcTemplate.query("SELECT mo_ta FROM dich_vu_kham WHERE id_dich_vu = ?",
                rs -> rs.next() ? rs.getString(1) : null, packageId);
        Map<Integer, List<Integer>> prerequisites = store.prerequisites(pkg.currentVersionId());
        List<StepView> steps = new ArrayList<>();
        for (StepRow s : store.steps(pkg.currentVersionId())) {
            PackageStore.RoomInfo room = store.roomOf(s.roomResourceId()).orElse(new PackageStore.RoomInfo(null, null));
            steps.add(new StepView(s.id(), s.order(), s.type(), s.name(), s.required(), room.roomNumber(), room.roomName(),
                    s.offsetMinutes(), s.durationMinutes(), List.copyOf(prerequisites.getOrDefault(s.id(), List.of())),
                    s.roomResourceId(), s.staffResourceId()));
        }
        String[] room = new String[2];
        jdbcTemplate.query("SELECT p.so_phong, p.ten_phong_kham FROM dich_vu_kham d JOIN phong_kham p ON p.id_phong_kham = d.id_phong"
                + " WHERE d.id_dich_vu = ?", rs -> {
            room[0] = rs.getString(1);
            room[1] = rs.getString(2);
        }, packageId);
        List<ComponentView> components = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (StepRow s : store.steps(pkg.currentVersionId())) {
            if (s.labServiceId() == null || !seen.add(s.labServiceId())) {
                continue;
            }
            jdbcTemplate.query("SELECT d.id_dich_vu, d.ma_dich_vu, d.ten_dich_vu, d.loai, d.gia, p.so_phong, p.ten_phong_kham FROM dich_vu_kham d"
                    + " LEFT JOIN phong_kham p ON p.id_phong_kham = d.id_phong WHERE d.id_dich_vu = ?", rs -> {
                components.add(new ComponentView(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBigDecimal(5),
                        rs.getString(6), rs.getString(7)));
            }, s.labServiceId());
        }
        return Optional.of(new PackageDto(pkg.id(), pkg.code(), pkg.name(), price, description, pkg.type(),
                Boolean.TRUE.equals(pkg.salesOpen()), pkg.version(), pkg.currentVersionId(), List.copyOf(steps),
                Boolean.TRUE.equals(pkg.status()), room[0], room[1], List.copyOf(components)));
    }

    private <T> T read(java.util.function.Supplier<T> work) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setName("package-catalog-read");
        return template.execute(status -> work.get());
    }
}
