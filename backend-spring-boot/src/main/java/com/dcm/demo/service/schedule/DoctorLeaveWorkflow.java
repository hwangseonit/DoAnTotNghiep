package com.dcm.demo.service.schedule;

import com.dcm.demo.dto.request.LeaveRequest;
import com.dcm.demo.dto.response.LeaveResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.ScheduleImpactException;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Leave;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.schedule.ScheduleImpact.Report;
import com.dcm.demo.service.schedule.ScheduleImpact.View;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * DOCTOR-SCHEDULE-LEAVE: đơn nghỉ, tạm ngừng nhận lịch mới, duyệt và từ chối (local-dev/DOCTOR_SCHEDULE_API.md mục 3).
 * <ul>
 *   <li>Đơn mới luôn {@code CHO_DUYET} và chưa chặn đặt lịch. Admin có thể tạm khóa ({@code tam_khoa}) đơn còn chờ:
 *       từ đó chặn đặt lịch mới/ghi phân bổ trong khoảng nghỉ (lịch cũ còn nguyên).</li>
 *   <li>Duyệt chỉ khi không còn lịch hẹn/phân bổ trong khoảng nghỉ ({@code LEAVE_409_IMPACT} kèm danh sách); chuyển thẳng
 *       sang {@code DA_DUYET} trong một giao dịch. Từ chối được mọi đơn còn chờ, kể cả đã tạm khóa: lưu lý do, người và
 *       thời điểm xử lý, gỡ khóa của riêng đơn này.</li>
 *   <li>Đồng thời: mọi lệnh ghi khóa dòng bác sĩ (cùng khóa với lệnh đặt lịch nhánh bác sĩ) rồi khóa dòng đơn, đọc lại
 *       trạng thái sau khóa (READ COMMITTED). Hai admin xử lý cùng đơn: người sau thấy đơn không còn chờ →
 *       {@code LEAVE_409_DECIDED}.</li>
 *   <li>Bác sĩ chỉ sửa/rút đơn của chính mình ({@code LEAVE_403_OWNER}); sửa khi còn chờ và chưa tạm khóa, rút khi còn
 *       chờ (kể cả đã tạm khóa).</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class DoctorLeaveWorkflow {
    /** Mốc buổi thống nhất với ca làm ({@code ScheduleService#getShift}): Sáng 07–12, Chiều 12–18, Tối 18–23. */
    public static final LocalTime MORNING_START = LocalTime.of(7, 0);
    public static final LocalTime AFTERNOON_START = LocalTime.of(12, 0);
    public static final LocalTime EVENING_START = LocalTime.of(18, 0);
    public static final LocalTime EVENING_END = LocalTime.of(23, 0);
    private static final int MAX_REASON = 500;

    private final AccountGuard accountGuard;
    private final LeaveRepository leaves;
    private final DoctorRepository doctors;
    private final ScheduleImpactQuery impactQuery;
    private final Clock clock;

    // ------------------------------------------------------------------------------------------------ đọc

    @Transactional(readOnly = true)
    public List<LeaveResponse> list(Integer doctorId, LocalDate date, Leave.leaveStatus status) {
        User actor = accountGuard.requireActiveUser();
        if (actor.getRole() != User.Role.ADMIN && actor.getRole() != User.Role.LE_TAN) {
            throw new AppException(ErrorCode.ACCOUNT_FORBIDDEN);
        }
        return leaves.findByDateAndLeaveStatus(date, status, doctorId).stream().map(DoctorLeaveWorkflow::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<LeaveResponse> mine(LocalDate date, Leave.leaveStatus status) {
        Doctor doctor = requireDoctorAccount(accountGuard.requireActiveUser());
        return leaves.findByDateAndLeaveStatus(date, status, doctor.getId()).stream().map(DoctorLeaveWorkflow::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<LeaveResponse> ofDoctor(Integer doctorId, LocalDate date, Leave.leaveStatus status) {
        User actor = accountGuard.requireActiveUser();
        if (actor.getRole() == User.Role.BAC_SI) {
            if (actor.getDoctor() == null || !Objects.equals(actor.getDoctor().getId(), doctorId)) {
                throw new AppException(ErrorCode.LEAVE_NOT_OWNER);
            }
        } else if (actor.getRole() != User.Role.ADMIN && actor.getRole() != User.Role.LE_TAN) {
            throw new AppException(ErrorCode.ACCOUNT_FORBIDDEN);
        }
        return leaves.findByDateAndLeaveStatus(date, status, doctorId).stream().map(DoctorLeaveWorkflow::toResponse).toList();
    }

    /** Danh sách ảnh hưởng của khoảng nghỉ: ADMIN, LE_TAN đủ trường; bác sĩ chủ đơn không thấy thông tin bệnh nhân. */
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Report impact(Integer id) {
        User actor = accountGuard.requireActiveUser();
        Leave leave = leaves.findById(id).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        View view;
        if (actor.getRole() == User.Role.ADMIN || actor.getRole() == User.Role.LE_TAN) {
            view = View.FULL;
        } else if (isOwner(actor, leave)) {
            view = View.LIMITED;
        } else {
            throw new AppException(ErrorCode.LEAVE_NOT_OWNER);
        }
        return impactQuery.forLeave(leave, view);
    }

    // ------------------------------------------------------------------------------------------------ ghi

    /** Bác sĩ gửi cho chính mình; ADMIN gửi thay (cần doctorId). Mỗi buổi một đơn {@code CHO_DUYET}. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<LeaveResponse> create(LeaveRequest request) {
        User actor = accountGuard.requireActiveUser();
        Integer doctorId;
        if (actor.getRole() == User.Role.BAC_SI) {
            doctorId = requireDoctorAccount(actor).getId();
        } else if (actor.getRole() == User.Role.ADMIN) {
            if (request == null || request.getDoctorId() == null) {
                throw new AppException(ErrorCode.LEAVE_REQUEST_INVALID);
            }
            doctorId = request.getDoctorId();
        } else {
            throw new AppException(ErrorCode.ACCOUNT_FORBIDDEN);
        }
        if (request == null || request.getDay() == null || request.getShifts() == null || request.getShifts().isEmpty()
                || request.getShifts().stream().anyMatch(Objects::isNull) || request.getDay().isBefore(LocalDate.now(clock))) {
            throw new AppException(ErrorCode.LEAVE_REQUEST_INVALID);
        }
        Doctor doctor = doctors.lockById(doctorId).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        List<Leave> existing = leaves.findActiveOfDoctorOnDate(request.getDay(), doctor.getId());
        List<Leave> created = new ArrayList<>();
        for (Leave.type type : new LinkedHashSet<>(request.getShifts())) {
            Leave leave = new Leave();
            leave.setDoctor(doctor);
            leave.setDate(request.getDay());
            leave.setReason(request.getReason());
            leave.setLeaveStatus(Leave.leaveStatus.CHO_DUYET);
            leave.setSuspended(false);
            leave.setSubmitDate(LocalDate.now(clock));
            applyShift(leave, type);
            requireNoOverlap(leave, existing);
            existing = new ArrayList<>(existing);
            existing.add(leave);
            created.add(leaves.save(leave));
        }
        return created.stream().map(DoctorLeaveWorkflow::toResponse).toList();
    }

    /** Bác sĩ chủ đơn sửa ngày/buổi/lý do khi đơn còn chờ và chưa tạm khóa. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LeaveResponse update(Integer id, LeaveRequest request) {
        User actor = accountGuard.requireActiveUser();
        Leave leave = lockLeave(id);
        if (!isOwner(actor, leave)) {
            throw new AppException(ErrorCode.LEAVE_NOT_OWNER);
        }
        requirePending(leave);
        if (Boolean.TRUE.equals(leave.getSuspended())) {
            throw new AppException(ErrorCode.LEAVE_LOCKED);
        }
        if (request != null) {
            if (request.getShifts() != null && request.getShifts().size() > 1) {
                throw new AppException(ErrorCode.LEAVE_REQUEST_INVALID);
            }
            if (request.getDay() != null) {
                if (request.getDay().isBefore(LocalDate.now(clock))) {
                    throw new AppException(ErrorCode.LEAVE_REQUEST_INVALID);
                }
                leave.setDate(request.getDay());
            }
            if (request.getShifts() != null && !request.getShifts().isEmpty()) {
                if (request.getShifts().get(0) == null) {
                    throw new AppException(ErrorCode.LEAVE_REQUEST_INVALID);
                }
                applyShift(leave, request.getShifts().get(0));
            }
            if (request.getReason() != null) {
                leave.setReason(request.getReason());
            }
        }
        requireNoOverlap(leave, leaves.findActiveOfDoctorOnDate(leave.getDate(), leave.getDoctor().getId()));
        return toResponse(leaves.save(leave));
    }

    /** Bác sĩ chủ đơn rút đơn còn chờ (kể cả đã tạm khóa): xóa đơn, gỡ khóa của riêng đơn này. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdraw(Integer id) {
        User actor = accountGuard.requireActiveUser();
        Leave leave = lockLeave(id);
        if (!isOwner(actor, leave)) {
            throw new AppException(ErrorCode.LEAVE_NOT_OWNER);
        }
        requirePending(leave);
        leaves.delete(leave);
    }

    /** ADMIN tạm ngừng nhận lịch mới theo đơn còn chờ; gửi lặp không đổi gì. Không bị chặn bởi ảnh hưởng. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LeaveResponse suspend(Integer id) {
        User admin = accountGuard.requireActiveAdmin();
        Leave leave = lockLeave(id);
        requirePending(leave);
        if (!Boolean.TRUE.equals(leave.getSuspended())) {
            leave.setSuspended(true);
            leave.setSuspendedAt(LocalDateTime.now(clock));
            leave.setSuspendedBy(admin);
            leaves.save(leave);
        }
        return toResponse(leave);
    }

    /** ADMIN duyệt: kiểm lại ảnh hưởng dưới khóa; còn vướng → LEAVE_409_IMPACT kèm danh sách, không ghi gì. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LeaveResponse approve(Integer id) {
        User admin = accountGuard.requireActiveAdmin();
        Leave leave = lockLeave(id);
        requirePending(leave);
        Report impact = impactQuery.forLeave(leave, View.FULL);
        if (impact.blocking()) {
            throw new ScheduleImpactException(ErrorCode.LEAVE_IMPACT, impact);
        }
        leave.setLeaveStatus(Leave.leaveStatus.DA_DUYET);
        leave.setApprover(admin);
        leave.setDecidedAt(LocalDateTime.now(clock));
        return toResponse(leaves.save(leave));
    }

    /** ADMIN từ chối đơn còn chờ (kể cả đã tạm khóa); lý do bắt buộc; gỡ khóa của riêng đơn này. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LeaveResponse reject(Integer id, String reason) {
        User admin = accountGuard.requireActiveAdmin();
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_REASON) {
            throw new AppException(ErrorCode.LEAVE_REASON_REQUIRED);
        }
        Leave leave = lockLeave(id);
        requirePending(leave);
        leave.setLeaveStatus(Leave.leaveStatus.TU_CHOI);
        leave.setRejectReason(trimmed);
        leave.setSuspended(false);
        leave.setApprover(admin);
        leave.setDecidedAt(LocalDateTime.now(clock));
        return toResponse(leaves.save(leave));
    }

    // ------------------------------------------------------------------------------------------------ nội bộ

    /** Khóa dòng bác sĩ (cùng khóa với lệnh đặt lịch nhánh bác sĩ) rồi khóa và đọc lại đơn. */
    private Leave lockLeave(Integer id) {
        if (id == null) {
            throw new AppException(ErrorCode.RECORD_NOTFOUND);
        }
        Integer doctorId = leaves.findDoctorIdById(id).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        doctors.lockById(doctorId).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        Leave leave = leaves.lockById(id).orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        if (leave.getDoctor() == null || !Objects.equals(leave.getDoctor().getId(), doctorId)) {
            throw new AppException(ErrorCode.RECORD_NOTFOUND);
        }
        return leave;
    }

    private static void requirePending(Leave leave) {
        if (leave.getLeaveStatus() != Leave.leaveStatus.CHO_DUYET) {
            throw new AppException(ErrorCode.LEAVE_DECIDED);
        }
    }

    private static boolean isOwner(User actor, Leave leave) {
        return actor.getRole() == User.Role.BAC_SI && actor.getDoctor() != null && leave.getDoctor() != null
                && Objects.equals(actor.getDoctor().getId(), leave.getDoctor().getId());
    }

    private static Doctor requireDoctorAccount(User actor) {
        if (actor.getRole() != User.Role.BAC_SI || actor.getDoctor() == null) {
            throw new AppException(ErrorCode.LEAVE_NOT_OWNER);
        }
        return actor.getDoctor();
    }

    private static void requireNoOverlap(Leave leave, List<Leave> others) {
        ScheduleImpact.Span mine = ScheduleImpactQuery.spanOf(leave.getStartTime(), leave.getEndTime());
        for (Leave other : others) {
            if (other == leave || (other.getId() != null && other.getId().equals(leave.getId()))) {
                continue;
            }
            ScheduleImpact.Span span = ScheduleImpactQuery.spanOf(other.getStartTime(), other.getEndTime());
            if (span.overlaps(mine.start(), mine.end())) {
                throw new AppException(ErrorCode.LEAVE_DUPLICATE);
            }
        }
    }

    public static void applyShift(Leave leave, Leave.type type) {
        switch (type) {
            case SANG -> {
                leave.setStartTime(MORNING_START);
                leave.setEndTime(AFTERNOON_START);
            }
            case CHIEU -> {
                leave.setStartTime(AFTERNOON_START);
                leave.setEndTime(EVENING_START);
            }
            case TOI -> {
                leave.setStartTime(EVENING_START);
                leave.setEndTime(EVENING_END);
            }
        }
    }

    public static LeaveResponse toResponse(Leave leave) {
        LeaveResponse response = new LeaveResponse();
        response.setId(leave.getId());
        response.setDoctorId(leave.getDoctor() == null ? null : leave.getDoctor().getId());
        response.setDoctorName(leave.getDoctor() == null ? null : leave.getDoctor().getFullName());
        response.setDate(leave.getDate());
        response.setStartTime(leave.getStartTime());
        response.setEndTime(leave.getEndTime());
        response.setSubmitDate(leave.getSubmitDate());
        response.setReason(leave.getReason());
        response.setLeaveStatus(leave.getLeaveStatus());
        response.setSuspended(Boolean.TRUE.equals(leave.getSuspended()));
        response.setSuspendedAt(leave.getSuspendedAt());
        response.setSuspendedById(leave.getSuspendedBy() == null ? null : leave.getSuspendedBy().getId());
        response.setBlocking(leave.isBlocking());
        response.setDecidedAt(leave.getDecidedAt());
        response.setDecidedById(leave.getApprover() == null ? null : leave.getApprover().getId());
        response.setUserApprover(leave.getLeaveStatus() == Leave.leaveStatus.CHO_DUYET || leave.getApprover() == null
                ? null : leave.getApprover().getName());
        response.setRejectReason(leave.getRejectReason());
        return response;
    }
}
