package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Relationship;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static com.dcm.demo.service.impl.ExamFeeFixtures.assertAppError;
import static com.dcm.demo.service.impl.ExamFeeFixtures.examFee;
import static com.dcm.demo.service.impl.ExamFeeFixtures.ordinaryPackage;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OWNER-PHONE-SYNC (luồng đặt lịch thông thường): sau khi admin đổi số điện thoại chính chủ, bệnh nhân vẫn xem đúng lịch
 * hẹp cũ của hồ sơ "Bản thân" và đặt được lịch mới cho đúng hồ sơ (chính mình và người thân đã xác thực), và không xem/đặt
 * được cho hồ sơ ngoài quyền — kể cả khi hồ sơ đó trùng số điện thoại. Việc chọn hồ sơ đi theo ID và liên kết, không theo số.
 * Dùng AppointmentServiceImpl + BookingPatientAccess THẬT trên repository mock (không DB; không chứng minh SQL/khóa MySQL).
 */
class AppointmentOwnerPhoneChangeTest {
    private static final String OLD_PHONE = "0900000001";
    private static final String NEW_PHONE = "0912345678";

    private DoctorBookingHarness h;
    private User owner;          // tài khoản bệnh nhân, số mới sau khi admin đổi
    private Patient self;        // hồ sơ Bản thân (id 3)
    private Patient relative;    // người thân đã xác thực (id 4)
    private Patient unverified;  // người thân chưa xác thực (id 6)
    private Patient stranger;    // hồ sơ của người khác (id 5), TRÙNG số với chính chủ
    private User receptionist;
    private Doctor doctor;

    @BeforeEach
    void setUp() {
        h = new DoctorBookingHarness(NOW, ordinaryPackage(1), examFee(7));
        doctor = h.doctor(5, FEE);
        for (DayOfWeek day : DayOfWeek.values()) {
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
        }
        self = h.patient(3);
        relative = h.patient(4);
        stranger = h.patient(5);
        unverified = h.patient(6);
        self.setPhone(NEW_PHONE);                 // đã đồng bộ cùng số tài khoản (một giao dịch của OwnerPhoneService)
        relative.setPhone("0933333333");          // số liên hệ riêng của người thân, giữ nguyên
        stranger.setPhone(NEW_PHONE);             // hồ sơ khác trùng số: tra theo số sẽ chọn nhầm
        unverified.setPhone("0944444444");

        owner = h.user(10, User.Role.BENH_NHAN);
        owner.setPhone(NEW_PHONE);
        receptionist = h.user(20, User.Role.LE_TAN);
        h.user(11, User.Role.BENH_NHAN);          // chủ của hồ sơ "stranger"

        owner.setRelationships(new ArrayList<>(List.of(
                link(owner, self, "BAN_THAN", true),
                link(owner, relative, "ME", true),
                link(owner, unverified, "CON", false))));
        h.relationships.addAll(owner.getRelationships());   // BookingPatientAccess đọc liên kết theo (hồ sơ, người dùng)
        actAs(owner);
        when(h.appointmentRepository.findMyAppointment(any(), any(), any(), any())).thenAnswer(inv -> {
            Integer patientId = inv.getArgument(0);
            LocalDate date = inv.getArgument(1);
            Appointment.AppointmentStatus status = inv.getArgument(2);
            Pageable pageable = inv.getArgument(3);
            List<Appointment> rows = h.stored.stream()
                    .filter(a -> a.getPatient() != null && patientId.equals(a.getPatient().getId()))
                    .filter(a -> date == null || date.equals(a.getDate()))
                    .filter(a -> status == null || status == a.getStatus())
                    .toList();
            return new PageImpl<>(rows, pageable, rows.size());
        });
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static Relationship link(User user, Patient patient, String relational, boolean verified) {
        Relationship relationship = new Relationship();
        relationship.setUser(user);
        relationship.setPatient(patient);
        relationship.setRelational(relational);
        relationship.setVerified(verified);
        return relationship;
    }

    private static AppointmentRequest request(int patientId, String time) {
        AppointmentRequest request = new AppointmentRequest();
        request.setDoctorId(5);
        request.setPatientId(patientId);
        request.setDate(TOMORROW);
        request.setTime(LocalTime.parse(time));
        request.setSymptoms("Dau dau");
        return request;
    }

    private List<Integer> myAppointmentIds() {
        Page<?> page = h.service.findMyAppointment(null, null, PageRequest.of(0, 10));
        return page.getContent().stream().map(r -> ((com.dcm.demo.dto.response.AppointmentResponse) r).getId()).toList();
    }

    // ---------------------------------------------------------------- xem lịch hẹn của chính mình

    @Test
    void ownerStillSeesTheOldAppointmentOfTheSelfProfileAfterThePhoneChange() {
        Appointment old = h.existing(doctor, self, TOMORROW.minusDays(5), "08:00", Appointment.AppointmentStatus.HOAN_THANH);
        Appointment strangers = h.existing(doctor, stranger, TOMORROW, "09:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        // đường cũ (tra bệnh nhân theo số) sẽ chọn nhầm hồ sơ trùng số
        when(h.patientService.findByPhone(NEW_PHONE)).thenReturn(stranger);

        assertThat(myAppointmentIds()).containsExactly(old.getId()).doesNotContain(strangers.getId());

        ArgumentCaptor<Integer> patientId = ArgumentCaptor.forClass(Integer.class);
        verify(h.appointmentRepository).findMyAppointment(patientId.capture(), any(), any(), any());
        assertThat(patientId.getValue()).isEqualTo(self.getId());
        verify(h.patientService, never()).findByPhone(anyString());
    }

    @Test
    void historyAndFiltersKeepWorkingForTheSelfProfile() {
        Appointment cancelled = h.existing(doctor, self, TOMORROW, "08:00", Appointment.AppointmentStatus.HUY);
        Appointment confirmed = h.existing(doctor, self, TOMORROW, "08:30", Appointment.AppointmentStatus.DA_XAC_NHAN);

        assertThat(myAppointmentIds()).containsExactlyInAnyOrder(cancelled.getId(), confirmed.getId());
        Page<?> onlyConfirmed = h.service.findMyAppointment(TOMORROW, Appointment.AppointmentStatus.DA_XAC_NHAN, PageRequest.of(0, 10));
        assertThat(onlyConfirmed.getTotalElements()).isEqualTo(1);
    }

    @Test
    void ambiguousOrUnverifiedSelfLinkIs409AndNothingIsListed() {
        // hai liên kết Bản thân
        owner.getRelationships().add(link(owner, stranger, "BAN_THAN", true));
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);

        // một liên kết Bản thân nhưng chưa xác thực
        owner.setRelationships(new ArrayList<>(List.of(link(owner, self, "BAN_THAN", false))));
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);

        // liên kết trỏ sang tài khoản khác
        User someone = h.user(11, User.Role.BENH_NHAN);
        owner.setRelationships(new ArrayList<>(List.of(link(someone, self, "BAN_THAN", true))));
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);

        verify(h.appointmentRepository, never()).findMyAppointment(any(), any(), any(), any());
    }

    @Test
    void legacyAccountWithoutSelfLinkKeepsThePhoneLookupButNeverCrashesOrPicksBlindly() {
        // tài khoản cũ chưa có BAN_THAN: đăng ký cũ tạo liên kết vai_tro NULL, đã xác thực, tới chính hồ sơ của mình
        owner.setRelationships(new ArrayList<>(List.of(link(owner, self, null, true))));
        Appointment own = h.existing(doctor, self, TOMORROW, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        when(h.patientService.findByPhone(NEW_PHONE)).thenReturn(self);
        assertThat(myAppointmentIds()).containsExactly(own.getId());

        // chưa có hồ sơ: danh sách rỗng (trước đây NullPointerException → 500)
        when(h.patientService.findByPhone(NEW_PHONE)).thenReturn(null);
        assertThat(myAppointmentIds()).isEmpty();

        // nhiều hồ sơ trùng số: 409 thay vì 500 hoặc chọn bừa
        when(h.patientService.findByPhone(NEW_PHONE)).thenThrow(new IncorrectResultSizeDataAccessException(1, 2));
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);

        owner.setPhone(null);                               // tài khoản chưa có số
        assertThat(myAppointmentIds()).isEmpty();
    }

    @Test
    void legacyAccountWhosePhoneMatchesOnlySomeoneElsesProfileSeesNothingAndGets409() {
        // tài khoản cũ chưa có BAN_THAN; số tài khoản khớp DUY NHẤT một hồ sơ, nhưng hồ sơ đó thuộc người khác
        Appointment strangers = h.existing(doctor, stranger, TOMORROW, "09:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        when(h.patientService.findByPhone(NEW_PHONE)).thenReturn(stranger);

        // không có liên kết nào tới hồ sơ đó
        owner.setRelationships(new ArrayList<>());
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        // có liên kết nhưng chưa xác thực
        owner.setRelationships(new ArrayList<>(List.of(link(owner, stranger, null, false))));
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        // liên kết người thân (không phải hồ sơ của chính mình): "lịch của tôi" không lấy lịch người thân
        owner.setRelationships(new ArrayList<>(List.of(link(owner, stranger, "NGUOI_THAN", true))));
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        // liên kết kiểu cũ của tài khoản KHÁC trỏ tới hồ sơ đó
        User other = h.user(11, User.Role.BENH_NHAN);
        owner.setRelationships(new ArrayList<>(List.of(link(other, stranger, null, true))));
        assertAppError(() -> h.service.findMyAppointment(null, null, PageRequest.of(0, 10)), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);

        verify(h.appointmentRepository, never()).findMyAppointment(any(), any(), any(), any());
        assertThat(h.stored).contains(strangers);
    }

    // ---------------------------------------------------------------- đặt lịch mới

    @Test
    void ownerBooksForSelfAndForAVerifiedRelativeByIdAfterThePhoneChange() {
        actAs(owner);

        h.service.createAppointment(request(3, "08:00"));
        h.service.createAppointment(request(4, "08:30"));

        assertThat(h.stored).hasSize(2);
        assertThat(h.stored.get(0).getPatient()).isSameAs(self);
        assertThat(h.stored.get(1).getPatient()).isSameAs(relative);
        assertThat(h.stored).allSatisfy(a -> {
            assertThat(a.getDoctor()).isSameAs(doctor);
            assertThat(a.getStatus()).isEqualTo(Appointment.AppointmentStatus.DA_XAC_NHAN);
            assertThat(a.getEmail()).isEqualTo(owner.getEmail());
        });
        // số liên hệ riêng của từng hồ sơ không bị đụng và không dùng để chọn hồ sơ
        assertThat(self.getPhone()).isEqualTo(NEW_PHONE);
        assertThat(relative.getPhone()).isEqualTo("0933333333");
        verify(h.patientService, never()).findByPhone(anyString());
        verify(h.userService, never()).findByPhone(anyString());
    }

    @Test
    void ownerCannotBookForProfilesOutsideTheirLinksEvenWhenThePhoneMatches() {
        actAs(owner);

        // hồ sơ người khác trùng đúng số điện thoại của chính chủ
        assertAppError(() -> h.service.createAppointment(request(5, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);
        // người thân có liên kết nhưng chưa xác thực
        assertAppError(() -> h.service.createAppointment(request(6, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);
        // hồ sơ không tồn tại trong liên kết
        h.patient(9);
        assertAppError(() -> h.service.createAppointment(request(9, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);

        assertThat(h.stored).isEmpty();
        verify(h.appointmentRepository, never()).save(any());
    }

    @Test
    void phoneOfTheAccountNeverGrantsAccessToAnotherProfile() {
        // số tài khoản mới của chính chủ trùng số hồ sơ "stranger": vẫn không có quyền đặt hay xem hồ sơ đó
        Appointment strangers = h.existing(doctor, stranger, TOMORROW, "09:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        actAs(owner);
        assertAppError(() -> h.service.createAppointment(request(5, "08:00")), ErrorCode.APPOINTMENT_FORBIDDEN);
        assertThat(myAppointmentIds()).doesNotContain(strangers.getId());
    }

    @Test
    void staffKeepTheirCurrentRightToBookForAnyProfile() {
        actAs(receptionist);
        h.service.createAppointment(request(5, "08:00"));
        assertThat(h.stored).hasSize(1);
        assertThat(h.stored.get(0).getPatient()).isSameAs(stranger);
    }

    @Test
    void anotherBookingForTheSameProfileAndTimeIsStillRejectedAfterThePhoneChange() {
        actAs(owner);
        h.service.createAppointment(request(3, "08:00"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> h.service.createAppointment(request(3, "08:00")))
                .isInstanceOf(com.dcm.demo.exception.AppException.class)
                .satisfies(e -> assertThat(((com.dcm.demo.exception.AppException) e).getErrorCode())
                        .isIn(ErrorCode.APPOINTMENT_DOCTOR_BUSY, ErrorCode.APPOINTMENT_PATIENT_BUSY));
        assertThat(h.stored).hasSize(1);
    }
}
