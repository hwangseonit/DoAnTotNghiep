package com.dcm.demo.controller;

import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.ApiResponse;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.service.booking.AppointmentReceptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * D8-R1: tiếp nhận lịch hẹn theo bác sĩ và đường đọc khôi phục kết quả. Quyền kiểm ở service (ADMIN/LE_TAN đang hoạt
 * động); /api/** vẫn permitAll trong SecurityConfig nên không dựa vào filter hay menu FE.
 */
@RestController
@RequestMapping("/api/appointments")
@RequiredArgsConstructor
public class AppointmentReceptionController {
    private final AppointmentReceptionService receptionService;

    @PostMapping("/{id}/reception")
    public ResponseEntity<?> receive(@PathVariable Integer id, @RequestBody(required = false) ReceptionRequest request) {
        ReceptionResponse response = receptionService.receive(id, request);
        String message = response.getOutcome() == ReceptionResponse.Outcome.EXISTING
                ? "Appointment already received" : "Appointment received successfully";
        return ResponseEntity.ok(new ApiResponse<>(response, message));
    }

    @GetMapping("/{id}/reception")
    public ResponseEntity<?> find(@PathVariable Integer id) {
        return ResponseEntity.ok(new ApiResponse<>(receptionService.find(id), "success"));
    }
}
