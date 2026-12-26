package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.ScheduleRequest;
import com.dcm.demo.dto.response.ScheduleResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.ScheduleMapperImpl;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.UserService;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Kiểm mục tiêu cơ chế khóa bác sĩ ({@link DoctorRepository#lockById}) khi hai yêu cầu tạo cùng ca
 * đến đồng thời: yêu cầu thứ hai phải chờ khóa giải phóng, đọc lại lịch đã lưu và nhận lỗi
 * {@link ErrorCode#SCHEDULE_DUPLICATE} (chỉ lưu đúng 1 bản ghi).
 */
class ScheduleCreateGuardTest {

    @Test
    void rejectsPartialOverlapButAllowsAdjacentHour() {
        var doctors = mock(DoctorRepository.class);
        var schedules = mock(ScheduleRepository.class);
        var doctor = new Doctor();
        doctor.setId(10);
        when(doctors.lockById(10)).thenReturn(Optional.of(doctor));
        var existing = new Schedule();
        existing.setStartTime(LocalTime.of(8, 0));
        existing.setEndTime(LocalTime.of(9, 0));
        when(schedules.findByDayAndDoctorId(DayOfWeek.MONDAY, 10)).thenReturn(List.of(existing));
        when(schedules.save(any(Schedule.class))).thenAnswer(call -> call.getArgument(0));
        var service = new ScheduleServiceImpl(mock(DoctorService.class), mock(UserService.class),
                schedules, mock(LeaveRepository.class), new ScheduleMapperImpl(),
                mock(ScheduleQueryService.class), mock(AccountGuard.class), doctors);
        var request = new ScheduleRequest();
        request.setDoctorId(10);
        request.setDay(DayOfWeek.MONDAY);
        request.setStartTime(LocalTime.of(8, 30));
        request.setEndTime(LocalTime.of(9, 30));
        assertThatThrownBy(() -> service.create(request)).isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode()).isEqualTo(ErrorCode.SCHEDULE_DUPLICATE);
        request.setStartTime(LocalTime.of(9, 0));
        request.setEndTime(LocalTime.of(10, 0));
        assertThat(service.create(request)).isNotNull();
        verify(schedules).save(any(Schedule.class));
    }

    @Test
    void concurrentDuplicateCreateLocksDoctorAndAllowsOnlyOneSave() throws Exception {
        DoctorRepository doctorRepo = mock(DoctorRepository.class);
        ScheduleRepository scheduleRepo = mock(ScheduleRepository.class);
        AccountGuard guard = mock(AccountGuard.class);
        User admin = new User();
        admin.setId(1);
        admin.setRole(User.Role.ADMIN);
        admin.setStatus(true);
        when(guard.requireActiveAdmin()).thenReturn(admin);

        Department department = new Department();
        department.setId(3);
        Doctor doctor = new Doctor();
        doctor.setId(10);
        doctor.setPosition("BS. Test");
        doctor.setDepartment(department);

        ReentrantLock doctorRowLock = new ReentrantLock();
        List<Schedule> committed = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch firstInsideLock = new CountDownLatch(1);
        CountDownLatch secondAttemptingLock = new CountDownLatch(1);

        when(doctorRepo.lockById(10)).thenAnswer(inv -> {
            if (doctorRowLock.isLocked()) {
                secondAttemptingLock.countDown();
            }
            doctorRowLock.lock();
            return Optional.of(doctor);
        });
        when(scheduleRepo.findByDayAndDoctorId(any(), anyInt())).thenAnswer(inv -> {
            DayOfWeek day = inv.getArgument(0);
            int docId = inv.getArgument(1);
            synchronized (committed) {
                return committed.stream()
                        .filter(s -> s.getDay() == day && s.getDoctor().getId() == docId)
                        .toList();
            }
        });
        when(scheduleRepo.save(any(Schedule.class))).thenAnswer(inv -> {
            Schedule s = inv.getArgument(0);
            firstInsideLock.countDown();
            // Giữ khóa tới khi luồng 2 thực sự chạm lockById (hoặc hết timeout an toàn)
            secondAttemptingLock.await(2, TimeUnit.SECONDS);
            s.setId(100);
            committed.add(s);
            return s;
        });

        ScheduleServiceImpl service = new ScheduleServiceImpl(
                mock(DoctorService.class),
                mock(UserService.class),
                scheduleRepo,
                mock(LeaveRepository.class),
                new ScheduleMapperImpl(),
                mock(ScheduleQueryService.class),
                guard,
                doctorRepo
        );

        ScheduleRequest req = new ScheduleRequest();
        req.setDoctorId(10);
        req.setDay(DayOfWeek.MONDAY);
        req.setStartTime(LocalTime.of(8, 0));
        req.setEndTime(LocalTime.of(9, 0));

        var pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> f1 = pool.submit(() -> {
                try {
                    return service.create(req);
                } finally {
                    if (doctorRowLock.isHeldByCurrentThread()) {
                        doctorRowLock.unlock();
                    }
                }
            });
            assertThat(firstInsideLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Object> f2 = pool.submit(() -> {
                try {
                    return service.create(req);
                } catch (AppException ex) {
                    return ex;
                } finally {
                    if (doctorRowLock.isHeldByCurrentThread()) {
                        doctorRowLock.unlock();
                    }
                }
            });

            Object r1 = f1.get(5, TimeUnit.SECONDS);
            Object r2 = f2.get(5, TimeUnit.SECONDS);

            assertThat(r1).isInstanceOf(ScheduleResponse.class);
            assertThat(r2).isInstanceOf(AppException.class);
            assertThat(((AppException) r2).getErrorCode()).isEqualTo(ErrorCode.SCHEDULE_DUPLICATE);
            assertThat(committed).hasSize(1);
            verify(doctorRepo, times(2)).lockById(10);
            verify(scheduleRepo, times(1)).save(any(Schedule.class));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void createRejectsIdAndMissingDoctorOrDay() {
        ScheduleServiceImpl service = new ScheduleServiceImpl(
                mock(DoctorService.class),
                mock(UserService.class),
                mock(ScheduleRepository.class),
                mock(LeaveRepository.class),
                new ScheduleMapperImpl(),
                mock(ScheduleQueryService.class),
                mock(AccountGuard.class),
                mock(DoctorRepository.class)
        );

        ScheduleRequest withId = new ScheduleRequest();
        withId.setId(55);
        withId.setDoctorId(10);
        withId.setDay(DayOfWeek.MONDAY);
        withId.setStartTime(LocalTime.of(8, 0));
        withId.setEndTime(LocalTime.of(9, 0));
        assertThatThrownBy(() -> service.create(withId))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.CREATE_ID_NOT_ALLOWED);

        ScheduleRequest missingDay = new ScheduleRequest();
        missingDay.setDoctorId(10);
        missingDay.setStartTime(LocalTime.of(8, 0));
        missingDay.setEndTime(LocalTime.of(9, 0));
        assertThatThrownBy(() -> service.create(missingDay))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.SCHEDULE_REQUEST_INVALID);
    }
}
