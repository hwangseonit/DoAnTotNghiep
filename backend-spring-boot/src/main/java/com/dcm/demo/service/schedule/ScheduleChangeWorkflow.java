package com.dcm.demo.service.schedule;

import com.dcm.demo.dto.request.ScheduleRequest;
import com.dcm.demo.dto.response.ScheduleResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.ScheduleImpactException;
import com.dcm.demo.mapper.ScheduleMapper;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.schedule.ScheduleImpact.Report;
import com.dcm.demo.service.schedule.ScheduleImpact.Span;
import com.dcm.demo.service.schedule.ScheduleImpact.View;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.util.List;

/**
 * DOCTOR-SCHEDULE-LEAVE: sửa và xóa ca tuần có kiểm ảnh hưởng (local-dev/DOCTOR_SCHEDULE_API.md mục 2). Phần giờ bị mất
 * = khoảng cũ trừ khoảng mới (đổi thứ thì mất toàn bộ khoảng cũ); xét mọi lần lặp tương lai của thứ cũ. Còn lịch hẹn hoặc
 * phân bổ trong phần bị mất → {@code SCH_409_IMPACT} kèm danh sách, không ghi gì. Khóa dòng bác sĩ trước rồi đọc lại ca
 * (cùng khóa với tạo ca và đặt lịch nhánh bác sĩ).
 */
@Service
@RequiredArgsConstructor
public class ScheduleChangeWorkflow {
    private final AccountGuard accountGuard;
    private final ScheduleRepository schedules;
    private final DoctorRepository doctors;
    private final ScheduleMapper mapper;
    private final ScheduleImpactQuery impactQuery;

    /**
     * Danh sách ca tuần của một bác sĩ (có id ca để sửa/xóa), sắp theo thứ rồi giờ bắt đầu; {@code day} tùy chọn.
     * ADMIN, LE_TAN, hoặc chính bác sĩ đó.
     */
    @Transactional(readOnly = true)
    public List<ScheduleResponse> list(Integer doctorId, DayOfWeek day) {
        User actor = accountGuard.requireActiveUser();
        if (doctorId == null) {
            throw new AppException(ErrorCode.SCHEDULE_REQUEST_INVALID);
        }
        boolean self = actor.getRole() == User.Role.BAC_SI && actor.getDoctor() != null && doctorId.equals(actor.getDoctor().getId());
        if (!self && actor.getRole() != User.Role.ADMIN && actor.getRole() != User.Role.LE_TAN) {
            throw new AppException(ErrorCode.ACCOUNT_FORBIDDEN);
        }
        return schedules.findByOption(doctorId, null, day, null).stream()
                .sorted(java.util.Comparator.comparing(Schedule::getDay).thenComparing(Schedule::getStartTime))
                .map(ScheduleChangeWorkflow::toResponse).toList();
    }

    static ScheduleResponse toResponse(Schedule schedule) {
        ScheduleResponse response = new ScheduleResponse();
        response.setId(schedule.getId());
        response.setDay(schedule.getDay());
        response.setStartTime(schedule.getStartTime());
        response.setEndTime(schedule.getEndTime());
        response.setShift(schedule.getShift());
        if (schedule.getDoctor() != null) {
            com.dcm.demo.dto.response.DoctorResponse doctor = new com.dcm.demo.dto.response.DoctorResponse();
            doctor.setId(schedule.getDoctor().getId());
            doctor.setFullName(schedule.getDoctor().getFullName());
            response.setDoctor(doctor);
        }
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScheduleResponse update(Integer id, ScheduleRequest request) {
        accountGuard.requireActiveAdmin();
        if (request == null || request.getDay() == null) {
            throw new AppException(ErrorCode.SCHEDULE_REQUEST_INVALID);
        }
        Schedule.Shift shift = validTimes(request.getStartTime(), request.getEndTime());
        Schedule schedule = lockSchedule(id);
        Integer doctorId = schedule.getDoctor().getId();
        boolean overlap = schedules.findByDayAndDoctorId(request.getDay(), doctorId).stream()
                .filter(other -> !other.getId().equals(schedule.getId()))
                .anyMatch(other -> request.getStartTime().isBefore(other.getEndTime())
                        && request.getEndTime().isAfter(other.getStartTime()));
        if (overlap) {
            throw new AppException(ErrorCode.SCHEDULE_DUPLICATE);
        }
        Span old = ScheduleImpactQuery.spanOf(schedule.getStartTime(), schedule.getEndTime());
        Span kept = request.getDay() == schedule.getDay()
                ? ScheduleImpactQuery.spanOf(request.getStartTime(), request.getEndTime()) : null;
        Report impact = impactQuery.forWeekly(doctorId, schedule.getDay(), ScheduleImpactQuery.lost(old, kept), View.FULL);
        if (impact.blocking()) {
            throw new ScheduleImpactException(ErrorCode.SCHEDULE_IMPACT, impact);
        }
        schedule.setDay(request.getDay());
        schedule.setStartTime(request.getStartTime());
        schedule.setEndTime(request.getEndTime());
        schedule.setShift(shift);
        return mapper.toResponse(schedules.save(schedule));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Integer id) {
        accountGuard.requireActiveAdmin();
        Schedule schedule = lockSchedule(id);
        Span old = ScheduleImpactQuery.spanOf(schedule.getStartTime(), schedule.getEndTime());
        Report impact = impactQuery.forWeekly(schedule.getDoctor().getId(), schedule.getDay(), List.of(old), View.FULL);
        if (impact.blocking()) {
            throw new ScheduleImpactException(ErrorCode.SCHEDULE_IMPACT, impact);
        }
        schedules.delete(schedule);
    }

    /** Xem trước: đủ day/startTime/endTime = sửa; bỏ trống cả ba = xóa; thiếu một phần = SCH_400_REQ. ADMIN, LE_TAN. */
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Report preview(Integer id, DayOfWeek day, LocalTime start, LocalTime end) {
        User actor = accountGuard.requireActiveUser();
        if (actor.getRole() != User.Role.ADMIN && actor.getRole() != User.Role.LE_TAN) {
            throw new AppException(ErrorCode.ACCOUNT_FORBIDDEN);
        }
        Schedule schedule = schedules.findById(id == null ? -1 : id).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        Span old = ScheduleImpactQuery.spanOf(schedule.getStartTime(), schedule.getEndTime());
        boolean none = day == null && start == null && end == null;
        boolean all = day != null && start != null && end != null;
        if (!none && !all) {
            throw new AppException(ErrorCode.SCHEDULE_REQUEST_INVALID);
        }
        List<Span> lost;
        if (none) {
            lost = List.of(old);
        } else {
            validTimes(start, end);
            lost = ScheduleImpactQuery.lost(old, day == schedule.getDay() ? ScheduleImpactQuery.spanOf(start, end) : null);
        }
        return impactQuery.forWeekly(schedule.getDoctor().getId(), schedule.getDay(), lost, View.FULL);
    }

    private Schedule lockSchedule(Integer id) {
        if (id == null) {
            throw new AppException(ErrorCode.RECORD_NOTFOUND);
        }
        Integer doctorId = schedules.findDoctorIdById(id).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        doctors.lockById(doctorId).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        Schedule schedule = schedules.findById(id).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        if (schedule.getDoctor() == null || !schedule.getDoctor().getId().equals(doctorId)) {
            throw new AppException(ErrorCode.RECORD_NOTFOUND);
        }
        return schedule;
    }

    /** Cùng quy tắc với tạo ca: dài đúng 60 phút, giờ bắt đầu thuộc một buổi. */
    private Schedule.Shift validTimes(LocalTime start, LocalTime end) {
        if (start == null || end == null || Duration.between(start, end).toMinutes() != 60) {
            throw new AppException(ErrorCode.SLOT_INVALID);
        }
        Schedule.Shift shift = com.dcm.demo.service.impl.ScheduleServiceImpl.shiftOf(start);
        if (shift == null) {
            throw new AppException(ErrorCode.SLOT_INVALID);
        }
        return shift;
    }
}
