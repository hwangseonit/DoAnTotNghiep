package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.interfaces.HealthPlanService;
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
 * Tiếp nhận lịch hẹn theo bác sĩ (D8-R1). Chạy trong ranh giới {@link BookingTransactions} do
 * {@link AppointmentReceptionService} mở; tự nó không mở transaction (MANDATORY).
 * <p>
 * Thứ tự: quyền (ADMIN/LE_TAN đang hoạt động) → định tuyến từ hệ thống → khóa bác sĩ → bệnh nhân → lịch (cùng chiều
 * với đặt lịch và lệnh trạng thái) → đọc lại lịch và phiếu liên kết dưới khóa → kiểm trạng thái/ngày/bác sĩ/giá/xác
 * nhận thu → ghi phiếu (liên kết lịch), hóa đơn + dòng phí KB001 theo snapshot S, chỉ định KB001, và chuyển lịch sang
 * HOAN_THANH (= đã tiếp nhận) — tất cả trong cùng một transaction; lỗi ở bất kỳ bước nào rollback toàn bộ.
 * <p>
 * Bệnh nhân, bác sĩ, giá và người thu không lấy từ client. Gửi lặp sau khi đã tiếp nhận trả lại kết quả đã lưu (không
 * ghi, không đổi theo payload mới, không áp quy tắc đúng ngày). Dữ liệu mâu thuẫn trả lỗi đối soát, không tự sửa.
 * Nhánh dịch vụ chưa triển khai: từ chối trước khi khóa/ghi.
 */
@Component
@RequiredArgsConstructor
public class AppointmentReceptionCommand {
    /** Mã phiếu/hóa đơn suy từ ID lịch: duy nhất vì mỗi lịch tối đa một phiếu; khác dạng "PK"/"HD" + giây của E4/QR. */
    static final String RECORD_CODE_PREFIX = "PKL";
    static final String INVOICE_CODE_PREFIX = "HDL";
    static final String EXAM_FEE_DESCRIPTION = "Phí khám bệnh";
    static final String LABEL_COLLECTED = "Đã thu";
    static final String LABEL_TO_COLLECT = "Cần thu trước khi tiếp nhận";
    static final String LABEL_NO_CHARGE = "Không cần thu";

    private final BookingActorResolver actorResolver;
    private final AppointmentRepository appointmentRepository;
    private final DoctorRepository doctorRepository;
    private final PatientRepository patientRepository;
    private final MedicalRecordRepository medicalRecordRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceDetailRepository invoiceDetailRepository;
    private final HealthPlanService healthPlanService;
    private final LabOrderService labOrderService;
    private final Clock clock;
    private final com.dcm.demo.service.pkg.PackageReceptionCommand packageReception;
    /** Tiếp nhận lịch khám chuyên khoa (tùy chọn để ctor cũ không đổi; không có bean → dịch vụ vẫn RCP_409_SERVICE_UNSUPPORTED). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SpecialtyReceptionCommand specialtyReception;
    /** D8-PKG-REVIEW3: gắn quyền từng bước của người thao tác vào phản hồi tiếp nhận/đọc lại của phiếu gói (tùy chọn). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.pkg.PackageStepAccess stepAccess;

    private ReceptionResponse withStepPermissions(ReceptionResponse response, User actor) {
        if (stepAccess != null) {
            stepAccess.decorate(response, actor);
        }
        return response;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse receive(Integer appointmentId, ReceptionRequest request) {
        User actor = requireStaff();
        requireId(appointmentId);

        AppointmentStatusCommand.Routing routing = routing(appointmentId);
        if (routing.doctorId() == null && routing.serviceId() != null) {
            // D8-PKG: lịch gói (có phiên bản đã chốt) đi nhánh gói; dịch vụ khác vẫn chưa hỗ trợ
            if (packageReception.isPackageAppointment(appointmentId)) {
                return withStepPermissions(packageReception.receive(actor, appointmentId, routing.patientId(), routing.serviceId(), request), actor);
            }
            // gói đặt như dịch vụ thường (phiên bản đã chốt, không suất): một phiếu, một hóa đơn theo giá gói
            if (packageReception.isSimplePackageAppointment(appointmentId)) {
                return withStepPermissions(packageReception.receiveSimple(actor, appointmentId, routing.patientId(), routing.serviceId(), request), actor);
            }
            // khám chuyên khoa đặt theo dịch vụ: một phiếu, một hóa đơn theo giá chốt
            if (specialtyReception != null && specialtyReception.isSpecialtyAppointment(appointmentId, routing.serviceId())) {
                return specialtyReception.receive(actor, appointmentId, routing.patientId(), routing.serviceId(), request);
            }
            throw new AppException(ErrorCode.RECEPTION_SERVICE_UNSUPPORTED);
        }
        if (routing.doctorId() == null || routing.serviceId() != null || routing.patientId() == null) {
            throw new AppException(ErrorCode.RECEPTION_TARGET_INVALID);
        }
        // Khóa theo thứ tự cố định; tài nguyên không còn tồn tại nghĩa là định tuyến đã đổi
        doctorRepository.lockById(routing.doctorId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        patientRepository.lockById(routing.patientId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        Appointment appointment = appointmentRepository.lockById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (!routing.matches(appointment)) {
            throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        }

        // Đọc lại dưới khóa lịch: lần tiếp nhận trước (nếu có) đã commit trước khi ta lấy được khóa
        MedicalRecord existing = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        switch (state(appointment, existing)) {
            case RECEIVED -> {
                return response(appointment, existing, ReceptionResponse.State.RECEIVED, ReceptionResponse.Outcome.EXISTING);
            }
            case INCONSISTENT -> throw new AppException(ErrorCode.RECEPTION_INCONSISTENT);
            case UNRECONCILED -> throw new AppException(ErrorCode.RECEPTION_UNRECONCILED);
            case NOT_APPLICABLE -> throw new AppException(ErrorCode.RECEPTION_STATUS_INVALID);
            case NOT_RECEIVED -> {
                // tiếp tục tiếp nhận mới
            }
        }

        if (!LocalDate.now(clock).equals(appointment.getDate())) {
            throw new AppException(ErrorCode.RECEPTION_NOT_TODAY);
        }
        Doctor doctor = appointment.getDoctor();
        if (!Boolean.TRUE.equals(doctor.getStatus())) {
            throw new AppException(ErrorCode.RECEPTION_DOCTOR_INACTIVE);
        }
        BigDecimal amount = appointment.getTotalAmount();
        if (amount == null || amount.signum() < 0) {
            throw new AppException(ErrorCode.RECEPTION_AMOUNT_INVALID);
        }
        boolean collect = amount.signum() > 0;
        if (collect && (request == null || !Boolean.TRUE.equals(request.getPaymentCollected()))) {
            throw new AppException(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED);
        }
        HealthPlan examFee = healthPlanService.getExamFeePlan(); // KB001 theo mã; lỗi cấu hình dừng trước lần ghi đầu tiên

        MedicalRecord record = new MedicalRecord();
        record.setCode(RECORD_CODE_PREFIX + appointment.getId());
        record.setPatient(appointment.getPatient());
        record.setDoctor(doctor);
        record.setHealthPlan(examFee);
        record.setAppointment(appointment);
        record.setSymptoms(request != null && request.getSymptoms() != null && !request.getSymptoms().isBlank()
                ? request.getSymptoms() : appointment.getSymptoms());
        // snapshot S: phí khám và tổng chi phí ban đầu của phiếu (tổng = S, không phải phí + S)
        record.setFee(amount);
        record.setTotal(amount);
        medicalRecordRepository.save(record);

        Invoice invoice = new Invoice();
        invoice.setMedicalRecord(record);
        invoice.setPatient(appointment.getPatient());
        invoice.setCode(INVOICE_CODE_PREFIX + appointment.getId());
        invoice.setTotalAmount(amount);
        invoice.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        invoice.setStatus(Invoice.PaymentStatus.DA_THANH_TOAN); // không còn khoản phải thu ban đầu
        invoice.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        invoice.setCashier(collect ? actor : null);
        invoice.setNote(collect ? null : LABEL_NO_CHARGE);
        invoiceRepository.save(invoice);

        InvoiceDetail detail = new InvoiceDetail();
        detail.setInvoice(invoice);
        detail.setHealthPlan(examFee);
        detail.setDescription(EXAM_FEE_DESCRIPTION);
        detail.setFee(amount);
        detail.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        detail.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        detail.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        invoice.getInvoiceDetails().add(detail);
        invoiceDetailRepository.save(detail);
        record.setInvoice(invoice);

        // Chỉ định KB001 của nhánh bác sĩ (phiếu chi tiết cần dòng này); cùng transaction, giá = phí của phiếu = S
        labOrderService.createLabOrderFromHealthPlan(record, null);

        appointment.setStatus(Appointment.AppointmentStatus.HOAN_THANH);
        appointmentRepository.save(appointment);
        return response(appointment, record, ReceptionResponse.State.RECEIVED, ReceptionResponse.Outcome.CREATED);
    }

    /** Đường đọc khôi phục kết quả theo lịch (ADMIN/LE_TAN); không khóa, không ghi. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse find(Integer appointmentId) {
        User viewer = requireStaff();
        requireId(appointmentId);
        if (packageReception.isPackageAppointment(appointmentId)) {
            return withStepPermissions(supported(packageReception.find(appointmentId)), viewer);
        }
        if (packageReception.isSimplePackageAppointment(appointmentId)) {
            return withStepPermissions(supported(packageReception.findSimple(appointmentId)), viewer);
        }
        if (specialtyReception != null) {
            AppointmentStatusCommand.Routing found = routing(appointmentId);
            if (found.doctorId() == null && specialtyReception.isSpecialtyAppointment(appointmentId, found.serviceId())) {
                return supported(specialtyReception.find(appointmentId));
            }
        }
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        MedicalRecord record = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        return response(appointment, record, state(appointment, record), null);
    }

    /** Đánh dấu lịch theo dịch vụ tiếp nhận được (gói khám, khám theo dịch vụ chuyên khoa) để giao diện không tự chặn. */
    private static ReceptionResponse supported(ReceptionResponse response) {
        response.setServiceReceptionSupported(Boolean.TRUE);
        return response;
    }

    private User requireStaff() {
        User actor = actorResolver.requireActor();
        if (actor.getRole() != User.Role.LE_TAN && actor.getRole() != User.Role.ADMIN) {
            throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        return actor;
    }

    private static void requireId(Integer appointmentId) {
        if (appointmentId == null || appointmentId <= 0) {
            throw new AppException(ErrorCode.RECEPTION_REQUEST_INVALID);
        }
    }

    private AppointmentStatusCommand.Routing routing(Integer appointmentId) {
        List<Object[]> rows = appointmentRepository.findRoutingById(appointmentId);
        if (rows == null || rows.isEmpty() || rows.get(0) == null) {
            throw new AppException(ErrorCode.APPOINTMENT_NOT_FOUND);
        }
        Object[] row = rows.get(0);
        return new AppointmentStatusCommand.Routing(asInteger(row[0]), asInteger(row[1]), asInteger(row[2]));
    }

    private static Integer asInteger(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    /** Bằng chứng tiếp nhận là phiếu liên kết hợp lệ, không phải riêng trạng thái lịch. */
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
     * Bất biến của khoản phí tiếp nhận ban đầu (nhánh bác sĩ). Đúng khi TẤT CẢ:
     * <ul>
     *   <li>liên kết: phiếu trỏ đúng lịch; hóa đơn thuộc đúng phiếu; bệnh nhân của phiếu và của hóa đơn = bệnh nhân lịch;
     *       bác sĩ của phiếu = bác sĩ lịch;</li>
     *   <li>S trên lịch hợp lệ (≥ 0) và phí ban đầu của phiếu = S;</li>
     *   <li>đúng MỘT dòng KB001 (khoản ban đầu), phí = S, trạng thái DA_THANH_TOAN; S &gt; 0: đã thu = S, có phương thức,
     *       hóa đơn có người thu; S = 0: đã thu = 0, không có phương thức;</li>
     *   <li>tổng hợp hóa đơn không mâu thuẫn: tổng ≥ S, đã thu ≥ số đã thu của dòng ban đầu, đã thu ≤ tổng.</li>
     * </ul>
     * Không đòi tổng phiếu/hóa đơn bằng S hay toàn hóa đơn DA_THANH_TOAN: chỉ định/dòng phí bổ sung (chưa thu hoặc
     * đã thu) sau tiếp nhận là diễn biến hợp lệ. Nhánh dịch vụ chưa có tiếp nhận ở D8-R1 nên phiếu liên kết là dữ liệu
     * cần đối soát.
     */
    private static boolean consistent(Appointment appointment, MedicalRecord record) {
        Invoice invoice = record.getInvoice();
        Integer patientId = appointment.getPatient() == null ? null : appointment.getPatient().getId();
        if (invoice == null || patientId == null || appointment.getDoctor() == null) {
            return false;
        }
        if (record.getAppointment() == null || !Objects.equals(record.getAppointment().getId(), appointment.getId())
                || (invoice.getMedicalRecord() != null && !Objects.equals(invoice.getMedicalRecord().getId(), record.getId()))) {
            return false;
        }
        if (record.getPatient() == null || !Objects.equals(record.getPatient().getId(), patientId)
                || invoice.getPatient() == null || !Objects.equals(invoice.getPatient().getId(), patientId)
                || record.getDoctor() == null || !Objects.equals(record.getDoctor().getId(), appointment.getDoctor().getId())) {
            return false;
        }
        BigDecimal amount = appointment.getTotalAmount();
        if (amount == null || amount.signum() < 0 || !sameAmount(record.getFee(), amount)) {
            return false;
        }
        List<InvoiceDetail> initial = invoice.getInvoiceDetails() == null ? List.of() : invoice.getInvoiceDetails().stream()
                .filter(d -> d != null && HealthPlan.isExamFee(d.getHealthPlan())).toList();
        if (initial.size() != 1) {
            return false;
        }
        InvoiceDetail line = initial.get(0);
        if (!sameAmount(line.getFee(), amount) || line.getStatus() != InvoiceDetail.Status.DA_THANH_TOAN) {
            return false;
        }
        boolean collected = amount.signum() > 0;
        if (collected ? !sameAmount(line.getPaidAmount(), amount) || line.getPaymentMethod() == null || invoice.getCashier() == null
                : !sameAmount(line.getPaidAmount(), BigDecimal.ZERO) || line.getPaymentMethod() != null) {
            return false;
        }
        BigDecimal total = invoice.getTotalAmount();
        BigDecimal paid = invoice.getPaidAmount();
        return total != null && paid != null && total.compareTo(amount) >= 0
                && paid.compareTo(line.getPaidAmount()) >= 0 && paid.compareTo(total) <= 0;
    }

    private static boolean sameAmount(BigDecimal value, BigDecimal expected) {
        return value != null && value.compareTo(expected) == 0;
    }

    public static ReceptionResponse response(Appointment appointment, MedicalRecord record, ReceptionResponse.State state,
                                              ReceptionResponse.Outcome outcome) {
        ReceptionResponse response = new ReceptionResponse();
        response.setOutcome(outcome);
        response.setState(state);
        response.setAppointmentId(appointment.getId());
        response.setAppointmentStatus(appointment.getStatus());
        response.setAppointmentDate(appointment.getDate());
        if (appointment.getPatient() != null) {
            response.setPatientId(appointment.getPatient().getId());
            response.setPatientName(appointment.getPatient().getFullName());
        }
        if (appointment.getDoctor() != null) {
            response.setDoctorId(appointment.getDoctor().getId());
            response.setDoctorName(appointment.getDoctor().getFullName());
        }
        if (appointment.getHealthPlan() != null) {
            response.setServiceId(appointment.getHealthPlan().getId());
        }
        BigDecimal amount = appointment.getTotalAmount();
        response.setAmount(amount);
        if (amount != null && amount.signum() >= 0) {
            boolean charge = amount.signum() > 0;
            response.setPaymentRequirement(charge ? ReceptionResponse.PaymentRequirement.REQUIRED
                    : ReceptionResponse.PaymentRequirement.NONE);
            // nhãn chỉ cho trạng thái đã xác định; dữ liệu cần đối soát không được gắn "Đã thu"/"Cần thu"
            if (state == ReceptionResponse.State.RECEIVED) {
                response.setPaymentLabel(charge ? LABEL_COLLECTED : LABEL_NO_CHARGE);
            } else if (state == ReceptionResponse.State.NOT_RECEIVED) {
                response.setPaymentLabel(charge ? LABEL_TO_COLLECT : LABEL_NO_CHARGE);
            }
        }
        if (record != null) {
            response.setMedicalRecordId(record.getId());
            response.setMedicalRecordCode(record.getCode());
            response.setMedicalRecordStatus(record.getStatus());
            response.setRecordId(record.getId());
            response.setRecordCode(record.getCode());
            response.setRecordStatus(record.getStatus());
            Invoice invoice = record.getInvoice();
            if (invoice != null) {
                response.setInvoiceId(invoice.getId());
                response.setInvoiceCode(invoice.getCode());
                response.setInvoiceTotal(invoice.getTotalAmount());
                response.setInvoicePaid(invoice.getPaidAmount());
                response.setInvoiceStatus(invoice.getStatus());
                response.setPaymentMethod(invoice.getPaymentMethod());
                response.setCashierId(invoice.getCashier() == null ? null : invoice.getCashier().getId());
            }
        }
        return response;
    }
}
