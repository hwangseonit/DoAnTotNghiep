package com.dcm.demo.service.otp;

import com.dcm.demo.service.otp.OtpRedisItTargetTest.FakeBackend;
import com.dcm.demo.service.otp.OtpRedisItTeardown.AbandonedState;
import com.dcm.demo.service.otp.OtpRedisItTeardown.Stopper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * OTP-Redis-IT-PREP: teardown/abandoned — KHÔNG kết nối Redis. Dùng bước dừng giả, executor thật trong JVM và backend
 * giả để kiểm: chỉ dọn khi đã xác nhận mọi worker dừng; worker còn sống / stop-await lỗi / bị ngắt / dọn lỗi →
 * abandoned, chặn ca và lượt sau trước khi tạo kết nối hoặc fixture; lỗi gốc giữ nguyên, lỗi teardown là suppressed.
 * Không chứng minh worker gọi Redis thật hay kết nối Redis thật đã dừng.
 */
class OtpRedisItTeardownTest {
    @TempDir
    Path root;

    private final AtomicInteger cleanups = new AtomicInteger();
    private final List<String> notes = new ArrayList<>();
    private final AbandonedState state = new AbandonedState();
    private final AtomicBoolean releaseStuck = new AtomicBoolean();

    @AfterEach
    void releaseStuckWorkers() {
        releaseStuck.set(true);
    }

    private void finish(Throwable primary, List<Stopper> stoppers) throws Throwable {
        OtpRedisItTeardown.finish(primary, stoppers, cleanups::incrementAndGet, state, notes::add);
    }

    // ---- finish: quy tắc dọn ----

    @Test
    void cleanupRunsOnlyAfterEveryWorkerIsConfirmedStopped() throws Throwable {
        AtomicInteger stops = new AtomicInteger();
        finish(null, List.of(() -> stops.incrementAndGet() > 0, () -> stops.incrementAndGet() > 0));
        assertThat(stops).hasValue(2);
        assertThat(cleanups).hasValue(1);
        assertThat(state.isAbandoned()).isFalse();
        assertThat(notes).isEmpty();
    }

    @Test
    void aWorkerStillAliveMeansNoCleanupAndAbandoned() {
        AtomicInteger stops = new AtomicInteger();
        assertThatThrownBy(() -> finish(null, List.of(() -> false, () -> stops.incrementAndGet() > 0)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("abandoned")
                .satisfies(e -> assertThat(e.getSuppressed()).anyMatch(s -> s.getMessage().contains("worker chưa dừng")));
        assertThat(stops).as("vẫn dừng các nhóm worker còn lại").hasValue(1);
        assertThat(cleanups).hasValue(0);
        assertThat(state.isAbandoned()).isTrue();
        assertThat(notes).hasSize(1);
    }

    @Test
    void anInterruptedAwaitMeansNoCleanupAbandonedAndTheInterruptIsRestored() {
        try {
            assertThatThrownBy(() -> finish(null, List.of(() -> {
                throw new InterruptedException("bị ngắt (giả)");
            }))).isInstanceOf(IllegalStateException.class)
                    .satisfies(e -> assertThat(e.getSuppressed()).anyMatch(s -> s instanceof InterruptedException));
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
        assertThat(cleanups).hasValue(0);
        assertThat(state.isAbandoned()).isTrue();
    }

    @Test
    void aStopThatThrowsMeansNoCleanupAndAbandoned() {
        RuntimeException boom = new IllegalStateException("shutdown lỗi (giả)");
        assertThatThrownBy(() -> finish(null, List.of(() -> {
            throw boom;
        }))).isInstanceOf(IllegalStateException.class)
                .satisfies(e -> assertThat(e.getSuppressed()).contains(boom));
        assertThat(cleanups).hasValue(0);
        assertThat(state.isAbandoned()).isTrue();
    }

    @Test
    void theOriginalFailureIsKeptAndTeardownFailuresAreSuppressed() {
        AssertionError primary = new AssertionError("assertion của ca (giả)");
        RuntimeException stopFailure = new IllegalStateException("await lỗi (giả)");
        assertThatThrownBy(() -> finish(primary, List.of(() -> {
            throw stopFailure;
        }))).isSameAs(primary);
        assertThat(primary.getSuppressed()).hasSize(1);
        assertThat(primary.getSuppressed()[0]).isInstanceOf(IllegalStateException.class).hasMessageContaining("abandoned");
        assertThat(primary.getSuppressed()[0].getSuppressed()).contains(stopFailure);
        assertThat(cleanups).hasValue(0);
        assertThat(state.isAbandoned()).isTrue();
    }

    @Test
    void anOriginalFailureWithStoppedWorkersIsRethrownAfterCleanup() {
        AssertionError primary = new AssertionError("assertion của ca (giả)");
        assertThatThrownBy(() -> finish(primary, List.of(() -> true))).isSameAs(primary);
        assertThat(primary.getSuppressed()).isEmpty();
        assertThat(cleanups).hasValue(1);
        assertThat(state.isAbandoned()).isFalse();
    }

    @Test
    void aFailedCleanupIsAbandonedToo() {
        RuntimeException cleanupFailure = new IllegalStateException("DEL lỗi (giả)");
        assertThatThrownBy(() -> OtpRedisItTeardown.finish(null, List.of(() -> true), () -> {
            throw cleanupFailure;
        }, state, notes::add)).isInstanceOf(IllegalStateException.class)
                .satisfies(e -> assertThat(e.getSuppressed()).contains(cleanupFailure));
        assertThat(state.isAbandoned()).isTrue();
        assertThat(notes).hasSize(1);
    }

    @Test
    void aFailingAbandonNoteIsKeptAsSuppressedAndStillAbandons() {
        RuntimeException noteFailure = new IllegalStateException("ghi hồ sơ lỗi (giả)");
        assertThatThrownBy(() -> OtpRedisItTeardown.finish(null, List.of(() -> false), cleanups::incrementAndGet, state,
                reason -> {
                    throw noteFailure;
                })).isInstanceOf(IllegalStateException.class)
                .satisfies(e -> assertThat(e.getSuppressed()).contains(noteFailure));
        assertThat(state.isAbandoned()).isTrue();
        assertThat(cleanups).hasValue(0);
    }

    // ---- Workers: executor thật trong JVM (không phải Redis) ----

    @Test
    void workersThatFinishAreConfirmedStopped() throws Exception {
        OtpRedisItTeardown.Workers workers = new OtpRedisItTeardown.Workers(2, Duration.ofSeconds(2), Duration.ofSeconds(1));
        CountDownLatch done = new CountDownLatch(2);
        workers.pool().submit(done::countDown);
        workers.pool().submit(done::countDown);
        assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(workers.stopAndAwait()).isTrue();
    }

    @Test
    void aWorkerIgnoringInterruptsIsReportedAlive() throws Exception {
        OtpRedisItTeardown.Workers workers = new OtpRedisItTeardown.Workers(1, Duration.ofMillis(100), Duration.ofMillis(100));
        CountDownLatch started = new CountDownLatch(1);
        workers.pool().submit(() -> {
            started.countDown();
            while (!releaseStuck.get()) {
                Thread.onSpinWait();   // bỏ qua interrupt
            }
        });
        assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(workers.stopAndAwait()).as("worker còn sống").isFalse();
        assertThatThrownBy(() -> finish(null, List.of(workers))).isInstanceOf(IllegalStateException.class);
        assertThat(cleanups).hasValue(0);
        assertThat(state.isAbandoned()).isTrue();
    }

    // ---- tích hợp với OtpRedisItRun (backend giả): chặn ca/lượt sau, dọn đúng key ----

    private OtpRedisItRun open(FakeBackend backend, AtomicInteger connectorCalls) {
        Map<String, String> props = OtpRedisItTargetTest.enabled(OtpRedisItTarget.OWNERSHIP_ROOT_PROPERTY, root.toString());
        return OtpRedisItRun.open("teardown-test", props::get, OtpRedisItTargetTest.env()::get,
                OtpRedisItTargetTest.TEST_APPROVED_DB, state, (settings, runId) -> {
                    connectorCalls.incrementAndGet();
                    return backend;
                });
    }

    @Test
    void aStoppedCaseDeletesExactlyItsOwnKeysAndRecordsThem() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        AtomicInteger connectorCalls = new AtomicInteger();
        List<String> owned = new ArrayList<>();
        try (OtpRedisItRun run = open(backend, connectorCalls)) {
            run.inCase(c -> {
                String phone = c.phone();
                owned.addAll(run.ownership().phoneKeys(phone));
                backend.keys.addAll(owned);   // giả lập key đã được tạo
                c.addStopper(() -> true);
            });
            assertThat(backend.deleted).containsExactlyElementsOf(owned);
            assertThat(backend.keys).isEmpty();
        }
        List<String> lines = OtpRedisItTargetTest.ownershipLines(root);
        for (String key : owned) {
            assertThat(lines.indexOf("claim " + key)).isNotNegative().isLessThan(lines.indexOf("deleted " + key));
        }
        assertThat(lines).contains("state=CLEANED");
    }

    @Test
    void aCaseFailureIsRethrownAndKeysAreStillDeletedOnceWorkersStopped() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        AssertionError primary = new AssertionError("ca lỗi (giả)");
        try (OtpRedisItRun run = open(backend, new AtomicInteger())) {
            assertThatThrownBy(() -> run.inCase(c -> {
                c.phone();
                c.addStopper(() -> true);
                throw primary;
            })).isSameAs(primary);
            assertThat(backend.deleted).hasSize(3);
            assertThat(state.isAbandoned()).isFalse();
        }
    }

    @Test
    void anUnconfirmedStopBlocksTheNextCaseAndTheNextRunBeforeAnyConnectionOrFixture() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        AtomicInteger connectorCalls = new AtomicInteger();
        AssertionError primary = new AssertionError("ca lỗi (giả)");
        OtpRedisItRun run = open(backend, connectorCalls);
        assertThatThrownBy(() -> run.inCase(c -> {
            c.phone();
            c.addStopper(() -> {
                throw new IllegalStateException("awaitTermination lỗi (giả)");
            });
            throw primary;
        })).isSameAs(primary);
        assertThat(primary.getSuppressed()).hasSize(1);
        assertThat(backend.deleted).as("không dọn khi chưa xác nhận worker dừng").isEmpty();
        assertThat(state.isAbandoned()).isTrue();

        // ca sau trong cùng lượt: chặn trước thân ca và trước khi đăng ký key
        AtomicInteger bodies = new AtomicInteger();
        int claimsBefore = run.ownership().claimedKeys().size();
        assertThatThrownBy(() -> run.inCase(c -> bodies.incrementAndGet()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("abandoned");
        assertThat(bodies).hasValue(0);
        assertThat(run.ownership().claimedKeys()).hasSize(claimsBefore);

        // đóng lượt: không dọn, giữ hồ sơ để recovery riêng; kết nối của lượt vẫn được đóng
        run.close();
        assertThat(backend.deleted).isEmpty();
        assertThat(backend.closed).isEqualTo(1);
        List<String> lines = OtpRedisItTargetTest.ownershipLines(root);
        assertThat(lines).anyMatch(l -> l.startsWith("state=ABANDONED")).noneMatch(l -> l.equals("state=CLEANED"));

        // lượt/lớp sau trong cùng JVM: chặn trước connector và trước khi tạo hồ sơ ownership mới
        assertThatThrownBy(() -> open(new FakeBackend(7), connectorCalls))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("abandoned");
        assertThat(connectorCalls).hasValue(1);
        try (Stream<Path> dirs = Files.list(root)) {
            assertThat(dirs).hasSize(1);
        }
    }

    @Test
    void closingARunDeletesOnlyClaimedLeftoversAndFailsOnUnclaimedKeysInTheNamespace() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(backend, new AtomicInteger());
        String prefix = run.ownership().prefix();
        String claimed = prefix + "LOGIN:{0910000009}:ch";
        String unclaimed = prefix + "LOGIN:{0910000008}:ch";
        String foreign = "pk:otp:v1:LOGIN:{0910000009}:ch";
        run.ownership().claim(claimed);
        backend.keys.addAll(List.of(claimed, unclaimed, foreign));
        assertThatThrownBy(run::close).isInstanceOf(IllegalStateException.class);
        assertThat(backend.deleted).containsExactly(claimed);
        assertThat(backend.keys).containsExactlyInAnyOrder(unclaimed, foreign);
        assertThat(state.isAbandoned()).isTrue();
        assertThat(OtpRedisItTargetTest.ownershipLines(root)).contains("leftover unclaimed " + unclaimed)
                .anyMatch(l -> l.startsWith("state=LEFTOVER"));
    }

    @Test
    void theAbandonedStateHasNoResetAndTheJvmInstanceIsShared() throws NoSuchFieldException {
        List<String> names = Arrays.stream(AbandonedState.class.getDeclaredMethods())
                .filter(m -> !m.isSynthetic()).map(Method::getName).toList();
        assertThat(names).containsExactlyInAnyOrder("mark", "isAbandoned", "reason", "check");
        int modifiers = AbandonedState.class.getDeclaredField("JVM").getModifiers();
        assertThat(Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers)).as("JVM là static final").isTrue();
        int reasonModifiers = AbandonedState.class.getDeclaredField("reason").getModifiers();
        assertThat(Modifier.isFinal(reasonModifiers)).as("không gán lại trạng thái").isTrue();
    }
}
