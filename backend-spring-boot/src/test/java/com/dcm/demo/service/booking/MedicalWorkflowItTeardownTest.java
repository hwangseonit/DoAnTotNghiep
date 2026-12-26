package com.dcm.demo.service.booking;

import com.dcm.demo.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Nhánh teardown và luồng {@link MedicalWorkflowMysqlIT.Actor} của IT MEDICAL-WORKFLOW, không DB/Spring: bước dừng luồng
 * thay bằng lambda để tái hiện lỗi; dọn DB thay bằng bộ đếm; actor chạy không transaction (không PlatformTransactionManager).
 * Không chạy IT và không chứng minh kết nối JDBC/khóa thật đã được nhả.
 */
class MedicalWorkflowItTeardownTest {
    private static final Duration SHORT = Duration.ofSeconds(5);
    private final MedicalWorkflowItFixture.Ids ids = new MedicalWorkflowItFixture.Ids("t-mw", 1, false, 2, 3, 4, 5, 6, 7,
            8, 9, Map.of(6, 16), List.of(10), 11, 12, 13, 14, 15, 17, List.of(18, 19, 20, 21));
    private final AtomicInteger cleanups = new AtomicInteger();

    @BeforeEach
    @AfterEach
    void resetAbandoned() {
        ItThreadControl.resetForTest(); // cờ abandoned là static dùng chung trong JVM test
    }

    private MedicalWorkflowMysqlIT.Run run() {
        MedicalWorkflowMysqlIT.Run run = new MedicalWorkflowMysqlIT.Run();
        run.ids = ids;
        return run;
    }

    private static MedicalWorkflowMysqlIT.Actor actor(String name, Object preload, Object result, boolean hold) {
        return new MedicalWorkflowMysqlIT.Actor(name, null, 1, User.Role.LE_TAN, false,
                preload == null ? null : () -> preload, () -> {
                    if (result instanceof RuntimeException e) {
                        throw e;
                    }
                    return result;
                }, hold);
    }

    @Test
    void interruptedStopStepMarksAbandonedKeepsDataAndRethrowsTheOriginalInterruption() {
        MedicalWorkflowMysqlIT.Run run = run();
        InterruptedException interrupted = new InterruptedException("join bị ngắt");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> { throw interrupted; }, cleanups::incrementAndGet));

        assertThat(thrown).isSameAs(interrupted);
        assertThat(thrown.getSuppressed()).isEmpty();
        assertThat(run.allStopped).isFalse();
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bước dừng luồng lỗi (InterruptedException)")
                .hasMessageContaining("t-mw");
    }

    @Test
    void stopFailureAfterABodyFailureKeepsTheBodyFailureAsPrimaryAndStillBlocksLaterCases() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError bodyFailure = new AssertionError("thân test lỗi");
        IllegalStateException stopFailure = new IllegalStateException("stopAll lỗi");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { throw bodyFailure; },
                threads -> { throw stopFailure; }, cleanups::incrementAndGet));

        assertThat(thrown).isSameAs(bodyFailure);
        assertThat(thrown.getSuppressed()).containsExactly(stopFailure);
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aliveActorsMarkAbandonedWithTheirMilestoneAndSkipCleanup() {
        MedicalWorkflowMysqlIT.Run run = run();
        MedicalWorkflowMysqlIT.Actor stuck = run.add(actor("it-mw-x-w", null, null, false));

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> List.of(stuck), cleanups::incrementAndGet));

        assertThat(thrown).isInstanceOf(AssertionError.class).hasMessageContaining("it-mw-x-w@it-mw-x-w:tao");
        assertThat(run.allStopped).isFalse();
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void confirmedStopRunsCleanupOnceAndLeavesNothingAbandoned() throws Throwable {
        MedicalWorkflowMysqlIT.Run run = run();

        MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { }, threads -> List.of(), cleanups::incrementAndGet);

        assertThat(run.allStopped).isTrue();
        assertThat(cleanups).hasValue(1);
        ItThreadControl.requireNoAbandoned();
    }

    /** fix1 #1: dọn lỗi (vd. remaining != 0) sau khi mọi luồng đã dừng → abandoned, ném lại đúng lỗi dọn, ca sau bị chặn. */
    @Test
    void cleanupFailureMarksAbandonedAndRethrowsTheSameCleanupFailure() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError cleanupFailure = new AssertionError("còn sót dữ liệu sau cleanup");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> List.of(), () -> { throw cleanupFailure; }));

        assertThat(thrown).isSameAs(cleanupFailure);
        assertThat(thrown.getSuppressed()).isEmpty();
        assertThat(run.allStopped).isTrue();
        assertThatThrownBy(ItThreadControl::requireNoAbandoned)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cleanup lỗi (AssertionError)")
                .hasMessageContaining("t-mw");
    }

    /** fix1 #1: thân test và dọn cùng lỗi → lỗi thân là primary, lỗi dọn là suppressed, ca sau vẫn bị chặn. */
    @Test
    void bodyAndCleanupFailuresKeepTheBodyPrimaryAndStillBlockLaterCases() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError bodyFailure = new AssertionError("thân test lỗi");
        IllegalStateException cleanupFailure = new IllegalStateException("DELETE lỗi");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { throw bodyFailure; },
                threads -> List.of(), () -> { throw cleanupFailure; }));

        assertThat(thrown).isSameAs(bodyFailure);
        assertThat(thrown.getSuppressed()).containsExactly(cleanupFailure);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cleanup lỗi (IllegalStateException)");
    }

    /** fix1 #1: bộ đánh dấu (điểm tiêm) lỗi → lỗi dọn vẫn là lỗi ném ra, lỗi đánh dấu chỉ suppressed, cờ chung vẫn được đặt. */
    @Test
    void failingMarkerOnCleanupFailureStaysSuppressedAndTheFallbackStillBlocksLaterCases() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError cleanupFailure = new AssertionError("còn sót dữ liệu");
        IllegalStateException markerFailure = new IllegalStateException("đánh dấu lỗi");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> List.of(), () -> { throw cleanupFailure; }, description -> { throw markerFailure; }));

        assertThat(thrown).isSameAs(cleanupFailure);
        assertThat(thrown.getSuppressed()).containsExactly(markerFailure);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("đánh dấu chính lỗi")
                .hasMessageContaining("cleanup lỗi (AssertionError)");
    }

    /** Cùng điểm tiêm ở nhánh bước dừng lỗi: lỗi dừng là lỗi ném ra, lỗi đánh dấu suppressed, không dọn, ca sau bị chặn. */
    @Test
    void failingMarkerOnStopFailureKeepsTheStopFailureAndSkipsCleanup() {
        MedicalWorkflowMysqlIT.Run run = run();
        IllegalStateException stopFailure = new IllegalStateException("stopAll lỗi");
        IllegalStateException markerFailure = new IllegalStateException("đánh dấu lỗi");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> { throw stopFailure; }, cleanups::incrementAndGet, description -> { throw markerFailure; }));

        assertThat(thrown).isSameAs(stopFailure);
        assertThat(thrown.getSuppressed()).containsExactly(markerFailure);
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    /** Bộ đánh dấu được tiêm hoạt động bình thường: nhận đúng mô tả có tag/ID; không gọi khi dọn thành công. */
    @Test
    void injectedMarkerReceivesTheTagOnCleanupFailureAndIsNotCalledOnSuccess() throws Throwable {
        List<String> marked = new java.util.ArrayList<>();
        MedicalWorkflowMysqlIT.runWithTeardown(run(), () -> { }, threads -> List.of(), cleanups::incrementAndGet,
                description -> { marked.add(description); return description; });
        assertThat(marked).isEmpty();
        assertThat(cleanups).hasValue(1);

        RuntimeException cleanupFailure = new RuntimeException("DELETE lỗi");
        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run(), () -> { },
                threads -> List.of(), () -> { throw cleanupFailure; }, description -> { marked.add(description); return description; }));

        assertThat(thrown).isSameAs(cleanupFailure);
        assertThat(thrown.getSuppressed()).isEmpty();
        assertThat(marked).singleElement().asString().contains("cleanup lỗi (RuntimeException)").contains("tag=t-mw");
    }

    // ---- fix2: bước diagnostics (helper 6 tham số mà withTeardown của IT dùng) ----

    @Test
    void diagnosticsRunAfterStopAndBeforeCleanup() throws Throwable {
        List<String> order = new java.util.ArrayList<>();
        MedicalWorkflowMysqlIT.runWithTeardown(run(), () -> order.add("body"),
                threads -> { order.add("stop"); return List.of(); },
                () -> order.add("diagnostics"), () -> order.add("cleanup"), ItThreadControl::markAbandoned);

        assertThat(order).containsExactly("body", "stop", "diagnostics", "cleanup");
        ItThreadControl.requireNoAbandoned();
    }

    @Test
    void bodyFailureKeepsPrimaryAndDiagnosticsFailureIsSuppressedWhileCleanupStillRuns() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError bodyFailure = new AssertionError("oracle nghiệp vụ lỗi");
        AssertionError diagnosticsFailure = new AssertionError("đầu dò có lỗi chẩn đoán");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { throw bodyFailure; },
                threads -> List.of(), () -> { throw diagnosticsFailure; }, cleanups::incrementAndGet, ItThreadControl::markAbandoned));

        assertThat(thrown).isSameAs(bodyFailure);
        assertThat(thrown.getSuppressed()).containsExactly(diagnosticsFailure);
        assertThat(cleanups).hasValue(1);
        ItThreadControl.requireNoAbandoned(); // dừng + dọn an toàn: không chặn ca sau
    }

    @Test
    void diagnosticsFailureFailsAnOtherwisePassingCaseAndCleanupStillRuns() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError diagnosticsFailure = new AssertionError("đầu dò có lỗi chẩn đoán");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> List.of(), () -> { throw diagnosticsFailure; }, cleanups::incrementAndGet, ItThreadControl::markAbandoned));

        assertThat(thrown).isSameAs(diagnosticsFailure);
        assertThat(thrown.getSuppressed()).isEmpty();
        assertThat(cleanups).hasValue(1);
        ItThreadControl.requireNoAbandoned();
    }

    @Test
    void diagnosticsAndCleanupFailuresAreBothKeptAndCleanupFailureStillBlocksLaterCases() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError diagnosticsFailure = new AssertionError("đầu dò có lỗi chẩn đoán");
        AssertionError cleanupFailure = new AssertionError("còn sót dữ liệu");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> List.of(), () -> { throw diagnosticsFailure; }, () -> { throw cleanupFailure; },
                ItThreadControl::markAbandoned));

        assertThat(thrown).isSameAs(diagnosticsFailure);
        assertThat(thrown.getSuppressed()).containsExactly(cleanupFailure);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cleanup lỗi (AssertionError)");
    }

    @Test
    void bodyDiagnosticsAndCleanupFailuresKeepBodyPrimaryAndLoseNothing() {
        MedicalWorkflowMysqlIT.Run run = run();
        AssertionError bodyFailure = new AssertionError("thân lỗi");
        AssertionError diagnosticsFailure = new AssertionError("chẩn đoán lỗi");
        IllegalStateException cleanupFailure = new IllegalStateException("DELETE lỗi");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { throw bodyFailure; },
                threads -> List.of(), () -> { throw diagnosticsFailure; }, () -> { throw cleanupFailure; },
                ItThreadControl::markAbandoned));

        assertThat(thrown).isSameAs(bodyFailure);
        assertThat(thrown.getSuppressed()).containsExactly(diagnosticsFailure, cleanupFailure);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void diagnosticsAreNotTakenAsFinalWhileThreadsAreStillAlive() {
        MedicalWorkflowMysqlIT.Run run = run();
        MedicalWorkflowMysqlIT.Actor stuck = run.add(actor("it-mw-x-d", null, null, false));
        AtomicInteger diagnostics = new AtomicInteger();

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> List.of(stuck), diagnostics::incrementAndGet, cleanups::incrementAndGet, ItThreadControl::markAbandoned));

        assertThat(thrown).isInstanceOf(AssertionError.class).hasMessageContaining("it-mw-x-d");
        assertThat(diagnostics).hasValue(0);
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void diagnosticsAreSkippedWhenTheStopStepFails() {
        MedicalWorkflowMysqlIT.Run run = run();
        AtomicInteger diagnostics = new AtomicInteger();
        IllegalStateException stopFailure = new IllegalStateException("stopAll lỗi");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { },
                threads -> { throw stopFailure; }, diagnostics::incrementAndGet, cleanups::incrementAndGet,
                ItThreadControl::markAbandoned));

        assertThat(thrown).isSameAs(stopFailure);
        assertThat(diagnostics).hasValue(0);
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    /** Thân test lỗi khi holder còn giữ và worker còn chờ go: teardown nhả cả hai, dừng thật rồi mới dọn. */
    @Test
    void bodyFailureReleasesWaitingAndHoldingActorsBeforeTheRealStopAndCleanup() throws InterruptedException {
        MedicalWorkflowMysqlIT.Run run = run();
        MedicalWorkflowMysqlIT.Actor holder = run.add(actor("it-mw-t-h", null, "giu", true));
        MedicalWorkflowMysqlIT.Actor waiting = run.add(actor("it-mw-t-w", "nap", "xong", false));
        holder.start();
        waiting.start();
        holder.awaitActed();
        waiting.awaitPreloaded();
        AssertionError bodyFailure = new AssertionError("thân test lỗi giữa chừng");

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.runWithTeardown(run, () -> { throw bodyFailure; },
                threads -> ItThreadControl.stopAll(threads, SHORT, SHORT), cleanups::incrementAndGet));

        assertThat(thrown).isSameAs(bodyFailure);
        assertThat(run.allStopped).isTrue();
        assertThat(cleanups).hasValue(1);
        assertThat(holder.isAlive()).isFalse();
        assertThat(waiting.isAlive()).isFalse();
        assertThat(holder.result).isEqualTo("giu");
        assertThat(waiting.preloadResult).isEqualTo("nap");
        assertThat(waiting.result).isEqualTo("xong");
        ItThreadControl.requireNoAbandoned();
    }

    @Test
    void actorKeepsTheActionErrorSeparateFromCommitAndAlwaysOpensItsLatches() throws InterruptedException {
        IllegalStateException failure = new IllegalStateException("lỗi nghiệp vụ");
        MedicalWorkflowMysqlIT.Actor failing = actor("it-mw-t-e", null, failure, false);

        failing.start();
        failing.join(SHORT.toMillis());

        assertThat(failing.isAlive()).isFalse();
        assertThat(failing.error).isSameAs(failure);
        assertThat(failing.commitError).isNull();
        assertThat(failing.acted.getCount()).isZero();
        assertThat(failing.preloaded.getCount()).as("không treo người chờ nạp trước").isZero();
        assertThat(failing.milestone()).isEqualTo("it-mw-t-e:ket thuc");
    }

    @Test
    void interruptedWaitingActorEndsWithAnErrorInsteadOfRunningItsAction() throws InterruptedException {
        MedicalWorkflowMysqlIT.Actor waiting = actor("it-mw-t-i", "nap", "khong duoc chay", false);
        waiting.start();
        waiting.awaitPreloaded();

        waiting.interrupt();
        waiting.join(SHORT.toMillis());

        assertThat(waiting.isAlive()).isFalse();
        assertThat(waiting.result).isNull();
        assertThat(waiting.error).isInstanceOf(IllegalStateException.class).hasCauseInstanceOf(InterruptedException.class);
    }
}
