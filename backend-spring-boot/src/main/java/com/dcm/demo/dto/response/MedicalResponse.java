package com.dcm.demo.dto.response;

import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class MedicalResponse {
    private String id;
    private String code;
    private String symptoms;
    private String clinicalExamination;
    private String diagnosis;
    private String treatmentPlan;
    private String note;

    private Integer patientId;
    private String patientName;
    private String patientPhone;
    private String patientAddress;
    private User.Gender patientGender;
    private LocalDateTime date;
    private MedicalRecord.RecordStatus status;

    private Integer healthPlanId;
    private String healthPlanName;
    private String doctorName;
    // MEDICAL-WORKFLOW-1: bác sĩ phân công, phiếu sinh từ lịch hẹn (không đổi bác sĩ), dấu vân tay nội dung cho writer
    private Integer doctorId;
    private Boolean appointmentLinked;
    /**
     * MR-LIST-LABELS-1: tín hiệu "Đã có kết quả" CHỈ ở danh sách "của tôi" của bác sĩ phụ trách (GET /api/medical-record/doctor,
     * isAllDepartment=false): true khi phiếu có ít nhất một chỉ định đã có kết quả và mọi chỉ định cần chờ đã kết thúc; chỉ định
     * khám (KB001) và chỉ định bị hủy không tính. null ở mọi danh sách/chi tiết khác. Không chứa nội dung kết quả.
     */
    private Boolean labResultReady;
    private String contentVersion;
    private Integer total;
    private Integer paid;
    private List<InvoiceDetailResponse> invoiceDetailsResponse;
    /**
     * MW-LAB-DUPLICATE-1: mọi chỉ định của phiếu (kể cả phí khám KB001), sắp theo id tăng dần; chỉ các trường hiển thị
     * như {@code singleLab}/{@code multipleLab} (không ghi chú chỉ định, không kết quả). null ở các danh sách rút gọn.
     */
    private List<InvoiceDetailResponse.LabDetail> labOrders;
}
