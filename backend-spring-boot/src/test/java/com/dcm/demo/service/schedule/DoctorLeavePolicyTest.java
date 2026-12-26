package com.dcm.demo.service.schedule;

import com.dcm.demo.model.Leave;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.service.booking.DoctorSlotPolicy;
import com.dcm.demo.service.schedule.ScheduleImpact.Span;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DOCTOR-SCHEDULE-LEAVE: quy tắc thuần — phần giờ bị mất khi sửa ca, mốc buổi thống nhất, cờ chặn của đơn và quyết định
 * đặt lịch khi bác sĩ đang tạm ngừng nhận lịch.
 */
class DoctorLeavePolicyTest {
    private static final LocalDate DAY = LocalDate.of(2026, 11, 25);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 21, 9, 0);

    private static Span span(String start, String end) {
        return ScheduleImpactQuery.spanOf(LocalTime.parse(start), LocalTime.parse(end));
    }

    @Test
    void lostPartIsOldMinusNew() {
        Span old = span("08:00", "09:00");
        assertEquals(List.of(span("08:00", "08:30")), ScheduleImpactQuery.lost(old, span("08:30", "09:30")));
        assertEquals(List.of(span("08:30", "09:00")), ScheduleImpactQuery.lost(old, span("07:30", "08:30")));
        assertEquals(List.of(old), ScheduleImpactQuery.lost(old, span("09:00", "10:00")), "liền nhau: mất trọn ca cũ");
        assertEquals(List.of(), ScheduleImpactQuery.lost(old, span("08:00", "09:00")), "không đổi giờ: không mất gì");
        assertEquals(List.of(old), ScheduleImpactQuery.lost(old, null), "đổi thứ: mất trọn ca cũ");
        Span wide = span("08:00", "11:00");
        assertEquals(List.of(span("08:00", "09:00"), span("10:00", "11:00")), ScheduleImpactQuery.lost(wide, span("09:00", "10:00")));
    }

    @Test
    void nullOrMidnightBoundsCoverTheWholeDay() {
        assertEquals(new Span(0, 1440), ScheduleImpactQuery.spanOf(null, null));
        assertEquals(new Span(18 * 60, 1440), ScheduleImpactQuery.spanOf(LocalTime.of(18, 0), LocalTime.MIDNIGHT));
    }

    @Test
    void leaveShiftsAlignWithScheduleShifts() {
        Leave leave = new Leave();
        DoctorLeaveWorkflow.applyShift(leave, Leave.type.SANG);
        assertEquals(List.of(LocalTime.of(7, 0), LocalTime.of(12, 0)), List.of(leave.getStartTime(), leave.getEndTime()));
        DoctorLeaveWorkflow.applyShift(leave, Leave.type.CHIEU);
        assertEquals(List.of(LocalTime.of(12, 0), LocalTime.of(18, 0)), List.of(leave.getStartTime(), leave.getEndTime()),
                "Chiều kết thúc 18:00 như ca Chiều (trước đây 17:00)");
        DoctorLeaveWorkflow.applyShift(leave, Leave.type.TOI);
        assertEquals(List.of(LocalTime.of(18, 0), LocalTime.of(23, 0)), List.of(leave.getStartTime(), leave.getEndTime()));
    }

    @Test
    void onlyApprovedOrSuspendedPendingLeavesBlock() {
        Leave leave = new Leave();
        leave.setLeaveStatus(Leave.leaveStatus.CHO_DUYET);
        leave.setSuspended(false);
        assertFalse(leave.isBlocking(), "đơn chờ mới gửi không chặn đặt lịch");
        leave.setSuspended(true);
        assertTrue(leave.isBlocking(), "đơn chờ đã tạm khóa chặn");
        leave.setLeaveStatus(Leave.leaveStatus.TU_CHOI);
        assertFalse(leave.isBlocking(), "đơn bị từ chối không chặn dù cờ còn");
        leave.setLeaveStatus(Leave.leaveStatus.DA_DUYET);
        leave.setSuspended(false);
        assertTrue(leave.isBlocking());
    }

    @Test
    void bookingRejectsPausedSlotWithItsOwnCodeAndKeepsOtherSlots() {
        DoctorSlotPolicy policy = new DoctorSlotPolicy(null, null, null, Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(),
                ZoneId.systemDefault()));
        Schedule schedule = new Schedule();
        schedule.setDay(DayOfWeek.WEDNESDAY);
        schedule.setStartTime(LocalTime.of(7, 0));
        schedule.setEndTime(LocalTime.of(11, 0));
        Leave paused = new Leave();
        paused.setLeaveStatus(Leave.leaveStatus.CHO_DUYET);
        paused.setSuspended(true);
        paused.setStartTime(LocalTime.of(9, 0));
        paused.setEndTime(LocalTime.of(10, 0));
        DoctorSlotPolicy.DoctorDay day = new DoctorSlotPolicy.DoctorDay(List.of(schedule), List.of(), List.of(), List.of(paused));

        assertEquals(DoctorSlotPolicy.Rejection.DOCTOR_PAUSED,
                policy.evaluate(DoctorSlotPolicy.Channel.STAFF, NOW, DAY, LocalTime.of(9, 30), day, List.of()).orElseThrow());
        assertTrue(policy.evaluate(DoctorSlotPolicy.Channel.STAFF, NOW, DAY, LocalTime.of(8, 30), day, List.of()).isEmpty());
        List<LocalTime> starts = policy.availableStarts(schedule, DoctorSlotPolicy.Channel.STAFF, NOW, DAY, day);
        assertFalse(starts.contains(LocalTime.of(9, 0)));
        assertFalse(starts.contains(LocalTime.of(9, 30)));
        assertTrue(starts.contains(LocalTime.of(10, 0)), "liền sau khoảng tạm khóa vẫn đặt được");
        assertTrue(starts.contains(LocalTime.of(8, 30)), "liền trước khoảng tạm khóa vẫn đặt được");

        // nghỉ đã duyệt ưu tiên mã cũ
        DoctorSlotPolicy.DoctorDay both = new DoctorSlotPolicy.DoctorDay(List.of(schedule), List.of(paused), List.of(), List.of(paused));
        assertEquals(DoctorSlotPolicy.Rejection.DOCTOR_ON_LEAVE,
                policy.evaluate(DoctorSlotPolicy.Channel.STAFF, NOW, DAY, LocalTime.of(9, 0), both, List.of()).orElseThrow());
        // DoctorDay 3 tham số cũ: không có đơn tạm khóa
        assertTrue(new DoctorSlotPolicy.DoctorDay(List.of(schedule), List.of(), List.of()).pausedLeaves().isEmpty());
    }

    @Test
    void packageAllocationRemovesTheBucketFromRegularBooking() {
        DoctorSlotPolicy policy = new DoctorSlotPolicy(null, null, null, Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(),
                ZoneId.systemDefault()));
        Schedule schedule = new Schedule();
        schedule.setDay(DayOfWeek.WEDNESDAY);
        schedule.setStartTime(LocalTime.of(7, 0));
        schedule.setEndTime(LocalTime.of(11, 0));
        DoctorSlotPolicy.DoctorDay day = new DoctorSlotPolicy.DoctorDay(List.of(schedule), List.of(), List.of(), List.of(),
                List.of(LocalTime.of(9, 0)));
        assertEquals(DoctorSlotPolicy.Rejection.DOCTOR_ALLOCATED,
                policy.evaluate(DoctorSlotPolicy.Channel.STAFF, NOW, DAY, LocalTime.of(9, 0), day, List.of()).orElseThrow());
        List<LocalTime> starts = policy.availableStarts(schedule, DoctorSlotPolicy.Channel.STAFF, NOW, DAY, day);
        assertFalse(starts.contains(LocalTime.of(9, 0)), "khung 09:00–09:30 đã phân bổ gói bị loại khỏi giờ khám thường");
        assertTrue(starts.contains(LocalTime.of(8, 30)) && starts.contains(LocalTime.of(9, 30)), "khung liền kề vẫn đặt được");
        // cùng phép giao 30 phút ở chiều ngược lại (lệnh ghi phân bổ kiểm lịch khám thường)
        assertTrue(DoctorSlotPolicy.overlapsSlot(LocalTime.of(9, 0), List.of(LocalTime.of(9, 0))));
        assertFalse(DoctorSlotPolicy.overlapsSlot(LocalTime.of(9, 30), List.of(LocalTime.of(9, 0))));
    }
}
