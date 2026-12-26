package com.dcm.demo.service.booking;

import com.dcm.demo.dto.response.ServiceAvailabilityResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.repository.ExaminationServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * GET giờ nhận lịch còn chỗ của dịch vụ: cùng kiểm tra dịch vụ ({@link ServiceSlotPolicy#serviceRejection}) và cùng
 * hàm quyết định giờ ({@link ServiceSlotPolicy#evaluate}) với POST. Không cache (phụ thuộc giờ hiện tại và kênh),
 * không giữ chỗ, không có ngữ cảnh bệnh nhân. Ngày ngoài khoảng được đặt trả các nhóm rỗng.
 */
@Component
@RequiredArgsConstructor
public class ServiceAvailabilityQuery {
    private final BookingActorResolver actorResolver;
    private final ServiceSlotPolicy slotPolicy;
    private final ExaminationServiceRepository serviceRepository;
    /** Gói khám đặt như dịch vụ thường: đóng bán thì báo ngay APPT_409_PACKAGE_NOT_ON_SALE; tiêm tùy chọn (ctor cũ không đổi). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.pkg.PackageAppointmentBooking packages;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SpecialtyServices specialties;

    @Transactional(readOnly = true)
    public ServiceAvailabilityResponse availability(Integer serviceId, LocalDate date) {
        if (serviceId == null || serviceId <= 0 || date == null) {
            throw new AppException(ErrorCode.APPOINTMENT_REQUEST_INVALID);
        }
        HealthPlan plan = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID));
        if (packages != null) {
            packages.onSaleVersion(plan.getId());
        }
        if (specialties != null) {
            specialties.requireOnSale(plan.getId());
        }
        Optional<ErrorCode> serviceProblem = ServiceSlotPolicy.serviceRejection(plan);
        if (serviceProblem.isPresent()) {
            throw new AppException(serviceProblem.get());
        }

        DoctorSlotPolicy.Channel channel = BookingActorResolver.channelOf(actorResolver.currentActor().orElse(null));
        LocalDateTime now = slotPolicy.now();
        Map<LocalTime, Long> counts = slotPolicy.loadServiceCounts(plan.getId(), date);
        List<ServiceAvailabilityResponse.ShiftGroup> groups = ServiceSlotPolicy.SHIFTS.stream()
                .map(shift -> new ServiceAvailabilityResponse.ShiftGroup(shift.shift(),
                        slotPolicy.availableStarts(shift, channel, now, date, counts)))
                .toList();
        return new ServiceAvailabilityResponse(plan.getId(), date, plan.getPrice(), ServiceSlotPolicy.SLOT_MINUTES,
                slotPolicy.capacity(), groups);
    }
}
