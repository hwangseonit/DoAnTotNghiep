package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.InvoiceRequest;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.InvoiceMapper;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Patient;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.service.interfaces.DoctorService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Dòng hóa đơn phí khám (QR/tiền mặt) nhận diện KB001 theo mã; dịch vụ thường ở ID 1 đi nhánh thường. */
class InvoiceServiceImplExamFeeTest {

    private final InvoiceRepository invoiceRepository = mock(InvoiceRepository.class);
    private final InvoiceDetailRepository detailRepository = mock(InvoiceDetailRepository.class);
    private final DoctorService doctorService = mock(DoctorService.class);
    private final InvoiceMapper invoiceMapper = mock(InvoiceMapper.class);
    private final ExaminationServiceRepository planRepository = mock(ExaminationServiceRepository.class);

    @SuppressWarnings("unchecked")
    private InvoiceServiceImpl service(HealthPlan... plans) {
        return new InvoiceServiceImpl(invoiceRepository, detailRepository, doctorService, catalog(planRepository, plans),
                invoiceMapper, mock(RedisTemplate.class));
    }

    private InvoiceDetail onlySavedDetail() {
        ArgumentCaptor<InvoiceDetail> captor = ArgumentCaptor.forClass(InvoiceDetail.class);
        verify(detailRepository).save(captor.capture());
        return captor.getValue();
    }

    private static MedicalRecord record(Doctor doctor, HealthPlan plan) {
        MedicalRecord record = new MedicalRecord();
        Patient patient = new Patient();
        patient.setId(3);
        record.setPatient(patient);
        record.setDoctor(doctor);
        record.setHealthPlan(plan);
        return record;
    }

    /** Trạng thái hóa đơn chụp NGAY tại lần repository.save đầu tiên (không đọc lại object mutable về sau). */
    private record FirstSave(Patient patient, MedicalRecord record, Invoice.PaymentMethod method, BigDecimal total) {
    }

    private AtomicReference<FirstSave> captureFirstInvoiceSave() {
        AtomicReference<FirstSave> first = new AtomicReference<>();
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(call -> {
            Invoice invoice = call.getArgument(0);
            first.compareAndSet(null, new FirstSave(invoice.getPatient(), invoice.getMedicalRecord(),
                    invoice.getPaymentMethod(), invoice.getTotalAmount()));
            return invoice;
        });
        return first;
    }

    // ---------------------------------------------------------------- tiền mặt: bệnh nhân của hóa đơn (E4)

    @Test
    void cashDoctorExamInvoiceCarriesTheRecordPatientAtFirstSave() {
        HealthPlan kb = examFee(7);
        InvoiceServiceImpl service = service(ordinaryPackage(1), kb);
        AtomicReference<FirstSave> first = captureFirstInvoiceSave();
        MedicalRecord record = record(doctor(5), kb);

        service.createInvoiceForCash(record);

        FirstSave saved = first.get();
        assertThat(saved).isNotNull();
        assertThat(saved.patient()).isSameAs(record.getPatient());
        assertThat(saved.record()).isSameAs(record);
        assertThat(saved.method()).isEqualTo(Invoice.PaymentMethod.TIEN_MAT);
        assertThat(saved.total()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(onlySavedDetail().getFee()).isEqualByComparingTo(DOCTOR_FEE);
    }

    @Test
    void cashOrdinaryPackageInvoiceCarriesTheRecordPatientAtFirstSave() {
        HealthPlan pkg = ordinaryPackage(1);
        InvoiceServiceImpl service = service(pkg, examFee(7));
        AtomicReference<FirstSave> first = captureFirstInvoiceSave();
        MedicalRecord record = record(null, pkg);

        service.createInvoiceForCash(record);

        FirstSave saved = first.get();
        assertThat(saved).isNotNull();
        assertThat(saved.patient()).isSameAs(record.getPatient());
        assertThat(saved.patient().getId()).isEqualTo(3);
        assertThat(saved.record()).isSameAs(record);
        assertThat(saved.method()).isEqualTo(Invoice.PaymentMethod.TIEN_MAT);
        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(pkg);
        assertThat(detail.getFee()).isEqualByComparingTo("150000");
    }

    @Test
    void cashZeroPriceServiceStillCarriesThePatientAndRecordsZero() {
        HealthPlan free = plan(4, null, HealthPlan.ServiceType.XET_NGHIEM, "0", true, room("P", "A4"));
        InvoiceServiceImpl service = service(free, examFee(7));
        AtomicReference<FirstSave> first = captureFirstInvoiceSave();
        MedicalRecord record = record(null, free);

        service.createInvoiceForCash(record);

        assertThat(first.get().patient()).isSameAs(record.getPatient());
        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(free);
        assertThat(detail.getFee()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // ---------------------------------------------------------------- tiền mặt

    @Test
    void cashDoctorExamWritesKb001DetailAtItsRealIdWithDegreeFee() {
        HealthPlan kb = examFee(7);
        InvoiceServiceImpl service = service(ordinaryPackage(1), kb);

        service.createInvoiceForCash(record(doctor(5), kb));

        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(kb);
        assertThat(detail.getHealthPlan().getId()).isEqualTo(7);
        assertThat(detail.getFee()).isEqualByComparingTo(DOCTOR_FEE);
        assertThat(detail.getPaidAmount()).isEqualByComparingTo(DOCTOR_FEE);
        assertThat(detail.getDescription()).isEqualTo("Phí khám bệnh");
        assertThat(detail.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);
    }

    @Test
    void cashOrdinaryPackageWithIdOneAndNoDoctorUsesNormalBranch() {
        HealthPlan pkg = ordinaryPackage(1);
        InvoiceServiceImpl service = service(pkg, examFee(7));

        service.createInvoiceForCash(record(null, pkg));

        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(pkg);
        assertThat(detail.getFee()).isEqualByComparingTo("150000");
        assertThat(detail.getDescription()).isEqualTo(pkg.getName());
        verify(planRepository, never()).findAllByCode(any());
    }

    @Test
    void cashDoctorExamWorksWhenKb001HasIdOne() {
        HealthPlan kb = examFee(1);
        InvoiceServiceImpl service = service(kb, ordinaryPackage(2));

        service.createInvoiceForCash(record(doctor(5), kb));

        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(kb);
        assertThat(detail.getFee()).isEqualByComparingTo(DOCTOR_FEE);
        assertThat(detail.getDescription()).isEqualTo("Phí khám bệnh");
    }

    @Test
    void cashNullCodeServiceIsNeverTreatedAsExamFee() {
        HealthPlan noCode = plan(4, null, HealthPlan.ServiceType.XET_NGHIEM, "30000", true, room("P", "A4"));
        InvoiceServiceImpl service = service(noCode, examFee(7));

        service.createInvoiceForCash(record(null, noCode));

        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(noCode);
        assertThat(detail.getFee()).isEqualByComparingTo("30000");
    }

    @Test
    void cashDoctorExamFailsClearlyWhenKb001IsMissing() {
        InvoiceServiceImpl service = service(ordinaryPackage(1));

        assertAppError(() -> service.createInvoiceForCash(record(doctor(5), null)), ErrorCode.EXAM_FEE_PLAN_MISSING);
        verify(detailRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- QR

    @Test
    void qrWithOrdinaryPackageIdOneGoesToPackageBranch() {
        HealthPlan pkg = ordinaryPackage(1);
        InvoiceServiceImpl service = service(pkg, examFee(7));
        InvoiceRequest request = new InvoiceRequest();
        request.setHealthPlanIds(List.of(1));
        when(invoiceMapper.toEntity(request)).thenReturn(new Invoice());

        var response = service.createInvoiceForQR(request);

        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(pkg);
        assertThat(detail.getFee()).isEqualByComparingTo("150000");
        assertThat(response.getExamFee()).isEqualTo(150000);
        verifyNoInteractions(doctorService);
    }

    @Test
    void qrDoctorExamUsesKb001AtItsRealId() {
        HealthPlan kb = examFee(7);
        InvoiceServiceImpl service = service(ordinaryPackage(1), kb);
        InvoiceRequest request = new InvoiceRequest();
        request.setDoctorId(5);
        when(invoiceMapper.toEntity(request)).thenReturn(new Invoice());
        when(doctorService.findById(5)).thenReturn(doctor(5));

        var response = service.createInvoiceForQR(request);

        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(kb);
        assertThat(detail.getFee()).isEqualByComparingTo(DOCTOR_FEE);
        assertThat(detail.getDescription()).isEqualTo("Phí khám bệnh");
        assertThat(response.getExamFee()).isEqualTo(DOCTOR_FEE.intValue());
    }

    @Test
    void qrNamingKb001IsTreatedAsDoctorExamNotAsAServiceLine() {
        HealthPlan kb = examFee(7);
        InvoiceServiceImpl service = service(kb);
        InvoiceRequest request = new InvoiceRequest();
        request.setHealthPlanIds(List.of(7));
        request.setDoctorId(5);
        when(invoiceMapper.toEntity(request)).thenReturn(new Invoice());
        when(doctorService.findById(5)).thenReturn(doctor(5));

        service.createInvoiceForQR(request);

        InvoiceDetail detail = onlySavedDetail();
        assertThat(detail.getHealthPlan()).isSameAs(kb);
        assertThat(detail.getFee()).isEqualByComparingTo(DOCTOR_FEE);
    }

    @Test
    void invoiceTotalsFollowTheChosenBranch() {
        HealthPlan pkg = ordinaryPackage(1);
        InvoiceServiceImpl service = service(pkg, examFee(7));
        MedicalRecord record = record(null, pkg);
        ArgumentCaptor<Invoice> invoices = ArgumentCaptor.forClass(Invoice.class);

        service.createInvoiceForCash(record);

        verify(invoiceRepository, atLeastOnce()).save(invoices.capture());
        Invoice invoice = invoices.getValue();
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo(new BigDecimal("150000"));
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo(new BigDecimal("150000"));
    }
}
