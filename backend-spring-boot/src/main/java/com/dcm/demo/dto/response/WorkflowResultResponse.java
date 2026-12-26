package com.dcm.demo.dto.response;

import com.dcm.demo.model.MedicalRecord;

/**
 * MEDICAL-WORKFLOW-1: kết quả lệnh nghiệp vụ phiếu khám. {@code outcome}: DONE (đã ghi) hoặc ALREADY (gửi lặp, trạng
 * thái đã đúng, không ghi). {@code contentVersion} chỉ trả cho bác sĩ được phân công.
 */
public record WorkflowResultResponse(Integer id, MedicalRecord.RecordStatus status, Integer doctorId,
                                     String contentVersion, String outcome) {
}
