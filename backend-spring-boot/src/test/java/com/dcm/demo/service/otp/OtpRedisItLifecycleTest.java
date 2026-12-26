package com.dcm.demo.service.otp;

import com.dcm.demo.service.otp.OtpRedisItRun.CloseFailedException;
import com.dcm.demo.service.otp.OtpRedisItTargetTest.FakeBackend;
import com.dcm.demo.service.otp.OtpRedisItTeardown.AbandonedState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * OTP-Redis-IT-PREP-fix1: vòng đời backend của lượt Redis IT — KHÔNG kết nối Redis (kể cả PING). Đi qua đường gọi
 * thật {@link OtpRedisItRun#open}, {@link OtpRedisItRun#close} và {@link OtpRedisItRun.LettuceBackend#connect} với
 * backend giả và {@link LettuceConnectionFactory} giả (ghi đè init/start/destroy, không gọi super nên không cấp phát
 * client). Lỗi ghi hồ sơ được tiêm bằng cách đặt file ownership chỉ-đọc. Không chứng minh Lettuce/Redis thật đã đóng.
 */
class OtpRedisItLifecycleTest {
    @TempDir
    Path root;

    private final AbandonedState state = new AbandonedState();
    private final AtomicInteger connectorCalls = new AtomicInteger();
    private final List<Path> readOnly = new ArrayList<>();

    @AfterEach
    void restoreWritable() {
        readOnly.forEach(p -> p.toFile().setWritable(true));
    }

    // ---- tiện ích ----

    private OtpRedisItRun open(BiFunction<OtpRedisItTarget.Settings, String, OtpRedisItRun.Backend> connector) {
        Map<String, String> props = OtpRedisItTargetTest.enabled(OtpRedisItTarget.OWNERSHIP_ROOT_PROPERTY, root.toString());
        return OtpRedisItRun.open("lifecycle-test", props::get, OtpRedisItTargetTest.env()::get,
                OtpRedisItTargetTest.TEST_APPROVED_DB, state, (settings, runId) -> {
                    connectorCalls.incrementAndGet();
                    return connector.apply(settings, runId);
                });
    }

    private static BiFunction<OtpRedisItTarget.Settings, String, OtpRedisItRun.Backend> fixed(FakeBackend backend) {
        return (settings, runId) -> backend;
    }

    /** Connector trả backend nhưng làm hồ sơ chỉ-đọc → lần ghi READY tiếp theo lỗi I/O. */
    private BiFunction<OtpRedisItTarget.Settings, String, OtpRedisItRun.Backend> readyWillFail(FakeBackend backend) {
        return (settings, runId) -> {
            makeReadOnly(record(runId));
            return backend;
        };
    }

    private Path record(String runId) {
        return root.resolve(OtpRedisItOwnership.DIR_PREFIX + runId).resolve(OtpRedisItOwnership.FILE);
    }

    private void makeReadOnly(Path file) {
        assertThat(file.toFile().setWritable(false)).isTrue();
        readOnly.add(file);
    }

    private long recordDirs() throws IOException {
        try (Stream<Path> dirs = Files.list(root)) {
            return dirs.count();
        }
    }

    private List<String> onlyRecordLines() throws IOException {
        return OtpRedisItTargetTest.ownershipLines(root);
    }

    private static List<String> lines(Path file) throws IOException {
        return Files.readAllLines(file, StandardCharsets.UTF_8);
    }

    /** Lượt/lớp sau trong cùng JVM bị chặn TRƯỚC connector và trước khi tạo hồ sơ mới. */
    private void assertNextRunBlockedBeforeConnector() throws IOException {
        int calls = connectorCalls.get();
        long dirs = recordDirs();
        assertThatThrownBy(() -> open(fixed(new FakeBackend(7)))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("abandoned");
        assertThat(connectorCalls).as("connector lượt sau không được gọi").hasValue(calls);
        assertThat(recordDirs()).as("không tạo hồ sơ ownership mới").isEqualTo(dirs);
    }

    private static boolean hasSuppressed(Throwable t, Class<? extends Throwable> type) {
        return Arrays.stream(t.getSuppressed()).anyMatch(type::isInstance);
    }

    // ---- finding 1: lỗi sau khi tạo backend → luôn đóng ----

    @Test
    void aReadyWriteFailureAfterASuccessfulProbeClosesTheBackend() throws IOException {
        FakeBackend backend = new FakeBackend(7);
        assertThatThrownBy(() -> open(readyWillFail(backend))).isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("ghi hồ sơ ownership thất bại")
                .satisfies(e -> assertThat(hasSuppressed(e, CloseFailedException.class)).isFalse());
        assertThat(backend.closed).as("backend được đóng dù open() chưa trả Run").isEqualTo(1);
        assertThat(backend.writes()).isEmpty();
        assertThat(state.isAbandoned()).as("đóng thành công → không abandoned").isFalse();
        assertThat(onlyRecordLines()).contains("state=OPENED").doesNotContain("state=READY");
    }

    @Test
    void aReadyWriteFailureWithAFailedCloseKeepsThePrimaryErrorAndAbandonsEvenThoughTheRecordIsUnwritable()
            throws IOException {
        FakeBackend backend = new FakeBackend(7);
        backend.closeFailure = new IllegalStateException("close lỗi (giả)");
        assertThatThrownBy(() -> open(readyWillFail(backend))).isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("ghi hồ sơ ownership thất bại")
                .satisfies(e -> {
                    assertThat(hasSuppressed(e, CloseFailedException.class)).as("lỗi đóng là suppressed").isTrue();
                    assertThat(hasSuppressed(e, UncheckedIOException.class)).as("lỗi ghi trạng thái là suppressed").isTrue();
                });
        assertThat(backend.closed).isEqualTo(1);
        assertThat(state.isAbandoned()).as("abandoned trong RAM dù không ghi được hồ sơ").isTrue();
        assertNextRunBlockedBeforeConnector();
    }

    @Test
    void aFailedProbeClosesTheBackendWithoutAbandoning() throws IOException {
        FakeBackend backend = new FakeBackend(3);   // sai DB
        assertThatThrownBy(() -> open(fixed(backend))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("logical DB");
        assertThat(backend.closed).isEqualTo(1);
        assertThat(state.isAbandoned()).isFalse();
        assertThat(onlyRecordLines()).anyMatch(l -> l.startsWith("state=ABORTED_BEFORE_WRITE"))
                .noneMatch(l -> l.startsWith("state=CLOSE_FAILED"));
    }

    @Test
    void aFailedProbeWithAFailedCloseKeepsTheProbeErrorRecordsCloseFailedAndAbandons() throws IOException {
        FakeBackend backend = new FakeBackend(3);
        backend.closeFailure = new IllegalStateException("close lỗi (giả)");
        assertThatThrownBy(() -> open(fixed(backend))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("logical DB")
                .satisfies(e -> assertThat(hasSuppressed(e, CloseFailedException.class)).isTrue());
        assertThat(state.isAbandoned()).isTrue();
        assertThat(onlyRecordLines()).anyMatch(l -> l.startsWith("state=ABORTED_BEFORE_WRITE"))
                .anyMatch(l -> l.startsWith("state=CLOSE_FAILED"));
        assertNextRunBlockedBeforeConnector();
    }

    // ---- finding 1: connector tự giải phóng tài nguyên khởi tạo dở (LettuceBackend.connect thật, factory giả) ----

    enum Stage { INIT, START, BUILD }

    /** Factory giả: ghi đè init/start/destroy, KHÔNG gọi super → không tạo client, không kết nối. */
    static final class FakeFactory extends LettuceConnectionFactory {
        Stage failAt;
        RuntimeException destroyFailure;
        int inits;
        int starts;
        int destroys;

        @Override
        public void afterPropertiesSet() {
            inits++;
            if (failAt == Stage.INIT) throw new IllegalStateException("init lỗi (giả)");
        }

        @Override
        public void start() {
            starts++;
            if (failAt == Stage.START) throw new IllegalStateException("start lỗi (giả)");
        }

        @Override
        public void destroy() {
            destroys++;
            if (destroyFailure != null) throw destroyFailure;
        }
    }

    private static BiFunction<OtpRedisItTarget.Settings, String, OtpRedisItRun.Backend> lettuce(FakeFactory factory,
                                                                                                 FakeBackend built) {
        return (settings, runId) -> OtpRedisItRun.LettuceBackend.connect(factory, f -> {
            if (factory.failAt == Stage.BUILD) throw new IllegalStateException("dựng template lỗi (giả)");
            return built;
        });
    }

    @ParameterizedTest
    @EnumSource(Stage.class)
    void aConnectorFailingDuringInitialisationReleasesWhatItCreated(Stage stage) throws IOException {
        FakeFactory factory = new FakeFactory();
        factory.failAt = stage;
        FakeBackend built = new FakeBackend(7);
        assertThatThrownBy(() -> open(lettuce(factory, built))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lỗi (giả)")
                .satisfies(e -> assertThat(hasSuppressed(e, CloseFailedException.class)).isFalse());
        assertThat(factory.destroys).as("factory khởi tạo dở được destroy đúng một lần").isEqualTo(1);
        assertThat(built.closed).isZero();
        assertThat(state.isAbandoned()).isFalse();
        assertThat(onlyRecordLines()).anyMatch(l -> l.startsWith("state=ABORTED_BEFORE_WRITE reason=connector lỗi"))
                .noneMatch(l -> l.startsWith("claim ") || l.equals("state=READY"));
    }

    @ParameterizedTest
    @EnumSource(Stage.class)
    void aConnectorThatCannotReleaseItsFactoryKeepsThePrimaryErrorAndAbandons(Stage stage) throws IOException {
        FakeFactory factory = new FakeFactory();
        factory.failAt = stage;
        RuntimeException destroyFailure = new IllegalStateException("destroy lỗi (giả)");
        factory.destroyFailure = destroyFailure;
        assertThatThrownBy(() -> open(lettuce(factory, new FakeBackend(7)))).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("destroy")
                .satisfies(e -> assertThat(Arrays.stream(e.getSuppressed())
                        .filter(CloseFailedException.class::isInstance).map(Throwable::getCause))
                        .containsExactly(destroyFailure));
        assertThat(state.isAbandoned()).isTrue();
        assertThat(onlyRecordLines()).anyMatch(l -> l.startsWith("state=CLOSE_FAILED"));
        assertNextRunBlockedBeforeConnector();
    }

    @Test
    void aSuccessfulConnectInitialisesStartsAndDoesNotDestroy() {
        FakeFactory factory = new FakeFactory();
        FakeBackend built = new FakeBackend(7);
        OtpRedisItRun.Backend backend = OtpRedisItRun.LettuceBackend.connect(factory, f -> built);
        assertThat(backend).isSameAs(built);
        assertThat(factory.inits).isEqualTo(1);
        assertThat(factory.starts).isEqualTo(1);
        assertThat(factory.destroys).isZero();
    }

    // ---- finding 2: close thất bại → abandoned, không ghi CLEANED ----

    @Test
    void aFailedCloseAtTheEndOfARunAbandonsAndNeverRecordsCleaned() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(fixed(backend));
        OtpRedisItRun other = open(fixed(new FakeBackend(7)));   // lượt khác đang mở cùng JVM
        run.inCase(c -> {
            c.phone();
            c.addStopper(() -> true);
        });
        assertThat(backend.deleted).hasSize(3);
        backend.closeFailure = new IllegalStateException("close lỗi (giả)");

        // fix2: lỗi gốc duy nhất là lỗi đóng → ném chính CloseFailedException
        assertThatThrownBy(run::close).isInstanceOf(CloseFailedException.class);
        assertThat(state.isAbandoned()).isTrue();
        List<String> lines = lines(record(run.runId()));
        assertThat(lines).contains("state=KEYS_CLEANED").anyMatch(l -> l.startsWith("state=CLOSE_FAILED"))
                .doesNotContain("state=CLEANED", "state=CONNECTION_CLOSED");

        // ca sau của lượt khác bị chặn trước thân ca/fixture; lớp sau bị chặn trước connector
        AtomicInteger bodies = new AtomicInteger();
        assertThatThrownBy(() -> other.inCase(c -> bodies.incrementAndGet()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("abandoned");
        assertThat(bodies).hasValue(0);
        assertNextRunBlockedBeforeConnector();
        other.close();
        assertThat(lines(record(other.runId()))).doesNotContain("state=CLEANED");
    }

    @Test
    void aFailedCloseWithAnUnwritableRecordStillAbandonsInMemory() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(fixed(backend));
        backend.closeFailure = new IllegalStateException("close lỗi (giả)");
        makeReadOnly(record(run.runId()));
        // fix2: lỗi gốc là lần ghi KEYS_CLEANED; lỗi đóng và lỗi ghi CLOSE_FAILED là suppressed
        assertThatThrownBy(run::close).isInstanceOf(UncheckedIOException.class)
                .satisfies(e -> {
                    assertThat(hasSuppressed(e, CloseFailedException.class)).isTrue();
                    assertThat(hasSuppressed(e, UncheckedIOException.class)).isTrue();
                });
        assertThat(backend.closed).isEqualTo(1);
        assertThat(state.isAbandoned()).isTrue();
        assertNextRunBlockedBeforeConnector();
    }

    @Test
    void aFailedCloseOfAnAlreadyAbandonedRunIsReportedToo() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(fixed(backend));
        assertThatThrownBy(() -> run.inCase(c -> c.addStopper(() -> false))).isInstanceOf(IllegalStateException.class);
        backend.closeFailure = new IllegalStateException("close lỗi (giả)");
        assertThatThrownBy(run::close).isInstanceOf(CloseFailedException.class);
        assertThat(lines(record(run.runId()))).anyMatch(l -> l.startsWith("state=ABANDONED"))
                .anyMatch(l -> l.startsWith("state=CLOSE_FAILED")).doesNotContain("state=CLEANED");
    }

    // ---- PREP-fix2: cleanup lỗi (kể cả Error) không được bỏ qua bước đóng / abandoned ----

    @Test
    void anAssertionErrorDuringCleanupStillClosesTheBackendAbandonsAndIsRethrown() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(fixed(backend));
        AssertionError scanError = new AssertionError("scan lỗi (giả)");
        backend.scanFailure = scanError;

        assertThatThrownBy(run::close).as("lỗi gốc được ném nguyên vẹn").isSameAs(scanError);
        assertThat(scanError.getSuppressed()).isEmpty();
        assertThat(backend.closed).as("backend vẫn được đóng (finally)").isEqualTo(1);
        assertThat(state.isAbandoned()).isTrue();
        assertThat(lines(record(run.runId()))).contains("state=CONNECTION_CLOSED")
                .doesNotContain("state=KEYS_CLEANED", "state=CLEANED");
        assertNextRunBlockedBeforeConnector();

        run.close();   // gọi lại: không thử đóng lần hai, không ném
        assertThat(backend.closed).isEqualTo(1);
    }

    @Test
    void aCleanupErrorAndAFailedCloseKeepTheCleanupErrorAsPrimary() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(fixed(backend));
        AssertionError scanError = new AssertionError("scan lỗi (giả)");
        backend.scanFailure = scanError;
        backend.closeFailure = new IllegalStateException("close lỗi (giả)");

        assertThatThrownBy(run::close).isSameAs(scanError);
        assertThat(scanError.getSuppressed()).hasSize(1).allMatch(CloseFailedException.class::isInstance);
        assertThat(backend.closed).isEqualTo(1);
        assertThat(state.isAbandoned()).isTrue();
        assertThat(lines(record(run.runId()))).anyMatch(l -> l.startsWith("state=CLOSE_FAILED"))
                .doesNotContain("state=CLEANED", "state=CONNECTION_CLOSED", "state=KEYS_CLEANED");
        assertNextRunBlockedBeforeConnector();
    }

    @Test
    void aRuntimeExceptionDuringCleanupStillClosesTheBackendAndAbandons() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(fixed(backend));
        RuntimeException deleteFailure = new IllegalStateException("DEL lỗi (giả)");
        String claimed = run.ownership().prefix() + "LOGIN:{0910000009}:ch";
        run.ownership().claim(claimed);
        backend.keys.add(claimed);
        backend.deleteFailure = deleteFailure;

        assertThatThrownBy(run::close).isSameAs(deleteFailure);
        assertThat(backend.closed).isEqualTo(1);
        assertThat(state.isAbandoned()).isTrue();
        assertThat(lines(record(run.runId()))).doesNotContain("state=CLEANED");
        assertNextRunBlockedBeforeConnector();
    }

    @Test
    void anUnwritableRecordDuringASuccessfulCloseStillClosesTheBackendAndAbandons() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        OtpRedisItRun run = open(fixed(backend));
        makeReadOnly(record(run.runId()));

        assertThatThrownBy(run::close).isInstanceOf(UncheckedIOException.class)
                .satisfies(e -> assertThat(hasSuppressed(e, CloseFailedException.class)).isFalse());
        assertThat(backend.closed).as("ghi hồ sơ lỗi không ngăn đóng backend").isEqualTo(1);
        assertThat(state.isAbandoned()).as("abandoned trong RAM dù không ghi được hồ sơ").isTrue();
        assertThat(lines(record(run.runId()))).doesNotContain("state=CLEANED", "state=KEYS_CLEANED");
        assertNextRunBlockedBeforeConnector();
    }

    @Test
    void aSuccessfulRunRecordsKeyCleanupThenConnectionCloseThenCleaned() throws Throwable {
        FakeBackend backend = new FakeBackend(7);
        try (OtpRedisItRun run = open(fixed(backend))) {
            run.inCase(c -> {
                c.phone();
                c.addStopper(() -> true);
            });
        }
        assertThat(backend.closed).isEqualTo(1);
        assertThat(state.isAbandoned()).isFalse();
        List<String> states = onlyRecordLines().stream().filter(l -> l.startsWith("state=")).toList();
        assertThat(states).containsExactly("state=OPENED", "state=READY", "state=KEYS_CLEANED",
                "state=CONNECTION_CLOSED", "state=CLEANED");
    }
}
