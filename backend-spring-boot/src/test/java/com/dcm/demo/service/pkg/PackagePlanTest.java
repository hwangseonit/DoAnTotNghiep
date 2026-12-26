package com.dcm.demo.service.pkg;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Khung thực hiện 30 phút và nhu cầu theo ô (hợp đồng D8-PKG mục 5.2–5.3); hàm thuần, không DB. */
class PackagePlanTest {
    private static final LocalDate DAY = LocalDate.of(2026, 11, 12);

    private static PackageStore.StepRow step(int id, Integer room, Integer staff, int offset, int duration) {
        return new PackageStore.StepRow(id, 1, id, "KHAM", "b" + id, true, room, staff, null, offset, duration);
    }

    @Test
    void stepSpanningTwoBucketsHoldsBoth() {
        assertEquals(List.of(LocalTime.of(8, 0), LocalTime.of(8, 30)), PackageBuckets.of(LocalTime.of(8, 0), 20, 20).orElseThrow());
        assertEquals(List.of(LocalTime.of(8, 0)), PackageBuckets.of(LocalTime.of(8, 0), 0, 30).orElseThrow());
        assertEquals(List.of(LocalTime.of(8, 30)), PackageBuckets.of(LocalTime.of(8, 0), 30, 30).orElseThrow());
    }

    @Test
    void invalidRangesAreRejected() {
        assertTrue(PackageBuckets.of(LocalTime.of(23, 30), 20, 20).isEmpty(), "vượt nửa đêm");
        assertTrue(PackageBuckets.of(LocalTime.of(8, 0), -1, 10).isEmpty());
        assertTrue(PackageBuckets.of(LocalTime.of(8, 0), 0, 0).isEmpty());
        assertFalse(PackageBuckets.isBucketStart(LocalTime.of(8, 15)));
        assertFalse(PackageBuckets.isBucketStart(LocalTime.of(8, 0, 1)));
        assertTrue(PackageBuckets.isBucketStart(LocalTime.of(8, 30)));
    }

    @Test
    void parallelStepsOfOneBookingAccumulateOnTheSameCell() {
        // bốn xét nghiệm song song cùng phòng R và nhóm G trong cùng khung: cần 4 chỗ, không phải 1
        List<PackageStore.StepRow> steps = List.of(step(1, 10, 20, 0, 15), step(2, 10, 20, 0, 15), step(3, 10, 20, 0, 15),
                step(4, 10, 20, 10, 15));
        Map<PackagePlan.Cell, Integer> demand = PackagePlan.of(steps, DAY, LocalTime.of(8, 0)).orElseThrow().demand();
        assertEquals(4, demand.get(new PackagePlan.Cell(10, LocalTime.of(8, 0))));
        assertEquals(4, demand.get(new PackagePlan.Cell(20, LocalTime.of(8, 0))));
        assertEquals(2, demand.size());
    }

    @Test
    void holdsAreSortedByResourceThenBucket() {
        List<PackageStore.StepRow> steps = List.of(step(1, 30, null, 0, 10), step(2, 10, 20, 30, 30));
        PackagePlan plan = PackagePlan.of(steps, DAY, LocalTime.of(9, 0)).orElseThrow();
        assertEquals(List.of(10, 20, 30), plan.holds().stream().map(PackageStore.HoldRow::resourceId).toList());
        assertEquals(List.of(10, 20, 30), List.copyOf(plan.resourceIds()));
    }

    @Test
    void planIsEmptyWhenAnyStepOverflowsTheDay() {
        assertTrue(PackagePlan.of(List.of(step(1, 10, null, 0, 10), step(2, 10, null, 40, 30)), DAY, LocalTime.of(23, 30)).isEmpty());
    }
}
