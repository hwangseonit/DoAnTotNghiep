package com.dcm.demo.service.impl;

import com.dcm.demo.controller.AppointmentController;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Objects;
import java.util.Optional;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static com.dcm.demo.service.impl.ExamFeeFixtures.examFee;
import static com.dcm.demo.service.impl.ExamFeeFixtures.ordinaryPackage;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * APPOINTMENT-OWNER-PHONE (tiếp): GET /api/appointments/{id} (web bệnh nhân: trang thông tin lịch hẹn) kiểm quyền theo hồ sơ.
 * Quyền hiện hành của module lịch hẹn: lễ tân/admin xem mọi lịch; bệnh nhân chỉ xem lịch của hồ sơ có liên kết ĐÃ XÁC THỰC
 * (chính chủ hoặc người thân), không có quyền → 404 như ID không tồn tại (không lộ lịch có tồn tại, giống phiếu khám);
 * bác sĩ và vai trò khác → 403 như các thao tác lịch hẹn khác. Controller + AppointmentServiceImpl + BookingActorResolver +
 * BookingPatientAccess THẬT trên repository mock (MockMvc standalone; không DB, không chuỗi security HTTP).
 */
class AppointmentReadAccessTest {
    private DoctorBookingHarness h;
    private MockMvc mvc;
    private User patientA, patientB, receptionist, admin, doctorUser;
    private Appointment ownOfA, relativeOfA, unverifiedOfA, ownOfB;

    @BeforeEach
    void setUp() {
        h = new DoctorBookingHarness(NOW, ordinaryPackage(1), examFee(7));
        Doctor doctor = h.doctor(5, FEE);
        Patient selfA = h.patient(3);
        Patient relativeA = h.patient(4);
        Patient selfB = h.patient(5);
        Patient unverifiedRelativeA = h.patient(6);
        patientA = h.user(10, User.Role.BENH_NHAN);
        patientB = h.user(11, User.Role.BENH_NHAN);
        receptionist = h.user(20, User.Role.LE_TAN);
        admin = h.user(30, User.Role.ADMIN);
        doctorUser = h.user(40, User.Role.BAC_SI);
        doctorUser.setDoctor(doctor);
        doctor.setUser(doctorUser);
        h.link(patientA, selfA, true);
        h.link(patientA, relativeA, true);
        h.link(patientA, unverifiedRelativeA, false);
        h.link(patientB, selfB, true);
        ownOfA = h.existing(doctor, selfA, TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        relativeOfA = h.existing(doctor, relativeA, TOMORROW, "08:30", Appointment.AppointmentStatus.DA_XAC_NHAN);
        ownOfB = h.existing(doctor, selfB, TOMORROW, "09:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        unverifiedOfA = h.existing(doctor, unverifiedRelativeA, TOMORROW, "09:30", Appointment.AppointmentStatus.DA_XAC_NHAN);
        when(h.appointmentRepository.findById(any())).thenAnswer(inv -> h.stored.stream()
                .filter(a -> Objects.equals(a.getId(), inv.getArgument(0))).findFirst());
        mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(h.service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private ResultActions read(Object id) throws Exception {
        return mvc.perform(get("/api/appointments/" + id));
    }

    private void readable(Appointment appointment) throws Exception {
        read(appointment.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(appointment.getId()));
    }

    private void hiddenAs404(Object id) throws Exception {
        read(id).andExpect(status().isNotFound()).andExpect(jsonPath("$.data").value("APPT_404"));
    }

    // ---------------------------------------------------------------- ca được tái hiện

    @Test
    void patientACannotReadTheAppointmentOfPatientB() throws Exception {
        actAs(patientA);
        hiddenAs404(ownOfB.getId());
        // giống hệt ID không tồn tại: không phân biệt được "có nhưng không được xem" với "không có"
        hiddenAs404(999_999);
        actAs(patientB);
        hiddenAs404(ownOfA.getId());
        hiddenAs404(relativeOfA.getId());
    }

    // ---------------------------------------------------------------- quyền hiện hành giữ nguyên

    @Test
    void ownerAndVerifiedRelativeLinkCanRead() throws Exception {
        actAs(patientA);
        readable(ownOfA);
        readable(relativeOfA);
        actAs(patientB);
        readable(ownOfB);
    }

    @Test
    void unverifiedRelativeLinkCannotRead() throws Exception {
        actAs(patientA);
        hiddenAs404(unverifiedOfA.getId());
    }

    @Test
    void receptionistAndAdminReadAnyAppointmentAndGet404ForUnknownIds() throws Exception {
        for (User staff : new User[]{receptionist, admin}) {
            actAs(staff);
            readable(ownOfA);
            readable(ownOfB);
            readable(unverifiedOfA);
            hiddenAs404(999_999);
        }
    }

    @Test
    void doctorsGet403WithoutTheAppointmentBeingLoadedEvenForTheirOwnSchedule() throws Exception {
        actAs(doctorUser);
        clearInvocations(h.appointmentRepository);
        read(ownOfA.getId()).andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));
        read(999_999).andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));
        verify(h.appointmentRepository, never()).findById(any());
    }

    @Test
    void inactiveOrUnknownAccountsAreRejected() throws Exception {
        patientA.setStatus(false);
        actAs(patientA);
        read(ownOfA.getId()).andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));

        anonymous();
        read(ownOfA.getId()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data").value("AUTH_401_REQUIRED"));

        User ghost = new User();
        ghost.setId(777);
        ghost.setRole(User.Role.BENH_NHAN);
        actAs(ghost); // token hợp lệ nhưng tài khoản không còn
        read(ownOfA.getId()).andExpect(status().isUnauthorized());
    }

    @Test
    void nonPositiveIdsAreNotFoundWithoutLookup() throws Exception {
        actAs(receptionist);
        clearInvocations(h.appointmentRepository);
        hiddenAs404(0);
        hiddenAs404(-3);
        verify(h.appointmentRepository, never()).findById(any());
    }

    // ---------------------------------------------------------------- GET /api/appointments/check-payment/{id}

    private ResultActions checkPayment(Object id) throws Exception {
        return mvc.perform(get("/api/appointments/check-payment/" + id));
    }

    private String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    @Test
    void checkPaymentGivesTheSameResponseForUnknownIdsAndIdsOutsideTheCallersRights() throws Exception {
        actAs(patientA);
        String unknown = body(checkPayment(999_999).andExpect(status().isNotFound()).andExpect(jsonPath("$.data").value("APPT_404")));
        String otherPatients = body(checkPayment(ownOfB.getId()).andExpect(status().isNotFound()));
        String unverifiedLink = body(checkPayment(unverifiedOfA.getId()).andExpect(status().isNotFound()));
        org.assertj.core.api.Assertions.assertThat(otherPatients).isEqualTo(unknown);
        org.assertj.core.api.Assertions.assertThat(unverifiedLink).isEqualTo(unknown);
        actAs(patientB);
        org.assertj.core.api.Assertions.assertThat(body(checkPayment(ownOfA.getId()).andExpect(status().isNotFound()))).isEqualTo(unknown);
    }

    @Test
    void checkPaymentKeepsItsContractForCallersWithRights() throws Exception {
        for (User caller : new User[]{patientA, receptionist, admin}) {
            actAs(caller);
            checkPayment(ownOfA.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.data").value(false))
                    .andExpect(jsonPath("$.message").value("Payment status retrieved successfully"));
        }
        actAs(patientA);
        checkPayment(relativeOfA.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.data").value(false));
        actAs(receptionist);
        checkPayment(ownOfB.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.data").value(false));
        checkPayment(unverifiedOfA.getId()).andExpect(status().isOk());
        checkPayment(999_999).andExpect(status().isNotFound()).andExpect(jsonPath("$.data").value("APPT_404"));
    }

    @Test
    void checkPaymentRejectsDoctorsInactiveAndAnonymousCallersWithoutLookup() throws Exception {
        actAs(doctorUser);
        clearInvocations(h.appointmentRepository);
        checkPayment(ownOfA.getId()).andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));
        patientA.setStatus(false);
        actAs(patientA);
        checkPayment(ownOfA.getId()).andExpect(status().isForbidden());
        anonymous();
        checkPayment(ownOfA.getId()).andExpect(status().isUnauthorized());
        actAs(receptionist);
        checkPayment(0).andExpect(status().isNotFound());
        checkPayment(-3).andExpect(status().isNotFound());
        verify(h.appointmentRepository, never()).findById(any());
        verify(h.appointmentRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- CODEX-REVIEW-FIX: liên kết trùng cho cùng cặp tài khoản–hồ sơ

    @Test
    void duplicateLinksForTheSamePairStillAllowReadingWhenOneIsVerified() throws Exception {
        // cặp (A, hồ sơ 3) có thêm một dòng trùng chưa xác thực; truy vấn "đúng một dòng" sẽ ném lỗi → trước đây 500
        h.link(patientA, ownOfA.getPatient(), false);
        actAs(patientA);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> h.relationshipRepository.findByPatientIdAndUserId(ownOfA.getPatient().getId(), patientA.getId()))
                .isInstanceOf(org.springframework.dao.IncorrectResultSizeDataAccessException.class);
        clearInvocations(h.relationshipRepository);

        readable(ownOfA);
        checkPayment(ownOfA.getId()).andExpect(status().isOk()).andExpect(jsonPath("$.data").value(false));
        verify(h.relationshipRepository, never()).findByPatientIdAndUserId(any(), any());
    }

    @Test
    void duplicateLinksThatAreAllUnverifiedStayHiddenAs404() throws Exception {
        // cặp (A, hồ sơ 6) có hai dòng, đều chưa xác thực → vẫn không có quyền, phản hồi như ID không tồn tại
        h.link(patientA, unverifiedOfA.getPatient(), false);
        actAs(patientA);
        String unknown = body(checkPayment(999_999).andExpect(status().isNotFound()));
        hiddenAs404(unverifiedOfA.getId());
        org.assertj.core.api.Assertions.assertThat(body(checkPayment(unverifiedOfA.getId()).andExpect(status().isNotFound())))
                .isEqualTo(unknown);
    }

    @Test
    void readingNeverWrites() throws Exception {
        actAs(patientA);
        readable(ownOfA);
        hiddenAs404(ownOfB.getId());
        verify(h.appointmentRepository, never()).save(any());
        verify(h.publisher, never()).publishEvent(any(Object.class));
        // dữ liệu không đổi
        org.assertj.core.api.Assertions.assertThat(Optional.of(ownOfB.getPatient().getId())).contains(5);
    }
}
