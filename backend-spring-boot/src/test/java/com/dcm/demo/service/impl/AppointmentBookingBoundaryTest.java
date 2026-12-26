package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionTimedOutException;

import java.time.DayOfWeek;
import java.time.LocalTime;

import static com.dcm.demo.service.impl.DoctorBookingHarness.*;
import static com.dcm.demo.service.impl.ExamFeeFixtures.assertAppError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Ranh giới transaction của createAppointment với transaction manager giả: định nghĩa transaction và việc dịch
 * lỗi khóa ở NGOÀI ranh giới (kể cả lỗi lúc commit). Loại exception/thời gian chờ thực tế của MySQL chưa kiểm chứng.
 */
class AppointmentBookingBoundaryTest {
    private DoctorBookingHarness h;

    @BeforeEach
    void setUp() {
        h = new DoctorBookingHarness();
        var doctor = h.doctor(5, FEE);
        h.patient(3);
        actAs(h.user(20, User.Role.LE_TAN));
        for (DayOfWeek day : DayOfWeek.values()) {
            h.schedule(doctor, day, Schedule.Shift.SANG, "07:00", "11:30");
        }
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static AppointmentRequest request() {
        AppointmentRequest request = new AppointmentRequest();
        request.setDoctorId(5);
        request.setPatientId(3);
        request.setDate(TOMORROW);
        request.setTime(LocalTime.of(8, 0));
        return request;
    }

    @Test
    void bookingRunsInItsOwnReadCommittedTransactionWithATimeout() {
        h.service.createAppointment(request());

        assertThat(h.txManager.definitions).singleElement().satisfies(definition -> {
            assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            assertThat(definition.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
            assertThat(definition.getTimeout()).isEqualTo(AppointmentServiceImpl.BOOKING_TX_TIMEOUT_SECONDS);
        });
        assertThat(h.txManager.log).containsExactly("begin", "commit");
    }

    @Test
    void lockFailureAtCommitIsTranslatedOutsideTheBoundary() {
        h.txManager.commitFailure = () -> new CannotAcquireLockException("Deadlock found when trying to get lock");

        assertAppError(() -> h.service.createAppointment(request()), ErrorCode.APPOINTMENT_LOCK_CONFLICT);
        assertThat(h.txManager.log).containsExactly("begin", "commit-failed", "rollback");
    }

    @Test
    void queryTimeoutAndTransactionTimeoutAreLockConflicts() {
        doThrow(new QueryTimeoutException("statement cancelled")).when(h.doctorRepository).lockById(5);
        assertAppError(() -> h.service.createAppointment(request()), ErrorCode.APPOINTMENT_LOCK_CONFLICT);

        doThrow(new TransactionTimedOutException("deadline reached")).when(h.doctorRepository).lockById(5);
        assertAppError(() -> h.service.createAppointment(request()), ErrorCode.APPOINTMENT_LOCK_CONFLICT);

        doThrow(new jakarta.persistence.LockTimeoutException("lock wait")).when(h.doctorRepository).lockById(5);
        assertAppError(() -> h.service.createAppointment(request()), ErrorCode.APPOINTMENT_LOCK_CONFLICT);

        assertThat(h.txManager.log).containsExactly("begin", "rollback", "begin", "rollback", "begin", "rollback");
        assertThat(h.stored).isEmpty();
    }

    @Test
    void otherDatabaseOrRuntimeErrorsAreNotTurnedIntoConflicts() {
        h.txManager.commitFailure = () -> new DataIntegrityViolationException("fk");
        assertThatThrownBy(() -> h.service.createAppointment(request())).isInstanceOf(DataIntegrityViolationException.class);

        h.txManager.commitFailure = null;
        h.stored.clear(); // kho giả không có transaction: mô phỏng rollback của lần commit lỗi ở trên
        doThrow(new IllegalStateException("bug")).when(h.appointmentRepository).save(any());
        assertThatThrownBy(() -> h.service.createAppointment(request())).isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(AppException.class);
    }

    @Test
    void businessErrorsPassThroughUnchangedAndRollBack() {
        h.existing(h.doctors.get(5), h.patient(4), TOMORROW, "08:00",
                com.dcm.demo.model.Appointment.AppointmentStatus.DA_XAC_NHAN);

        assertAppError(() -> h.service.createAppointment(request()), ErrorCode.APPOINTMENT_DOCTOR_BUSY);
        assertThat(h.txManager.log).containsExactly("begin", "rollback");
    }
}
