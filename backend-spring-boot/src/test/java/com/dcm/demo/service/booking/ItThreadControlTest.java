package com.dcm.demo.service.booking;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Helper điều khiển luồng/dọn dẹp của IT — chỉ với Thread Java thuần, KHÔNG có DB. Không phải bằng chứng rằng
 * worker JDBC thật đã dừng; chỉ chứng minh các đường thoát của helper đúng.
 */
class ItThreadControlTest {
    private final List<Thread> started = new ArrayList<>();
    private final CountDownLatch releaseStubborn = new CountDownLatch(1);

    @AfterEach
    void stopEverything() throws InterruptedException {
        releaseStubborn.countDown();
        for (Thread thread : started) {
            thread.interrupt();
            thread.join(2000);
        }
        ItThreadControl.resetForTest();
    }

    private Thread start(Runnable body) {
        Thread thread = new Thread(body);
        thread.setDaemon(true);
        started.add(thread);
        thread.start();
        return thread;
    }

    @Test
    void finishedThreadsAreReportedStoppedWithoutInterrupt() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Thread quick = start(done::countDown);

        assertThat(ItThreadControl.stopAll(List.of(quick), Duration.ofSeconds(2), Duration.ofSeconds(1))).isEmpty();
        assertThat(quick.isInterrupted()).isFalse();
    }

    @Test
    void interruptibleThreadIsInterruptedAfterTheFirstWaitAndThenStops() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        Thread sleeper = start(() -> {
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                interrupted.countDown();
            }
        });

        List<Thread> alive = ItThreadControl.stopAll(List.of(sleeper), Duration.ofMillis(200), Duration.ofSeconds(2));

        assertThat(alive).isEmpty();
        assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void threadThatIgnoresInterruptIsReportedStillAlive() throws Exception {
        Thread stubborn = start(() -> {
            while (releaseStubborn.getCount() > 0) {
                try {
                    releaseStubborn.await();
                } catch (InterruptedException ignored) {
                    // mô phỏng luồng không phản hồi interrupt
                }
            }
        });

        List<Thread> alive = ItThreadControl.stopAll(List.of(stubborn), Duration.ofMillis(100), Duration.ofMillis(200));

        assertThat(alive).containsExactly(stubborn);
    }

    @Test
    void primaryFailureIsKeptAndTeardownFailuresAreSuppressed() {
        AssertionError original = new AssertionError("lỗi gốc");
        List<String> ran = new ArrayList<>();

        assertThatThrownBy(() -> ItThreadControl.runWithTeardown(
                () -> {
                    throw original;
                },
                () -> {
                    ran.add("nhả holder");
                    throw new IllegalStateException("holder không dừng");
                },
                () -> ran.add("dọn dữ liệu")))
                .isSameAs(original)
                .satisfies(t -> assertThat(t.getSuppressed()).singleElement()
                        .satisfies(s -> assertThat(s).hasMessage("holder không dừng")));
        assertThat(ran).containsExactly("nhả holder", "dọn dữ liệu");
    }

    @Test
    void teardownFailureSurfacesWhenTheBodySucceeded() {
        assertThatThrownBy(() -> ItThreadControl.runWithTeardown(() -> {
        }, () -> {
            throw new IllegalStateException("cleanup lỗi");
        })).hasMessage("cleanup lỗi");
    }

    @Test
    void abandonedRunBlocksLaterCases() {
        ItThreadControl.requireNoAbandoned();

        String message = ItThreadControl.markAbandoned("tag=b1234 ids=[...]");

        assertThat(message).contains("KHÔNG dọn dữ liệu").contains("tag=b1234");
        assertThatThrownBy(ItThreadControl::requireNoAbandoned).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tag=b1234");
    }
}
