package com.dcm.demo.repository;

import com.dcm.demo.model.LabOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface LabOrderRepository extends JpaRepository<LabOrder, Integer> , JpaSpecificationExecutor<LabOrder> {
    Optional<LabOrder> findByMedicalRecordCode (String code);
    boolean existsByHealthPlanId(Integer healthPlanId);

    @Query("""
                SELECT l FROM LabOrder l
                JOIN FETCH l.healthPlan h 
                JOIN FETCH l.medicalRecord mr
                JOIN FETCH l.performingDoctor d
                where (:keyword IS NULL OR :keyword = ''
                OR LOWER (mr.code) LIKE LOWER (CONCAT('%', :keyword, '%')) )
                AND (:status IS NULL OR l.status = :status)
                AND ( (:from IS NULL OR :to IS NULL) OR (l.orderDate >= :from AND l.orderDate < :to) )
                AND (:doctorId IS NULL OR (d.id = :doctorId) )
                AND (h.code IS NULL OR UPPER(h.code) <> UPPER(:excludedCode))
                ORDER BY l.orderDate ASC
            """)
    List<LabOrder> findAll(
            @Param("doctorId") Integer doctorId,
            @Param("keyword") String keyword,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") LabOrder.TestStatus status,
            @Param("excludedCode") String excludedCode);

    @Query("""
                SELECT l FROM LabOrder l
                JOIN FETCH l.healthPlan h 
                JOIN FETCH l.medicalRecord mr
                JOIN FETCH h.room r
                where (:keyword IS NULL OR :keyword = ''
                OR LOWER (mr.code) LIKE LOWER (CONCAT('%', :keyword, '%')) )
                AND (:status IS NULL OR l.status = :status)
                AND ( (:from IS NULL OR :to IS NULL) OR (l.orderDate >= :from AND l.orderDate < :to) )
                AND (:departmentId IS NULL OR (r.department.id = :departmentId) )
                AND (h.code IS NULL OR UPPER(h.code) <> UPPER(:excludedCode))
                AND (h.type != 'CHUYEN_KHOA')

            """)
    Page<LabOrder> findAllWithPagination(
            @Param("departmentId") Integer departmentId,
            @Param("keyword") String keyword,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") LabOrder.TestStatus status,
            @Param("excludedCode") String excludedCode,
            Pageable pageable);


    // MEDICAL-WORKFLOW-1-fix1: hàng đợi của bác sĩ thực hiện = chỉ định thuộc khoa (theo phòng dịch vụ) CHƯA có người nhận,
    // hoặc do chính bác sĩ nhận. Chỉ định đã thuộc bác sĩ khác không vào danh sách. Giữ các bộ lọc của query cũ.
    @Query(value = """
                SELECT l FROM LabOrder l
                JOIN l.healthPlan h
                JOIN l.medicalRecord mr
                JOIN h.room r
                LEFT JOIN l.performingDoctor d
                WHERE (:keyword IS NULL OR :keyword = ''
                       OR LOWER(mr.code) LIKE LOWER(CONCAT('%', :keyword, '%')))
                  AND (:status IS NULL OR l.status = :status)
                  AND ((:from IS NULL OR :to IS NULL) OR (l.orderDate >= :from AND l.orderDate < :to))
                  AND r.department.id = :departmentId
                  AND (d.id IS NULL OR d.id = :doctorId)
                  AND (h.code IS NULL OR UPPER(h.code) <> UPPER(:excludedCode))
                  AND (h.type != 'CHUYEN_KHOA')
            """,
            countQuery = """
                SELECT COUNT(l) FROM LabOrder l
                JOIN l.healthPlan h
                JOIN l.medicalRecord mr
                JOIN h.room r
                LEFT JOIN l.performingDoctor d
                WHERE (:keyword IS NULL OR :keyword = ''
                       OR LOWER(mr.code) LIKE LOWER(CONCAT('%', :keyword, '%')))
                  AND (:status IS NULL OR l.status = :status)
                  AND ((:from IS NULL OR :to IS NULL) OR (l.orderDate >= :from AND l.orderDate < :to))
                  AND r.department.id = :departmentId
                  AND (d.id IS NULL OR d.id = :doctorId)
                  AND (h.code IS NULL OR UPPER(h.code) <> UPPER(:excludedCode))
                  AND (h.type != 'CHUYEN_KHOA')
            """)
    Page<LabOrder> findPerformerQueue(
            @Param("departmentId") Integer departmentId,
            @Param("doctorId") Integer doctorId,
            @Param("keyword") String keyword,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") LabOrder.TestStatus status,
            @Param("excludedCode") String excludedCode,
            Pageable pageable);

    List<LabOrder> findByMedicalRecordIdAndHealthPlanIdIn(Integer medicalRecordId, List<Integer> healthPlanIds);

    // MEDICAL-WORKFLOW-1: dieu kien hoan tat / cho xet nghiem doc toan bo chi dinh cua phieu (sau khi da khoa phieu)
    List<LabOrder> findByMedicalRecordId(Integer medicalRecordId);
    // MR-LIST-LABELS-1: chỉ định + phiếu kết quả của CẢ TRANG danh sách phiếu trong một truy vấn (không gọi chi tiết từng dòng).
    @Query("""
            SELECT DISTINCT l FROM LabOrder l
            LEFT JOIN FETCH l.healthPlan
            LEFT JOIN FETCH l.labResult
            WHERE l.medicalRecord.id IN :recordIds
            """)
    List<LabOrder> findForResultSignal(@Param("recordIds") Collection<Integer> recordIds);
    // MW-LAB-DUPLICATE-1: đã bỏ Optional<LabOrder> findByMedicalRecordIdAndHealthPlanId — dữ liệu cũ có thể trùng (nhiều dòng
    // cùng phiếu-dịch vụ) làm truy vấn Optional ném lỗi → 500. Đọc phiếu dùng findByMedicalRecordId rồi nhóm theo dịch vụ.
}
