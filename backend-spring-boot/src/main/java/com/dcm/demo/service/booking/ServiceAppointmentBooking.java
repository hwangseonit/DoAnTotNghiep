package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.PatientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Nhánh đặt lịch tiếp nhận theo dịch vụ. Chạy trong transaction READ_COMMITTED của
 * AppointmentServiceImpl.createAppointment (REQUIRES_NEW, timeout 10 giây); tự nó không mở transaction.
 * <p>
 * Giao thức khóa: khóa dịch vụ rồi tới bệnh nhân (SELECT … FOR UPDATE), sau đó mới đọc lại trạng thái dịch vụ,
 * số chỗ đã chiếm và lịch của bệnh nhân từ DB, rồi ghi. Nhánh bác sĩ khóa bác sĩ → bệnh nhân; hai nhánh cùng lấy
 * bệnh nhân sau cùng nên không có chu trình khóa, và request đến sau thấy lịch nhánh kia vừa commit.
 * Khóa dịch vụ tuần tự hóa mọi lượt đặt của cùng dịch vụ (kể cả khác giờ). Bảo đảm chỉ áp dụng cho các đường ghi
 * tuân thủ giao thức này; PUT đổi lịch/đổi trạng thái tạm bị từ chối ở S1.
 */
@Component
@RequiredArgsConstructor
public class ServiceAppointmentBooking {
    private final BookingActorResolver actorResolver;
    private final BookingPatientAccess patientAccess;
    private final ServiceSlotPolicy slotPolicy;
    private final ExaminationServiceRepository serviceRepository;
    private final PatientRepository patientRepository;
    private final AppointmentRepository appointmentRepository;
    /**
     * Gói khám đặt như dịch vụ thường (D8-PKG đơn giản): kiểm đang bán và ghi phiên bản đã chốt. Tiêm tùy chọn để ctor cũ không đổi;
     * null (không có bean) hoặc không phải gói → hành vi dịch vụ như cũ.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.pkg.PackageAppointmentBooking packages;
    /** Khám chuyên khoa: kiểm đang bán theo từng dịch vụ (đọc dưới khóa dịch vụ); tùy chọn như {@link #packages}. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SpecialtyServices specialties;

    @Transactional(propagation = Propagation.MANDATORY)
    public Appointment book(AppointmentRequest request) {
        User actor = actorResolver.requireActor();
        if (request.getPatientId() == null || request.getDate() == null || request.getTime() == null
                || request.getPatientId() <= 0 || request.getHealthPlanId() == null || request.getHealthPlanId() <= 0) {
            throw new AppException(ErrorCode.APPOINTMENT_REQUEST_INVALID);
        }
        patientAccess.authorize(actor, request.getPatientId());

        DoctorSlotPolicy.Channel channel = BookingActorResolver.channelOf(actor);
        LocalDate date = request.getDate();
        LocalTime time = request.getTime();
        // Kiểm tra rẻ trước khi khóa (khoảng ngày/giờ quá khứ không phụ thuộc dữ liệu)
        reject(slotPolicy.evaluate(channel, slotPolicy.now(), date, time, Map.of(), List.of())
                .filter(r -> r == ServiceSlotPolicy.Rejection.DATE_OUT_OF_RANGE
                        || r == ServiceSlotPolicy.Rejection.TIME_PASSED));

        // Lỗi chờ khóa được dịch thành APPT_409_LOCK ở ngoài ranh giới transaction (AppointmentServiceImpl)
        HealthPlan plan = serviceRepository.lockById(request.getHealthPlanId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID));
        Patient patient = patientRepository.lockById(request.getPatientId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_PATIENT_INVALID));

        // Loại luồng đã chọn trước khi khóa (AppointmentServiceImpl) phải còn đúng dưới khóa: dịch vụ vừa thành gói theo luồng SUẤT D8
        // thì không ghi lịch gói thiếu suất ở nhánh này
        if (packages != null && packages.isOnlinePackage(plan.getId())) {
            throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        }
        // Gói: đang bán và phiên bản chốt (đọc dưới khóa dịch vụ); đóng bán trả APPT_409_PACKAGE_NOT_ON_SALE
        Optional<com.dcm.demo.service.pkg.PackageStore.VersionRow> packageVersion = packages == null ? Optional.empty() : packages.onSaleVersion(plan.getId());
        if (packageVersion.isEmpty() && specialties != null) {
            specialties.requireOnSale(plan.getId()); // dịch vụ khám chuyên khoa đóng bán → APPT_409_SERVICE_NOT_ON_SALE
        }
        // Đọc lại sau khóa, trực tiếp từ DB; trạng thái dịch vụ/thành phần lấy từ bản ghi vừa khóa
        Optional<ErrorCode> serviceProblem = ServiceSlotPolicy.serviceRejection(plan);
        if (serviceProblem.isPresent()) {
            throw new AppException(serviceProblem.get());
        }
        Map<LocalTime, Long> counts = slotPolicy.loadServiceCounts(plan.getId(), date);
        List<LocalTime> patientBusy = slotPolicy.loadPatientBusy(patient.getId(), date);
        LocalDateTime now = slotPolicy.now();
        reject(slotPolicy.evaluate(channel, now, date, time, counts, patientBusy));

        // Dựng từ các trường cho phép; trạng thái và giá do server quyết định
        Appointment appointment = new Appointment();
        appointment.setHealthPlan(plan);
        appointment.setDoctor(null);
        appointment.setPatient(patient);
        appointment.setDate(date);
        appointment.setTime(time);
        appointment.setSymptoms(request.getSymptoms());
        appointment.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
        appointment.setTotalAmount(packageVersion.map(v -> v.price()).orElse(plan.getPrice()));
        appointment.setBookingDate(now);
        appointment.setEmail(actor.getEmail());
        appointmentRepository.save(appointment);
        packageVersion.ifPresent(v -> packages.recordSimpleBooking(appointment.getId(), v.id()));
        return appointment;
    }

    private static void reject(Optional<ServiceSlotPolicy.Rejection> rejection) {
        if (rejection.isPresent()) {
            throw new AppException(rejection.get().errorCode());
        }
    }
}
