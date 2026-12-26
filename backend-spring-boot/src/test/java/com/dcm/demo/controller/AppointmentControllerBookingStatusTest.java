package com.dcm.demo.controller;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.service.interfaces.AppointmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/appointments: mã lỗi đặt lịch được GlobalExceptionHandler trả đúng HTTP status (MockMvc standalone). */
class AppointmentControllerBookingStatusTest {

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"UNAUTHENTICATED", "APPOINTMENT_FORBIDDEN", "APPOINTMENT_TARGET_INVALID",
            "APPOINTMENT_REQUEST_INVALID", "APPOINTMENT_PATIENT_INVALID", "APPOINTMENT_DOCTOR_INVALID",
            "APPOINTMENT_DATE_OUT_OF_RANGE", "APPOINTMENT_TIME_PASSED", "APPOINTMENT_SLOT_INVALID",
            "APPOINTMENT_DOCTOR_ON_LEAVE", "APPOINTMENT_DOCTOR_BUSY", "APPOINTMENT_PATIENT_BUSY",
            "APPOINTMENT_LOCK_CONFLICT", "APPOINTMENT_DOCTOR_FEE_INVALID", "EXAM_FEE_PLAN_RESERVED"})
    void bookingErrorsKeepTheirHttpStatus(ErrorCode code) throws Exception {
        AppointmentService service = mock(AppointmentService.class);
        when(service.createAppointment(any())).thenThrow(new AppException(code));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorId\":5,\"patientId\":3,\"date\":\"2026-10-21\",\"time\":\"08:00\"}"))
                .andExpect(status().is(code.getHttpStatus().value()))
                .andExpect(jsonPath("$.data").value(code.getCode()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"doctorId\":5,\"patientId\":3,\"date\":\"2026-10-21\",\"time\":\"08:00\"",      // JSON hỏng
            "{\"doctorId\":5,\"patientId\":3,\"date\":\"2026-13-45\",\"time\":\"08:00\"}",     // ngày sai
            "{\"doctorId\":5,\"patientId\":3,\"date\":\"21/10/2026\",\"time\":\"08:00\"}",     // định dạng ngày khác
            "{\"doctorId\":5,\"patientId\":3,\"date\":\"2026-10-21\",\"time\":\"8h\"}",        // giờ sai
            "{\"doctorId\":5,\"patientId\":3,\"date\":\"2026-10-21\",\"time\":\"25:00\"}",     // giờ ngoài miền
            "{\"doctorId\":\"abc\",\"patientId\":3,\"date\":\"2026-10-21\",\"time\":\"08:00\"}", // ID không phải số
            "{\"doctorId\":5,\"patientId\":99999999999,\"date\":\"2026-10-21\",\"time\":\"08:00\"}", // ID tràn int
            "{\"doctorId\":5,\"patientId\":3,\"date\":\"2026-10-21\",\"time\":\"08:00\",\"status\":\"KHONG_CO\"}"})
    void malformedBodyIs400AndNeverReachesTheService(String body) throws Exception {
        AppointmentService service = mock(AppointmentService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.REQUEST_MALFORMED.getCode()));
        verifyNoInteractions(service);
    }

    @Test
    void pathVariableOfWrongTypeIs400() throws Exception {
        AppointmentService service = mock(AppointmentService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(get("/api/appointments/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.REQUEST_MALFORMED.getCode()));
        verifyNoInteractions(service);
    }

    /** BOOKING-SYNC-1: lịch chỉ theo dịch vụ (xét nghiệm, gói, khám theo khoa) bị đóng ở API, trước service; thông báo tiếng Việt. */
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"healthPlanId\":5,\"patientId\":3,\"date\":\"2026-11-10\",\"time\":\"13:00\"}",
            "{\"healthPlanId\":1,\"patientId\":3,\"date\":\"2026-11-10\",\"time\":\"08:00\",\"symptoms\":\"x\"}",
            "{\"doctorId\":null,\"healthPlanId\":3,\"patientId\":3,\"date\":\"2026-11-10\",\"time\":\"08:00\"}"})
    void serviceOnlyBookingIsClosedBeforeTheService(String body) throws Exception {
        AppointmentService service = mock(AppointmentService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value("APPT_409_SERVICE_ONLINE_CLOSED"))
                .andExpect(jsonPath("$.message").value(ErrorCode.APPOINTMENT_SERVICE_BOOKING_CLOSED.getMessage()));
        verifyNoInteractions(service);
    }

    @Test
    void closedServiceBookingMessageIsVietnameseAndPointsToDoctorBooking() {
        String message = ErrorCode.APPOINTMENT_SERVICE_BOOKING_CLOSED.getMessage();
        org.assertj.core.api.Assertions.assertThat(message)
                // 14/11/2026: xét nghiệm lẻ được tự đặt (mở theo từng xét nghiệm) nên câu không còn nói "theo chỉ định của bác sĩ"
                .contains("chưa nhận đặt lịch trực tuyến", "đặt lịch khám với bác sĩ")
                .doesNotContain("chỉ định của bác sĩ")
                .doesNotContain("tại quầy");
        org.assertj.core.api.Assertions.assertThat(ErrorCode.APPOINTMENT_SERVICE_BOOKING_CLOSED.getHttpStatus().value()).isEqualTo(409);
    }

    @Test
    void doctorBookingStillReachesTheService() throws Exception {
        AppointmentService service = mock(AppointmentService.class);
        when(service.createAppointment(any())).thenReturn(new com.dcm.demo.dto.response.AppointmentResponse());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorId\":4,\"patientId\":3,\"date\":\"2026-11-10\",\"time\":\"14:00\"}"))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(service).createAppointment(any());
    }

    @Test
    void bodyWithBothTargetsStillGetsTheServiceTargetError() throws Exception {
        AppointmentService service = mock(AppointmentService.class);
        when(service.createAppointment(any())).thenThrow(new AppException(ErrorCode.APPOINTMENT_TARGET_INVALID));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorId\":4,\"healthPlanId\":5,\"patientId\":3,\"date\":\"2026-11-10\",\"time\":\"14:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.APPOINTMENT_TARGET_INVALID.getCode()));
    }

    @Test
    void otherRuntimeErrorsStill500() throws Exception {
        AppointmentService service = mock(AppointmentService.class);
        when(service.createAppointment(any())).thenThrow(new IllegalStateException("bug"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageSlotQuery.class), org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageCancelCommand.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/appointments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorId\":5,\"patientId\":3,\"date\":\"2026-10-21\",\"time\":\"08:00\"}"))
                .andExpect(status().isInternalServerError());
    }
}
