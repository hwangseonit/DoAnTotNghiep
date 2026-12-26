package com.dcm.demo.repository;

import com.dcm.demo.model.Leave;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface LeaveRepository extends JpaRepository<Leave, Integer> {
    List<Leave> findByDateAndDoctorIdAndLeaveStatus(LocalDate date, Integer doctorId, Leave.leaveStatus leaveStatus);

    /** DOCTOR-SCHEDULE-LEAVE: đơn còn chờ đang tạm ngừng nhận lịch mới của bác sĩ trong ngày. */
    @Query("""
            SELECT l FROM Leave l
            WHERE l.date = :date AND l.doctor.id = :doctorId
              AND l.leaveStatus = com.dcm.demo.model.Leave.leaveStatus.CHO_DUYET AND l.suspended = true
            """)
    List<Leave> findSuspendedPending(@Param("date") LocalDate date, @Param("doctorId") Integer doctorId);

    /** Đơn còn hiệu lực (chờ hoặc đã duyệt) của bác sĩ trong ngày, để chặn đơn chồng giờ. */
    @Query("""
            SELECT l FROM Leave l
            WHERE l.date = :date AND l.doctor.id = :doctorId
              AND l.leaveStatus IN (com.dcm.demo.model.Leave.leaveStatus.CHO_DUYET, com.dcm.demo.model.Leave.leaveStatus.DA_DUYET)
            """)
    List<Leave> findActiveOfDoctorOnDate(@Param("date") LocalDate date, @Param("doctorId") Integer doctorId);

    @Query("SELECT l.doctor.id FROM Leave l WHERE l.id = :id")
    java.util.Optional<Integer> findDoctorIdById(@Param("id") Integer id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Leave l WHERE l.id = :id")
    java.util.Optional<Leave> lockById(@Param("id") Integer id);

    @Query("""
            SELECT l FROM Leave l
            WHERE (:date IS NULL  OR l.date = :date) 
                        AND (:status IS NULL OR l.leaveStatus = :status)
                        AND (:doctorId IS NULL OR l.doctor.id = :doctorId)
            order by l.submitDate DESC
                        """)
    List<Leave> findByDateAndLeaveStatus(
            @Param("date") LocalDate date,
            @Param("status") Leave.leaveStatus leaveStatus,
            @Param("doctorId") Integer doctorId);
}
