package com.dcm.demo.service.medical;

import com.dcm.demo.dto.request.MedicalRequest;
import com.dcm.demo.dto.request.PaymentRequest;
import com.dcm.demo.dto.response.InvoiceResponse;
import com.dcm.demo.dto.response.MedicalResponse;
import com.dcm.demo.dto.response.WorkflowResultResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.MedicalRecord.RecordStatus;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.LabOrderService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.medical.MedicalRecordAccess.View;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * MEDICAL-WORKFLOW-1: đọc phiếu có chiếu theo quyền và các lệnh nghiệp vụ thay cho ghi trạng thái tự do.
 * Mọi lệnh ghi khóa dòng phiếu ({@code PESSIMISTIC_WRITE}) rồi mới kiểm quyền/phân công/trạng thái; GET không ghi.
 */
@Service
@RequiredArgsConstructor
public class MedicalRecordWorkflow {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.pkg.PackageDirectReception directPackages;

    static final String DONE = "DONE";
    static final String ALREADY = "ALREADY";

    private final MedicalRecordAccess access;
    private final MedicalRecordRepository records;
    private final MedicalRecordService medicalRecordService;
    private final LabOrderService labOrderService;
    private final RowLocks locks;
    private final PatientRepository patients;
    private final DoctorRepository doctors;
    private final InvoiceService invoiceService;
    // D8-PKG: hoàn tất phiếu gói đòi mọi bước bắt buộc HOAN_THANH (mục 10.3)
    private final com.dcm.demo.service.pkg.PackageStepGuard stepGuard;

    // ================= đọc =================

    @Transactional(readOnly = true)
    public Page<MedicalResponse> listAll(String keyword, RecordStatus status, LocalDate date, Pageable pageable) {
        access.requireStaff(ErrorCode.MR_FORBIDDEN);
        return medicalRecordService.findAll(keyword, status, date, pageable).map(MedicalRecordWorkflow::maskByStatus);
    }

    @Transactional(readOnly = true)
    public Page<MedicalResponse> listForDoctor(String keyword, RecordStatus status, LocalDate date, boolean pool,
                                               Pageable pageable) {
        access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        Page<MedicalResponse> page = medicalRecordService.findAllByDoctor(keyword, status, date, pool, pageable);
        return pool ? page.map(MedicalRecordWorkflow::maskByStatus) : page;
    }

    @Transactional(readOnly = true)
    public MedicalResponse detail(Integer id) {
        User actor = access.actor();
        MedicalRecord record = access.findOr404(id);
        View view = access.requireRecordRead(actor, record);
        return MedicalRecordAccess.project(medicalRecordService.getDetailById(id), record, view);
    }

    @Transactional(readOnly = true)
    public List<MedicalResponse> history(Integer patientId) {
        User actor = access.actor();
        access.requirePatientHistoryRead(actor, patientId);
        Doctor doctor = MedicalRecordAccess.activeDoctorOf(actor);
        return medicalRecordService.findByPatientId(patientId).stream()
                .map(r -> doctor != null && Objects.equals(r.getDoctorId(), doctor.getId()) ? r : maskByStatus(r))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MedicalResponse> mine() {
        User actor = access.actor();
        if (actor.getRole() != User.Role.BENH_NHAN) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        return medicalRecordService.me().stream().map(MedicalRecordWorkflow::maskByStatus).toList();
    }

    /** /me/{cccd}: CCCD khớp đúng một bệnh nhân và có liên kết verified; ngược lại 404. */
    @Transactional(readOnly = true)
    public List<MedicalResponse> byCccd(String cccd) {
        User actor = access.actor();
        if (actor.getRole() != User.Role.BENH_NHAN) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        List<Patient> matches = cccd == null || cccd.isBlank() ? List.of() : patients.findAllByCccd(cccd);
        if (matches.size() != 1 || !access.hasVerifiedLink(actor, matches.get(0).getId())) {
            throw new AppException(ErrorCode.MR_NOT_FOUND);
        }
        return medicalRecordService.findByPatientId(matches.get(0).getId()).stream()
                .map(MedicalRecordWorkflow::maskByStatus).toList();
    }

    @Transactional(readOnly = true)
    public InvoiceResponse invoice(Integer recordId) {
        User actor = access.actor();
        MedicalRecord record = access.findOr404(recordId);
        access.requireInvoiceRead(actor, record);
        return medicalRecordService.getInvoiceByMedicalRecordId(recordId);
    }

    static MedicalResponse maskByStatus(MedicalResponse response) {
        if (response.getStatus() != RecordStatus.HOAN_THANH) {
            response.setClinicalExamination(null);
            response.setDiagnosis(null);
            response.setTreatmentPlan(null);
            response.setNote(null);
        }
        response.setContentVersion(null);
        return response;
    }

    // ================= lệnh của bác sĩ =================

    /** Bắt đầu khám: phiếu phân công cho mình, hoặc nhận phiếu chung đủ điều kiện (nhận + bắt đầu dưới cùng khóa). */
    @Transactional
    public WorkflowResultResponse start(Integer id) {
        // LOCK-FIX-3: trạng thái bác sĩ (bac_si.trang_thai) quyết định bằng căn cứ đã khóa `me` bên dưới, không bằng entity
        Doctor doctor = access.requireDoctorAccount(ErrorCode.MR_FORBIDDEN);
        // LOCK-FIX-2: căn cứ quyền nhận phiếu chung (khoa của bác sĩ; dịch vụ → phòng → khoa của phiếu) đọc khóa chia sẻ
        // hiện hành theo thứ tự chung bác sĩ → dịch vụ → phòng → phiếu; khóa bác sĩ cũng là khóa FK cần khi gán bác sĩ.
        Integer routedService = locks.serviceIdOfRecord(id).orElse(null);
        RowLocks.DoctorBasis me = locks.doctorBasis(doctor.getId()).orElse(null);
        RowLocks.ServiceBasis service = routedService == null ? null : locks.serviceBasis(routedService).orElse(null);
        MedicalRecord record = access.lockOr404(id);
        MedicalRecordAccess.requireRoutedService(record.getHealthPlan(), routedService);
        if (me == null || !me.active()) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        stepGuard.requireLegacyStartAllowed(record);
        RecordStatus status = record.getStatus();
        if (status == RecordStatus.CHO_KHAM) {
            if (record.getDoctor() == null) {
                if (!MedicalRecordAccess.isPoolEligible(record, me, service)) {
                    throw new AppException(ErrorCode.MR_FORBIDDEN);
                }
                record.setDoctor(doctor);
            } else if (!MedicalRecordAccess.isAssigned(record, doctor)) {
                throw new AppException(ErrorCode.MR_CLAIMED);
            }
            record.setStatus(RecordStatus.DANG_KHAM);
            records.save(record);
            return result(record, DONE);
        }
        if (status == RecordStatus.DANG_KHAM || status == RecordStatus.CHO_XET_NGHIEM) {
            if (MedicalRecordAccess.isAssigned(record, doctor)) {
                return result(record, ALREADY);
            }
            throw new AppException(record.getDoctor() == null ? ErrorCode.MR_FORBIDDEN : ErrorCode.MR_CLAIMED);
        }
        if (!MedicalRecordAccess.isAssigned(record, doctor)) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        throw new AppException(status == RecordStatus.HOAN_THANH ? ErrorCode.MR_COMPLETED : ErrorCode.MR_STATE);
    }

    /** Lưu nháp: body đủ 5 trường + expectedVersion; nội dung trùng hiện trạng là no-op (sau khi đã kiểm quyền/trạng thái). */
    @Transactional
    public WorkflowResultResponse draft(Integer id, JsonNode body) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        ClinicalContent content = ClinicalContent.fromBody(body);
        String expected = ClinicalContent.text(body, "expectedVersion");
        MedicalRecord record = access.lockOr404(id);
        MedicalRecordAccess.requireClinicalWriter(record, doctor);
        if (content.sameAs(record)) {
            return result(record, ALREADY);
        }
        if (!ContentVersion.of(record).equals(expected)) {
            throw new AppException(ErrorCode.MR_STALE);
        }
        content.applyTo(record);
        records.save(record);
        return result(record, DONE);
    }

    /** Chuyển chờ xét nghiệm: DANG_KHAM và có chỉ định (không tính KB001) chưa kết thúc. */
    @Transactional
    public WorkflowResultResponse awaitLabs(Integer id) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        MedicalRecord record = access.lockOr404(id);
        MedicalRecordAccess.requireClinicalWriter(record, doctor);
        if (record.getStatus() == RecordStatus.CHO_XET_NGHIEM) {
            return result(record, ALREADY);
        }
        boolean pending = locks.labsOfRecord(record.getId()).stream()
                .anyMatch(l -> !HealthPlan.isExamFee(l.getHealthPlan()) && !isTerminal(l));
        if (!pending) {
            throw new AppException(ErrorCode.MR_NO_LABS);
        }
        record.setStatus(RecordStatus.CHO_XET_NGHIEM);
        records.save(record);
        return result(record, DONE);
    }

    /**
     * Hoàn tất: lưu nội dung đang nhập + kiểm điều kiện + HOAN_THANH trong một transaction có khóa dòng phiếu.
     * Gửi lặp chỉ trả ALREADY khi phiếu đã hoàn tất HỢP LỆ và nội dung trùng; phiếu hoàn tất cũ không đủ điều kiện
     * không được hợp thức hóa bằng no-op (409 MR_409_COMPLETED).
     */
    @Transactional
    public WorkflowResultResponse complete(Integer id, JsonNode body) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        ClinicalContent content = ClinicalContent.fromBody(body);
        String expected = ClinicalContent.text(body, "expectedVersion");
        MedicalRecord record = access.lockOr404(id);
        if (!MedicalRecordAccess.isAssigned(record, doctor)) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        List<LabOrder> labs = locks.labsOfRecord(record.getId());
        if (record.getStatus() == RecordStatus.HOAN_THANH) {
            boolean validCompletion = ClinicalContent.of(record).missingRequired().isEmpty()
                    && labs.stream().allMatch(MedicalRecordWorkflow::isTerminal);
            if (validCompletion && content.sameAs(record)) {
                return result(record, ALREADY);
            }
            throw new AppException(ErrorCode.MR_COMPLETED);
        }
        MedicalRecordAccess.requireWritableState(record);
        stepGuard.requireLegacyCompleteAllowed(record);   // D8-PKG-STEP-ACCESS: phiếu có bước phải dùng lệnh kết luận
        stepGuard.requireRequiredStepsDone(record.getId());
        if (!content.sameAs(record) && !ContentVersion.of(record).equals(expected)) {
            throw new AppException(ErrorCode.MR_STALE);
        }
        if (!content.missingRequired().isEmpty()) {
            throw new AppException(ErrorCode.MR_INCOMPLETE);
        }
        if (!labs.stream().allMatch(MedicalRecordWorkflow::isTerminal)) {
            throw new AppException(ErrorCode.MR_LABS_PENDING);
        }
        content.applyTo(record);
        record.setStatus(RecordStatus.HOAN_THANH);
        records.save(record);
        return result(record, DONE);
    }

    /**
     * D8-PKG-STEPS-SIMPLE (D8_PKG_STEP_FLOW_CONTRACT.md mục 5): lưu kết luận vào phiếu + hoàn thành bước cuối (KHAM/KET_LUAN) +
     * phiếu HOAN_THANH trong MỘT giao dịch (khóa phiếu → dòng tiến trình → chỉ định). Mọi kiểm điều kiện xong trước lần ghi đầu
     * tiên. Gửi lặp (phiếu và bước đã HOAN_THANH, nội dung trùng) trả ALREADY, không ghi, không phát sự kiện.
     */
    @Transactional
    public WorkflowResultResponse concludePackageStep(Integer id, Integer stepId, JsonNode body) {
        Doctor doctor = access.requireDoctor(ErrorCode.STEP_FORBIDDEN);
        if (stepId == null || body == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        ClinicalContent content = ClinicalContent.fromBody(body);
        String expected = ClinicalContent.text(body, "expectedVersion");
        Integer expectedStep = body.hasNonNull("expectedStepVersion") && body.get("expectedStepVersion").canConvertToInt()
                ? body.get("expectedStepVersion").asInt() : null;
        MedicalRecord record = access.lockOr404(id);
        if (!MedicalRecordAccess.isAssigned(record, doctor)) {
            throw new AppException(ErrorCode.STEP_FORBIDDEN);
        }
        List<com.dcm.demo.service.pkg.PackageStore.ProgressRow> all = stepGuard.lockedProgress(record.getId());
        com.dcm.demo.service.pkg.PackageStore.ProgressRow row = all.stream().filter(p -> Objects.equals(p.stepId(), stepId))
                .findFirst().orElseThrow(() -> new AppException(ErrorCode.STEP_NOT_FOUND));
        // D8-PKG-STEP-ACCESS: chỉ BƯỚC KẾT LUẬN DUY NHẤT của phiên bản (KET_LUAN, hoặc KHAM duy nhất) mới kết luận được
        if (!com.dcm.demo.service.pkg.ConclusionStep.ofProgress(all).map(c -> c.id().equals(row.id())).orElse(false)) {
            throw new AppException(ErrorCode.STEP_NOT_FOUND);
        }
        List<LabOrder> labs = locks.labsOfRecord(record.getId());
        if (record.getStatus() == RecordStatus.HOAN_THANH) {
            boolean validCompletion = com.dcm.demo.service.pkg.PackageStepGuard.isDone(row)
                    && ClinicalContent.of(record).missingRequired().isEmpty() && labs.stream().allMatch(MedicalRecordWorkflow::isTerminal);
            if (validCompletion && content.sameAs(record)) {
                return result(record, ALREADY);
            }
            throw new AppException(ErrorCode.MR_COMPLETED);
        }
        MedicalRecordAccess.requireWritableState(record);
        if (expectedStep == null || expectedStep != row.version()) {
            throw new AppException(ErrorCode.STEP_STALE);
        }
        if (!com.dcm.demo.service.pkg.PackageStepGuard.isRunning(row)) {
            // kết luận sớm: chưa tới lượt (còn tiên quyết) hoặc chưa nhận bước
            throw new AppException(!com.dcm.demo.service.pkg.PackageStepGuard.isDone(row)
                    && com.dcm.demo.service.pkg.PackageStepGuard.hasBlockers(row, all) ? ErrorCode.STEP_ORDER : ErrorCode.STEP_STATE);
        }
        if (all.stream().anyMatch(p -> p.required() && !Objects.equals(p.stepId(), stepId)
                && !com.dcm.demo.service.pkg.PackageStepGuard.isDone(p))) {
            throw new AppException(ErrorCode.MR_STEPS_PENDING);
        }
        if (!labs.stream().allMatch(MedicalRecordWorkflow::isTerminal)) {
            throw new AppException(ErrorCode.MR_LABS_PENDING);
        }
        if (!content.sameAs(record) && !ContentVersion.of(record).equals(expected)) {
            throw new AppException(ErrorCode.MR_STALE);
        }
        if (!content.missingRequired().isEmpty()) {
            throw new AppException(ErrorCode.MR_INCOMPLETE);
        }
        content.applyTo(record);
        stepGuard.concludeStep(row, doctor.getUser() == null ? null : doctor.getUser().getId());
        record.setStatus(RecordStatus.HOAN_THANH);
        records.save(record);
        return result(record, DONE);
    }

    static boolean isTerminal(LabOrder lab) {
        return lab.getStatus() == LabOrder.TestStatus.HOAN_THANH || lab.getStatus() == LabOrder.TestStatus.HUY_BO;
    }

    // ================= lệnh của nhân viên =================

    /**
     * Đổi bác sĩ: LE_TAN khi CHO_KHAM; ADMIN khi phiếu chưa kết thúc (kể cả sửa phiếu đang khám thiếu bác sĩ).
     * Body bắt buộc có {@code doctorId} và {@code expectedDoctorId} (có thể null). Phiếu từ lịch hẹn không đổi (D8);
     * phiếu dịch vụ có phòng phải giữ đúng khoa; phiếu khám bác sĩ trực tiếp (KB001) không ép theo phòng.
     * Không đổi bác sĩ chỉ định/đơn thuốc đã ghi (tác giả lịch sử).
     */
    @Transactional
    public WorkflowResultResponse reassign(Integer id, JsonNode body) {
        User actor = access.requireStaff(ErrorCode.MR_FORBIDDEN);
        if (body == null || !body.isObject() || !body.has("doctorId") || !body.has("expectedDoctorId")
                || !body.get("doctorId").canConvertToInt()
                || !(body.get("expectedDoctorId").isNull() || body.get("expectedDoctorId").canConvertToInt())) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        Integer newDoctorId = body.get("doctorId").intValue();
        Integer expectedDoctorId = body.get("expectedDoctorId").isNull() ? null : body.get("expectedDoctorId").intValue();
        // LOCK-FIX-2: căn cứ của bác sĩ ĐÍCH (khoa, hoạt động) và khoa dịch vụ của phiếu đọc khóa chia sẻ trước khóa phiếu
        Integer routedService = locks.serviceIdOfRecord(id).orElse(null);
        RowLocks.DoctorBasis targetBasis = locks.doctorBasis(newDoctorId).orElse(null);
        RowLocks.ServiceBasis service = routedService == null ? null : locks.serviceBasis(routedService).orElse(null);
        MedicalRecord record = access.lockOr404(id);
        MedicalRecordAccess.requireRoutedService(record.getHealthPlan(), routedService);
        RecordStatus status = record.getStatus();
        if (status == RecordStatus.HOAN_THANH) {
            throw new AppException(ErrorCode.MR_COMPLETED);
        }
        if (status == null || status == RecordStatus.HUY
                || (actor.getRole() == User.Role.LE_TAN && status != RecordStatus.CHO_KHAM)) {
            throw new AppException(ErrorCode.MR_STATE);
        }
        if (record.getAppointment() != null) {
            throw new AppException(ErrorCode.MR_APPOINTMENT_LINKED);
        }
        Integer currentDoctorId = record.getDoctor() == null ? null : record.getDoctor().getId();
        if (!Objects.equals(currentDoctorId, expectedDoctorId)) {
            throw new AppException(ErrorCode.MR_ASSIGNMENT_CHANGED);
        }
        // LOCK-FIX-3: tồn tại + tài khoản (User) của bác sĩ đích từ entity; trạng thái bác sĩ CHỈ từ căn cứ đã khóa
        Doctor target = MedicalRecordAccess.requireDoctorAccountOf(
                newDoctorId == null ? null : doctors.findById(newDoctorId).orElse(null), ErrorCode.MR_DOCTOR_INVALID);
        MedicalRecordAccess.requireActive(targetBasis, ErrorCode.MR_DOCTOR_INVALID);
        Integer serviceDepartment = MedicalRecordAccess.departmentIdOf(service);
        if (serviceDepartment != null && !serviceDepartment.equals(targetBasis.departmentId())) {
            throw new AppException(ErrorCode.MR_DOCTOR_DEPARTMENT);
        }
        if (Objects.equals(currentDoctorId, target.getId())) {
            return new WorkflowResultResponse(record.getId(), record.getStatus(), currentDoctorId, null, ALREADY);
        }
        record.setDoctor(target);
        records.save(record);
        return new WorkflowResultResponse(record.getId(), record.getStatus(), target.getId(), null, DONE);
    }

    /**
     * Tạo phiếu trực tiếp (E4/QR) của lễ tân/admin. Server quyết định trạng thái ban đầu; không nhận nội dung chuyên môn;
     * bác sĩ (nếu có) phải hoạt động; hóa đơn chưa gắn phiếu khác và đã thuộc đúng bệnh nhân (fix2: hóa đơn chưa có bệnh
     * nhân → 409 đối soát). Khóa: bác sĩ → dịch vụ → bệnh nhân → hóa đơn (fix2). Phiếu và chỉ định tự động trong CÙNG transaction.
     * Không đổi cách tính phí (giữ {@link MedicalRecordService#create} và {@link LabOrderService#createLabOrderFromHealthPlan}).
     */
    @Transactional
    public MedicalRecord createDirect(MedicalRequest request) {
        User directActor = access.requireStaff(ErrorCode.MR_FORBIDDEN);
        if (request == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        if (request.getAppointmentId() != null) {
            throw new AppException(ErrorCode.RECEPTION_REQUIRED);
        }
        if (notBlank(request.getClinicalExamination()) || notBlank(request.getDiagnosis())
                || notBlank(request.getTreatmentPlan()) || notBlank(request.getNote())) {
            throw new AppException(ErrorCode.MR_FIELD_NOT_ALLOWED);
        }
        request.setClinicalExamination(null);
        request.setDiagnosis(null);
        request.setTreatmentPlan(null);
        request.setNote(null);
        request.setId(null);
        request.setStatus(null);
        // fix2: thứ tự khóa thống nhất với booking/D8 (bác sĩ hoặc dịch vụ → bệnh nhân → …): TÀI NGUYÊN của đúng nhánh
        // → bệnh nhân → hóa đơn. Phiếu/chỉ định sắp chèn có FK tới bác sĩ/dịch vụ; khóa chúng trước bệnh nhân để không
        // giữ bệnh nhân trong khi chờ tài nguyên mà booking/D8 đang giữ (và đang chờ bệnh nhân). Kiểm hợp lệ trên bản
        // đọc khóa; đối tượng không hợp lệ bị từ chối trước khi khóa bệnh nhân và trước mọi ghi.
        lockResources(request);
        Patient patient = request.getPatientId() == null ? null : locks.patient(request.getPatientId());
        if (patient == null) {
            throw new AppException(ErrorCode.MR_PATIENT_NOT_FOUND);
        }
        if (request.getInvoiceId() != null) {
            // fix1: đọc khóa hóa đơn, tái kiểm trên bản hiện hành; hai request ghép cùng hóa đơn bị tuần tự hóa
            Invoice invoice = locks.invoice(request.getInvoiceId());
            if (invoice == null) {
                throw new AppException(ErrorCode.MR_REQUEST_INVALID);
            }
            if (invoice.getMedicalRecord() != null) {
                throw new AppException(ErrorCode.MR_INVOICE_LINKED);
            }
            // fix2: hóa đơn chưa có bệnh nhân KHÔNG được tự gán. Dữ liệu server hiện có (payosOrder, phương thức, mã HD của
            // QR V1) chỉ xác định lượt QR, không xác định bệnh nhân; mọi "căn cứ" trong body là do client khai → đối soát.
            if (invoice.getPatient() == null) {
                throw new AppException(ErrorCode.MR_INVOICE_UNRECONCILED);
            }
            if (!Objects.equals(invoice.getPatient().getId(), patient.getId())) {
                throw new AppException(ErrorCode.MR_INVOICE_PATIENT);
            }
        }
        if (directPackages != null) {
            java.util.Optional<MedicalRecord> direct = directPackages.create(request, patient, directActor);
            if (direct.isPresent()) return direct.get();
        }
        MedicalRecord created = medicalRecordService.create(request);
        labOrderService.createLabOrderFromHealthPlan(created, request.getHealthPlanId());
        return created;
    }

    /**
     * Thu tiền mặt. MW-CASH-PAYMENT-F2: khóa theo thứ tự chung phiếu → hóa đơn → dòng phí (cùng thứ tự với tạo/xóa chỉ định, nên
     * thu tiền, tạo và xóa chỉ định của cùng phiếu tuần tự hóa trên khóa phiếu) rồi đối soát trên CHÍNH các bản ghi vừa khóa;
     * số thu do server tính từ dòng phí, không cộng số client gửi. Gửi lặp/đồng thời: yêu cầu sau thấy dòng đã thu → 409.
     */
    @Transactional
    public void payCash(PaymentRequest request) {
        access.requireStaff(ErrorCode.INVOICE_FORBIDDEN);
        if (request == null || request.getMedicalRecordId() == null || request.getTotalAmount() == null
                || request.getHealthPlanIds() == null || request.getHealthPlanIds().isEmpty()) {
            throw new AppException(ErrorCode.PAY_INVALID);
        }
        MedicalRecord record = locks.record(request.getMedicalRecordId());
        if (record == null) {
            throw new AppException(ErrorCode.RECORD_NOTFOUND);
        }
        Invoice invoice = locks.invoiceOfRecord(record.getId()).orElse(null);
        if (invoice == null) {
            throw new AppException(ErrorCode.PAY_UNRECONCILED);
        }
        List<com.dcm.demo.model.InvoiceDetail> lines = locks.invoiceLines(invoice.getId());
        invoiceService.payCash(invoice, lines, request.getHealthPlanIds(), java.math.BigDecimal.valueOf(request.getTotalAmount()));
    }

    /**
     * Khóa tài nguyên của phiếu trực tiếp trước bệnh nhân (fix2), nhánh giữ nguyên quy tắc của
     * {@link MedicalRecordService#create}: có {@code doctorId} → bác sĩ; {@code healthPlanId > 0} → dịch vụ.
     * <p>fix3 — thứ tự TOÀN TẬP: tập dịch vụ = gói được chọn ∪ thành phần TRỰC TIẾP của nó (đúng phạm vi
     * {@code createLabOrderFromHealthPlan} dùng; không đệ quy). Thu tập bằng projection không khóa/không hydrate gói, loại
     * trùng, sắp id tăng dần rồi mới khóa từng dịch vụ; nên một dịch vụ vừa là gói được chọn vừa là thành phần của gói khác
     * luôn được khóa theo cùng một thứ tự chung. Sau khi khóa toàn tập, đọc lại thành phần bằng đọc khóa hiện hành; khác
     * tập đã định tuyến → 409 {@code MR_409_SERVICE_CHANGED} trước mọi ghi (không khóa bổ sung, không retry ngầm; caller
     * tải lại cấu hình và gửi lại). Thứ tự: bác sĩ → dịch vụ (id tăng) → [dòng chi tiết gói, FOR SHARE] → bệnh nhân → hóa đơn.</p>
     */
    private void lockResources(MedicalRequest request) {
        if (request.getDoctorId() != null) {
            requireUsable(locks.doctor(request.getDoctorId()));
        }
        if (request.getHealthPlanId() == null || request.getHealthPlanId() <= 0) {
            return;
        }
        Integer selected = request.getHealthPlanId();
        Set<Integer> routed = new TreeSet<>(idSet(locks.componentIdsOf(selected)));
        if (directPackages != null) routed.addAll(directPackages.serviceIds(selected, false));
        TreeSet<Integer> services = new TreeSet<>(routed);
        services.add(selected);
        for (Integer id : services) {
            if (locks.healthPlan(id) == null) {
                throw new AppException(ErrorCode.MR_REQUEST_INVALID);
            }
        }
        Set<Integer> lockedServices = new TreeSet<>(idSet(locks.lockedComponentIdsOf(selected)));
        if (directPackages != null) lockedServices.addAll(directPackages.serviceIds(selected, true));
        if (!lockedServices.equals(routed)) {
            throw new AppException(ErrorCode.MR_SERVICE_CHANGED);
        }
    }

    private static Set<Integer> idSet(List<Integer> ids) {
        return ids == null ? Set.of() : ids.stream().filter(Objects::nonNull).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Doctor requireUsable(Doctor doctor) {
        if (doctor == null || !Boolean.TRUE.equals(doctor.getStatus()) || doctor.getUser() == null
                || doctor.getUser().getRole() != User.Role.BAC_SI || !Boolean.TRUE.equals(doctor.getUser().getStatus())) {
            throw new AppException(ErrorCode.MR_DOCTOR_INVALID);
        }
        return doctor;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static WorkflowResultResponse result(MedicalRecord record, String outcome) {
        return new WorkflowResultResponse(record.getId(), record.getStatus(),
                record.getDoctor() == null ? null : record.getDoctor().getId(), ContentVersion.of(record), outcome);
    }
}
