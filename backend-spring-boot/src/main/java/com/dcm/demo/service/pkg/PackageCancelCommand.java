package com.dcm.demo.service.pkg;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.BookingPatientAccess;
import com.dcm.demo.service.booking.BookingTransactions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Hủy lịch gói trước tiếp nhận (hợp đồng D8-PKG mục 8). Một giao dịch BookingTransactions; thứ tự khóa:
 * nguồn lực của các dòng giữ (FOR UPDATE, id tăng dần) → suất → bệnh nhân → lịch. Đổi trạng thái HUY và xóa toàn bộ giữ
 * chỗ trong cùng giao dịch, nên chỗ chỉ được trả khi hủy thắng (đồng thời với tiếp nhận: một bên thắng).
 */
@Service
@RequiredArgsConstructor
public class PackageCancelCommand {
    /** Hạn hủy của bệnh nhân: trước giờ hẹn tối thiểu 2 giờ (M2). */
    static final long PATIENT_CANCEL_LEAD_HOURS = 2;

    public enum Outcome { CANCELLED, EXISTING }

    public record Result(Integer appointmentId, Appointment.AppointmentStatus status, Outcome outcome) {
    }

    private final BookingActorResolver actorResolver;
    private final BookingPatientAccess patientAccess;
    private final PackageStore store;
    private final AppointmentRepository appointmentRepository;
    private final PatientRepository patientRepository;
    private final MedicalRecordRepository medicalRecordRepository;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    /** Khám chuyên khoa đặt theo dịch vụ cũng hủy qua đường này (không suất, không giữ chỗ). Tùy chọn. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.booking.SpecialtyServices specialties;

    public Result cancel(Integer appointmentId, String reason) {
        return BookingTransactions.run(transactionManager, "package-cancel", () -> cancelInTransaction(appointmentId, reason));
    }

    private boolean isSpecialtyAppointment(Integer appointmentId) {
        if (specialties == null) {
            return false;
        }
        java.util.List<Object[]> rows = appointmentRepository.findRoutingById(appointmentId);
        if (rows == null || rows.isEmpty() || rows.get(0) == null) {
            return false;
        }
        Object[] row = rows.get(0);
        Integer doctorId = row[0] instanceof Number n ? n.intValue() : null;
        Integer serviceId = row[1] instanceof Number n ? n.intValue() : null;
        // dịch vụ hiện là dịch vụ khám chuyên khoa, hoặc căn cứ lịch sử: đã tiếp nhận theo đường này (trả APPT_409_CANCEL_AFTER_RECEPTION) hoặc
        // đã hủy bằng lệnh này (hủy lặp trả EXISTING) — kể cả khi dịch vụ đã được chuyển thành gói sau đó
        return doctorId == null && (specialties.isSpecialty(serviceId) || specialties.receivedAsSpecialty(appointmentId)
                || specialties.cancelledAsService(appointmentId));
    }

    private Result cancelInTransaction(Integer appointmentId, String reason) {
        User actor = actorResolver.requireActor();
        if (appointmentId == null || appointmentId <= 0) {
            throw new AppException(ErrorCode.APPOINTMENT_STATUS_REQUEST_INVALID);
        }
        boolean staff = actor.getRole() == User.Role.LE_TAN || actor.getRole() == User.Role.ADMIN;
        if (!staff && actor.getRole() != User.Role.BENH_NHAN) {
            throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        PackageStore.AppointmentRouting routing = store.appointmentRouting(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (routing.patientId() == null) {
            throw new AppException(ErrorCode.PACKAGE_CANCEL_NOT_ALLOWED);
        }
        Integer patientId = routing.patientId();
        if (!staff) {
            // bệnh nhân chỉ trên hồ sơ có liên kết đã xác thực (403 như đặt lịch)
            patientAccess.authorize(actor, patientId);
        }
        if (routing.versionId() == null && !isSpecialtyAppointment(appointmentId)) {
            // lịch theo bác sĩ/dịch vụ khác (không phải gói, không phải khám chuyên khoa) không đi đường hủy này
            throw new AppException(ErrorCode.PACKAGE_CANCEL_NOT_ALLOWED);
        }
        String trimmed = reason == null ? null : reason.trim();
        if (staff && (trimmed == null || trimmed.isEmpty())) {
            throw new AppException(ErrorCode.PACKAGE_CANCEL_REASON_REQUIRED);
        }

        Set<Integer> resourceIds = new TreeSet<>();
        store.holdsOf(appointmentId).forEach(h -> resourceIds.add(h.resourceId()));
        store.lockResources(resourceIds, true);
        if (routing.slotId() != null) {
            store.lockSlotById(routing.slotId());
        }
        patientRepository.lockById(patientId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        Appointment appointment = appointmentRepository.lockById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (appointment.getPatient() == null || !Objects.equals(appointment.getPatient().getId(), patientId)
                || !Objects.equals(store.packageInfoOfAppointment(appointmentId).map(PackageStore.AppointmentPackageInfo::slotId).orElse(null), routing.slotId())) {
            throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        }

        // quyết định dưới khóa lịch
        if (appointment.getStatus() == Appointment.AppointmentStatus.HUY) {
            return new Result(appointmentId, appointment.getStatus(), Outcome.EXISTING);
        }
        if (appointment.getStatus() == Appointment.AppointmentStatus.HOAN_THANH
                || medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).isPresent()) {
            throw new AppException(ErrorCode.PACKAGE_CANCEL_AFTER_RECEPTION);
        }
        if (appointment.getStatus() != Appointment.AppointmentStatus.DA_XAC_NHAN) {
            throw new AppException(ErrorCode.PACKAGE_CANCEL_NOT_ALLOWED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!staff && now.plusHours(PATIENT_CANCEL_LEAD_HOURS).isAfter(appointment.getDate().atTime(appointment.getTime()))) {
            throw new AppException(ErrorCode.PACKAGE_CANCEL_NOT_ALLOWED);
        }

        appointment.setStatus(Appointment.AppointmentStatus.HUY);
        appointmentRepository.saveAndFlush(appointment);
        store.markAppointmentCancelled(appointmentId, trimmed == null || trimmed.isEmpty() ? null : trimmed, actor.getId(), now);
        store.deleteHolds(appointmentId);
        return new Result(appointmentId, appointment.getStatus(), Outcome.CANCELLED);
    }
}
