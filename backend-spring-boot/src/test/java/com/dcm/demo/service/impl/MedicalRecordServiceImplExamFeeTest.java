package com.dcm.demo.service.impl;

import com.dcm.demo.controller.MedicalController;
import com.dcm.demo.dto.request.MedicalRequest;
import com.dcm.demo.dto.request.WebhookRequest;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.MedicalMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.LabOrderService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import com.dcm.demo.service.medical.RowLocks;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tạo phiếu khám và webhook PayOS (V1) nhận diện KB001 theo mã; chặn chọn KB001 trước lần ghi đầu tiên. */
class MedicalRecordServiceImplExamFeeTest {

    private final MedicalRecordRepository repository = mock(MedicalRecordRepository.class);
    private final DoctorService doctorService = mock(DoctorService.class);
    private final InvoiceService invoiceService = mock(InvoiceService.class);
    private final InvoiceDetailRepository detailRepository = mock(InvoiceDetailRepository.class);
    private final ExaminationServiceRepository planRepository = mock(ExaminationServiceRepository.class);

    private MedicalRecordServiceImpl service(HealthPlan... plans) {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(doctorService.findById(5)).thenReturn(doctor(5));
        return new MedicalRecordServiceImpl(repository, doctorService, mock(PatientService.class), mock(UserService.class),
                mock(RelationshipRepository.class), catalog(planRepository, plans), mock(MedicalMapper.class),
                mock(SimpMessagingTemplate.class), invoiceService, detailRepository, mock(LabOrderRepository.class),
                mock(AppointmentRepository.class));
    }

    private static MedicalRequest request(Integer doctorId, Integer healthPlanId) {
        MedicalRequest request = new MedicalRequest();
        request.setPatientId(3);
        request.setDoctorId(doctorId);
        request.setHealthPlanId(healthPlanId);
        return request;
    }

    // ---------------------------------------------------------------- tạo phiếu khám

    @Test
    void doctorExamAttachesTheResolvedKb001EntityNotATransientIdOne() {
        HealthPlan kb = examFee(7);
        MedicalRecordServiceImpl service = service(ordinaryPackage(1), kb);

        MedicalRecord saved = service.create(request(5, 0));

        assertThat(saved.getHealthPlan()).isSameAs(kb);
        assertThat(saved.getFee()).isEqualByComparingTo(DOCTOR_FEE);
        verify(invoiceService).createInvoiceForCash(saved);
    }

    @Test
    void ordinaryPackageWithIdOneIsAttachedAsIs() {
        HealthPlan pkg = ordinaryPackage(1);
        MedicalRecordServiceImpl service = service(pkg, examFee(7));

        MedicalRecord saved = service.create(request(null, 1));

        assertThat(saved.getHealthPlan()).isSameAs(pkg);
        assertThat(HealthPlan.isExamFee(saved.getHealthPlan())).isFalse();
    }

    @Test
    void missingKb001FailsBeforeSavingTheRecord() {
        MedicalRecordServiceImpl service = service(ordinaryPackage(1));

        assertAppError(() -> service.create(request(5, 0)), ErrorCode.EXAM_FEE_PLAN_MISSING);
        verify(repository, never()).save(any());
        verifyNoInteractions(invoiceService);
    }

    @Test
    void choosingKb001DirectlyIsRejectedBeforeSaving() {
        MedicalRecordServiceImpl service = service(examFee(7));

        assertAppError(() -> service.create(request(null, 7)), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        verify(repository, never()).save(any());
        verifyNoInteractions(invoiceService);
    }

    /** D8-R1: phiếu từ lịch hẹn chỉ tạo qua lệnh tiếp nhận; POST /api/medical-record có appointmentId bị từ chối trước mọi ghi. */
    @Test
    void recordWithAnAppointmentIsRejectedBeforeAnyReadOrWriteAndNoLabOrderIsCreated() throws Exception {
        MedicalRecordServiceImpl service = service(ordinaryPackage(1), examFee(7));
        LabOrderService labOrderService = mock(LabOrderService.class);
        // MEDICAL-WORKFLOW-1: controller đi qua MedicalRecordWorkflow; actor lễ tân để tới được phép kiểm appointmentId
        MedicalRecordAccess access = mock(MedicalRecordAccess.class);
        when(access.requireStaff(any())).thenReturn(new User());
        PatientRepository patients = mock(PatientRepository.class);
        // fix1: constructor nhận RowLocks (đọc khóa) thay LabOrderRepository/InvoiceRepository
        RowLocks locks = mock(RowLocks.class);
        MedicalRecordWorkflow workflow = new MedicalRecordWorkflow(access, repository, service, labOrderService,
                locks, patients, mock(DoctorRepository.class), mock(com.dcm.demo.service.interfaces.InvoiceService.class), mock(com.dcm.demo.service.pkg.PackageStepGuard.class)); // F2: thu tiền qua InvoiceService
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MedicalController(workflow))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        for (Integer appointmentId : new Integer[]{500, 0}) {
            MedicalRequest withAppointment = request(5, 0);
            withAppointment.setAppointmentId(appointmentId);
            assertAppError(() -> service.create(withAppointment), ErrorCode.RECEPTION_REQUIRED);
        }
        mvc.perform(post("/api/medical-record").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientId\":3,\"doctorId\":5,\"healthPlanId\":0,\"appointmentId\":500}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value("RCP_409_USE_RECEPTION"));

        verify(repository, never()).save(any());
        verifyNoInteractions(invoiceService, labOrderService);
        verify(doctorService, never()).findById(any());
        verifyNoInteractions(patients, locks);
    }

    /** Hồi quy E4: phiếu trực tiếp (không lịch) vẫn tạo phiếu + hóa đơn tiền mặt như trước. */
    @Test
    void directRecordWithoutAppointmentStillCreatesTheCashInvoice() {
        MedicalRecordServiceImpl service = service(ordinaryPackage(1), examFee(7));

        MedicalRecord saved = service.create(request(5, 0));

        assertThat(saved.getAppointment()).isNull();
        verify(invoiceService).createInvoiceForCash(saved);
    }

    @Test
    void choosingAPackageThatContainsKb001IsRejectedBeforeSaving() {
        HealthPlan kb = examFee(7);
        MedicalRecordServiceImpl service = service(ordinaryPackage(1, kb), kb);

        assertAppError(() -> service.create(request(null, 1)), ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        verify(repository, never()).save(any());
    }

    // ---------------------------------------------------------------- webhook PayOS (nhánh V1)

    private static InvoiceDetail detail(HealthPlan plan, String fee) {
        InvoiceDetail detail = new InvoiceDetail();
        detail.setHealthPlan(plan);
        detail.setFee(new BigDecimal(fee));
        return detail;
    }

    private void payWebhook(MedicalRecordServiceImpl service, Invoice invoice, long amount) {
        when(invoiceService.findByPayosOrder(99L)).thenReturn(invoice);
        WebhookRequest.DataPayload data = new WebhookRequest.DataPayload();
        data.setOrderCode(99L);
        data.setAmount(amount);
        data.setCode("00");
        data.setDescription("QR thanh toan");
        WebhookRequest request = new WebhookRequest();
        request.setSuccess(true);
        request.setData(data);
        service.webhookPayosForCheckStatus(request);
    }

    private InvoiceDetail paidDetail() {
        ArgumentCaptor<InvoiceDetail> captor = ArgumentCaptor.forClass(InvoiceDetail.class);
        verify(detailRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void webhookTreatsOrdinaryServiceWithIdOneAsServiceLine() {
        HealthPlan lab = labTest(1, room("P", "A01"));
        HealthPlan kb = examFee(7);
        MedicalRecordServiceImpl service = service(lab, kb);
        Invoice invoice = new Invoice();
        invoice.setId(40);
        InvoiceDetail labLine = detail(lab, "50000");
        invoice.getInvoiceDetails().addAll(List.of(labLine, detail(kb, "0")));

        payWebhook(service, invoice, 50000);

        assertThat(paidDetail()).isSameAs(labLine);
        assertThat(labLine.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);
    }

    @Test
    void webhookPaysKb001LineForDoctorExamWhateverItsId() {
        for (int id : new int[]{1, 7}) {
            reset(detailRepository, invoiceService);
            HealthPlan kb = examFee(id);
            MedicalRecordServiceImpl service = service(kb);
            Invoice invoice = new Invoice();
            invoice.setId(41);
            InvoiceDetail feeLine = detail(kb, "100000");
            invoice.getInvoiceDetails().add(feeLine);

            payWebhook(service, invoice, 100000);

            assertThat(paidDetail()).isSameAs(feeLine);
            assertThat(feeLine.getPaidAmount()).isEqualByComparingTo("100000");
        }
    }
}
