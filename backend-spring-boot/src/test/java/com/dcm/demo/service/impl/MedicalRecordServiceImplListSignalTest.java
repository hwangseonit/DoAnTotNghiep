package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.MedicalResponse;
import com.dcm.demo.mapper.MedicalMapperImpl;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import com.dcm.demo.service.interfaces.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** MR-LIST-LABELS-1: nhãn nguồn phiếu (appointmentLinked) và cờ labResultReady trên danh sách phiếu; không DB, không ghi. */
class MedicalRecordServiceImplListSignalTest {
    private final MedicalRecordRepository records = mock(MedicalRecordRepository.class);
    private final LabOrderRepository labs = mock(LabOrderRepository.class);
    private final UserService users = mock(UserService.class);
    private final MedicalRecordServiceImpl service = new MedicalRecordServiceImpl(records,
            mock(DoctorService.class), mock(PatientService.class), users, mock(RelationshipRepository.class),
            mock(HealthPlanService.class), new MedicalMapperImpl(), mock(SimpMessagingTemplate.class), mock(InvoiceService.class),
            mock(InvoiceDetailRepository.class), labs, mock(AppointmentRepository.class));

    private final Doctor doctor = newDoctor();

    private static Doctor newDoctor() {
        Doctor d = new Doctor();
        d.setId(3);
        return d;
    }

    private MedicalRecord record(int id, boolean fromAppointment) {
        Patient patient = new Patient();
        patient.setId(50 + id);
        patient.setFullName("BN " + id);
        MedicalRecord r = new MedicalRecord();
        r.setId(id);
        r.setPatient(patient);
        r.setDoctor(doctor);
        if (fromAppointment) {
            r.setAppointment(new Appointment());
        }
        return r;
    }

    private static LabOrder lab(int recordId, String code, LabOrder.TestStatus status, boolean result) {
        MedicalRecord r = new MedicalRecord();
        r.setId(recordId);
        HealthPlan plan = new HealthPlan();
        plan.setCode(code);
        LabOrder l = new LabOrder();
        l.setMedicalRecord(r);
        l.setHealthPlan(plan);
        l.setStatus(status);
        if (result) {
            l.setLabResult(new LabResult());
        }
        return l;
    }

    private void asDoctor() {
        User actor = new User();
        actor.setId(9);
        actor.setDoctor(doctor);
        when(users.getCurrentUser()).thenReturn(actor);
    }

    @Test
    void doctorOwnListMarksSourceAndResultReadyWithOneBatchQuery() {
        asDoctor();
        MedicalRecord withAppointment = record(1, true);
        MedicalRecord walkIn = record(2, false);
        MedicalRecord waiting = record(3, true);
        when(records.findAll(isNull(), isNull(), isNull(), isNull(), eq(3), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(withAppointment, walkIn, waiting)));
        when(labs.findForResultSignal(any())).thenReturn(List.of(
                lab(1, HealthPlan.EXAM_FEE_CODE, LabOrder.TestStatus.HOAN_THANH, false),
                lab(1, "XN001", LabOrder.TestStatus.HOAN_THANH, true),
                lab(2, "XN001", LabOrder.TestStatus.HUY_BO, false),
                lab(3, "XN001", LabOrder.TestStatus.HOAN_THANH, true),
                lab(3, "XN002", LabOrder.TestStatus.CHO_KET_QUA, false)));

        List<MedicalResponse> out = service.findAllByDoctor(null, null, null, false, Pageable.unpaged()).getContent();

        assertThat(out).extracting(MedicalResponse::getAppointmentLinked).containsExactly(true, false, true);
        assertThat(out).extracting(MedicalResponse::getLabResultReady).containsExactly(true, false, false);
        verify(labs, times(1)).findForResultSignal(argThat(ids -> ids.size() == 3
                && ids.containsAll(List.of(1, 2, 3))));
        verify(labs, never()).findByMedicalRecordId(any());
        verify(records, never()).save(any());
    }

    @Test
    void staffListAndDepartmentPoolDoNotCarryTheResultSignal() {
        asDoctor();
        Department department = new Department();
        department.setId(7);
        doctor.setDepartment(department);
        when(records.findAll(isNull(), isNull(), isNull(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(record(1, false))));

        MedicalResponse staff = service.findAll(null, null, null, Pageable.unpaged()).getContent().get(0);
        MedicalResponse pool = service.findAllByDoctor(null, null, null, true, Pageable.unpaged()).getContent().get(0);

        assertThat(staff.getLabResultReady()).isNull();
        assertThat(pool.getLabResultReady()).isNull();
        assertThat(staff.getAppointmentLinked()).isFalse();
        assertThat(pool.getAppointmentLinked()).isFalse();
        verify(labs, never()).findForResultSignal(any());
    }

    @Test
    void emptyPageSkipsTheLabQuery() {
        asDoctor();
        when(records.findAll(isNull(), isNull(), isNull(), isNull(), eq(3), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        assertThat(service.findAllByDoctor(null, null, null, false, Pageable.unpaged()).getContent()).isEmpty();
        verify(labs, never()).findForResultSignal(any());
    }
}
