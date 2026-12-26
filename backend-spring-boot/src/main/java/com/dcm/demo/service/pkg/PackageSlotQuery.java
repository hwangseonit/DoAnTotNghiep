package com.dcm.demo.service.pkg;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.service.pkg.PackageStore.PackageRow;
import com.dcm.demo.service.pkg.PackageStore.ResourceRow;
import com.dcm.demo.service.pkg.PackageStore.SlotRow;
import com.dcm.demo.service.pkg.PackageStore.StepRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * GET /api/appointments/package-slots (mục 14): suất của gói trong ngày với số chỗ còn lại. Chỉ đọc, KHÔNG giữ chỗ và
 * không xét lịch riêng của bệnh nhân; quyết định cuối cùng là POST (kiểm lại dưới khóa).
 */
@Service
@RequiredArgsConstructor
public class PackageSlotQuery {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final LocalTime NOON = LocalTime.NOON;

    public record SlotView(Integer slotId, String time, String shift, long remaining, String state, String reasonCode) {
    }

    private final PackageStore store;
    private final PlatformTransactionManager transactionManager;

    public List<SlotView> slots(Integer packageId, LocalDate date) {
        if (packageId == null || packageId <= 0 || date == null) {
            throw new AppException(ErrorCode.APPOINTMENT_REQUEST_INVALID);
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setName("package-slot-query");
        return template.execute(status -> compute(packageId, date));
    }

    private List<SlotView> compute(Integer packageId, LocalDate date) {
        PackageRow pkg = store.findPackage(packageId).filter(PackageRow::isOnlinePackage)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID));
        Optional<ErrorCode> packageProblem = PackageAppointmentBooking.packageRejection(pkg);
        List<StepRow> steps = store.steps(pkg.currentVersionId());
        List<SlotView> views = new ArrayList<>();
        for (SlotRow slot : store.slotsOf(packageId, date)) {
            String time = TIME.format(slot.time());
            String shift = slot.time().isBefore(NOON) ? "SANG" : "CHIEU";
            if (packageProblem.isPresent()) {
                views.add(new SlotView(slot.id(), time, shift, 0, "CLOSED", packageProblem.get().getCode()));
                continue;
            }
            if (!slot.isOpen()) {
                views.add(new SlotView(slot.id(), time, shift, 0, "CLOSED", ErrorCode.PACKAGE_SLOT_CLOSED.getCode()));
                continue;
            }
            long remaining = Math.max(0, slot.capacity() - store.slotOccupancy(slot.id()));
            if (remaining == 0) {
                views.add(new SlotView(slot.id(), time, shift, 0, "FULL", ErrorCode.PACKAGE_FULL.getCode()));
                continue;
            }
            if (!resourcesFit(steps, date, slot.time())) {
                views.add(new SlotView(slot.id(), time, shift, 0, "FULL", ErrorCode.PACKAGE_RESOURCE_FULL.getCode()));
                continue;
            }
            views.add(new SlotView(slot.id(), time, shift, remaining, "OPEN", null));
        }
        return views;
    }

    private boolean resourcesFit(List<StepRow> steps, LocalDate date, LocalTime time) {
        Optional<PackagePlan> plan = PackagePlan.of(steps, date, time);
        if (plan.isEmpty() || steps.isEmpty()) {
            return false;
        }
        for (Map.Entry<PackagePlan.Cell, Integer> need : plan.get().demand().entrySet()) {
            ResourceRow resource = store.findResource(need.getKey().resourceId()).orElse(null);
            if (resource == null || !resource.active()) {
                return false;
            }
            long held = store.held(resource.id(), date, need.getKey().bucket());
            if (held + need.getValue() > store.capacity(resource, date, need.getKey().bucket())) {
                return false;
            }
        }
        return true;
    }
}
