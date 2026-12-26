package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.dto.response.DoctorResponse;
import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.dto.response.InvalidService;
import com.dcm.demo.dto.response.ServiceAvailabilityResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.helpers.FilterHelper;
import com.dcm.demo.mapper.AppointmentMapper;
import com.dcm.demo.mapper.PatientMapper;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.service.account.OwnerPhoneService;
import com.dcm.demo.service.booking.AppointmentBookedEvent;
import com.dcm.demo.service.booking.AppointmentStatusCommand;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.BookingPatientAccess;
import com.dcm.demo.service.booking.BookingTransactions;
import com.dcm.demo.service.booking.DoctorAppointmentBooking;
import com.dcm.demo.service.booking.DoctorSlotPolicy;
import com.dcm.demo.service.booking.ServiceAppointmentBooking;
import com.dcm.demo.service.booking.ServiceAvailabilityQuery;
import com.dcm.demo.service.booking.ServiceSlotPolicy;
import com.dcm.demo.service.interfaces.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class AppointmentServiceImpl implements AppointmentService {
    private final AppointmentRepository repository;
    private final AppointmentMapper mapper;
    private final DoctorService doctorService;
    private final PatientService patientService;
    private final EmailService emailService;
    private final PatientMapper patientMapper;
    private final DoctorAppointmentBooking doctorAppointmentBooking;
    private final ServiceAppointmentBooking serviceAppointmentBooking;
    private final ServiceAvailabilityQuery serviceAvailabilityQuery;
    private final ServiceSlotPolicy serviceSlotPolicy;
    private final AppointmentStatusCommand appointmentStatusCommand;
    private final ApplicationEventPublisher eventPublisher;
    private final PlatformTransactionManager transactionManager;
    private final BookingActorResolver actorResolver;
    private final BookingPatientAccess patientAccess;
    private final com.dcm.demo.service.pkg.PackageAppointmentBooking packageAppointmentBooking;

    /**
     * Ranh giới transaction đặt lịch: REQUIRES_NEW + READ_COMMITTED + timeout {@value #BOOKING_TX_TIMEOUT_SECONDS}s,
     * mở bằng TransactionTemplate để (1) không phụ thuộc isolation của transaction bên ngoài và (2) lỗi khóa phát sinh
     * cả khi flush/commit được dịch ở ngoài ranh giới. Timeout áp vào truy vấn JPA (gồm SELECT … FOR UPDATE).
     */
    public static final int BOOKING_TX_TIMEOUT_SECONDS = BookingTransactions.TIMEOUT_SECONDS;

    @Override
    public AppointmentResponse createAppointment(AppointmentRequest request) {
//      dung mot trong hai: bac si hoac dich vu
        if ((request.getDoctorId() == null) == (request.getHealthPlanId() == null)) {
            throw new AppException(ErrorCode.APPOINTMENT_TARGET_INVALID);
        }
        return inBookingTransaction(() -> {
            // D8-PKG: dịch vụ có phiên bản gói hiện hành đi nhánh gói (suất admin mở, giữ chỗ nguồn lực)
            Appointment appointment = request.getDoctorId() != null
                    ? doctorAppointmentBooking.book(request)
                    : packageAppointmentBooking.isOnlinePackage(request.getHealthPlanId())
                    ? packageAppointmentBooking.book(request)
                    : serviceAppointmentBooking.book(request);
//          thong bao chi phat sau commit (AppointmentBookedListener)
            eventPublisher.publishEvent(new AppointmentBookedEvent(appointment.getId(),
                    "Bệnh nhân " + appointment.getPatient().getFullName() + " đã đặt lịch khám "));
            return this.toResponse(appointment);
        });
    }

    /** Chạy trong transaction đặt lịch; lỗi khóa (kể cả lúc flush/commit) được dịch ở NGOÀI ranh giới thành 409. */
    private <T> T inBookingTransaction(java.util.function.Supplier<T> work) {
        return BookingTransactions.run(transactionManager, "appointment-booking", work);
    }

    /**
     * GET /api/appointments/{id}. APPOINTMENT-OWNER-PHONE: kiểm quyền theo hồ sơ của lịch (trước đây mọi tài khoản đã đăng
     * nhập đọc được mọi lịch theo ID, kèm thông tin bệnh nhân). Theo quyền hiện hành của module lịch hẹn:
     * <ul>
     *   <li>Lễ tân/Admin đang hoạt động: mọi lịch; ID không có → 404.</li>
     *   <li>Bệnh nhân: lịch của hồ sơ có liên kết ĐÃ XÁC THỰC với tài khoản (chính chủ hoặc người thân), theo ID hồ sơ và
     *       ID tài khoản, không theo số điện thoại. Không có quyền → 404 giống ID không tồn tại (không lộ lịch có tồn tại).</li>
     *   <li>Bác sĩ và vai trò khác → 403, không đọc lịch (như đặt/đổi trạng thái/tiếp nhận).</li>
     * </ul>
     * Tài khoản chưa đăng nhập/không còn → 401; tài khoản bị khóa → 403 ({@link BookingActorResolver#requireActor()}).
     */
    @Override
    public AppointmentResponse getAppointmentResponse(Integer id) {
        return this.toResponse(readableAppointment(id));
    }

    /**
     * Quy tắc quyền đọc lịch theo ID dùng chung cho {@code GET /{id}} và {@code GET /check-payment/{id}} (cùng một phản hồi cho
     * ID không tồn tại và ID ngoài quyền, nên không dò được ID có thật). Xem {@link #getAppointmentResponse}.
     */
    private Appointment readableAppointment(Integer id) {
        User actor = actorResolver.requireActor();
        boolean staff = actor.getRole() == User.Role.LE_TAN || actor.getRole() == User.Role.ADMIN;
        if (!staff && actor.getRole() != User.Role.BENH_NHAN) {
            throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        if (id == null || id <= 0) {
            throw new AppException(ErrorCode.APPOINTMENT_NOT_FOUND);
        }
        Appointment appointment = repository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (!staff) {
            Integer patientId = appointment.getPatient() == null ? null : appointment.getPatient().getId();
            // CODEX-REVIEW-FIX: kiểm TỒN TẠI liên kết đã xác thực (như MedicalRecordAccess), không đòi đúng một dòng liên kết
            if (!patientAccess.hasAnyVerifiedLink(actor, patientId)) {
                throw new AppException(ErrorCode.APPOINTMENT_NOT_FOUND);
            }
        }
        return appointment;
    }

    @Override
    public List<LocalTime> getTimeBooked(Integer doctorId, LocalDate date, Schedule.Shift shift) {
        LocalTime to, end;
        if (shift == Schedule.Shift.SANG) {
            to = LocalTime.of(6, 0);
            end = LocalTime.of(12, 0);
        } else if (shift == Schedule.Shift.CHIEU) {
            to = LocalTime.of(12, 0);
            end = LocalTime.of(17, 0);
        } else {
            to = LocalTime.of(17, 0);
            end = LocalTime.of(23, 0);
        }

        return repository.findByDoctorIdAndDateAndTimeIsBetweenAndStatusIn(doctorId, date, to, end, List.of(
                Appointment.AppointmentStatus.DA_XAC_NHAN)).stream()
                .map(Appointment::getTime)
                .toList();
    }

    private AppointmentResponse toResponse(Appointment appointment) {
        AppointmentResponse response = mapper.toResponse(appointment);
        response.setPatientResponse(patientMapper.toResponse(appointment.getPatient()));
        if (appointment.getDoctor() != null) {
            Doctor doctor = appointment.getDoctor();
            DoctorResponse doctorResponse = new DoctorResponse();
            doctorResponse.setFullName(doctor.getFullName());
            doctorResponse.setId(doctor.getId());
            doctorResponse.setPosition(doctor.getPosition());
            response.setDoctorResponse(doctorResponse);
        } else {
            HealthPlan healthPlan = appointment.getHealthPlan();
            HealthPlanResponse healthPlanResponse = new HealthPlanResponse();
            healthPlanResponse.setId(healthPlan.getId());
            healthPlanResponse.setName(healthPlan.getName());
            response.setHealthPlanResponse(healthPlanResponse);
        }
        packageAppointmentBooking.info(appointment.getId()).ifPresent(info -> {
            response.setSlotId(info.slotId());
            response.setPackageVersionId(info.versionId());
            response.setLockedPrice(appointment.getTotalAmount());
        });

        return response;
    }

    /**
     * Hàng rào S1: đổi bệnh nhân/ngày/giờ có thể tái chiếm chỗ mà không qua giao thức khóa và kiểm tra của POST,
     * nên tạm từ chối trước mọi thao tác đọc/ghi. Hoàn thiện ở bước quản lý lịch (khóa theo giao thức, đọc lại
     * trạng thái sau khóa, kiểm tra quyền và chuyển trạng thái).
     */
    @Override
    public AppointmentResponse update(AppointmentRequest request) {
        throw new AppException(ErrorCode.APPOINTMENT_CHANGE_DISABLED);
    }

    /**
     * Lệnh trạng thái dùng chung cho PUT /api/appointments/confirm và POST /api/receptionists/confirm
     * ({@link AppointmentStatusCommand}): chỉ xác nhận lại đúng trạng thái đang lưu (không ghi, không phát sự kiện).
     * D8-R1: DA_XAC_NHAN → HOAN_THANH không còn đi qua đây (RCP_409_USE_RECEPTION); hủy, không đến, kích hoạt lại và mọi
     * chuyển khác vẫn bị từ chối. Chạy trong cùng transaction/khóa với đặt lịch; không gửi thông báo hay email.
     */
    @Override
    public String changeStatusAppointment(AppointmentRequest request) {
        AppointmentStatusCommand.Result result = inBookingTransaction(() -> appointmentStatusCommand.apply(request));
        if (result.status() == Appointment.AppointmentStatus.DA_XAC_NHAN) {
            return "Appointment confirmed successfully";
        }
        if (result.status() == Appointment.AppointmentStatus.HOAN_THANH) {
            return "Appointment completed successfully";
        }
        return "Appointment cancelled successfully";
    }

    @Override
    public Appointment findById(Integer id) {
        return repository.findById(id).orElseThrow(() -> new RuntimeException("Appointment not found"));
    }

    @Override
    public Page<AppointmentResponse> findByPhone(String phone, LocalDate date, Appointment.AppointmentStatus status,
            Pageable pageable) {
        Specification<Appointment> spec = FilterHelper.contain(phone, List.of(
                "phone"));
        if (date != null) {
            spec = spec.and(FilterHelper.equal("date", date));
        }
        if (status == null) {
            spec = spec.and(FilterHelper.equal("status", Appointment.AppointmentStatus.DA_XAC_NHAN));
        }
        if (status != null) {
            spec = spec.and(FilterHelper.equal("status", status));
        }
        Page<Appointment> appointments = repository.findAll(spec, pageable);

        return appointments.map((appointment -> {
            AppointmentResponse response = this.toResponse(appointment);
            response.setStatus(appointment.getStatus());
            if (appointment.getDoctor() != null) {
                Doctor doctor = appointment.getDoctor();
                DoctorResponse doctorResponse = new DoctorResponse();
                doctorResponse.setId(doctor.getId());
                doctorResponse.setPosition(doctor.getPosition());
                response.setDoctorResponse(doctorResponse);
            }

            if (appointment.getHealthPlan() != null) {
                HealthPlan healthPlan = appointment.getHealthPlan();
                HealthPlanResponse healthPlanResponse = new HealthPlanResponse();
                healthPlanResponse.setId(healthPlan.getId());
                healthPlanResponse.setName(healthPlan.getName());
                response.setHealthPlanResponse(healthPlanResponse);
            }

            return response;
        }));
    }

    /**
     * Hồ sơ "Bản thân" của tài khoản đang đăng nhập, để liệt kê lịch hẹn của chính họ. CODEX-REVIEW-FIX: dùng quy tắc chung
     * {@link OwnerPhoneService#ownerPatient} (cùng đăng nhập mật khẩu/OTP và /api/patients/me); không có hồ sơ → danh sách rỗng.
     */
    private Patient ownPatientOf(User user) {
        return OwnerPhoneService.ownerPatient(user, patientService::findByPhone);
    }

    @Override
    public Page<AppointmentResponse> findMyAppointment(LocalDate date, Appointment.AppointmentStatus status,
            Pageable pageable) {
        User user = actorResolver.requireActor();
        Patient patient = ownPatientOf(user);
        if (patient == null) {
            return Page.empty(pageable);
        }

        return repository.findMyAppointment(patient.getId(), date, status, pageable).map((appointment -> {
            AppointmentResponse response = this.toResponse(appointment);
            response.setStatus(appointment.getStatus());
            if (appointment.getDoctor() != null) {
                Doctor doctor = appointment.getDoctor();
                DoctorResponse doctorResponse = new DoctorResponse();
                doctorResponse.setId(doctor.getId());
                doctorResponse.setPosition(doctor.getPosition());
                response.setDoctorResponse(doctorResponse);
            }

            if (appointment.getHealthPlan() != null) {
                HealthPlan healthPlan = appointment.getHealthPlan();
                HealthPlanResponse healthPlanResponse = new HealthPlanResponse();
                healthPlanResponse.setId(healthPlan.getId());
                healthPlanResponse.setName(healthPlan.getName());
                response.setHealthPlanResponse(healthPlanResponse);
            }

            return response;
        }));
    }

    @Override
    public List<AppointmentResponse> findAllByDate() {
        return List.of();
    }

    @Override
    public void save(Appointment appointment) {
        repository.save(appointment);
    }

    @Override
    public boolean checkPayment(Integer id) {
        // APPOINTMENT-OWNER-PHONE: cùng quy tắc quyền đọc lịch như GET /{id}; nghiệp vụ trả về giữ nguyên (luôn false)
        Appointment appointment = readableAppointment(id);
        // Invoice invoice = invoiceService.findByCode(appointment.getInvoiceCode());

        return false;
    }

    @Scheduled(cron = "0 0 8 * * *", zone = "Asia/Ho_Chi_Minh")
    public void sendReminderAppointments() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        List<Appointment> appointments = repository.findByDate(tomorrow);

        for (Appointment appointment : appointments) {
            try {
                Patient patient = appointment.getPatient();
                Doctor doctor = appointment.getDoctor();
                emailService.sendTemplate(
                        appointment.getEmail(),
                        "Appointment Reminder",
                        "job",
                        Map.of(
                                "doctorName", doctor != null ? doctor.getFullName() : "N/A",
                                "appointmentDate", appointment.getDate(),
                                "appointmentTime", appointment.getTime(),
                                "patientName", patient.getFullName(),
                                "fee", appointment.getTotalAmount() + " VND"));
            } catch (Exception e) {
                log.error("Failed to send reminder email for appointment ID " + appointment.getId() + ": "
                        + e.getMessage());
            }
        }
    }

    @Override
    @Async
    public void sendEmailAppointmentSuccess(Integer id) {
        Appointment appointment = repository.findById(id)
                .orElseThrow(() -> new RuntimeException("Appointment not found"));
        Doctor doctor = appointment.getDoctor();
        HealthPlan healthPlan = appointment.getHealthPlan();
        Patient patient = appointment.getPatient();
        Map<String, Object> map = new java.util.HashMap<>(
                Map.of("doctorName", doctor != null ? doctor.getFullName() : healthPlan.getName(),
                        "appointmentDate", appointment.getDate(),
                        "appointmentTime", appointment.getTime(),
                        "patientName", patient.getFullName(),
                        "fee", appointment.getTotalAmount() + " VND"));
        if (healthPlan != null) {
            map.put("label", "Dịch vụ khám");
        }
        try {
            emailService.sendTemplate(
                    appointment.getEmail(),
                    "Thông báo đặt lịch thành công",
                    "appointment",
                    map);
            log.info("Send email appointment success to {}", appointment.getEmail());
        } catch (Exception e) {
            System.out.println("Send email error: " + e.getMessage());
        }
    }

    @Override
    public InvalidService getInvalidServices(LocalDate date, LocalTime time, Integer serviceId) {
        // Giu hop dong cu {id, invalidTimes}; dem theo cung tap chiem cho (ke ca NULL) va suc chua voi POST
        List<LocalTime> invalidTimes = repository.findInvalidHealthPlan(date, time, serviceId,
                DoctorSlotPolicy.OCCUPYING, serviceSlotPolicy.capacity());
        InvalidService invalidService = new InvalidService();
        invalidService.setInvalidTimes(invalidTimes);
        invalidService.setId(serviceId);
        return invalidService;
    }

    @Override
    public ServiceAvailabilityResponse getServiceAvailability(Integer serviceId, LocalDate date) {
        return serviceAvailabilityQuery.availability(serviceId, date);
    }
}
