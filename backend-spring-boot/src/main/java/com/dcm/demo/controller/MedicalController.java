package com.dcm.demo.controller;

import com.dcm.demo.dto.request.MedicalRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * MEDICAL-WORKFLOW-1: mọi đường đọc/ghi phiếu đi qua {@link MedicalRecordWorkflow} (quyền theo actor đọc từ DB, che bản
 * nháp, khóa dòng phiếu khi ghi). Hai endpoint ghi cũ ({@code PUT ""}, {@code PUT /status}) trả 409 MR_409_USE_ACTION.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/medical-record")
public class MedicalController {
    private final MedicalRecordWorkflow workflow;

    @GetMapping("")
    public ResponseEntity<?> getAllMedicalRecord(@RequestParam(name = "keyword",required = false) String keyword,
                                                 @RequestParam(name = "date", required = false) LocalDate date,
                                                 @RequestParam(name = "status", required = false) MedicalRecord.RecordStatus status,
                                                 @RequestParam(value = "page", defaultValue = "1") Integer page,
                                                 @RequestParam(value = "limit", defaultValue = "10") Integer limit){
        Pageable pageable = Pageable.ofSize(limit).withPage(page-1);

        return ResponseEntity.ok(
                new ApiResponse<>(workflow.listAll(keyword, status, date, pageable), "Get all medical record successfully")
        );
    }
    @GetMapping("/doctor")
    public ResponseEntity<?> getAllByDoctor(@RequestParam(name = "keyword",required = false) String keyword,
                                                 @RequestParam(name = "date", required = false) LocalDate date,
                                                 @RequestParam(name = "status", required = false) MedicalRecord.RecordStatus status,
                                                 @RequestParam(name = "isAllDepartment", defaultValue = "false") boolean isAllDepartment,
                                                 @RequestParam(value = "page", defaultValue = "1") Integer page,
                                                 @RequestParam(value = "limit", defaultValue = "10") Integer limit){
        Pageable pageable = Pageable.ofSize(limit).withPage(page-1);

        return ResponseEntity.ok(
                new ApiResponse<>(workflow.listForDoctor(keyword, status, date, isAllDepartment, pageable), "Get all medical record successfully")
        );
    }
    @GetMapping("/{id}")
    public ResponseEntity<?> getMedicalRecordById(@PathVariable Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(workflow.detail(id), "Get medical record by id successfully")
        );
    }
    @GetMapping("/patient/{id}")
    public ResponseEntity<?> getMedicalRecordsByPatientId(@PathVariable Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(workflow.history(id), "Get medical record by id successfully")
        );
    }
    @GetMapping("/me")
    public ResponseEntity<?> getMyMedicalRecord() {
        return ResponseEntity.ok(
                new ApiResponse<>(workflow.mine(), "Get my medical record successfully")
        );
    }

    @GetMapping("/me/{cccd}")
    public ResponseEntity<?> getMedicalRecordByCccd(@PathVariable String cccd) {
        return ResponseEntity.ok(
                new ApiResponse<>(workflow.byCccd(cccd), "Get medical record by cccd successfully")
        );
    }

    /** Phiếu trực tiếp (E4/QR) của lễ tân/admin; phiếu và chỉ định tự động tạo trong cùng transaction. */
    @PostMapping
    public ResponseEntity<?> createMedicalRecord(@RequestBody MedicalRequest request) {
        MedicalRecord medicalRecord = workflow.createDirect(request);
        return ResponseEntity.ok(
                new ApiResponse<>(medicalRecord.getId(), "successfully")
        );
    }

    @PutMapping
    public ResponseEntity<?> updateMedicalRecord(@RequestBody(required = false) MedicalRequest request) {
        throw new AppException(ErrorCode.MR_USE_ACTION);
    }

    @PutMapping("/status")
    public ResponseEntity<?> updateStatus(@RequestBody(required = false) MedicalRequest request){
        throw new AppException(ErrorCode.MR_USE_ACTION);
    }

    @PostMapping("/{id}/start")
    public ResponseEntity<?> start(@PathVariable Integer id) {
        return ResponseEntity.ok(new ApiResponse<>(workflow.start(id), "Start examination successfully"));
    }

    @PutMapping("/{id}/draft")
    public ResponseEntity<?> draft(@PathVariable Integer id, @RequestBody(required = false) JsonNode body) {
        return ResponseEntity.ok(new ApiResponse<>(workflow.draft(id, body), "Save draft successfully"));
    }

    @PostMapping("/{id}/await-labs")
    public ResponseEntity<?> awaitLabs(@PathVariable Integer id) {
        return ResponseEntity.ok(new ApiResponse<>(workflow.awaitLabs(id), "Await lab orders successfully"));
    }

    @PostMapping("/{id}/complete")
    public ResponseEntity<?> complete(@PathVariable Integer id, @RequestBody(required = false) JsonNode body) {
        return ResponseEntity.ok(new ApiResponse<>(workflow.complete(id, body), "Complete examination successfully"));
    }

    /** D8-PKG-STEPS-SIMPLE: lưu kết luận + hoàn thành bước cuối + hoàn tất phiếu trong một giao dịch (hợp đồng mục 5). */
    @PostMapping("/{id}/steps/{stepId}/conclude")
    public ResponseEntity<?> concludePackageStep(@PathVariable Integer id, @PathVariable Integer stepId,
                                                 @RequestBody(required = false) JsonNode body) {
        return ResponseEntity.ok(new ApiResponse<>(workflow.concludePackageStep(id, stepId, body), "Conclude package step successfully"));
    }

    @PostMapping("/{id}/reassign")
    public ResponseEntity<?> reassign(@PathVariable Integer id, @RequestBody(required = false) JsonNode body) {
        return ResponseEntity.ok(new ApiResponse<>(workflow.reassign(id, body), "Reassign doctor successfully"));
    }

    @GetMapping("/{id}/invoice")
    public ResponseEntity<?> getMedicalRecordByInvoiceId(@PathVariable Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(workflow.invoice(id), "Get invoice by medical record id successfully")
        );
    }
}
