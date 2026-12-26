package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.interfaces.LabOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Tiếp nhận lịch KHÁM CHUYÊN KHOA (đặt theo dịch vụ, không bác sĩ, không phiên bản gói). Chạy trong ranh giới BookingTransactions
 * do AppointmentReceptionService mở (MANDATORY); quyền LE_TAN/ADMIN đã kiểm ở AppointmentReceptionCommand.
 * <p>
 * Thứ tự khóa: dịch vụ (FOR SHARE) → bệnh nhân → lịch, cùng chiều với đặt lịch (dịch vụ → bệnh nhân). Mọi điều kiện kiểm TRƯỚC lần ghi
 * đầu tiên; sau đó ghi đủ bộ: phiếu PKL{id} (chưa bác sĩ, dịch vụ = dịch vụ của lịch → vào phiếu chung của khoa theo phòng dịch vụ),
 * hóa đơn HDL{id} một dòng phí dịch vụ = giá chốt lúc đặt, đã thu tiền mặt; chỉ định theo đúng cách tạo phiếu tại quầy cho dịch vụ đó
 * ({@link LabOrderService#createLabOrderFromHealthPlan}); lịch HOAN_THANH — hoặc không ghi gì. Gọi lặp trả EXISTING, không ghi.
 */
@Component
@RequiredArgsConstructor
public class SpecialtyReceptionCommand {
    static final String RECORD_CODE_PREFIX = "PKL";
    static final String INVOICE_CODE_PREFIX = "HDL";

    private final SpecialtyServices specialties;
    private final AppointmentRepository appointmentRepository;
    private final PatientRepository patientRepository;
    private final MedicalRecordRepository medicalRecordRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceDetailRepository invoiceDetailRepository;
    private final LabOrderService labOrderService;
    private final Clock clock;

    /**
     * Lịch theo dịch vụ khám chuyên khoa: dịch vụ hiện là dịch vụ khám chuyên khoa (không xét đang bán: lịch đã đặt vẫn tiếp nhận được khi
     * admin tắt bán), HOẶC lịch đã được tiếp nhận theo đường này (đọc lại kết quả kể cả khi dịch vụ đã được chuyển thành gói).
     */
    public boolean isSpecialtyAppointment(Integer appointmentId, Integer serviceId) {
        return specialties.isSpecialty(serviceId) || specialties.receivedAsSpecialty(appointmentId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse receive(User actor, Integer appointmentId, Integer patientId, Integer serviceId, ReceptionRequest request) {
        SpecialtyServices.Row serviceRow = specialties.lockShared(serviceId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        // dịch vụ không còn là dịch vụ khám chuyên khoa (đã chuyển thành gói): chỉ được trả lại kết quả đã tiếp nhận, không tạo mới
        boolean historyOnly = !serviceRow.isSpecialty();
        patientRepository.lockById(patientId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        Appointment appointment = appointmentRepository.lockById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (appointment.getDoctor() != null || appointment.getHealthPlan() == null
                || !Objects.equals(appointment.getHealthPlan().getId(), serviceId) || appointment.getPatient() == null
                || !Objects.equals(appointment.getPatient().getId(), patientId)) {
            throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        }

        MedicalRecord existing = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        ReceptionResponse.State state = state(appointment, existing);
        switch (state) {
            case RECEIVED -> {
                return AppointmentReceptionCommand.response(appointment, existing, state, ReceptionResponse.Outcome.EXISTING);
            }
            case INCONSISTENT -> throw new AppException(ErrorCode.RECEPTION_INCONSISTENT);
            case UNRECONCILED -> throw new AppException(ErrorCode.RECEPTION_UNRECONCILED);
            case NOT_APPLICABLE -> throw new AppException(ErrorCode.RECEPTION_STATUS_INVALID);
            case NOT_RECEIVED -> {
                if (historyOnly) {
                    throw new AppException(ErrorCode.RECEPTION_SERVICE_UNSUPPORTED);
                }
            }
        }

        if (!LocalDate.now(clock).equals(appointment.getDate())) {
            throw new AppException(ErrorCode.RECEPTION_NOT_TODAY);
        }
        BigDecimal amount = appointment.getTotalAmount();
        if (amount == null || amount.signum() < 0) {
            throw new AppException(ErrorCode.RECEPTION_AMOUNT_INVALID);
        }
        boolean collect = amount.signum() > 0;
        if (collect && (request == null || !Boolean.TRUE.equals(request.getPaymentCollected()))) {
            throw new AppException(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED);
        }
        HealthPlan service = appointment.getHealthPlan();

        MedicalRecord record = new MedicalRecord();
        record.setCode(RECORD_CODE_PREFIX + appointment.getId());
        record.setPatient(appointment.getPatient());
        record.setDoctor(null);
        record.setHealthPlan(service);
        record.setAppointment(appointment);
        record.setSymptoms(request != null && request.getSymptoms() != null && !request.getSymptoms().isBlank()
                ? request.getSymptoms() : appointment.getSymptoms());
        record.setFee(amount);
        record.setTotal(amount);
        medicalRecordRepository.save(record);

        Invoice invoice = new Invoice();
        invoice.setMedicalRecord(record);
        invoice.setPatient(appointment.getPatient());
        invoice.setCode(INVOICE_CODE_PREFIX + appointment.getId());
        invoice.setTotalAmount(amount);
        invoice.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        invoice.setStatus(Invoice.PaymentStatus.DA_THANH_TOAN);
        invoice.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        invoice.setCashier(collect ? actor : null);
        invoiceRepository.save(invoice);

        InvoiceDetail line = new InvoiceDetail();
        line.setInvoice(invoice);
        line.setHealthPlan(service);
        line.setDescription(service.getName());
        line.setFee(amount);
        line.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        line.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        line.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        invoice.getInvoiceDetails().add(line);
        invoiceDetailRepository.save(line);
        record.setInvoice(invoice);

        // chỉ định giống phiếu tạo tại quầy cho cùng dịch vụ: XET_NGHIEM (xét nghiệm lẻ đặt trực tuyến, 14/11/2026) và CHUYEN_KHOA có
        // chỉ định của chính dịch vụ, gửi tới phòng của dịch vụ; chỉ định chỉ là dòng công việc, KHÔNG thêm dòng phí (phí đã nằm ở dòng
        // hóa đơn duy nhất ở trên). DICH_VU không thành phần thì quầy không tạo chỉ định nào nên ở đây cũng không gọi.
        if (service.getType() == HealthPlan.ServiceType.XET_NGHIEM || service.getType() == HealthPlan.ServiceType.CHUYEN_KHOA) {
            labOrderService.createLabOrderFromHealthPlan(record, service.getId());
        }

        appointment.setStatus(Appointment.AppointmentStatus.HOAN_THANH);
        appointmentRepository.save(appointment);
        return AppointmentReceptionCommand.response(appointment, record, ReceptionResponse.State.RECEIVED, ReceptionResponse.Outcome.CREATED);
    }

    /** Đường đọc khôi phục (không khóa, không ghi). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse find(Integer appointmentId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        MedicalRecord record = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        return AppointmentReceptionCommand.response(appointment, record, state(appointment, record), null);
    }

    static ReceptionResponse.State state(Appointment appointment, MedicalRecord record) {
        Appointment.AppointmentStatus status = appointment.getStatus();
        if (record != null) {
            return status == Appointment.AppointmentStatus.HOAN_THANH && consistent(appointment, record)
                    ? ReceptionResponse.State.RECEIVED : ReceptionResponse.State.INCONSISTENT;
        }
        if (status == Appointment.AppointmentStatus.DA_XAC_NHAN) {
            return ReceptionResponse.State.NOT_RECEIVED;
        }
        if (status == Appointment.AppointmentStatus.HOAN_THANH) {
            return ReceptionResponse.State.UNRECONCILED;
        }
        return ReceptionResponse.State.NOT_APPLICABLE;
    }

    /**
     * Bất biến khoản ban đầu: liên kết phiếu–lịch–hóa đơn–bệnh nhân đúng; phí phiếu = S; đúng MỘT dòng phí của dịch vụ = S đã thu
     * (S = 0: đã thu 0, không phương thức); tổng ≥ S, đã thu ≥ khoản ban đầu và ≤ tổng. Dịch vụ phát sinh sau đó không làm mâu thuẫn.
     */
    static boolean consistent(Appointment appointment, MedicalRecord record) {
        Invoice invoice = record.getInvoice();
        Integer patientId = appointment.getPatient() == null ? null : appointment.getPatient().getId();
        Integer serviceId = appointment.getHealthPlan() == null ? null : appointment.getHealthPlan().getId();
        if (invoice == null || patientId == null || serviceId == null) {
            return false;
        }
        // dịch vụ trên phiếu phải đúng dịch vụ của lịch
        if (record.getHealthPlan() == null || !Objects.equals(record.getHealthPlan().getId(), serviceId)) {
            return false;
        }
        if (record.getAppointment() == null || !Objects.equals(record.getAppointment().getId(), appointment.getId())
                || (invoice.getMedicalRecord() != null && !Objects.equals(invoice.getMedicalRecord().getId(), record.getId()))
                || record.getPatient() == null || !Objects.equals(record.getPatient().getId(), patientId)
                || invoice.getPatient() == null || !Objects.equals(invoice.getPatient().getId(), patientId)) {
            return false;
        }
        BigDecimal amount = appointment.getTotalAmount();
        if (amount == null || amount.signum() < 0 || !same(record.getFee(), amount)) {
            return false;
        }
        List<InvoiceDetail> lines = invoice.getInvoiceDetails() == null ? List.of() : invoice.getInvoiceDetails().stream()
                .filter(d -> d != null && d.getHealthPlan() != null && Objects.equals(d.getHealthPlan().getId(), serviceId)).toList();
        if (lines.size() != 1) {
            return false;
        }
        InvoiceDetail line = lines.get(0);
        if (!same(line.getFee(), amount) || line.getStatus() != InvoiceDetail.Status.DA_THANH_TOAN) {
            return false;
        }
        boolean collected = amount.signum() > 0;
        // khoản ban đầu thu TIỀN MẶT tại quầy (S > 0); S = 0 không có phương thức
        if (collected ? !same(line.getPaidAmount(), amount) || line.getPaymentMethod() != Invoice.PaymentMethod.TIEN_MAT || invoice.getCashier() == null
                : !same(line.getPaidAmount(), BigDecimal.ZERO) || line.getPaymentMethod() != null) {
            return false;
        }
        BigDecimal total = invoice.getTotalAmount();
        BigDecimal paid = invoice.getPaidAmount();
        return total != null && paid != null && total.compareTo(amount) >= 0 && paid.compareTo(line.getPaidAmount()) >= 0
                && paid.compareTo(total) <= 0;
    }

    private static boolean same(BigDecimal value, BigDecimal expected) {
        return value != null && value.compareTo(expected) == 0;
    }
}
