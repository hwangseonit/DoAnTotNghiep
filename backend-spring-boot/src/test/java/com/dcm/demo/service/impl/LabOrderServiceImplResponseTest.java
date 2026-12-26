package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.LabOrderResponse;
import com.dcm.demo.mapper.LabOrderMapper;
import com.dcm.demo.mapper.LabResultMapper;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.service.interfaces.*;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Pure response tests: real builder and entities; no Spring, database or external adapter. */
class LabOrderServiceImplResponseTest {
    private final LabOrderRepository repository = mock(LabOrderRepository.class);
    private final LabOrderServiceImpl service = new LabOrderServiceImpl(repository,
            mock(UserService.class), mock(HealthPlanService.class), mock(MedicalRecordService.class),
            mock(DoctorService.class), mock(LabOrderMapper.class), mock(LabResultMapper.class),
            mock(InvoiceService.class), mock(DepartmentService.class), mock(ParamMapper.class),
            mock(ImageLabRepository.class));

    private static Doctor doctor(int id, String label) {
        Doctor doctor = new Doctor();
        doctor.setId(id);
        doctor.setPosition(label); // Preserve the existing display-label contract.
        return doctor;
    }

    private static LabOrder order() {
        MedicalRecord record = new MedicalRecord();
        record.setId(101);
        record.setDoctor(doctor(999, "Record doctor"));
        HealthPlan plan = new HealthPlan();
        plan.setId(303);
        plan.setName("Test lab service");
        LabOrder order = new LabOrder();
        order.setId(202);
        order.setCode("TEST-LAB-202");
        order.setMedicalRecord(record);
        order.setHealthPlan(plan);
        order.setOrderingDoctor(doctor(11, "Ordering doctor"));
        return order;
    }

    private static void assertIdentity(LabOrderResponse response) {
        assertThat(response.getId()).isEqualTo(202);
        assertThat(response.getRecordId()).isEqualTo(101);
        assertThat(response.getHealthPlanId()).isEqualTo(303);
        assertThat(response.getCode()).isEqualTo("TEST-LAB-202");
        assertThat(response.getHealthPlanName()).isEqualTo("Test lab service");
        assertThat(response.getDoctorOrdered()).isEqualTo("Ordering doctor");
    }

    @Test
    void unassignedPerformerKeepsNullIdAndLabel() {
        LabOrder order = order();
        order.setStatus(LabOrder.TestStatus.CHO_THUC_HIEN);

        LabOrderResponse response = service.buildResponse(order);

        assertIdentity(response);
        assertThat(response.getDoctorPerformedId()).isNull();
        assertThat(response.getDoctorPerformed()).isNull();
        assertThat(response.getStatus()).isEqualTo(LabOrder.TestStatus.CHO_THUC_HIEN);
        assertThat(order.getPerformingDoctor()).isNull();
        verifyNoInteractions(repository);
    }

    @Test
    void assignedPerformerUsesItsIdRatherThanOrderingOrRecordDoctor() {
        LabOrder order = order();
        order.setPerformingDoctor(doctor(22, "Performer one"));
        order.setStatus(LabOrder.TestStatus.DANG_THUC_HIEN);

        LabOrderResponse response = service.buildResponse(order);

        assertIdentity(response);
        assertThat(response.getDoctorPerformedId()).isEqualTo(22);
        assertThat(response.getDoctorPerformed()).isEqualTo("Performer one");
        assertThat(response.getStatus()).isEqualTo(LabOrder.TestStatus.DANG_THUC_HIEN);
        assertThat(order.getPerformingDoctor().getId()).isEqualTo(22);
        verifyNoInteractions(repository);
    }

    @Test
    void rebuildingAfterPerformerChangesUsesTheNewIdAndLabel() {
        LabOrder order = order();
        order.setStatus(LabOrder.TestStatus.DANG_THUC_HIEN);
        order.setPerformingDoctor(doctor(22, "Performer one"));
        LabOrderResponse before = service.buildResponse(order);

        order.setPerformingDoctor(doctor(33, "Performer two"));
        LabOrderResponse after = service.buildResponse(order);

        assertIdentity(after);
        assertThat(after.getDoctorPerformedId()).isEqualTo(33);
        assertThat(after.getDoctorPerformed()).isEqualTo("Performer two");
        assertThat(after.getStatus()).isEqualTo(LabOrder.TestStatus.DANG_THUC_HIEN);
        assertThat(before.getDoctorPerformedId()).isEqualTo(22);
        assertThat(before.getDoctorPerformed()).isEqualTo("Performer one");
        assertThat(order.getPerformingDoctor().getId()).isEqualTo(33);
        verifyNoInteractions(repository);
    }
}
