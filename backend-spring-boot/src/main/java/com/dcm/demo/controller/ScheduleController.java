package com.dcm.demo.controller;

import com.dcm.demo.dto.request.LeaveRequest;
import com.dcm.demo.dto.request.ScheduleRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.model.Leave;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.service.interfaces.ScheduleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/schedules")
@RequiredArgsConstructor
public class ScheduleController {
    private final ScheduleService scheduleService;
    /**
     * DOCTOR-SCHEDULE-LEAVE: luồng mới (quyền, khóa, kiểm ảnh hưởng). Không bắt buộc để test lát cắt cũ dựng controller
     * không cần các bean này; khi chạy ứng dụng thì luôn có và endpoint cũ đi qua luồng mới.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.schedule.DoctorLeaveWorkflow leaveWorkflow;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.schedule.ScheduleChangeWorkflow changeWorkflow;

    @PostMapping
    public ResponseEntity<?> createSchedule(@RequestBody ScheduleRequest request) {
        return ResponseEntity.ok(
                new ApiResponse<>(scheduleService.create(request), "create schedule success")
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteSchedule(@PathVariable Integer id) {
        if (changeWorkflow != null) {
            changeWorkflow.delete(id);   // kiểm lịch hẹn/phân bổ tương lai trong ca bị xóa (SCH_409_IMPACT)
        } else {
            scheduleService.delete(id);
        }
        return ResponseEntity.ok(
                new ApiResponse<>("", "delete schedule success")
        );
    }
    @GetMapping("/available")
    public ResponseEntity<?> getAvailableSlots(
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            @RequestParam(required = false) Integer departmentId,
            @RequestParam(required = false) Integer doctorId,
            @RequestParam(required = false) Schedule.Shift shift
    ) {
        return ResponseEntity.ok(
                new ApiResponse<>(scheduleService.filterSchedules(
                        departmentId,
                        doctorId,
                        startDate,
                        endDate,
                        shift
                ), "get available slots success")
        );
    }
    @GetMapping("/leave/me")
    public ResponseEntity<?> getMyLeaves(
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) Leave.leaveStatus status
    ) {
        return ResponseEntity.ok(
                new ApiResponse<>(leaveWorkflow != null ? leaveWorkflow.mine(date, status)
                        : scheduleService.getLeaveByDoctor(date, status), "get my leaves success")
        );
    }
    @PostMapping("/leave")
    public ResponseEntity<?> createLeave(@RequestBody LeaveRequest request) {
        if (leaveWorkflow != null) {
            return ResponseEntity.ok(new ApiResponse<>(leaveWorkflow.create(request), "create leave success"));
        }
        scheduleService.createLeave(request);
        return ResponseEntity.ok(
                new ApiResponse<>("", "create leave success")
        );
    }
    @PutMapping("/leave")
    public ResponseEntity<?> updateSchedule(@RequestBody LeaveRequest request) {
        if (leaveWorkflow != null) {
            // endpoint cũ: leaveStatus=DA_DUYET → duyệt, TU_CHOI → từ chối (lý do ở rejectReason), còn lại → chủ đơn sửa
            Integer id = request == null ? null : request.getId();
            Leave.leaveStatus target = request == null ? null : request.getLeaveStatus();
            Object result = target == Leave.leaveStatus.DA_DUYET ? leaveWorkflow.approve(id)
                    : target == Leave.leaveStatus.TU_CHOI ? leaveWorkflow.reject(id, request.getRejectReason())
                    : leaveWorkflow.update(id, request);
            return ResponseEntity.ok(new ApiResponse<>(result, "update schedule success"));
        }
        scheduleService.updateLeave(request);
        return ResponseEntity.ok(
                new ApiResponse<>("", "update schedule success")
        );
    }
    @DeleteMapping("/leave")
    public ResponseEntity<?> deleteLeave(@RequestBody LeaveRequest request) {
        if (leaveWorkflow != null) {
            leaveWorkflow.withdraw(request == null ? null : request.getId());
            return ResponseEntity.ok(new ApiResponse<>("", "delete leave success"));
        }
        scheduleService.deleteLeave(request.getId());
        return ResponseEntity.ok(
                new ApiResponse<>("", "delete leave success")
        );
    }

    @GetMapping("/leave/doctor/{doctorId}")
    public ResponseEntity<?> getMyLeaves(
            @PathVariable Integer doctorId,
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) Leave.leaveStatus status
    ) {
        return ResponseEntity.ok(
                new ApiResponse<>(leaveWorkflow != null ? leaveWorkflow.ofDoctor(doctorId, date, status)
                        : scheduleService.getLeaveByDoctorId(doctorId, date, status), "get my leaves success")
        );
    }

}
