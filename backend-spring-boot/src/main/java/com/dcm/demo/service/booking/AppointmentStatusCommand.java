package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.PatientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * Lệnh trạng thái lịch hẹn (PUT /api/appointments/confirm, POST /api/receptionists/confirm). Chạy trong transaction
 * đặt lịch của AppointmentServiceImpl (REQUIRES_NEW, READ_COMMITTED, 10 giây); tự nó không mở transaction.
 * <p>
 * Chỉ nhận {id, status}; các trường bệnh nhân/ngày/giờ trong request bị bỏ qua. Quyền và chuyển trạng thái đã duyệt (S1):
 * <ul>
 *   <li>ADMIN, LE_TAN: xác nhận lại đúng trạng thái đang lưu (không ghi). DA_XAC_NHAN → HOAN_THANH bị từ chối bằng
 *       RCP_409_USE_RECEPTION (D8-R1): HOAN_THANH nghĩa là "đã tiếp nhận" và chỉ được đặt bởi lệnh tiếp nhận, cùng
 *       transaction tạo phiếu liên kết + hóa đơn.</li>
 *   <li>BENH_NHAN: chỉ xác nhận lại đúng trạng thái đang lưu, với lịch thuộc hồ sơ có liên kết đã xác thực.</li>
 *   <li>Vai trò khác (kể cả BAC_SI): từ chối. Hủy, không đến, kích hoạt lại và mọi chuyển khác: APPT_409_CHANGE_DISABLED.</li>
 * </ul>
 * <p>
 * Giao thức khóa: định tuyến bằng dữ liệu hệ thống (bác sĩ/dịch vụ/bệnh nhân của lịch), khóa bác sĩ → dịch vụ →
 * bệnh nhân → lịch (cùng chiều với đặt lịch: bác sĩ|dịch vụ → bệnh nhân), rồi đọc lại lịch dưới khóa. Nếu định tuyến
 * đã đổi sau khi khóa lịch thì dừng bằng APPT_409_RETRY, không lấy thêm khóa theo thứ tự ngược.
 */
@Component
@RequiredArgsConstructor
public class AppointmentStatusCommand {
    public enum Outcome { UNCHANGED, CHANGED }

    public record Result(Outcome outcome, Appointment.AppointmentStatus status) {
    }

    /** Tài nguyên của lịch đọc từ hệ thống, dùng để chọn khóa. */
    record Routing(Integer doctorId, Integer serviceId, Integer patientId) {
        boolean matches(Appointment appointment) {
            return Objects.equals(doctorId, appointment.getDoctor() == null ? null : appointment.getDoctor().getId())
                    && Objects.equals(serviceId, appointment.getHealthPlan() == null ? null : appointment.getHealthPlan().getId())
                    && Objects.equals(patientId, appointment.getPatient() == null ? null : appointment.getPatient().getId());
        }
    }

    private final BookingActorResolver actorResolver;
    private final BookingPatientAccess patientAccess;
    private final AppointmentRepository appointmentRepository;
    private final DoctorRepository doctorRepository;
    private final ExaminationServiceRepository serviceRepository;
    private final PatientRepository patientRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public Result apply(AppointmentRequest request) {
        User actor = actorResolver.requireActor();
        if (request == null || request.getId() == null || request.getId() <= 0 || request.getStatus() == null) {
            throw new AppException(ErrorCode.APPOINTMENT_STATUS_REQUEST_INVALID);
        }
        boolean staff = actor.getRole() == User.Role.LE_TAN || actor.getRole() == User.Role.ADMIN;
        boolean patientRole = actor.getRole() == User.Role.BENH_NHAN;
        if (!staff && !patientRole) {
            throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }

        Routing routing = routing(request.getId());
        // Khóa theo thứ tự cố định; tài nguyên không còn tồn tại nghĩa là định tuyến đã đổi
        if (routing.doctorId() != null) {
            doctorRepository.lockById(routing.doctorId())
                    .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        }
        if (routing.serviceId() != null) {
            serviceRepository.lockById(routing.serviceId())
                    .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        }
        if (routing.patientId() != null) {
            patientRepository.lockById(routing.patientId())
                    .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        }
        Appointment appointment = appointmentRepository.lockById(request.getId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (!routing.matches(appointment)) {
            throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        }

        // Quyền và trạng thái đọc lại dưới khóa
        if (patientRole && (appointment.getPatient() == null
                || !patientAccess.hasVerifiedLink(actor, appointment.getPatient().getId()))) {
            throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        Appointment.AppointmentStatus current = appointment.getStatus();
        Appointment.AppointmentStatus requested = request.getStatus();
        if (current != null && current == requested) {
            return new Result(Outcome.UNCHANGED, current); // không ghi, không phát lại sự kiện
        }
        if (!staff) {
            throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        if (current == Appointment.AppointmentStatus.DA_XAC_NHAN && requested == Appointment.AppointmentStatus.HOAN_THANH) {
            // D8-R1: HOAN_THANH = đã tiếp nhận, chỉ đặt cùng transaction tạo phiếu/hóa đơn (AppointmentReceptionCommand)
            throw new AppException(ErrorCode.RECEPTION_REQUIRED);
        }
        throw new AppException(ErrorCode.APPOINTMENT_CHANGE_DISABLED);
    }

    private Routing routing(Integer appointmentId) {
        List<Object[]> rows = appointmentRepository.findRoutingById(appointmentId);
        if (rows == null || rows.isEmpty() || rows.get(0) == null) {
            throw new AppException(ErrorCode.APPOINTMENT_NOT_FOUND);
        }
        Object[] row = rows.get(0);
        return new Routing(asInteger(row[0]), asInteger(row[1]), asInteger(row[2]));
    }

    private static Integer asInteger(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }
}
