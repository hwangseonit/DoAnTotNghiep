package com.dcm.demo.service.booking;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Nhánh teardown của {@link ReceptionMysqlIT} (D8-R1-fix2), không DB/Spring: bước dừng luồng được thay bằng lambda để
 * tái hiện lỗi; dọn DB được thay bằng bộ đếm. Không chạy IT và không chứng minh luồng/kết nối JDBC thật đã dừng.
 */
class ReceptionItTeardownTest {
    private final ReceptionItFixture.Ids ids = new ReceptionItFixture.Ids("t-fix2", 1, false, 2, 3, 4, 5, List.of(6));
    private final AtomicInteger cleanups = new AtomicInteger();

    @BeforeEach
    @AfterEach
    void resetAbandoned() {
        ItThreadControl.resetForTest(); // cờ abandoned là static dùng chung trong JVM test
    }

    private ReceptionMysqlIT.Run run() {
        ReceptionMysqlIT.Run run = new ReceptionMysqlIT.Run();
        run.ids = ids;
        return run;
    }

    @Test
    void interruptedStopStepMarksAbandonedKeepsDataAndRethrowsTheOriginalInterruption() {
        ReceptionMysqlIT.Run run = run();
        InterruptedException interrupted = new InterruptedException("join bị ngắt");

        Throwable thrown = catchThrowable(() -> ReceptionMysqlIT.runWithTeardown(run, () -> { },
                threads -> { throw interrupted; }, cleanups::incrementAndGet));

        assertThat(thrown).isSameAs(interrupted);
        assertThat(thrown.getSuppressed()).isEmpty();
        assertThat(run.allStopped).isFalse();
        assertThat(cleanups).hasValue(0);
        // ca sau bị chặn TRƯỚC khi tạo fixture/reset mock/probe (requireNoAbandoned là dòng đầu @BeforeEach của IT)
        assertThatThrownBy(ItThreadControl::requireNoAbandoned)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bước dừng luồng lỗi (InterruptedException)")
                .hasMessageContaining("t-fix2");
    }

    @Test
    void stopFailureAfterABodyFailureKeepsTheBodyFailureAsPrimaryAndStillBlocksLaterCases() {
        ReceptionMysqlIT.Run run = run();
        AssertionError bodyFailure = new AssertionError("thân test lỗi");
        IllegalStateException stopFailure = new IllegalStateException("stopAll lỗi");

        Throwable thrown = catchThrowable(() -> ReceptionMysqlIT.runWithTeardown(run, () -> { throw bodyFailure; },
                threads -> { throw stopFailure; }, cleanups::incrementAndGet));

        assertThat(thrown).isSameAs(bodyFailure);
        assertThat(thrown.getSuppressed()).containsExactly(stopFailure);
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aliveThreadsStillMarkAbandonedAndSkipCleanup() {
        ReceptionMysqlIT.Run run = run();
        Thread stuck = new Thread(() -> { }, "it-rcp-w1");

        Throwable thrown = catchThrowable(() -> ReceptionMysqlIT.runWithTeardown(run, () -> { },
                threads -> List.of(stuck), cleanups::incrementAndGet));

        assertThat(thrown).isInstanceOf(AssertionError.class).hasMessageContaining("it-rcp-w1");
        assertThat(run.allStopped).isFalse();
        assertThat(cleanups).hasValue(0);
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void confirmedStopRunsCleanupOnceAndLeavesNothingAbandoned() throws Throwable {
        ReceptionMysqlIT.Run run = run();

        ReceptionMysqlIT.runWithTeardown(run, () -> { }, threads -> List.of(), cleanups::incrementAndGet);

        assertThat(run.allStopped).isTrue();
        assertThat(cleanups).hasValue(1);
        ItThreadControl.requireNoAbandoned();
    }
}
