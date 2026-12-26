package com.dcm.demo.service.medical;

import com.dcm.demo.dto.request.LabOrderRequest;
import com.dcm.demo.dto.request.LabResultRequest;
import com.dcm.demo.dto.request.ParamRequest;
import com.dcm.demo.dto.request.ResultDetailRequest;
import com.dcm.demo.dto.response.LabOrderResponse;
import com.dcm.demo.dto.response.LabResultResponse;
import com.dcm.demo.dto.response.ParamResponse;
import com.dcm.demo.dto.response.ResultDetailResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabOrder.TestStatus;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.LabResultDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.LabResultRepository;
import com.dcm.demo.service.interfaces.LabOrderService;
import com.dcm.demo.service.interfaces.LabProcessingService;
import com.dcm.demo.service.interfaces.LabResultService;
import com.dcm.demo.service.medical.MedicalRecordAccess.View;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * MEDICAL-WORKFLOW-1: guard đọc/ghi chỉ định và kết quả xét nghiệm. Giữ quy trình xét nghiệm hiện có: nhận việc → đã xét
 * nghiệm xong (CHO_KET_QUA) → nhập chỉ số (HOAN_THANH). Nhận việc là lệnh ghi tường minh {@link #accept}; GET không ghi.
 * <p>fix1 — mọi writer theo cùng một khuôn: (1) lấy ID phiếu bằng projection {@link RowLocks#recordIdOfLab} (không hydrate
 * chỉ định/phiếu), (2) khóa + nạp lại phiếu, (3) đọc khóa + nạp lại chỉ định / phiếu kết quả / chỉ số, (4) kiểm quan hệ,
 * quyền, trạng thái trên bản đọc sau khóa. Không dùng entity đã nạp trước khóa để quyết định.</p>
 */
@Service
@RequiredArgsConstructor
public class LabWorkflow {
    private static final Set<TestStatus> RESULT_EDITABLE = EnumSet.of(TestStatus.DANG_THUC_HIEN, TestStatus.CHO_KET_QUA, TestStatus.HOAN_THANH);

    private final MedicalRecordAccess access;
    private final RowLocks locks;
    private final LabOrderRepository labOrders;
    private final LabResultRepository labResults;
    private final DoctorRepository doctors;
    private final LabOrderService labOrderService;
    private final LabProcessingService labProcessingService;
    private final LabResultService labResultService;
    // D8-PKG: kiểm tiên quyết của bước gói cho mọi chuyển trạng thái chỉ định gắn bước (mục 10.1)
    private final com.dcm.demo.service.pkg.PackageStepGuard stepGuard;

    /** Phiếu và chỉ định đã khóa, đọc sau khóa. */
    private record Locked(MedicalRecord record, LabOrder lab) {
    }

    // ================= đọc =================

    @Transactional(readOnly = true)
    public LabOrderResponse read(Integer id) {
        User actor = access.actor();
        LabOrder lab = findLab(id);
        View view = access.requireLabRead(actor, lab);
        return withPackageStep(MedicalRecordAccess.projectLab(labOrderService.buildResponse(lab), lab, view), lab, actor);
    }

    /** D8-PKG-REVIEW3: gắn quyền bước (chỉ định thuộc bước gói) của bác sĩ đang xem; không phải bác sĩ → không gắn. */
    private LabOrderResponse withPackageStep(LabOrderResponse response, LabOrder lab, User actor) {
        Doctor doctor = actor == null ? null : MedicalRecordAccess.activeDoctorOf(actor);
        if (doctor != null) {
            withPackageStep(response, lab, doctor);
        }
        return response;
    }

    private LabOrderResponse withPackageStep(LabOrderResponse response, LabOrder lab, Doctor doctor) {
        stepGuard.packageStepInfo(lab, doctor.getId(), doctor.getDepartment() == null ? null : doctor.getDepartment().getId())
                .ifPresent(response::setPackageStep);
        return response;
    }

    @Transactional(readOnly = true)
    public LabOrderResponse readByRecordCode(String code) {
        User actor = access.actor();
        LabOrder lab = labOrders.findByMedicalRecordCode(code).orElseThrow(() -> new AppException(ErrorCode.LAB_NOT_FOUND));
        View view = access.requireLabRead(actor, lab);
        return withPackageStep(MedicalRecordAccess.projectLab(labOrderService.buildResponse(lab), lab, view), lab, actor);
    }

    @Transactional(readOnly = true)
    public List<LabOrderResponse> readAll() {
        access.requireStaff(ErrorCode.LAB_FORBIDDEN);
        return labOrders.findAll().stream()
                .map(lab -> MedicalRecordAccess.projectLab(labOrderService.buildResponse(lab), lab, View.PUBLISHED))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ParamResponse> params(Integer id) {
        User actor = access.actor();
        access.requireLabRead(actor, findLab(id));
        return labOrderService.getParamsByLabOrderId(id);
    }

    /**
     * Hàng đợi của bác sĩ thực hiện. fix1: truy vấn chỉ lấy chỉ định của khoa CHƯA có người nhận hoặc do chính bác sĩ
     * nhận ({@link LabOrderRepository#findPerformerQueue}); thêm chiếu theo quyền từng dòng (cùng điều kiện với đọc chi
     * tiết) nên dòng nào không đủ điều kiện thực hiện cũng không lộ ghi chú chỉ định hay kết quả chưa công bố.
     */
    @Transactional(readOnly = true)
    public Page<LabOrderResponse> performerQueue(String keyword, LocalDate date, TestStatus status, Pageable pageable) {
        Doctor doctor = access.requireDoctor(ErrorCode.LAB_FORBIDDEN);
        if (doctor.getDepartment() == null || doctor.getDepartment().getId() == null) {
            throw new AppException(ErrorCode.LAB_FORBIDDEN);
        }
        LocalDateTime from = null, to = null;
        if (date != null) {
            from = date.atStartOfDay();
            to = date.plusDays(1).atStartOfDay();
        }
        return labOrders.findPerformerQueue(doctor.getDepartment().getId(), doctor.getId(), keyword, from, to, status,
                        HealthPlan.EXAM_FEE_CODE, pageable)
                .map(lab -> withPackageStep(projectQueueRow(labOrderService.buildResponse(lab), lab, doctor), lab, doctor));
    }

    static LabOrderResponse projectQueueRow(LabOrderResponse response, LabOrder lab, Doctor doctor) {
        if (!MedicalRecordAccess.isLabPerformerEligible(lab, doctor)) {
            response.setDiagnosis(null);
            response.setLabResultResponse(null);
        }
        return response;
    }

    /** Chỉ số kết quả: người đọc PUBLISHED chỉ thấy khi chỉ định đã HOAN_THANH (kết quả được công bố). */
    @Transactional(readOnly = true)
    public List<ResultDetailResponse> resultDetails(Integer labResultId) {
        User actor = access.actor();
        LabResult result = labResults.findById(labResultId).orElseThrow(() -> new AppException(ErrorCode.LAB_NOT_FOUND));
        LabOrder lab = result.getLabOrder();
        if (lab == null) {
            throw new AppException(ErrorCode.LAB_NOT_FOUND);
        }
        View view = access.requireLabRead(actor, lab);
        if (view == View.PUBLISHED && lab.getStatus() != TestStatus.HOAN_THANH) {
            throw new AppException(ErrorCode.LAB_NOT_FOUND);
        }
        return labResultService.getParamResults(labResultId);
    }

    // ================= writer của bác sĩ khám =================

    @Transactional
    public void create(LabOrderRequest request) {
        // LOCK-FIX-3: trạng thái bác sĩ quyết định bằng căn cứ đã khóa bên dưới, không bằng entity đã nạp
        Doctor doctor = access.requireDoctorAccount(ErrorCode.MR_FORBIDDEN);
        if (request == null || request.getRecordId() == null || request.getHealthPlanId() == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        // LOCK-FIX-2: chỉ định mới có khóa ngoại tới bác sĩ của phiếu (= người thao tác, đã kiểm dưới khóa) và dịch vụ; chi tiết
        // hóa đơn có khóa ngoại tới dịch vụ → khóa chia sẻ hai dòng đó TRƯỚC khóa phiếu (thứ tự chung), không để kiểm FK lấy
        // khóa bác sĩ/dịch vụ sau khi đã giữ phiếu (có thể chờ vòng với tạo trực tiếp và nhận chỉ định).
        // LOCK-FIX-3: dùng kết quả căn cứ — bác sĩ phải còn và đang hoạt động, kiểm trước khóa phiếu và trước mọi ghi.
        MedicalRecordAccess.requireActive(locks.doctorBasis(doctor.getId()).orElse(null), ErrorCode.MR_FORBIDDEN);
        Optional<RowLocks.ServiceBasis> service = locks.serviceBasis(request.getHealthPlanId());
        // MW-LAB-DUPLICATE-1: thành phần TRỰC TIẾP của dịch vụ được chọn (nếu là gói), đọc khóa chia sẻ hiện hành sau khóa
        // dịch vụ và TRƯỚC khóa phiếu (cùng chiều dịch vụ → dòng chi tiết gói → … của luồng tạo trực tiếp, fix3). Phí khám
        // KB001 do tầng service từ chối (EXAM_FEE_PLAN_RESERVED), không đi vào kiểm trùng.
        boolean examFee = service.map(RowLocks.ServiceBasis::examFee).orElse(false);
        List<Integer> requestedComponents = examFee ? List.of() : locks.lockedComponentIdsOf(request.getHealthPlanId());
        MedicalRecord record = access.lockOr404(request.getRecordId());
        MedicalRecordAccess.requireClinicalWriter(record, doctor);
        request.setId(null);
        // người thực hiện chỉ gán qua accept/updatePerformer (có kiểm bác sĩ hoạt động + đúng khoa); dashboard không gửi trường này
        request.setPerformingDoctorId(null);
        // MW-LAB-DUPLICATE-1: mỗi phiếu tối đa một chỉ định cho một dịch vụ (mọi trạng thái, kể cả HOAN_THANH/HUY_BO). Kiểm
        // bằng đọc khóa hiện hành SAU khóa phiếu và TRƯỚC khi ghi chỉ định/dòng phí: yêu cầu thứ hai cùng phiếu–dịch vụ chờ ở
        // khóa phiếu rồi thấy chỉ định đã commit → 409.
        if (!examFee) {
            requireNoDuplicateService(record, request.getHealthPlanId(), requestedComponents);
        }
        // LOCK-FIX-1: tạo chỉ định cộng tổng hóa đơn của phiếu → khóa + đọc hiện hành hóa đơn (phiếu → hóa đơn)
        locks.invoiceOfRecord(record.getId());
        labOrderService.createLabOrder(request);
    }

    /**
     * Tập dịch vụ của yêu cầu = dịch vụ được chọn ∪ thành phần trực tiếp của nó; tập đã có trên phiếu = dịch vụ gốc của phiếu
     * ∪ dịch vụ của MỌI chỉ định (đọc khóa) ∪ thành phần trực tiếp của chỉ định là gói. Giao khác rỗng hoặc thành phần lặp
     * trong chính yêu cầu → 409 {@code LAB_409_DUPLICATE}, chưa ghi gì. Thành phần của gói đã có chỉ định dùng đọc thường
     * (danh mục không đổi trong lệnh khám).
     */
    private void requireNoDuplicateService(MedicalRecord record, Integer serviceId, List<Integer> components) {
        Set<Integer> requested = new HashSet<>();
        requested.add(serviceId);
        for (Integer component : components) {
            if (component != null && !requested.add(component)) {
                throw new AppException(ErrorCode.LAB_DUPLICATE);   // thành phần lặp hoặc chính gói tự chứa mình
            }
        }
        Set<Integer> existing = new HashSet<>();
        if (record.getHealthPlan() != null && record.getHealthPlan().getId() != null) {
            existing.add(record.getHealthPlan().getId());
        }
        for (LabOrder lab : locks.labsOfRecord(record.getId())) {
            HealthPlan plan = lab.getHealthPlan();
            if (plan == null || plan.getId() == null) {
                continue;
            }
            existing.add(plan.getId());
            if (plan.getType() == HealthPlan.ServiceType.DICH_VU) {
                existing.addAll(locks.componentIdsOf(plan.getId()));
            }
        }
        if (requested.stream().anyMatch(existing::contains)) {
            throw new AppException(ErrorCode.LAB_DUPLICATE);
        }
    }

    /** Xóa chỉ định chưa bắt đầu; giữ quy tắc tiền hiện có (không xóa dòng đã thu) và chặn phí khám/thành phần gói. */
    @Transactional
    public void delete(Integer id) {
        Doctor doctor = access.requireDoctor(ErrorCode.MR_FORBIDDEN);
        Locked locked = lockLab(id);
        MedicalRecordAccess.requireClinicalWriter(locked.record(), doctor);
        LabOrder lab = locked.lab();
        stepGuard.requireDeletable(lab.getId());
        if (HealthPlan.isExamFee(lab.getHealthPlan())) {
            throw new AppException(ErrorCode.LAB_PACKAGE_ITEM);
        }
        if (lab.getStatus() != TestStatus.CHO_THUC_HIEN) {
            throw new AppException(ErrorCode.LAB_STATE);
        }
        // LOCK-FIX-1: xóa chỉ định trừ tổng hóa đơn của phiếu → khóa + đọc hiện hành hóa đơn (phiếu → chỉ định → hóa đơn)
        // MW-LAB-DUPLICATE-1: đối soát chỉ định ↔ dòng phí cần bản hiện hành của MỌI chỉ định của phiếu và MỌI dòng phí của
        // hóa đơn → đọc khóa chúng theo thứ tự phiếu → chỉ định → hóa đơn → dòng phí; service từ chối (409) trước khi ghi.
        // fix1: service nhận CHÍNH các bản ghi vừa khóa (không đọc lại bằng truy vấn thường/collection của hóa đơn).
        List<LabOrder> lockedLabs = locks.labsOfRecord(locked.record().getId());
        Invoice invoice = locks.invoiceOfRecord(locked.record().getId()).orElse(null);
        List<InvoiceDetail> lockedLines = invoice == null ? List.of() : locks.invoiceLines(invoice.getId());
        labOrderService.delete(lab, lockedLabs, invoice, lockedLines);
    }

    // ================= writer của bác sĩ thực hiện =================

    /** Nhận thực hiện: CHO_THUC_HIEN → DANG_THUC_HIEN, gán người thực hiện; gửi lặp của chính người nhận là no-op. */
    @Transactional
    public LabOrderResponse accept(Integer id) {
        // LOCK-FIX-3: trạng thái bác sĩ quyết định bằng căn cứ đã khóa `me`, không bằng entity đã nạp
        Doctor doctor = access.requireDoctorAccount(ErrorCode.LAB_FORBIDDEN);
        // LOCK-FIX-2: căn cứ quyền (khoa/hoạt động của bác sĩ; dịch vụ → phòng → khoa của chỉ định) đọc khóa chia sẻ hiện
        // hành trước khóa phiếu/chỉ định; khóa bác sĩ cũng là khóa FK cần khi gán người thực hiện.
        Integer routedService = locks.serviceIdOfLab(id).orElse(null);
        RowLocks.DoctorBasis me = locks.doctorBasis(doctor.getId()).orElse(null);
        RowLocks.ServiceBasis service = routedService == null ? null : locks.serviceBasis(routedService).orElse(null);
        Locked locked = lockLab(id);
        MedicalRecordAccess.requireRoutedService(locked.lab().getHealthPlan(), routedService);
        MedicalRecordAccess.requireActiveRecord(locked.record());
        MedicalRecordAccess.requireActive(me, ErrorCode.LAB_FORBIDDEN);
        LabOrder lab = locked.lab();
        stepGuard.requireLabMayProceed(locked.record().getId(), lab.getId());
        if (service != null && service.examFee()) {
            throw new AppException(ErrorCode.LAB_STATE);
        }
        // D8-PKG-STEP-ACCESS: chỉ định gắn bước gói dùng đúng quy tắc phòng/phân công của API bước; còn lại quy tắc cũ
        boolean eligible = stepGuard.packageLabAllowed(lab, doctor.getId(), me == null ? null : me.departmentId())
                .orElseGet(() -> MedicalRecordAccess.isLabPerformerEligible(lab, me, service));
        if (!eligible) {
            throw new AppException(lab.getPerformingDoctor() != null ? ErrorCode.LAB_TAKEN : ErrorCode.LAB_FORBIDDEN);
        }
        // D8-PKG-REVIEW3B-FIX2: cùng một logic nhận với API bước (PackageStepGuard.acceptLab)
        switch (com.dcm.demo.service.pkg.PackageStepGuard.acceptLab(lab, doctor, LocalDateTime.now())) {
            case CHANGED -> {
                labOrders.save(lab);
                stepGuard.labAccepted(lab.getId(), doctor.getUser() == null ? null : doctor.getUser().getId());
            }
            case ALREADY -> {
            }
            default -> throw new AppException(ErrorCode.LAB_STATE);
        }
        return labOrderService.buildResponse(lab);
    }

    /** Chuyển trạng thái hợp lệ: DANG_THUC_HIEN → CHO_KET_QUA (tạo phiếu kết quả); CHO_KET_QUA → HOAN_THANH. */
    @Transactional
    public void updateStatus(Integer id, TestStatus target) {
        if (target == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        Doctor doctor = access.requireDoctor(ErrorCode.LAB_FORBIDDEN);
        LabOrder lab = lockedForPerformer(id, doctor);
        if (lab.getStatus() == target) {
            return;
        }
        stepGuard.requireLabMayProceed(lab.getMedicalRecord().getId(), lab.getId());
        boolean hasResult = locks.resultOfLab(id).isPresent();
        if (lab.getStatus() == TestStatus.DANG_THUC_HIEN && target == TestStatus.CHO_KET_QUA) {
            if (hasResult) {
                throw new AppException(ErrorCode.LAB_RESULT_EXISTS);
            }
            labProcessingService.processUpdateStatusLab(id, TestStatus.CHO_KET_QUA);
            return;
        }
        if (lab.getStatus() == TestStatus.CHO_KET_QUA && target == TestStatus.HOAN_THANH && hasResult) {
            // D8-PKG-LABCLOSE: cùng quy tắc với PUT /complete — phiếu kết quả phải có đủ giá trị chỉ số trước khi HOAN_THANH
            LabResultCompleteness.requireFilled(locks.resultOfLab(id).orElseThrow(() -> new AppException(ErrorCode.LAB_STATE)));
            labOrderService.updateStatus(id, TestStatus.HOAN_THANH);
            stepGuard.labFinished(id, doctor.getUser() == null ? null : doctor.getUser().getId());
            return;
        }
        throw new AppException(ErrorCode.LAB_STATE);
    }

    @Transactional
    public void complete(ParamRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.LAB_FORBIDDEN);
        if (request == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        LabOrder lab = lockedForPerformer(request.getLabOrderId(), doctor);
        stepGuard.requireLabMayProceed(lab.getMedicalRecord().getId(), lab.getId());
        if (locks.resultOfLab(lab.getId()).isEmpty()
                || !(lab.getStatus() == TestStatus.CHO_KET_QUA || lab.getStatus() == TestStatus.HOAN_THANH)) {
            throw new AppException(ErrorCode.LAB_STATE);
        }
        labProcessingService.completeLabOrder(request);
        if (labOrders.findById(lab.getId()).map(l -> l.getStatus() == TestStatus.HOAN_THANH).orElse(false)) {
            stepGuard.labFinished(lab.getId(), doctor.getUser() == null ? null : doctor.getUser().getId());
        }
    }

    /** Đổi bác sĩ thực hiện khi chỉ định chưa bắt đầu: bác sĩ khám phiếu hoặc bác sĩ đủ điều kiện thực hiện; đúng khoa. */
    @Transactional
    public void updatePerformer(LabOrderRequest request) {
        // LOCK-FIX-3: trạng thái của người thao tác và người đích quyết định bằng căn cứ đã khóa `bases`, không bằng entity
        Doctor doctor = access.requireDoctorAccount(ErrorCode.LAB_FORBIDDEN);
        if (request == null || request.getId() == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        // LOCK-FIX-2: căn cứ của người thao tác và người thực hiện ĐÍCH (id tăng dần), rồi dịch vụ → phòng của chỉ định, đọc
        // khóa chia sẻ trước khóa phiếu/chỉ định; khóa người đích cũng là khóa FK cần khi gán.
        Integer routedService = locks.serviceIdOfLab(request.getId()).orElse(null);
        java.util.List<Integer> doctorIds = new java.util.ArrayList<>(java.util.List.of(doctor.getId()));
        if (request.getPerformingDoctorId() != null) {
            doctorIds.add(request.getPerformingDoctorId());
        }
        java.util.Map<Integer, RowLocks.DoctorBasis> bases = locks.doctorBases(doctorIds);
        RowLocks.ServiceBasis service = routedService == null ? null : locks.serviceBasis(routedService).orElse(null);
        Locked locked = lockLab(request.getId());
        MedicalRecordAccess.requireRoutedService(locked.lab().getHealthPlan(), routedService);
        MedicalRecordAccess.requireActiveRecord(locked.record());
        // LOCK-FIX-3: người thao tác phải còn hoạt động theo căn cứ đã khóa TRƯỚC nhánh "được phân công", nhánh no-op và ghi
        MedicalRecordAccess.requireActive(bases.get(doctor.getId()), ErrorCode.LAB_FORBIDDEN);
        LabOrder lab = locked.lab();
        if (!MedicalRecordAccess.isAssigned(locked.record(), doctor)
                && !MedicalRecordAccess.isLabPerformerEligible(lab, bases.get(doctor.getId()), service)) {
            throw new AppException(ErrorCode.LAB_FORBIDDEN);
        }
        if (lab.getStatus() != TestStatus.CHO_THUC_HIEN) {
            throw new AppException(ErrorCode.LAB_STATE);
        }
        if (request.getPerformingDoctorId() == null) {
            return;
        }
        // LOCK-FIX-3: tồn tại + tài khoản (User) của người đích từ entity; trạng thái bác sĩ CHỈ từ căn cứ đã khóa
        Doctor target = MedicalRecordAccess.requireDoctorAccountOf(
                doctors.findById(request.getPerformingDoctorId()).orElse(null), ErrorCode.MR_DOCTOR_INVALID);
        RowLocks.DoctorBasis targetBasis = MedicalRecordAccess.requireActive(bases.get(target.getId()), ErrorCode.MR_DOCTOR_INVALID);
        Integer serviceDepartment = MedicalRecordAccess.departmentIdOf(service);
        if (serviceDepartment != null && !serviceDepartment.equals(targetBasis.departmentId())) {
            throw new AppException(ErrorCode.MR_DOCTOR_DEPARTMENT);
        }
        labOrderService.updateLabOrder(request);
    }

    @Transactional
    public LabResultResponse createResult(LabResultRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.LAB_FORBIDDEN);
        if (request == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        LabOrder lab = lockedForPerformer(request.getLabOrderId(), doctor);
        if (locks.resultOfLab(lab.getId()).isPresent()) {
            throw new AppException(ErrorCode.LAB_RESULT_EXISTS);
        }
        if (!(lab.getStatus() == TestStatus.DANG_THUC_HIEN || lab.getStatus() == TestStatus.CHO_KET_QUA)) {
            throw new AppException(ErrorCode.LAB_STATE);
        }
        request.setId(null);
        return labResultService.createResult(request);
    }

    @Transactional
    public LabResultResponse updateResult(LabResultRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.LAB_FORBIDDEN);
        if (request == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        LabOrder lab = lockedForPerformer(request.getLabOrderId(), doctor);
        Optional<LabResult> result = locks.resultOfLab(lab.getId());
        if (result.isEmpty() || !RESULT_EDITABLE.contains(lab.getStatus())) {
            throw new AppException(ErrorCode.LAB_STATE);
        }
        // service đọc labOrder.getLabResult(); đồng bộ liên kết ngược với bản đọc khóa (không ghi cột nào)
        lab.setLabResult(result.get());
        return labResultService.updateResult(request);
    }

    /** Sửa một chỉ số: chỉ định lấy từ chỉ số đang lưu (chỉ số → phiếu kết quả → chỉ định → phiếu khám). */
    @Transactional
    public void updateResultDetail(ResultDetailRequest request) {
        Doctor doctor = access.requireDoctor(ErrorCode.LAB_FORBIDDEN);
        if (request == null || request.getId() == null) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        Integer labId = locks.labIdOfResultDetail(request.getId())
                .orElseThrow(() -> new AppException(ErrorCode.LAB_NOT_FOUND));
        LabOrder lab = lockedForPerformer(labId, doctor);
        LabResultDetail detail = locks.resultDetail(request.getId());
        LabResult current = locks.resultOfLab(labId).orElse(null);
        if (detail == null || current == null || detail.getLabResult() == null
                || !Objects.equals(detail.getLabResult().getId(), current.getId())) {
            throw new AppException(ErrorCode.LAB_NOT_FOUND);
        }
        if (!(lab.getStatus() == TestStatus.CHO_KET_QUA || lab.getStatus() == TestStatus.HOAN_THANH)) {
            throw new AppException(ErrorCode.LAB_STATE);
        }
        labResultService.updateResultDetails(request);
    }

    // ================= tiện ích =================

    private LabOrder findLab(Integer id) {
        if (id == null) {
            throw new AppException(ErrorCode.LAB_NOT_FOUND);
        }
        return labOrders.findById(id).orElseThrow(() -> new AppException(ErrorCode.LAB_NOT_FOUND));
    }

    /** Định tuyến bằng projection → khóa phiếu → đọc khóa chỉ định; chỉ định phải còn thuộc đúng phiếu đã khóa. */
    private Locked lockLab(Integer labId) {
        Integer recordId = locks.recordIdOfLab(labId).orElseThrow(() -> new AppException(ErrorCode.LAB_NOT_FOUND));
        MedicalRecord record = access.lockOr404(recordId);
        LabOrder lab = locks.lab(labId);
        if (lab == null || lab.getMedicalRecord() == null || !Objects.equals(lab.getMedicalRecord().getId(), recordId)) {
            throw new AppException(ErrorCode.LAB_NOT_FOUND);
        }
        return new Locked(record, lab);
    }

    /** Khóa phiếu cha; phiếu còn đang xử lý; người thao tác đúng là bác sĩ thực hiện đã nhận chỉ định (bản đọc sau khóa). */
    private LabOrder lockedForPerformer(Integer labId, Doctor doctor) {
        Locked locked = lockLab(labId);
        MedicalRecordAccess.requireActiveRecord(locked.record());
        if (!MedicalRecordAccess.isLabPerformer(locked.lab(), doctor)) {
            throw new AppException(ErrorCode.LAB_FORBIDDEN);
        }
        return locked.lab();
    }
}
