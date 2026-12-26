package com.dcm.demo.service.schedule;

import com.dcm.demo.dto.request.ScheduleRequest;
import com.dcm.demo.dto.response.ScheduleResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.ScheduleImpactException;
import com.dcm.demo.mapper.ScheduleMapperImpl;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.interfaces.ScheduleService;
import com.dcm.demo.service.schedule.ScheduleImpact.Item;
import com.dcm.demo.service.schedule.ScheduleImpact.Report;
import com.dcm.demo.service.schedule.ScheduleImpact.Span;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** DOCTOR-SCHEDULE-LEAVE: sửa/xóa/liệt kê ca tuần — phần giờ bị mất, chặn khi còn ảnh hưởng, thứ tự khóa, quyền. */
class ScheduleChangeWorkflowTest {
    private AccountGuard guard;
    private ScheduleRepository schedules;
    private DoctorRepository doctors;
    private ScheduleService scheduleService;
    private ScheduleImpactQuery impact;
    private ScheduleChangeWorkflow workflow;
    private Schedule schedule;
    private Doctor doctor;
    private User admin;

    @BeforeEach
    void setUp() {
        guard = mock(AccountGuard.class);
        schedules = mock(ScheduleRepository.class);
        doctors = mock(DoctorRepository.class);
        scheduleService = mock(ScheduleService.class);
        impact = mock(ScheduleImpactQuery.class);
        workflow = new ScheduleChangeWorkflow(guard, schedules, doctors, new ScheduleMapperImpl(), impact);
        doctor = new Doctor();
        doctor.setId(5);
        doctor.setFullName("BS 5");
        schedule = schedule(55, DayOfWeek.MONDAY, "08:00", "09:00");
        admin = new User();
        admin.setId(1);
        admin.setRole(User.Role.ADMIN);
        admin.setStatus(true);
        when(guard.requireActiveAdmin()).thenReturn(admin);
        when(guard.requireActiveUser()).thenReturn(admin);
        when(schedules.findDoctorIdById(55)).thenReturn(Optional.of(5));
        when(doctors.lockById(5)).thenReturn(Optional.of(doctor));
        when(schedules.findById(55)).thenReturn(Optional.of(schedule));
        when(schedules.save(any(Schedule.class))).thenAnswer(inv -> inv.getArgument(0));
        when(impact.forWeekly(any(), any(), any(), any())).thenReturn(Report.of(List.of()));
    }

    private Schedule schedule(int id, DayOfWeek day, String start, String end) {
        Schedule s = new Schedule();
        s.setId(id);
        s.setDoctor(doctor);
        s.setDay(day);
        s.setStartTime(LocalTime.parse(start));
        s.setEndTime(LocalTime.parse(end));
        s.setShift(Schedule.Shift.SANG);
        return s;
    }

    private static ScheduleRequest request(DayOfWeek day, String start, String end) {
        ScheduleRequest r = new ScheduleRequest();
        r.setDay(day);
        r.setStartTime(LocalTime.parse(start));
        r.setEndTime(LocalTime.parse(end));
        return r;
    }

    private static Span span(String start, String end) {
        return ScheduleImpactQuery.spanOf(LocalTime.parse(start), LocalTime.parse(end));
    }

    @Test
    void updateChecksOnlyTheLostPartAfterLockingTheDoctor() {
        when(schedules.findByDayAndDoctorId(DayOfWeek.MONDAY, 5)).thenReturn(List.of(schedule));
        ScheduleResponse response = workflow.update(55, request(DayOfWeek.MONDAY, "08:30", "09:30"));
        InOrder order = inOrder(doctors, schedules, impact);
        order.verify(doctors).lockById(5);
        order.verify(schedules).findById(55);
        order.verify(impact).forWeekly(5, DayOfWeek.MONDAY, List.of(span("08:00", "08:30")), ScheduleImpact.View.FULL);
        assertEquals(LocalTime.of(8, 30), response.getStartTime());
    }

    @Test
    void updateToAnotherDayLosesTheWholeOldShift() {
        workflow.update(55, request(DayOfWeek.TUESDAY, "08:00", "09:00"));
        verify(impact).forWeekly(5, DayOfWeek.MONDAY, List.of(span("08:00", "09:00")), ScheduleImpact.View.FULL);
    }

    @Test
    void updateOrDeleteWithRemainingImpactIsRefusedWithListAndWritesNothing() {
        Report report = Report.of(List.of(new Item(ScheduleImpact.PACKAGE_ALLOCATION, 9811, LocalDate.of(2026, 11, 23),
                LocalTime.of(8, 0), LocalTime.of(8, 30), null, null, null, null, null, null, 8, "Nhom", "ADMIN")));
        when(impact.forWeekly(any(), any(), any(), any())).thenReturn(report);
        ScheduleImpactException update = assertThrows(ScheduleImpactException.class,
                () -> workflow.update(55, request(DayOfWeek.MONDAY, "08:30", "09:30")));
        assertEquals(ErrorCode.SCHEDULE_IMPACT, update.getErrorCode());
        assertEquals(1, update.getImpact().allocationCount());
        ScheduleImpactException delete = assertThrows(ScheduleImpactException.class, () -> workflow.delete(55));
        assertEquals(ErrorCode.SCHEDULE_IMPACT, delete.getErrorCode());
        verify(schedules, never()).save(any());
        verify(schedules, never()).delete(any());
    }

    @Test
    void updateKeepsTheOverlapRuleAgainstOtherShifts() {
        Schedule next = schedule(56, DayOfWeek.MONDAY, "09:00", "10:00");
        when(schedules.findByDayAndDoctorId(DayOfWeek.MONDAY, 5)).thenReturn(List.of(schedule, next));
        assertEquals(ErrorCode.SCHEDULE_DUPLICATE, assertThrows(AppException.class,
                () -> workflow.update(55, request(DayOfWeek.MONDAY, "08:30", "09:30"))).getErrorCode());
        // liền nhau với ca khác vẫn được; chồng chính nó không tính
        workflow.update(55, request(DayOfWeek.MONDAY, "08:00", "09:00"));
        assertEquals(ErrorCode.SLOT_INVALID, assertThrows(AppException.class,
                () -> workflow.update(55, request(DayOfWeek.MONDAY, "08:00", "09:30"))).getErrorCode());
    }

    @Test
    void deleteWithoutImpactDeletes() {
        workflow.delete(55);
        verify(impact).forWeekly(eq(5), eq(DayOfWeek.MONDAY), eq(List.of(span("08:00", "09:00"))), eq(ScheduleImpact.View.FULL));
        verify(schedules).delete(schedule);
    }

    @Test
    void listReturnsShiftIdsSortedAndChecksViewer() {
        Schedule tuesday = schedule(57, DayOfWeek.TUESDAY, "07:00", "08:00");
        Schedule mondayLate = schedule(56, DayOfWeek.MONDAY, "10:00", "11:00");
        when(schedules.findByOption(5, null, null, null)).thenReturn(List.of(tuesday, mondayLate, schedule));
        List<ScheduleResponse> list = workflow.list(5, null);
        assertEquals(List.of(55, 56, 57), list.stream().map(ScheduleResponse::getId).toList());
        assertEquals(5, list.get(0).getDoctor().getId());
        assertEquals(ErrorCode.SCHEDULE_REQUEST_INVALID, assertThrows(AppException.class, () -> workflow.list(null, null)).getErrorCode());

        User otherDoctor = new User();
        otherDoctor.setId(60);
        otherDoctor.setRole(User.Role.BAC_SI);
        Doctor six = new Doctor();
        six.setId(6);
        otherDoctor.setDoctor(six);
        when(guard.requireActiveUser()).thenReturn(otherDoctor);
        assertEquals(ErrorCode.ACCOUNT_FORBIDDEN, assertThrows(AppException.class, () -> workflow.list(5, null)).getErrorCode());
        when(schedules.findByOption(6, null, null, null)).thenReturn(List.of());
        assertEquals(List.of(), workflow.list(6, null), "bác sĩ xem được ca của chính mình");
    }

    @Test
    void previewNeedsAllOrNoneOfTheNewTimes() {
        assertEquals(ErrorCode.SCHEDULE_REQUEST_INVALID, assertThrows(AppException.class,
                () -> workflow.preview(55, DayOfWeek.MONDAY, LocalTime.of(8, 0), null)).getErrorCode());
        workflow.preview(55, null, null, null);
        verify(impact).forWeekly(5, DayOfWeek.MONDAY, List.of(span("08:00", "09:00")), ScheduleImpact.View.FULL);
    }
}
