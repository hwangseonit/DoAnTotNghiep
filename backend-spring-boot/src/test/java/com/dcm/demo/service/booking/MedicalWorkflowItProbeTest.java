package com.dcm.demo.service.booking;

import com.dcm.demo.service.medical.RowLocks;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Đầu dò {@link MedicalWorkflowItProbe} trên lớp {@link RowLocks} PRODUCTION, không DB/Spring context: EntityManager
 * null, chỉ gọi nhánh không chạm EntityManager ({@code componentIdsOf(null)}) và nhánh lỗi do EntityManager null.
 * Chứng minh proxy chỉ quan sát (kết quả/lỗi giữ nguyên) và ghi đúng ENTER/EXIT/FAIL; không chứng minh khóa thật.
 */
class MedicalWorkflowItProbeTest {
    private final MedicalWorkflowItProbe probe = new MedicalWorkflowItProbe();
    private final RowLocks target = new RowLocks(null);
    private final RowLocks wrapped = MedicalWorkflowItProbe.wrap(target, () -> probe);
    private final String me = Thread.currentThread().getName();

    @AfterEach
    void resetTransactionFlag() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void wrapsTheProductionClassAndRecordsEnterThenExitWithoutChangingTheResult() throws InterruptedException {
        assertThat(AopUtils.isCglibProxy(wrapped)).isTrue();
        assertThat(AopUtils.getTargetClass(wrapped)).isEqualTo(RowLocks.class);

        assertThat(wrapped.componentIdsOf(null)).isEmpty();

        assertThat(probe.events()).extracting(MedicalWorkflowItProbe.Event::phase)
                .containsExactly(MedicalWorkflowItProbe.Phase.ENTER, MedicalWorkflowItProbe.Phase.EXIT);
        assertThat(probe.find(me, "componentIdsOf", null, MedicalWorkflowItProbe.Phase.EXIT)).hasValueSatisfying(e -> {
            assertThat(e.isolation()).as("ngoài transaction không đọc isolation").isNull();
            assertThat(e.failure()).isNull();
        });
        assertThat(probe.exitSequence(me)).containsExactly("componentIdsOf:null");
        assertThat(probe.leftWithin(me, "componentIdsOf", null, Duration.ofMillis(50))).isTrue();
        assertThat(probe.lockFailures()).isEmpty();
    }

    @Test
    void readsIsolationOnlyInsideAnActualTransaction() {
        AtomicInteger reads = new AtomicInteger();
        probe.useIsolationReaderForTest(() -> {
            reads.incrementAndGet();
            return "REPEATABLE-READ";
        });

        wrapped.componentIdsOf(null);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        wrapped.componentIdsOf(null);

        assertThat(reads).hasValue(1);
        assertThat(probe.events()).filteredOn(e -> e.phase() == MedicalWorkflowItProbe.Phase.EXIT)
                .extracting(MedicalWorkflowItProbe.Event::isolation).containsExactly(null, "REPEATABLE-READ");
    }

    /** fix1 #3 (ví dụ của review): đọc isolation lỗi không được thay kết quả của lời gọi production đã thành công. */
    @Test
    void productionResultSurvivesAFailingIsolationRead() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        probe.useIsolationReaderForTest(() -> {
            throw new IllegalStateException("đọc isolation lỗi");
        });

        java.util.List<Integer> result = wrapped.componentIdsOf(null);

        assertThat(result).isSameAs(target.componentIdsOf(null)).isEmpty();
        // lời gọi được ghi là RA thành công (không phải FAIL của RowLocks), isolation không có
        assertThat(probe.find(me, "componentIdsOf", null, MedicalWorkflowItProbe.Phase.EXIT))
                .hasValueSatisfying(e -> assertThat(e.isolation()).isNull());
        assertThat(probe.find(me, "componentIdsOf", null, MedicalWorkflowItProbe.Phase.FAIL)).isEmpty();
        assertThat(probe.lockFailures()).isEmpty();
        // lỗi của đầu dò được giữ riêng để IT kiểm bằng assertion riêng
        assertThat(probe.diagnostics()).singleElement().satisfies(d -> {
            assertThat(d.method()).isEqualTo("componentIdsOf");
            assertThat(d.step()).isEqualTo("doc isolation sau EXIT");
            assertThat(d.chain()).containsExactly(IllegalStateException.class.getName());
        });
        Throwable separate = catchThrowable(() -> assertThat(probe.diagnostics()).isEmpty());
        assertThat(separate).as("assertion riêng của IT bắt được lỗi chẩn đoán").isInstanceOf(AssertionError.class);
        probe.clear();
        assertThat(probe.diagnostics()).isEmpty();
    }

    /** fix1 #3: production lỗi VÀ đọc isolation lỗi → ném lại đúng instance lỗi production; FAIL + chẩn đoán ghi riêng. */
    @Test
    void productionFailureIsRethrownAsTheSameInstanceEvenWhenTheIsolationReadAlsoFails() {
        EntityManager em = mock(EntityManager.class);
        RuntimeException productionFailure = new IllegalArgumentException("lỗi production");
        when(em.createQuery(anyString(), eq(Integer.class))).thenThrow(productionFailure);
        RowLocks failingWrapped = MedicalWorkflowItProbe.wrap(new RowLocks(em), () -> probe);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        probe.useIsolationReaderForTest(() -> {
            throw new IllegalStateException("đọc isolation lỗi");
        });

        Throwable thrown = catchThrowable(() -> failingWrapped.componentIdsOf(9));

        assertThat(thrown).isSameAs(productionFailure);
        assertThat(probe.find(me, "componentIdsOf", 9, MedicalWorkflowItProbe.Phase.FAIL)).hasValueSatisfying(e -> {
            assertThat(e.failure().chain()).containsExactly(IllegalArgumentException.class.getName());
            assertThat(e.isolation()).isNull();
        });
        assertThat(probe.find(me, "componentIdsOf", 9, MedicalWorkflowItProbe.Phase.EXIT)).isEmpty();
        assertThat(probe.diagnostics()).singleElement()
                .satisfies(d -> assertThat(d.step()).isEqualTo("doc isolation sau FAIL"));
    }

    /** Đọc isolation thành công trên đường FAIL: sự kiện FAIL mang isolation, không có chẩn đoán. */
    @Test
    void isolationIsAlsoRecordedOnTheFailurePath() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        probe.useIsolationReaderForTest(() -> "READ-COMMITTED");

        Throwable thrown = catchThrowable(() -> wrapped.componentIdsOf(7));

        assertThat(thrown).isInstanceOf(NullPointerException.class);
        assertThat(probe.find(me, "componentIdsOf", 7, MedicalWorkflowItProbe.Phase.FAIL))
                .hasValueSatisfying(e -> assertThat(e.isolation()).isEqualTo("READ-COMMITTED"));
        assertThat(probe.diagnostics()).isEmpty();
    }

    @Test
    void failureIsRethrownUnchangedAndRecordedAsNonLockFailure() throws InterruptedException {
        Throwable thrown = catchThrowable(() -> wrapped.componentIdsOf(7));

        assertThat(thrown).isInstanceOf(NullPointerException.class);
        assertThat(probe.find(me, "componentIdsOf", 7, MedicalWorkflowItProbe.Phase.FAIL)).hasValueSatisfying(e ->
                assertThat(e.failure().source()).isEqualTo(BookingItProbe.Source.OTHER));
        assertThat(probe.find(me, "componentIdsOf", 7, MedicalWorkflowItProbe.Phase.EXIT)).isEmpty();
        assertThat(probe.exitedArgs(me, "componentIdsOf")).isEmpty();
        assertThat(probe.lockFailures()).as("lỗi không phải khóa không bị tính là deadlock/timeout").isEmpty();
        assertThat(probe.leftWithin(me, "componentIdsOf", 7, Duration.ofMillis(50))).as("FAIL cũng là đã ra").isTrue();
    }

    @Test
    void enteredButNotLeftIsReportedAsWaiting() throws InterruptedException {
        probe.record("record", 5, MedicalWorkflowItProbe.Phase.ENTER, null, null);

        assertThat(probe.awaitEntered(me, "record", 5, Duration.ofMillis(50))).isTrue();
        assertThat(probe.awaitEntered(me, "record", 6, Duration.ofMillis(50))).isFalse();
        assertThat(probe.leftWithin(me, "record", 5, Duration.ofMillis(100))).isFalse();
        probe.clear();
        assertThat(probe.events()).isEmpty();
    }

    @Test
    void firstIntegerArgSkipsNonIntegerArguments() {
        assertThat(MedicalWorkflowItProbe.firstIntegerArg(new Object[]{"x", 3L, 9, 4})).isEqualTo(9);
        assertThat(MedicalWorkflowItProbe.firstIntegerArg(new Object[]{"x"})).isNull();
        assertThat(MedicalWorkflowItProbe.firstIntegerArg(null)).isNull();
    }
}
