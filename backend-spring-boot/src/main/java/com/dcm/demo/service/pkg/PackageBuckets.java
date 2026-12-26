package com.dcm.demo.service.pkg;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Khung thực hiện 30 phút (hợp đồng D8-PKG mục 5.2): bước chiếm nguồn lực trong [giờ đến + offset, + duration), làm tròn
 * ra các khung 30 phút; bước qua hai khung giữ cả hai. Không cho vượt qua nửa đêm.
 */
public final class PackageBuckets {
    public static final int BUCKET_MINUTES = 30;
    private static final int DAY_MINUTES = 24 * 60;

    private PackageBuckets() {
    }

    /** Rỗng nếu khoảng không hợp lệ (offset âm, duration ≤ 0 hoặc vượt nửa đêm). */
    public static Optional<List<LocalTime>> of(LocalTime arrival, int offsetMinutes, int durationMinutes) {
        if (arrival == null || offsetMinutes < 0 || durationMinutes <= 0) {
            return Optional.empty();
        }
        int start = arrival.getHour() * 60 + arrival.getMinute() + offsetMinutes;
        int end = start + durationMinutes;
        if (end > DAY_MINUTES) {
            return Optional.empty();
        }
        List<LocalTime> buckets = new ArrayList<>();
        for (int b = (start / BUCKET_MINUTES) * BUCKET_MINUTES; b < end; b += BUCKET_MINUTES) {
            buckets.add(LocalTime.of(b / 60, b % 60));
        }
        return Optional.of(List.copyOf(buckets));
    }

    public static boolean isBucketStart(LocalTime time) {
        return time != null && time.getSecond() == 0 && time.getNano() == 0 && time.getMinute() % BUCKET_MINUTES == 0;
    }
}
