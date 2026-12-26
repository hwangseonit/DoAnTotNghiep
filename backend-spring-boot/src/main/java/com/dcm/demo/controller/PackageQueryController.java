package com.dcm.demo.controller;

import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.service.pkg.PackageCatalogQuery;
import com.dcm.demo.service.pkg.PackageQueryService;
import com.dcm.demo.service.pkg.PackageStepCommand;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Locale;

/**
 * D8-PKG: API liệt kê và lệnh bước đã chốt với A (local-dev/D8_PKG_API_CHOT_CHO_A.md mục 2, 6). Quyền kiểm tại service;
 * /api/** đang permitAll như các API hiện hành.
 */
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "pk.d8pkg.enabled", havingValue = "true")
@RestController
@RequiredArgsConstructor
public class PackageQueryController {
    private final PackageCatalogQuery catalog;
    private final PackageQueryService queries;
    private final PackageStepCommand steps;
    private final com.dcm.demo.service.pkg.PackageLabSummaryQuery labSummary;

    public record StepRequest(String note, Integer expectedVersion) {
    }

    @GetMapping("/api/packages")
    public ResponseEntity<?> packages() {
        return ok(catalog.packages());
    }

    @GetMapping("/api/appointments/packages")
    public ResponseEntity<?> appointments(@RequestParam(value = "status", required = false) Appointment.AppointmentStatus status,
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(queries.appointments(status, date));
    }

    @GetMapping("/api/package-records")
    public ResponseEntity<?> records(
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(queries.records(date));
    }

    @GetMapping("/api/medical-record/{recordId}/steps")
    public ResponseEntity<?> recordSteps(@PathVariable Integer recordId) {
        return ok(queries.recordSteps(recordId));
    }

    /** D8-PKG-STEPS-SIMPLE: kết quả xét nghiệm tổng hợp cho bác sĩ khám (hợp đồng D8_PKG_STEP_FLOW_CONTRACT.md mục 4). */
    @GetMapping("/api/medical-record/{recordId}/lab-summary")
    public ResponseEntity<?> labSummary(@PathVariable Integer recordId) {
        return ok(labSummary.summary(recordId));
    }

    @PostMapping("/api/medical-record/{recordId}/steps/{stepId}/{action}")
    public ResponseEntity<?> step(@PathVariable Integer recordId, @PathVariable Integer stepId, @PathVariable String action,
                                  @RequestBody(required = false) StepRequest request) {
        PackageStepCommand.Action parsed;
        try {
            parsed = PackageStepCommand.Action.valueOf(action.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new AppException(ErrorCode.STEP_NOT_FOUND);
        }
        return ok(steps.execute(recordId, stepId, parsed, request == null ? null : request.note(),
                request == null ? null : request.expectedVersion()));
    }

    private static ResponseEntity<?> ok(Object data) {
        return ResponseEntity.ok(new ApiResponse<>(data, "success"));
    }
}
