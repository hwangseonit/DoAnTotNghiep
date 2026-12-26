package com.dcm.demo.service.booking;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.RelationshipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Quyền đặt lịch cho một hồ sơ bệnh nhân, dùng chung cho nhánh bác sĩ và nhánh dịch vụ.
 * Lễ tân/Admin được đặt thay; bệnh nhân chỉ đặt cho hồ sơ có liên kết đã xác thực (verified = TRUE);
 * các vai trò khác (kể cả bác sĩ) bị từ chối.
 */
@Component
@RequiredArgsConstructor
public class BookingPatientAccess {
    private final RelationshipRepository relationshipRepository;

    public void authorize(User actor, Integer patientId) {
        switch (actor.getRole()) {
            case LE_TAN, ADMIN -> {
            }
            case BENH_NHAN -> {
                if (!hasVerifiedLink(actor, patientId)) {
                    throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
                }
            }
            default -> throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }
    }

    /**
     * CODEX-REVIEW-FIX: dùng cho các API ĐỌC lịch (GET /appointments/{id}, check-payment), theo chính sách quyền đọc hiện hành
     * ({@code MedicalRecordAccess.hasVerifiedLink}): có ÍT NHẤT MỘT liên kết đã xác thực giữa tài khoản và hồ sơ. Không đòi đúng
     * một dòng như {@link #hasVerifiedLink} (truy vấn đó ném lỗi khi cặp tài khoản–hồ sơ có liên kết trùng).
     */
    public boolean hasAnyVerifiedLink(User actor, Integer patientId) {
        return patientId != null && relationshipRepository.existsByPatientIdAndUserIdAndVerifiedTrue(patientId, actor.getId());
    }

    /** Tài khoản có liên kết ĐÃ XÁC THỰC (verified = TRUE) với hồ sơ bệnh nhân. Chỉ là sự kiện liên kết, không tự cấp quyền. */
    public boolean hasVerifiedLink(User actor, Integer patientId) {
        return patientId != null && relationshipRepository.findByPatientIdAndUserId(patientId, actor.getId())
                .filter(r -> Boolean.TRUE.equals(r.getVerified()))
                .isPresent();
    }
}
