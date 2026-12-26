package com.dcm.demo.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Giờ nhận lịch còn chỗ của một dịch vụ trong một ngày (GET /api/appointments/service-availability).
 * Chỉ phản ánh chỗ của dịch vụ: không giữ chỗ và không bảo đảm bệnh nhân không trùng lịch (POST vẫn có thể trả
 * APPT_409_PATIENT hoặc APPT_409_SERVICE_FULL). Ngày yyyy-MM-dd, giờ HH:mm:ss, nghiệp vụ theo Asia/Ho_Chi_Minh.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ServiceAvailabilityResponse {
    private Integer serviceId;
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    private LocalDate date;
    private BigDecimal price;
    private int slotMinutes;
    private int capacity;
    private List<ShiftGroup> groups;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ShiftGroup {
        private String shift;
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm:ss")
        private List<LocalTime> availableTimes;
    }
}
