package com.dcm.demo.service.otp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * OTP-Redis-IT-PREP: hàng rào đích Redis IT — KHÔNG kết nối mạng/Redis. Chứng minh cấu hình sai, thiếu opt-in hoặc DB
 * khác DB đã duyệt bị từ chối TRƯỚC khi gọi connector và trước khi tạo hồ sơ ownership; xác nhận đích sau kết nối dùng
 * probe giả. OTP-Redis-IT-R: kiểm thêm đường resolve/open thật với {@code APPROVED_DB = 15}. Không chứng minh hành vi
 * của Redis thật.
 */
class OtpRedisItTargetTest {
    static final String PASSWORD = "mat-khau-gia-cho-test";
    /** Giá trị phê duyệt GIẢ chỉ để kiểm nhánh hợp lệ offline; IT thật dùng {@link OtpRedisItTarget#APPROVED_DB}. */
    static final Integer TEST_APPROVED_DB = 7;

    @TempDir
    Path root;

    static Map<String, String> enabled(String... extra) {
        Map<String, String> map = new HashMap<>();
        map.put(OtpRedisItTarget.ENABLE_PROPERTY, "true");
        map.put(OtpRedisItTarget.DB_PROPERTY, "7");
        for (int i = 0; i < extra.length; i += 2) {
            map.put(extra[i], extra[i + 1]);
        }
        return map;
    }

    static Map<String, String> env() {
        Map<String, String> map = new HashMap<>();
        map.put(OtpRedisItTarget.PASSWORD_ENV, PASSWORD);
        return map;
    }

    static OtpRedisItTarget.Settings resolve(Map<String, String> props, Map<String, String> env) {
        return OtpRedisItTarget.resolve(props::get, env::get, TEST_APPROVED_DB);
    }

    // ---- phê duyệt DB thật: APPROVED_DB = 15 (người dùng duyệt 26/10/2026), đường resolve(...) thật ----

    @Test
    void theApprovedLogicalDbIsPinnedTo15() {
        assertThat(OtpRedisItTarget.APPROVED_DB).as("DB đã duyệt").isEqualTo(15);
    }

    @Test
    void theRealPathAcceptsDb15WhenEverythingElseIsValid() {
        Map<String, String> props = enabled(OtpRedisItTarget.DB_PROPERTY, "15",
                OtpRedisItTarget.HOST_PROPERTY, "127.0.0.1", OtpRedisItTarget.PORT_PROPERTY, "16379");
        OtpRedisItTarget.Settings settings = OtpRedisItTarget.resolve(props::get, env()::get);
        assertThat(settings.db()).isEqualTo(15);
        assertThat(settings.host()).isEqualTo("127.0.0.1");
        assertThat(settings.port()).isEqualTo(16379);
        Map<String, String> defaults = enabled(OtpRedisItTarget.DB_PROPERTY, "15");
        assertThat(OtpRedisItTarget.resolve(defaults::get, env()::get).db()).isEqualTo(15);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1", "7", "14", "16"})
    void theRealPathRejectsAnyOtherRequestedDb(String requested) {
        Map<String, String> props = enabled(OtpRedisItTarget.DB_PROPERTY, requested);
        assertThatThrownBy(() -> OtpRedisItTarget.resolve(props::get, env()::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("khác DB đã duyệt");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"-1", "-15", "015", "15 ", "15.0"})
    void theRealPathRejectsAMissingNegativeOrMalformedDb(String requested) {
        Map<String, String> props = enabled();
        props.put(OtpRedisItTarget.DB_PROPERTY, requested);
        assertThatThrownBy(() -> OtpRedisItTarget.resolve(props::get, env()::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("thiếu hoặc sai định dạng");
    }

    @Test
    void theRealPathStillRejectsMissingOptInWrongHostOrPortAndMissingPassword() {
        Map<String, String> noOptIn = enabled(OtpRedisItTarget.DB_PROPERTY, "15");
        noOptIn.remove(OtpRedisItTarget.ENABLE_PROPERTY);
        assertThatThrownBy(() -> OtpRedisItTarget.resolve(noOptIn::get, env()::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("chưa được bật");
        Map<String, String> host = enabled(OtpRedisItTarget.DB_PROPERTY, "15", OtpRedisItTarget.HOST_PROPERTY, "localhost");
        assertThatThrownBy(() -> OtpRedisItTarget.resolve(host::get, env()::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("host phải đúng 127.0.0.1");
        Map<String, String> port = enabled(OtpRedisItTarget.DB_PROPERTY, "15", OtpRedisItTarget.PORT_PROPERTY, "6379");
        assertThatThrownBy(() -> OtpRedisItTarget.resolve(port::get, env()::get))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("port phải đúng 16379");
        Map<String, String> db15 = enabled(OtpRedisItTarget.DB_PROPERTY, "15");
        Map<String, String> noPassword = new HashMap<>();
        assertThatThrownBy(() -> OtpRedisItTarget.resolve(db15::get, noPassword::get))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("thiếu biến môi trường " + OtpRedisItTarget.PASSWORD_ENV);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void dbZeroOrNegativeCanNeverBeTheApprovedTarget(int approved) {
        Map<String, String> props = enabled(OtpRedisItTarget.DB_PROPERTY, String.valueOf(approved));
        assertThatThrownBy(() -> OtpRedisItTarget.resolve(props::get, env()::get, approved))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("không dùng DB 0");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"07", "-7", "x", "7 ", " 7", "1000", "7.0"})
    void malformedRequestedDbIsRejected(String requested) {
        Map<String, String> props = enabled();
        props.put(OtpRedisItTarget.DB_PROPERTY, requested);
        assertThatThrownBy(() -> resolve(props, env())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("thiếu hoặc sai định dạng");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1", "8", "15"})
    void aRequestedDbOtherThanTheApprovedOneIsRejected(String requested) {
        Map<String, String> props = enabled(OtpRedisItTarget.DB_PROPERTY, requested);
        assertThatThrownBy(() -> resolve(props, env())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("khác DB đã duyệt");
    }

    // ---- opt-in, host, port, credential ----

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"TRUE", "1", "yes", " true", "true "})
    void missingOrInexactOptInIsRejected(String value) {
        Map<String, String> props = enabled();
        props.put(OtpRedisItTarget.ENABLE_PROPERTY, value);
        assertThatThrownBy(() -> resolve(props, env())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chưa được bật");
    }

    @ParameterizedTest
    @ValueSource(strings = {"localhost", "::1", "0.0.0.0", "127.0.0.1 ", "127.0.0.1,10.0.0.5", "10.0.0.5", ""})
    void anyOtherHostIsRejected(String host) {
        assertThatThrownBy(() -> resolve(enabled(OtpRedisItTarget.HOST_PROPERTY, host), env()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("host phải đúng 127.0.0.1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"6379", "16380", "016379", " 16379", "13306", ""})
    void anyOtherPortIsRejected(String port) {
        assertThatThrownBy(() -> resolve(enabled(OtpRedisItTarget.PORT_PROPERTY, port), env()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("port phải đúng 16379");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void missingPasswordIsRejected(String password) {
        Map<String, String> env = new HashMap<>();
        env.put(OtpRedisItTarget.PASSWORD_ENV, password);
        assertThatThrownBy(() -> resolve(enabled(), env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("thiếu biến môi trường " + OtpRedisItTarget.PASSWORD_ENV);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "co dau cach", "user:pass",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})   // 65 ký tự
    void malformedUsernameIsRejectedWithoutEchoingIt(String username) {
        Map<String, String> env = env();
        env.put(OtpRedisItTarget.USERNAME_ENV, username);
        assertThatThrownBy(() -> resolve(enabled(), env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(OtpRedisItTarget.USERNAME_ENV + " sai định dạng")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(PASSWORD));
    }

    @Test
    void validSettingsAreAcceptedAndNeverPrintCredentials() {
        Map<String, String> env = env();
        env.put(OtpRedisItTarget.USERNAME_ENV, "pk_otp_it_3f9c0a1b2d4e");
        OtpRedisItTarget.Settings settings = resolve(enabled(OtpRedisItTarget.HOST_PROPERTY, "127.0.0.1",
                OtpRedisItTarget.PORT_PROPERTY, "16379"), env);
        assertThat(settings.host()).isEqualTo("127.0.0.1");
        assertThat(settings.port()).isEqualTo(16379);
        assertThat(settings.db()).isEqualTo(7);
        assertThat(settings.toString()).doesNotContain(PASSWORD).doesNotContain("pk_otp_it_3f9c0a1b2d4e")
                .contains("password=***");
        assertThat(resolve(enabled(), env()).username()).isNull();
    }

    @Test
    void violationMessagesNeverContainThePassword() {
        Map<String, String> props = enabled(OtpRedisItTarget.HOST_PROPERTY, "10.0.0.5",
                OtpRedisItTarget.PORT_PROPERTY, "6379", OtpRedisItTarget.DB_PROPERTY, "8");
        assertThatThrownBy(() -> resolve(props, env())).isInstanceOf(IllegalStateException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(PASSWORD).doesNotContain("10.0.0.5"));
    }

    // ---- run ID / prefix ----

    @Test
    void generatedRunIdsGiveDistinctPrefixesOutsideProductionAndLegacyNamespaces() {
        Set<String> prefixes = new LinkedHashSet<>();
        for (int i = 0; i < 50; i++) {
            String runId = OtpRedisItTarget.newRunId();
            assertThat(runId).matches("^[0-9a-f]{12}$");
            String prefix = OtpRedisItTarget.prefixFor(runId);
            assertThat(prefix).matches(RedisOtpStore.IT_PREFIX.pattern()).isNotEqualTo(RedisOtpStore.PREFIX)
                    .doesNotStartWith(RedisOtpStore.PREFIX).doesNotStartWith("otp:");
            prefixes.add(prefix);
        }
        assertThat(prefixes).hasSize(50);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"3F9C0A1B2D4E", "3f9c0a1b2d4", "3f9c0a1b2d4e0", "3f9c0a1b2d4*", "3f9c0a1b2d4g", " 3f9c0a1b2d4"})
    void invalidRunIdsAreRejected(String runId) {
        assertThatThrownBy(() -> OtpRedisItTarget.prefixFor(runId)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- xác nhận đích sau kết nối (probe giả, chỉ đọc) ----

    @Test
    void verifyConnectedAcceptsOnlyTheApprovedStandaloneDbWithAnEmptyNamespace() {
        OtpRedisItTarget.Settings settings = resolve(enabled(), env());
        String prefix = OtpRedisItTarget.prefixFor("3f9c0a1b2d4e");
        FakeBackend ok = new FakeBackend(7);
        OtpRedisItTarget.verifyConnected(settings, prefix, ok);
        assertThat(ok.countPatterns).containsExactly(prefix + "*");

        FakeBackend noPong = new FakeBackend(7);
        noPong.ping = "NOPE";
        FakeBackend cluster = new FakeBackend(7);
        cluster.mode = "cluster";
        FakeBackend otherDb = new FakeBackend(0);
        FakeBackend dirty = new FakeBackend(7);
        dirty.existing = 1;
        FakeBackend failing = new FakeBackend(7);
        failing.probeFailure = new IllegalStateException("CLIENT INFO không hỗ trợ (giả)");
        for (FakeBackend bad : List.of(noPong, cluster, otherDb, dirty, failing)) {
            assertThatThrownBy(() -> OtpRedisItTarget.verifyConnected(settings, prefix, bad))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(bad.writes()).as("probe không ghi").isEmpty();
        }
    }

    // ---- thứ tự mở lượt: guard → ownership → connector → probe; không ghi trước khi xác nhận ----

    private final AtomicInteger connectorCalls = new AtomicInteger();

    private BiFunction<OtpRedisItTarget.Settings, String, OtpRedisItRun.Backend> connector(FakeBackend backend) {
        return (settings, runId) -> {
            connectorCalls.incrementAndGet();
            return backend;
        };
    }

    private Map<String, String> runProps(String... extra) {
        Map<String, String> props = enabled(extra);
        props.put(OtpRedisItTarget.OWNERSHIP_ROOT_PROPERTY, root.toString());
        return props;
    }

    @Test
    void rejectedConfigurationNeverCallsTheConnectorNorCreatesAnOwnershipRecord() throws IOException {
        List<Map<String, String>> bad = new ArrayList<>();
        Map<String, String> noOptIn = runProps();
        noOptIn.remove(OtpRedisItTarget.ENABLE_PROPERTY);
        bad.add(noOptIn);
        bad.add(runProps(OtpRedisItTarget.HOST_PROPERTY, "localhost"));
        bad.add(runProps(OtpRedisItTarget.PORT_PROPERTY, "6379"));
        bad.add(runProps(OtpRedisItTarget.DB_PROPERTY, "8"));
        bad.add(runProps("junit.jupiter.execution.parallel.enabled", "true"));
        for (Map<String, String> props : bad) {
            assertThatThrownBy(() -> OtpRedisItRun.open("test", props::get, env()::get, TEST_APPROVED_DB,
                    new OtpRedisItTeardown.AbandonedState(), connector(new FakeBackend(7))))
                    .isInstanceOf(IllegalStateException.class);
        }
        // Đường thật (APPROVED_DB = 15): DB 0/khác/âm/thiếu, thiếu opt-in, sai host/port đều bị từ chối trước connector
        List<Map<String, String>> realBad = new ArrayList<>();
        for (String db : new String[] {"0", "7", "14", "-1"}) {
            realBad.add(runProps(OtpRedisItTarget.DB_PROPERTY, db));
        }
        Map<String, String> noDb = runProps();
        noDb.remove(OtpRedisItTarget.DB_PROPERTY);
        realBad.add(noDb);
        Map<String, String> realNoOptIn = runProps(OtpRedisItTarget.DB_PROPERTY, "15");
        realNoOptIn.remove(OtpRedisItTarget.ENABLE_PROPERTY);
        realBad.add(realNoOptIn);
        realBad.add(runProps(OtpRedisItTarget.DB_PROPERTY, "15", OtpRedisItTarget.HOST_PROPERTY, "localhost"));
        realBad.add(runProps(OtpRedisItTarget.DB_PROPERTY, "15", OtpRedisItTarget.PORT_PROPERTY, "6379"));
        for (Map<String, String> props : realBad) {
            assertThatThrownBy(() -> OtpRedisItRun.open("test", props::get, env()::get, OtpRedisItTarget.APPROVED_DB,
                    new OtpRedisItTeardown.AbandonedState(), connector(new FakeBackend(15))))
                    .isInstanceOf(IllegalStateException.class);
        }
        assertThat(connectorCalls).hasValue(0);
        try (Stream<Path> entries = Files.list(root)) {
            assertThat(entries).as("không tạo hồ sơ ownership khi guard từ chối").isEmpty();
        }
    }

    @Test
    void missingOwnershipRootIsRejectedBeforeConnecting() {
        Map<String, String> props = enabled();
        assertThatThrownBy(() -> OtpRedisItRun.open("test", props::get, env()::get, TEST_APPROVED_DB,
                new OtpRedisItTeardown.AbandonedState(), connector(new FakeBackend(7))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("thư mục ownership");
        assertThat(connectorCalls).hasValue(0);
    }

    @Test
    void aFailedTargetCheckAfterConnectingAbortsBeforeAnyWriteAndClosesTheConnection() throws IOException {
        FakeBackend wrongDb = new FakeBackend(3);
        Map<String, String> props = runProps();
        assertThatThrownBy(() -> OtpRedisItRun.open("test", props::get, env()::get, TEST_APPROVED_DB,
                new OtpRedisItTeardown.AbandonedState(), connector(wrongDb)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("logical DB");
        assertThat(connectorCalls).hasValue(1);
        assertThat(wrongDb.writes()).isEmpty();
        assertThat(wrongDb.closed).isEqualTo(1);
        List<String> lines = ownershipLines(root);
        assertThat(lines).contains("state=OPENED").anyMatch(l -> l.startsWith("state=ABORTED_BEFORE_WRITE"))
                .noneMatch(l -> l.startsWith("claim "));
    }

    @Test
    void aSuccessfulOpenWritesTheOwnershipRecordBeforeConnectingAndIsReadyWithoutWrites() throws IOException {
        FakeBackend backend = new FakeBackend(7);
        Map<String, String> props = runProps();
        BiFunction<OtpRedisItTarget.Settings, String, OtpRedisItRun.Backend> checking = (settings, runId) -> {
            connectorCalls.incrementAndGet();
            // hồ sơ ownership đã tồn tại (bền) trước khi tạo kết nối
            assertThat(Files.exists(root.resolve(OtpRedisItOwnership.DIR_PREFIX + runId).resolve(OtpRedisItOwnership.FILE)))
                    .isTrue();
            assertThat(settings.db()).isEqualTo(7);
            return backend;
        };
        try (OtpRedisItRun run = OtpRedisItRun.open("test", props::get, env()::get, TEST_APPROVED_DB,
                new OtpRedisItTeardown.AbandonedState(), checking)) {
            assertThat(connectorCalls).hasValue(1);
            assertThat(backend.writes()).isEmpty();
            List<String> lines = ownershipLines(root);
            assertThat(lines).contains("run=" + run.runId(), "target=127.0.0.1:16379", "db=7",
                    "prefix=pk:otp:it:" + run.runId() + ":v1:", "state=OPENED", "state=READY");
            assertThat(String.join("\n", lines)).doesNotContain(PASSWORD);
        }
        assertThat(backend.closed).isEqualTo(1);
        assertThat(ownershipLines(root)).contains("state=CLEANED");
    }

    @Test
    void theRealApprovalOpensARunOnDb15AndClosesItCleanly() throws IOException {
        FakeBackend backend = new FakeBackend(15);
        Map<String, String> props = runProps(OtpRedisItTarget.DB_PROPERTY, "15");
        try (OtpRedisItRun run = OtpRedisItRun.open("test", props::get, env()::get, OtpRedisItTarget.APPROVED_DB,
                new OtpRedisItTeardown.AbandonedState(), connector(backend))) {
            assertThat(connectorCalls).hasValue(1);
            assertThat(backend.writes()).isEmpty();
            assertThat(ownershipLines(root)).contains("run=" + run.runId(), "db=15", "state=READY");
        }
        assertThat(backend.closed).isEqualTo(1);
        assertThat(ownershipLines(root)).contains("state=CLEANED");
    }

    // ---- lớp IT bị khóa sau opt-in ----

    @Test
    void redisItClassesRequireExplicitOptIn() {
        assertThat(Arrays.stream(RedisOtpStoreIT.class.getAnnotationsByType(EnabledIfSystemProperty.class))
                .map(a -> a.named() + "=" + a.matches()))
                .containsExactly(OtpRedisItTarget.ENABLE_PROPERTY + "=true");
        assertThat(Arrays.stream(RedisOtpStoreTtlIT.class.getAnnotationsByType(EnabledIfSystemProperty.class))
                .map(a -> a.named() + "=" + a.matches()))
                .containsExactlyInAnyOrder(OtpRedisItTarget.ENABLE_PROPERTY + "=true",
                        OtpRedisItTarget.WAIT_PROPERTY + "=true");
    }

    // ---- tiện ích dùng chung cho test offline ----

    static List<String> ownershipLines(Path root) throws IOException {
        try (Stream<Path> dirs = Files.list(root)) {
            List<Path> records = dirs.filter(d -> d.getFileName().toString().startsWith(OtpRedisItOwnership.DIR_PREFIX))
                    .toList();
            assertThat(records).hasSize(1);
            return Files.readAllLines(records.get(0).resolve(OtpRedisItOwnership.FILE), StandardCharsets.UTF_8);
        }
    }

    /** Backend giả trong bộ nhớ: probe cấu hình được, ghi lại lệnh xóa/đóng. Không có template (không phải Redis). */
    static final class FakeBackend implements OtpRedisItRun.Backend {
        String ping = "PONG";
        String mode = "standalone";
        final long db;
        long existing;
        RuntimeException probeFailure;
        RuntimeException deleteFailure;
        RuntimeException closeFailure;
        /** Lỗi tiêm vào scanKeys (RuntimeException hoặc Error, vd. AssertionError). */
        Throwable scanFailure;
        int closed;
        final List<String> countPatterns = new ArrayList<>();
        final List<String> deleted = new ArrayList<>();
        final Set<String> keys = new LinkedHashSet<>();

        FakeBackend(long db) {
            this.db = db;
        }

        List<String> writes() {
            return deleted;
        }

        @Override
        public String ping() {
            if (probeFailure != null) throw probeFailure;
            return ping;
        }

        @Override
        public String redisMode() {
            return mode;
        }

        @Override
        public long connectionDb() {
            return db;
        }

        @Override
        public long countKeys(String matchPattern) {
            countPatterns.add(matchPattern);
            return existing;
        }

        @Override
        public List<String> scanKeys(String matchPattern) {
            if (scanFailure instanceof Error error) throw error;
            if (scanFailure instanceof RuntimeException runtime) throw runtime;
            String start = matchPattern.substring(0, matchPattern.length() - 1);
            return keys.stream().filter(k -> k.startsWith(start)).toList();
        }

        @Override
        public boolean exists(String key) {
            return keys.contains(key);
        }

        @Override
        public void delete(String key) {
            if (deleteFailure != null) throw deleteFailure;
            deleted.add(key);
            keys.remove(key);
        }

        @Override
        public StringRedisTemplate template() {
            return null;
        }

        @Override
        public void close() {
            closed++;
            if (closeFailure != null) throw closeFailure;
        }
    }
}
