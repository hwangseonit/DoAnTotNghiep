package com.dcm.demo.service.booking;

/** Phát trong transaction tạo lịch; chỉ được xử lý sau khi transaction commit. */
public record AppointmentBookedEvent(Integer appointmentId, String title) {
}
