package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.PatientRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * Nhánh đặt lịch theo bác sĩ. Chạy trong transaction READ_COMMITTED của AppointmentServiceImpl.createAppointment.
 * <p>
 * Giao thức khóa: khóa bản ghi bác sĩ rồi tới bệnh nhân (SELECT … FOR UPDATE, thứ tự cố định), sau đó mới đọc lại
 * lịch làm việc, nghỉ phép và lịch chiếm chỗ từ DB, rồi ghi. READ_COMMITTED để các lần đọc sau khóa thấy dữ liệu đã
 * commit mới nhất. Bảo đảm chỉ đầy đủ khi mọi đường ghi khác (đổi/hủy lịch, sửa lịch làm việc, duyệt nghỉ) cũng
 * tuân thủ cùng giao thức — T2.1 chưa áp dụng cho các đường đó (S1: PUT đổi lịch/đổi trạng thái tạm bị từ chối).
 * Nhánh dịch vụ khóa dịch vụ → bệnh nhân; hai nhánh cùng khóa bệnh nhân sau cùng nên không tạo chu trình khóa.
 */
@Component
@RequiredArgsConstructor
public class DoctorAppointmentBooking {
    private final BookingActorResolver actorResolver;
    private final DoctorSlotPolicy slotPolicy;
    private final BookingPatientAccess patientAccess;
    private final DoctorRepository doctorRepository;
    private final PatientRepository patientRepository;
    private final AppointmentRepository appointmentRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public Appointment book(AppointmentRequest request) {
        User actor = actorResolver.requireActor();
        if (request.getPatientId() == null || request.getDate() == null || request.getTime() == null
                || request.getPatientId() <= 0 || request.getDoctorId() == null || request.getDoctorId() <= 0) {
            throw new AppException(ErrorCode.APPOINTMENT_REQUEST_INVALID);
        }
        patientAccess.authorize(actor, request.getPatientId());

        DoctorSlotPolicy.Channel channel = BookingActorResolver.channelOf(actor);
        LocalDateTime now = slotPolicy.now();
        LocalDate date = request.getDate();
        LocalTime time = request.getTime();
        // Kiểm tra rẻ trước khi khóa (ngày/giờ quá khứ không phụ thuộc dữ liệu)
        rejectIfPresent(slotPolicy.evaluateWindowOnly(channel, now, date, time));

        // Lỗi chờ khóa (timeout/deadlock) được dịch thành APPT_409_LOCK ở ngoài ranh giới transaction
        // (AppointmentServiceImpl.createAppointment) để bao cả lỗi khi flush/commit.
        Doctor doctor = doctorRepository.lockById(request.getDoctorId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_DOCTOR_INVALID));
        Patient patient = patientRepository.lockById(request.getPatientId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_PATIENT_INVALID));
        if (!Boolean.TRUE.equals(doctor.getStatus())) {
            throw new AppException(ErrorCode.APPOINTMENT_DOCTOR_INVALID);
        }
        BigDecimal fee = examinationFee(doctor);

        // Đọc lại sau khóa, trực tiếp từ DB
        DoctorSlotPolicy.DoctorDay day = slotPolicy.loadDoctorDay(doctor.getId(), date);
        List<LocalTime> patientBusy = slotPolicy.loadPatientBusy(patient.getId(), date);
        rejectIfPresent(slotPolicy.evaluate(channel, slotPolicy.now(), date, time, day, patientBusy));

        Appointment appointment = new Appointment();
        appointment.setDoctor(doctor);
        appointment.setPatient(patient);
        appointment.setDate(date);
        appointment.setTime(time);
        appointment.setSymptoms(request.getSymptoms());
        appointment.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
        appointment.setTotalAmount(fee);
        appointment.setBookingDate(now);
        appointment.setEmail(actor.getEmail());
        appointmentRepository.save(appointment);
        return appointment;
    }

    private static BigDecimal examinationFee(Doctor doctor) {
        Degree degree = doctor.getDegree();
        BigDecimal fee = degree == null ? null : degree.getExaminationFee();
        if (fee == null || fee.signum() < 0) {
            throw new AppException(ErrorCode.APPOINTMENT_DOCTOR_FEE_INVALID);
        }
        return fee;
    }

    private static void rejectIfPresent(java.util.Optional<DoctorSlotPolicy.Rejection> rejection) {
        if (rejection.isPresent()) {
            throw new AppException(rejection.get().errorCode());
        }
    }
}
