package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.InvoiceDetailResponse;
import com.dcm.demo.dto.response.MedicalResponse;
import com.dcm.demo.dto.response.PatientResponse;
import com.dcm.demo.mapper.MedicalMapperImpl;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import com.dcm.demo.service.interfaces.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real service projection, generated mapper and ConvertUtil; mocks only supply stored objects. No persistence. */
class MedicalRecordInvoiceResponseTest {
    private final MedicalRecordRepository records = mock(MedicalRecordRepository.class);
    private final LabOrderRepository labs = mock(LabOrderRepository.class);
    private final PatientService patients = mock(PatientService.class);
    private final UserService users = mock(UserService.class);
    private final RelationshipRepository relationships = mock(RelationshipRepository.class);
    private final MedicalRecordServiceImpl service = new MedicalRecordServiceImpl(records,
            mock(DoctorService.class), patients, users, relationships, mock(HealthPlanService.class),
            new MedicalMapperImpl(), mock(SimpMessagingTemplate.class), mock(InvoiceService.class),
            mock(InvoiceDetailRepository.class), labs, mock(AppointmentRepository.class));

    private static HealthPlan plan(int id, String name, HealthPlan.ServiceType type) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setName(name);
        plan.setType(type);
        return plan;
    }

    private MedicalRecord record(HealthPlan root) {
        Patient patient = new Patient();
        patient.setId(7);
        patient.setFullName("Fixture patient");
        Doctor doctor = new Doctor();
        doctor.setId(8);
        doctor.setFullName("Fixture doctor");
        MedicalRecord record = new MedicalRecord();
        record.setId(101);
        record.setCode("TEST-MR-101");
        record.setPatient(patient);
        record.setDoctor(doctor);
        record.setHealthPlan(root);
        record.setDate(LocalDateTime.of(2026, 10, 31, 2, 0));
        record.setStatus(MedicalRecord.RecordStatus.CHO_XET_NGHIEM);
        record.setSymptoms("Saved symptoms");
        record.setTotal(new BigDecimal("200000"));
        when(records.findById(101)).thenReturn(Optional.of(record));
        return record;
    }

    private MedicalRecord stored(Integer total, Integer paid, Invoice.PaymentMethod method) {
        MedicalRecord record = record(null);
        Invoice invoice = new Invoice(); invoice.setId(55); invoice.setCode("INV-55");
        invoice.setMedicalRecord(record); invoice.setPatient(record.getPatient());
        invoice.setTotalAmount(total == null ? null : BigDecimal.valueOf(total));
        invoice.setPaidAmount(paid == null ? null : BigDecimal.valueOf(paid));
        invoice.setPaymentMethod(method); invoice.setStatus(Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
        record.setInvoice(invoice); return record;
    }
    @Test void nameComesFromInvoiceOwnerNotLoggedInActor() {
        MedicalRecord record = stored(200000,120000,Invoice.PaymentMethod.TIEN_MAT);
        Patient invoiceOwner = new Patient(); invoiceOwner.setId(7); invoiceOwner.setFullName("Invoice owner");
        record.getInvoice().setPatient(invoiceOwner);
        User actor = new User(); actor.setId(99); actor.setName("Different actor");
        org.mockito.Mockito.lenient().when(users.getCurrentUser()).thenReturn(actor);
        var response = service.getInvoiceByMedicalRecordId(101);
        assertThat(response.getPatientName()).isEqualTo("Invoice owner");
        assertThat(response.getId()).isEqualTo(55); assertThat(response.getCode()).isEqualTo("INV-55");
        assertThat(response.getTotalAmount()).isEqualTo(200000); assertThat(response.getPaidAmount()).isEqualTo(120000);
        assertThat(response.getPaymentMethod()).isEqualTo("TIEN_MAT");
        assertThat(response.getStatus()).isEqualTo(Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
        verifyNoInteractions(users); verify(records,never()).save(any());
    }
    @Test void zeroAndNullMethodKeepTheirMeaning() {
        stored(0,0,null);var response=service.getInvoiceByMedicalRecordId(101);
        assertThat(response.getPatientName()).isEqualTo("Fixture patient");
        assertThat(response.getTotalAmount()).isZero();assertThat(response.getPaidAmount()).isZero();assertThat(response.getPaymentMethod()).isNull();
    }
    @Test void nullAmountsAreNotConvertedToZero() {
        stored(null,null,null);var response=service.getInvoiceByMedicalRecordId(101);
        assertThat(response.getPatientName()).isEqualTo("Fixture patient");assertThat(response.getTotalAmount()).isNull();assertThat(response.getPaidAmount()).isNull();assertThat(response.getPaymentMethod()).isNull();
    }
    private void rejects(com.dcm.demo.exception.ErrorCode code) {
        org.assertj.core.api.Assertions.assertThatThrownBy(()->service.getInvoiceByMedicalRecordId(101))
         .isInstanceOfSatisfying(com.dcm.demo.exception.AppException.class,e->assertThat(e.getErrorCode()).isEqualTo(code));
        verify(records,never()).save(any());
    }
    @Test void missingOwnerIsNotReplacedWithRecordOrActorName() {var record=stored(1,0,null);record.getInvoice().setPatient(null);rejects(com.dcm.demo.exception.ErrorCode.MR_INVOICE_UNRECONCILED);}
    @Test void mismatchedOwnerIsRejected() {var record=stored(1,0,null);Patient other=new Patient();other.setId(88);other.setFullName("Wrong owner");record.getInvoice().setPatient(other);rejects(com.dcm.demo.exception.ErrorCode.MR_INVOICE_PATIENT);}
    @Test void mismatchedRecordLinkIsRejected() {var record=stored(1,0,null);MedicalRecord other=new MedicalRecord();other.setId(88);record.getInvoice().setMedicalRecord(other);rejects(com.dcm.demo.exception.ErrorCode.MR_INVOICE_LINKED);}
}
