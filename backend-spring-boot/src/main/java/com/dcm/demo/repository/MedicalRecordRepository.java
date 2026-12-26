package com.dcm.demo.repository;

import com.dcm.demo.model.MedicalRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.security.core.parameters.P;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface MedicalRecordRepository extends JpaRepository<MedicalRecord, Integer>, JpaSpecificationExecutor<MedicalRecord> {
    List<MedicalRecord> findByPatientIdOrderByDateDesc(Integer id);

    @Query(value = """
                SELECT mr FROM MedicalRecord mr
                LEFT JOIN FETCH mr.patient p
                LEFT JOIN FETCH mr.healthPlan hl
                LEFT JOIN FETCH hl.room r
                WHERE (:keyword IS NULL OR :keyword = '' 
                       OR LOWER(p.fullName) LIKE LOWER(CONCAT('%', :keyword, '%')) 
                       OR LOWER(mr.code) LIKE LOWER(CONCAT('%', :keyword, '%')) )
                  AND (:status IS NULL OR mr.status = :status)
                  AND ( (:from IS NULL OR :to IS NULL) OR (mr.date >= :from AND mr.date < :to) )
                  AND (:doctorId IS NULL OR mr.doctor.id = :doctorId) 
                  AND(:departmentId IS NULL OR r.department.id = :departmentId AND mr.doctor.id IS NULL)
                ORDER BY mr.date DESC
            """)
    Page<MedicalRecord> findAll(
            @Param("keyword") String keyword,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") MedicalRecord.RecordStatus status,
            @Param("doctorId") Integer doctorId,
            @Param("departmentId") Integer departmentId,
            Pageable pageable);

    /** Như {@link #findAll} cho tab phiếu chung của khoa, kèm các gói (không phòng cấp gói) có bước KHAM ở khoa này. */
    @Query(value = """
                SELECT mr FROM MedicalRecord mr
                LEFT JOIN FETCH mr.patient p
                LEFT JOIN FETCH mr.healthPlan hl
                LEFT JOIN FETCH hl.room r
                WHERE (:keyword IS NULL OR :keyword = ''
                       OR LOWER(p.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                       OR LOWER(mr.code) LIKE LOWER(CONCAT('%', :keyword, '%')) )
                  AND (:status IS NULL OR mr.status = :status)
                  AND ( (:from IS NULL OR :to IS NULL) OR (mr.date >= :from AND mr.date < :to) )
                  AND (:doctorId IS NULL OR mr.doctor.id = :doctorId)
                  AND ((r.department.id = :departmentId OR (r IS NULL AND hl.id IN :packageIds)) AND mr.doctor.id IS NULL)
                ORDER BY mr.date DESC
            """)
    Page<MedicalRecord> findAllWithPackages(
            @Param("keyword") String keyword,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") MedicalRecord.RecordStatus status,
            @Param("doctorId") Integer doctorId,
            @Param("departmentId") Integer departmentId,
            @Param("packageIds") List<Integer> packageIds,
            Pageable pageable);

    List<MedicalRecord> findByPatientId(Integer patientId);

    // MEDICAL-WORKFLOW-1: moi writer cua phieu va cua ban ghi con (chi dinh, don thuoc, ket qua) khoa dong phieu truoc.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT mr FROM MedicalRecord mr WHERE mr.id = :id")
    Optional<MedicalRecord> findByIdForUpdate(@Param("id") Integer id);

    // MEDICAL-WORKFLOW-1: bac si "dang phu trach" benh nhan = co phieu cua benh nhan duoc phan cong cho minh, chua ket thuc.
    boolean existsByPatientIdAndDoctorIdAndStatusIn(Integer patientId, Integer doctorId,
                                                   Collection<MedicalRecord.RecordStatus> statuses);

    Optional<MedicalRecord> findByCode(String code);

    // D8-link: phieu sinh tu lich hen kem hoa don neu co (LEFT JOIN: phieu chua co hoa don van tra ve).
    // Toi da mot dong nho UNIQUE id_dat_lich; lich khong co phieu -> rong.
    @Query("""
            SELECT mr FROM MedicalRecord mr
            LEFT JOIN FETCH mr.invoice
            WHERE mr.appointment.id = :appointmentId
            """)
    Optional<MedicalRecord> findByAppointmentIdWithInvoice(@Param("appointmentId") Integer appointmentId);
}
