package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import com.dcm.demo.service.booking.AppointmentBookedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static com.dcm.demo.service.impl.ExamFeeFixtures.assertAppError;
import static com.dcm.demo.service.impl.ExamFeeFixtures.examFee;
import static com.dcm.demo.service.impl.ExamFeeFixtures.ordinaryPackage;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * Nhánh đặt lịch theo bác sĩ (T2.1) qua AppointmentServiceImpl thật. Đồng hồ cố định 2026-10-20 09:10 (thứ Ba,
 * Asia/Ho_Chi_Minh). Kiểm tra quy tắc, phân quyền, lỗi trả về và thứ tự khóa — không chứng minh cạnh tranh MySQL.
 */
class AppointmentDoctorBookingTest {
    private DoctorBookingHarness h;
    private Doctor doctor;
    private Doctor otherDoctor;
    private Patient patient;
    private User patientUser;
    private User receptionist;
    private User admin;
    private User doctorUser;

    @BeforeEach
    void setUp() {
        h = new DoctorBookingHarness(NOW, ordinaryPackage(1), examFee(7));
        doctor = h.doctor(5, FEE);
        otherDoctor = h.doctor(6, new BigDecimal("150000"));
        patient = h.patient(3);
        h.patient(4);
        patientUser = h.user(10, User.Role.BENH_NHAN);
        receptionist = h.user(20, User.Role.LE_TAN);
        admin = h.user(30, User.Role.ADMIN);
        doctorUser = h.user(40, User.Role.BAC_SI);
        h.link(patientUser, patient, true);
        for (DayOfWeek day : DayOfWeek.values()) {
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
            h.schedule(otherDoctor, day, Schedule.Shift.SANG, "07:00", "11:30");
        }
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static AppointmentRequest request(Integer doctorId, Integer patientId, LocalDate date, String time) {
        AppointmentRequest request = new AppointmentRequest();
        request.setDoctorId(doctorId);
        request.setPatientId(patientId);
        request.setDate(date);
        request.setTime(time == null ? null : LocalTime.parse(time));
        request.setSymptoms("Dau dau");
        return request;
    }

    private Appointment onlySaved() {
        ArgumentCaptor<Appointment> captor = ArgumentCaptor.forClass(Appointment.class);
        verify(h.appointmentRepository).save(captor.capture());
        return captor.getValue();
    }

    private void assertNothingWritten() {
        verify(h.appointmentRepository, never()).save(any());
        verify(h.publisher, never()).publishEvent(any(Object.class));
    }

    // ---------------------------------------------------------------- đặt hợp lệ

    @Test
    void linkedVerifiedPatientBooksWithFeeAndStatusFromBackend() {
        actAs(patientUser);
        AppointmentRequest request = request(5, 3, TOMORROW, "08:00");
        request.setId(99);                                        // client không được ghi đè lịch khác
        request.setStatus(Appointment.AppointmentStatus.HUY);     // client không được đặt trạng thái

        AppointmentResponse response = h.service.createAppointment(request);

        Appointment saved = onlySaved();
        assertThat(saved.getId()).isNotEqualTo(99);
        assertThat(saved.getDoctor()).isSameAs(doctor);
        assertThat(saved.getPatient()).isSameAs(patient);
        assertThat(saved.getHealthPlan()).isNull();
        assertThat(saved.getDate()).isEqualTo(TOMORROW);
        assertThat(saved.getTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(saved.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
        assertThat(saved.getTotalAmount()).isEqualByComparingTo(FEE);
        assertThat(saved.getBookingDate()).isEqualTo(NOW);
        assertThat(saved.getEmail()).isEqualTo(patientUser.getEmail());
        assertThat(response.getTotalAmount()).isEqualByComparingTo(FEE);
        assertThat(response.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);

        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(h.publisher).publishEvent(event.capture());
        assertThat(event.getValue()).isInstanceOf(AppointmentBookedEvent.class);
        assertThat(((AppointmentBookedEvent) event.getValue()).appointmentId()).isEqualTo(saved.getId());
    }

    @Test
    void feeChangeIsTakenAtBookingTimeFromTheLockedDoctor() {
        actAs(receptionist);
        doctor.getDegree().setExaminationFee(new BigDecimal("120000"));

        h.service.createAppointment(request(5, 3, TOMORROW, "08:00"));

        assertThat(onlySaved().getTotalAmount()).isEqualByComparingTo("120000");
    }

    @Test
    void receptionistAndAdminBookOnBehalfOfAnyPatientIncludingTodayFutureSlots() {
        actAs(receptionist);
        h.service.createAppointment(request(5, 4, TODAY, "10:00"));
        actAs(admin);
        h.service.createAppointment(request(6, 3, TOMORROW, "07:00"));

        assertThat(h.stored).hasSize(2);
        assertThat(h.stored.get(0).getEmail()).isEqualTo(receptionist.getEmail());
        verifyNoInteractions(h.relationshipRepository);
    }

    // ---------------------------------------------------------------- XOR, dữ liệu sai

    @Test
    void exactlyOneOfDoctorOrServiceIsRequired() {
        actAs(receptionist);
        AppointmentRequest both = request(5, 3, TOMORROW, "08:00");
        both.setHealthPlanId(1);
        AppointmentRequest neither = request(null, 3, TOMORROW, "08:00");

        assertAppError(() -> h.service.createAppointment(both), ErrorCode.APPOINTMENT_TARGET_INVALID);
        assertAppError(() -> h.service.createAppointment(neither), ErrorCode.APPOINTMENT_TARGET_INVALID);
        assertNothingWritten();
        verifyNoInteractions(h.doctorRepository, h.patientRepository);
    }

    @Test
    void unknownDoctorOrPatientOrMissingFieldsAre400() {
        actAs(receptionist);
        assertAppError(() -> h.service.createAppointment(request(77, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_INVALID);
        assertAppError(() -> h.service.createAppointment(request(5, 77, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_PATIENT_INVALID);
        assertAppError(() -> h.service.createAppointment(request(5, null, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertAppError(() -> h.service.createAppointment(request(5, 3, null, "08:00")), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, null)), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        doctor.setStatus(false);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_INVALID);
        assertNothingWritten();
    }

    @Test
    void nonPositiveIdsAre400BeforeAnyLock() {
        actAs(receptionist);
        assertAppError(() -> h.service.createAppointment(request(0, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertAppError(() -> h.service.createAppointment(request(-5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertAppError(() -> h.service.createAppointment(request(5, 0, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertAppError(() -> h.service.createAppointment(request(5, -3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertNothingWritten();
        verifyNoInteractions(h.doctorRepository, h.patientRepository, h.relationshipRepository);
    }

    @Test
    void onlyActiveTrueStatusPassesForAccountAndDoctor() {
        receptionist.setStatus(null);
        actAs(receptionist);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);
        verifyNoInteractions(h.doctorRepository, h.patientRepository);

        receptionist.setStatus(true);
        doctor.setStatus(null);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_INVALID);
        doctor.setStatus(false);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_INVALID);
        assertNothingWritten();

        doctor.setStatus(true);
        h.service.createAppointment(request(5, 3, TOMORROW, "08:00"));
        assertThat(h.stored).hasSize(1);
    }

    @Test
    void missingOrNegativeDegreeFeeIsAConfigurationError() {
        actAs(receptionist);
        doctor.getDegree().setExaminationFee(null);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_FEE_INVALID);
        doctor.getDegree().setExaminationFee(new BigDecimal("-1"));
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_FEE_INVALID);
        doctor.setDegree(null);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_FEE_INVALID);
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- xác thực, phân quyền

    @Test
    void unauthenticatedCallerGets401() {
        anonymous();
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.UNAUTHENTICATED);

        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.UNAUTHENTICATED);

        User ghost = new User();
        ghost.setId(999);
        ghost.setRole(User.Role.LE_TAN);
        actAs(ghost); // token hợp lệ nhưng không còn người dùng
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.UNAUTHENTICATED);
        assertNothingWritten();
        verifyNoInteractions(h.doctorRepository, h.patientRepository);
    }

    @Test
    void wrongRoleOrNotOwnerGets403WithoutLocking() {
        actAs(doctorUser);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);

        actAs(patientUser);
        assertAppError(() -> h.service.createAppointment(request(5, 4, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);

        User unverified = h.user(11, User.Role.BENH_NHAN);
        h.link(unverified, h.patients.get(4), false);
        actAs(unverified);
        assertAppError(() -> h.service.createAppointment(request(5, 4, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);

        receptionist.setStatus(false);
        actAs(receptionist);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);

        assertNothingWritten();
        verifyNoInteractions(h.doctorRepository, h.patientRepository);
    }

    // ---------------------------------------------------------------- ngày giờ

    @Test
    void patientDateWindowAndStaffFutureRule() {
        actAs(patientUser);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TODAY, "10:00")), ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TODAY.plusDays(9), "08:00")), ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE);
        h.service.createAppointment(request(5, 3, TODAY.plusDays(8), "08:00"));

        actAs(receptionist);
        assertAppError(() -> h.service.createAppointment(request(5, 4, TODAY, "09:00")), ErrorCode.APPOINTMENT_TIME_PASSED);
        assertAppError(() -> h.service.createAppointment(request(5, 4, TODAY.minusDays(1), "10:00")), ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE);
        assertThat(h.stored).hasSize(1);
    }

    @Test
    void shiftBoundaryOffGridAndOutsideScheduleAreRejected() {
        actAs(receptionist);
        for (String time : new String[]{"11:30", "07:15", "06:30", "12:00", "14:00"}) {
            assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, time)), ErrorCode.APPOINTMENT_SLOT_INVALID);
        }
        h.service.createAppointment(request(5, 3, TOMORROW, "11:00"));
        assertThat(h.stored).hasSize(1);
    }

    @Test
    void approvedLeaveIs409() {
        actAs(receptionist);
        h.approvedLeave(doctor, TOMORROW, "09:00", "10:00");

        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "09:30")), ErrorCode.APPOINTMENT_DOCTOR_ON_LEAVE);
        h.service.createAppointment(request(5, 3, TOMORROW, "10:00"));
        assertThat(h.stored).hasSize(1);
    }

    // ---------------------------------------------------------------- xung đột, gửi lại

    @Test
    void overlappingDoctorOrPatientAppointmentIs409ButCancelledDoesNotOccupy() {
        actAs(receptionist);
        h.existing(doctor, h.patients.get(4), TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        h.existing(otherDoctor, patient, TOMORROW, "09:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        h.existing(doctor, h.patients.get(4), TOMORROW, "10:00", Appointment.AppointmentStatus.HUY);

        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_DOCTOR_BUSY);
        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "09:00")), ErrorCode.APPOINTMENT_PATIENT_BUSY);
        h.service.createAppointment(request(5, 3, TOMORROW, "10:00"));

        verify(h.appointmentRepository, times(1)).save(any());
    }

    @Test
    void resubmittingTheSameRequestDoesNotCreateASecondAppointment() {
        actAs(patientUser);
        AppointmentRequest request = request(5, 3, TOMORROW, "08:00");

        h.service.createAppointment(request);
        assertAppError(() -> h.service.createAppointment(request), ErrorCode.APPOINTMENT_DOCTOR_BUSY);

        assertThat(h.stored).hasSize(1);
        verify(h.publisher, times(1)).publishEvent(any(Object.class));
    }

    @Test
    void locksDoctorThenPatientBeforeReadingConflictsAndWriting() {
        actAs(receptionist);

        h.service.createAppointment(request(5, 3, TOMORROW, "08:00"));

        InOrder order = inOrder(h.doctorRepository, h.patientRepository, h.scheduleRepository, h.leaveRepository,
                h.appointmentRepository, h.publisher);
        order.verify(h.doctorRepository).lockById(5);
        order.verify(h.patientRepository).lockById(3);
        order.verify(h.scheduleRepository).findByDayAndDoctorId(DayOfWeek.WEDNESDAY, 5);
        order.verify(h.leaveRepository).findByDateAndDoctorIdAndLeaveStatus(any(), anyInt(), any());
        order.verify(h.appointmentRepository).findOccupyingByDoctorAndDate(anyInt(), any(), any());
        order.verify(h.appointmentRepository).findOccupyingByPatientAndDate(anyInt(), any(), any());
        order.verify(h.appointmentRepository).save(any());
        order.verify(h.publisher).publishEvent(any(Object.class));
        verify(h.doctorRepository, never()).findById(any());
        verify(h.patientRepository, never()).findById(any());
    }

    @Test
    void lockFailureMapsTo409AndWritesNothing() {
        actAs(receptionist);
        when(h.patientRepository.lockById(3)).thenThrow(new PessimisticLockingFailureException("lock wait timeout"));

        assertAppError(() -> h.service.createAppointment(request(5, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_LOCK_CONFLICT);
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- KB001 (T1b) vẫn giữ

    @Test
    void kb001StaysBlockedOnTheServiceBranchAndCannotBeCombinedWithADoctor() {
        actAs(receptionist);
        when(h.userService.getCurrentUser()).thenReturn(receptionist);
        AppointmentRequest serviceOnly = request(null, 3, TOMORROW, "08:00");
        serviceOnly.setHealthPlanId(7);
        AppointmentRequest withDoctor = request(5, 3, TOMORROW, "08:00");
        withDoctor.setHealthPlanId(7);

        assertAppError(() -> h.service.createAppointment(serviceOnly), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertAppError(() -> h.service.createAppointment(withDoctor), ErrorCode.APPOINTMENT_TARGET_INVALID);
        assertNothingWritten();
    }
}
