package com.dcm.demo.service.impl;

import com.dcm.demo.controller.AppointmentReceptionController;
import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.service.booking.AppointmentReceptionCommand;
import com.dcm.demo.service.booking.AppointmentReceptionService;
import com.dcm.demo.service.interfaces.LabOrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tiếp nhận lịch hẹn theo bác sĩ D8-R1 (POST/GET /api/appointments/{id}/reception) qua command/service/controller THẬT,
 * BookingActorResolver và đồng hồ giờ VN của {@link DoctorBookingHarness}, HealthPlanServiceImpl thật (KB001 theo mã).
 * Repository phiếu/hóa đơn/dòng phí là mock có kho trong bộ nhớ; LabOrderService là mock; transaction manager ghi lại
 * begin/commit/rollback. Thứ tự gọi và log transaction KHÔNG chứng minh khóa/commit/rollback trên MySQL (xem
 * ReceptionMysqlIT, chưa chạy).
 */
class AppointmentReceptionTest {
    private static final BigDecimal S = new BigDecimal("120000"); // snapshot trên lịch, khác phí theo bằng cấp (FEE)

    private DoctorBookingHarness h;
    private final MedicalRecordRepository recordRepository = mock(MedicalRecordRepository.class);
    private final InvoiceRepository invoiceRepository = mock(InvoiceRepository.class);
    private final InvoiceDetailRepository detailRepository = mock(InvoiceDetailRepository.class);
    private final LabOrderService labOrderService = mock(LabOrderService.class);
    private final List<MedicalRecord> records = new ArrayList<>();
    private final List<Invoice> invoices = new ArrayList<>();
    private final List<InvoiceDetail> details = new ArrayList<>();
    private HealthPlan kb;
    private HealthPlan pkg;
    private HealthPlanServiceImpl catalog;
    private AppointmentReceptionService service;
    private MockMvc mvc;
    private Doctor doctor;
    private Patient patient;
    private User receptionist;
    private User admin;
    private Appointment appt;

    @BeforeEach
    void setUp() {
        pkg = ordinaryPackage(1);
        h = new DoctorBookingHarness(NOW, pkg);
        kb = examFee(7);
        catalog = catalog(mock(ExaminationServiceRepository.class), kb, pkg);
        doctor = h.doctor(5, FEE);
        patient = h.patient(3);
        h.patient(4);
        receptionist = h.user(20, User.Role.LE_TAN);
        admin = h.user(30, User.Role.ADMIN);
        appt = h.existing(doctor, patient, TODAY, "10:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        appt.setTotalAmount(S);
        appt.setSymptoms("dat lich: ho");
        // đường đọc GET dùng findById (không khóa); harness chỉ giả lập findRoutingById/lockById
        when(h.appointmentRepository.findById(any())).thenAnswer(inv -> h.stored.stream()
                .filter(a -> Objects.equals(a.getId(), inv.getArgument(0))).findFirst());
        wireStores();
        service = serviceWith(h.clock);
        mvc = MockMvcBuilders.standaloneSetup(new AppointmentReceptionController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    /** doAnswer (không gọi lại answer cũ khi stub) nên gọi lại được sau khi một ca đã thay hành vi save. */
    private void wireStores() {
        doAnswer(inv -> {
            MedicalRecord r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(700 + records.size());
            }
            if (records.stream().noneMatch(x -> x == r)) {
                records.add(r);
            }
            return r;
        }).when(recordRepository).save(any());
        doAnswer(inv -> records.stream()
                .filter(r -> r.getAppointment() != null && Objects.equals(r.getAppointment().getId(), inv.getArgument(0)))
                .findFirst()).when(recordRepository).findByAppointmentIdWithInvoice(any());
        doAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            if (i.getId() == null) {
                i.setId(800 + invoices.size());
            }
            invoices.add(i);
            return i;
        }).when(invoiceRepository).save(any());
        doAnswer(inv -> {
            InvoiceDetail d = inv.getArgument(0);
            if (d.getId() == null) {
                d.setId(900 + details.size());
            }
            details.add(d);
            return d;
        }).when(detailRepository).save(any());
    }

    private AppointmentReceptionService serviceWith(Clock clock) {
        AppointmentReceptionCommand command = new AppointmentReceptionCommand(h.actorResolver, h.appointmentRepository,
                h.doctorRepository, h.patientRepository, recordRepository, invoiceRepository, detailRepository, catalog,
                labOrderService, clock, mock(com.dcm.demo.service.pkg.PackageReceptionCommand.class));
        return new AppointmentReceptionService(command, h.txManager);
    }

    private static ReceptionRequest body(Boolean paymentCollected, String symptoms) {
        ReceptionRequest request = new ReceptionRequest();
        request.setPaymentCollected(paymentCollected);
        request.setSymptoms(symptoms);
        return request;
    }

    private void assertNothingWritten(Appointment appointment, Appointment.AppointmentStatus status) {
        verify(recordRepository, never()).save(any());
        verify(invoiceRepository, never()).save(any());
        verify(detailRepository, never()).save(any());
        verifyNoInteractions(labOrderService);
        verify(h.appointmentRepository, never()).save(any());
        assertThat(appointment.getStatus()).isEqualTo(status);
    }

    private static void assertAppErrorCode(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOf(AppException.class);
        assertThat(((AppException) thrown).getErrorCode()).isEqualTo(expected);
    }

    // ---------------------------------------------------------------- tiếp nhận thành công

    @Test
    void receptionCreatesLinkedRecordInvoiceLabOrderAndStatusFromTheAppointmentOnly() {
        actAs(receptionist);
        doctor.getDegree().setExaminationFee(new BigDecimal("999999")); // giá danh mục đổi sau khi đặt: không được dùng

        ReceptionResponse result = service.receive(appt.getId(), body(true, "le tan ghi: sot"));

        MedicalRecord record = records.get(0);
        assertThat(records).hasSize(1);
        assertThat(record.getAppointment()).isSameAs(appt);
        assertThat(record.getPatient()).isSameAs(patient);
        assertThat(record.getDoctor()).isSameAs(doctor);
        assertThat(record.getHealthPlan()).isSameAs(kb);
        assertThat(record.getCode()).isEqualTo("PKL" + appt.getId());
        assertThat(record.getSymptoms()).isEqualTo("le tan ghi: sot");
        assertThat(record.getFee()).isEqualByComparingTo(S);
        assertThat(record.getTotal()).isEqualByComparingTo(S);
        assertThat(record.getStatus()).isEqualTo(MedicalRecord.RecordStatus.CHO_KHAM);

        Invoice invoice = invoices.get(0);
        assertThat(invoices).hasSize(1);
        assertThat(invoice.getMedicalRecord()).isSameAs(record);
        assertThat(invoice.getPatient()).isSameAs(patient);
        assertThat(invoice.getCode()).isEqualTo("HDL" + appt.getId());
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo(S);
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo(S);
        assertThat(invoice.getStatus()).isEqualTo(Invoice.PaymentStatus.DA_THANH_TOAN);
        assertThat(invoice.getPaymentMethod()).isEqualTo(Invoice.PaymentMethod.TIEN_MAT);
        assertThat(invoice.getCashier()).isSameAs(receptionist);

        InvoiceDetail line = details.get(0);
        assertThat(details).hasSize(1);
        assertThat(invoice.getInvoiceDetails()).containsExactly(line);
        assertThat(line.getHealthPlan()).isSameAs(kb);
        assertThat(line.getFee()).isEqualByComparingTo(S);
        assertThat(line.getPaidAmount()).isEqualByComparingTo(S);
        assertThat(line.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);
        assertThat(line.getPaymentMethod()).isEqualTo(Invoice.PaymentMethod.TIEN_MAT);

        verify(labOrderService).createLabOrderFromHealthPlan(record, null); // nhánh bác sĩ, không truyền ID KB001
        assertThat(appt.getStatus()).isEqualTo(Appointment.AppointmentStatus.HOAN_THANH);
        verify(h.appointmentRepository, times(1)).save(appt);
        assertThat(appt.getTotalAmount()).isEqualByComparingTo(S);
        assertThat(appt.getDoctor()).isSameAs(doctor);
        assertThat(appt.getPatient()).isSameAs(patient);

        assertThat(result.getOutcome()).isEqualTo(ReceptionResponse.Outcome.CREATED);
        assertThat(result.getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
        assertThat(result.getMedicalRecordId()).isEqualTo(record.getId());
        assertThat(result.getInvoiceId()).isEqualTo(invoice.getId());
        assertThat(result.getAmount()).isEqualByComparingTo(S);
        assertThat(result.getInvoiceTotal()).isEqualByComparingTo(S);
        assertThat(result.getInvoicePaid()).isEqualByComparingTo(S);
        assertThat(result.getCashierId()).isEqualTo(20);
        assertThat(result.getPaymentRequirement()).isEqualTo(ReceptionResponse.PaymentRequirement.REQUIRED);
        assertThat(result.getPaymentLabel()).isEqualTo("Đã thu");
        assertThat(result.getPatientId()).isEqualTo(3);
        assertThat(result.getDoctorId()).isEqualTo(5);
    }

    @Test
    void locksResourceThenPatientThenAppointmentAndWritesAfterTheChecksInOneBookingTransaction() {
        actAs(admin);

        service.receive(appt.getId(), body(true, null));

        InOrder order = inOrder(h.appointmentRepository, h.doctorRepository, h.patientRepository, recordRepository,
                invoiceRepository, detailRepository, labOrderService);
        order.verify(h.appointmentRepository).findRoutingById(appt.getId());
        order.verify(h.doctorRepository).lockById(5);
        order.verify(h.patientRepository).lockById(3);
        order.verify(h.appointmentRepository).lockById(appt.getId());
        order.verify(recordRepository).findByAppointmentIdWithInvoice(appt.getId());
        order.verify(recordRepository).save(any());
        order.verify(invoiceRepository).save(any());
        order.verify(detailRepository).save(any());
        order.verify(labOrderService).createLabOrderFromHealthPlan(any(), any());
        order.verify(h.appointmentRepository).save(appt);
        verify(h.planRepository, never()).lockById(any());
        assertThat(records.get(0).getSymptoms()).isEqualTo("dat lich: ho"); // body trống: dùng triệu chứng khi đặt
        assertThat(invoices.get(0).getCashier()).isSameAs(admin);

        assertThat(h.txManager.definitions).singleElement().satisfies(d -> {
            assertThat(d.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            assertThat(d.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
            assertThat(d.getTimeout()).isEqualTo(AppointmentServiceImpl.BOOKING_TX_TIMEOUT_SECONDS);
        });
        assertThat(h.txManager.log).containsExactly("begin", "commit");
    }

    @Test
    void commandMethodsOnlyJoinAnOpenTransaction() throws NoSuchMethodException {
        Transactional receive = AppointmentReceptionCommand.class.getMethod("receive", Integer.class, ReceptionRequest.class)
                .getAnnotation(Transactional.class);
        Transactional find = AppointmentReceptionCommand.class.getMethod("find", Integer.class).getAnnotation(Transactional.class);
        assertThat(receive.propagation()).isEqualTo(Propagation.MANDATORY);
        assertThat(find.propagation()).isEqualTo(Propagation.MANDATORY);
    }

    // ---------------------------------------------------------------- giá 0 và xác nhận thu

    @Test
    void zeroPriceNeedsNoConfirmationAndRecordsNoCashPayment() {
        actAs(receptionist);
        List<ReceptionRequest> bodies = Arrays.asList(null, body(null, null), body(false, null));
        for (int i = 0; i < bodies.size(); i++) {
            Appointment free = h.existing(doctor, patient, TODAY, "1" + (4 + i) + ":00", Appointment.AppointmentStatus.DA_XAC_NHAN);
            free.setTotalAmount(BigDecimal.ZERO);

            ReceptionResponse result = service.receive(free.getId(), bodies.get(i));

            Invoice invoice = invoices.get(i);
            assertThat(invoice.getTotalAmount()).isEqualByComparingTo("0");
            assertThat(invoice.getPaidAmount()).isEqualByComparingTo("0");
            assertThat(invoice.getPaymentMethod()).isNull();
            assertThat(invoice.getCashier()).isNull();
            assertThat(invoice.getNote()).isEqualTo("Không cần thu");
            assertThat(details.get(i).getPaidAmount()).isEqualByComparingTo("0");
            assertThat(details.get(i).getPaymentMethod()).isNull();
            assertThat(records.get(i).getFee()).isEqualByComparingTo("0");
            assertThat(free.getStatus()).isEqualTo(Appointment.AppointmentStatus.HOAN_THANH);
            assertThat(result.getPaymentRequirement()).isEqualTo(ReceptionResponse.PaymentRequirement.NONE);
            assertThat(result.getPaymentLabel()).isEqualTo("Không cần thu");
            assertThat(result.getPaymentMethod()).isNull();
        }
    }

    @Test
    void positivePriceWithoutExplicitConfirmationIsRejectedBeforeAnyWrite() {
        actAs(receptionist);
        for (ReceptionRequest request : Arrays.asList(null, body(null, "x"), body(false, "x"))) {
            assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), request)), ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED);
        }
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
        assertThat(h.txManager.log).containsExactly("begin", "rollback", "begin", "rollback", "begin", "rollback");
    }

    // ---------------------------------------------------------------- quyền

    @Test
    void onlyActiveReceptionistsAndAdminsMayReceiveOrRead() {
        User patientUser = h.user(10, User.Role.BENH_NHAN);
        h.link(patientUser, patient, true);
        User doctorUser = h.user(40, User.Role.BAC_SI);
        User disabled = h.user(50, User.Role.LE_TAN);
        disabled.setStatus(false);
        User nullStatus = h.user(51, User.Role.ADMIN);
        nullStatus.setStatus(null);

        anonymous();
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.UNAUTHENTICATED);
        assertAppErrorCode(catchThrowable(() -> service.find(appt.getId())), ErrorCode.UNAUTHENTICATED);
        for (User actor : List.of(patientUser, doctorUser, disabled, nullStatus)) {
            actAs(actor);
            assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.APPOINTMENT_FORBIDDEN);
            assertAppErrorCode(catchThrowable(() -> service.find(appt.getId())), ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        verify(h.appointmentRepository, never()).findRoutingById(any()); // từ chối trước khi đọc/khóa
        verify(h.appointmentRepository, never()).findById(any());
        verify(recordRepository, never()).findByAppointmentIdWithInvoice(any());
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void invalidAndUnknownIdsChangeNothing() {
        actAs(receptionist);
        for (Integer bad : Arrays.asList(null, 0, -1)) {
            assertAppErrorCode(catchThrowable(() -> service.receive(bad, body(true, null))), ErrorCode.RECEPTION_REQUEST_INVALID);
            assertAppErrorCode(catchThrowable(() -> service.find(bad)), ErrorCode.RECEPTION_REQUEST_INVALID);
        }
        verify(h.appointmentRepository, never()).findRoutingById(any());
        assertAppErrorCode(catchThrowable(() -> service.receive(4040, body(true, null))), ErrorCode.APPOINTMENT_NOT_FOUND);
        assertAppErrorCode(catchThrowable(() -> service.find(4040)), ErrorCode.APPOINTMENT_NOT_FOUND);
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    // ---------------------------------------------------------------- trạng thái, ngày, tài nguyên, giá

    @Test
    void onlyConfirmedAppointmentsAreReceivedAndAnUnlinkedCompletedOneNeedsReconciliation() {
        actAs(receptionist);
        for (Appointment.AppointmentStatus status : Arrays.asList(Appointment.AppointmentStatus.HUY,
                Appointment.AppointmentStatus.KHONG_DEN, null)) {
            appt.setStatus(status);
            assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_STATUS_INVALID);
            assertThat(appt.getStatus()).isEqualTo(status);
        }
        appt.setStatus(Appointment.AppointmentStatus.HOAN_THANH); // HOAN_THANH cũ (confirm trước D8-R1), không có phiếu
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_UNRECONCILED);
        assertNothingWritten(appt, Appointment.AppointmentStatus.HOAN_THANH);
        assertThat(records).isEmpty();
    }

    @Test
    void newReceptionOnlyOnTheAppointmentDayInVietnamTime() {
        actAs(receptionist);
        Appointment tomorrow = h.existing(doctor, patient, TOMORROW, "10:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        tomorrow.setTotalAmount(S);
        Appointment yesterday = h.existing(doctor, patient, TODAY.minusDays(1), "10:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        yesterday.setTotalAmount(S);
        for (Appointment other : List.of(tomorrow, yesterday)) {
            assertAppErrorCode(catchThrowable(() -> service.receive(other.getId(), body(true, null))), ErrorCode.RECEPTION_NOT_TODAY);
        }
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);

        // 17:30Z ngày 20 = 00:30 ngày 21 giờ VN: lịch ngày 21 được nhận, lịch ngày 20 thì không
        AppointmentReceptionService vnMidnight = serviceWith(Clock.fixed(Instant.parse("2026-10-20T17:30:00Z"), ZONE));
        assertAppErrorCode(catchThrowable(() -> vnMidnight.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_NOT_TODAY);
        assertThat(vnMidnight.receive(tomorrow.getId(), body(true, null)).getOutcome()).isEqualTo(ReceptionResponse.Outcome.CREATED);
    }

    @Test
    void inactiveDoctorIsRejectedAndNotReplaced() {
        actAs(receptionist);
        for (Boolean status : Arrays.asList(false, null)) {
            doctor.setStatus(status);
            assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_DOCTOR_INACTIVE);
        }
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
        assertThat(appt.getDoctor()).isSameAs(doctor);
    }

    @Test
    void missingOrNegativeSnapshotIsRejected() {
        actAs(receptionist);
        for (BigDecimal amount : Arrays.asList(null, new BigDecimal("-1"))) {
            appt.setTotalAmount(amount);
            assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_AMOUNT_INVALID);
        }
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void serviceBranchIsRejectedBeforeLockingOrWriting() {
        actAs(receptionist);
        Appointment serviceAppt = h.existingService(pkg, patient, TODAY, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        serviceAppt.setTotalAmount(new BigDecimal("150000"));

        assertAppErrorCode(catchThrowable(() -> service.receive(serviceAppt.getId(), body(true, null))),
                ErrorCode.RECEPTION_SERVICE_UNSUPPORTED);

        verify(h.planRepository, never()).lockById(any());
        verify(h.patientRepository, never()).lockById(any());
        verify(h.appointmentRepository, never()).lockById(any());
        assertNothingWritten(serviceAppt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void appointmentsWithBothTargetsOrNoPatientAreRejected() {
        actAs(receptionist);
        appt.setHealthPlan(pkg);
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_TARGET_INVALID);
        appt.setHealthPlan(null);
        appt.setPatient(null);
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_TARGET_INVALID);
        verify(h.doctorRepository, never()).lockById(any());
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void examFeeConfigurationErrorStopsBeforeTheFirstWrite() {
        actAs(receptionist);
        kb.setStatus(true); // KB001 sai hợp đồng

        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.EXAM_FEE_PLAN_INVALID);
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    // ---------------------------------------------------------------- gửi lặp và đối soát

    @Test
    void repeatedSubmissionReturnsTheStoredResultWithoutWritingOrFollowingTheNewPayload() {
        actAs(receptionist);
        ReceptionResponse first = service.receive(appt.getId(), body(true, "lan 1"));
        clearInvocations(recordRepository, invoiceRepository, detailRepository, labOrderService, h.appointmentRepository);

        ReceptionResponse again = service.receive(appt.getId(), body(false, "lan 2"));
        // ngày hôm sau: quy tắc đúng ngày chỉ áp cho tiếp nhận mới
        ReceptionResponse nextDay = serviceWith(Clock.fixed(NOW.plusDays(1).atZone(ZONE).toInstant(), ZONE))
                .receive(appt.getId(), null);

        for (ReceptionResponse result : List.of(again, nextDay)) {
            assertThat(result.getOutcome()).isEqualTo(ReceptionResponse.Outcome.EXISTING);
            assertThat(result.getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
            assertThat(result.getMedicalRecordId()).isEqualTo(first.getMedicalRecordId());
            assertThat(result.getInvoiceId()).isEqualTo(first.getInvoiceId());
            assertThat(result.getInvoicePaid()).isEqualByComparingTo(S);
        }
        verify(recordRepository, never()).save(any());
        verify(invoiceRepository, never()).save(any());
        verify(detailRepository, never()).save(any());
        verifyNoInteractions(labOrderService);
        verify(h.appointmentRepository, never()).save(any());
        assertThat(records).singleElement().satisfies(r -> assertThat(r.getSymptoms()).isEqualTo("lan 1"));
        assertThat(invoices).hasSize(1);
    }

    private MedicalRecord linkedRecord(Appointment appointment, Patient owner, boolean withInvoice) {
        MedicalRecord record = new MedicalRecord();
        record.setId(650 + records.size());
        record.setAppointment(appointment);
        record.setPatient(owner);
        record.setDoctor(doctor);
        record.setFee(S);
        if (withInvoice) {
            Invoice invoice = new Invoice();
            invoice.setId(660 + records.size());
            InvoiceDetail line = new InvoiceDetail();
            line.setHealthPlan(kb);
            line.setFee(S);
            invoice.getInvoiceDetails().add(line);
            record.setInvoice(invoice);
        }
        records.add(record);
        return record;
    }

    @Test
    void contradictoryLinkStatusOrInvoiceRequiresReconciliationAndIsNotRepaired() {
        actAs(receptionist);
        // (a) lịch chưa tiếp nhận nhưng đã có phiếu liên kết
        linkedRecord(appt, patient, true);
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_INCONSISTENT);
        assertThat(service.find(appt.getId()).getState()).isEqualTo(ReceptionResponse.State.INCONSISTENT);
        // (b) đã tiếp nhận, có phiếu nhưng thiếu hóa đơn
        records.clear();
        appt.setStatus(Appointment.AppointmentStatus.HOAN_THANH);
        linkedRecord(appt, patient, false);
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_INCONSISTENT);
        // (c) phiếu liên kết thuộc bệnh nhân khác
        records.clear();
        linkedRecord(appt, h.patients.get(4), true);
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_INCONSISTENT);

        assertNothingWritten(appt, Appointment.AppointmentStatus.HOAN_THANH);
    }

    // ---------------------------------------------------------------- bất biến của khoản phí ban đầu (D8-R1-fix1)

    private int slot;

    /** Một lịch hôm nay giá {@code amount} đã được tiếp nhận thật qua service (S > 0 có xác nhận thu). */
    private Appointment receivedToday(BigDecimal amount) {
        Appointment appointment = h.existing(doctor, patient, TODAY, java.time.LocalTime.of(7, 0).plusMinutes(10L * slot++).toString(),
                Appointment.AppointmentStatus.DA_XAC_NHAN);
        appointment.setTotalAmount(amount);
        assertThat(service.receive(appointment.getId(), body(true, null)).getOutcome()).isEqualTo(ReceptionResponse.Outcome.CREATED);
        return appointment;
    }

    private MedicalRecord recordOf(Appointment appointment) {
        return records.stream().filter(r -> r.getAppointment() == appointment).findFirst().orElseThrow();
    }

    private Invoice invoiceOf(Appointment appointment) {
        return recordOf(appointment).getInvoice();
    }

    private static InvoiceDetail examLine(Invoice invoice) {
        return invoice.getInvoiceDetails().stream().filter(d -> HealthPlan.isExamFee(d.getHealthPlan())).findFirst().orElseThrow();
    }

    private static InvoiceDetail copyOf(InvoiceDetail line) {
        InvoiceDetail copy = new InvoiceDetail();
        copy.setInvoice(line.getInvoice());
        copy.setHealthPlan(line.getHealthPlan());
        copy.setFee(line.getFee());
        copy.setPaidAmount(line.getPaidAmount());
        copy.setPaymentMethod(line.getPaymentMethod());
        copy.setStatus(line.getStatus());
        return copy;
    }

    /** GET trả INCONSISTENT không nhãn thu tiền; POST trả RCP_409_INCONSISTENT; không ghi, không sửa, lịch giữ nguyên. */
    private void assertInconsistentAndUntouched(String name, Appointment appointment) {
        clearInvocations(recordRepository, invoiceRepository, detailRepository, labOrderService, h.appointmentRepository);
        ReceptionResponse read = service.find(appointment.getId());
        assertThat(read.getState()).as(name).isEqualTo(ReceptionResponse.State.INCONSISTENT);
        assertThat(read.getPaymentLabel()).as(name + ": không gắn nhãn thu tiền").isNull();
        Throwable thrown = catchThrowable(() -> service.receive(appointment.getId(), body(true, "payload moi")));
        assertThat(thrown).as(name).isInstanceOf(AppException.class);
        assertThat(((AppException) thrown).getErrorCode()).as(name).isEqualTo(ErrorCode.RECEPTION_INCONSISTENT);
        verify(recordRepository, never()).save(any());
        verify(invoiceRepository, never()).save(any());
        verify(detailRepository, never()).save(any());
        verifyNoInteractions(labOrderService);
        verify(h.appointmentRepository, never()).save(any());
        assertThat(appointment.getStatus()).as(name).isEqualTo(Appointment.AppointmentStatus.HOAN_THANH);
    }

    @Test
    void everyInvariantOfThePaidInitialChargeIsCheckedAndAContradictionIsNeverRepaired() {
        actAs(receptionist);
        java.util.Map<String, java.util.function.Consumer<Appointment>> cases = new java.util.LinkedHashMap<>();
        cases.put("hóa đơn thuộc bệnh nhân khác", a -> invoiceOf(a).setPatient(h.patients.get(4)));
        cases.put("hóa đơn trỏ tới phiếu khác", a -> {
            MedicalRecord other = new MedicalRecord();
            other.setId(9999);
            invoiceOf(a).setMedicalRecord(other);
        });
        cases.put("S trên lịch khác phí ban đầu", a -> a.setTotalAmount(new BigDecimal("130000")));
        cases.put("phí ban đầu của phiếu lệch S", a -> recordOf(a).setFee(new BigDecimal("100000")));
        cases.put("phí dòng KB001 lệch S", a -> examLine(invoiceOf(a)).setFee(new BigDecimal("100000")));
        cases.put("thiếu dòng KB001", a -> invoiceOf(a).getInvoiceDetails().clear());
        cases.put("trùng dòng KB001", a -> invoiceOf(a).getInvoiceDetails().add(copyOf(examLine(invoiceOf(a)))));
        cases.put("dòng KB001 thu thiếu", a -> examLine(invoiceOf(a)).setPaidAmount(new BigDecimal("20000")));
        cases.put("dòng KB001 chưa thanh toán", a -> examLine(invoiceOf(a)).setStatus(InvoiceDetail.Status.CHUA_THANH_TOAN));
        cases.put("dòng KB001 thiếu phương thức", a -> examLine(invoiceOf(a)).setPaymentMethod(null));
        cases.put("hóa đơn thiếu người thu", a -> invoiceOf(a).setCashier(null));
        cases.put("tổng đã thu nhỏ hơn khoản ban đầu", a -> invoiceOf(a).setPaidAmount(new BigDecimal("50000")));
        cases.put("tổng đã thu vượt tổng tiền", a -> invoiceOf(a).setPaidAmount(S.add(BigDecimal.ONE)));
        cases.put("tổng tiền nhỏ hơn S", a -> {
            invoiceOf(a).setTotalAmount(new BigDecimal("50000"));
            invoiceOf(a).setPaidAmount(new BigDecimal("50000"));
        });
        cases.forEach((name, mutation) -> {
            Appointment received = receivedToday(S);
            assertThat(service.find(received.getId()).getState()).as(name + ": hợp lệ trước khi đổi").isEqualTo(ReceptionResponse.State.RECEIVED);
            mutation.accept(received);
            assertInconsistentAndUntouched(name, received);
        });
    }

    @Test
    void zeroPriceInitialChargeMustNotRecordACashPayment() {
        actAs(receptionist);
        java.util.Map<String, java.util.function.Consumer<Appointment>> cases = new java.util.LinkedHashMap<>();
        cases.put("S=0 nhưng dòng KB001 có số đã thu", a -> {
            examLine(invoiceOf(a)).setPaidAmount(BigDecimal.ONE);
            invoiceOf(a).setTotalAmount(BigDecimal.ONE);
            invoiceOf(a).setPaidAmount(BigDecimal.ONE);
        });
        cases.put("S=0 nhưng dòng KB001 ghi tiền mặt", a -> examLine(invoiceOf(a)).setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT));
        cases.forEach((name, mutation) -> {
            Appointment received = receivedToday(BigDecimal.ZERO);
            assertThat(service.find(received.getId()).getState()).as(name + ": hợp lệ trước khi đổi").isEqualTo(ReceptionResponse.State.RECEIVED);
            mutation.accept(received);
            assertInconsistentAndUntouched(name, received);
        });
    }

    @Test
    void validZeroPriceAndChargesAddedAfterReceptionStayReceivedOnReadAndRepeat() {
        actAs(receptionist);
        Appointment free = receivedToday(BigDecimal.ZERO);
        clearInvocations(recordRepository, invoiceRepository, detailRepository, labOrderService, h.appointmentRepository);
        ReceptionResponse freeRead = service.find(free.getId());
        assertThat(freeRead.getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
        assertThat(freeRead.getPaymentLabel()).isEqualTo("Không cần thu");
        assertThat(service.receive(free.getId(), null).getOutcome()).isEqualTo(ReceptionResponse.Outcome.EXISTING);

        // sau tiếp nhận: thêm chỉ định có dòng phí CHƯA thu (như createLabOrder + updateTotal), hóa đơn còn thu một phần
        Appointment charged = receivedToday(S);
        Invoice invoice = invoiceOf(charged);
        InvoiceDetail extra = new InvoiceDetail();
        extra.setInvoice(invoice);
        extra.setHealthPlan(labTest(8, room("P", "A01")));
        extra.setFee(new BigDecimal("50000"));
        extra.setPaidAmount(BigDecimal.ZERO);
        extra.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
        extra.setStatus(InvoiceDetail.Status.CHUA_THANH_TOAN);
        invoice.getInvoiceDetails().add(extra);
        invoice.setTotalAmount(S.add(new BigDecimal("50000")));
        invoice.setStatus(Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
        clearInvocations(recordRepository, invoiceRepository, detailRepository, labOrderService, h.appointmentRepository);

        ReceptionResponse pending = service.find(charged.getId());
        assertThat(pending.getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
        assertThat(pending.getPaymentLabel()).isEqualTo("Đã thu"); // khoản ban đầu đã thu, khoản bổ sung tách riêng
        assertThat(pending.getInvoiceTotal()).isEqualByComparingTo("170000");
        ReceptionResponse repeat = service.receive(charged.getId(), body(false, "payload moi"));
        assertThat(repeat.getOutcome()).isEqualTo(ReceptionResponse.Outcome.EXISTING);
        assertThat(repeat.getInvoicePaid()).isEqualByComparingTo(S);

        // khoản bổ sung đã thu xong
        extra.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        extra.setPaidAmount(new BigDecimal("50000"));
        invoice.setPaidAmount(S.add(new BigDecimal("50000")));
        invoice.setStatus(Invoice.PaymentStatus.DA_THANH_TOAN);
        assertThat(service.find(charged.getId()).getState()).isEqualTo(ReceptionResponse.State.RECEIVED);

        verify(recordRepository, never()).save(any());
        verify(invoiceRepository, never()).save(any());
        verify(detailRepository, never()).save(any());
        verifyNoInteractions(labOrderService);
        verify(h.appointmentRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- khóa, lỗi giữa chừng, lỗi ràng buộc

    @Test
    void routingChangedUnderTheLockStopsWithoutReverseLocking() {
        actAs(receptionist);
        when(h.appointmentRepository.lockById(appt.getId())).thenAnswer(inv -> {
            appt.setPatient(h.patients.get(4));
            return java.util.Optional.of(appt);
        });

        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        verify(h.patientRepository, never()).lockById(4);
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void lockFailureMapsTo409AndRollsBack() {
        actAs(receptionist);
        when(h.patientRepository.lockById(3)).thenThrow(new PessimisticLockingFailureException("lock wait timeout"));

        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.APPOINTMENT_LOCK_CONFLICT);
        assertThat(h.txManager.log).containsExactly("begin", "rollback");
        assertNothingWritten(appt, Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    /**
     * Lỗi bất kỳ khi tạo chỉ định (sau khi phiếu/hóa đơn/dòng phí đã ghi trong transaction) lan ra nguyên vẹn. Lỗi ở đây
     * là giả lập; không chứng minh mã lỗi của DepartmentServiceImpl thật (hiện ném RuntimeException khi thiếu phòng).
     */
    @Test
    void failureAfterTheFirstWritesPropagatesAndRollsBackTheWholeTransaction() {
        actAs(receptionist);
        IllegalStateException simulated = new IllegalStateException("gia lap loi khi tao chi dinh");
        doThrow(simulated).when(labOrderService).createLabOrderFromHealthPlan(any(), any());

        assertThat(catchThrowable(() -> service.receive(appt.getId(), body(true, null)))).isSameAs(simulated);

        // mock không hoàn tác bộ nhớ: chỉ chứng minh transaction bị rollback và lịch chưa được ghi HOAN_THANH
        assertThat(h.txManager.log).containsExactly("begin", "rollback");
        verify(h.appointmentRepository, never()).save(any());
        assertThat(appt.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
    }

    @Test
    void constraintViolationDuringWriteOrCommitBecomesAReceptionConflict() {
        actAs(receptionist);
        doThrow(new DataIntegrityViolationException("Duplicate entry")).when(recordRepository).save(any());
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_CONFLICT);
        assertThat(h.txManager.log).containsExactly("begin", "rollback");

        wireStores();
        h.txManager.log.clear();
        h.txManager.commitFailure = () -> new DataIntegrityViolationException("Duplicate entry uk_phieu_kham_benh_id_dat_lich");
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.RECEPTION_CONFLICT);
        assertThat(h.txManager.log).startsWith("begin", "commit-failed");

        h.txManager.commitFailure = () -> new PessimisticLockingFailureException("deadlock");
        appt.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
        records.clear();
        assertAppErrorCode(catchThrowable(() -> service.receive(appt.getId(), body(true, null))), ErrorCode.APPOINTMENT_LOCK_CONFLICT);
    }

    // ---------------------------------------------------------------- đường đọc khôi phục kết quả

    @Test
    void readPathDistinguishesNotReceivedReceivedUnreconciledAndNotApplicableWithoutLockingOrWriting() {
        actAs(receptionist);
        ReceptionResponse before = service.find(appt.getId());
        assertThat(before.getState()).isEqualTo(ReceptionResponse.State.NOT_RECEIVED);
        assertThat(before.getOutcome()).isNull();
        assertThat(before.getMedicalRecordId()).isNull();
        assertThat(before.getAmount()).isEqualByComparingTo(S);
        assertThat(before.getPaymentRequirement()).isEqualTo(ReceptionResponse.PaymentRequirement.REQUIRED);
        assertThat(before.getPaymentLabel()).isEqualTo("Cần thu trước khi tiếp nhận");

        ReceptionResponse created = service.receive(appt.getId(), body(true, null));
        clearInvocations(h.appointmentRepository, h.doctorRepository, h.patientRepository, recordRepository);
        h.txManager.definitions.clear();
        ReceptionResponse after = serviceWith(Clock.fixed(NOW.plusDays(2).atZone(ZONE).toInstant(), ZONE)).find(appt.getId());
        assertThat(after.getState()).isEqualTo(ReceptionResponse.State.RECEIVED);
        assertThat(after.getMedicalRecordId()).isEqualTo(created.getMedicalRecordId());
        assertThat(after.getMedicalRecordCode()).isEqualTo("PKL" + appt.getId());
        assertThat(after.getInvoiceCode()).isEqualTo("HDL" + appt.getId());
        assertThat(after.getPaymentLabel()).isEqualTo("Đã thu");
        assertThat(h.txManager.definitions).singleElement().satisfies(d -> assertThat(d.isReadOnly()).isTrue());
        verify(h.appointmentRepository, never()).lockById(any());
        verify(h.doctorRepository, never()).lockById(any());
        verify(recordRepository, never()).save(any());
        verify(h.appointmentRepository, never()).save(any());

        Appointment legacy = h.existing(doctor, patient, TODAY.minusDays(3), "09:00", Appointment.AppointmentStatus.HOAN_THANH);
        assertThat(service.find(legacy.getId()).getState()).isEqualTo(ReceptionResponse.State.UNRECONCILED);
        Appointment cancelled = h.existing(doctor, patient, TODAY, "15:00", Appointment.AppointmentStatus.HUY);
        assertThat(service.find(cancelled.getId()).getState()).isEqualTo(ReceptionResponse.State.NOT_APPLICABLE);
    }

    // ---------------------------------------------------------------- hợp đồng HTTP

    @Test
    void httpContractIgnoresClientSuppliedBusinessDataAndReportsRepeats() throws Exception {
        actAs(receptionist);
        String spoofed = "{\"paymentCollected\":true,\"symptoms\":\"ho\",\"patientId\":4,\"doctorId\":99,"
                + "\"amount\":1,\"price\":1,\"totalAmount\":1,\"cashierId\":30,\"healthPlanId\":1}";

        mvc.perform(post("/api/appointments/" + appt.getId() + "/reception").contentType(MediaType.APPLICATION_JSON).content(spoofed))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Appointment received successfully"))
                .andExpect(jsonPath("$.data.outcome").value("CREATED"))
                .andExpect(jsonPath("$.data.state").value("RECEIVED"))
                .andExpect(jsonPath("$.data.appointmentStatus").value("HOAN_THANH"))
                .andExpect(jsonPath("$.data.appointmentDate").value("2026-10-20"))
                .andExpect(jsonPath("$.data.patientId").value(3))
                .andExpect(jsonPath("$.data.doctorId").value(5))
                .andExpect(jsonPath("$.data.amount").value(120000))
                .andExpect(jsonPath("$.data.invoicePaid").value(120000))
                .andExpect(jsonPath("$.data.cashierId").value(20))
                .andExpect(jsonPath("$.data.paymentMethod").value("TIEN_MAT"));
        assertThat(records.get(0).getPatient()).isSameAs(patient);
        assertThat(records.get(0).getDoctor()).isSameAs(doctor);
        assertThat(invoices.get(0).getTotalAmount()).isEqualByComparingTo(S);
        assertThat(invoices.get(0).getCashier()).isSameAs(receptionist);

        mvc.perform(post("/api/appointments/" + appt.getId() + "/reception"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Appointment already received"))
                .andExpect(jsonPath("$.data.outcome").value("EXISTING"));
        mvc.perform(get("/api/appointments/" + appt.getId() + "/reception"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("RECEIVED"))
                .andExpect(jsonPath("$.data.medicalRecordCode").value("PKL" + appt.getId()));

        Appointment other = h.existing(doctor, patient, TODAY, "16:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        other.setTotalAmount(S);
        mvc.perform(post("/api/appointments/" + other.getId() + "/reception"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("RCP_400_PAYMENT"));
        actAs(h.user(40, User.Role.BAC_SI));
        mvc.perform(get("/api/appointments/" + appt.getId() + "/reception"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value("APPT_403"));
    }

    @Test
    void errorCodesOfTheReceptionContract() {
        assertThat(ErrorCode.RECEPTION_REQUIRED.getCode()).isEqualTo("RCP_409_USE_RECEPTION");
        assertThat(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED.getHttpStatus().value()).isEqualTo(400);
        assertThat(ErrorCode.RECEPTION_SERVICE_UNSUPPORTED.getHttpStatus().value()).isEqualTo(409);
        assertThat(ErrorCode.RECEPTION_UNRECONCILED.getCode()).isEqualTo("RCP_409_UNRECONCILED");
        assertThat(ErrorCode.RECEPTION_INCONSISTENT.getCode()).isEqualTo("RCP_409_INCONSISTENT");
        assertThat(ErrorCode.RECEPTION_NOT_TODAY.getCode()).isEqualTo("RCP_409_DATE");
    }
}
