package com.dcm.demo.exception;

import com.dcm.demo.service.schedule.ScheduleImpact;

/**
 * DOCTOR-SCHEDULE-LEAVE: lỗi nghiệp vụ kèm danh sách lịch hẹn/phân bổ cần xử lý (SCH_409_IMPACT, LEAVE_409_IMPACT).
 * Thân phản hồi giữ khuôn {@code {data: mã, message}} và thêm {@code impact}.
 */
public class ScheduleImpactException extends AppException {
    private final ScheduleImpact.Report impact;

    public ScheduleImpactException(ErrorCode errorCode, ScheduleImpact.Report impact) {
        super(errorCode);
        this.impact = impact;
    }

    public ScheduleImpact.Report getImpact() {
        return impact;
    }
}
