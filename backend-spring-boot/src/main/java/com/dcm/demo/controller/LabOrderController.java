package com.dcm.demo.controller;

import com.dcm.demo.dto.request.LabOrderRequest;
import com.dcm.demo.dto.request.ParamRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.service.medical.LabWorkflow;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * MEDICAL-WORKFLOW-1: mọi đường đọc/ghi chỉ định đi qua {@link LabWorkflow} (quyền theo actor đọc từ DB, che ghi chú/kết
 * quả chưa công bố, writer khóa phiếu cha). {@code GET /processing/{id}} chỉ đọc; nhận thực hiện là {@code POST /{id}/accept}.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/lab-orders")
public class LabOrderController {
    private final LabWorkflow labWorkflow;

    @GetMapping("/code/{code}")
    public ResponseEntity<?> getByRecordCode(@PathVariable String code) {
        return ResponseEntity.ok(
                new ApiResponse<>(labWorkflow.readByRecordCode(code), "Get lab order by record code successfully")
        );
    }
    @GetMapping("/{id}/params")
    public ResponseEntity<?> getParamsByLabOrderId(@PathVariable("id") Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(labWorkflow.params(id), "Get lab order params by lab order id successfully")
        );
    }
    @GetMapping("/{id}")
    public ResponseEntity<?> getById(@PathVariable("id") Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(labWorkflow.read(id), "Get lab order by id successfully")
        );
    }
    /** Trước đây GET này nhận việc và đổi trạng thái; nay chỉ đọc. */
    @GetMapping("/processing/{id}")
    public ResponseEntity<?> getByPerformDoctorId(@PathVariable("id") Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(labWorkflow.read(id), "Get lab order successfully")
        );
    }
    @PostMapping("/{id}/accept")
    public ResponseEntity<?> accept(@PathVariable("id") Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(labWorkflow.accept(id), "Accept lab order successfully")
        );
    }
    @GetMapping
    public ResponseEntity<?> getAll() {

        return ResponseEntity.ok(
                new ApiResponse<>(labWorkflow.readAll(), "Get all lab orders successfully")
        );
    }
    @GetMapping("/doctor")
    public ResponseEntity<?> getAllByDoctor(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) LabOrder.TestStatus status,
                                            @RequestParam(required = false) LocalDate date,
                                            @RequestParam(value = "page", defaultValue = "1") Integer page,
                                            @RequestParam(value = "limit", defaultValue = "10") Integer limit) {
        Pageable pageable = Pageable.ofSize(limit).withPage(page - 1);

        return ResponseEntity.ok(
                new ApiResponse<>(labWorkflow.performerQueue(keyword, date, status, pageable), "Get all lab orders of doctor successfully")
        );
    }
    @PostMapping
    public ResponseEntity<?> create(@RequestBody LabOrderRequest request) {
        labWorkflow.create(request);
        return ResponseEntity.ok(
                new ApiResponse<>("", "Create lab order successfully")
        );
    }
    @PutMapping("/status")
    public ResponseEntity<?> updateStatus(@RequestBody LabOrderRequest request) {
        labWorkflow.updateStatus(request.getId(), request.getStatus());
        return ResponseEntity.ok(
                new ApiResponse<>("", "Update lab order status successfully")
        );
    }
    @PutMapping("/complete")
    public ResponseEntity<?> completeLabOrder(@RequestBody ParamRequest request) {
        labWorkflow.complete(request);
        return ResponseEntity.ok(
                new ApiResponse<>("", "Complete lab order successfully")
        );
    }
    @PutMapping
    public ResponseEntity<?> update(@RequestBody LabOrderRequest request) {
        labWorkflow.updatePerformer(request);
        return ResponseEntity.ok(
                new ApiResponse<>("", "Update lab order successfully")
        );
    }
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Integer id) {
        labWorkflow.delete(id);
        return ResponseEntity.noContent().build();
    }
}
