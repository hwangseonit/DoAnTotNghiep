package com.dcm.demo.service.medical;

import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabOrder.TestStatus;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.MedicalRecord;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** MR-LIST-LABELS-1: quy tắc cờ "Đã có kết quả" (thuần bộ nhớ, không DB). */
class LabResultSignalTest {
    private static LabOrder lab(int recordId, String planCode, TestStatus status, boolean withResult) {
        MedicalRecord record = new MedicalRecord();
        record.setId(recordId);
        HealthPlan plan = new HealthPlan();
        plan.setCode(planCode);
        LabOrder lab = new LabOrder();
        lab.setMedicalRecord(record);
        lab.setHealthPlan(plan);
        lab.setStatus(status);
        if (withResult) {
            lab.setLabResult(new LabResult());
        }
        return lab;
    }

    private static Map<Integer, Boolean> signal(LabOrder... labs) {
        return LabResultSignal.byRecord(List.of(labs));
    }

    @Test
    void oneFinishedResultAndNothingPendingIsReady() {
        assertThat(signal(lab(1, "XN001", TestStatus.HOAN_THANH, true))).containsEntry(1, true);
    }

    @Test
    void resultPlusStillPendingOrderIsNotReady() {
        for (TestStatus pending : List.of(TestStatus.CHO_THUC_HIEN, TestStatus.DANG_THUC_HIEN, TestStatus.CHO_KET_QUA)) {
            assertThat(signal(lab(1, "XN001", TestStatus.HOAN_THANH, true), lab(1, "XN002", pending, false)))
                    .as(pending.name()).containsEntry(1, false);
        }
    }

    @Test
    void nullStatusIsTreatedAsPending() {
        assertThat(signal(lab(1, "XN001", TestStatus.HOAN_THANH, true), lab(1, "XN002", null, false)))
                .containsEntry(1, false);
    }

    @Test
    void resultPlusCancelledOrderIsReady() {
        assertThat(signal(lab(1, "XN001", TestStatus.HOAN_THANH, true), lab(1, "XN002", TestStatus.HUY_BO, false)))
                .containsEntry(1, true);
    }

    @Test
    void onlyCancelledOrdersNeverShowTheLabel() {
        assertThat(signal(lab(1, "XN001", TestStatus.HUY_BO, false), lab(1, "XN002", TestStatus.HUY_BO, false)))
                .containsEntry(1, false);
    }

    @Test
    void examFeeOrderAloneIsNotAResult() {
        // KB001 luôn HOAN_THANH nhưng không có phiếu kết quả; kể cả có gắn kết quả cũng không tính
        assertThat(signal(lab(1, HealthPlan.EXAM_FEE_CODE, TestStatus.HOAN_THANH, false))).doesNotContainKey(1);
        assertThat(signal(lab(1, HealthPlan.EXAM_FEE_CODE.toLowerCase(), TestStatus.HOAN_THANH, true))).doesNotContainKey(1);
    }

    @Test
    void examFeeDoesNotMakeAPendingLabLookReady() {
        assertThat(signal(lab(1, HealthPlan.EXAM_FEE_CODE, TestStatus.HOAN_THANH, false),
                lab(1, "XN001", TestStatus.CHO_KET_QUA, false))).containsEntry(1, false);
    }

    @Test
    void finishedOrderWithoutResultSheetIsNotAResult() {
        assertThat(signal(lab(1, "XN001", TestStatus.HOAN_THANH, false))).containsEntry(1, false);
    }

    @Test
    void recordsAreEvaluatedIndependently() {
        Map<Integer, Boolean> out = signal(
                lab(1, "XN001", TestStatus.HOAN_THANH, true),
                lab(2, "XN001", TestStatus.HOAN_THANH, true), lab(2, "XN002", TestStatus.DANG_THUC_HIEN, false),
                lab(3, "XN001", TestStatus.HUY_BO, false));
        assertThat(out).containsEntry(1, true).containsEntry(2, false).containsEntry(3, false);
    }

    @Test
    void emptyInputGivesEmptyMap() {
        assertThat(LabResultSignal.byRecord(List.of())).isEmpty();
    }
}
