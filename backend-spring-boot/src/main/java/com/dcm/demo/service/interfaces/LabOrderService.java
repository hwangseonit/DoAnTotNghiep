package com.dcm.demo.service.interfaces;

import com.dcm.demo.dto.request.LabOrderRequest;
import com.dcm.demo.dto.response.LabOrderResponse;
import com.dcm.demo.dto.response.ParamResponse;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.List;

public interface LabOrderService {
    List<LabOrderResponse> getAll();

    List<ParamResponse> getParamsByLabOrderId(Integer labOrderId);

    List<LabOrderResponse> getByDoctorPerforming(String keyword, LocalDate date, LabOrder.TestStatus status);

    Page<LabOrderResponse> getByDoctorPerforming(String keyword, LocalDate date, LabOrder.TestStatus status, Pageable pageable);

    List<LabOrder> findByIds(List<Integer> ids);

    LabOrderResponse findByRecordCode(String code);

    LabOrderResponse buildResponse(LabOrder labOrder);

    LabOrder findById(Integer id);

    LabOrderResponse findResponseById(Integer id);

    LabOrderResponse fetchAndMarkProcessingLabOrder(Integer id);
    void createLabOrder(LabOrderRequest request);

    void updateLabOrder(LabOrderRequest request);

    void updateStatus(Integer id, LabOrder.TestStatus status);

    void createLabOrderFromHealthPlan(MedicalRecord medicalRecord, Integer healthPlanId);

    /**
     * MW-LAB-DUPLICATE-1-fix1: xóa chỉ định bằng dữ liệu caller đã ĐỌC KHÓA (chỉ định đích, mọi chỉ định của phiếu, hóa đơn,
     * mọi dòng phí của hóa đơn) — service không tự đọc lại bằng truy vấn thường hay collection của hóa đơn. Đối soát đúng
     * một dòng phí chưa thu rồi xóa đúng dòng đó; từ chối (409) trước lần ghi đầu tiên.
     */
    void delete(LabOrder labOrder, List<LabOrder> labsOfRecord, Invoice invoice, List<InvoiceDetail> invoiceLines);

    void save(LabOrder labOrder);
}
