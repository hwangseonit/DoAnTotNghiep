package com.dcm.demo.dto.response;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class InvoiceDetailResponse {
    private Integer id;
    private Integer healthPlanId;
    private String healthPlanName;
    private Integer healthPlanPrice;
    private Integer paid;
    private String paymentMethod;
    private String description;
    private String status;
    private List<LabDetail> multipleLab;
    private LabDetail singleLab;
    private String typeService;
    /**
     * MW-LAB-DUPLICATE-1: true khi không ghép được dòng phí này với đúng một chỉ định (thiếu, trùng hoặc nhiều dòng cùng
     * dịch vụ). Khi đó {@code singleLab} = null; danh sách đầy đủ nằm ở {@code MedicalResponse.labOrders}. Số tiền và
     * trạng thái của dòng không bị đổi.
     */
    private boolean labLinkConflict;
    @Data
    public static class LabDetail {
        private Integer id;
        // MW-LAB-DUPLICATE-1: dịch vụ của chỉ định, để FE đối chiếu chỉ định với dòng phí (additive)
        private Integer healthPlanId;
        private String code;
        private String name;
        private String doctorPerforming;
        private String room;
        private LocalDateTime createdAt;
        private String status;
    }
}
