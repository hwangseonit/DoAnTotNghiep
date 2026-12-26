package com.dcm.demo.controller;

import com.dcm.demo.dto.request.PresDetailRequest;
import com.dcm.demo.dto.request.PrescriptionRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.service.medical.PrescriptionWorkflow;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** MEDICAL-WORKFLOW-1: đọc/ghi đơn thuốc qua {@link PrescriptionWorkflow} (quyền đọc phiếu, bác sĩ phân công, khóa phiếu). */
@RestController
@RequestMapping("/api/prescriptions")
@RequiredArgsConstructor
public class PrescriptionController {
    private final PrescriptionWorkflow prescriptionWorkflow;

    @GetMapping("/medical-record/{id}")
    public ResponseEntity<?> getByMedicalRecordId(@PathVariable Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(prescriptionWorkflow.read(id), "Fetch prescriptions successfully")
        );
    }
    @PostMapping
    public ResponseEntity<?> create(@RequestBody PrescriptionRequest prescription) {
        return ResponseEntity.ok(
                new ApiResponse<>(prescriptionWorkflow.create(prescription), "Create prescription successfully")
        );
    }
    @PutMapping
    public ResponseEntity<?> update(@RequestBody PrescriptionRequest prescription) {
        return ResponseEntity.ok(
                new ApiResponse<>(prescriptionWorkflow.update(prescription), "Update prescription successfully")
        );
    }

    @PostMapping("/details")
    public ResponseEntity<?> createPreDetail(@RequestBody PresDetailRequest request) {
        return ResponseEntity.ok(
                new ApiResponse<>(prescriptionWorkflow.createDetail(request), "Create prescription detail successfully")
        );
    }
    @PutMapping("/details")
    public ResponseEntity<?> updatePreDetail(@RequestBody PresDetailRequest request) {
        return ResponseEntity.ok(
                new ApiResponse<>(prescriptionWorkflow.updateDetail(request), "Update prescription detail successfully")
        );
    }
    @DeleteMapping("/details/{id}")
    public ResponseEntity<?> delete(@PathVariable Integer id) {
        prescriptionWorkflow.deleteDetail(id);
        return ResponseEntity.noContent().build();
    }
}
