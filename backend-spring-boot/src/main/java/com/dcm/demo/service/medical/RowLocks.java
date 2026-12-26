package com.dcm.demo.service.medical;

import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.LabResultDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Prescription;
import com.dcm.demo.model.PrescriptionDetail;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.hibernate.engine.spi.EffectiveEntityGraph;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.graph.GraphSemantic;
import org.hibernate.graph.spi.RootGraphImplementor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * MEDICAL-WORKFLOW-1-fix1: đọc định tuyến và đọc hiện hành dưới khóa cho các writer hồ sơ khám.
 * <ul>
 *   <li><b>Định tuyến</b> ({@code recordIdOf*}, {@code labIdOfResultDetail}): projection vô hướng, không hydrate entity
 *       con/phiếu trước khi khóa. Chỉ dùng để biết phải khóa phiếu nào; mọi quyết định đều dựa trên bản đọc sau khóa.</li>
 *   <li><b>Đọc hiện hành</b> (các hàm còn lại): đọc khóa (SELECT … FOR UPDATE), nên (a) entity đã có sẵn trong persistence
 *       context được nạp lại thay vì giữ trạng thái cũ, (b) dưới REPEATABLE_READ của InnoDB, đọc khóa luôn thấy bản đã
 *       commit mới nhất thay vì snapshot của transaction. Truy vấn danh sách (chỉ định của phiếu, kết quả, đơn) cũng là
 *       đọc khóa; không dùng truy vấn thường sau khi chờ khóa để quyết định.</li>
 * </ul>
 * <p>
 * LOCK-FIX-1 (G2/K4 của MySQL IT): câu khóa của {@code find}/{@code refresh} mặc định join mọi quan hệ EAGER và
 * {@code FOR UPDATE} của MySQL (không {@code OF}) khóa mọi dòng được join (bác sĩ, dịch vụ KB001 dùng chung, phòng, hóa đơn,
 * đơn thuốc…); còn {@code find} có khóa trên entity đang quản lý mà dòng đã bị xóa thì Hibernate ném
 * {@code OptimisticLockException} thay vì trả null. Nay mỗi lời khóa một dòng:
 * <ol>
 *   <li>khóa ĐÚNG dòng mục tiêu bằng câu một bảng {@code SELECT pk FROM bảng WHERE pk = ? FOR UPDATE} (không flush sớm);
 *       không còn dòng (kể cả bị xóa trong lúc chờ) → trả null để caller dùng lỗi nghiệp vụ hiện có — TRƯỚC khi đụng entity
 *       đang quản lý; lỗi khác (hết thời gian chờ, deadlock…) giữ nguyên;</li>
 *   <li>đang giữ khóa dòng, nạp/nạp lại entity bằng đọc khóa CHỈ trên bảng mục tiêu: entity graph FETCH rỗng của chính kiểu
 *       đó nên quan hệ EAGER không được join vào câu khóa (nạp sau bằng đọc thường hoặc lấy từ persistence context); cột
 *       của dòng mục tiêu, gồm khóa ngoại (bác sĩ được phân công, dịch vụ, phiếu cha…), là bản commit mới nhất.</li>
 * </ol>
 * Dữ liệu dùng để quyết định ngoài dòng mục tiêu phải được caller khóa tường minh theo thứ tự dưới đây (bác sĩ của lệnh tạo
 * trực tiếp, dịch vụ, bệnh nhân, hóa đơn, bản ghi con). LOCK-FIX-2: căn cứ quyền theo khoa (khoa/hoạt động của bác sĩ,
 * dịch vụ → phòng → khoa) KHÔNG lấy từ quan hệ đã nạp mà từ {@link #doctorBases}/{@link #serviceBasis} — đọc khóa chia sẻ
 * một bảng, theo thứ tự bác sĩ → dịch vụ → phòng, TRƯỚC khóa phiếu.
 *
 * Thứ tự khóa: bác sĩ → dịch vụ (fix3: toàn tập gói ∪ thành phần trực tiếp, id tăng dần) → dòng chi tiết gói (FOR SHARE)
 * → bệnh nhân → hóa đơn (tạo phiếu trực tiếp, fix2 — cùng
 * chiều với booking/D8: bác sĩ hoặc dịch vụ → bệnh nhân → lịch); bệnh nhân → phiếu (xóa bệnh nhân); phiếu → chỉ định /
 * kết quả / đơn thuốc (mọi writer khám). Không writer nào của gói khóa con rồi mới khóa phiếu. Đây là thứ tự thiết kế,
 * chưa phải bằng chứng không deadlock (khóa FK/khoảng của InnoDB cần MySQL IT).
 * Không đổi isolation hay cấu hình DB. Hình dạng SQL do Hibernate sinh được kiểm offline ({@code RowLocksSqlTest}, JDBC
 * giả); ngữ nghĩa khóa/đọc hiện hành của InnoDB chỉ được chứng minh bằng MySQL IT.
 */
@Component
@RequiredArgsConstructor
public class RowLocks {
    static final String FETCH_GRAPH = "jakarta.persistence.fetchgraph";

    /** D8-PKG bật: dịch vụ không có phòng được hỏi thêm khoa phụ trách theo bước KHAM của gói. Tắt (mặc định): không đụng bảng V2. */
    @org.springframework.beans.factory.annotation.Value("${pk.d8pkg.enabled:false}")
    private boolean d8PackageEnabled;

    /** Bảng và cột khóa chính của mỗi kiểu được khóa một dòng (khớp {@code @Table}/{@code @Id @Column}; có test đối chiếu). */
    record TargetRow(String table, String idColumn) {
    }

    static final Map<Class<?>, TargetRow> TARGETS = Map.of(
            MedicalRecord.class, new TargetRow("phieu_kham_benh", "id_phieu_kham"),
            LabOrder.class, new TargetRow("chi_dinh_xet_nghiem", "id_chi_dinh"),
            Prescription.class, new TargetRow("don_thuoc", "id_don_thuoc"),
            PrescriptionDetail.class, new TargetRow("chi_tiet_don_thuoc", "id_chi_tiet"),
            LabResultDetail.class, new TargetRow("chi_tiet_ket_qua", "id"),
            Invoice.class, new TargetRow("hoa_don_thanh_toan", "id_hoa_don"),
            Patient.class, new TargetRow("benh_nhan", "id_benh_nhan"),
            Doctor.class, new TargetRow("bac_si", "id_bac_si"),
            HealthPlan.class, new TargetRow("dich_vu_kham", "id_dich_vu"));

    // EntityManager dùng chung (giao dịch hiện hành) do Spring Data JPA đăng ký; tiêm qua constructor
    private final EntityManager em;

    // ---------------- định tuyến (không hydrate) ----------------

    public Optional<Integer> recordIdOfLab(Integer labId) {
        return scalar("select l.medicalRecord.id from LabOrder l where l.id = :id", labId);
    }

    public Optional<Integer> recordIdOfPrescription(Integer prescriptionId) {
        return scalar("select p.medicalRecord.id from Prescription p where p.id = :id", prescriptionId);
    }

    public Optional<Integer> recordIdOfPrescriptionDetail(Integer detailId) {
        return scalar("select d.prescription.medicalRecord.id from PrescriptionDetail d where d.id = :id", detailId);
    }

    public Optional<Integer> labIdOfResultDetail(Integer detailId) {
        return scalar("select d.labResult.labOrder.id from LabResultDetail d where d.id = :id", detailId);
    }

    /**
     * fix3 — định tuyến: id các dịch vụ thành phần TRỰC TIẾP của gói (đúng phạm vi luồng tạo chỉ định dùng), projection vô
     * hướng, không hydrate/khóa gói. Đọc thường nên theo snapshot của transaction; chỉ dùng để biết tập cần khóa.
     */
    public List<Integer> componentIdsOf(Integer planId) {
        if (planId == null) {
            return List.of();
        }
        return em.createQuery("select d.serviceDetail.id from healthPlanDetail d where d.service.id = :id", Integer.class)
                .setParameter("id", planId).getResultList();
    }

    /**
     * fix3 — tái kiểm sau khóa: id thành phần trực tiếp của gói bằng đọc khóa chia sẻ ({@code FOR SHARE}, MySQL 8.4) trên
     * {@code chi_tiet_dich_vu}: thấy bản commit mới nhất (không theo snapshot) và giữ các dòng chi tiết tới khi kết thúc
     * transaction. Gọi SAU khi đã khóa toàn tập dịch vụ.
     */
    public List<Integer> lockedComponentIdsOf(Integer planId) {
        @SuppressWarnings("unchecked")
        List<Object> rows = em.createNativeQuery("SELECT id_xet_nghiem FROM chi_tiet_dich_vu WHERE id_goi_kham = ? FOR SHARE")
                .setParameter(1, planId)
                .getResultList();
        return rows.stream().filter(java.util.Objects::nonNull).map(r -> ((Number) r).intValue()).toList();
    }

    /** LOCK-FIX-2 — định tuyến: dịch vụ đang ghi trên phiếu (projection, không khóa); rỗng nếu không có phiếu/dịch vụ. */
    public Optional<Integer> serviceIdOfRecord(Integer recordId) {
        return nullableScalar("select r.healthPlan.id from MedicalRecord r where r.id = :id", recordId);
    }

    /** LOCK-FIX-2 — định tuyến: dịch vụ của chỉ định (projection, không khóa); rỗng nếu không có chỉ định/dịch vụ. */
    public Optional<Integer> serviceIdOfLab(Integer labId) {
        return nullableScalar("select l.healthPlan.id from LabOrder l where l.id = :id", labId);
    }

    // ---------------- căn cứ quyền theo khoa (LOCK-FIX-2) ----------------

    /** Căn cứ quyền của một bác sĩ, đọc khóa chia sẻ hiện hành: {@code bac_si.id_khoa}, {@code bac_si.trang_thai}. */
    public record DoctorBasis(Integer doctorId, Integer departmentId, boolean active) {
    }

    /**
     * Căn cứ quyền của một dịch vụ, đọc khóa chia sẻ hiện hành: mã dịch vụ (phí khám KB001), {@code dich_vu_kham.id_phong}
     * và {@code phong_kham.id_khoa} của phòng đó (null nếu dịch vụ không có phòng).
     */
    public record ServiceBasis(Integer serviceId, boolean examFee, Integer roomId, Integer departmentId) {
    }

    /**
     * Khóa chia sẻ ({@code FOR SHARE}) các dòng bác sĩ theo id TĂNG DẦN và trả căn cứ hiện hành; id không tồn tại bị bỏ
     * qua. Thứ tự chung: bác sĩ → dịch vụ → phòng → (bệnh nhân) → phiếu → bản ghi con → hóa đơn. Khóa chia sẻ giữ
     * {@code id_khoa}/{@code trang_thai} không đổi tới hết transaction và đã bao luôn khóa S mà kiểm FK sẽ cần khi gán bác
     * sĩ cho phiếu/chỉ định, nên không phải lấy khóa bác sĩ sau khi đã khóa phiếu.
     */
    public Map<Integer, DoctorBasis> doctorBases(java.util.Collection<Integer> doctorIds) {
        Map<Integer, DoctorBasis> bases = new java.util.LinkedHashMap<>();
        for (Integer id : new java.util.TreeSet<>(doctorIds.stream().filter(java.util.Objects::nonNull).toList())) {
            List<?> rows = em.createNativeQuery("SELECT id_khoa, trang_thai FROM bac_si WHERE id_bac_si = ? FOR SHARE")
                    .setParameter(1, id)
                    .setFlushMode(FlushModeType.COMMIT)
                    .getResultList();
            if (!rows.isEmpty()) {
                Object[] row = (Object[]) rows.get(0);
                bases.put(id, new DoctorBasis(id, intOrNull(row[0]), isTrue(row[1])));
            }
        }
        return bases;
    }

    public Optional<DoctorBasis> doctorBasis(Integer doctorId) {
        return doctorId == null ? Optional.empty() : Optional.ofNullable(doctorBases(List.of(doctorId)).get(doctorId));
    }

    /**
     * Khóa chia sẻ dòng dịch vụ rồi dòng phòng của nó (phòng lấy từ bản dịch vụ vừa đọc khóa, nên không đổi được sau đó)
     * và trả căn cứ hiện hành. Dịch vụ không tồn tại → rỗng.
     */
    public Optional<ServiceBasis> serviceBasis(Integer serviceId) {
        if (serviceId == null) {
            return Optional.empty();
        }
        List<?> rows = em.createNativeQuery("SELECT id_phong, ma_dich_vu FROM dich_vu_kham WHERE id_dich_vu = ? FOR SHARE")
                .setParameter(1, serviceId)
                .setFlushMode(FlushModeType.COMMIT)
                .getResultList();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Object[] service = (Object[]) rows.get(0);
        Integer roomId = intOrNull(service[0]);
        boolean examFee = HealthPlan.isExamFeeCode(service[1] == null ? null : service[1].toString());
        Integer departmentId = null;
        if (roomId != null) {
            List<?> room = em.createNativeQuery("SELECT id_khoa FROM phong_kham WHERE id_phong_kham = ? FOR SHARE")
                    .setParameter(1, roomId)
                    .setFlushMode(FlushModeType.COMMIT)
                    .getResultList();
            departmentId = room.isEmpty() ? null : intOrNull(room.get(0));
        }
        // Gói không có phòng cấp gói (id_phong NULL; phòng A01 đang thuộc dịch vụ cũ): khoa phụ trách = khoa của phòng bước KHAM của
        // phiên bản hiện hành (D8-PKG bật). Phiếu gói đặt theo luồng SUẤT D8 vẫn bị PackageStepGuard chặn trước khi tới đây (phải nhận
        // qua bước KHAM kiểm nhóm đã giữ chỗ); phiếu gói đặt như dịch vụ thường nhận theo luồng khám chung: bác sĩ cùng khoa.
        if (roomId == null && !examFee) {
            departmentId = packageExamDepartment(serviceId).orElse(null);
        }
        return Optional.of(new ServiceBasis(serviceId, examFee, roomId, departmentId));
    }

    /**
     * Khoa phụ trách của gói khi phòng cấp gói trống: khoa của phòng của bước KHAM bắt buộc đầu tiên của phiên bản hiện hành.
     * Chỉ dùng cho đường ĐỌC phiếu (MedicalRecordAccess.isPackagePoolEligible). Đọc thường một lệnh (không lấy thêm khóa, nên không đổi thứ tự khóa); cấu hình bước đổi bằng phiên bản mới của admin.
     * D8-PKG tắt, hoặc không phải gói → rỗng.
     */
    public Optional<Integer> packageExamDepartment(Integer serviceId) {
        if (!d8PackageEnabled || serviceId == null) {
            return Optional.empty();
        }
        List<?> rows = em.createNativeQuery("SELECT p.id_khoa FROM dich_vu_kham d JOIN buoc_goi b ON b.id_phien_ban = d.id_phien_ban_hien_hanh"
                        + " AND b.loai = 'KHAM' AND b.bat_buoc = b'1' JOIN nguon_luc r ON r.id_nguon_luc = b.id_nguon_luc_phong"
                        + " JOIN phong_kham p ON p.id_phong_kham = r.id_phong WHERE d.id_dich_vu = ? ORDER BY b.thu_tu LIMIT 1")
                .setParameter(1, serviceId)
                .setFlushMode(FlushModeType.COMMIT)
                .getResultList();
        return rows.isEmpty() || rows.get(0) == null ? Optional.empty() : Optional.of(intOrNull(rows.get(0)));
    }

    private static Integer intOrNull(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private static boolean isTrue(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.intValue() != 0;
        }
        if (value instanceof byte[] bytes) {
            return bytes.length > 0 && bytes[0] != 0;
        }
        return false;
    }

    // ---------------- đọc hiện hành dưới khóa ----------------

    public MedicalRecord record(Integer id) {
        return fresh(MedicalRecord.class, id);
    }

    public LabOrder lab(Integer id) {
        return fresh(LabOrder.class, id);
    }

    public Prescription prescription(Integer id) {
        return fresh(Prescription.class, id);
    }

    public PrescriptionDetail prescriptionDetail(Integer id) {
        return fresh(PrescriptionDetail.class, id);
    }

    public LabResultDetail resultDetail(Integer id) {
        return fresh(LabResultDetail.class, id);
    }

    public Invoice invoice(Integer id) {
        return fresh(Invoice.class, id);
    }

    public Patient patient(Integer id) {
        return fresh(Patient.class, id);
    }

    /** fix2: tài nguyên đặt lịch (cùng loại booking/D8 khóa trước bệnh nhân). */
    public Doctor doctor(Integer id) {
        return fresh(Doctor.class, id);
    }

    /** fix2: dịch vụ (gói hoặc thành phần gói) — cùng loại tài nguyên booking dịch vụ khóa trước bệnh nhân. */
    public HealthPlan healthPlan(Integer id) {
        return fresh(HealthPlan.class, id);
    }

    /** Mọi chỉ định của phiếu, đọc khóa (điều kiện chờ xét nghiệm/hoàn tất). Gọi sau khi đã khóa phiếu. */
    public List<LabOrder> labsOfRecord(Integer recordId) {
        return lockedList("select l from LabOrder l where l.medicalRecord.id = :id order by l.id", LabOrder.class, recordId);
    }

    /** Phiếu kết quả của chỉ định, đọc khóa (không dựa vào liên kết ngược {@code LabOrder.labResult} đã nạp). */
    public Optional<LabResult> resultOfLab(Integer labId) {
        return lockedList("select r from LabResult r where r.labOrder.id = :id", LabResult.class, labId).stream().findFirst();
    }

    /**
     * LOCK-FIX-1: hóa đơn của phiếu, đọc khóa. Writer đổi tổng hóa đơn dưới khóa phiếu (tạo/xóa chỉ định) phải gọi SAU khi
     * khóa phiếu (thứ tự phiếu → hóa đơn): khóa phiếu không còn khóa lan sang hóa đơn, và đọc thường hóa đơn sau khi chờ
     * khóa phiếu có thể là snapshot cũ (mất cộng dồn tổng tiền).
     */
    public Optional<Invoice> invoiceOfRecord(Integer recordId) {
        return lockedList("select i from Invoice i where i.medicalRecord.id = :id", Invoice.class, recordId).stream().findFirst();
    }

    /**
     * MW-LAB-DUPLICATE-1: các dòng phí của hóa đơn, đọc khóa theo id tăng dần (gọi SAU {@link #invoiceOfRecord}; thứ tự
     * phiếu → chỉ định → hóa đơn → dòng phí). Xóa chỉ định đối soát đúng một dòng phí chưa thu trên bản hiện hành thay vì
     * snapshot của transaction; mỗi dòng được refresh nên collection {@code Invoice.invoiceDetails} nạp sau đó dùng đúng
     * các thực thể này. Chỉ làm tuần tự hóa ở mức dòng với lệnh ghi cùng dòng, không thay khóa hóa đơn của F2.
     */
    public List<InvoiceDetail> invoiceLines(Integer invoiceId) {
        return lockedList("select d from InvoiceDetail d where d.invoice.id = :id order by d.id", InvoiceDetail.class, invoiceId);
    }

    /** Đơn thuốc của phiếu, đọc khóa (chống tạo trùng đơn khi hai lệnh tạo nối tiếp nhau dưới khóa phiếu). */
    public Optional<Prescription> prescriptionOfRecord(Integer recordId) {
        return lockedList("select p from Prescription p where p.medicalRecord.id = :id", Prescription.class, recordId)
                .stream().findFirst();
    }

    /**
     * Số phiếu khám của bệnh nhân bằng đọc khóa (next-key lock trên chỉ mục {@code id_benh_nhan}): thấy phiếu đã commit
     * mới nhất và chặn chèn phiếu mới cho bệnh nhân này tới khi transaction kết thúc. Gọi sau khi đã khóa bệnh nhân.
     */
    public long recordCountOfPatient(Integer patientId) {
        Object n = em.createNativeQuery("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan = ? FOR UPDATE")
                .setParameter(1, patientId)
                .getSingleResult();
        return ((Number) n).longValue();
    }

    // ---------------- tiện ích ----------------

    /** Như {@link #scalar} nhưng giá trị NULL (khóa ngoại rỗng) trả rỗng thay vì lỗi. */
    private Optional<Integer> nullableScalar(String jpql, Integer id) {
        if (id == null) {
            return Optional.empty();
        }
        List<Integer> values = em.createQuery(jpql, Integer.class).setParameter("id", id).getResultList();
        return values.isEmpty() ? Optional.empty() : Optional.ofNullable(values.get(0));
    }

    private Optional<Integer> scalar(String jpql, Integer id) {
        if (id == null) {
            return Optional.empty();
        }
        return em.createQuery(jpql, Integer.class).setParameter("id", id).getResultList().stream().findFirst();
    }

    private <T> T fresh(Class<T> type, Integer id) {
        if (id == null) {
            return null;
        }
        // 1. khóa đúng dòng mục tiêu; dòng không còn → null, không nâng khóa entity đang quản lý (tránh StaleObjectState)
        if (!lockTargetRow(type, id)) {
            return null;
        }
        return withTargetOnlyGraph(type, graph -> {
            // 2. đang giữ khóa dòng: find có khóa chỉ trên bảng mục tiêu (entity chưa quản lý → nạp hiện hành; đã quản lý →
            //    chỉ nâng khóa, không nạp lại trạng thái) → refresh có khóa, cũng chỉ trên bảng mục tiêu
            T entity = em.find(type, id, LockModeType.PESSIMISTIC_WRITE, Map.of(FETCH_GRAPH, graph));
            if (entity == null) {
                throw new IllegalStateException("RowLocks: đã khóa dòng " + type.getSimpleName() + "#" + id
                        + " nhưng đọc khóa entity không thấy dòng");
            }
            refreshTargetOnly(entity, graph);
            return entity;
        });
    }

    private <T> List<T> lockedList(String jpql, Class<T> type, Integer id) {
        return withTargetOnlyGraph(type, graph -> {
            List<T> rows = em.createQuery(jpql, type).setParameter("id", id)
                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                    .setHint(FETCH_GRAPH, graph)
                    .getResultList();
            rows.forEach(row -> refreshTargetOnly(row, graph));
            return rows;
        });
    }

    /** {@code SELECT pk FROM bảng WHERE pk = ? FOR UPDATE}: true nếu dòng còn (và đang bị khóa bởi transaction này). */
    private boolean lockTargetRow(Class<?> type, Integer id) {
        TargetRow target = TARGETS.get(type);
        if (target == null) {
            throw new IllegalArgumentException("RowLocks: chưa khai bảng mục tiêu cho " + type.getSimpleName());
        }
        List<?> rows = em.createNativeQuery("SELECT " + target.idColumn() + " FROM " + target.table()
                        + " WHERE " + target.idColumn() + " = ? FOR UPDATE")
                .setParameter(1, id)
                .setFlushMode(FlushModeType.COMMIT) // chỉ khóa dòng; không đổi thời điểm flush của caller
                .getResultList();
        return !rows.isEmpty();
    }

    /** Refresh có khóa với entity graph FETCH rỗng của chính kiểu: câu đọc khóa không join quan hệ EAGER. */
    private void refreshTargetOnly(Object entity, RootGraphImplementor<?> graph) {
        EffectiveEntityGraph effective = effectiveGraph();
        effective.applyGraph(graph, GraphSemantic.FETCH);
        try {
            em.refresh(entity, LockModeType.PESSIMISTIC_WRITE);
        } finally {
            effective.clear();
        }
    }

    /** Chạy {@code body} với entity graph rỗng của kiểu mục tiêu; khôi phục graph/semantic đang có của caller sau đó. */
    private <T, R> R withTargetOnlyGraph(Class<T> type, java.util.function.Function<RootGraphImplementor<?>, R> body) {
        EffectiveEntityGraph effective = effectiveGraph();
        RootGraphImplementor<?> callerGraph = effective.getGraph();
        GraphSemantic callerSemantic = effective.getSemantic();
        effective.clear();
        try {
            return body.apply((RootGraphImplementor<?>) em.createEntityGraph(type));
        } finally {
            effective.clear();
            if (callerGraph != null) {
                effective.applyGraph(callerGraph, callerSemantic);
            }
        }
    }

    private EffectiveEntityGraph effectiveGraph() {
        return em.unwrap(SessionImplementor.class).getLoadQueryInfluencers().getEffectiveEntityGraph();
    }
}
