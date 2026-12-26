package com.dcm.demo.service.medical;

import com.dcm.demo.dto.request.PatientRequest;
import com.dcm.demo.dto.response.PatientResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.interfaces.PatientService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

/**
 * MEDICAL-WORKFLOW-1: bảo vệ các đường tạo/sửa bệnh nhân có thể thay đổi căn cứ sở hữu (liên kết, số điện thoại).
 * <ul>
 *   <li>{@code POST /api/patients} (tạo bệnh nhân kèm tài khoản theo SĐT/SĐT người thân, liên kết verified): chỉ
 *       ADMIN/LE_TAN. Đăng ký nội bộ ({@code /api/auth/register}) không đi qua đây và không bị chặn.</li>
 *   <li>{@code POST /api/patients/relationships}: tài khoản bệnh nhân; luôn tạo hồ sơ MỚI (bỏ id client).</li>
 *   <li>{@code PUT /api/patients}: nhân viên sửa như cũ; bệnh nhân chỉ sửa hồ sơ có liên kết verified với mình và
 *       KHÔNG đổi SĐT (SĐT là căn cứ tìm hồ sơ của tài khoản).</li>
 *   <li>{@code DELETE /api/patients/{id}} (fix1): ADMIN/LE_TAN, chỉ hồ sơ chưa có phiếu khám.</li>
 * </ul>
 * {@code verified = true} là trạng thái đang lưu, không tự chứng minh danh tính; gói này không xác minh lại dữ liệu cũ.
 */
@Service
@RequiredArgsConstructor
public class PatientOwnershipGuard {
    private final MedicalRecordAccess access;
    private final PatientRepository patients;
    private final PatientService patientService;
    private final RowLocks locks;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PatientResponse create(PatientRequest request) {
        access.requireStaff(ErrorCode.PATIENT_FORBIDDEN);
        if (request == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        request.setId(null);
        return patientService.create(request);
    }

    @Transactional
    public PatientResponse addRelationship(PatientRequest request) {
        User actor = access.actor();
        if (actor.getRole() != User.Role.BENH_NHAN) {
            throw new AppException(ErrorCode.PATIENT_FORBIDDEN);
        }
        if (request == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        request.setId(null);
        return patientService.addRelationship(request);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PatientResponse update(PatientRequest request) {
        User actor = access.actor();
        if (request == null || request.getId() == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        if (MedicalRecordAccess.isStaff(actor)) {
            return patientService.update(request);
        }
        if (actor.getRole() != User.Role.BENH_NHAN || !access.hasVerifiedLink(actor, request.getId())) {
            throw new AppException(ErrorCode.PATIENT_FORBIDDEN);
        }
        Patient current = patients.findById(request.getId())
                .orElseThrow(() -> new AppException(ErrorCode.PATIENT_FORBIDDEN));
        // fix1: so khớp TUYỆT ĐỐI với SĐT đang lưu — mọi giá trị khác (kể cả "", khoảng trắng, có khoảng trắng đầu/cuối)
        // bị từ chối trước khi vào service (service coi chuỗi không rỗng khác SĐT cũ là đổi SĐT và sửa tài khoản liên quan).
        // Vắng/NULL: giữ SĐT hiện tại bằng dữ liệu server, không đi vào nhánh đổi SĐT/tài khoản.
        String phone = request.getPhone();
        if (phone == null) {
            request.setPhone(current.getPhone());
        } else if (!phone.equals(current.getPhone())) {
            throw new AppException(ErrorCode.PATIENT_PHONE_LOCKED);
        }
        return patientService.update(request);
    }

    /**
     * fix1: {@code DELETE /api/patients/{id}} chỉ ADMIN/LE_TAN đang hoạt động (cùng nhóm được tạo hồ sơ). Chỉ xóa hồ sơ
     * CHƯA phát sinh phiếu khám (sửa hồ sơ tạo nhầm); bệnh nhân đã có phiếu → 409 (entity cascade sẽ xóa cả phiếu).
     * Chống đua kiểm–xóa: khóa dòng bệnh nhân trước, đếm phiếu bằng đọc khóa (thấy phiếu đã commit mới nhất và chặn chèn
     * phiếu mới cho bệnh nhân này tới khi xong); tạo phiếu trực tiếp cũng khóa bệnh nhân trước. FK không thay guard.
     */
    @Transactional
    public void delete(Integer id) {
        access.requireStaff(ErrorCode.PATIENT_FORBIDDEN);
        Patient patient = id == null ? null : locks.patient(id);
        if (patient == null) {
            throw new AppException(ErrorCode.MR_PATIENT_NOT_FOUND);
        }
        if (locks.recordCountOfPatient(id) > 0) {
            throw new AppException(ErrorCode.PATIENT_HAS_RECORDS);
        }
        patientService.delete(id);
    }
}
