package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.request.ParamDTO;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.ParamRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalTime;
import java.util.List;

import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Chặn KB001 ở đặt lịch (AppointmentServiceImpl, nhánh dịch vụ S1) và gắn/xóa chỉ số (ParamServiceImpl). */
class ExamFeeEntryGuardTest {

    private final ExaminationServiceRepository planRepository = mock(ExaminationServiceRepository.class);

    // ---------------------------------------------------------------- đặt lịch

    /** Luồng đặt lịch thật (S1) do lễ tân đặt thay cho bệnh nhân 2, ngày mai 08:00. */
    private DoctorBookingHarness appointments(HealthPlan... plans) {
        DoctorBookingHarness h = new DoctorBookingHarness(DoctorBookingHarness.NOW, plans);
        h.patient(2);
        DoctorBookingHarness.actAs(h.user(20, User.Role.LE_TAN));
        return h;
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static AppointmentRequest booking(Integer healthPlanId) {
        AppointmentRequest request = new AppointmentRequest();
        request.setHealthPlanId(healthPlanId);
        request.setPatientId(2);
        request.setDate(DoctorBookingHarness.TOMORROW);
        request.setTime(LocalTime.of(8, 0));
        return request;
    }

    @Test
    void bookingKb001DirectlyIsRejectedWithoutSaving() {
        DoctorBookingHarness h = appointments(ordinaryPackage(1), examFee(7));

        assertAppError(() -> h.service.createAppointment(booking(7)), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        verify(h.appointmentRepository, never()).save(any());
    }

    @Test
    void bookingKb001WorksTheSameWhenItHasIdOne() {
        DoctorBookingHarness h = appointments(examFee(1));

        assertAppError(() -> h.service.createAppointment(booking(1)), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        verify(h.appointmentRepository, never()).save(any());
    }

    @Test
    void bookingAPackageContainingKb001IsRejected() {
        HealthPlan kb = examFee(7);
        DoctorBookingHarness h = appointments(ordinaryPackage(1, kb), kb);

        assertAppError(() -> h.service.createAppointment(booking(1)), ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        verify(h.appointmentRepository, never()).save(any());
    }

    @Test
    void bookingOrdinaryPackageWithIdOneStillWorks() {
        HealthPlan pkg = ordinaryPackage(1);
        DoctorBookingHarness h = appointments(pkg, examFee(7));

        h.service.createAppointment(booking(1));

        verify(h.appointmentRepository).save(argThat(a -> a.getHealthPlan() == pkg
                && a.getTotalAmount().compareTo(pkg.getPrice()) == 0));
    }

    // ---------------------------------------------------------------- chỉ số dịch vụ

    private final ParamRepository paramRepository = mock(ParamRepository.class);
    private final LabOrderRepository labOrderRepository = mock(LabOrderRepository.class);
    private final HealthPlanParamRepository healthPlanParamRepository = mock(HealthPlanParamRepository.class);

    private ParamServiceImpl params(HealthPlan... plans) {
        catalog(planRepository, plans);
        return new ParamServiceImpl(paramRepository, labOrderRepository, planRepository, healthPlanParamRepository,
                mock(ParamMapper.class));
    }

    private static ParamDTO paramRequest(Integer healthPlanId) {
        ParamDTO request = new ParamDTO();
        request.setHealthPlanId(healthPlanId);
        request.setRequestIds(List.of(1, 2));
        return request;
    }

    @Test
    void addingOrRemovingParamsOnKb001IsRejectedWithoutWriting() {
        ParamServiceImpl service = params(labTest(1, room("P", "A01")), examFee(7));

        assertAppError(() -> service.addParamInService(paramRequest(7)), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertAppError(() -> service.deleteParamInService(paramRequest(7)), ErrorCode.EXAM_FEE_PLAN_RESERVED);

        verify(planRepository, never()).save(any());
        verifyNoInteractions(healthPlanParamRepository, paramRepository);
    }

    @Test
    void addingParamsToOrdinaryServiceWithIdOneStillWorks() {
        HealthPlan lab = labTest(1, room("P", "A01"));
        ParamServiceImpl service = params(lab, examFee(7));
        when(paramRepository.findAllById(any())).thenReturn(List.of(new com.dcm.demo.model.Param()));

        service.addParamInService(paramRequest(1));

        verify(planRepository).save(lab);
        assertThat(lab.getHealthPlanParams()).hasSize(1);
    }
}
