package com.dcm.demo.service.pkg;

import com.dcm.demo.dto.request.MedicalRequest;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PackageDirectReceptionTest {
    final PackageStore store = mock(PackageStore.class);
    final MedicalRecordRepository records = mock(MedicalRecordRepository.class);
    final ExaminationServiceRepository services = mock(ExaminationServiceRepository.class);
    final DoctorRepository doctors = mock(DoctorRepository.class);
    final InvoiceRepository invoices = mock(InvoiceRepository.class);
    final InvoiceDetailRepository lines = mock(InvoiceDetailRepository.class);
    final LabOrderRepository labs = mock(LabOrderRepository.class);
    final PackageStepEvents events = mock(PackageStepEvents.class);
    final PackageDirectReception service = new PackageDirectReception(store, records, services, doctors, invoices, lines, labs, events,
            Clock.fixed(Instant.parse("2026-11-22T01:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh")));
    final MedicalRequest request = new MedicalRequest();
    final Patient patient = new Patient();
    final User staff = new User();
    final HealthPlan plan = new HealthPlan();
    final HealthPlan lab = new HealthPlan();
    final BigDecimal price = new BigDecimal("450000");
    List<PackageStore.StepRow> steps;
    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service,"enabled",true);
        ReflectionTestUtils.setField(service,"simpleSteps",true);
        patient.setId(7);staff.setId(3);staff.setRole(User.Role.LE_TAN);
        plan.setId(4);plan.setName("Goi thu");plan.setType(HealthPlan.ServiceType.DICH_VU);lab.setId(5);
        request.setPatientId(7);request.setHealthPlanId(4);request.setSymptoms("walk-in");
        var pkg = new PackageStore.PackageRow(4,"P","Goi thu","DICH_VU",true,true,9,1);
        when(store.lockPackage(4,true)).thenReturn(Optional.of(pkg));when(store.findPackage(4)).thenReturn(Optional.of(pkg));
        when(store.findVersion(9)).thenReturn(Optional.of(new PackageStore.VersionRow(9,4,1,price)));
        when(services.findById(4)).thenReturn(Optional.of(plan));when(services.findById(5)).thenReturn(Optional.of(lab));
        steps=List.of(step(10,1,"TIEP_NHAN",null),step(11,2,"XET_NGHIEM",5),step(12,3,"KHAM",null));
        when(store.steps(9)).thenReturn(steps);when(store.roomLabel(1)).thenReturn(Optional.of("101A"));
        when(store.prerequisites(9)).thenReturn(Map.of(11,List.of(10),12,List.of(11)));
        when(records.save(any())).thenAnswer(a->{MedicalRecord r=a.getArgument(0);r.setId(42);return r;});
        when(labs.save(any())).thenAnswer(a->{LabOrder l=a.getArgument(0);l.setId(15);return l;});
    }
    private PackageStore.StepRow step(int id,int order,String type,Integer labId) {
        return new PackageStore.StepRow(id,9,order,type,type,true,1,2,labId,0,30);
    }
    @Test void cashWalkInCreatesOneMasterPaidPackageAndLinkedStepsWithoutAppointment() {
        MedicalRecord record=service.create(request,patient,staff).orElseThrow();
        assertNull(record.getAppointment());assertEquals(price,record.getTotal());
        assertSame(patient,record.getInvoice().getPatient());assertSame(staff,record.getInvoice().getCashier());
        assertEquals(price,record.getInvoice().getPaidAmount());assertEquals(1,record.getInvoice().getInvoiceDetails().size());
        verify(records,times(1)).save(any());verify(invoices,times(1)).save(any());verify(labs,times(1)).save(any());
        verify(store).insertProgress(eq(42),eq(steps.get(0)),isNull(),eq("HOAN_THANH"),eq(3),any(),any(),isNull());
        verify(store).insertProgress(eq(42),eq(steps.get(1)),eq("10"),eq("CHO"),isNull(),isNull(),isNull(),eq(15));
        verify(store).insertProgress(eq(42),eq(steps.get(2)),eq("11"),eq("CHO"),isNull(),isNull(),isNull(),isNull());
        verify(events,times(1)).stepsCreated(42);
    }
    @Test void switchOffDoesNotTouchPackageTablesOrCreateAnything() {
        ReflectionTestUtils.setField(service,"simpleSteps",false);
        assertTrue(service.create(request,patient,staff).isEmpty());
        verifyNoInteractions(store,records,invoices,lines,labs,events);
    }
    @Test void nonPackageReturnsToExistingFlow() {
        when(store.lockPackage(4,true)).thenReturn(Optional.of(new PackageStore.PackageRow(4,"S","Service","DICH_VU",true,true,null,1)));
        assertTrue(service.create(request,patient,staff).isEmpty());verifyNoInteractions(records,invoices,labs,events);
    }
    @Test void missingConclusionFailsBeforeAnyWrite() {
        when(store.steps(9)).thenReturn(List.of(steps.get(0),steps.get(1)));
        assertThrows(AppException.class,()->service.create(request,patient,staff));verifyNoInteractions(records,invoices,lines,labs,events);
    }
    @Test void missingRoomFailsBeforeAnyWrite() {
        when(store.roomLabel(1)).thenReturn(Optional.empty());
        assertThrows(AppException.class,()->service.create(request,patient,staff));verifyNoInteractions(records,invoices,lines,labs,events);
    }
    @Test void unpaidExistingInvoiceCannotCreateProgressOrChargeAgain() {
        request.setInvoiceId(99);Invoice invoice=new Invoice();invoice.setTotalAmount(price);invoice.setPaidAmount(BigDecimal.ZERO);
        when(invoices.findById(99)).thenReturn(Optional.of(invoice));
        assertThrows(AppException.class,()->service.create(request,patient,staff));
        verifyNoInteractions(records,lines,labs,events);verify(invoices,never()).save(any());
    }
    @Test void paidExistingInvoiceIsAttachedWithoutNewFeeLineOrPayment() {
        request.setInvoiceId(99);Invoice invoice=new Invoice();invoice.setId(99);invoice.setPatient(patient);invoice.setTotalAmount(price);invoice.setPaidAmount(price);invoice.setStatus(Invoice.PaymentStatus.DA_THANH_TOAN);
        InvoiceDetail line=new InvoiceDetail();line.setHealthPlan(plan);line.setFee(price);line.setPaidAmount(price);line.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);invoice.getInvoiceDetails().add(line);
        when(invoices.findById(99)).thenReturn(Optional.of(invoice));
        MedicalRecord r=service.create(request,patient,staff).orElseThrow();assertSame(invoice,r.getInvoice());
        verifyNoInteractions(lines);verify(invoices,times(1)).save(invoice);assertEquals(price,invoice.getPaidAmount());
    }
    @Test void routesLabServiceLocksFromSelectedVersion() {
        when(store.labServicesOfVersion(9)).thenReturn(List.of(5));
        assertEquals(List.of(5),service.serviceIds(4,false));assertEquals(List.of(5),service.serviceIds(4,true));
    }
    @Test void internalExamFeeCannotBypassExistingDirectGuard() {
        plan.setCode("KB001");
        assertThrows(AppException.class,()->service.create(request,patient,staff));
        verifyNoInteractions(records,invoices,lines,labs,events);
    }
    @Test void packageContainingInternalFeeStillFailsBeforeWrites() {
        HealthPlan fee=new HealthPlan();fee.setCode("KB001");
        healthPlanDetail detail=new healthPlanDetail();detail.setServiceDetail(fee);plan.setHealthPlanDetails(List.of(detail));
        assertThrows(AppException.class,()->service.create(request,patient,staff));
        verifyNoInteractions(records,invoices,lines,labs,events);
    }
}
