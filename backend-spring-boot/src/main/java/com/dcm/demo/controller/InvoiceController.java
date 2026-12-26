package com.dcm.demo.controller;

import com.dcm.demo.dto.request.PaymentRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * MEDICAL-WORKFLOW-1: danh sách hóa đơn và thu tiền mặt chỉ cho ADMIN/LE_TAN (actor đọc từ DB). Cách tính tiền và
 * chống thu lặp giữ nguyên, ngoài phạm vi gói này.
 */
@RestController
@RequestMapping("/api/invoices")
@RequiredArgsConstructor
public class InvoiceController {
    private final MedicalRecordWorkflow workflow;
    private final MedicalRecordAccess access;
    private final InvoiceService invoiceService;

    @PostMapping("/pay-cash")
    public ResponseEntity<?> payInvoiceCash(@RequestBody PaymentRequest request) {
        workflow.payCash(request);
        return ResponseEntity.ok(
                new ApiResponse<>("", "Payment successful")
        );
    }

    @GetMapping("")
    public ResponseEntity<?> getAll(
            @PageableDefault(sort = "paymentDate", direction = Sort.Direction.DESC, size = 10)
            Pageable pageable,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Invoice.PaymentStatus paymentStatus,
            @RequestParam(required = false) Invoice.PaymentMethod method,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate) {
        access.requireStaff(ErrorCode.INVOICE_FORBIDDEN);

        return ResponseEntity.ok(
                new ApiResponse<>(invoiceService.findAll(keyword, paymentStatus, method, fromDate, toDate, pageable), "Get all medical record successfully")
        );
    }

}
