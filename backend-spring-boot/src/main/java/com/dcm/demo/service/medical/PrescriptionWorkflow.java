package com.dcm.demo.service.medical;

import com.dcm.demo.dto.request.PresDetailRequest;
import com.dcm.demo.dto.request.PrescriptionRequest;
import com.dcm.demo.dto.response.PreDetailResponse;
import com.dcm.demo.dto.response.PrescriptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Prescription;
import com.dcm.demo.model.PrescriptionDetail;
import com.dcm.demo.model.User;
import com.dcm.demo.service.interfaces.PrescriptionService;
import com.dcm.demo.service.medical.MedicalRecordAccess.View;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * MEDICAL-WORKFLOW-1: đơn thuốc là nội dung chuyên môn của phiếu. Đọc theo quyền đọc phiếu (người đọc PUBLISHED chỉ thấy
 * khi phiếu HOAN_THANH; trước đó trả như "chưa có đơn"). Ghi: bác sĩ được phân công, phiếu DANG_KHAM/CHO_XET_NGHIEM.
 * <p>fix1 — phiếu cha lấy bằng projection từ bản ghi đang lưu (đơn → phiếu; chi tiết → đơn → phiếu) mà không hydrate
 * entity; khóa + nạp lại phiếu; đọc khóa + nạp lại đơn/chi tiết; kiểm quan hệ, phân công, trạng thái trên bản sau khóa.
 * Kiểm "đã có đơn" khi tạo dùng đọc khóa (không dùng truy vấn thường sau khi chờ khóa).</p>
 */
@Service
@RequiredArgsConstructor
public class PrescriptionWorkflow {
    private final MedicalRecordAccess access;
    private final RowLocks locks;
    private final PrescriptionService prescriptionService;

    @Transactional(readOnly = true)
    public PrescriptionResponse read(Integer recordId) {
        User actor = access.actor();
        MedicalRecord record = access.findOr404(recordId);
        View view = access.requireRecordRead(actor, record);
        if (!MedicalRecordAccess.showsClinical(view, record)) {
            throw new AppException(ErrorCode.MEDICINE_NOT_FOUND);
        }
        return prescriptionService.getPrescriptionsByMedicalRecordId(recordId);
    }

    @Transactional
    public PrescriptionResponse create(PrescriptionRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        if (request == null || request.getMedicalRecordId() == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        MedicalRecord record = access.lockOr404(request.getMedicalRecordId());
        MedicalRecordAccess.requireClinicalWriter(record, doctor);
        if (locks.prescriptionOfRecord(record.getId()).isPresent()) {
            throw new AppException(ErrorCode.PRES_EXISTS);
        }
        request.setId(null);
        return prescriptionService.create(request);
    }

    @Transactional
    public PrescriptionResponse update(PrescriptionRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        lockPrescription(request == null ? null : request.getId(), doctor);
        return prescriptionService.update(request);
    }

    @Transactional
    public PreDetailResponse createDetail(PresDetailRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        lockPrescription(request == null ? null : request.getPrescriptionId(), doctor);
        request.setId(null);
        return prescriptionService.createPreDetail(request);
    }

    @Transactional
    public PreDetailResponse updateDetail(PresDetailRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        PrescriptionDetail detail = lockDetail(request == null ? null : request.getId(), doctor);
        request.setPrescriptionId(detail.getPrescription().getId());
        return prescriptionService.updatePreDetail(request);
    }

    @Transactional
    public void deleteDetail(Integer id) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        lockDetail(id, doctor);
        prescriptionService.deletePreDetail(id);
    }

    /** Định tuyến đơn → phiếu, khóa phiếu, đọc khóa đơn; đơn phải còn thuộc đúng phiếu đã khóa; kiểm người ghi. */
    private Prescription lockPrescription(Integer prescriptionId, Doctor doctor) {
        Integer recordId = locks.recordIdOfPrescription(prescriptionId)
                .orElseThrow(() -> new AppException(ErrorCode.PRES_NOT_FOUND));
        MedicalRecord record = access.lockOr404(recordId);
        Prescription prescription = locks.prescription(prescriptionId);
        if (prescription == null || prescription.getMedicalRecord() == null
                || !Objects.equals(prescription.getMedicalRecord().getId(), recordId)) {
            throw new AppException(ErrorCode.PRES_NOT_FOUND);
        }
        MedicalRecordAccess.requireClinicalWriter(record, doctor);
        return prescription;
    }

    /** Định tuyến chi tiết → đơn → phiếu, khóa phiếu, đọc khóa chi tiết rồi đơn; kiểm quan hệ trên bản sau khóa. */
    private PrescriptionDetail lockDetail(Integer detailId, Doctor doctor) {
        Integer recordId = locks.recordIdOfPrescriptionDetail(detailId)
                .orElseThrow(() -> new AppException(ErrorCode.PRES_NOT_FOUND));
        MedicalRecord record = access.lockOr404(recordId);
        PrescriptionDetail detail = locks.prescriptionDetail(detailId);
        if (detail == null || detail.getPrescription() == null) {
            throw new AppException(ErrorCode.PRES_NOT_FOUND);
        }
        Prescription prescription = locks.prescription(detail.getPrescription().getId());
        if (prescription == null || prescription.getMedicalRecord() == null
                || !Objects.equals(prescription.getMedicalRecord().getId(), recordId)) {
            throw new AppException(ErrorCode.PRES_NOT_FOUND);
        }
        MedicalRecordAccess.requireClinicalWriter(record, doctor);
        return detail;
    }
}
