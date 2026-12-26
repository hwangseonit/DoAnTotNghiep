package com.dcm.demo.service.pkg;

import com.dcm.demo.service.pkg.PackageStore.ProgressRow;
import com.dcm.demo.service.pkg.PackageStore.StepRow;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * D8-PKG-STEP-ACCESS: bước KẾT LUẬN DUY NHẤT của một phiên bản gói (và của tiến trình sinh ra từ nó). Quy tắc xác định:
 * có đúng một bước {@code KET_LUAN} thì đó là bước kết luận; không có {@code KET_LUAN} thì đúng một bước {@code KHAM} là bước
 * kết luận; mọi trường hợp khác (nhiều {@code KET_LUAN}, hoặc không {@code KET_LUAN} mà số {@code KHAM} ≠ 1) là KHÔNG xác
 * định được (rỗng). Chỉ bước này được dùng lệnh {@code conclude}; hoàn thành bước này bằng API bước hoặc lệnh {@code complete}
 * cũ bị chặn.
 */
public final class ConclusionStep {
    private ConclusionStep() {
    }

    public static <T> Optional<T> of(List<T> steps, Function<T, String> type) {
        List<T> conclusions = steps.stream().filter(s -> "KET_LUAN".equals(type.apply(s))).toList();
        if (conclusions.size() == 1) {
            return Optional.of(conclusions.get(0));
        }
        if (!conclusions.isEmpty()) {
            return Optional.empty();
        }
        List<T> exams = steps.stream().filter(s -> "KHAM".equals(type.apply(s))).toList();
        return exams.size() == 1 ? Optional.of(exams.get(0)) : Optional.empty();
    }

    public static Optional<StepRow> ofSteps(List<StepRow> steps) {
        return of(steps, StepRow::type);
    }

    public static Optional<ProgressRow> ofProgress(List<ProgressRow> rows) {
        return of(rows, ProgressRow::type);
    }
}
