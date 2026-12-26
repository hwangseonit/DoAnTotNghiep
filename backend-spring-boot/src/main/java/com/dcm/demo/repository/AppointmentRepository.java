package com.dcm.demo.repository;

import com.dcm.demo.model.Appointment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface AppointmentRepository
                extends JpaRepository<Appointment, Integer>, JpaSpecificationExecutor<Appointment> {

        List<Appointment> findByDate(LocalDate date);

        List<Appointment> findByDoctorIdAndDateAndTimeIsBetweenAndStatusIn(Integer doctor_id, LocalDate date,
                        LocalTime to, LocalTime end, Collection<Appointment.AppointmentStatus> status);

        // Lich chiem cho trong ngay (doc lai sau khi khoa bac si/benh nhan khi dat lich)
        List<Appointment> findByDoctorIdAndDateAndStatusIn(Integer doctorId, LocalDate date,
                        Collection<Appointment.AppointmentStatus> status);

        List<Appointment> findByPatientIdAndDateAndStatusIn(Integer patientId, LocalDate date,
                        Collection<Appointment.AppointmentStatus> status);

        // Dinh tuyen lenh trang thai: {id bac si, id dich vu, id benh nhan} doc tu he thong (LEFT JOIN: cot co the NULL)
        @Query("""
                        SELECT d.id, h.id, p.id FROM Appointment a
                        LEFT JOIN a.doctor d LEFT JOIN a.healthPlan h LEFT JOIN a.patient p
                        WHERE a.id = :id
                        """)
        List<Object[]> findRoutingById(@Param("id") Integer id);

        // Khoa ban ghi lich SAU khi da khoa bac si/dich vu va benh nhan (thu tu co dinh)
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("SELECT a FROM Appointment a WHERE a.id = :id")
        java.util.Optional<Appointment> lockById(@Param("id") Integer id);

        /** DOCTOR-SCHEDULE-LEAVE: lịch hẹn còn hiệu lực (DA_XAC_NHAN hoặc NULL cũ) của bác sĩ trong [from, to]. */
        @Query("""
                        SELECT a FROM Appointment a
                        LEFT JOIN FETCH a.patient
                        LEFT JOIN FETCH a.healthPlan
                        WHERE a.doctor.id = :doctorId AND a.date >= :from AND a.date <= :to
                        AND (a.status = com.dcm.demo.model.Appointment.AppointmentStatus.DA_XAC_NHAN OR a.status IS NULL)
                        ORDER BY a.date, a.time
                        """)
        List<Appointment> findActiveByDoctorBetween(@Param("doctorId") Integer doctorId, @Param("from") LocalDate from,
                        @Param("to") LocalDate to);

        // Lich chiem cho dung khi dat lich: trang thai thuoc tap chiem cho HOAC NULL (du lieu cu thieu trang thai
        // duoc coi la chiem cho, khong bao gio mo ra cho trong)
        @Query("""
                        SELECT a FROM Appointment a
                        WHERE a.doctor.id = :doctorId AND a.date = :date
                        AND (a.status IN :statuses OR a.status IS NULL)
                        """)
        List<Appointment> findOccupyingByDoctorAndDate(@Param("doctorId") Integer doctorId, @Param("date") LocalDate date,
                        @Param("statuses") Collection<Appointment.AppointmentStatus> statuses);

        @Query("""
                        SELECT a FROM Appointment a
                        WHERE a.patient.id = :patientId AND a.date = :date
                        AND (a.status IN :statuses OR a.status IS NULL)
                        """)
        List<Appointment> findOccupyingByPatientAndDate(@Param("patientId") Integer patientId, @Param("date") LocalDate date,
                        @Param("statuses") Collection<Appointment.AppointmentStatus> statuses);

        // So lich chiem cho cua mot dich vu trong ngay, theo gio bat dau: moi dong {LocalTime, Long}
        @Query("""
                        SELECT a.time, COUNT(a) FROM Appointment a
                        WHERE a.healthPlan.id = :serviceId AND a.date = :date
                        AND (a.status IN :statuses OR a.status IS NULL)
                        GROUP BY a.time
                        """)
        List<Object[]> countOccupyingByServiceAndDate(@Param("serviceId") Integer serviceId, @Param("date") LocalDate date,
                        @Param("statuses") Collection<Appointment.AppointmentStatus> statuses);

        // API cu /invalid-services: giu tham so va y nghia (gio da du cho), dung chung tap chiem cho va suc chua
        @Query("""
                                SELECT a.time FROM Appointment a
                                JOIN a.healthPlan h
                                WHERE h.id = :serviceId
                                AND (:date IS NULL OR a.date = :date)
                                AND (:time IS NULL OR a.time = :time)
                                AND (a.status IN :statuses OR a.status IS NULL)
                                GROUP BY a.date, a.time, h.id
                                HAVING COUNT(a.id) >= :capacity
                        """)
        List<LocalTime> findInvalidHealthPlan(@Param("date") LocalDate date, @Param("time") LocalTime time,
                        @Param("serviceId") Integer serviceId,
                        @Param("statuses") Collection<Appointment.AppointmentStatus> statuses,
                        @Param("capacity") long capacity);

        @Query("""
                                SELECT a FROM Appointment a
                                JOIN a.patient p
                                WHERE p.id = :patientId
                                AND (:date IS NULL OR a.date = :date)
                                AND (:status IS NULL OR a.status = :status)
                        """)
        Page<Appointment> findMyAppointment(Integer patientId, LocalDate date, Appointment.AppointmentStatus status,
                        Pageable pageable);

        // Report queries
        @Query("""
                        SELECT COUNT(a) FROM Appointment a
                        WHERE a.date BETWEEN :fromDate AND :toDate
                        AND (:status IS NULL OR a.status = :status)
                        """)
        Long countByDateRangeAndStatus(LocalDate fromDate, LocalDate toDate, Appointment.AppointmentStatus status);

        @Query("""
                        SELECT d.id, d.fullName, dep.name, COUNT(a),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.HOAN_THANH THEN 1 ELSE 0 END),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.HUY THEN 1 ELSE 0 END),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.KHONG_DEN THEN 1 ELSE 0 END)
                        FROM Appointment a
                        JOIN a.doctor d
                        LEFT JOIN d.department dep
                        WHERE a.date BETWEEN :fromDate AND :toDate
                        GROUP BY d.id, d.fullName, dep.name
                        ORDER BY COUNT(a) DESC
                        """)
        List<Object[]> getAppointmentsByDoctor(LocalDate fromDate, LocalDate toDate);

        @Query("""
                        SELECT dep.id, dep.name, COUNT(a),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.HOAN_THANH THEN 1 ELSE 0 END)
                        FROM Appointment a
                        JOIN a.doctor d
                        JOIN d.department dep
                        WHERE a.date BETWEEN :fromDate AND :toDate
                        GROUP BY dep.id, dep.name
                        ORDER BY COUNT(a) DESC
                        """)
        List<Object[]> getAppointmentsByDepartment(LocalDate fromDate, LocalDate toDate);

        @Query("""
                        SELECT a.date, COUNT(a),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.HOAN_THANH THEN 1 ELSE 0 END)
                        FROM Appointment a
                        WHERE a.date BETWEEN :fromDate AND :toDate
                        GROUP BY a.date
                        ORDER BY a.date
                        """)
        List<Object[]> getAppointmentsByDay(LocalDate fromDate, LocalDate toDate);

        @Query("""
                        SELECT d.id, d.fullName, dep.name, COUNT(a),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.HOAN_THANH THEN 1 ELSE 0 END),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.HUY THEN 1 ELSE 0 END),
                        SUM(CASE WHEN a.status = com.dcm.demo.model.Appointment.AppointmentStatus.KHONG_DEN THEN 1 ELSE 0 END),
                        COUNT(DISTINCT a.patient.id)
                        FROM Appointment a
                        JOIN a.doctor d
                        LEFT JOIN d.department dep
                        WHERE a.date BETWEEN :fromDate AND :toDate
                        GROUP BY d.id, d.fullName, dep.name
                        ORDER BY COUNT(a) DESC
                        """)
        List<Object[]> getDoctorPerformance(LocalDate fromDate, LocalDate toDate);
}
