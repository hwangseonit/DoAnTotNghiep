package com.dcm.demo.dto.response;

import com.dcm.demo.model.Leave;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
public class LeaveResponse {
    private Integer id;
    private String doctorName;
    private LocalTime startTime;
    private LocalTime endTime;
    private LocalDate date;
    private LocalDate submitDate;
    private String reason;
    private Leave.leaveStatus leaveStatus;
    /** Tên người xử lý (duyệt/từ chối); null khi còn chờ. */
    private String userApprover;
    // DOCTOR-SCHEDULE-LEAVE (local-dev/DOCTOR_SCHEDULE_API.md mục 3)
    private Integer doctorId;
    private Boolean suspended;
    private java.time.LocalDateTime suspendedAt;
    private Integer suspendedById;
    /** Đơn đang chặn nhận lịch mới (đã duyệt, hoặc chờ và đang tạm khóa). */
    private Boolean blocking;
    private java.time.LocalDateTime decidedAt;
    private Integer decidedById;
    private String rejectReason;
}
