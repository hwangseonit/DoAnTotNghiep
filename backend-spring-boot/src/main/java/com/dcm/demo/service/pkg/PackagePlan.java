package com.dcm.demo.service.pkg;

import com.dcm.demo.service.pkg.PackageStore.HoldRow;
import com.dcm.demo.service.pkg.PackageStore.StepRow;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Nhu cầu nguồn lực của một lượt gói tại (ngày, giờ đến): mỗi bước giữ PHONG và (tùy chọn) NHAN_LUC trong các khung của
 * nó (mục 5.2–5.3). Hàm thuần, không đọc DB.
 */
public final class PackagePlan {
    /** Một ô cần giữ: (nguồn lực, khung). */
    public record Cell(Integer resourceId, LocalTime bucket) {
    }

    private final List<HoldRow> holds;

    private PackagePlan(List<HoldRow> holds) {
        this.holds = List.copyOf(holds);
    }

    /** Rỗng nếu một bước vượt nửa đêm hoặc thời lượng không hợp lệ. */
    public static Optional<PackagePlan> of(List<StepRow> steps, LocalDate date, LocalTime arrival) {
        List<HoldRow> holds = new ArrayList<>();
        for (StepRow step : steps) {
            Optional<List<LocalTime>> buckets = PackageBuckets.of(arrival, step.offsetMinutes(), step.durationMinutes());
            if (buckets.isEmpty()) {
                return Optional.empty();
            }
            for (LocalTime bucket : buckets.get()) {
                holds.add(new HoldRow(null, step.id(), step.roomResourceId(), date, bucket));
                if (step.staffResourceId() != null) {
                    holds.add(new HoldRow(null, step.id(), step.staffResourceId(), date, bucket));
                }
            }
        }
        holds.sort(Comparator.comparing(HoldRow::resourceId).thenComparing(HoldRow::bucket).thenComparing(HoldRow::stepId));
        return Optional.of(new PackagePlan(holds));
    }

    public List<HoldRow> holds() {
        return holds;
    }

    public Set<Integer> resourceIds() {
        Set<Integer> ids = new TreeSet<>();
        holds.forEach(h -> ids.add(h.resourceId()));
        return ids;
    }

    /** Số chỗ cần thêm ở mỗi ô (hai bước dùng cùng nguồn lực trong cùng khung cần hai chỗ). */
    public Map<Cell, Integer> demand() {
        return demandOf(holds);
    }

    public static Map<Cell, Integer> demandOf(List<HoldRow> holds) {
        Map<Cell, Integer> demand = new LinkedHashMap<>();
        for (HoldRow h : holds) {
            demand.merge(new Cell(h.resourceId(), h.bucket()), 1, Integer::sum);
        }
        return demand;
    }
}
