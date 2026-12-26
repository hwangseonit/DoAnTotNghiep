package com.dcm.demo.controller;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.service.interfaces.AppointmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalTime;

@RestController
@RequestMapping("/api/appointments")
@RequiredArgsConstructor
public class AppointmentController {
    private final AppointmentService appointmentService;
    private final com.dcm.demo.service.pkg.PackageAppointmentBooking packageAppointmentBooking;
    private final com.dcm.demo.service.pkg.PackageSlotQuery packageSlotQuery;
    private final com.dcm.demo.service.pkg.PackageCancelCommand packageCancelCommand;
    /** Khám chuyên khoa đặt theo dịch vụ (tùy chọn; không có bean → hành vi cũ: đặt theo dịch vụ đóng). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.booking.SpecialtyServices specialtyServices;

    /**
     * Đặt lịch qua API (web bệnh nhân, chatbot, dashboard lễ tân). BOOKING-SYNC-1: chỉ nhận nhánh bác sĩ. Lịch chỉ có dịch vụ
     * (xét nghiệm, gói, khám theo khoa) bị từ chối TRƯỚC khi vào service vì quầy chưa tiếp nhận được loại lịch này
     * ({@code AppointmentReceptionCommand}: RCP_409_SERVICE_UNSUPPORTED). Tạo phiếu tại quầy dùng POST /api/medical-record,
     * không đi qua đây. Body có cả bác sĩ và dịch vụ vẫn để service trả APPT_400_TARGET như trước.
     */
    @PostMapping
    public ResponseEntity<?> bookAppointment(@RequestBody AppointmentRequest request) {
        // D8-PKG: gói có phiên bản hiện hành (6 gói đặt trực tuyến) đi nhánh gói; dịch vụ khác vẫn 409 như cũ
        if (request != null && request.getDoctorId() == null && request.getHealthPlanId() != null
                && !packageAppointmentBooking.isOnlinePackage(request.getHealthPlanId())
                && packageAppointmentBooking.packageInfoRow(request.getHealthPlanId()).isEmpty()
                && (specialtyServices == null || !specialtyServices.isSpecialty(request.getHealthPlanId()))) {
            // gói khám và dịch vụ khám chuyên khoa đi nhánh dịch vụ (đang bán do service quyết định dưới khóa); xét nghiệm và dịch vụ khác vẫn đóng
            throw new AppException(ErrorCode.APPOINTMENT_SERVICE_BOOKING_CLOSED);
        }
        return ResponseEntity.ok(
                new ApiResponse<>(appointmentService.createAppointment(request), "Appointment booked successfully"));
    }

    @PutMapping
    public ResponseEntity<?> updateAppointment(@RequestBody AppointmentRequest request) {
        appointmentService.update(request);
        return ResponseEntity.ok(
                new ApiResponse<>("", "Appointment updated successfully"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getAppointmentsForPayment(@PathVariable Integer id) {
        return ResponseEntity.ok(
                new ApiResponse<>(appointmentService.getAppointmentResponse(id), "success"));
    }

    @GetMapping
    public ResponseEntity<?> getAppointmentsByPhone(@RequestParam(value = "phone", required = false) String filter,
            @RequestParam(value = "date", required = false) LocalDate date,
            @RequestParam(value = "status", required = false) Appointment.AppointmentStatus status,
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "limit", defaultValue = "10") Integer limit) {
        Pageable pageable = Pageable.ofSize(limit).withPage(page - 1);
        return ResponseEntity.ok(
                new ApiResponse<>(appointmentService.findByPhone(filter, date, status, pageable), "success"));
    }

    @GetMapping("/me")
    public ResponseEntity<?> getMyAppointment(
            @RequestParam(value = "date", required = false) LocalDate date,
            @RequestParam(value = "status", required = false) Appointment.AppointmentStatus status,
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "limit", defaultValue = "10") Integer limit) {
        Pageable pageable = Pageable.ofSize(limit).withPage(page - 1);
        return ResponseEntity.ok(
                new ApiResponse<>(appointmentService.findMyAppointment(date, status, pageable), "success"));
    }

    @GetMapping("/invalid-services")
    public ResponseEntity<?> getInvalidServices(@RequestParam(value = "date", required = false) LocalDate date,
            @RequestParam(value = "time", required = false) LocalTime time,
            @RequestParam(value = "serviceId", required = false) Integer serviceId) {
        return ResponseEntity.ok(
                new ApiResponse<>(appointmentService.getInvalidServices(date, time, serviceId), "success"));
    }

    // Gio nhan lich con cho cua dich vu (cung quy tac voi POST nhanh dich vu); khong giu cho, khong theo benh nhan
    @GetMapping("/service-availability")
    public ResponseEntity<?> getServiceAvailability(@RequestParam(value = "serviceId", required = false) Integer serviceId,
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(
                new ApiResponse<>(appointmentService.getServiceAvailability(serviceId, date), "success"));
    }

    // D8-PKG: suất của gói trong ngày (chỉ đọc, không giữ chỗ)
    @GetMapping("/package-slots")
    public ResponseEntity<?> getPackageSlots(@RequestParam(value = "packageId", required = false) Integer packageId,
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        if (!packageAppointmentBooking.enabled()) {
            return ResponseEntity.notFound().build(); // D8-PKG tắt (pk.d8pkg.enabled=false): route không tồn tại
        }
        return ResponseEntity.ok(new ApiResponse<>(packageSlotQuery.slots(packageId, date), "success"));
    }

    // D8-PKG: hủy lịch gói trước tiếp nhận (lý do bắt buộc với lễ tân/admin)
    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancelPackageAppointment(@PathVariable Integer id,
            @RequestBody(required = false) java.util.Map<String, String> body) {
        if (!packageAppointmentBooking.enabled()) {
            return ResponseEntity.notFound().build();
        }
        String reason = body == null ? null : body.get("reason");
        return ResponseEntity.ok(new ApiResponse<>(packageCancelCommand.cancel(id, reason), "success"));
    }

    @PutMapping("/confirm")
    public ResponseEntity<?> confirmAppointment(@RequestBody AppointmentRequest appointmentRequest) {
        appointmentService.changeStatusAppointment(appointmentRequest);
        System.out.println("a");
        return ResponseEntity.ok(
                new ApiResponse<>("", "Appointment confirmed successfully"));
    }

    @GetMapping("/check-payment/{id}")
    public ResponseEntity<?> checkPaymentStatus(@PathVariable Integer id) {
        // kiểm quyền và 404 nằm trong checkPayment (cùng quy tắc GET /{id}); không tra lịch riêng ở đây để ID không có
        // và ID ngoài quyền cho cùng một phản hồi
        return ResponseEntity.ok(
                new ApiResponse<>(appointmentService.checkPayment(id), "Payment status retrieved successfully"));
    }

    @PostMapping("/send-email-success/{id}")
    public ResponseEntity<?> sendEmailSuccess(@PathVariable Integer id) {
        appointmentService.sendEmailAppointmentSuccess(id);
        return ResponseEntity.ok(
                new ApiResponse<>("", "Payment status retrieved successfully"));
    }

}
