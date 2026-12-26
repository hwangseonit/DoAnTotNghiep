package com.dcm.demo.controller;

import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.service.interfaces.ExportHtmlService;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** MEDICAL-WORKFLOW-1: bản in HTML phiếu/hóa đơn chỉ cho ADMIN/LE_TAN (quầy in); bác sĩ và bệnh nhân nhận 403. */
@RestController
@RequestMapping("/api/html")
@RequiredArgsConstructor
public class HtmlController {
    private final ExportHtmlService exportHtmlService;
    private final MedicalRecordAccess access;

    @GetMapping("/medical-record/{id}")
    public ResponseEntity<?> getMedicalRecordPdf(@PathVariable Integer id) {
        access.requireStaff(ErrorCode.MR_FORBIDDEN);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(exportHtmlService.exportMedicalRecordHtml(id));
    }

    @GetMapping("/invoice/{medicalRecordId}")
    public ResponseEntity<?> getInvoicePdf(@PathVariable Integer medicalRecordId) {
        access.requireStaff(ErrorCode.INVOICE_FORBIDDEN);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(exportHtmlService.exportInvoiceHtml(medicalRecordId));
    }
}
