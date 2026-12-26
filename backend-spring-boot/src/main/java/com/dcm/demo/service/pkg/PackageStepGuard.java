package com.dcm.demo.service.pkg;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.service.pkg.PackageStore.ProgressRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Điểm kiểm bước DUY NHẤT của gói (hợp đồng D8-PKG mục 10.1, 10.3), dùng chung cho API bước và API xét nghiệm hiện có.
 * Mọi hàm chạy trong transaction của caller, SAU khi caller đã khóa dòng phiếu (phiếu luôn được khóa đầu tiên nên mọi lệnh
 * trên cùng phiếu tuần tự hóa ở khóa phiếu); hàm khóa thêm các dòng tiến trình của phiếu theo id tăng dần rồi mới quyết định.
 * Chỉ định/phiếu không thuộc gói (không có dòng tiến trình) đi qua không bị ảnh hưởng.
 */
@Component
@RequiredArgsConstructor
public class PackageStepGuard {
    static final String DONE = "HOAN_THANH";
    static final String SKIPPED = "BO_QUA";
    static final String WAITING = "CHO";
    static final String RUNNING = "DANG_THUC_HIEN";

    private final PackageStore store;
    private final Clock clock;
    /** Cờ D8-PKG (mặc định TẮT): tắt thì không chạm bảng/cột V2, backend chạy được trên schema chưa áp migration. */
    @org.springframework.beans.factory.annotation.Value("${pk.d8pkg.enabled:false}")
    private boolean d8pkgEnabled;
    /** D8-PKG-STEPS-SIMPLE: sự kiện WebSocket sau commit (không bắt buộc: thiếu bean thì bỏ qua). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PackageStepEvents events;

    /** Phiếu gói nhận qua bước KHAM để kiểm phân bổ, kể cả khi thiếu dòng tiến trình. Caller đã khóa phiếu. */
    public void requireLegacyStartAllowed(MedicalRecord record) {
        // chỉ lịch gói theo luồng SUẤT D8 (có suất) phải qua bước; gói đặt như dịch vụ thường nhận phiếu theo luồng khám chung
        if (d8pkgEnabled && (store.hasProgress(record.getId()) || (record.getAppointment() != null
                && store.packageInfoOfAppointment(record.getAppointment().getId())
                .filter(i -> i.versionId() != null && i.slotId() != null).isPresent()))) {
            throw new AppException(ErrorCode.MR_USE_ACTION);
        }
    }


    /** Tiên quyết của bước (danh sách id bước) chưa kết thúc. */
    static List<Integer> blockers(ProgressRow row, List<ProgressRow> all) {
        Map<Integer, String> state = new HashMap<>();
        all.forEach(p -> state.put(p.stepId(), p.state()));
        if (row.prerequisites() == null || row.prerequisites().isBlank()) {
            return List.of();
        }
        return Arrays.stream(row.prerequisites().split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Integer::valueOf)
                .filter(id -> !DONE.equals(state.get(id)) && !SKIPPED.equals(state.get(id))).toList();
    }

    /** API xét nghiệm (nhận/chuyển trạng thái/hoàn thành) trên chỉ định gắn bước: tiên quyết chưa xong → STEP_409_ORDER. */
    public void requireLabMayProceed(Integer recordId, Integer labOrderId) {
        if (!d8pkgEnabled) {
            return;
        }
        Optional<ProgressRow> linked = store.progressOfLabOrder(labOrderId);
        if (linked.isEmpty()) {
            return;
        }
        List<ProgressRow> all = store.lockProgressOf(recordId);
        ProgressRow row = all.stream().filter(p -> p.id().equals(linked.get().id())).findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.STEP_NOT_FOUND));
        if (!blockers(row, all).isEmpty()) {
            throw new AppException(ErrorCode.STEP_ORDER);
        }
        if (SKIPPED.equals(row.state())) {
            throw new AppException(ErrorCode.STEP_STATE);
        }
    }

    /**
     * D8-PKG-STEP-ACCESS: quyền nhận chỉ định gắn bước theo CÙNG quy tắc phòng/phân công của API bước
     * ({@link PackageStepAccess#labOperable}): rỗng nếu chỉ định không thuộc bước gói (dùng quy tắc xét nghiệm cũ).
     */
    public Optional<Boolean> packageLabAllowed(com.dcm.demo.model.LabOrder lab, Integer doctorId, Integer doctorDepartmentId) {
        if (!d8pkgEnabled || lab == null) {
            return Optional.empty();
        }
        return store.progressOfLabOrder(lab.getId()).map(row -> PackageStepAccess.labOperable(store, row,
                lab.getPerformingDoctor() == null ? null : lab.getPerformingDoctor().getId(), doctorId, doctorDepartmentId));
    }

    /** D8-PKG-REVIEW3: thông tin/quyền bước của một chỉ định thuộc bước gói, cho API xét nghiệm (hàng đợi và chi tiết). */
    public Optional<com.dcm.demo.dto.response.LabOrderResponse.PackageStepInfo> packageStepInfo(com.dcm.demo.model.LabOrder lab,
                                                                                                Integer doctorId, Integer doctorDepartmentId) {
        if (!d8pkgEnabled || lab == null) {
            return Optional.empty();
        }
        return store.progressOfLabOrder(lab.getId()).map(row -> {
            List<ProgressRow> all = store.progressOf(row.recordId());
            boolean blocked = WAITING.equals(row.state()) && !blockers(row, all).isEmpty();
            Integer performer = lab.getPerformingDoctor() == null ? null : lab.getPerformingDoctor().getId();
            boolean operable = PackageStepAccess.labOperable(store, row, performer, doctorId, doctorDepartmentId);
            com.dcm.demo.dto.response.LabOrderResponse.PackageStepInfo info = new com.dcm.demo.dto.response.LabOrderResponse.PackageStepInfo();
            info.setRecordId(row.recordId());
            info.setStepId(row.stepId());
            info.setOrder(row.order());
            info.setState(row.state());
            info.setCanAccept(operable && !blocked && !isFinished(row) && lab.getStatus() == com.dcm.demo.model.LabOrder.TestStatus.CHO_THUC_HIEN);
            info.setCanComplete(operable && performer != null && performer.equals(doctorId) && isRunning(row)
                    && lab.getStatus() == com.dcm.demo.model.LabOrder.TestStatus.CHO_KET_QUA);
            return info;
        });
    }

    /**
     * D8-PKG-STEP-ACCESS: phiếu có dòng tiến trình (luồng bước) KHÔNG hoàn tất bằng lệnh complete cũ — dùng lệnh kết luận của
     * bước (MR_409_USE_ACTION). Phiếu không có tiến trình (phiếu cũ, khám thường) giữ đường complete như trước.
     */
    public void requireLegacyCompleteAllowed(MedicalRecord record) {
        if (d8pkgEnabled && store.hasProgress(record.getId())) {
            throw new AppException(ErrorCode.MR_USE_ACTION);
        }
    }

    public enum Acceptance { CHANGED, ALREADY, INVALID }

    /**
     * D8-PKG-REVIEW3B-FIX2: MỘT logic nhận chỉ định cho cả API xét nghiệm ({@code LabWorkflow.accept}) và API bước
     * ({@code PackageStepCommand} START bước xét nghiệm). Caller đã khóa phiếu → (dòng tiến trình) → chỉ định và đã kiểm quyền.
     * CHO_THUC_HIEN → DANG_THUC_HIEN + gán bác sĩ + mốc giờ (CHANGED, caller lưu chỉ định); đã DANG_THUC_HIEN do chính bác sĩ này
     * nhận → ALREADY (gửi lặp, không ghi); trạng thái khác hoặc người khác nhận → INVALID.
     */
    public static Acceptance acceptLab(com.dcm.demo.model.LabOrder lab, com.dcm.demo.model.Doctor doctor, LocalDateTime now) {
        if (lab.getStatus() == com.dcm.demo.model.LabOrder.TestStatus.CHO_THUC_HIEN) {
            lab.setStatus(com.dcm.demo.model.LabOrder.TestStatus.DANG_THUC_HIEN);
            lab.setPerformingDoctor(doctor);
            lab.setOrderDate(now);
            lab.setExpectedResultDate(now.plusHours(1));
            return Acceptance.CHANGED;
        }
        if (lab.getStatus() == com.dcm.demo.model.LabOrder.TestStatus.DANG_THUC_HIEN && lab.getPerformingDoctor() != null
                && java.util.Objects.equals(lab.getPerformingDoctor().getId(), doctor.getId())) {
            return Acceptance.ALREADY;
        }
        return Acceptance.INVALID;
    }

    /** Sau khi bác sĩ nhận chỉ định: bước CHO → DANG_THUC_HIEN (người thực hiện = tài khoản bác sĩ). */
    public void labAccepted(Integer labOrderId, Integer userId) {
        if (!d8pkgEnabled) {
            return;
        }
        store.progressOfLabOrder(labOrderId).filter(p -> WAITING.equals(p.state())).ifPresent(p -> {
            store.updateProgress(p.id(), p.version(), RUNNING, userId, LocalDateTime.now(clock), null, null);
            fire(p, RUNNING, p.version() + 1);
        });
    }

    /** Sau khi chỉ định HOAN_THANH: bước chưa kết thúc → HOAN_THANH. */
    public void labFinished(Integer labOrderId, Integer userId) {
        if (!d8pkgEnabled) {
            return;
        }
        store.progressOfLabOrder(labOrderId).filter(p -> WAITING.equals(p.state()) || RUNNING.equals(p.state())).ifPresent(p -> {
            LocalDateTime now = LocalDateTime.now(clock);
            store.updateProgress(p.id(), p.version(), DONE, userId, now, now, null);
            fire(p, DONE, p.version() + 1);
        });
    }

    // ---- D8-PKG-STEPS-SIMPLE: dùng cho lệnh kết luận (caller đã khóa phiếu, thứ tự phiếu → dòng tiến trình → chỉ định)

    /** Khóa và đọc mọi dòng tiến trình của phiếu (id tăng dần). */
    public List<ProgressRow> lockedProgress(Integer recordId) {
        return store.lockProgressOf(recordId);
    }

    public static boolean hasBlockers(ProgressRow row, List<ProgressRow> all) {
        return !blockers(row, all).isEmpty();
    }

    public static boolean isRunning(ProgressRow row) {
        return RUNNING.equals(row.state());
    }

    public static boolean isDone(ProgressRow row) {
        return DONE.equals(row.state());
    }

    public static boolean isFinished(ProgressRow row) {
        return DONE.equals(row.state()) || SKIPPED.equals(row.state());
    }

    /** Bước cuối được kết luận: RUNNING → HOAN_THANH có điều kiện version; sự kiện bước + phiếu phát sau commit. */
    public void concludeStep(ProgressRow row, Integer userId) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (store.updateProgress(row.id(), row.version(), DONE, userId, now, now, null) != 1) {
            throw new AppException(ErrorCode.STEP_STALE);
        }
        fire(row, DONE, row.version() + 1);
        if (events != null) {
            events.recordConcluded(row.recordId());
        }
    }

    private void fire(ProgressRow row, String state, int version) {
        if (events != null) {
            events.stepChanged(row.recordId(), row.stepId(), row.order(), row.type(), state, version);
        }
    }

    /** Chỉ định thành phần của bước gói không xóa được (LAB_409_PACKAGE). */
    public void requireDeletable(Integer labOrderId) {
        if (!d8pkgEnabled) {
            return;
        }
        if (store.progressOfLabOrder(labOrderId).isPresent()) {
            throw new AppException(ErrorCode.LAB_PACKAGE_ITEM);
        }
    }

    /** Hoàn tất phiếu gói: mọi bước bắt buộc phải HOAN_THANH (MR_409_STEPS_PENDING). Phiếu không phải gói: không kiểm. */
    public void requireRequiredStepsDone(Integer recordId) {
        if (!d8pkgEnabled) {
            return;
        }
        if (!store.hasProgress(recordId)) {
            return;
        }
        boolean pending = store.lockProgressOf(recordId).stream().anyMatch(p -> p.required() && !DONE.equals(p.state()));
        if (pending) {
            throw new AppException(ErrorCode.MR_STEPS_PENDING);
        }
    }
}
