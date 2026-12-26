package com.dcm.demo.service.pkg;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.service.booking.BookingPatientAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * D8-PKG-STEPS-SIMPLE / REVIEW3: quyền XEM tiến trình một phiếu gói — dùng chung cho REST ({@code GET /steps},
 * {@code GET /package-records}) và đăng ký WebSocket {@code /topic/package-records/{id}}. BN: hồ sơ có liên kết đã xác thực;
 * LT, AD: tất cả. BS theo PHÂN CÔNG THỰC TẾ (không còn "mọi bác sĩ xem hàng chờ"): bác sĩ được giao phiếu; HOẶC bác sĩ đã nhận một
 * chỉ định của phiếu (vẫn xem được khi phiếu đã giao người khác); HOẶC phiếu chưa giao và bác sĩ cùng khoa với phòng gói hoặc
 * phòng của một bước. Bác sĩ khoa khác, vai trò khác, phiếu không phải phiếu gói: STEP_403 / STEP_404. Chỉ đọc.
 */
@Component
@RequiredArgsConstructor
public class PackageRecordAccess {
    public record Route(Integer appointmentId, int patientId, Integer doctorId, Integer packageId) {
    }

    private final PackageStore store;
    private final BookingPatientAccess patientAccess;
    private final JdbcTemplate jdbcTemplate;

    public Route requireRead(User actor, Integer recordId) {
        // D8-PKG-REVIEW3B-FIX2: cùng quy tắc "tài khoản đang hoạt động" của BookingActorResolver/MedicalRecordAccess: status=false
        // hoặc NULL → từ chối (đăng ký mới và mọi khung gửi ra cho phiên đã đăng ký, qua PackageOutboundGuard)
        if (actor == null || !Boolean.TRUE.equals(actor.getStatus())) {
            throw new AppException(ErrorCode.STEP_FORBIDDEN);
        }
        Route row = jdbcTemplate.query("SELECT r.id_dat_lich, r.id_benh_nhan, r.id_bac_si, COALESCE(a.id_dich_vu_kham,r.id_goi_kham) AS package_id FROM phieu_kham_benh r"
                        + " LEFT JOIN dat_lich_kham a ON a.id_dat_lich=r.id_dat_lich AND a.id_benh_nhan=r.id_benh_nhan"
                        + " WHERE r.id_phieu_kham=? AND (a.id_phien_ban_goi IS NOT NULL OR (r.id_dat_lich IS NULL AND EXISTS"
                        + " (SELECT 1 FROM phien_ban_goi v WHERE v.id_dich_vu=r.id_goi_kham)))",
                rs -> rs.next() ? new Route(rs.getObject(1, Integer.class), rs.getInt(2), rs.getObject(3, Integer.class), rs.getObject(4, Integer.class)) : null,
                recordId);
        if (row == null) {
            throw new AppException(ErrorCode.STEP_NOT_FOUND);
        }
        switch (actor.getRole()) {
            case LE_TAN, ADMIN -> {
            }
            case BAC_SI -> {
                PackageStore.DoctorInfo doctor = store.doctorOfUser(actor.getId()).filter(PackageStore.DoctorInfo::active)
                        .orElseThrow(() -> new AppException(ErrorCode.STEP_FORBIDDEN));
                if (!doctorMayView(doctor, recordId, row)) {
                    throw new AppException(ErrorCode.STEP_FORBIDDEN);
                }
            }
            case BENH_NHAN -> {
                if (!patientAccess.hasAnyVerifiedLink(actor, row.patientId())) {
                    throw new AppException(ErrorCode.STEP_FORBIDDEN);
                }
            }
            default -> throw new AppException(ErrorCode.STEP_FORBIDDEN);
        }
        return row;
    }

    /** Không ném lỗi: dùng để lọc danh sách. */
    public boolean canRead(User actor, Integer recordId) {
        try {
            requireRead(actor, recordId);
            return true;
        } catch (AppException e) {
            return false;
        }
    }

    private boolean doctorMayView(PackageStore.DoctorInfo doctor, Integer recordId, Route row) {
        if (row.doctorId() != null && row.doctorId().equals(doctor.id())) {
            return true;
        }
        if (store.isLabPerformer(recordId, doctor.id())) {
            return true;
        }
        if (row.doctorId() != null) {
            return false;   // đã giao bác sĩ khác và mình không phải người thực hiện
        }
        Integer packageDepartment = row.packageId() == null ? null : store.departmentOfService(row.packageId()).orElse(null);
        return (packageDepartment != null && Objects.equals(packageDepartment, doctor.departmentId()))
                || store.departmentsOfStepRooms(recordId).contains(doctor.departmentId());
    }
}
