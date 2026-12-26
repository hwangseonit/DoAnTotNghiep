package com.dcm.demo.service.pkg;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.LabResultDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.pkg.PackageStore.ProgressRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * D8-PKG-STEPS-SIMPLE: kết quả tổng hợp các xét nghiệm của phiếu gói cho bác sĩ khám (101A). Chỉ đọc. Quyền: ADMIN; bác sĩ được
 * giao phiếu; hoặc bác sĩ cùng khoa với phòng gói khi phiếu chưa ai nhận VÀ mọi xét nghiệm bắt buộc đã kết thúc. Giá trị chỉ
 * số/kết luận xét nghiệm chỉ trả khi chỉ định HOAN_THANH. Không đổi quy tắc công bố cho bệnh nhân.
 */
@Service
@RequiredArgsConstructor
public class PackageLabSummaryQuery {
    public record ValueView(String name, String value, String unit, String range, String rangeStatus) {
    }

    public record LabView(Integer stepId, int order, String name, String room, String state, Integer labOrderId, String labStatus,
                          String summary, String explanation, String note, List<ValueView> values) {
    }

    public record ExamView(Integer stepId, int order, String state, int version) {
    }

    public record Summary(Integer recordId, String packageName, boolean labsDone, boolean canStartExam, ExamView exam,
                          List<LabView> labs) {
    }

    private final BookingActorResolver actorResolver;
    private final PackageStore store;
    private final MedicalRecordRepository records;
    private final LabOrderRepository labOrders;
    private final PlatformTransactionManager transactionManager;
    private final PackageStepAccess access;

    public Summary summary(Integer recordId) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setName("package-lab-summary");
        return template.execute(status -> build(recordId));
    }

    private Summary build(Integer recordId) {
        User actor = actorResolver.requireActor();
        MedicalRecord record = recordId == null ? null : records.findById(recordId).orElse(null);
        List<ProgressRow> progress = record == null ? List.of() : store.progressOf(recordId);
        if (record == null || progress.isEmpty()) {
            throw new AppException(ErrorCode.STEP_NOT_FOUND);
        }
        List<ProgressRow> labSteps = progress.stream().filter(p -> "XET_NGHIEM".equals(p.type())).toList();
        boolean labsDone = labSteps.stream().filter(ProgressRow::required)
                .allMatch(p -> PackageStepGuard.DONE.equals(p.state()) || PackageStepGuard.SKIPPED.equals(p.state()));
        authorize(actor, record, labsDone);

        Map<Integer, LabOrder> byId = labOrders.findAllById(labSteps.stream().map(ProgressRow::labOrderId)
                        .filter(Objects::nonNull).toList()).stream()
                .collect(Collectors.toMap(LabOrder::getId, l -> l));
        List<LabView> labs = new ArrayList<>();
        for (ProgressRow step : labSteps) {
            LabOrder lab = step.labOrderId() == null ? null : byId.get(step.labOrderId());
            boolean finished = lab != null && lab.getStatus() == LabOrder.TestStatus.HOAN_THANH;
            LabResult result = finished ? lab.getLabResult() : null;
            List<ValueView> values = new ArrayList<>();
            if (result != null && result.getLabResultDetails() != null) {
                for (LabResultDetail d : result.getLabResultDetails()) {
                    values.add(new ValueView(d.getName(), d.getValue(), d.getUnit(), d.getRange(),
                            d.getRangeStatus() == null ? null : d.getRangeStatus().name()));
                }
            }
            labs.add(new LabView(step.stepId(), step.order(), step.name(), store.roomLabel(step.roomResourceId()).orElse(null),
                    step.state(), step.labOrderId(), lab == null || lab.getStatus() == null ? null : lab.getStatus().name(),
                    result == null ? null : result.getSummary(), result == null ? null : result.getExplanation(),
                    result == null ? null : result.getNote(), values));
        }
        // D8-PKG-REVIEW3B: cùng quy tắc với lệnh lưu kết luận và quyền từng bước — bước kết luận DUY NHẤT của phiên bản
        // (một KET_LUAN, hoặc đúng một KHAM). Không xác định được thì không có bước khám để bắt đầu (exam=null, canStart=false).
        ProgressRow exam = ConclusionStep.ofProgress(progress).orElse(null);
        boolean canStart = exam != null && PackageStepGuard.WAITING.equals(exam.state()) && PackageStepGuard.blockers(exam, progress).isEmpty();
        return new Summary(recordId, record.getHealthPlan() == null ? null : record.getHealthPlan().getName(), labsDone, canStart,
                exam == null ? null : new ExamView(exam.stepId(), exam.order(), exam.state(), exam.version()), labs);
    }

    private void authorize(User actor, MedicalRecord record, boolean labsDone) {
        PackageStore.DoctorInfo doctor = actor.getRole() == User.Role.BAC_SI
                ? store.doctorOfUser(actor.getId()).filter(PackageStore.DoctorInfo::active).orElse(null) : null;
        if (!access.canReadLabSummary(actor, doctor, record, labsDone)) {
            throw new AppException(ErrorCode.STEP_FORBIDDEN);
        }
    }
}
