package com.dcm.demo.service.booking;

import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Leave;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.ScheduleRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static com.dcm.demo.service.booking.DoctorSlotPolicy.Channel.PATIENT;
import static com.dcm.demo.service.booking.DoctorSlotPolicy.Channel.STAFF;
import static com.dcm.demo.service.booking.DoctorSlotPolicy.Rejection.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Quy tắc suất thuần (không DB): lưới 30 phút, khoảng ngày theo kênh, giờ tương lai, nghỉ phép, lịch trùng. */
class DoctorSlotPolicyTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 20, 9, 10); // thứ Ba
    static final LocalDate TODAY = NOW.toLocalDate();
    static final LocalDate TOMORROW = TODAY.plusDays(1);

    private final ScheduleRepository scheduleRepository = mock(ScheduleRepository.class);
    private final LeaveRepository leaveRepository = mock(LeaveRepository.class);
    private final AppointmentRepository appointmentRepository = mock(AppointmentRepository.class);
    private final DoctorSlotPolicy policy = new DoctorSlotPolicy(scheduleRepository, leaveRepository,
            appointmentRepository, Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));

    static Schedule schedule(Schedule.Shift shift, String start, String end) {
        Schedule schedule = new Schedule();
        Doctor doctor = new Doctor();
        doctor.setId(5);
        schedule.setDoctor(doctor);
        schedule.setDay(DayOfWeek.WEDNESDAY);
        schedule.setShift(shift);
        schedule.setStartTime(LocalTime.parse(start));
        schedule.setEndTime(LocalTime.parse(end));
        return schedule;
    }

    static Leave leave(String start, String end) {
        Leave leave = new Leave();
        leave.setStartTime(start == null ? null : LocalTime.parse(start));
        leave.setEndTime(end == null ? null : LocalTime.parse(end));
        leave.setLeaveStatus(Leave.leaveStatus.DA_DUYET);
        return leave;
    }

    static DoctorSlotPolicy.DoctorDay morning(List<Leave> leaves, List<LocalTime> busy) {
        return new DoctorSlotPolicy.DoctorDay(List.of(schedule(Schedule.Shift.SANG, "07:00", "11:30")), leaves, busy);
    }

    private Optional<DoctorSlotPolicy.Rejection> eval(DoctorSlotPolicy.Channel channel, LocalDate date, String time,
                                                      DoctorSlotPolicy.DoctorDay day, Collection<LocalTime> patientBusy) {
        return policy.evaluate(channel, NOW, date, LocalTime.parse(time), day, patientBusy);
    }

    @Test
    void morningShiftOf0700To1130HasNineSlotsAndNo1130() {
        List<LocalTime> grid = DoctorSlotPolicy.gridStarts(schedule(Schedule.Shift.SANG, "07:00", "11:30"));

        assertThat(grid).hasSize(9);
        assertThat(grid).first().isEqualTo(LocalTime.of(7, 0));
        assertThat(grid).last().isEqualTo(LocalTime.of(11, 0));
        assertThat(grid).doesNotContain(LocalTime.of(11, 30));
        assertThat(eval(PATIENT, TOMORROW, "11:00", morning(List.of(), List.of()), List.of())).isEmpty();
        assertThat(eval(PATIENT, TOMORROW, "11:30", morning(List.of(), List.of()), List.of())).contains(NOT_ON_WORKING_GRID);
    }

    @Test
    void workingIntervalDecidesValidTimesNotTheShiftLabel() {
        assertThat(DoctorSlotPolicy.gridStarts(schedule(Schedule.Shift.CHIEU, "07:00", "08:00")))
                .containsExactly(LocalTime.of(7, 0), LocalTime.of(7, 30));
        assertThat(DoctorSlotPolicy.gridStarts(schedule(Schedule.Shift.SANG, "13:00", "17:00"))).hasSize(8);
        assertThat(DoctorSlotPolicy.gridStarts(schedule(Schedule.Shift.SANG, "07:00", "07:20"))).isEmpty();
        assertThat(DoctorSlotPolicy.gridStarts(schedule(Schedule.Shift.TOI, "17:00", "00:00")))
                .hasSize(14).last().isEqualTo(LocalTime.of(23, 30));
    }

    @Test
    void patientBooksFromTomorrowUntilTodayPlusEight() {
        DoctorSlotPolicy.DoctorDay day = morning(List.of(), List.of());

        assertThat(eval(PATIENT, TODAY, "10:00", day, List.of())).contains(DATE_OUT_OF_RANGE);
        assertThat(eval(PATIENT, TODAY.minusDays(1), "10:00", day, List.of())).contains(DATE_OUT_OF_RANGE);
        assertThat(eval(PATIENT, TOMORROW, "07:00", day, List.of())).isEmpty();
        assertThat(eval(PATIENT, TODAY.plusDays(8), "07:00", day, List.of())).isEmpty();
        assertThat(eval(PATIENT, TODAY.plusDays(9), "07:00", day, List.of())).contains(DATE_OUT_OF_RANGE);
    }

    @Test
    void staffMayAddTodayButOnlyForAFutureStart() {
        DoctorSlotPolicy.DoctorDay day = morning(List.of(), List.of());

        assertThat(eval(STAFF, TODAY, "09:30", day, List.of())).isEmpty();
        assertThat(eval(STAFF, TODAY, "09:00", day, List.of())).contains(TIME_PASSED);
        assertThat(eval(STAFF, TODAY.minusDays(1), "09:30", day, List.of())).contains(DATE_OUT_OF_RANGE);
        assertThat(eval(STAFF, TODAY.plusDays(9), "09:30", day, List.of())).contains(DATE_OUT_OF_RANGE);
        assertThat(policy.evaluate(STAFF, LocalDateTime.of(TODAY, LocalTime.of(9, 30)), TODAY, LocalTime.of(9, 30),
                day, List.of())).contains(TIME_PASSED);
    }

    @Test
    void offGridOrOutsideScheduleIsRejected() {
        DoctorSlotPolicy.DoctorDay day = morning(List.of(), List.of());

        for (String time : List.of("07:15", "06:30", "11:30", "12:00", "13:00")) {
            assertThat(eval(PATIENT, TOMORROW, time, day, List.of())).as(time).contains(NOT_ON_WORKING_GRID);
        }
        assertThat(policy.evaluate(PATIENT, NOW, TOMORROW, LocalTime.of(7, 0, 30), day, List.of()))
                .contains(NOT_ON_WORKING_GRID);
        assertThat(eval(PATIENT, TOMORROW, "07:00", new DoctorSlotPolicy.DoctorDay(List.of(), List.of(), List.of()),
                List.of())).contains(NOT_ON_WORKING_GRID);
    }

    @Test
    void approvedLeaveBlocksOnlyIntersectingSlots() {
        DoctorSlotPolicy.DoctorDay day = morning(List.of(leave("09:00", "10:00")), List.of());

        assertThat(eval(PATIENT, TOMORROW, "08:30", day, List.of())).isEmpty();
        assertThat(eval(PATIENT, TOMORROW, "09:00", day, List.of())).contains(DOCTOR_ON_LEAVE);
        assertThat(eval(PATIENT, TOMORROW, "09:30", day, List.of())).contains(DOCTOR_ON_LEAVE);
        assertThat(eval(PATIENT, TOMORROW, "10:00", day, List.of())).isEmpty();

        DoctorSlotPolicy.DoctorDay wholeDay = morning(List.of(leave(null, null)), List.of());
        assertThat(eval(PATIENT, TOMORROW, "07:00", wholeDay, List.of())).contains(DOCTOR_ON_LEAVE);
    }

    @Test
    void occupiedThirtyMinuteIntervalsOverlapForDoctorAndPatient() {
        DoctorSlotPolicy.DoctorDay day = morning(List.of(), List.of(LocalTime.of(8, 0), LocalTime.of(10, 15)));

        assertThat(eval(PATIENT, TOMORROW, "08:00", day, List.of())).contains(DOCTOR_BUSY);
        assertThat(eval(PATIENT, TOMORROW, "07:30", day, List.of())).isEmpty();
        assertThat(eval(PATIENT, TOMORROW, "08:30", day, List.of())).isEmpty();
        // lịch cũ lệch lưới 10:15 chiếm cả 10:00 và 10:30
        assertThat(eval(PATIENT, TOMORROW, "10:00", day, List.of())).contains(DOCTOR_BUSY);
        assertThat(eval(PATIENT, TOMORROW, "10:30", day, List.of())).contains(DOCTOR_BUSY);

        DoctorSlotPolicy.DoctorDay free = morning(List.of(), List.of());
        assertThat(eval(PATIENT, TOMORROW, "09:00", free, List.of(LocalTime.of(9, 0)))).contains(PATIENT_BUSY);
        assertThat(eval(PATIENT, TOMORROW, "09:00", free, List.of(LocalTime.of(9, 30)))).isEmpty();
    }

    @Test
    void availableStartsIsTheGridFilteredByEvaluate() {
        DoctorSlotPolicy.DoctorDay day = morning(List.of(leave("09:00", "10:00")), List.of(LocalTime.of(7, 30)));
        Schedule schedule = day.schedules().get(0);

        List<LocalTime> available = policy.availableStarts(schedule, PATIENT, NOW, TOMORROW, day);

        assertThat(available).containsExactly(LocalTime.of(7, 0), LocalTime.of(8, 0), LocalTime.of(8, 30),
                LocalTime.of(10, 0), LocalTime.of(10, 30), LocalTime.of(11, 0));
        for (LocalTime time : DoctorSlotPolicy.gridStarts(schedule)) {
            assertThat(available.contains(time))
                    .isEqualTo(policy.evaluate(PATIENT, NOW, TOMORROW, time, day, List.of()).isEmpty());
        }
        assertThat(policy.availableStarts(schedule, PATIENT, NOW, TODAY, day)).isEmpty();
        assertThat(policy.availableStarts(schedule, STAFF, NOW, TODAY, day))
                .containsExactly(LocalTime.of(10, 0), LocalTime.of(10, 30), LocalTime.of(11, 0));
    }

    @Test
    @SuppressWarnings("unchecked")
    void loadReadsFreshRowsWithOccupyingOrNullStatusesAndIgnoresCancelled() {
        Appointment kept = new Appointment();
        kept.setTime(LocalTime.of(8, 0));
        kept.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
        Appointment cancelled = new Appointment();
        cancelled.setTime(LocalTime.of(9, 0));
        cancelled.setStatus(Appointment.AppointmentStatus.HUY);
        Appointment legacyNull = new Appointment();
        legacyNull.setTime(LocalTime.of(10, 0));
        legacyNull.setStatus(null);
        when(appointmentRepository.findOccupyingByDoctorAndDate(eq(5), eq(TOMORROW), any()))
                .thenReturn(List.of(kept, cancelled, legacyNull));
        when(scheduleRepository.findByDayAndDoctorId(DayOfWeek.WEDNESDAY, 5))
                .thenReturn(List.of(schedule(Schedule.Shift.SANG, "07:00", "11:30")));

        DoctorSlotPolicy.DoctorDay day = policy.loadDoctorDay(5, TOMORROW);

        // Lịch cũ trạng thái NULL được coi là chiếm chỗ (thận trọng); HUY không chiếm chỗ
        assertThat(day.doctorBusy()).containsExactly(LocalTime.of(8, 0), LocalTime.of(10, 0));
        assertThat(DoctorSlotPolicy.occupies(null)).isTrue();
        assertThat(DoctorSlotPolicy.occupies(Appointment.AppointmentStatus.HUY)).isFalse();
        ArgumentCaptor<Collection<Appointment.AppointmentStatus>> statuses = ArgumentCaptor.forClass(Collection.class);
        verify(appointmentRepository).findOccupyingByDoctorAndDate(eq(5), eq(TOMORROW), statuses.capture());
        assertThat(statuses.getValue()).containsExactlyInAnyOrderElementsOf(DoctorSlotPolicy.OCCUPYING)
                .doesNotContain(Appointment.AppointmentStatus.HUY);
        verify(leaveRepository).findByDateAndDoctorIdAndLeaveStatus(TOMORROW, 5, Leave.leaveStatus.DA_DUYET);
    }

    @Test
    void legacyNullStatusAppointmentBlocksTheDoctorSlot() {
        Appointment legacyNull = new Appointment();
        legacyNull.setTime(LocalTime.of(8, 0));
        legacyNull.setStatus(null); // entity mặc định DA_XAC_NHAN: phải gán NULL thật
        assertThat(legacyNull.getStatus()).isNull();
        when(appointmentRepository.findOccupyingByDoctorAndDate(eq(5), eq(TOMORROW), any())).thenReturn(List.of(legacyNull));
        when(scheduleRepository.findByDayAndDoctorId(DayOfWeek.WEDNESDAY, 5))
                .thenReturn(List.of(schedule(Schedule.Shift.SANG, "07:00", "11:30")));
        DoctorSlotPolicy.DoctorDay day = policy.loadDoctorDay(5, TOMORROW);

        assertThat(policy.evaluate(PATIENT, NOW, TOMORROW, LocalTime.of(8, 0), day, List.of())).contains(DOCTOR_BUSY);
        assertThat(policy.evaluate(PATIENT, NOW, TOMORROW, LocalTime.of(8, 30), day, List.of())).isEmpty();
    }

    @Test
    void sharedWindowRuleIsTheSameAsTheInstanceRule() {
        for (int add = -1; add <= 10; add++) {
            for (LocalTime time : List.of(LocalTime.of(9, 0), LocalTime.of(9, 30))) {
                LocalDate date = TODAY.plusDays(add);
                assertThat(DoctorSlotPolicy.windowRejection(PATIENT, NOW, date, time))
                        .isEqualTo(policy.evaluateWindowOnly(PATIENT, NOW, date, time));
                assertThat(DoctorSlotPolicy.windowRejection(STAFF, NOW, date, time))
                        .isEqualTo(policy.evaluateWindowOnly(STAFF, NOW, date, time));
            }
        }
    }
}
