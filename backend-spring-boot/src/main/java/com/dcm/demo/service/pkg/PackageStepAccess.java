package com.dcm.demo.service.pkg;

import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.service.pkg.PackageStore.DoctorInfo;
import com.dcm.demo.service.pkg.PackageStore.ProgressRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * D8-PKG-STEP-ACCESS: MỘT nơi quyết định quyền thao tác từng bước của phiếu gói, dùng chung cho API bước
 * ({@link PackageStepCommand}), API xét nghiệm (nhận chỉ định gắn bước, qua {@link PackageStepGuard#packageLabAllowed}) và
 * quyền hiển thị cho dashboard ({@link #decorate}). Quy tắc theo PHÒNG hoặc PHÂN CÔNG:
 * <ul>
 *   <li>XET_NGHIEM: chỉ định ĐÃ có người thực hiện → chỉ người đó (ADMIN: qua API bước); chưa có → bác sĩ cùng khoa với PHÒNG
 *       của bước (nhiều phòng cùng khoa đều được; khoa khác bị chặn) VÀ không bị phân bổ ({@code phan_bo_bac_si}) sang nhóm nhân
 *       lực khác ở khung giờ dự kiến của bước ({@link PackageStore.Allocation#ELSEWHERE} → từ chối ngay).</li>
 *   <li>KHAM/KET_LUAN: phiếu đã giao → chỉ bác sĩ được giao; chưa giao → chỉ START bước KHAM bởi bác sĩ cùng khoa với phòng gói
 *       (nhận phiếu), cũng không bị phân bổ sang nhóm nhân lực khác của bước.</li>
 *   <li>TIEP_NHAN, SINH_HIEU, bỏ qua bước không bắt buộc: LE_TAN, BAC_SI, ADMIN.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class PackageStepAccess {
    public record Decision(ErrorCode denied, boolean claim) {
        static Decision ok() {
            return new Decision(null, false);
        }

        static Decision claiming() {
            return new Decision(null, true);
        }

        static Decision refuse() {
            return new Decision(ErrorCode.STEP_FORBIDDEN, false);
        }
    }

    private final PackageStore store;
    private final LabOrderRepository labOrders;
    private final MedicalRecordRepository records;

    /** Quy tắc phòng/phân công của chỉ định gắn bước (dùng chung API bước và API xét nghiệm). */
    public static boolean labOperable(Integer performerDoctorId, Integer doctorId, Integer roomDepartment, Integer doctorDepartment,
                                      PackageStore.Allocation allocation) {
        if (performerDoctorId != null) {
            return Objects.equals(performerDoctorId, doctorId);
        }
        return roomDepartment != null && roomDepartment.equals(doctorDepartment) && allocation != PackageStore.Allocation.ELSEWHERE;
    }

    /** Dùng cho API xét nghiệm: tính phân bổ từ dòng tiến trình của chỉ định (chỉ tra DB khi chỉ định chưa có người nhận). */
    public static boolean labOperable(PackageStore store, ProgressRow row, Integer performerDoctorId, Integer doctorId, Integer doctorDepartment) {
        PackageStore.Allocation allocation = performerDoctorId == null ? store.allocationOf(row, doctorId) : PackageStore.Allocation.UNKNOWN;
        return labOperable(performerDoctorId, doctorId, store.departmentOfRoomResource(row.roomResourceId()).orElse(null), doctorDepartment,
                allocation);
    }

    public Decision decide(User actor, DoctorInfo doctor, PackageStepCommand.Action action, ProgressRow row, MedicalRecord record,
                           LabOrder lab) {
        User.Role role = actor.getRole();
        if (role == User.Role.ADMIN) {
            // D8-PKG-REVIEW3B-FIX2: nhận bước xét nghiệm = nhận chỉ định (gán bác sĩ thực hiện) → chỉ bác sĩ; ADMIN không nhận hộ
            return action == PackageStepCommand.Action.START && "XET_NGHIEM".equals(row.type()) ? Decision.refuse() : Decision.ok();
        }
        if (role != User.Role.LE_TAN && role != User.Role.BAC_SI) {
            return Decision.refuse();
        }
        if (action == PackageStepCommand.Action.SKIP) {
            return Decision.ok();
        }
        switch (row.type()) {
            case "TIEP_NHAN", "SINH_HIEU" -> {
                return Decision.ok();
            }
            case "XET_NGHIEM" -> {
                if (role != User.Role.BAC_SI || doctor == null) {
                    return Decision.refuse();
                }
                Integer performer = lab == null || lab.getPerformingDoctor() == null ? null : lab.getPerformingDoctor().getId();
                return labOperable(store, row, performer, doctor.id(), doctor.departmentId()) ? Decision.ok() : Decision.refuse();
            }
            default -> { // KHAM, KET_LUAN
                if (role != User.Role.BAC_SI || doctor == null) {
                    return Decision.refuse();
                }
                if (record.getDoctor() != null) {
                    return Objects.equals(record.getDoctor().getId(), doctor.id()) ? Decision.ok() : Decision.refuse();
                }
                Integer packageId = record.getHealthPlan() == null ? null : record.getHealthPlan().getId();
                Optional<Integer> department = packageId == null ? Optional.empty() : store.departmentOfService(packageId);
                if ("KHAM".equals(row.type()) && action == PackageStepCommand.Action.START && department.isPresent()
                        && Objects.equals(department.get(), doctor.departmentId())
                        && store.allocationOf(row, doctor.id()) != PackageStore.Allocation.ELSEWHERE) {
                    return Decision.claiming();
                }
                return Decision.refuse();
            }
        }
    }

    /** Quyền đọc kết quả tổng hợp (hợp đồng D8_PKG_STEP_FLOW_CONTRACT.md mục 4). */
    public boolean canReadLabSummary(User actor, DoctorInfo doctor, MedicalRecord record, boolean labsDone) {
        if (actor.getRole() == User.Role.ADMIN) {
            return true;
        }
        if (actor.getRole() != User.Role.BAC_SI || doctor == null) {
            return false;
        }
        if (record.getDoctor() != null) {
            return Objects.equals(record.getDoctor().getId(), doctor.id());
        }
        Integer packageId = record.getHealthPlan() == null ? null : record.getHealthPlan().getId();
        boolean sameDepartment = packageId != null
                && store.departmentOfService(packageId).map(d -> Objects.equals(d, doctor.departmentId())).orElse(false);
        return sameDepartment && labsDone;
    }

    /**
     * Gắn QUYỀN THEO TỪNG BƯỚC của người đang xem vào phản hồi (dashboard dùng để bật/tắt nút): {@code permissions} của mỗi
     * bước, {@code conclusion} (bước kết luận duy nhất), {@code conclusionStepId}, {@code labSummaryReadable}. Chỉ đọc.
     */
    public void decorate(ReceptionResponse response, User actor) {
        if (response == null || response.getSteps() == null || response.getSteps().isEmpty() || response.getRecordId() == null) {
            return;
        }
        MedicalRecord record = records.findById(response.getRecordId()).orElse(null);
        if (record == null) {
            return;
        }
        List<ProgressRow> rows = store.progressOf(record.getId());
        Map<Integer, LabOrder> labs = labOrders.findAllById(rows.stream().map(ProgressRow::labOrderId).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(LabOrder::getId, l -> l));
        DoctorInfo doctor = actor.getRole() == User.Role.BAC_SI
                ? store.doctorOfUser(actor.getId()).filter(DoctorInfo::active).orElse(null) : null;
        Optional<ProgressRow> conclusion = ConclusionStep.ofProgress(rows);
        boolean open = record.getStatus() != MedicalRecord.RecordStatus.HOAN_THANH && record.getStatus() != MedicalRecord.RecordStatus.HUY;
        boolean labsDone = rows.stream().filter(p -> "XET_NGHIEM".equals(p.type()) && p.required()).allMatch(PackageStepGuard::isFinished);
        boolean labsTerminal = labs.values().stream().allMatch(l -> l.getStatus() == LabOrder.TestStatus.HOAN_THANH
                || l.getStatus() == LabOrder.TestStatus.HUY_BO);
        response.setConclusionStepId(conclusion.map(ProgressRow::stepId).orElse(null));
        response.setLabSummaryReadable(canReadLabSummary(actor, doctor, record, labsDone));
        for (ReceptionResponse.StepView view : response.getSteps()) {
            ProgressRow row = rows.stream().filter(p -> Objects.equals(p.stepId(), view.getStepId())).findFirst().orElse(null);
            if (row == null) {
                continue;
            }
            boolean isConclusion = conclusion.map(c -> c.id().equals(row.id())).orElse(false);
            view.setConclusion(isConclusion);
            LabOrder lab = row.labOrderId() == null ? null : labs.get(row.labOrderId());
            ReceptionResponse.StepPermissions p = new ReceptionResponse.StepPermissions();
            boolean waiting = PackageStepGuard.WAITING.equals(row.state());
            boolean running = PackageStepGuard.RUNNING.equals(row.state());
            boolean blocked = waiting && PackageStepGuard.hasBlockers(row, rows);
            boolean startable = open && waiting && !blocked && !"TIEP_NHAN".equals(row.type())
                    && decide(actor, doctor, PackageStepCommand.Action.START, row, record, lab).denied() == null;
            p.setCanStart(startable);
            p.setCanAcceptLab(open && lab != null && lab.getStatus() == LabOrder.TestStatus.CHO_THUC_HIEN && !blocked
                    && (waiting || running) && actor.getRole() == User.Role.BAC_SI
                    && decide(actor, doctor, PackageStepCommand.Action.START, row, record, lab).denied() == null);
            p.setCanComplete(open && running && !isConclusion
                    && decide(actor, doctor, PackageStepCommand.Action.COMPLETE, row, record, lab).denied() == null
                    && (lab == null || lab.getStatus() == LabOrder.TestStatus.HOAN_THANH || lab.getStatus() == LabOrder.TestStatus.HUY_BO));
            p.setCanSkip(open && !row.required() && !isConclusion && (waiting || running)
                    && decide(actor, doctor, PackageStepCommand.Action.SKIP, row, record, lab).denied() == null);
            p.setCanConclude(open && isConclusion && running && actor.getRole() == User.Role.BAC_SI && doctor != null
                    && record.getDoctor() != null && Objects.equals(record.getDoctor().getId(), doctor.id()) && labsTerminal
                    && rows.stream().noneMatch(o -> o.required() && !o.id().equals(row.id()) && !PackageStepGuard.isDone(o)));
            if (blocked) {
                p.setReason(ErrorCode.STEP_ORDER.getCode());
            } else if (!p.getCanStart() && !p.getCanAcceptLab() && !p.getCanComplete() && !p.getCanSkip() && !p.getCanConclude()
                    && open && !PackageStepGuard.isFinished(row)
                    && decide(actor, doctor, waiting ? PackageStepCommand.Action.START : PackageStepCommand.Action.COMPLETE, row, record, lab).denied() != null) {
                p.setReason(ErrorCode.STEP_FORBIDDEN.getCode());
            }
            view.setPermissions(p);
        }
    }
}
