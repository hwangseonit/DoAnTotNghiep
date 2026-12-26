package com.dcm.demo.service.schedule;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * DOCTOR-SCHEDULE-LEAVE: danh sách lịch hẹn và phân bổ gói bị ảnh hưởng khi sửa/xóa ca tuần hoặc duyệt nghỉ
 * (local-dev/DOCTOR_SCHEDULE_API.md mục 4).
 */
public final class ScheduleImpact {
    private ScheduleImpact() {
    }

    public static final String APPOINTMENT = "APPOINTMENT";
    public static final String PACKAGE_ALLOCATION = "PACKAGE_ALLOCATION";

    /** Mức xem: đủ trường (ADMIN, LE_TAN) hoặc ẩn thông tin bệnh nhân (bác sĩ chủ đơn). */
    public enum View { FULL, LIMITED }

    public record Item(String type, Integer id, LocalDate date, LocalTime startTime, LocalTime endTime, String status,
                       String serviceName, Integer patientId, String patientCode, String patientName, String patientPhone,
                       Integer resourceId, String resourceName, String handler) {
    }

    public record Report(boolean blocking, int appointmentCount, int allocationCount, List<Item> items) {
        public static Report of(List<Item> items) {
            int appointments = (int) items.stream().filter(i -> APPOINTMENT.equals(i.type())).count();
            return new Report(!items.isEmpty(), appointments, items.size() - appointments, List.copyOf(items));
        }
    }

    /** Khoảng [start, end) theo phút trong ngày; end = 1440 là hết ngày. */
    public record Span(int start, int end) {
        public boolean overlaps(int otherStart, int otherEnd) {
            return start < otherEnd && end > otherStart;
        }
    }
}
