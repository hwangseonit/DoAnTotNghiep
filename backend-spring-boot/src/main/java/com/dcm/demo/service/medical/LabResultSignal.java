package com.dcm.demo.service.medical;

import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabOrder.TestStatus;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * MR-LIST-LABELS-1: tín hiệu "Đã có kết quả" của danh sách phiếu khám (bác sĩ phụ trách). Chỉ là cờ, không chứa nội dung kết quả
 * và không đổi quy tắc công bố kết quả.
 * <p>Với mỗi phiếu: bỏ qua chỉ định khám nội bộ (KB001, luôn HOAN_THANH, không có kết quả) và chỉ định bị hủy (HUY_BO).
 * "Có kết quả" = có chỉ định HOAN_THANH kèm phiếu kết quả. "Còn chờ" = có chỉ định CHO_THUC_HIEN, DANG_THUC_HIEN, CHO_KET_QUA
 * (trạng thái null coi là còn chờ). Cờ = có kết quả VÀ không còn chờ; phiếu chỉ có chỉ định bị hủy, hoặc chưa có chỉ định, là false.</p>
 */
public final class LabResultSignal {
    private LabResultSignal() {
    }

    /** Khóa = id phiếu; phiếu không có chỉ định nào trong {@code labs} không có mặt (người gọi coi là false). */
    public static Map<Integer, Boolean> byRecord(Collection<LabOrder> labs) {
        Map<Integer, boolean[]> flags = new HashMap<>();   // [0] có kết quả, [1] còn chờ
        for (LabOrder lab : labs) {
            if (lab == null || lab.getMedicalRecord() == null || lab.getMedicalRecord().getId() == null
                    || HealthPlan.isExamFee(lab.getHealthPlan())) {
                continue;
            }
            boolean[] f = flags.computeIfAbsent(lab.getMedicalRecord().getId(), k -> new boolean[2]);
            TestStatus status = lab.getStatus();
            if (status == TestStatus.HUY_BO) {
                continue;
            }
            if (status == TestStatus.HOAN_THANH) {
                if (lab.getLabResult() != null) {
                    f[0] = true;
                }
            } else {
                f[1] = true;
            }
        }
        Map<Integer, Boolean> out = new HashMap<>();
        flags.forEach((id, f) -> out.put(id, f[0] && !f[1]));
        return out;
    }
}
