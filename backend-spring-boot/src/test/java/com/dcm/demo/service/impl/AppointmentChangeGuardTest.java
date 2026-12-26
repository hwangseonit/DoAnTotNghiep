package com.dcm.demo.service.impl;

import com.dcm.demo.controller.AppointmentController;
import com.dcm.demo.controller.ReceptionistController;
import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import com.dcm.demo.service.booking.AppointmentStatusCommand;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static com.dcm.demo.service.impl.ExamFeeFixtures.assertAppError;
import static com.dcm.demo.service.impl.ExamFeeFixtures.ordinaryPackage;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Lệnh trạng thái S1-fix1 (PUT /api/appointments/confirm, POST /api/receptionists/confirm), hàng rào PUT đổi lịch và
 * hợp đồng HTTP của các endpoint dịch vụ, qua service/controller thật + GlobalExceptionHandler (MockMvc standalone,
 * không có Spring context/Security filter). Repository và transaction manager là giả lập: thứ tự gọi không chứng minh
 * khóa/commit trên MySQL.
 */
class AppointmentChangeGuardTest {
    private DoctorBookingHarness h;
    private MockMvc mvc;
    private HealthPlan pkg;
    private Doctor doctor;
    private Patient patient;
    private User patientUser;
    private User receptionist;
    private User admin;
    private Appointment serviceAppt;
    private Appointment doctorAppt;

    @BeforeEach
    void setUp() {
        pkg = ordinaryPackage(1);
        h = new DoctorBookingHarness(NOW, pkg);
        doctor = h.doctor(5, FEE);
        for (DayOfWeek day : DayOfWeek.values()) {
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
        }
        patient = h.patient(3);
        h.patient(4);
        patientUser = h.user(10, User.Role.BENH_NHAN);
        receptionist = h.user(20, User.Role.LE_TAN);
        admin = h.user(30, User.Role.ADMIN);
        h.link(patientUser, patient, true);
        serviceAppt = h.existingService(pkg, patient, TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        serviceAppt.setTotalAmount(new BigDecimal("150000"));
        doctorAppt = h.existing(doctor, patient, TOMORROW, "09:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        doctorAppt.setTotalAmount(FEE);
        mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(h.service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)), new ReceptionistController(h.service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    /** Lệnh trạng thái kèm các trường bệnh nhân/ngày/giờ khác — phải bị bỏ qua. */
    private static AppointmentRequest command(Integer id, Appointment.AppointmentStatus status) {
        AppointmentRequest request = new AppointmentRequest();
        request.setId(id);
        request.setStatus(status);
        request.setPatientId(4);
        request.setDate(TOMORROW.plusDays(3));
        request.setTime(LocalTime.of(15, 0));
        request.setSymptoms("ghi de");
        return request;
    }

    private void assertUntouched(Appointment appointment, Appointment.AppointmentStatus status, String time) {
        assertThat(appointment.getStatus()).isEqualTo(status);
        assertThat(appointment.getPatient().getId()).isEqualTo(3);
        assertThat(appointment.getDate()).isEqualTo(TOMORROW);
        assertThat(appointment.getTime()).isEqualTo(LocalTime.parse(time));
        assertThat(appointment.getSymptoms()).isNull();
    }

    // ---------------------------------------------------------------- no-op và chuyển đã duyệt

    @Test
    void mobileReconfirmAfterBookingIsANoOpWithoutWriteOrNotification() throws Exception {
        actAs(patientUser);
        // BOOKING-SYNC-1: POST /api/appointments đã đóng nhánh dịch vụ; lịch dịch vụ (dữ liệu cũ) tạo ở tầng service
        h.service.createAppointment(serviceRequest(3, 1, "2026-10-21", "13:00"));
        Appointment created = h.stored.get(h.stored.size() - 1);
        clearInvocations(h.appointmentRepository, h.publisher);

        mvc.perform(put("/api/appointments/confirm").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + created.getId() + ",\"status\":\"DA_XAC_NHAN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Appointment confirmed successfully"));

        verify(h.appointmentRepository, never()).save(any());
        verify(h.publisher, never()).publishEvent(any(Object.class));
        assertThat(created.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void ownerPatientMayOnlyReconfirmTheStoredStatusOnBothBranches() {
        actAs(patientUser);
        for (Appointment appointment : List.of(serviceAppt, doctorAppt)) {
            assertThat(h.service.changeStatusAppointment(command(appointment.getId(), Appointment.AppointmentStatus.DA_XAC_NHAN)))
                    .isEqualTo("Appointment confirmed successfully");
            assertAppError(() -> h.service.changeStatusAppointment(command(appointment.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                    ErrorCode.APPOINTMENT_FORBIDDEN);
            assertAppError(() -> h.service.changeStatusAppointment(command(appointment.getId(), Appointment.AppointmentStatus.HUY)),
                    ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        assertUntouched(serviceAppt, Appointment.AppointmentStatus.DA_XAC_NHAN, "08:00");
        assertUntouched(doctorAppt, Appointment.AppointmentStatus.DA_XAC_NHAN, "09:00");
        verify(h.appointmentRepository, never()).save(any());
        verify(h.publisher, never()).publishEvent(any(Object.class));
    }

    /**
     * D8-R1: HOAN_THANH = đã tiếp nhận, chỉ đặt bởi POST /api/appointments/{id}/reception. Lệnh confirm cũ của dashboard
     * (DA_XAC_NHAN → HOAN_THANH trước khi mở form) bị từ chối, không ghi; xác nhận lại HOAN_THANH đã lưu vẫn là no-op.
     */
    @Test
    void staffCompletionThroughConfirmIsRedirectedToReceptionAndAStoredCompletionStaysANoOp() {
        for (User staff : List.of(receptionist, admin)) {
            Appointment appointment = staff == receptionist ? serviceAppt : doctorAppt;
            String time = staff == receptionist ? "08:00" : "09:00";
            BigDecimal amount = appointment.getTotalAmount();
            actAs(staff);
            clearInvocations(h.appointmentRepository);

            assertAppError(() -> h.service.changeStatusAppointment(command(appointment.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                    ErrorCode.RECEPTION_REQUIRED);
            verify(h.appointmentRepository, never()).save(any());
            assertUntouched(appointment, Appointment.AppointmentStatus.DA_XAC_NHAN, time);

            // lịch đã được tiếp nhận (HOAN_THANH đã lưu): lời gọi lặp của dashboard sau khi tạo phiếu là no-op
            appointment.setStatus(Appointment.AppointmentStatus.HOAN_THANH);
            assertThat(h.service.changeStatusAppointment(command(appointment.getId(), Appointment.AppointmentStatus.HOAN_THANH)))
                    .isEqualTo("Appointment completed successfully");
            verify(h.appointmentRepository, never()).save(any());
            assertUntouched(appointment, Appointment.AppointmentStatus.HOAN_THANH, time);
            assertThat(appointment.getTotalAmount()).isEqualByComparingTo(amount);
        }
        assertThat(serviceAppt.getHealthPlan()).isSameAs(pkg);
        assertThat(doctorAppt.getDoctor()).isSameAs(doctor);
        verify(h.publisher, never()).publishEvent(any(Object.class));
    }

    @Test
    void statusCommandRunsInTheBookingTransactionAsAMandatoryParticipant() throws NoSuchMethodException {
        actAs(receptionist);

        h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.DA_XAC_NHAN));

        assertThat(h.txManager.definitions).singleElement().satisfies(d -> {
            assertThat(d.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            assertThat(d.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
            assertThat(d.getTimeout()).isEqualTo(AppointmentServiceImpl.BOOKING_TX_TIMEOUT_SECONDS);
        });
        assertThat(h.txManager.log).containsExactly("begin", "commit");
        Transactional tx = AppointmentStatusCommand.class.getMethod("apply", AppointmentRequest.class)
                .getAnnotation(Transactional.class);
        assertThat(tx.propagation()).isEqualTo(Propagation.MANDATORY);
    }

    // ---------------------------------------------------------------- quyền

    @Test
    void deniedActorsChangeNothing() {
        User unverified = h.user(11, User.Role.BENH_NHAN);
        h.link(unverified, patient, false);
        User stranger = h.user(12, User.Role.BENH_NHAN);
        User doctorUser = h.user(40, User.Role.BAC_SI);
        User disabled = h.user(50, User.Role.LE_TAN);
        disabled.setStatus(false);
        User nullStatus = h.user(51, User.Role.ADMIN);
        nullStatus.setStatus(null);

        anonymous();
        assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                ErrorCode.UNAUTHENTICATED);
        for (User actor : List.of(disabled, nullStatus, doctorUser)) {
            actAs(actor);
            assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                    ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        verify(h.appointmentRepository, never()).findRoutingById(any()); // từ chối trước khi đọc/khóa
        for (User actor : List.of(unverified, stranger)) {
            actAs(actor);
            for (Appointment.AppointmentStatus status : List.of(Appointment.AppointmentStatus.DA_XAC_NHAN,
                    Appointment.AppointmentStatus.HOAN_THANH)) {
                assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), status)),
                        ErrorCode.APPOINTMENT_FORBIDDEN);
            }
        }
        assertUntouched(serviceAppt, Appointment.AppointmentStatus.DA_XAC_NHAN, "08:00");
        verify(h.appointmentRepository, never()).save(any());
    }

    @Test
    void invalidRequestsAndUnknownIdsChangeNothing() {
        actAs(receptionist);
        for (AppointmentRequest bad : Arrays.asList(null, command(null, Appointment.AppointmentStatus.HOAN_THANH),
                command(0, Appointment.AppointmentStatus.HOAN_THANH), command(-1, Appointment.AppointmentStatus.HOAN_THANH),
                command(serviceAppt.getId(), null))) {
            assertAppError(() -> h.service.changeStatusAppointment(bad), ErrorCode.APPOINTMENT_STATUS_REQUEST_INVALID);
        }
        verify(h.appointmentRepository, never()).findRoutingById(any());
        assertAppError(() -> h.service.changeStatusAppointment(command(4040, Appointment.AppointmentStatus.HOAN_THANH)),
                ErrorCode.APPOINTMENT_NOT_FOUND);
        assertUntouched(serviceAppt, Appointment.AppointmentStatus.DA_XAC_NHAN, "08:00");
        verify(h.appointmentRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- chuyển bị cấm

    @Test
    void cancelNoShowReactivationAndOtherTransitionsStayDisabled() {
        actAs(receptionist);
        Appointment.AppointmentStatus[] all = Appointment.AppointmentStatus.values();
        for (Appointment.AppointmentStatus from : Arrays.asList(Appointment.AppointmentStatus.DA_XAC_NHAN,
                Appointment.AppointmentStatus.HUY, Appointment.AppointmentStatus.HOAN_THANH,
                Appointment.AppointmentStatus.KHONG_DEN, null)) {
            for (Appointment.AppointmentStatus to : all) {
                if (from == to) {
                    continue;
                }
                boolean reception = from == Appointment.AppointmentStatus.DA_XAC_NHAN && to == Appointment.AppointmentStatus.HOAN_THANH;
                serviceAppt.setStatus(from);
                assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), to)),
                        reception ? ErrorCode.RECEPTION_REQUIRED : ErrorCode.APPOINTMENT_CHANGE_DISABLED);
                assertThat(serviceAppt.getStatus()).as(from + " -> " + to).isEqualTo(from);
            }
        }
        verify(h.appointmentRepository, never()).save(any());

        // no-op của trạng thái không chiếm chỗ vẫn chỉ là no-op (không ghi)
        serviceAppt.setStatus(Appointment.AppointmentStatus.HUY);
        h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.HUY));
        assertThat(serviceAppt.getStatus()).isEqualTo(Appointment.AppointmentStatus.HUY);
        verify(h.appointmentRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- đọc lại dưới khóa

    @Test
    void statusChangedBeforeTheLockIsReadAgainAndNotOverwritten() {
        actAs(receptionist);
        // một request hủy khác commit ngay trước khi lệnh này lấy được khóa lịch
        when(h.appointmentRepository.lockById(serviceAppt.getId())).thenAnswer(inv -> {
            serviceAppt.setStatus(Appointment.AppointmentStatus.HUY);
            return java.util.Optional.of(serviceAppt);
        });

        assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                ErrorCode.APPOINTMENT_CHANGE_DISABLED);

        assertThat(serviceAppt.getStatus()).isEqualTo(Appointment.AppointmentStatus.HUY);
        verify(h.appointmentRepository, never()).save(any());
        verify(h.appointmentRepository, never()).findById(any());
    }

    @Test
    void routingChangedAfterTheLockStopsWithoutReverseLocking() {
        actAs(receptionist);
        Patient other = h.patients.get(4);
        when(h.appointmentRepository.lockById(serviceAppt.getId())).thenAnswer(inv -> {
            serviceAppt.setPatient(other); // định tuyến đã đổi giữa lúc đọc và lúc khóa lịch
            return java.util.Optional.of(serviceAppt);
        });

        assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);

        verify(h.patientRepository, times(1)).lockById(3);
        verify(h.patientRepository, never()).lockById(4);
        verify(h.appointmentRepository, never()).save(any());
        assertThat(serviceAppt.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void locksResourceThenPatientThenAppointmentUsingSystemRouting() {
        actAs(receptionist);

        // chuyển bị từ chối SAU khi khóa/đọc lại dưới khóa (RCP_409_USE_RECEPTION), không ghi
        assertAppError(() -> h.service.changeStatusAppointment(command(doctorAppt.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                ErrorCode.RECEPTION_REQUIRED);
        InOrder doctorOrder = inOrder(h.appointmentRepository, h.doctorRepository, h.patientRepository);
        doctorOrder.verify(h.appointmentRepository).findRoutingById(doctorAppt.getId());
        doctorOrder.verify(h.doctorRepository).lockById(5);
        doctorOrder.verify(h.patientRepository).lockById(3);
        doctorOrder.verify(h.appointmentRepository).lockById(doctorAppt.getId());

        clearInvocations(h.appointmentRepository, h.doctorRepository, h.patientRepository, h.planRepository);
        assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                ErrorCode.RECEPTION_REQUIRED);
        InOrder serviceOrder = inOrder(h.appointmentRepository, h.planRepository, h.patientRepository);
        serviceOrder.verify(h.appointmentRepository).findRoutingById(serviceAppt.getId());
        serviceOrder.verify(h.planRepository).lockById(1);
        serviceOrder.verify(h.patientRepository).lockById(3);
        serviceOrder.verify(h.appointmentRepository).lockById(serviceAppt.getId());
        verify(h.appointmentRepository, never()).save(any());
        verify(h.doctorRepository, never()).lockById(any());
        // bệnh nhân dùng để khóa là của hệ thống, không phải patientId=4 trong request
        verify(h.patientRepository, never()).lockById(4);
    }

    @Test
    void lockFailureMapsTo409AndChangesNothing() {
        actAs(receptionist);
        when(h.patientRepository.lockById(3)).thenThrow(new PessimisticLockingFailureException("lock wait timeout"));

        assertAppError(() -> h.service.changeStatusAppointment(command(serviceAppt.getId(), Appointment.AppointmentStatus.HOAN_THANH)),
                ErrorCode.APPOINTMENT_LOCK_CONFLICT);
        assertThat(serviceAppt.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
        assertThat(h.txManager.log).containsExactly("begin", "rollback");
        verify(h.appointmentRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- HTTP: hai endpoint cùng logic, PUT đổi lịch vẫn chặn

    @Test
    void receptionistAliasGoesThroughTheSameChecks() throws Exception {
        String reconfirm = "{\"id\":" + serviceAppt.getId() + ",\"status\":\"DA_XAC_NHAN\"}";
        String complete = "{\"id\":" + serviceAppt.getId() + ",\"status\":\"HOAN_THANH\"}";

        actAs(h.user(12, User.Role.BENH_NHAN));
        mvc.perform(post("/api/receptionists/confirm").contentType(MediaType.APPLICATION_JSON).content(reconfirm))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));
        actAs(h.user(40, User.Role.BAC_SI));
        mvc.perform(post("/api/receptionists/confirm").contentType(MediaType.APPLICATION_JSON).content(complete))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));
        actAs(patientUser);
        mvc.perform(post("/api/receptionists/confirm").contentType(MediaType.APPLICATION_JSON).content(complete))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/receptionists/confirm").contentType(MediaType.APPLICATION_JSON).content(reconfirm))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Appointment confirmed successfully"));
        verify(h.appointmentRepository, never()).save(any());

        actAs(receptionist);
        // D8-R1: client cũ không còn nhận "thành công" khi chuyển sang HOAN_THANH qua confirm
        mvc.perform(post("/api/receptionists/confirm").contentType(MediaType.APPLICATION_JSON).content(complete))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("RCP_409_USE_RECEPTION"));
        mvc.perform(put("/api/appointments/confirm").contentType(MediaType.APPLICATION_JSON).content(complete))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("RCP_409_USE_RECEPTION"));
        mvc.perform(put("/api/appointments/confirm").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + serviceAppt.getId() + ",\"status\":\"HUY\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("APPT_409_CHANGE_DISABLED"));
        mvc.perform(put("/api/appointments/confirm").contentType(MediaType.APPLICATION_JSON).content("{\"id\":" + serviceAppt.getId() + "}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data").value("APPT_400_STATUS"));
        verify(h.appointmentRepository, never()).save(any());
        assertThat(serviceAppt.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void rescheduleEndpointStaysBlockedWithoutReadingOrWriting() throws Exception {
        actAs(receptionist);
        clearInvocations(h.appointmentRepository, h.publisher);
        String body = "{\"id\":" + serviceAppt.getId() + ",\"date\":\"2026-10-22\",\"time\":\"09:00:00\",\"patientId\":4}";

        mvc.perform(put("/api/appointments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value("APPT_409_CHANGE_DISABLED"));
        assertAppError(() -> h.service.update(null), ErrorCode.APPOINTMENT_CHANGE_DISABLED);

        verifyNoInteractions(h.appointmentRepository, h.publisher);
        assertUntouched(serviceAppt, Appointment.AppointmentStatus.DA_XAC_NHAN, "08:00");
    }

    // ---------------------------------------------------------------- hồi quy POST hai nhánh và hợp đồng dịch vụ

    @Test
    void postKeepsTheDoctorBranchAndClosesServiceOnlyBooking() throws Exception {
        actAs(receptionist);
        int before = h.stored.size();
        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientId\":4,\"healthPlanId\":1,\"date\":\"2026-10-21\",\"time\":\"10:00:00\",\"symptoms\":\"x\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value("APPT_409_SERVICE_ONLINE_CLOSED"));
        assertThat(h.stored).hasSize(before);
        verify(h.publisher, never()).publishEvent(any(Object.class));
        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientId\":4,\"doctorId\":5,\"date\":\"2026-10-21\",\"time\":\"10:30:00\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DA_XAC_NHAN"))
                .andExpect(jsonPath("$.data.totalAmount").value(100000));

        verify(h.publisher, times(1)).publishEvent(any(Object.class));
    }

    @Test
    void serviceBranchBusinessCodesStayInTheServiceWhileTheApiIsClosed() throws Exception {
        actAs(receptionist);
        assertAppError(() -> h.service.createAppointment(serviceRequest(4, 404, "2026-10-21", "08:00")), ErrorCode.APPOINTMENT_SERVICE_INVALID);
        assertAppError(() -> h.service.createAppointment(serviceRequest(4, 1, "2026-10-21", "11:30")), ErrorCode.APPOINTMENT_SERVICE_SLOT_INVALID);
        for (int id = 5; id <= 9; id++) {
            h.existingService(pkg, h.patient(id), TOMORROW, "14:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        }
        assertAppError(() -> h.service.createAppointment(serviceRequest(4, 1, "2026-10-21", "14:00")), ErrorCode.APPOINTMENT_SERVICE_FULL);
        // qua API: cùng các yêu cầu đó đều bị đóng trước service
        for (String body : List.of("{\"patientId\":4,\"healthPlanId\":404,\"date\":\"2026-10-21\",\"time\":\"08:00:00\"}",
                "{\"patientId\":4,\"healthPlanId\":1,\"date\":\"2026-10-21\",\"time\":\"14:00:00\"}")) {
            mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.data").value("APPT_409_SERVICE_ONLINE_CLOSED"));
        }
    }

    private static AppointmentRequest serviceRequest(int patientId, int healthPlanId, String date, String time) {
        AppointmentRequest request = new AppointmentRequest();
        request.setPatientId(patientId);
        request.setHealthPlanId(healthPlanId);
        request.setDate(LocalDate.parse(date));
        request.setTime(LocalTime.parse(time));
        return request;
    }

    /** Dùng ObjectMapper mặc định của MockMvc standalone (BẬT timestamps): định dạng vẫn đúng nhờ @JsonFormat ghim trên DTO. */
    @Test
    void availabilityHttpContract() throws Exception {
        mvc.perform(get("/api/appointments/service-availability").param("serviceId", "1").param("date", "2026-10-22"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("success"))
                .andExpect(jsonPath("$.data.serviceId").value(1))
                .andExpect(jsonPath("$.data.date").value("2026-10-22"))
                .andExpect(jsonPath("$.data.price").value(150000))
                .andExpect(jsonPath("$.data.slotMinutes").value(30))
                .andExpect(jsonPath("$.data.capacity").value(5))
                .andExpect(jsonPath("$.data.groups", hasSize(2)))
                .andExpect(jsonPath("$.data.groups[0].shift").value("SANG"))
                .andExpect(jsonPath("$.data.groups[0].availableTimes", hasSize(9)))
                .andExpect(jsonPath("$.data.groups[0].availableTimes[0]").value("07:00:00"))
                .andExpect(jsonPath("$.data.groups[0].availableTimes[8]").value("11:00:00"))
                .andExpect(jsonPath("$.data.groups[1].shift").value("CHIEU"))
                .andExpect(jsonPath("$.data.groups[1].availableTimes", hasSize(7)))
                .andExpect(jsonPath("$.data.groups[1].availableTimes[6]").value("16:00:00"));

        mvc.perform(get("/api/appointments/service-availability").param("serviceId", "1").param("date", "22/10/2026"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("REQ_400_MALFORMED"));
        mvc.perform(get("/api/appointments/service-availability").param("date", "2026-10-22"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("APPT_400_REQ"));
        mvc.perform(get("/api/appointments/service-availability").param("serviceId", "404").param("date", "2026-10-22"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("APPT_400_SERVICE"));
    }

    /**
     * DTO cũ InvalidService không ghim định dạng giờ: chuỗi "HH:mm:ss" phụ thuộc ObjectMapper của ứng dụng (Spring Boot
     * tắt WRITE_DATES_AS_TIMESTAMPS). Test dựng converter tương đương mặc định Boot; cấu hình thực của ứng dụng chưa
     * được kiểm chứng ở lượt này (runtime nhánh bác sĩ đã quan sát "HH:mm:ss" với cùng kiểu LocalTime không ghim).
     */
    @Test
    void legacyInvalidServicesKeepsItsShape() throws Exception {
        for (int id = 5; id <= 9; id++) {
            h.existingService(pkg, h.patient(id), TOMORROW, "09:30", Appointment.AppointmentStatus.DA_XAC_NHAN);
        }
        MockMvc bootLike = MockMvcBuilders.standaloneSetup(new AppointmentController(h.service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(Jackson2ObjectMapperBuilder.json()
                        .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build()))
                .build();

        bootLike.perform(get("/api/appointments/invalid-services").param("date", "2026-10-21").param("serviceId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("success"))
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.invalidTimes", hasSize(1)))
                .andExpect(jsonPath("$.data.invalidTimes[0]").value("09:30:00"));
    }

    @Test
    void errorCodesOfTheStatusCommand() {
        assertThat(ErrorCode.APPOINTMENT_STATUS_REQUEST_INVALID.getCode()).isEqualTo("APPT_400_STATUS");
        assertThat(ErrorCode.APPOINTMENT_NOT_FOUND.getHttpStatus().value()).isEqualTo(404);
        assertThat(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY.getHttpStatus().value()).isEqualTo(409);
        assertThat(ErrorCode.APPOINTMENT_CHANGE_DISABLED.getCode()).isEqualTo("APPT_409_CHANGE_DISABLED");
        assertThat(LocalDate.of(2026, 10, 21)).isEqualTo(TOMORROW);
    }
}
