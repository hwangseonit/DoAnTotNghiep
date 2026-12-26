package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.response.DoctorResponse;
import com.dcm.demo.dto.response.SlotResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * GET /api/schedules/available (ScheduleQueryService) và POST /api/appointments (nhánh bác sĩ) dùng cùng quy tắc:
 * với mỗi giờ trong ngày (lưới 30 phút từ 00:00), POST nhận đúng khi giờ đó có trong availableTimes của GET.
 * GET không có ngữ cảnh bệnh nhân nên fixture không có lịch trùng của chính bệnh nhân.
 */
class AvailabilityMatchesBookingTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private record World(DoctorBookingHarness h, Doctor doctor, User patientUser, User receptionist, List<Integer> freshPatients) {
    }

    /** Ca sáng 07:00–11:30 và ca chiều 13:00–15:00 (nhãn ca cố ý ghi lệch), nghỉ 09:00–10:00, đã có lịch 07:30 và 13:30 (lệch lưới 13:45). */
    private static World world() {
        DoctorBookingHarness h = new DoctorBookingHarness();
        Doctor doctor = h.doctor(5, new BigDecimal("100000"));
        Doctor other = h.doctor(6, new BigDecimal("100000"));
        Patient someone = h.patient(2);
        User patientUser = h.user(10, User.Role.BENH_NHAN);
        User receptionist = h.user(20, User.Role.LE_TAN);
        List<Integer> fresh = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            Patient patient = h.patient(100 + i);
            h.link(patientUser, patient, true);
            fresh.add(patient.getId());
        }
        for (LocalDate date : List.of(TODAY, TOMORROW)) {
            DayOfWeek day = date.getDayOfWeek();
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
            h.schedule(doctor, day, Schedule.Shift.TOI, "13:00", "15:00");
            h.approvedLeave(doctor, date, "09:00", "10:00");
            h.existing(doctor, someone, date, "07:30", Appointment.AppointmentStatus.DA_XAC_NHAN);
            h.existing(doctor, someone, date, "13:45", Appointment.AppointmentStatus.DA_XAC_NHAN);
            h.existing(other, someone, date, "08:00", Appointment.AppointmentStatus.DA_XAC_NHAN);
        }
        return new World(h, doctor, patientUser, receptionist, fresh);
    }

    private static List<LocalTime> availableFromGet(DoctorBookingHarness h, LocalDate date) {
        SlotResponse response = h.scheduleQuery.getSlotsOfDay(null, 5, date, null);
        List<LocalTime> times = new ArrayList<>();
        for (DoctorResponse doctor : response.getDoctors()) {
            times.addAll(doctor.getAvailableTimes());
        }
        return times;
    }

    private static boolean postAccepts(World w, LocalDate date, LocalTime time, int patientId) {
        AppointmentRequest request = new AppointmentRequest();
        request.setDoctorId(5);
        request.setPatientId(patientId);
        request.setDate(date);
        request.setTime(time);
        int before = w.h().stored.size();
        try {
            w.h().service.createAppointment(request);
        } catch (AppException e) {
            return false;
        }
        // hoàn tác để mỗi giờ được thử độc lập trên cùng dữ liệu
        w.h().stored.remove(before);
        return true;
    }

    private static void assertGetAndPostAgree(User actor, LocalDate date, List<LocalTime> expected) {
        World w = world();
        User current = actor.getRole() == User.Role.LE_TAN ? w.receptionist() : w.patientUser();
        actAs(current);

        List<LocalTime> available = availableFromGet(w.h(), date);
        assertThat(available).as("GET " + date).containsExactlyElementsOf(expected);

        int index = 0;
        for (int minute = 0; minute < 24 * 60; minute += 30) {
            LocalTime time = LocalTime.of(minute / 60, minute % 60);
            boolean accepted = postAccepts(w, date, time, w.freshPatients().get(index++ % w.freshPatients().size()));
            assertThat(accepted).as("POST %s %s", date, time).isEqualTo(available.contains(time));
        }
    }

    @Test
    void patientSeesExactlyTheSlotsThatPostAccepts() {
        assertGetAndPostAgree(new User() {{ setRole(Role.BENH_NHAN); }}, TOMORROW, List.of(
                LocalTime.of(7, 0), LocalTime.of(8, 0), LocalTime.of(8, 30), LocalTime.of(10, 0), LocalTime.of(10, 30),
                LocalTime.of(11, 0), LocalTime.of(13, 0), LocalTime.of(14, 30)));
        assertGetAndPostAgree(new User() {{ setRole(Role.BENH_NHAN); }}, TODAY, List.of());
    }

    @Test
    void receptionistSeesTodayFutureSlotsExactlyAsPostAccepts() {
        // 09:10 hiện tại: 09:30 trong nghỉ phép, còn 10:00 trở đi
        assertGetAndPostAgree(new User() {{ setRole(Role.LE_TAN); }}, TODAY, List.of(
                LocalTime.of(10, 0), LocalTime.of(10, 30), LocalTime.of(11, 0), LocalTime.of(13, 0), LocalTime.of(14, 30)));
    }

    @Test
    void getKeepsInvalidTimesAsBookedTimesWithinTheWorkingInterval() {
        World w = world();
        actAs(w.patientUser());

        SlotResponse response = w.h().scheduleQuery.getSlotsOfDay(null, 5, TOMORROW, null);

        assertThat(response.getDoctors()).hasSize(2);
        assertThat(response.getDoctors().get(0).getInvalidTimes()).containsExactly(LocalTime.of(7, 30));
        assertThat(response.getDoctors().get(1).getInvalidTimes()).containsExactly(LocalTime.of(13, 45));
        assertThat(response.getDoctors().get(0).isAvailable()).isFalse(); // nghỉ phép giao ca sáng (ý nghĩa cũ)
        assertThat(response.getDoctors().get(1).isAvailable()).isTrue();
    }

    @Test
    void approvedLeaveWithMissingTimesBlocksTheDayInGetAndPostWithoutFailing() {
        DoctorBookingHarness h = new DoctorBookingHarness();
        Doctor doctor = h.doctor(5, new BigDecimal("100000"));
        h.patient(3);
        User receptionist = h.user(20, User.Role.LE_TAN);
        h.schedule(doctor, TOMORROW.getDayOfWeek(), Schedule.Shift.SANG, "07:00", "11:30");
        h.schedule(doctor, TOMORROW.getDayOfWeek(), Schedule.Shift.CHIEU, "13:00", "15:00");
        com.dcm.demo.model.Leave missingEnd = new com.dcm.demo.model.Leave();
        missingEnd.setDoctor(doctor);
        missingEnd.setDate(TOMORROW);
        missingEnd.setStartTime(LocalTime.of(12, 0));
        missingEnd.setEndTime(null);                       // dữ liệu thiếu: coi như tới hết ngày
        missingEnd.setLeaveStatus(com.dcm.demo.model.Leave.leaveStatus.DA_DUYET);
        h.leaves.add(missingEnd);
        com.dcm.demo.model.Leave missingBoth = new com.dcm.demo.model.Leave();
        missingBoth.setDoctor(doctor);
        missingBoth.setDate(TOMORROW.plusDays(1));
        missingBoth.setLeaveStatus(com.dcm.demo.model.Leave.leaveStatus.DA_DUYET);
        h.leaves.add(missingBoth);
        h.schedule(doctor, TOMORROW.plusDays(1).getDayOfWeek(), Schedule.Shift.SANG, "07:00", "11:30");
        actAs(receptionist);

        SlotResponse tomorrow = h.scheduleQuery.getSlotsOfDay(null, 5, TOMORROW, null);
        assertThat(tomorrow.getDoctors()).hasSize(2);
        assertThat(tomorrow.getDoctors().get(0).isAvailable()).isTrue();
        assertThat(tomorrow.getDoctors().get(0).getAvailableTimes()).hasSize(9);
        assertThat(tomorrow.getDoctors().get(1).isAvailable()).isFalse();
        assertThat(tomorrow.getDoctors().get(1).getAvailableTimes()).isEmpty();

        SlotResponse dayAfter = h.scheduleQuery.getSlotsOfDay(null, 5, TOMORROW.plusDays(1), null);
        assertThat(dayAfter.getDoctors()).singleElement().satisfies(d -> {
            assertThat(d.isAvailable()).isFalse();
            assertThat(d.getAvailableTimes()).isEmpty();
        });

        AppointmentRequest afternoon = new AppointmentRequest();
        afternoon.setDoctorId(5);
        afternoon.setPatientId(3);
        afternoon.setDate(TOMORROW);
        afternoon.setTime(LocalTime.of(13, 0));
        ExamFeeFixtures.assertAppError(() -> h.service.createAppointment(afternoon),
                com.dcm.demo.exception.ErrorCode.APPOINTMENT_DOCTOR_ON_LEAVE);
    }

    @Test
    void anonymousGetUsesThePatientWindow() {
        World w = world();
        SecurityContextHolder.clearContext();

        assertThat(availableFromGet(w.h(), TODAY)).isEmpty();
        assertThat(availableFromGet(w.h(), TOMORROW)).isNotEmpty();
    }
}
