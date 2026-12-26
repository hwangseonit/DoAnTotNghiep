package com.dcm.demo.service.medical;

import com.dcm.demo.dto.response.LabOrderResponse;
import com.dcm.demo.dto.response.MedicalResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.MedicalRecord.RecordStatus;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * MEDICAL-WORKFLOW-1: bộ quyết định quyền chung cho phiếu khám và bản ghi con (chỉ định, đơn thuốc, kết quả xét
 * nghiệm, hóa đơn JSON/HTML). Người thao tác đọc lại từ DB qua {@link BookingActorResolver} (role, status, bác sĩ);
 * FE ẩn nút không phải hàng rào.
 * <ul>
 *   <li>Nhân viên vận hành (ADMIN/LE_TAN đang hoạt động): đọc mọi phiếu, nội dung chuyên môn chỉ khi phiếu đã hoàn tất;
 *       không ghi nội dung chuyên môn.</li>
 *   <li>Bác sĩ khám: ghi nội dung chỉ trên phiếu được phân công cho mình; đọc phiếu chung đủ điều kiện của khoa; đọc
 *       lịch sử của bệnh nhân khi đang phụ trách (có phiếu được phân công chưa kết thúc).</li>
 *   <li>Bác sĩ thực hiện xét nghiệm: chỉ dữ liệu của chỉ định mình thực hiện hoặc đang chờ trong khoa mình; không có
 *       quyền đọc toàn bộ phiếu cha.</li>
 *   <li>Bệnh nhân/người thân: chỉ qua liên kết {@code verified IS TRUE}; không có quyền → 404 (không lộ tồn tại).</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class MedicalRecordAccess {
    /** Trạng thái chưa kết thúc dùng cho "đang phụ trách". */
    static final Set<RecordStatus> ACTIVE = EnumSet.of(RecordStatus.CHO_KHAM, RecordStatus.DANG_KHAM, RecordStatus.CHO_XET_NGHIEM);
    /** Trạng thái được ghi nội dung chuyên môn. */
    static final Set<RecordStatus> WRITABLE = EnumSet.of(RecordStatus.DANG_KHAM, RecordStatus.CHO_XET_NGHIEM);

    /** Cách chiếu dữ liệu phiếu cho người đọc. */
    public enum View {
        /** Bác sĩ được phân công: thấy bản nháp, có contentVersion. */
        CLINICIAN,
        /** Người đọc khác: nội dung chuyên môn chỉ khi phiếu HOAN_THANH. */
        PUBLISHED
    }

    private final BookingActorResolver actors;
    private final MedicalRecordRepository records;
    private final RelationshipRepository relationships;
    private final RowLocks locks;

    // ---------------- actor ----------------

    /** 401 khi chưa xác thực; 403 khi tài khoản không hoạt động (false/NULL). */
    public User actor() {
        User actor = actors.currentActor().orElseThrow(() -> new AppException(ErrorCode.UNAUTHENTICATED));
        if (!Boolean.TRUE.equals(actor.getStatus())) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        return actor;
    }

    public static boolean isStaff(User actor) {
        return actor.getRole() == User.Role.ADMIN || actor.getRole() == User.Role.LE_TAN;
    }

    public User requireStaff(ErrorCode forbidden) {
        User actor = actor();
        if (!isStaff(actor)) {
            throw new AppException(forbidden);
        }
        return actor;
    }

    /** Bác sĩ đang hoạt động (tài khoản BAC_SI + bản ghi bác sĩ status TRUE) hoặc null. */
    public static Doctor activeDoctorOf(User actor) {
        if (actor.getRole() != User.Role.BAC_SI || actor.getDoctor() == null
                || !Boolean.TRUE.equals(actor.getDoctor().getStatus())) {
            return null;
        }
        return actor.getDoctor();
    }

    public Doctor requireDoctor(ErrorCode forbidden) {
        Doctor doctor = activeDoctorOf(actor());
        if (doctor == null) {
            throw new AppException(forbidden);
        }
        return doctor;
    }

    /**
     * LOCK-FIX-3: tài khoản bác sĩ (User hoạt động, vai trò BAC_SI, có bản ghi bác sĩ) — KHÔNG xét {@code bac_si.trang_thai}
     * của entity đã nạp. Chỉ dùng cho writer sẽ quyết định trạng thái bác sĩ bằng {@link RowLocks.DoctorBasis} đã khóa
     * ({@link #requireActive}); writer khác giữ {@link #requireDoctor}.
     */
    public Doctor requireDoctorAccount(ErrorCode forbidden) {
        User actor = actor();
        if (actor.getRole() != User.Role.BAC_SI || actor.getDoctor() == null) {
            throw new AppException(forbidden);
        }
        return actor.getDoctor();
    }

    /** LOCK-FIX-3: căn cứ đã khóa phải tồn tại và {@code bac_si.trang_thai} hiện hành = hoạt động. */
    public static RowLocks.DoctorBasis requireActive(RowLocks.DoctorBasis basis, ErrorCode error) {
        if (basis == null || !basis.active()) {
            throw new AppException(error);
        }
        return basis;
    }

    /**
     * LOCK-FIX-3: kiểm tài khoản của bác sĩ ĐÍCH (tồn tại, User hoạt động, vai trò BAC_SI) — trạng thái bác sĩ lấy từ căn cứ
     * đã khóa, không từ entity.
     */
    public static Doctor requireDoctorAccountOf(Doctor doctor, ErrorCode error) {
        if (doctor == null || doctor.getUser() == null || doctor.getUser().getRole() != User.Role.BAC_SI
                || !Boolean.TRUE.equals(doctor.getUser().getStatus())) {
            throw new AppException(error);
        }
        return doctor;
    }

    // ---------------- phiếu ----------------

    public MedicalRecord findOr404(Integer id) {
        if (id == null) {
            throw new AppException(ErrorCode.MR_NOT_FOUND);
        }
        return records.findById(id).orElseThrow(() -> new AppException(ErrorCode.MR_NOT_FOUND));
    }

    /**
     * Khóa dòng phiếu (PESSIMISTIC_WRITE) và nạp lại trạng thái hiện hành trước mọi ghi phiếu hoặc bản ghi con; thứ tự
     * khóa: phiếu → con. fix1: qua {@link RowLocks#record} (khóa + refresh) để entity đã có trong persistence context
     * không giữ trạng thái cũ.
     */
    public MedicalRecord lockOr404(Integer id) {
        MedicalRecord record = id == null ? null : locks.record(id);
        if (record == null) {
            throw new AppException(ErrorCode.MR_NOT_FOUND);
        }
        return record;
    }

    /**
     * Phiếu chung của GÓI không có phòng cấp gói: bác sĩ còn hoạt động đọc được khi khoa của bác sĩ là khoa của phòng bước KHAM
     * (xem {@link RowLocks#packageExamDepartment}). Việc NHẬN phiếu vẫn do {@code PackageStepCommand} kiểm khoa và nhóm đã giữ chỗ.
     */
    public boolean isPackagePoolEligible(MedicalRecord record, Doctor doctor) {
        HealthPlan plan = record.getHealthPlan();
        return doctor != null && plan != null && plan.getRoom() == null && !HealthPlan.isExamFee(plan)
                && record.getDoctor() == null && record.getStatus() == RecordStatus.CHO_KHAM
                && sameDepartmentId(locks.packageExamDepartment(plan.getId()).orElse(null),
                doctor.getDepartment() == null ? null : doctor.getDepartment().getId());
    }

    public static boolean isAssigned(MedicalRecord record, Doctor doctor) {
        return doctor != null && record.getDoctor() != null && Objects.equals(record.getDoctor().getId(), doctor.getId());
    }

    /** Phiếu chung: chưa có bác sĩ, CHO_KHAM, phòng của dịch vụ trên phiếu thuộc khoa của bác sĩ. */
    public static boolean isPoolEligible(MedicalRecord record, Doctor doctor) {
        return doctor != null && record.getDoctor() == null && record.getStatus() == RecordStatus.CHO_KHAM
                && sameDepartment(departmentOf(record.getHealthPlan()), doctor.getDepartment());
    }

    // ---------------- LOCK-FIX-2: quyết định của WRITER theo căn cứ hiện hành đã khóa ----------------
    // Writer (nhận phiếu, nhận chỉ định, đổi bác sĩ, đổi người thực hiện) KHÔNG dùng quan hệ đã nạp (healthPlan → room →
    // department, doctor.department) vì có thể là snapshot/persistence context cũ; dùng RowLocks.DoctorBasis/ServiceBasis
    // đọc bằng khóa chia sẻ trước khi khóa phiếu. Các hàm theo entity ở trên chỉ còn cho đường ĐỌC.

    /** Khoa của dịch vụ theo căn cứ đã khóa; null nếu không có căn cứ, là phí khám, không phòng hoặc phòng không khoa. */
    public static Integer departmentIdOf(RowLocks.ServiceBasis service) {
        return service == null || service.examFee() ? null : service.departmentId();
    }

    /** Phiếu chung nhận được: bác sĩ còn hoạt động, phiếu chưa có bác sĩ, CHO_KHAM, khoa dịch vụ = khoa bác sĩ (căn cứ đã khóa). */
    public static boolean isPoolEligible(MedicalRecord record, RowLocks.DoctorBasis doctor, RowLocks.ServiceBasis service) {
        return doctor != null && doctor.active() && record.getDoctor() == null && record.getStatus() == RecordStatus.CHO_KHAM
                && sameDepartmentId(departmentIdOf(service), doctor.departmentId());
    }

    /** Nhận/đổi chỉ định: người thực hiện hiện hành (khóa ngoại của chỉ định đã khóa) hoặc chỉ định chưa có người, đúng khoa. */
    public static boolean isLabPerformerEligible(LabOrder lab, RowLocks.DoctorBasis doctor, RowLocks.ServiceBasis service) {
        if (doctor == null || !doctor.active()) {
            return false;
        }
        if (lab.getPerformingDoctor() != null) {
            return Objects.equals(lab.getPerformingDoctor().getId(), doctor.doctorId());
        }
        return sameDepartmentId(departmentIdOf(service), doctor.departmentId());
    }

    static boolean sameDepartmentId(Integer a, Integer b) {
        return a != null && a.equals(b);
    }

    /**
     * Dịch vụ hiện hành trên phiếu/chỉ định đã khóa phải đúng dịch vụ đã định tuyến để khóa căn cứ; khác → 409
     * {@code MR_409_SCOPE_CHANGED}, không lấy thêm khóa ngoài thứ tự, không retry ngầm.
     */
    public static void requireRoutedService(HealthPlan current, Integer routedServiceId) {
        Integer currentId = current == null ? null : current.getId();
        if (!Objects.equals(currentId, routedServiceId)) {
            throw new AppException(ErrorCode.MR_SCOPE_CHANGED);
        }
    }

    public boolean isCaring(Doctor doctor, Integer patientId) {
        return doctor != null && patientId != null
                && records.existsByPatientIdAndDoctorIdAndStatusIn(patientId, doctor.getId(), ACTIVE);
    }

    public boolean hasVerifiedLink(User actor, Integer patientId) {
        return patientId != null && relationships.existsByPatientIdAndUserIdAndVerifiedTrue(patientId, actor.getId());
    }

    /** Quyết định đọc một phiếu; ném 403 (nhân viên/bác sĩ) hoặc 404 (bệnh nhân) khi không có quyền. */
    public View requireRecordRead(User actor, MedicalRecord record) {
        if (isStaff(actor)) {
            return View.PUBLISHED;
        }
        if (actor.getRole() == User.Role.BAC_SI) {
            Doctor doctor = activeDoctorOf(actor);
            if (isAssigned(record, doctor)) {
                return View.CLINICIAN;
            }
            Integer patientId = record.getPatient() == null ? null : record.getPatient().getId();
            if (isPoolEligible(record, doctor) || isPackagePoolEligible(record, doctor) || isCaring(doctor, patientId)) {
                return View.PUBLISHED;
            }
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        if (actor.getRole() == User.Role.BENH_NHAN) {
            Integer patientId = record.getPatient() == null ? null : record.getPatient().getId();
            if (hasVerifiedLink(actor, patientId)) {
                return View.PUBLISHED;
            }
            throw new AppException(ErrorCode.MR_NOT_FOUND);
        }
        throw new AppException(ErrorCode.MR_FORBIDDEN);
    }

    /** Đọc lịch sử phiếu theo bệnh nhân: nhân viên; bác sĩ đang phụ trách; bệnh nhân/người thân có liên kết. */
    public void requirePatientHistoryRead(User actor, Integer patientId) {
        if (isStaff(actor)) {
            return;
        }
        if (actor.getRole() == User.Role.BAC_SI) {
            if (isCaring(activeDoctorOf(actor), patientId)) {
                return;
            }
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        if (actor.getRole() == User.Role.BENH_NHAN) {
            if (hasVerifiedLink(actor, patientId)) {
                return;
            }
            throw new AppException(ErrorCode.MR_NOT_FOUND);
        }
        throw new AppException(ErrorCode.MR_FORBIDDEN);
    }

    /** Chiếu cho từng phiếu trong lịch sử: phiếu được phân công cho chính bác sĩ là CLINICIAN, còn lại PUBLISHED. */
    public static View historyView(User actor, MedicalRecord record) {
        return isAssigned(record, activeDoctorOf(actor)) ? View.CLINICIAN : View.PUBLISHED;
    }

    public static boolean showsClinical(View view, MedicalRecord record) {
        return view == View.CLINICIAN || record.getStatus() == RecordStatus.HOAN_THANH;
    }

    /** Che bản nháp và gắn thông tin phân công/version. Triệu chứng (thông tin tiếp nhận) và trạng thái luôn hiển thị. */
    public static MedicalResponse project(MedicalResponse response, MedicalRecord record, View view) {
        if (!showsClinical(view, record)) {
            response.setClinicalExamination(null);
            response.setDiagnosis(null);
            response.setTreatmentPlan(null);
            response.setNote(null);
        }
        response.setDoctorId(record.getDoctor() == null ? null : record.getDoctor().getId());
        response.setAppointmentLinked(record.getAppointment() != null);
        response.setContentVersion(view == View.CLINICIAN ? ContentVersion.of(record) : null);
        return response;
    }

    /** Ghi nội dung chuyên môn hoặc bản ghi con lâm sàng: phải là bác sĩ được phân công, phiếu DANG_KHAM/CHO_XET_NGHIEM. */
    public static void requireClinicalWriter(MedicalRecord lockedRecord, Doctor doctor) {
        if (!isAssigned(lockedRecord, doctor)) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        requireWritableState(lockedRecord);
    }

    public static void requireWritableState(MedicalRecord record) {
        if (record.getStatus() == RecordStatus.HOAN_THANH) {
            throw new AppException(ErrorCode.MR_COMPLETED);
        }
        if (!WRITABLE.contains(record.getStatus())) {
            throw new AppException(ErrorCode.MR_STATE);
        }
    }

    /** Phiếu cha của chỉ định còn đang xử lý (CHO_KHAM/DANG_KHAM/CHO_XET_NGHIEM); hoàn tất/hủy thì không ghi con. */
    public static void requireActiveRecord(MedicalRecord record) {
        if (record.getStatus() == RecordStatus.HOAN_THANH) {
            throw new AppException(ErrorCode.MR_COMPLETED);
        }
        if (!ACTIVE.contains(record.getStatus())) {
            throw new AppException(ErrorCode.MR_STATE);
        }
    }

    // ---------------- chỉ định / kết quả ----------------

    /** Bác sĩ thực hiện: đã được gán thực hiện, hoặc chỉ định chưa có người thực hiện thuộc khoa mình (theo phòng dịch vụ). */
    public static boolean isLabPerformerEligible(LabOrder lab, Doctor doctor) {
        if (doctor == null) {
            return false;
        }
        if (lab.getPerformingDoctor() != null) {
            return Objects.equals(lab.getPerformingDoctor().getId(), doctor.getId());
        }
        return sameDepartment(departmentOf(lab.getHealthPlan()), doctor.getDepartment());
    }

    public static boolean isLabPerformer(LabOrder lab, Doctor doctor) {
        return doctor != null && lab.getPerformingDoctor() != null
                && Objects.equals(lab.getPerformingDoctor().getId(), doctor.getId());
    }

    /**
     * Đọc chỉ định: trả cách chiếu. CLINICIAN = thấy ghi chú chỉ định và kết quả chưa công bố (bác sĩ phân công phiếu,
     * bác sĩ thực hiện). PUBLISHED = ghi chú chỉ khi phiếu hoàn tất, kết quả chỉ khi chỉ định HOAN_THANH.
     */
    public View requireLabRead(User actor, LabOrder lab) {
        MedicalRecord record = lab.getMedicalRecord();
        if (actor.getRole() == User.Role.BAC_SI) {
            Doctor doctor = activeDoctorOf(actor);
            if (isAssigned(record, doctor) || isLabPerformerEligible(lab, doctor)) {
                return View.CLINICIAN;
            }
        }
        try {
            requireRecordRead(actor, record);
            return View.PUBLISHED;
        } catch (AppException e) {
            throw new AppException(e.getErrorCode() == ErrorCode.MR_NOT_FOUND ? ErrorCode.LAB_NOT_FOUND : ErrorCode.LAB_FORBIDDEN);
        }
    }

    public static LabOrderResponse projectLab(LabOrderResponse response, LabOrder lab, View view) {
        if (view == View.PUBLISHED) {
            if (lab.getMedicalRecord().getStatus() != RecordStatus.HOAN_THANH) {
                response.setDiagnosis(null);
            }
            if (lab.getStatus() != LabOrder.TestStatus.HOAN_THANH) {
                response.setLabResultResponse(null);
            }
        }
        return response;
    }

    // ---------------- tài chính / in ----------------

    /** Hóa đơn JSON của phiếu: nhân viên; bệnh nhân/người thân có liên kết (không có → 404); bác sĩ không có. */
    public void requireInvoiceRead(User actor, MedicalRecord record) {
        if (isStaff(actor)) {
            return;
        }
        if (actor.getRole() == User.Role.BENH_NHAN) {
            Integer patientId = record.getPatient() == null ? null : record.getPatient().getId();
            if (hasVerifiedLink(actor, patientId)) {
                return;
            }
            throw new AppException(ErrorCode.MR_NOT_FOUND);
        }
        throw new AppException(ErrorCode.INVOICE_FORBIDDEN);
    }

    // ---------------- tiện ích ----------------

    static Department departmentOf(HealthPlan plan) {
        if (plan == null || HealthPlan.isExamFee(plan)) {
            return null;
        }
        Room room = plan.getRoom();
        return room == null ? null : room.getDepartment();
    }

    static boolean sameDepartment(Department a, Department b) {
        return a != null && b != null && a.getId() != null && Objects.equals(a.getId(), b.getId());
    }
}
