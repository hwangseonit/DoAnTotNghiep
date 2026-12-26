package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.dto.response.ServiceAvailabilityResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.service.booking.AppointmentBookedEvent;
import com.dcm.demo.service.booking.ServiceAppointmentBooking;
import com.dcm.demo.service.booking.ServiceSlotPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static com.dcm.demo.service.impl.ExamFeeFixtures.assertAppError;
import static com.dcm.demo.service.impl.ExamFeeFixtures.examFee;
import static com.dcm.demo.service.impl.ExamFeeFixtures.plan;
import static com.dcm.demo.service.impl.ExamFeeFixtures.room;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Nhánh đặt lịch tiếp nhận theo dịch vụ (S1) qua AppointmentServiceImpl thật. Đồng hồ cố định 2026-10-20 09:10
 * (thứ Ba, Asia/Ho_Chi_Minh). Kiểm tra quy tắc, quyền, lỗi trả về, thứ tự khóa và nhất quán GET/POST trên kho giả lập
 * — không chứng minh cạnh tranh hay SQL thật trên MySQL.
 */
class AppointmentServiceBookingTest {
    private DoctorBookingHarness h;
    private HealthPlan pkg;
    private HealthPlan lab;
    private Patient patient;
    private User patientUser;
    private User receptionist;
    private User admin;

    @BeforeEach
    void setUp() {
        pkg = ExamFeeFixtures.ordinaryPackage(1);               // DICH_VU 150000, không phòng, không thành phần
        lab = ExamFeeFixtures.labTest(2, room("Phong XN", "B01")); // XET_NGHIEM 50000
        h = new DoctorBookingHarness(NOW, pkg, lab, examFee(7));
        patient = h.patient(3);
        for (int id = 4; id <= 12; id++) {
            h.patient(id);
        }
        patientUser = h.user(10, User.Role.BENH_NHAN);
        receptionist = h.user(20, User.Role.LE_TAN);
        admin = h.user(30, User.Role.ADMIN);
        h.link(patientUser, patient, true);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static AppointmentRequest request(Integer serviceId, Integer patientId, LocalDate date, String time) {
        AppointmentRequest request = new AppointmentRequest();
        request.setHealthPlanId(serviceId);
        request.setPatientId(patientId);
        request.setDate(date);
        request.setTime(time == null ? null : LocalTime.parse(time));
        return request;
    }

    private void assertNothingWritten() {
        verify(h.appointmentRepository, never()).save(any());
        verify(h.publisher, never()).publishEvent(any(Object.class));
    }

    // ---------------------------------------------------------------- đặt thành công

    @Test
    void patientBooksAPackageForTomorrowWithServerSidePriceAndStatus() {
        actAs(patientUser);
        AppointmentRequest request = request(1, 3, TOMORROW, "07:00");
        request.setSymptoms("dau dau");
        request.setId(99);                                         // client không được quyết định ID
        request.setStatus(Appointment.AppointmentStatus.HUY);       // client không được quyết định trạng thái

        AppointmentResponse response = h.service.createAppointment(request);

        assertThat(h.stored).singleElement().satisfies(a -> {
            assertThat(a.getId()).isNotEqualTo(99);
            assertThat(a.getHealthPlan()).isSameAs(pkg);
            assertThat(a.getDoctor()).isNull();
            assertThat(a.getPatient()).isSameAs(patient);
            assertThat(a.getDate()).isEqualTo(TOMORROW);
            assertThat(a.getTime()).isEqualTo(LocalTime.of(7, 0));
            assertThat(a.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
            assertThat(a.getTotalAmount()).isEqualByComparingTo("150000");
            assertThat(a.getSymptoms()).isEqualTo("dau dau");
            assertThat(a.getEmail()).isEqualTo(patientUser.getEmail());
            assertThat(a.getBookingDate()).isEqualTo(NOW);
        });
        assertThat(response.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
        assertThat(response.getTotalAmount()).isEqualByComparingTo("150000");
        assertThat(response.getHealthPlanResponse().getId()).isEqualTo(1);
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(h.publisher, times(1)).publishEvent(event.capture());
        assertThat(event.getValue()).isInstanceOf(AppointmentBookedEvent.class);
        verify(h.userService, never()).getCurrentUser();
    }

    @Test
    void labTestAndZeroPricedServicesAreBookable() {
        h.plan(plan(9, "MIEN-PHI", HealthPlan.ServiceType.DICH_VU, "0", true, null));
        actAs(receptionist);

        h.service.createAppointment(request(2, 3, TOMORROW, "13:00"));
        h.service.createAppointment(request(9, 4, TOMORROW, "16:00"));

        assertThat(h.stored).extracting(a -> a.getTotalAmount().toPlainString()).containsExactly("50000", "0");
    }

    @Test
    void bookingRunsInTheSharedBookingTransaction() throws NoSuchMethodException {
        actAs(receptionist);

        h.service.createAppointment(request(1, 3, TOMORROW, "08:00"));

        assertThat(h.txManager.definitions).singleElement().satisfies(d -> {
            assertThat(d.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            assertThat(d.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
            assertThat(d.getTimeout()).isEqualTo(AppointmentServiceImpl.BOOKING_TX_TIMEOUT_SECONDS);
        });
        assertThat(h.txManager.log).containsExactly("begin", "commit");
        Transactional tx = ServiceAppointmentBooking.class.getMethod("book", AppointmentRequest.class)
                .getAnnotation(Transactional.class);
        assertThat(tx.propagation()).isEqualTo(Propagation.MANDATORY);
    }

    // ---------------------------------------------------------------- giờ và ngày

    @Test
    void onlyTheSixteenStartsAreAccepted() {
        actAs(receptionist);
        int patientId = 3;
        for (String time : List.of("07:00", "11:00", "13:00", "16:00")) {
            h.service.createAppointment(request(1, patientId++, TOMORROW, time));
        }
        for (String time : List.of("11:30", "16:30", "12:00", "06:30", "17:00", "07:15")) {
            assertAppError(() -> h.service.createAppointment(request(1, 8, TOMORROW, time)),
                    ErrorCode.APPOINTMENT_SERVICE_SLOT_INVALID);
        }
        assertThat(h.stored).hasSize(4);
    }

    @Test
    void dateWindowFollowsTheDoctorBranchRule() {
        actAs(patientUser);
        assertAppError(() -> h.service.createAppointment(request(1, 3, TODAY, "13:00")), ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE);
        assertAppError(() -> h.service.createAppointment(request(1, 3, TODAY.plusDays(9), "07:00")), ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE);
        h.service.createAppointment(request(1, 3, TODAY.plusDays(8), "07:00"));

        actAs(receptionist);
        assertAppError(() -> h.service.createAppointment(request(1, 4, TODAY, "09:00")), ErrorCode.APPOINTMENT_TIME_PASSED);
        h.service.createAppointment(request(1, 4, TODAY, "09:30"));
        assertThat(h.stored).hasSize(2);
    }

    // ---------------------------------------------------------------- quyền và đầu vào

    @Test
    void permissionsFollowTheSharedRule() {
        User unverified = h.user(11, User.Role.BENH_NHAN);
        h.link(unverified, patient, false);
        User stranger = h.user(12, User.Role.BENH_NHAN);
        User doctorUser = h.user(40, User.Role.BAC_SI);
        User disabled = h.user(50, User.Role.LE_TAN);
        disabled.setStatus(false);
        User nullStatus = h.user(51, User.Role.ADMIN);
        nullStatus.setStatus(null);

        anonymous();
        assertAppError(() -> h.service.createAppointment(request(1, 3, TOMORROW, "08:00")), ErrorCode.UNAUTHENTICATED);
        for (User actor : List.of(unverified, stranger, doctorUser, disabled, nullStatus)) {
            actAs(actor);
            assertAppError(() -> h.service.createAppointment(request(1, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        assertNothingWritten();

        actAs(admin);
        h.service.createAppointment(request(1, 3, TOMORROW, "08:00"));
        assertThat(h.stored).singleElement().satisfies(a -> assertThat(a.getEmail()).isEqualTo(admin.getEmail()));
    }

    @Test
    void malformedRequestsAreRejectedBeforeAnyLock() {
        actAs(receptionist);
        List<AppointmentRequest> bad = new ArrayList<>(List.of(
                request(1, null, TOMORROW, "08:00"), request(1, 3, null, "08:00"), request(1, 3, TOMORROW, null),
                request(1, 0, TOMORROW, "08:00"), request(1, -3, TOMORROW, "08:00"),
                request(0, 3, TOMORROW, "08:00"), request(-1, 3, TOMORROW, "08:00")));
        for (AppointmentRequest request : bad) {
            assertAppError(() -> h.service.createAppointment(request), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        }
        AppointmentRequest both = request(1, 3, TOMORROW, "08:00");
        both.setDoctorId(5);
        assertAppError(() -> h.service.createAppointment(both), ErrorCode.APPOINTMENT_TARGET_INVALID);
        assertAppError(() -> h.service.createAppointment(request(null, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_TARGET_INVALID);
        assertAppError(() -> h.service.createAppointment(request(1, 99, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_PATIENT_INVALID);

        verify(h.planRepository, never()).lockById(argThat(id -> id == null || id <= 0));
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- dịch vụ

    @Test
    void serviceRulesAreCheckedOnTheLockedRow() {
        HealthPlan inactive = h.plan(plan(3, "OFF", HealthPlan.ServiceType.DICH_VU, "1", false, null));
        HealthPlan nullStatus = h.plan(plan(4, "NUL", HealthPlan.ServiceType.XET_NGHIEM, "1", null, null));
        h.plan(plan(5, "KHAC", HealthPlan.ServiceType.KHAC, "1", true, null));
        h.plan(plan(6, "CK", HealthPlan.ServiceType.CHUYEN_KHOA, "1", true, null));
        HealthPlan withInactive = h.plan(plan(11, "P11", HealthPlan.ServiceType.DICH_VU, "1", true, null));
        withInactive.getHealthPlanDetails().add(new healthPlanDetail(null, withInactive, lab));
        withInactive.getHealthPlanDetails().add(new healthPlanDetail(null, withInactive, inactive));
        HealthPlan withNullComponent = h.plan(plan(12, "P12", HealthPlan.ServiceType.DICH_VU, "1", true, null));
        withNullComponent.getHealthPlanDetails().add(new healthPlanDetail(null, withNullComponent, nullStatus));
        HealthPlan withKb = h.plan(plan(13, "P13", HealthPlan.ServiceType.DICH_VU, "1", true, null));
        withKb.getHealthPlanDetails().add(new healthPlanDetail(null, withKb, h.plans.get(7)));
        h.plan(plan(14, "NEG", HealthPlan.ServiceType.DICH_VU, "-1", true, null));
        h.plan(plan(15, "NOPRICE", HealthPlan.ServiceType.DICH_VU, null, true, null));
        actAs(receptionist);

        assertAppError(() -> h.service.createAppointment(request(404, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_SERVICE_INVALID);
        for (int id : List.of(3, 4, 5, 6, 11, 12)) {
            assertAppError(() -> h.service.createAppointment(request(id, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
        assertAppError(() -> h.service.createAppointment(request(7, 3, TOMORROW, "08:00")), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertAppError(() -> h.service.createAppointment(request(13, 3, TOMORROW, "08:00")), ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        assertAppError(() -> h.service.createAppointment(request(14, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        assertAppError(() -> h.service.createAppointment(request(15, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        assertNothingWritten();
        verify(h.planRepository, never()).findById(any());
    }

    // ---------------------------------------------------------------- sức chứa

    @Test
    void capacityCountsOccupyingAndLegacyNullButNotCancelledRecords() {
        Patient p4 = h.patients.get(4);
        Patient p5 = h.patients.get(5);
        h.existingService(pkg, p4, TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        h.existingService(pkg, p4, TOMORROW, "08:00", Appointment.AppointmentStatus.HOAN_THANH);
        h.existingService(pkg, p5, TOMORROW, "08:00", Appointment.AppointmentStatus.KHONG_DEN);
        h.existingService(pkg, p5, TOMORROW, "08:00", null);
        h.existingService(pkg, p5, TOMORROW, "08:00", Appointment.AppointmentStatus.HUY);
        h.existingService(pkg, p5, TOMORROW, "08:00", Appointment.AppointmentStatus.HUY);
        h.existingService(lab, p5, TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN); // dịch vụ khác
        h.existingService(pkg, p5, TOMORROW.plusDays(1), "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN); // ngày khác
        actAs(receptionist);
        int before = h.stored.size();

        h.service.createAppointment(request(1, 3, TOMORROW, "08:00"));  // chỗ thứ 5
        assertAppError(() -> h.service.createAppointment(request(1, 6, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_SERVICE_FULL);
        h.service.createAppointment(request(1, 6, TOMORROW, "08:30"));  // giờ khác vẫn còn chỗ
        h.service.createAppointment(request(2, 7, TOMORROW, "08:00"));  // dịch vụ khác vẫn còn chỗ

        assertThat(h.stored).hasSize(before + 3);
    }

    @Test
    void capacityIsConfigurable() {
        DoctorBookingHarness one = new DoctorBookingHarness(NOW, 1, ExamFeeFixtures.ordinaryPackage(1));
        one.patient(3);
        one.patient(4);
        actAs(one.user(20, User.Role.LE_TAN));

        one.service.createAppointment(request(1, 3, TOMORROW, "08:00"));
        assertAppError(() -> one.service.createAppointment(request(1, 4, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_SERVICE_FULL);
        assertThat(one.service.getServiceAvailability(1, TOMORROW).getCapacity()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- trùng bệnh nhân giữa hai nhánh

    @Test
    void patientOverlapIsCheckedAcrossBothBranchesWithThirtyMinuteIntervals() {
        Doctor doctor = h.doctor(5, FEE);
        for (DayOfWeek day : DayOfWeek.values()) {
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
        }
        h.existing(doctor, patient, TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        h.existingService(lab, patient, TOMORROW, "10:00", null);                               // lịch cũ NULL
        h.existingService(lab, patient, TOMORROW, "10:30", Appointment.AppointmentStatus.HUY);  // không chiếm chỗ
        actAs(patientUser);

        // dịch vụ thấy lịch bác sĩ
        assertAppError(() -> h.service.createAppointment(request(1, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_PATIENT_BUSY);
        // dịch vụ thấy lịch dịch vụ cũ trạng thái NULL
        assertAppError(() -> h.service.createAppointment(request(1, 3, TOMORROW, "10:00")), ErrorCode.APPOINTMENT_PATIENT_BUSY);
        // liền kề được phép; HUY không chặn
        h.service.createAppointment(request(1, 3, TOMORROW, "07:30"));
        h.service.createAppointment(request(1, 3, TOMORROW, "10:30"));

        // bác sĩ thấy lịch dịch vụ vừa đặt (07:30) và lịch dịch vụ NULL (10:00)
        AppointmentRequest doctorAt0730 = new AppointmentRequest();
        doctorAt0730.setDoctorId(5);
        doctorAt0730.setPatientId(3);
        doctorAt0730.setDate(TOMORROW);
        doctorAt0730.setTime(LocalTime.of(7, 30));
        assertAppError(() -> h.service.createAppointment(doctorAt0730), ErrorCode.APPOINTMENT_PATIENT_BUSY);
        doctorAt0730.setTime(LocalTime.of(10, 0));
        assertAppError(() -> h.service.createAppointment(doctorAt0730), ErrorCode.APPOINTMENT_PATIENT_BUSY);
        doctorAt0730.setTime(LocalTime.of(9, 0));
        h.service.createAppointment(doctorAt0730);

        assertThat(h.stored).filteredOn(a -> a.getId() >= 1000).hasSize(3);
    }

    @Test
    void legacyNullStatusDoctorAppointmentStillBlocksTheDoctorBranch() {
        Doctor doctor = h.doctor(5, FEE);
        for (DayOfWeek day : DayOfWeek.values()) {
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
        }
        h.existing(doctor, h.patients.get(4), TOMORROW, "08:00", null);
        actAs(receptionist);
        AppointmentRequest doctorRequest = new AppointmentRequest();
        doctorRequest.setDoctorId(5);
        doctorRequest.setPatientId(3);
        doctorRequest.setDate(TOMORROW);
        doctorRequest.setTime(LocalTime.of(8, 0));

        assertAppError(() -> h.service.createAppointment(doctorRequest), ErrorCode.APPOINTMENT_DOCTOR_BUSY);
        assertThat(h.scheduleQuery.getSlotsOfDay(null, 5, TOMORROW, null).getDoctors())
                .singleElement().satisfies(d -> assertThat(d.getAvailableTimes()).doesNotContain(LocalTime.of(8, 0))
                        .contains(LocalTime.of(8, 30)));
    }

    // ---------------------------------------------------------------- khóa

    @Test
    void locksServiceThenPatientBeforeReadingConflictsAndWriting() {
        actAs(receptionist);

        h.service.createAppointment(request(1, 3, TOMORROW, "08:00"));

        InOrder order = inOrder(h.planRepository, h.patientRepository, h.appointmentRepository, h.publisher);
        order.verify(h.planRepository).lockById(1);
        order.verify(h.patientRepository).lockById(3);
        order.verify(h.appointmentRepository).countOccupyingByServiceAndDate(eq(1), eq(TOMORROW), any());
        order.verify(h.appointmentRepository).findOccupyingByPatientAndDate(eq(3), eq(TOMORROW), any());
        order.verify(h.appointmentRepository).save(any());
        order.verify(h.publisher).publishEvent(any(Object.class));
        // Mỗi lần đọc xung đột chỉ xảy ra đúng một lần (sau cả hai khóa): không có lần đọc nào trước khóa làm căn cứ
        verify(h.appointmentRepository, times(1)).countOccupyingByServiceAndDate(any(), any(), any());
        verify(h.appointmentRepository, times(1)).findOccupyingByPatientAndDate(any(), any(), any());
        verify(h.planRepository, never()).findById(any());
        verify(h.patientRepository, never()).findById(any());
        verify(h.doctorRepository, never()).lockById(any());
    }

    @Test
    void lockFailureMapsTo409AndWritesNothing() {
        actAs(receptionist);
        when(h.planRepository.lockById(1)).thenThrow(new PessimisticLockingFailureException("lock wait timeout"));

        assertAppError(() -> h.service.createAppointment(request(1, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_LOCK_CONFLICT);
        assertNothingWritten();
        assertThat(h.txManager.log).containsExactly("begin", "rollback");
    }

    @Test
    void businessRejectionRollsBackWithoutAnEvent() {
        actAs(receptionist);
        for (int id = 4; id <= 8; id++) {
            h.existingService(pkg, h.patients.get(id), TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        }

        assertAppError(() -> h.service.createAppointment(request(1, 3, TOMORROW, "08:00")), ErrorCode.APPOINTMENT_SERVICE_FULL);
        assertNothingWritten();
        assertThat(h.txManager.log).containsExactly("begin", "rollback");
    }

    // ---------------------------------------------------------------- GET availability = cùng policy với POST

    @Test
    void availabilityReportsTheContractFields() {
        ServiceAvailabilityResponse response = h.service.getServiceAvailability(1, TOMORROW);

        assertThat(response.getServiceId()).isEqualTo(1);
        assertThat(response.getDate()).isEqualTo(TOMORROW);
        assertThat(response.getPrice()).isEqualByComparingTo("150000");
        assertThat(response.getSlotMinutes()).isEqualTo(30);
        assertThat(response.getCapacity()).isEqualTo(5);
        assertThat(response.getGroups()).extracting(ServiceAvailabilityResponse.ShiftGroup::getShift).containsExactly("SANG", "CHIEU");
        assertThat(response.getGroups().get(0).getAvailableTimes()).hasSize(9);
        assertThat(response.getGroups().get(1).getAvailableTimes()).hasSize(7);
    }

    @Test
    void availabilityAppliesTheSameServiceRulesAsPost() {
        h.plan(plan(3, "OFF", HealthPlan.ServiceType.DICH_VU, "1", false, null));
        h.plan(plan(14, "NEG", HealthPlan.ServiceType.DICH_VU, "-1", true, null));

        assertAppError(() -> h.service.getServiceAvailability(404, TOMORROW), ErrorCode.APPOINTMENT_SERVICE_INVALID);
        assertAppError(() -> h.service.getServiceAvailability(3, TOMORROW), ErrorCode.APPOINTMENT_SERVICE_INVALID);
        assertAppError(() -> h.service.getServiceAvailability(7, TOMORROW), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertAppError(() -> h.service.getServiceAvailability(14, TOMORROW), ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        assertAppError(() -> h.service.getServiceAvailability(null, TOMORROW), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertAppError(() -> h.service.getServiceAvailability(0, TOMORROW), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        assertAppError(() -> h.service.getServiceAvailability(1, null), ErrorCode.APPOINTMENT_REQUEST_INVALID);
        verify(h.planRepository, never()).lockById(any());
    }

    @Test
    void availabilityDependsOnTheChannelAndNeverLocksOrWrites() {
        anonymous();
        assertThat(allTimes(h.service.getServiceAvailability(1, TODAY))).isEmpty();          // ẩn danh = kênh bệnh nhân
        assertThat(allTimes(h.service.getServiceAvailability(1, TODAY.plusDays(9)))).isEmpty();
        actAs(receptionist);
        assertThat(allTimes(h.service.getServiceAvailability(1, TODAY))).first().isEqualTo(LocalTime.of(9, 30));
        verify(h.planRepository, never()).lockById(any());
        verify(h.patientRepository, never()).lockById(any());
        verify(h.appointmentRepository, never()).save(any());
    }

    @Test
    void everyAdvertisedTimeIsBookableAndEveryOtherGridTimeIsRejectedForTheSameReason() {
        for (int id = 4; id <= 8; id++) {
            h.existingService(pkg, h.patients.get(id), TODAY, "10:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        }
        h.existingService(pkg, h.patients.get(4), TODAY, "14:00", Appointment.AppointmentStatus.HUY);
        actAs(receptionist);

        List<LocalTime> advertised = allTimes(h.service.getServiceAvailability(1, TODAY));
        List<LocalTime> grid = new ArrayList<>();
        ServiceSlotPolicy.SHIFTS.forEach(s -> grid.addAll(s.starts()));

        assertThat(advertised).doesNotContain(LocalTime.of(9, 0), LocalTime.of(10, 0)).contains(LocalTime.of(14, 0));
        int patientId = 100;
        for (LocalTime time : grid) {
            Patient fresh = h.patient(patientId);
            AppointmentRequest request = request(1, fresh.getId(), TODAY, time.toString());
            patientId++;
            if (advertised.contains(time)) {
                h.service.createAppointment(request);
            } else {
                AppException error = rejectionOf(request);
                assertThat(error).as(time.toString()).isNotNull();
                assertThat(error.getErrorCode()).as(time.toString()).isIn(ErrorCode.APPOINTMENT_TIME_PASSED,
                        ErrorCode.APPOINTMENT_SERVICE_FULL);
            }
        }
        assertThat(h.stored).filteredOn(a -> a.getId() >= 1000).hasSize(advertised.size());
    }

    private AppException rejectionOf(AppointmentRequest request) {
        try {
            h.service.createAppointment(request);
            return null;
        } catch (AppException e) {
            return e;
        }
    }

    private static List<LocalTime> allTimes(ServiceAvailabilityResponse response) {
        List<LocalTime> times = new ArrayList<>();
        response.getGroups().forEach(g -> times.addAll(g.getAvailableTimes()));
        return times;
    }

    // ---------------------------------------------------------------- API cũ /invalid-services

    @Test
    void legacyInvalidServicesUsesTheSameCapacityAndOccupyingStatuses() {
        for (int id = 4; id <= 7; id++) {
            h.existingService(pkg, h.patients.get(id), TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        }
        h.existingService(pkg, h.patients.get(8), TOMORROW, "08:00", Appointment.AppointmentStatus.HUY);
        h.existingService(pkg, h.patients.get(8), TOMORROW, "09:00", null);
        for (int id = 4; id <= 7; id++) {
            h.existingService(pkg, h.patients.get(id), TOMORROW, "09:00", Appointment.AppointmentStatus.KHONG_DEN);
        }

        var result = h.service.getInvalidServices(TOMORROW, null, 1);

        assertThat(result.getId()).isEqualTo(1);
        assertThat(result.getInvalidTimes()).containsExactly(LocalTime.of(9, 0)); // 08:00 chỉ có 4 chiếm chỗ + 1 HUY
        verify(h.appointmentRepository).findInvalidHealthPlan(eq(TOMORROW), isNull(), eq(1),
                argThat(s -> s.containsAll(List.of(Appointment.AppointmentStatus.DA_XAC_NHAN,
                        Appointment.AppointmentStatus.HOAN_THANH, Appointment.AppointmentStatus.KHONG_DEN))
                        && !s.contains(Appointment.AppointmentStatus.HUY)), eq(5L));
    }

    @Test
    void doctorBranchIsUnchangedByTheServiceBranch() {
        Doctor doctor = h.doctor(5, FEE);
        for (DayOfWeek day : DayOfWeek.values()) {
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
        }
        actAs(patientUser);
        AppointmentRequest doctorRequest = new AppointmentRequest();
        doctorRequest.setDoctorId(5);
        doctorRequest.setPatientId(3);
        doctorRequest.setDate(TOMORROW);
        doctorRequest.setTime(LocalTime.of(8, 0));

        h.service.createAppointment(doctorRequest);

        assertThat(h.stored).singleElement().satisfies(a -> {
            assertThat(a.getDoctor()).isSameAs(doctor);
            assertThat(a.getHealthPlan()).isNull();
            assertThat(a.getTotalAmount()).isEqualByComparingTo(FEE);
        });
        verify(h.planRepository, never()).lockById(anyInt());
        verify(h.appointmentRepository, never()).countOccupyingByServiceAndDate(any(), any(), any());
    }
}
