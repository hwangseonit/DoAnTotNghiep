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
import com.dcm.demo.service.schedule.ScheduleImpact.Item;
import com.dcm.demo.service.schedule.ScheduleImpact.Report;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** DOCTOR-SCHEDULE-LEAVE: quyền, trạng thái và thứ tự khóa của {@link DoctorLeaveWorkflow} (mock, không DB). */
class DoctorLeaveWorkflowTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-21T02:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final LocalDate DAY = LocalDate.of(2026, 11, 25);

    private AccountGuard guard;
    private LeaveRepository leaves;
    private DoctorRepository doctors;
    private ScheduleImpactQuery impact;
    private DoctorLeaveWorkflow workflow;
    private Doctor doctorA;
    private Doctor doctorB;
    private User admin;
    private User doctorUserA;
    private User doctorUserB;
    private Leave leave;

    @BeforeEach
    void setUp() {
        guard = mock(AccountGuard.class);
        leaves = mock(LeaveRepository.class);
        doctors = mock(DoctorRepository.class);
        impact = mock(ScheduleImpactQuery.class);
        workflow = new DoctorLeaveWorkflow(guard, leaves, doctors, impact, CLOCK);
        doctorA = doctor(5);
        doctorB = doctor(6);
        admin = user(1, User.Role.ADMIN, null);
        doctorUserA = user(50, User.Role.BAC_SI, doctorA);
        doctorUserB = user(60, User.Role.BAC_SI, doctorB);
        leave = new Leave();
        leave.setId(41);
        leave.setDoctor(doctorA);
        leave.setDate(DAY);
        leave.setStartTime(LocalTime.of(7, 0));
        leave.setEndTime(LocalTime.of(12, 0));
        leave.setLeaveStatus(Leave.leaveStatus.CHO_DUYET);
        leave.setSuspended(false);
        when(leaves.findDoctorIdById(41)).thenReturn(Optional.of(5));
        when(doctors.lockById(5)).thenReturn(Optional.of(doctorA));
        when(leaves.lockById(41)).thenAnswer(inv -> Optional.of(leave));
        when(leaves.save(any(Leave.class))).thenAnswer(inv -> inv.getArgument(0));
        when(impact.forLeave(any(), any())).thenReturn(Report.of(List.of()));
    }

    private static Doctor doctor(int id) {
        Doctor doctor = new Doctor();
        doctor.setId(id);
        doctor.setFullName("BS " + id);
        return doctor;
    }

    private static User user(int id, User.Role role, Doctor doctor) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        user.setStatus(true);
        user.setName("U" + id);
        user.setDoctor(doctor);
        return user;
    }

    private void actAs(User user) {
        org.mockito.Mockito.doReturn(user).when(guard).requireActiveUser();
        if (user.getRole() == User.Role.ADMIN) {
            org.mockito.Mockito.doReturn(user).when(guard).requireActiveAdmin();
        } else {
            org.mockito.Mockito.doThrow(new AppException(ErrorCode.ACCOUNT_FORBIDDEN)).when(guard).requireActiveAdmin();
        }
    }

    private static ErrorCode code(Runnable call) {
        return assertThrows(AppException.class, call::run).getErrorCode();
    }

    @Test
    void suspendLocksDoctorThenLeaveAndBlocksWithoutChangingStatus() {
        actAs(admin);
        LeaveResponse response = workflow.suspend(41);
        InOrder order = inOrder(doctors, leaves);
        order.verify(doctors).lockById(5);
        order.verify(leaves).lockById(41);
        assertEquals(Leave.leaveStatus.CHO_DUYET, response.getLeaveStatus());
        assertTrue(response.getSuspended());
        assertTrue(response.getBlocking());
        assertEquals(1, response.getSuspendedById());
        // gửi lặp: không ghi lại
        workflow.suspend(41);
        verify(leaves, org.mockito.Mockito.times(1)).save(leave);
    }

    @Test
    void approveWithRemainingImpactIsRefusedWithListAndWritesNothing() {
        actAs(admin);
        Report report = Report.of(List.of(new Item(ScheduleImpact.APPOINTMENT, 1203, DAY, LocalTime.of(8, 0), LocalTime.of(8, 30),
                "DA_XAC_NHAN", "Kham", 77, "BN77", "Tran B", "0901", null, null, "LE_TAN")));
        when(impact.forLeave(leave, ScheduleImpact.View.FULL)).thenReturn(report);
        ScheduleImpactException error = assertThrows(ScheduleImpactException.class, () -> workflow.approve(41));
        assertEquals(ErrorCode.LEAVE_IMPACT, error.getErrorCode());
        assertSame(report, error.getImpact());
        assertEquals(Leave.leaveStatus.CHO_DUYET, leave.getLeaveStatus());
        verify(leaves, never()).save(any());
    }

    @Test
    void approveMovesSuspendedPendingStraightToApproved() {
        actAs(admin);
        leave.setSuspended(true);
        LeaveResponse response = workflow.approve(41);
        assertEquals(Leave.leaveStatus.DA_DUYET, response.getLeaveStatus());
        assertTrue(response.getBlocking());
        assertEquals(1, response.getDecidedById());
        assertEquals("U1", response.getUserApprover());
    }

    @Test
    void rejectNeedsReasonWorksAfterSuspendAndReleasesOnlyThisLeave() {
        actAs(admin);
        assertEquals(ErrorCode.LEAVE_REASON_REQUIRED, code(() -> workflow.reject(41, "  ")));
        assertEquals(ErrorCode.LEAVE_REASON_REQUIRED, code(() -> workflow.reject(41, "x".repeat(501))));
        leave.setSuspended(true);
        LeaveResponse response = workflow.reject(41, " Thiếu người trực ");
        assertEquals(Leave.leaveStatus.TU_CHOI, response.getLeaveStatus());
        assertEquals("Thiếu người trực", response.getRejectReason());
        assertFalse(response.getSuspended());
        assertFalse(response.getBlocking());
        assertEquals(1, response.getDecidedById());
    }

    @Test
    void secondDecisionOnTheSameLeaveIsRefused() {
        actAs(admin);
        workflow.approve(41);
        assertEquals(ErrorCode.LEAVE_DECIDED, code(() -> workflow.reject(41, "muộn")));
        assertEquals(ErrorCode.LEAVE_DECIDED, code(() -> workflow.approve(41)));
        assertEquals(ErrorCode.LEAVE_DECIDED, code(() -> workflow.suspend(41)));
    }

    @Test
    void onlyTheOwnerDoctorEditsOrWithdraws() {
        actAs(doctorUserB);
        assertEquals(ErrorCode.LEAVE_NOT_OWNER, code(() -> workflow.update(41, new LeaveRequest())));
        assertEquals(ErrorCode.LEAVE_NOT_OWNER, code(() -> workflow.withdraw(41)));
        actAs(admin);
        assertEquals(ErrorCode.LEAVE_NOT_OWNER, code(() -> workflow.update(41, new LeaveRequest())), "admin dùng duyệt/từ chối, không sửa đơn");
        verify(leaves, never()).delete(any());
    }

    @Test
    void ownerCannotEditASuspendedLeaveButCanWithdrawIt() {
        actAs(doctorUserA);
        leave.setSuspended(true);
        LeaveRequest request = new LeaveRequest();
        request.setShifts(List.of(Leave.type.CHIEU));
        assertEquals(ErrorCode.LEAVE_LOCKED, code(() -> workflow.update(41, request)));
        workflow.withdraw(41);
        verify(leaves).delete(leave);
    }

    @Test
    void ownerEditsPendingLeaveAndOverlapIsRefused() {
        actAs(doctorUserA);
        Leave other = new Leave();
        other.setId(42);
        other.setDoctor(doctorA);
        other.setDate(DAY);
        other.setStartTime(LocalTime.of(12, 0));
        other.setEndTime(LocalTime.of(18, 0));
        other.setLeaveStatus(Leave.leaveStatus.CHO_DUYET);
        when(leaves.findActiveOfDoctorOnDate(DAY, 5)).thenReturn(List.of(leave, other));
        LeaveRequest toAfternoon = new LeaveRequest();
        toAfternoon.setShifts(List.of(Leave.type.CHIEU));
        assertEquals(ErrorCode.LEAVE_DUPLICATE, code(() -> workflow.update(41, toAfternoon)));
        LeaveRequest toEvening = new LeaveRequest();
        toEvening.setShifts(List.of(Leave.type.TOI));
        toEvening.setReason("đổi buổi");
        LeaveResponse response = workflow.update(41, toEvening);
        assertEquals(LocalTime.of(18, 0), response.getStartTime());
        assertEquals("đổi buổi", response.getReason());
        LeaveRequest twoShifts = new LeaveRequest();
        twoShifts.setShifts(List.of(Leave.type.SANG, Leave.type.TOI));
        assertEquals(ErrorCode.LEAVE_REQUEST_INVALID, code(() -> workflow.update(41, twoShifts)));
    }

    @Test
    void createIsPendingNotSuspendedAndOnlyForDoctorSelfOrAdmin() {
        actAs(doctorUserA);
        when(leaves.findActiveOfDoctorOnDate(DAY, 5)).thenReturn(List.of());
        LeaveRequest request = new LeaveRequest();
        request.setDoctorId(6);   // bác sĩ không gửi thay người khác: bỏ qua doctorId
        request.setDay(DAY);
        request.setShifts(List.of(Leave.type.SANG, Leave.type.CHIEU));
        request.setReason("Hội thảo");
        List<LeaveResponse> created = workflow.create(request);
        assertEquals(2, created.size());
        assertTrue(created.stream().allMatch(r -> r.getLeaveStatus() == Leave.leaveStatus.CHO_DUYET && !r.getBlocking()
                && r.getDoctorId() == 5));
        verify(doctors).lockById(5);

        User staff = user(7, User.Role.LE_TAN, null);
        actAs(staff);
        assertEquals(ErrorCode.ACCOUNT_FORBIDDEN, code(() -> workflow.create(request)));

        actAs(admin);
        LeaveRequest noDoctor = new LeaveRequest();
        noDoctor.setDay(DAY);
        noDoctor.setShifts(List.of(Leave.type.SANG));
        assertEquals(ErrorCode.LEAVE_REQUEST_INVALID, code(() -> workflow.create(noDoctor)));
        LeaveRequest past = new LeaveRequest();
        past.setDoctorId(5);
        past.setDay(LocalDate.of(2026, 11, 20));
        past.setShifts(List.of(Leave.type.SANG));
        assertEquals(ErrorCode.LEAVE_REQUEST_INVALID, code(() -> workflow.create(past)));
    }

    @Test
    void decisionsAreAdminOnly() {
        actAs(doctorUserA);
        assertEquals(ErrorCode.ACCOUNT_FORBIDDEN, code(() -> workflow.suspend(41)));
        assertEquals(ErrorCode.ACCOUNT_FORBIDDEN, code(() -> workflow.approve(41)));
        assertEquals(ErrorCode.ACCOUNT_FORBIDDEN, code(() -> workflow.reject(41, "x")));
        verify(doctors, never()).lockById(any());
    }

    @Test
    void impactViewDependsOnViewer() {
        when(leaves.findById(41)).thenReturn(Optional.of(leave));
        actAs(doctorUserA);
        workflow.impact(41);
        verify(impact).forLeave(leave, ScheduleImpact.View.LIMITED);
        actAs(user(7, User.Role.LE_TAN, null));
        workflow.impact(41);
        verify(impact).forLeave(leave, ScheduleImpact.View.FULL);
        actAs(doctorUserB);
        assertEquals(ErrorCode.LEAVE_NOT_OWNER, code(() -> workflow.impact(41)));
    }
}
