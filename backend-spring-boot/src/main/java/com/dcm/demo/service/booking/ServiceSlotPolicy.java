package com.dcm.demo.service.booking;

import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.repository.AppointmentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Quy tắc lịch hẹn tiếp nhận theo dịch vụ (DICH_VU, XET_NGHIEM), dùng chung cho
 * GET /api/appointments/service-availability và POST /api/appointments (nhánh dịch vụ).
 * Mọi quyết định giờ đi qua {@link #evaluate}; GET chỉ lọc lưới bằng chính hàm đó.
 * <ul>
 *   <li>Giờ phục vụ chung 07:00–11:30 và 13:00–16:30; khung 30 phút nằm trọn trong giờ phục vụ
 *       (sáng 07:00…11:00, chiều 13:00…16:00, tổng 16 khung). Là giờ đến tiếp nhận, không phải thời gian hoàn thành.</li>
 *   <li>Khoảng ngày và giờ tương lai: cùng quy tắc nhánh bác sĩ ({@link DoctorSlotPolicy#windowRejection}).</li>
 *   <li>Sức chứa: số bản ghi chiếm chỗ theo dịch vụ + ngày + giờ bắt đầu (không theo phòng/thành phần), mặc định 5.</li>
 *   <li>Bệnh nhân không được có lịch chiếm chỗ giao khoảng 30 phút, ở bất kỳ nhánh nào; liền kề được phép.</li>
 * </ul>
 */
@Component
public class ServiceSlotPolicy {
    public static final int SLOT_MINUTES = DoctorSlotPolicy.SLOT_MINUTES;
    public static final int DEFAULT_CAPACITY = 5;
    public static final int MAX_CAPACITY = 1000;
    public static final Set<HealthPlan.ServiceType> BOOKABLE_TYPES =
            Set.of(HealthPlan.ServiceType.DICH_VU, HealthPlan.ServiceType.XET_NGHIEM);

    /** Một ca nhận lịch: nhãn và khoảng giờ phục vụ [bắt đầu, kết thúc). */
    public record ServiceShift(String shift, LocalTime start, LocalTime end) {
        public List<LocalTime> starts() {
            List<LocalTime> result = new java.util.ArrayList<>();
            for (LocalTime t = start; !t.plusMinutes(SLOT_MINUTES).isAfter(end); t = t.plusMinutes(SLOT_MINUTES)) {
                result.add(t);
            }
            return List.copyOf(result);
        }
    }

    public static final List<ServiceShift> SHIFTS = List.of(
            new ServiceShift("SANG", LocalTime.of(7, 0), LocalTime.of(11, 30)),
            new ServiceShift("CHIEU", LocalTime.of(13, 0), LocalTime.of(16, 30)));

    public enum Rejection {
        DATE_OUT_OF_RANGE(ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE),
        TIME_PASSED(ErrorCode.APPOINTMENT_TIME_PASSED),
        NOT_ON_SERVICE_GRID(ErrorCode.APPOINTMENT_SERVICE_SLOT_INVALID),
        SERVICE_FULL(ErrorCode.APPOINTMENT_SERVICE_FULL),
        PATIENT_BUSY(ErrorCode.APPOINTMENT_PATIENT_BUSY);

        private final ErrorCode errorCode;

        Rejection(ErrorCode errorCode) {
            this.errorCode = errorCode;
        }

        public ErrorCode errorCode() {
            return errorCode;
        }
    }

    private final AppointmentRepository appointmentRepository;
    private final Clock clock;
    private final int capacity;

    public ServiceSlotPolicy(AppointmentRepository appointmentRepository, Clock clock,
                             @Value("${pk.booking.service.capacity:" + DEFAULT_CAPACITY + "}") int capacity) {
        if (capacity < 1 || capacity > MAX_CAPACITY) {
            throw new IllegalStateException("pk.booking.service.capacity phải trong khoảng 1.." + MAX_CAPACITY
                    + ", nhận được " + capacity);
        }
        this.appointmentRepository = appointmentRepository;
        this.clock = clock;
        this.capacity = capacity;
    }

    public int capacity() {
        return capacity;
    }

    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /**
     * Dịch vụ có được đặt không (không phụ thuộc giờ). Thứ tự cố định để lỗi trả về ổn định:
     * KB001 → gói chứa KB001 → dịch vụ không hoạt động/sai loại → thành phần không hoạt động → giá cấu hình sai.
     */
    public static Optional<ErrorCode> serviceRejection(HealthPlan plan) {
        if (plan == null) {
            return Optional.of(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
        if (HealthPlan.isExamFee(plan)) {
            return Optional.of(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        }
        List<healthPlanDetail> details = plan.getHealthPlanDetails() == null ? List.of() : plan.getHealthPlanDetails();
        if (details.stream().anyMatch(d -> d != null && HealthPlan.isExamFee(d.getServiceDetail()))) {
            return Optional.of(ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        }
        // Set.of(...).contains(null) ném NPE: loại NULL phải được loại trước
        if (!Boolean.TRUE.equals(plan.getStatus()) || plan.getType() == null || !BOOKABLE_TYPES.contains(plan.getType())) {
            return Optional.of(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
        if (details.stream().anyMatch(d -> d == null || d.getServiceDetail() == null
                || !Boolean.TRUE.equals(d.getServiceDetail().getStatus()))) {
            return Optional.of(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
        if (plan.getPrice() == null || plan.getPrice().signum() < 0) {
            return Optional.of(ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        }
        return Optional.empty();
    }

    /** Số lịch chiếm chỗ theo giờ bắt đầu của dịch vụ trong ngày, đọc trực tiếp từ DB. */
    public Map<LocalTime, Long> loadServiceCounts(Integer serviceId, LocalDate date) {
        Map<LocalTime, Long> counts = new HashMap<>();
        for (Object[] row : appointmentRepository.countOccupyingByServiceAndDate(serviceId, date, DoctorSlotPolicy.OCCUPYING)) {
            if (row != null && row[0] instanceof LocalTime time && row[1] instanceof Number count) {
                counts.merge(time, count.longValue(), Long::sum);
            }
        }
        return counts;
    }

    /** Lịch chiếm chỗ của bệnh nhân trong ngày ở mọi nhánh (cùng truy vấn và tập trạng thái với nhánh bác sĩ). */
    public List<LocalTime> loadPatientBusy(Integer patientId, LocalDate date) {
        return DoctorSlotPolicy.occupiedTimes(
                appointmentRepository.findOccupyingByPatientAndDate(patientId, date, DoctorSlotPolicy.OCCUPYING));
    }

    /** Khung bắt đầu hợp lệ: thuộc một ca và đúng giờ:phút (giây, nano bằng 0). */
    public static boolean onGrid(LocalTime time) {
        if (time == null || time.getSecond() != 0 || time.getNano() != 0) {
            return false;
        }
        return SHIFTS.stream().anyMatch(s -> s.starts().contains(time));
    }

    /** Điểm quyết định duy nhất về giờ: rỗng = đặt được. */
    public Optional<Rejection> evaluate(DoctorSlotPolicy.Channel channel, LocalDateTime now, LocalDate date,
                                        LocalTime time, Map<LocalTime, Long> serviceCounts,
                                        Collection<LocalTime> patientBusy) {
        Optional<DoctorSlotPolicy.Rejection> window = DoctorSlotPolicy.windowRejection(channel, now, date, time);
        if (window.isPresent()) {
            return Optional.of(window.get() == DoctorSlotPolicy.Rejection.DATE_OUT_OF_RANGE
                    ? Rejection.DATE_OUT_OF_RANGE : Rejection.TIME_PASSED);
        }
        if (!onGrid(time)) {
            return Optional.of(Rejection.NOT_ON_SERVICE_GRID);
        }
        if (serviceCounts.getOrDefault(time, 0L) >= capacity) {
            return Optional.of(Rejection.SERVICE_FULL);
        }
        if (DoctorSlotPolicy.overlapsSlot(time, patientBusy)) {
            return Optional.of(Rejection.PATIENT_BUSY);
        }
        return Optional.empty();
    }

    /** Giờ bắt đầu còn đặt được của một ca (GET; không có ngữ cảnh bệnh nhân, không giữ chỗ). */
    public List<LocalTime> availableStarts(ServiceShift shift, DoctorSlotPolicy.Channel channel, LocalDateTime now,
                                           LocalDate date, Map<LocalTime, Long> serviceCounts) {
        return shift.starts().stream()
                .filter(t -> evaluate(channel, now, date, t, serviceCounts, List.of()).isEmpty())
                .toList();
    }
}
