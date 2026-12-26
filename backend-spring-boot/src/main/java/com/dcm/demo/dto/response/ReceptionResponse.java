package com.dcm.demo.dto.response;

import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.MedicalRecord;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Kết quả tiếp nhận / trạng thái tiếp nhận theo lịch hẹn (D8-R1). Dùng chung cho POST (outcome CREATED|EXISTING) và
 * GET (outcome null). Trường phiếu/hóa đơn chỉ có khi lịch đã có phiếu liên kết.
 */
@Data
public class ReceptionResponse {
    /** CREATED: lần tiếp nhận này vừa tạo; EXISTING: trả lại kết quả đã lưu (gửi lặp). Null với GET. */
    public enum Outcome { CREATED, EXISTING }

    /**
     * NOT_RECEIVED: DA_XAC_NHAN, chưa có phiếu. RECEIVED: HOAN_THANH, có phiếu liên kết và hóa đơn hợp lệ.
     * UNRECONCILED: HOAN_THANH nhưng không có phiếu liên kết (dữ liệu cũ, cần đối soát). INCONSISTENT: phiếu liên kết
     * tồn tại nhưng trạng thái/hóa đơn/bệnh nhân/bác sĩ không khớp. NOT_APPLICABLE: HUY, KHONG_DEN hoặc NULL, không phiếu.
     */
    public enum State { NOT_RECEIVED, RECEIVED, UNRECONCILED, INCONSISTENT, NOT_APPLICABLE }

    /**
     * REQUIRED: S > 0 — tiếp nhận mới cần paymentCollected=true; sau tiếp nhận nhãn là "Đã thu".
     * NONE: S = 0 — "Không cần thu", không ghi phương thức/người thu.
     */
    public enum PaymentRequirement { REQUIRED, NONE }

    private Outcome outcome;
    private State state;

    private Integer appointmentId;
    /** False for a walk-in package; no synthetic appointment is created. */
    private Boolean appointmentLinked;
    private Appointment.AppointmentStatus appointmentStatus;
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    private LocalDate appointmentDate;
    private Integer patientId;
    private String patientName;
    private Integer doctorId;
    private String doctorName;
    private Integer serviceId;
    /**
     * TRUE khi lịch theo dịch vụ này tiếp nhận được bằng màn hiện có (gói khám, khám theo dịch vụ chuyên khoa); NULL/FALSE: lịch theo dịch vụ
     * khác chưa hỗ trợ (RCP_409_SERVICE_UNSUPPORTED). Chỉ có ở đường đọc GET …/reception; dashboard dùng trường này thay cho suy đoán.
     */
    private Boolean serviceReceptionSupported;
    /** Snapshot S trên lịch (dat_lich_kham.tong_tien). */
    private BigDecimal amount;

    private Integer medicalRecordId;
    private String medicalRecordCode;
    private MedicalRecord.RecordStatus medicalRecordStatus;

    private Integer invoiceId;
    private String invoiceCode;
    private BigDecimal invoiceTotal;
    private BigDecimal invoicePaid;
    private Invoice.PaymentStatus invoiceStatus;
    private Invoice.PaymentMethod paymentMethod;
    private Integer cashierId;
    private PaymentRequirement paymentRequirement;
    /**
     * Nhãn hiển thị: RECEIVED → "Đã thu" / "Không cần thu"; NOT_RECEIVED → "Cần thu trước khi tiếp nhận" /
     * "Không cần thu"; trạng thái cần đối soát hoặc không áp dụng → null.
     */
    private String paymentLabel;

    // D8-PKG (mục 14): luôn có mặt; nhánh bác sĩ: steps/extras rỗng
    private Integer recordId;
    private String recordCode;
    private MedicalRecord.RecordStatus recordStatus;
    private InvoiceView invoice;
    private java.util.List<StepView> steps = new java.util.ArrayList<>();
    /** D8-PKG-STEP-ACCESS: bước kết luận duy nhất của phiên bản (null nếu không xác định) và quyền đọc kết quả tổng hợp của người xem. */
    private Integer conclusionStepId;
    private Boolean labSummaryReadable;
    private java.util.List<ExtraView> extras = new java.util.ArrayList<>();

    @Data
    public static class InvoiceView {
        private Integer id;
        private String code;
        private BigDecimal total;
        private BigDecimal paid;
        private BigDecimal due;
        private Invoice.PaymentStatus status;
        private java.util.List<InvoiceLineView> lines = new java.util.ArrayList<>();
    }

    @Data
    public static class InvoiceLineView {
        /** PACKAGE: khoản gói ban đầu; EXTRA: dịch vụ phát sinh sau tiếp nhận (thu riêng bằng pay-cash). */
        private String kind;
        /** Định danh ổn định của dòng hóa đơn (chi_tiet_hoa_don.id); khớp với ExtraView.lineId. */
        private Integer lineId;
        /** id dịch vụ của dòng (dùng cho pay-cash healthPlanIds). */
        private Integer serviceId;
        private String description;
        private BigDecimal fee;
        private BigDecimal paid;
        private InvoiceDetail.Status status;
    }

    @Data
    public static class StepView {
        private Integer stepId;
        private Integer order;
        private String type;
        private String name;
        private Boolean required;
        private String state;
        private java.time.LocalDateTime startedAt;
        private java.time.LocalDateTime finishedAt;
        /** Tên hiển thị người thực hiện (chốt với A); id ở performedById. */
        private String performedBy;
        private Integer performedById;
        private Integer labOrderId;
        /** D8-PKG-STEPS-SIMPLE: phòng/nguồn lực PHÒNG của bước và tên hiển thị. */
        private Integer roomResourceId;
        private String room;
        private String skipReason;
        private Boolean canStart;
        private java.util.List<Integer> blockedBy = new java.util.ArrayList<>();
        private Integer version;
        /** D8-PKG-STEP-ACCESS: đây là bước kết luận duy nhất của phiên bản; quyền của NGƯỜI ĐANG XEM với bước này. */
        private Boolean conclusion;
        private StepPermissions permissions;
    }

    /** Quyền theo từng bước cho dashboard (cùng quy tắc với API bước/API xét nghiệm); {@code reason} = mã lỗi nếu bị chặn. */
    @Data
    public static class StepPermissions {
        private Boolean canStart = false;
        private Boolean canAcceptLab = false;
        private Boolean canComplete = false;
        private Boolean canSkip = false;
        private Boolean canConclude = false;
        private String reason;
    }

    @Data
    public static class ExtraView {
        /** Cùng giá trị với InvoiceLineView.lineId của dòng phát sinh tương ứng. */
        private Integer lineId;
        /** id dịch vụ (cùng giá trị InvoiceLineView.serviceId; dùng cho pay-cash healthPlanIds). */
        private Integer serviceId;
        /** LAB | SERVICE */
        private String kind;
        private String name;
        private BigDecimal fee;
        private BigDecimal paid;
    }
}
