package com.dcm.demo.service.booking;

import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Leave;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.ScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Quy tắc suất khám theo bác sĩ, dùng chung cho GET /api/schedules/available và POST /api/appointments
 * (nhánh bác sĩ). Mọi quyết định đi qua {@link #evaluate}; {@link #availableStarts} chỉ lọc lưới bằng chính hàm đó.
 * <ul>
 *   <li>Suất 30 phút, nằm trọn trong khoảng làm việc thực tế của lịch (07:00–11:30 có 9 suất, không có 11:30).
 *       Nhãn ca chỉ dùng để lọc, không quyết định giờ hợp lệ.</li>
 *   <li>Bệnh nhân: từ ngày mai tới hôm nay + {@value #MAX_DAYS_AHEAD} ngày. Lễ tân/Admin: thêm hôm nay.
 *       Mọi kênh: giờ bắt đầu phải ở tương lai theo giờ phòng khám.</li>
 *   <li>Suất giao với nghỉ phép đã duyệt hoặc với lịch chiếm chỗ bị từ chối. Chiếm chỗ: DA_XAC_NHAN, HOAN_THANH,
 *       KHONG_DEN và lịch cũ có trạng thái NULL (xử lý thận trọng); HUY không chiếm chỗ.
 *       Lịch hiện có được coi là chiếm 30 phút kể từ giờ hẹn.</li>
 * </ul>
 * Khoảng ngày, tập chiếm chỗ và phép giao 30 phút của bệnh nhân dùng chung với nhánh dịch vụ ({@link ServiceSlotPolicy}).
 */
@Component
@RequiredArgsConstructor
public class DoctorSlotPolicy {
    public static final int SLOT_MINUTES = 30;
    public static final int MAX_DAYS_AHEAD = 8;
    public static final Set<Appointment.AppointmentStatus> OCCUPYING = EnumSet.of(
            Appointment.AppointmentStatus.DA_XAC_NHAN,
            Appointment.AppointmentStatus.HOAN_THANH,
            Appointment.AppointmentStatus.KHONG_DEN);

    private static final int END_OF_DAY = 24 * 60;

    private final ScheduleRepository scheduleRepository;
    private final LeaveRepository leaveRepository;
    private final AppointmentRepository appointmentRepository;
    private final Clock clock;

    public enum Channel { PATIENT, STAFF }

    public enum Rejection {
        DATE_OUT_OF_RANGE(ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE),
        TIME_PASSED(ErrorCode.APPOINTMENT_TIME_PASSED),
        NOT_ON_WORKING_GRID(ErrorCode.APPOINTMENT_SLOT_INVALID),
        DOCTOR_ON_LEAVE(ErrorCode.APPOINTMENT_DOCTOR_ON_LEAVE),
        DOCTOR_PAUSED(ErrorCode.APPOINTMENT_DOCTOR_PAUSED),
        DOCTOR_ALLOCATED(ErrorCode.APPOINTMENT_DOCTOR_ALLOCATED),
        DOCTOR_BUSY(ErrorCode.APPOINTMENT_DOCTOR_BUSY),
        PATIENT_BUSY(ErrorCode.APPOINTMENT_PATIENT_BUSY);

        private final ErrorCode errorCode;

        Rejection(ErrorCode errorCode) {
            this.errorCode = errorCode;
        }

        public ErrorCode errorCode() {
            return errorCode;
        }
    }

    /**
     * Dữ liệu một ngày của bác sĩ, đọc trực tiếp từ DB (không qua cache). {@code pausedLeaves}: đơn còn chờ mà admin đã
     * tạm ngừng nhận lịch mới (DOCTOR-SCHEDULE-LEAVE) — chặn đặt mới như nghỉ, nhưng mã lỗi riêng.
     */
    public record DoctorDay(List<Schedule> schedules, List<Leave> approvedLeaves, List<LocalTime> doctorBusy,
                            List<Leave> pausedLeaves, List<LocalTime> allocatedBuckets) {
        public DoctorDay(List<Schedule> schedules, List<Leave> approvedLeaves, List<LocalTime> doctorBusy) {
            this(schedules, approvedLeaves, doctorBusy, List.of(), List.of());
        }

        public DoctorDay(List<Schedule> schedules, List<Leave> approvedLeaves, List<LocalTime> doctorBusy, List<Leave> pausedLeaves) {
            this(schedules, approvedLeaves, doctorBusy, pausedLeaves, List.of());
        }

        public DoctorDay {
            pausedLeaves = pausedLeaves == null ? List.of() : pausedLeaves;
            allocatedBuckets = allocatedBuckets == null ? List.of() : allocatedBuckets;
        }
    }

    /**
     * DOCTOR-SCHEDULE-LEAVE FIX1: khung 30 phút bác sĩ đã phân bổ làm gói (không bắt buộc: thiếu bean thì không có phân bổ).
     * {@code allocatedBuckets} của {@link DoctorDay}: mỗi khung chiếm [khung, khung + 30') — cùng phép giao với lịch hẹn.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DoctorAllocationLookup allocationLookup;

    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    public DoctorDay loadDoctorDay(Integer doctorId, LocalDate date) {
        return new DoctorDay(
                scheduleRepository.findByDayAndDoctorId(date.getDayOfWeek(), doctorId),
                leaveRepository.findByDateAndDoctorIdAndLeaveStatus(date, doctorId, Leave.leaveStatus.DA_DUYET),
                occupiedTimes(appointmentRepository.findOccupyingByDoctorAndDate(doctorId, date, OCCUPYING)),
                leaveRepository.findSuspendedPending(date, doctorId),
                allocationLookup == null ? List.of() : allocationLookup.bucketsOf(doctorId, date));
    }

    /** Lịch chiếm chỗ của bệnh nhân trong ngày, ở mọi nhánh (bác sĩ và dịch vụ). */
    public List<LocalTime> loadPatientBusy(Integer patientId, LocalDate date) {
        return occupiedTimes(appointmentRepository.findOccupyingByPatientAndDate(patientId, date, OCCUPYING));
    }

    /** Trạng thái có chiếm chỗ không; NULL (dữ liệu cũ) được coi là chiếm chỗ. */
    public static boolean occupies(Appointment.AppointmentStatus status) {
        return status == null || OCCUPYING.contains(status);
    }

    public static List<LocalTime> occupiedTimes(Collection<Appointment> appointments) {
        return appointments.stream()
                .filter(a -> occupies(a.getStatus()) && a.getTime() != null)
                .map(Appointment::getTime)
                .toList();
    }

    /** Điểm quyết định duy nhất: rỗng = đặt được. Thứ tự kiểm tra cố định để lỗi trả về ổn định. */
    public Optional<Rejection> evaluate(Channel channel, LocalDateTime now, LocalDate date, LocalTime time,
                                        DoctorDay day, Collection<LocalTime> patientBusy) {
        Optional<Rejection> window = evaluateWindowOnly(channel, now, date, time);
        if (window.isPresent()) {
            return window;
        }
        if (day.schedules().stream().noneMatch(s -> gridStarts(s).contains(time))) {
            return Optional.of(Rejection.NOT_ON_WORKING_GRID);
        }
        int start = minuteOfDay(time);
        int end = start + SLOT_MINUTES;
        for (Leave leave : day.approvedLeaves()) {
            if (leaveOverlaps(leave, start, end)) {
                return Optional.of(Rejection.DOCTOR_ON_LEAVE);
            }
        }
        for (Leave leave : day.pausedLeaves()) {
            if (leaveOverlaps(leave, start, end)) {
                return Optional.of(Rejection.DOCTOR_PAUSED);
            }
        }
        if (overlapsAny(start, day.allocatedBuckets())) {
            return Optional.of(Rejection.DOCTOR_ALLOCATED);
        }
        if (overlapsAny(start, day.doctorBusy())) {
            return Optional.of(Rejection.DOCTOR_BUSY);
        }
        if (overlapsSlot(time, patientBusy)) {
            return Optional.of(Rejection.PATIENT_BUSY);
        }
        return Optional.empty();
    }

    /** Phần không phụ thuộc dữ liệu của {@link #evaluate}: khoảng ngày theo kênh và giờ bắt đầu ở tương lai. */
    public Optional<Rejection> evaluateWindowOnly(Channel channel, LocalDateTime now, LocalDate date, LocalTime time) {
        return windowRejection(channel, now, date, time);
    }

    /** Quy tắc khoảng ngày theo kênh và giờ tương lai, dùng chung cho nhánh bác sĩ và nhánh dịch vụ. */
    public static Optional<Rejection> windowRejection(Channel channel, LocalDateTime now, LocalDate date, LocalTime time) {
        LocalDate today = now.toLocalDate();
        LocalDate first = channel == Channel.STAFF ? today : today.plusDays(1);
        if (date.isBefore(first) || date.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {
            return Optional.of(Rejection.DATE_OUT_OF_RANGE);
        }
        if (!LocalDateTime.of(date, time).isAfter(now)) {
            return Optional.of(Rejection.TIME_PASSED);
        }
        return Optional.empty();
    }

    /** Các giờ bắt đầu đặt được của một lịch làm việc (GET dùng; không có ngữ cảnh bệnh nhân). */
    public List<LocalTime> availableStarts(Schedule schedule, Channel channel, LocalDateTime now, LocalDate date,
                                           DoctorDay day) {
        List<LocalTime> result = new ArrayList<>();
        for (LocalTime time : gridStarts(schedule)) {
            if (evaluate(channel, now, date, time, day, List.of()).isEmpty()) {
                result.add(time);
            }
        }
        return result;
    }

    /** Lưới suất 30 phút nằm trọn trong [bắt đầu, kết thúc) của lịch. */
    public static List<LocalTime> gridStarts(Schedule schedule) {
        if (schedule == null || schedule.getStartTime() == null || schedule.getEndTime() == null) {
            return List.of();
        }
        int start = minuteOfDay(schedule.getStartTime());
        int end = schedule.getEndTime().equals(LocalTime.MIDNIGHT) ? END_OF_DAY : minuteOfDay(schedule.getEndTime());
        if (schedule.getStartTime().getSecond() != 0 || schedule.getStartTime().getNano() != 0) {
            return List.of();
        }
        TreeSet<LocalTime> starts = new TreeSet<>();
        for (int t = start; t + SLOT_MINUTES <= end; t += SLOT_MINUTES) {
            starts.add(LocalTime.of(t / 60, t % 60));
        }
        return List.copyOf(starts);
    }

    /** Giờ đã có lịch chiếm chỗ nằm trong khoảng làm việc của lịch (giữ ý nghĩa trường invalidTimes). */
    public static List<LocalTime> bookedWithin(Schedule schedule, Collection<LocalTime> busy) {
        int start = minuteOfDay(schedule.getStartTime());
        int end = schedule.getEndTime().equals(LocalTime.MIDNIGHT) ? END_OF_DAY : minuteOfDay(schedule.getEndTime());
        return busy.stream()
                .filter(t -> minuteOfDay(t) >= start && minuteOfDay(t) < end)
                .sorted()
                .distinct()
                .toList();
    }

    /**
     * Nghỉ phép giao khoảng [start, end) (phút trong ngày). Giờ nghỉ NULL được coi là cả phần ngày đó
     * (bắt đầu NULL = 00:00, kết thúc NULL = 24:00) — dữ liệu thiếu không bao giờ mở ra suất khả dụng.
     */
    public static boolean leaveOverlaps(Leave leave, int start, int end) {
        int leaveStart = leave.getStartTime() == null ? 0 : minuteOfDay(leave.getStartTime());
        int leaveEnd = leave.getEndTime() == null || leave.getEndTime().equals(LocalTime.MIDNIGHT)
                ? END_OF_DAY : minuteOfDay(leave.getEndTime());
        return leaveStart < end && leaveEnd > start;
    }

    /** Lịch làm việc có giao nghỉ phép đã duyệt (ý nghĩa cũ của trường available ở GET). */
    public static boolean scheduleOverlapsLeave(Schedule schedule, Collection<Leave> approvedLeaves) {
        int start = minuteOfDay(schedule.getStartTime());
        int end = schedule.getEndTime().equals(LocalTime.MIDNIGHT) ? END_OF_DAY : minuteOfDay(schedule.getEndTime());
        return approvedLeaves.stream().anyMatch(leave -> leaveOverlaps(leave, start, end));
    }

    /** Khoảng [time, time+30') giao một lịch chiếm chỗ (mỗi lịch chiếm 30 phút kể từ giờ hẹn). Liền kề không giao. */
    public static boolean overlapsSlot(LocalTime time, Collection<LocalTime> busy) {
        return overlapsAny(minuteOfDay(time), busy);
    }

    private static boolean overlapsAny(int start, Collection<LocalTime> busy) {
        for (LocalTime other : busy) {
            int otherStart = minuteOfDay(other);
            if (otherStart < start + SLOT_MINUTES && otherStart + SLOT_MINUTES > start) {
                return true;
            }
        }
        return false;
    }

    private static int minuteOfDay(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }
}
