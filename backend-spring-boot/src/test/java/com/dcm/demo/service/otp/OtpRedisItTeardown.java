package com.dcm.demo.service.otp;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * OTP-Redis-IT-PREP: teardown của Redis IT. Quy tắc:
 * <ul>
 *   <li>Mặc định CHƯA an toàn để dọn. Chỉ dọn khi MỌI worker được xác nhận đã kết thúc.</li>
 *   <li>Worker còn sống, bước dừng/await ném lỗi hoặc bị ngắt, hay bước dọn lỗi → đánh dấu {@link AbandonedState}
 *       dùng chung trong fork JVM; mọi ca/lớp IT sau bị chặn TRƯỚC khi tạo kết nối hoặc fixture. Không có reset.</li>
 *   <li>Lỗi gốc của thân ca được giữ nguyên; lỗi teardown gắn vào dưới dạng suppressed.</li>
 * </ul>
 * Test offline kiểm các nhánh này bằng bước dừng giả và executor thật trong JVM; KHÔNG chứng minh worker gọi Redis
 * thật hay kết nối Redis thật đã dừng.
 */
final class OtpRedisItTeardown {

    private OtpRedisItTeardown() {
    }

    /** Trạng thái abandoned. {@link #JVM} dùng cho IT thật; test offline tạo instance riêng. Không có reset. */
    static final class AbandonedState {
        static final AbandonedState JVM = new AbandonedState();

        private final AtomicReference<String> reason = new AtomicReference<>();

        AbandonedState() {
        }

        void mark(String why) {
            reason.compareAndSet(null, OtpRedisItOwnership.safe(why));
        }

        boolean isAbandoned() {
            return reason.get() != null;
        }

        String reason() {
            return reason.get();
        }

        /** Gọi TRƯỚC khi tạo kết nối, hồ sơ ownership hay fixture. */
        void check() {
            String why = reason.get();
            if (why != null) {
                throw new IllegalStateException("Redis IT OTP đã bị abandoned trong JVM này (" + why
                        + "); không tạo kết nối/fixture mới, cần recovery riêng");
            }
        }
    }

    /** Dừng một nhóm worker; trả {@code true} chỉ khi đã xác nhận mọi worker kết thúc. */
    @FunctionalInterface
    interface Stopper {
        boolean stopAndAwait() throws Exception;
    }

    @FunctionalInterface
    interface Cleanup {
        void run() throws Exception;
    }

    /**
     * Kết thúc một ca: dừng mọi worker, chỉ dọn nếu đã xác nhận dừng hết; ném lại lỗi gốc (nếu có) kèm lỗi teardown
     * dạng suppressed, hoặc ném lỗi teardown.
     *
     * @param onAbandon ghi chú trạng thái (vd. vào hồ sơ ownership); lỗi của nó cũng được gom.
     */
    static void finish(Throwable primary, List<? extends Stopper> stoppers, Cleanup cleanup, AbandonedState state,
                       Consumer<String> onAbandon) throws Throwable {
        List<Throwable> errors = new ArrayList<>();
        boolean confirmed = true;
        for (Stopper stopper : stoppers) {
            try {
                if (!stopper.stopAndAwait()) {
                    confirmed = false;
                    errors.add(new IllegalStateException("worker chưa dừng sau thời hạn chờ"));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                confirmed = false;
                errors.add(e);
            } catch (Throwable t) {
                confirmed = false;
                errors.add(t);
            }
        }
        String abandonReason = null;
        if (confirmed) {
            try {
                cleanup.run();
            } catch (Throwable t) {
                errors.add(t);
                abandonReason = "cleanup lỗi (" + t.getClass().getSimpleName() + ")";
            }
        } else {
            abandonReason = "không xác nhận được mọi worker đã dừng; không dọn";
        }
        if (abandonReason != null) {
            state.mark(abandonReason);
            try {
                onAbandon.accept(abandonReason);
            } catch (Throwable t) {
                errors.add(t);
            }
        }
        if (errors.isEmpty()) {
            if (primary != null) {
                throw primary;
            }
            return;
        }
        IllegalStateException teardown = new IllegalStateException("teardown Redis IT OTP lỗi"
                + (abandonReason == null ? "" : "; đã đánh dấu abandoned: " + abandonReason));
        errors.forEach(teardown::addSuppressed);
        if (primary != null) {
            primary.addSuppressed(teardown);
            throw primary;
        }
        throw teardown;
    }

    /** Nhóm worker trên executor riêng của một ca. Thread daemon để worker kẹt không giữ JVM khi fork bị kết thúc. */
    static final class Workers implements Stopper {
        private static final AtomicInteger SEQ = new AtomicInteger();

        private final ExecutorService pool;
        private final int size;
        private final Duration grace;
        private final Duration force;

        Workers(int size, Duration grace, Duration force) {
            this.size = size;
            this.grace = grace;
            this.force = force;
            this.pool = Executors.newFixedThreadPool(size, runnable -> {
                Thread thread = new Thread(runnable, "otp-redis-it-worker-" + SEQ.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
        }

        ExecutorService pool() {
            return pool;
        }

        int size() {
            return size;
        }

        @Override
        public boolean stopAndAwait() throws InterruptedException {
            pool.shutdown();
            if (pool.awaitTermination(grace.toMillis(), TimeUnit.MILLISECONDS)) {
                return true;
            }
            pool.shutdownNow();
            return pool.awaitTermination(force.toMillis(), TimeUnit.MILLISECONDS);
        }
    }
}
