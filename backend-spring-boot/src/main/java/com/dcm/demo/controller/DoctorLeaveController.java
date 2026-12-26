package com.dcm.demo.controller;

import com.dcm.demo.dto.request.LeaveRequest;
import com.dcm.demo.dto.request.ScheduleRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.model.Leave;
import com.dcm.demo.service.schedule.DoctorLeaveWorkflow;
import com.dcm.demo.service.schedule.ScheduleChangeWorkflow;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;

/**
 * DOCTOR-SCHEDULE-LEAVE: endpoint mới của ca tuần và đơn nghỉ (local-dev/DOCTOR_SCHEDULE_API.md mục 2–3). Quyền và
 * kiểm khóa nằm ở {@link DoctorLeaveWorkflow} và {@link ScheduleChangeWorkflow}; endpoint cũ ở {@link ScheduleController}.
 */
@RestController
@RequestMapping("/api/schedules")
@RequiredArgsConstructor
public class DoctorLeaveController {
    private final DoctorLeaveWorkflow leaves;
    private final ScheduleChangeWorkflow changes;

    @GetMapping
    public ResponseEntity<?> listSchedules(@RequestParam(required = false) Integer doctorId,
                                           @RequestParam(required = false) DayOfWeek day) {
        return ResponseEntity.ok(new ApiResponse<>(changes.list(doctorId, day), "get schedules success"));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateSchedule(@PathVariable Integer id, @RequestBody ScheduleRequest request) {
        return ResponseEntity.ok(new ApiResponse<>(changes.update(id, request), "update schedule success"));
    }

    @GetMapping("/{id}/impact")
    public ResponseEntity<?> scheduleImpact(@PathVariable Integer id,
                                            @RequestParam(required = false) DayOfWeek day,
                                            @RequestParam(required = false) LocalTime startTime,
                                            @RequestParam(required = false) LocalTime endTime) {
        return ResponseEntity.ok(new ApiResponse<>(changes.preview(id, day, startTime, endTime), "schedule impact"));
    }

    @GetMapping("/leave")
    public ResponseEntity<?> listLeaves(@RequestParam(required = false) Integer doctorId,
                                        @RequestParam(required = false) LocalDate date,
                                        @RequestParam(required = false) Leave.leaveStatus status) {
        return ResponseEntity.ok(new ApiResponse<>(leaves.list(doctorId, date, status), "get leaves success"));
    }

    @GetMapping("/leave/{id}/impact")
    public ResponseEntity<?> leaveImpact(@PathVariable Integer id) {
        return ResponseEntity.ok(new ApiResponse<>(leaves.impact(id), "leave impact"));
    }

    @PutMapping("/leave/{id}")
    public ResponseEntity<?> updateLeave(@PathVariable Integer id, @RequestBody(required = false) LeaveRequest request) {
        return ResponseEntity.ok(new ApiResponse<>(leaves.update(id, request), "update leave success"));
    }

    @DeleteMapping("/leave/{id}")
    public ResponseEntity<?> withdrawLeave(@PathVariable Integer id) {
        leaves.withdraw(id);
        return ResponseEntity.ok(new ApiResponse<>("", "withdraw leave success"));
    }

    @PostMapping("/leave/{id}/suspend")
    public ResponseEntity<?> suspend(@PathVariable Integer id) {
        return ResponseEntity.ok(new ApiResponse<>(leaves.suspend(id), "suspend leave success"));
    }

    @PostMapping("/leave/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable Integer id) {
        return ResponseEntity.ok(new ApiResponse<>(leaves.approve(id), "approve leave success"));
    }

    @PostMapping("/leave/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable Integer id, @RequestBody(required = false) Map<String, String> body) {
        return ResponseEntity.ok(new ApiResponse<>(leaves.reject(id, body == null ? null : body.get("reason")),
                "reject leave success"));
    }
}
