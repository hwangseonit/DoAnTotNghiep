package com.dcm.demo.controller;

import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.service.pkg.PackageAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API quản trị gói khám D8-PKG (hợp đồng mục 14). Quyền ADMIN kiểm tại service (ADM_403_FORBIDDEN); /api/** đang
 * permitAll như các API hiện hành.
 */
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "pk.d8pkg.enabled", havingValue = "true")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class PackageAdminController {
    private final PackageAdminService adminService;

    public record SlotRequest(Integer slotId, Integer packageId, LocalDate date, LocalTime time, Integer capacity, String state,
                              Integer expectedVersion) {
    }

    public record BulkRequest(Integer packageId, LocalDate fromDate, LocalDate toDate, List<LocalTime> times, Integer capacity,
                              String state) {
    }

    public record ResourceRequest(Integer id, String type, Integer refId, String name, Boolean active,
                                  Map<String, Integer> capacityByBucket, Integer expectedVersion) {
    }

    /** bucketStart nhận "yyyy-MM-ddTHH:mm[:ss]" hoặc "yyyy-MM-dd HH:mm[:ss]" (giao diện A gửi dạng có dấu cách). */
    public record AllocationRequest(Integer doctorId, String bucketStart, Integer resourceId) {
    }

    public record SalesRequest(Boolean salesOpen, Integer expectedVersion) {
    }

    public record VersionRequest(BigDecimal price, List<PackageAdminService.StepInput> steps) {
    }

    public record AdjustmentRequest(Integer stepId, Integer newResourceId, String reason) {
    }

    @GetMapping("/package-slots")
    public ResponseEntity<?> listSlots(@org.springframework.web.bind.annotation.RequestParam(value = "packageId", required = false) Integer packageId,
            @org.springframework.web.bind.annotation.RequestParam(value = "date", required = false)
            @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(adminService.listSlots(packageId, date));
    }

    @GetMapping("/resources")
    public ResponseEntity<?> listResources() {
        return ok(adminService.listResources());
    }

    @PostMapping("/appointments/{id}/resource-adjustment")
    public ResponseEntity<?> adjust(@PathVariable Integer id, @RequestBody AdjustmentRequest request) {
        AdjustmentRequest r = require(request);
        return ok(adminService.adjustResource(id, r.stepId(), r.newResourceId(), r.reason()));
    }

    @PostMapping("/package-slots")
    public ResponseEntity<?> createSlot(@RequestBody SlotRequest request) {
        SlotRequest r = require(request);
        return ok(adminService.createSlot(r.packageId(), r.date(), r.time(), r.capacity(), r.state()));
    }

    @PutMapping("/package-slots")
    public ResponseEntity<?> updateSlot(@RequestBody SlotRequest request) {
        SlotRequest r = require(request);
        return ok(adminService.updateSlot(r.slotId(), r.capacity(), r.state(), r.expectedVersion()));
    }

    @PostMapping("/package-slots/bulk")
    public ResponseEntity<?> bulk(@RequestBody BulkRequest request) {
        BulkRequest r = require(request);
        return ok(adminService.bulk(r.packageId(), r.fromDate(), r.toDate(), r.times(), r.capacity(), r.state()));
    }

    @PostMapping("/resources")
    public ResponseEntity<?> createResource(@RequestBody ResourceRequest request) {
        ResourceRequest r = require(request);
        return ok(adminService.createResource(r.type(), r.refId(), r.name(), r.active(), buckets(r.capacityByBucket())));
    }

    @PutMapping("/resources")
    public ResponseEntity<?> updateResource(@RequestBody ResourceRequest request) {
        ResourceRequest r = require(request);
        return ok(adminService.updateResource(r.id(), r.active(), buckets(r.capacityByBucket()), r.expectedVersion()));
    }

    @GetMapping("/resources/{id}/impact")
    public ResponseEntity<?> impact(@PathVariable Integer id) {
        return ok(adminService.impact(id));
    }

    @PutMapping("/doctor-allocations")
    public ResponseEntity<?> allocate(@RequestBody AllocationRequest request) {
        AllocationRequest r = require(request);
        return ok(adminService.allocate(r.doctorId(), bucketStart(r.bucketStart()), r.resourceId()));
    }

    @PutMapping("/packages/{id}/sales")
    public ResponseEntity<?> sales(@PathVariable Integer id, @RequestBody SalesRequest request) {
        SalesRequest r = require(request);
        return ok(adminService.setSales(id, r.salesOpen(), r.expectedVersion()));
    }

    @PostMapping("/packages/{id}/versions")
    public ResponseEntity<?> createVersion(@PathVariable Integer id, @RequestBody VersionRequest request) {
        VersionRequest r = require(request);
        return ok(adminService.createVersion(id, r.price(), r.steps()));
    }

    private static <T> T require(T body) {
        if (body == null) {
            throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
        }
        return body;
    }

    /** Khóa "HH:mm" hoặc "HH:mm:ss" → giờ; sai định dạng → ADM_400_REQUEST. */
    static Map<LocalTime, Integer> buckets(Map<String, Integer> raw) {
        if (raw == null) {
            return null;
        }
        Map<LocalTime, Integer> result = new LinkedHashMap<>();
        try {
            raw.forEach((k, v) -> result.put(LocalTime.parse(k), v));
        } catch (DateTimeParseException | NullPointerException e) {
            throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
        }
        return result;
    }

    static LocalDateTime bucketStart(String raw) {
        if (raw == null) {
            throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
        }
        try {
            return LocalDateTime.parse(raw.trim().replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
        }
    }

    private static ResponseEntity<?> ok(Object data) {
        return ResponseEntity.ok(new ApiResponse<>(data, "success"));
    }
}
