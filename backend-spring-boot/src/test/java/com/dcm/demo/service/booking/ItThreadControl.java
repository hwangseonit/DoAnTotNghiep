package com.dcm.demo.service.booking;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Điều khiển luồng và dọn dẹp cho IT đặt lịch — dùng chung cho mọi đường thoát (thành công, assertion lỗi, timeout).
 * <ul>
 *   <li>{@link #stopAll}: chờ → interrupt → chờ lại; trả về các luồng VẪN còn sống (không giả định đã dừng).</li>
 *   <li>{@link #runWithTeardown}: lỗi gốc của thân test luôn là lỗi được ném ra; lỗi khi dọn chỉ được thêm vào làm
 *       suppressed, không che lỗi gốc.</li>
 *   <li>Một lượt để lại luồng sống được ghi vào {@link #abandoned}; các ca sau phải dừng sớm ({@link #requireNoAbandoned})
 *       vì probe, SQL log và mock thông báo dùng chung có thể bị luồng cũ ghi tiếp.</li>
 * </ul>
 * Lớp này chỉ điều khiển {@link Thread} Java; nó không chứng minh kết nối JDBC/transaction bên dưới đã kết thúc.
 */
final class ItThreadControl {
    private static volatile String abandoned;

    private ItThreadControl() {
    }

    @FunctionalInterface
    interface Step {
        void run() throws Throwable;
    }

    /** Chờ từng luồng tối đa {@code firstWait}; còn sống thì interrupt và chờ thêm {@code secondWait}. */
    static List<Thread> stopAll(Collection<? extends Thread> threads, Duration firstWait, Duration secondWait)
            throws InterruptedException {
        joinAll(threads, firstWait);
        List<Thread> alive = alive(threads);
        if (!alive.isEmpty()) {
            alive.forEach(Thread::interrupt);
            joinAll(alive, secondWait);
        }
        return alive(threads);
    }

    private static void joinAll(Collection<? extends Thread> threads, Duration wait) throws InterruptedException {
        long deadline = System.nanoTime() + wait.toNanos();
        for (Thread thread : threads) {
            long remainingMillis = Math.max(0, (deadline - System.nanoTime()) / 1_000_000);
            if (remainingMillis > 0) {
                thread.join(remainingMillis);
            }
        }
    }

    private static List<Thread> alive(Collection<? extends Thread> threads) {
        List<Thread> alive = new ArrayList<>();
        for (Thread thread : threads) {
            if (thread != null && thread.isAlive()) {
                alive.add(thread);
            }
        }
        return alive;
    }

    /**
     * Chạy thân test rồi LUÔN chạy các bước dọn theo thứ tự. Bước dọn lỗi không ngăn các bước sau.
     * Ném lỗi gốc (nếu có) kèm lỗi dọn dạng suppressed; nếu thân test không lỗi thì ném lỗi dọn đầu tiên.
     */
    static void runWithTeardown(Step body, Step... teardown) throws Throwable {
        Throwable primary = null;
        try {
            body.run();
        } catch (Throwable t) {
            primary = t;
        }
        for (Step step : teardown) {
            try {
                step.run();
            } catch (Throwable t) {
                if (primary == null) {
                    primary = t;
                } else if (t != primary) {
                    primary.addSuppressed(t);
                }
            }
        }
        if (primary != null) {
            throw primary;
        }
    }

    /** Ghi nhận lượt để lại luồng sống (giữ tag/ID để chẩn đoán); trả về thông báo lỗi. */
    static String markAbandoned(String description) {
        abandoned = description;
        return "Còn luồng IT chưa dừng — KHÔNG dọn dữ liệu, cleanup CHƯA hoàn tất, các ca sau bị chặn. " + description;
    }

    /** Có lượt nào đang bị đánh dấu bỏ dở (luồng chưa dừng) hay không — bước dọn dữ liệu phải dừng khi true. */
    static boolean isAbandoned() {
        return abandoned != null;
    }

    /**
     * Gỡ đánh dấu bỏ dở CHỈ KHI mọi luồng của lượt đã thực sự dừng (dùng sau ca kiểm cố ý tạo luồng không dừng, khi ca đó
     * đã tự nhả và chờ luồng kết thúc). Còn luồng sống → giữ nguyên đánh dấu và ném lỗi.
     */
    static void clearAfterVerifiedStop(Collection<? extends Thread> threads) {
        List<Thread> stillAlive = alive(threads);
        if (!stillAlive.isEmpty()) {
            throw new IllegalStateException("Không gỡ đánh dấu bỏ dở: còn luồng sống " + stillAlive.stream().map(Thread::getName).toList());
        }
        abandoned = null;
    }

    static void requireNoAbandoned() {
        String previous = abandoned;
        if (previous != null) {
            throw new IllegalStateException("Ca trước để lại luồng chưa dừng; không chạy tiếp trên trạng thái dùng chung. "
                    + previous);
        }
    }

    /** Chỉ dùng trong test của chính lớp này. */
    static void resetForTest() {
        abandoned = null;
    }
}
