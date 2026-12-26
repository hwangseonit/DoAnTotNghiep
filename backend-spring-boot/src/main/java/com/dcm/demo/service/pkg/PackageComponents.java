package com.dcm.demo.service.pkg;

import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.MedicalRecord;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Thành phần và khoa phụ trách của GÓI KHÁM đặt như dịch vụ thường (D8-PKG đơn giản).
 * <p>
 * Nguồn cấu hình là phiên bản hiện hành của gói ({@code phien_ban_goi}/{@code buoc_goi}), vì gói 3 và gói 6 không có dòng
 * {@code chi_tiet_dich_vu} cũ. D8-PKG tắt ({@code pk.d8pkg.enabled=false}, mặc định) → không đụng bảng V2, mọi hàm trả rỗng và nơi
 * gọi dùng cấu hình gói cũ.
 */
@Component
@RequiredArgsConstructor
public class PackageComponents {
    private final PackageStore store;
    @Value("${pk.d8pkg.enabled:false}")
    private boolean d8pkgEnabled;

    /**
     * Thành phần của dòng gói theo phiên bản ĐÃ CHỐT trên lịch của phiếu, dùng cho cả chi tiết phiếu và kiểm tra xóa chỉ định.
     * <ul>
     *   <li>Phiếu có lịch đã chốt phiên bản và phiên bản đó thuộc đúng gói {@code plan}: trả danh sách xét nghiệm của ĐÚNG phiên bản
     *       đó, KỂ CẢ khi rỗng (phiên bản không có xét nghiệm thì không thành phần nào được coi là thuộc gói; không rơi về cấu hình cũ).
     *       Admin đổi phiên bản hiện hành sau khi đặt không làm đổi thành phần của lịch cũ.</li>
     *   <li>Phiếu thiếu versionId (phiếu cũ, tạo tại quầy) hoặc dòng gói khác của hóa đơn: rỗng → nơi gọi dùng cấu hình thành phần
     *       cũ ({@code chi_tiet_dich_vu}).</li>
     * </ul>
     * D8-PKG tắt: luôn rỗng (không đụng bảng V2).
     */
    public Optional<List<Integer>> labServiceIds(HealthPlan plan, MedicalRecord record) {
        if (!d8pkgEnabled || plan == null || plan.getId() == null || plan.getType() != HealthPlan.ServiceType.DICH_VU
                || record == null) {
            return Optional.empty();
        }
        Integer locked = record.getAppointment() == null ? store.packageVersionOfRecord(record.getId()).orElse(null)
                : store.packageVersionOfAppointment(record.getAppointment().getId()).orElse(null);
        if (locked == null || !store.findVersion(locked).map(v -> plan.getId().equals(v.packageId())).orElse(false)) {
            return Optional.empty();
        }
        return Optional.of(store.labServicesOfVersion(locked));
    }

    /** Gói không có phòng cấp gói có bước KHAM bắt buộc ở khoa này (phiếu chung của khoa); rỗng khi D8-PKG tắt. */
    public List<Integer> packagesOfExamDepartment(Integer departmentId) {
        return !d8pkgEnabled || departmentId == null ? List.of() : store.packageIdsOfExamDepartment(departmentId);
    }
}
