package com.dcm.demo.service.booking;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * DOCTOR-SCHEDULE-LEAVE (FIX1): các khung 30 phút bác sĩ đã được phân bổ làm gói ({@code phan_bo_bac_si}) trong một ngày,
 * để {@link DoctorSlotPolicy} loại khỏi giờ khám thường. Cờ D8-PKG tắt (schema chưa có bảng V2) → luôn rỗng, không chạm bảng.
 * Đọc thường; caller (lệnh đặt lịch) đã khóa dòng bác sĩ trước, lệnh ghi phân bổ khóa chia sẻ cùng dòng đó.
 */
@Component
@RequiredArgsConstructor
public class DoctorAllocationLookup {
    private final JdbcTemplate jdbc;

    @Value("${pk.d8pkg.enabled:false}")
    private boolean d8pkgEnabled;

    public List<LocalTime> bucketsOf(Integer doctorId, LocalDate date) {
        if (!d8pkgEnabled || doctorId == null || date == null) {
            return List.of();
        }
        return jdbc.queryForList("SELECT khung FROM phan_bo_bac_si WHERE id_bac_si = ? AND ngay = ? ORDER BY khung",
                LocalTime.class, doctorId, date);
    }
}
