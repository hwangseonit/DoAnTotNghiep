package com.dcm.demo.service.pkg;

import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.BookingTransactions;
import com.dcm.demo.service.medical.RowLocks;
import com.dcm.demo.service.pkg.PackageStore.DoctorInfo;
import com.dcm.demo.service.pkg.PackageStore.ProgressRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Lệnh bước của phiếu gói (hợp đồng D8-PKG mục 10, 11): {@code start | complete | skip}. Một giao dịch BookingTransactions;
 * thứ tự khóa phiếu → các dòng tiến trình (id tăng dần) → chỉ định liên quan. Kiểm theo thứ tự: quyền → expectedVersion
 * (STEP_409_STALE) → trạng thái (STEP_409_STATE) → tiên quyết (STEP_409_ORDER); mọi kiểm xong trước lần ghi đầu tiên.
 * <ul>
 *   <li>SINH_HIEU: LE_TAN, BAC_SI, ADMIN. XET_NGHIEM: ADMIN, bác sĩ cùng khoa với phòng của bước hoặc người thực hiện chỉ
 *       định; hoàn thành đòi chỉ định đã kết thúc. KHAM/KET_LUAN: ADMIN, bác sĩ được phân công; bắt đầu KHAM khi phiếu chưa có
 *       bác sĩ = nhận phiếu (bác sĩ cùng khoa phòng gói), phiếu CHO_KHAM → DANG_KHAM (M7). TIEP_NHAN đã xong lúc tiếp nhận.</li>
 *   <li>Bỏ qua: LE_TAN, BAC_SI, ADMIN; chỉ bước không bắt buộc, phải có lý do; bỏ qua bước xét nghiệm hủy chỉ định chưa bắt đầu.</li>
 *   <li>BENH_NHAN và vai trò khác: STEP_403_FORBIDDEN.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class PackageStepCommand {
    public enum Action { START, COMPLETE, SKIP }

    private final BookingActorResolver actorResolver;
    private final PackageStore store;
    private final RowLocks locks;
    private final MedicalRecordRepository records;
    private final LabOrderRepository labOrders;
    private final DoctorRepository doctors;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final PackageStepAccess access;
    /** D8-PKG-STEPS-SIMPLE: sự kiện WebSocket sau commit (không bắt buộc). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PackageStepEvents events;

    public ReceptionResponse.StepView execute(Integer recordId, Integer stepId, Action action, String note, Integer expectedVersion) {
        return BookingTransactions.run(transactionManager, "package-step",
                () -> executeInTransaction(recordId, stepId, action, note, expectedVersion));
    }

    private ReceptionResponse.StepView executeInTransaction(Integer recordId, Integer stepId, Action action, String note,
                                                          Integer expectedVersion) {
        User actor = actorResolver.requireActor();
        User.Role role = actor.getRole();
        if (role != User.Role.LE_TAN && role != User.Role.BAC_SI && role != User.Role.ADMIN) {
            throw new AppException(ErrorCode.STEP_FORBIDDEN);
        }
        if (recordId == null || stepId == null || action == null) {
            throw new AppException(ErrorCode.STEP_NOT_FOUND);
        }
        if (role == User.Role.BAC_SI && action == Action.START) {
            // D8-PKG-REVIEW3B-FIX2: như LabWorkflow.accept — khóa chia sẻ dòng bác sĩ (khóa FK khi gán người thực hiện chỉ định)
            // TRƯỚC khóa phiếu → dòng tiến trình → chỉ định
            store.doctorOfUser(actor.getId()).ifPresent(d -> locks.doctorBasis(d.id()));
        }
        MedicalRecord record = locks.record(recordId);
        if (record == null) {
            throw new AppException(ErrorCode.STEP_NOT_FOUND);
        }
        List<ProgressRow> all = store.lockProgressOf(recordId);
        ProgressRow row = all.stream().filter(p -> Objects.equals(p.stepId(), stepId)).findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.STEP_NOT_FOUND));
        DoctorInfo doctor = role == User.Role.BAC_SI ? store.doctorOfUser(actor.getId()).filter(DoctorInfo::active)
                .orElseThrow(() -> new AppException(ErrorCode.STEP_FORBIDDEN)) : null;
        LabOrder lab = row.labOrderId() == null ? null : locks.lab(row.labOrderId());

        PackageStepAccess.Decision decision = access.decide(actor, doctor, action, row, record, lab);
        if (decision.denied() != null) {
            throw new AppException(decision.denied());
        }
        boolean claim = decision.claim();
        if (claim) {
            requireAllocatedToStepGroup(record, row, doctor);
        }
        if (expectedVersion == null || expectedVersion != row.version()) {
            throw new AppException(ErrorCode.STEP_STALE);
        }
        if (record.getStatus() == MedicalRecord.RecordStatus.HOAN_THANH || record.getStatus() == MedicalRecord.RecordStatus.HUY) {
            throw new AppException(ErrorCode.STEP_STATE);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        switch (action) {
            case START -> {
                if (!PackageStepGuard.WAITING.equals(row.state()) || "TIEP_NHAN".equals(row.type())) {
                    throw new AppException(ErrorCode.STEP_STATE);
                }
                if (!PackageStepGuard.blockers(row, all).isEmpty()) {
                    throw new AppException(ErrorCode.STEP_ORDER);
                }
                if ("KHAM".equals(row.type())) {
                    startExamination(record, claim ? doctor : null);
                }
                if ("XET_NGHIEM".equals(row.type()) && lab != null) {
                    // D8-PKG-REVIEW3B-FIX2: bắt đầu bước xét nghiệm = nhận chỉ định cùng giao dịch, cùng logic với API xét nghiệm:
                    // người thực hiện trên tiến trình (tài khoản) và trên chỉ định (bác sĩ của tài khoản đó) luôn khớp
                    Doctor performer = doctors.findById(doctor.id()).orElseThrow(() -> new AppException(ErrorCode.STEP_FORBIDDEN));
                    switch (PackageStepGuard.acceptLab(lab, performer, now)) {
                        case CHANGED -> labOrders.save(lab);
                        case ALREADY -> {
                        }
                        default -> throw new AppException(ErrorCode.STEP_STATE);
                    }
                }
                store.updateProgress(row.id(), row.version(), PackageStepGuard.RUNNING, actor.getId(), now, null, null);
            }
            case COMPLETE -> {
                // D8-PKG-STEP-ACCESS: bước kết luận duy nhất chỉ hoàn thành bằng lệnh conclude (lưu kết luận + hoàn tất phiếu)
                if (ConclusionStep.ofProgress(all).map(c -> c.id().equals(row.id())).orElse(false)) {
                    throw new AppException(ErrorCode.STEP_USE_CONCLUDE);
                }
                if (!PackageStepGuard.RUNNING.equals(row.state())) {
                    throw new AppException(ErrorCode.STEP_STATE);
                }
                if ("XET_NGHIEM".equals(row.type()) && (lab == null || !(lab.getStatus() == LabOrder.TestStatus.HOAN_THANH
                        || lab.getStatus() == LabOrder.TestStatus.HUY_BO))) {
                    throw new AppException(ErrorCode.STEP_STATE);
                }
                store.updateProgress(row.id(), row.version(), PackageStepGuard.DONE, actor.getId(), now, now, null);
            }
            case SKIP -> {
                // D8-PKG-REVIEW3: bước kết luận không bao giờ bỏ qua được, kể cả khi dữ liệu cũ ghi "không bắt buộc"
                if (row.required() || ConclusionStep.ofProgress(all).map(c -> c.id().equals(row.id())).orElse(false)) {
                    throw new AppException(ErrorCode.STEP_SKIP_REQUIRED);
                }
                if (note == null || note.isBlank()) {
                    throw new AppException(ErrorCode.STEP_SKIP_REASON_REQUIRED);
                }
                if (!PackageStepGuard.WAITING.equals(row.state()) && !PackageStepGuard.RUNNING.equals(row.state())) {
                    throw new AppException(ErrorCode.STEP_STATE);
                }
                if (lab != null) {
                    if (lab.getStatus() != LabOrder.TestStatus.CHO_THUC_HIEN) {
                        throw new AppException(ErrorCode.STEP_STATE);
                    }
                    lab.setStatus(LabOrder.TestStatus.HUY_BO);
                    labOrders.save(lab);
                }
                store.updateProgress(row.id(), row.version(), PackageStepGuard.SKIPPED, actor.getId(), now, now, note.trim());
            }
        }
        List<ProgressRow> after = store.progressOf(recordId);
        ReceptionResponse snapshot = new ReceptionResponse();
        snapshot.setRecordId(recordId);
        snapshot.setSteps(PackageReceptionCommand.stepViews(after));
        access.decorate(snapshot, actor);   // D8-PKG-REVIEW3: quyền từng bước theo người thao tác, sau lệnh
        ReceptionResponse.StepView view = snapshot.getSteps().stream()
                .filter(v -> Objects.equals(v.getStepId(), stepId)).findFirst().orElseThrow();
        if (events != null) {
            events.stepChanged(recordId, stepId, view.getOrder(), view.getType(), view.getState(), view.getVersion());
        }
        return view;
    }

    /**
     * Bác sĩ nhận phiếu (bắt đầu KHAM khi phiếu chưa có bác sĩ) phải thuộc nhóm đã giữ cho khung của bước: ở MỌI khung giữ
     * nhóm của bước, bác sĩ đang được phân bổ đúng nhóm đó. Dòng giữ chỗ đã theo nguồn lực sau điều chỉnh của admin. Bước không
     * có dòng giữ nhóm (phiên bản cũ không có nhóm) giữ quy tắc theo khoa.
     */
    private void requireAllocatedToStepGroup(MedicalRecord record, ProgressRow row, DoctorInfo doctor) {
        Integer appointmentId = record.getAppointment() == null ? null : record.getAppointment().getId();
        if (appointmentId == null) {
            return;
        }
        for (PackageStore.HoldRow hold : store.staffHoldsOfStep(appointmentId, row.stepId())) {
            boolean allocated = store.findAllocation(doctor.id(), hold.date(), hold.bucket())
                    .map(a -> Objects.equals(a.resourceId(), hold.resourceId())).orElse(false);
            if (!allocated) {
                throw new AppException(ErrorCode.STEP_FORBIDDEN);
            }
        }
    }

    /** M7: bắt đầu KHAM → phiếu CHO_KHAM sang DANG_KHAM; nhận phiếu chưa có bác sĩ thì gán bác sĩ. */
    private void startExamination(MedicalRecord record, DoctorInfo claimer) {
        if (claimer != null && record.getDoctor() == null) {
            Doctor doctor = doctors.findById(claimer.id()).orElseThrow(() -> new AppException(ErrorCode.STEP_FORBIDDEN));
            record.setDoctor(doctor);
        }
        if (record.getStatus() == MedicalRecord.RecordStatus.CHO_KHAM) {
            record.setStatus(MedicalRecord.RecordStatus.DANG_KHAM);
        }
        records.save(record);
    }
}
