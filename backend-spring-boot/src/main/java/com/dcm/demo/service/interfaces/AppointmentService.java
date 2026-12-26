package com.dcm.demo.service.interfaces;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.dto.response.InvalidService;
import com.dcm.demo.dto.response.ServiceAvailabilityResponse;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Schedule;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public interface AppointmentService {
    AppointmentResponse createAppointment(AppointmentRequest request);

    AppointmentResponse getAppointmentResponse(Integer id);

    List<LocalTime> getTimeBooked(Integer doctorId, LocalDate date, Schedule.Shift shift);

    /** S1: tạm từ chối (APPT_409_CHANGE_DISABLED), không đọc/ghi dữ liệu; hoàn thiện ở bước quản lý lịch. */
    AppointmentResponse update(AppointmentRequest request);

    /**
     * S1: chỉ xác nhận lại đúng trạng thái đang lưu (không ghi) và DA_XAC_NHAN → HOAN_THANH cho ADMIN/LE_TAN;
     * các chuyển khác trả APPT_409_CHANGE_DISABLED.
     */
    String changeStatusAppointment(AppointmentRequest request);

    Appointment findById(Integer id);

    Page<AppointmentResponse> findByPhone(String value, LocalDate date, Appointment.AppointmentStatus status,
            Pageable pageable);

    Page<AppointmentResponse> findMyAppointment(LocalDate date, Appointment.AppointmentStatus status,
            Pageable pageable);

    List<AppointmentResponse> findAllByDate();

    void save(Appointment appointment);

    boolean checkPayment(Integer id);

    void sendEmailAppointmentSuccess(Integer id);

    InvalidService getInvalidServices(LocalDate date, LocalTime time, Integer serviceId);

    ServiceAvailabilityResponse getServiceAvailability(Integer serviceId, LocalDate date);
}
