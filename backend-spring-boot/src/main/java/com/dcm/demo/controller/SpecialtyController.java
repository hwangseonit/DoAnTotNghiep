package com.dcm.demo.controller;

import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.service.booking.SpecialtyServices;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Khám chuyên khoa đặt theo dịch vụ.
 * <ul>
 *   <li>{@code GET /api/specialty-services}: danh mục dịch vụ khám chuyên khoa (công khai), kèm trạng thái nhận đặt lịch.</li>
 *   <li>{@code PUT /api/admin/specialty-services/{id}/sales}: admin bật/tắt đặt trực tuyến từng dịch vụ (body
 *       {@code {salesOpen, expectedVersion}}).</li>
 * </ul>
 * Đặt lịch, xem giờ, tiếp nhận và hủy dùng các route hiện có của lịch hẹn. Tính năng tắt (pk.d8pkg.enabled=false): danh mục rỗng,
 * lệnh admin 400.
 */
@RestController
@RequiredArgsConstructor
public class SpecialtyController {
    private final SpecialtyServices specialties;

    public record SalesRequest(Boolean salesOpen, Integer expectedVersion) {
    }

    @GetMapping("/api/specialty-services")
    public ResponseEntity<?> catalog() {
        return ResponseEntity.ok(new ApiResponse<>(specialties.catalog(), "success"));
    }

    @PutMapping("/api/admin/specialty-services/{id}/sales")
    public ResponseEntity<?> sales(@PathVariable Integer id, @RequestBody(required = false) SalesRequest request) {
        if (request == null) {
            throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
        }
        return ResponseEntity.ok(new ApiResponse<>(specialties.setSales(id, request.salesOpen(), request.expectedVersion()), "success"));
    }
}
