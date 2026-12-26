package com.dcm.demo.service.otp;

import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OTP-Redis-IT-PREP: một lượt Redis IT (mỗi lớp IT một lượt, một run ID, một hồ sơ ownership).
 * <p>
 * Thứ tự mở lượt ({@link #open}): kiểm abandoned → guard đích ({@link OtpRedisItTarget#resolve}) → sinh run ID/prefix
 * → tạo hồ sơ ownership bền → tạo kết nối → xác nhận đích CHỈ ĐỌC ({@link OtpRedisItTarget#verifyConnected}). Chưa
 * có lệnh ghi Redis nào trước bước cuối. Mọi fixture, lệnh gọi script trực tiếp và cleanup đi qua ownership.
 * <p>
 * Không Boot ứng dụng, không MySQL/SMS/adapter ngoài; dùng đúng {@link RedisOtpStore} và 3 đối tượng script production
 * với prefix của lượt. Giá trị key (hash mã…) chỉ giữ trong RAM; thông báo lỗi không in giá trị.
 */
final class OtpRedisItRun implements AutoCloseable {

    /** Kết nối Redis của lượt (thật: {@link LettuceBackend}; test offline: giả). */
    interface Backend extends OtpRedisItTarget.Probe {
        List<String> scanKeys(String matchPattern);

        boolean exists(String key);

        void delete(String key);

        /** Template cho fixture/ca thật; backend giả trả null. */
        StringRedisTemplate template();

        void close();
    }

    static final Duration WORKER_GRACE = Duration.ofSeconds(10);
    static final Duration WORKER_FORCE = Duration.ofSeconds(5);
    static final Duration RACE_TIMEOUT = Duration.ofSeconds(10);

    private final OtpRedisItOwnership ownership;
    private final Backend backend;
    private final OtpRedisItTeardown.AbandonedState state;
    private final AtomicInteger phones = new AtomicInteger();
    private final OtpStore store;
    private boolean closed;

    private OtpRedisItRun(OtpRedisItOwnership ownership, Backend backend, OtpRedisItTeardown.AbandonedState state) {
        this.ownership = ownership;
        this.backend = backend;
        this.state = state;
        StringRedisTemplate template = backend.template();
        this.store = template == null ? null : new OwnedOtpStore(new RedisOtpStore(template, ownership.prefix()), ownership);
    }

    /** IT thật: property/env của tiến trình test, {@link OtpRedisItTarget#APPROVED_DB}, abandoned dùng chung JVM. */
    static OtpRedisItRun open(String label) {
        return open(label, System::getProperty, System::getenv, OtpRedisItTarget.APPROVED_DB,
                OtpRedisItTeardown.AbandonedState.JVM, LettuceBackend::connect);
    }

    static OtpRedisItRun open(String label, UnaryOperator<String> props, UnaryOperator<String> env, Integer approvedDb,
                              OtpRedisItTeardown.AbandonedState state,
                              BiFunction<OtpRedisItTarget.Settings, String, Backend> connector) {
        state.check();
        if ("true".equals(props.apply("junit.jupiter.execution.parallel.enabled"))) {
            throw new IllegalStateException("Redis IT OTP phải chạy tuần tự (tắt JUnit parallel)");
        }
        OtpRedisItTarget.Settings settings = OtpRedisItTarget.resolve(props, env, approvedDb);
        String runId = OtpRedisItTarget.newRunId();
        String prefix = OtpRedisItTarget.prefixFor(runId);
        String root = props.apply(OtpRedisItTarget.OWNERSHIP_ROOT_PROPERTY);
        OtpRedisItOwnership ownership = OtpRedisItOwnership.create(root == null ? null : Path.of(root), runId, label,
                settings, prefix);
        // Connector tự giải phóng tài nguyên khởi tạo dở; nếu không xác nhận được thì gắn CloseFailedException.
        Backend backend;
        try {
            backend = Objects.requireNonNull(connector.apply(settings, runId), "connector trả backend null");
        } catch (RuntimeException | Error e) {
            boolean unreleased = hasCloseFailure(e);
            if (unreleased) {
                state.mark("connector không giải phóng được tài nguyên khởi tạo dở");
            }
            note(ownership, "ABORTED_BEFORE_WRITE", "connector lỗi (" + e.getClass().getSimpleName() + ")", e);
            if (unreleased) {
                note(ownership, "CLOSE_FAILED", "tài nguyên khởi tạo dở chưa được giải phóng; cần recovery riêng", e);
            }
            throw e;
        }
        // Từ đây tới khi bàn giao Run cho caller: mọi lỗi (probe, ghi READY, dựng Run) đều đóng backend.
        try {
            OtpRedisItTarget.verifyConnected(settings, prefix, backend);
            ownership.noteState("READY", null);
            return new OtpRedisItRun(ownership, backend, state);
        } catch (RuntimeException | Error e) {
            note(ownership, "ABORTED_BEFORE_WRITE", "mở lượt thất bại (" + e.getClass().getSimpleName() + ")", e);
            CloseFailedException closeFailure = closeBackend(backend, state);
            if (closeFailure != null) {
                e.addSuppressed(closeFailure);
                note(ownership, "CLOSE_FAILED", "không xác nhận đóng được kết nối; cần recovery riêng", e);
            }
            throw e;
        }
    }

    /** Lỗi khi không xác nhận được việc đóng/giải phóng tài nguyên kết nối; luôn kèm abandoned. */
    static final class CloseFailedException extends IllegalStateException {
        CloseFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static boolean hasCloseFailure(Throwable e) {
        if (e instanceof CloseFailedException) {
            return true;
        }
        for (Throwable suppressed : e.getSuppressed()) {
            if (suppressed instanceof CloseFailedException) {
                return true;
            }
        }
        return false;
    }

    /**
     * Đóng backend. Lỗi → đánh dấu abandoned TRONG RAM trước (không phụ thuộc việc ghi hồ sơ), trả lỗi để caller gom.
     * Thông điệp chỉ nêu tên lớp lỗi, không chép message (có thể chứa thông tin kết nối).
     */
    static CloseFailedException closeBackend(Backend backend, OtpRedisItTeardown.AbandonedState state) {
        try {
            backend.close();
            return null;
        } catch (RuntimeException | Error e) {
            state.mark("đóng kết nối lỗi (" + e.getClass().getSimpleName() + ")");
            return new CloseFailedException("không xác nhận đóng được kết nối Redis IT (" + e.getClass().getSimpleName()
                    + ")", e);
        }
    }

    /** Ghi trạng thái vào hồ sơ; ghi lỗi chỉ gắn suppressed vào lỗi chính, không che nó. */
    private static void note(OtpRedisItOwnership ownership, String stateName, String reason, Throwable primary) {
        try {
            ownership.noteState(stateName, reason);
        } catch (RuntimeException noteFailure) {
            primary.addSuppressed(noteFailure);
        }
    }

    OtpRedisItOwnership ownership() {
        return ownership;
    }

    String runId() {
        return ownership.runId();
    }

    @FunctionalInterface
    interface CaseBody {
        void run(Case c) throws Throwable;
    }

    /** Một ca: kiểm abandoned TRƯỚC fixture; teardown theo {@link OtpRedisItTeardown#finish}. */
    void inCase(CaseBody body) throws Throwable {
        state.check();
        Case c = new Case();
        Throwable primary = null;
        try {
            body.run(c);
        } catch (Throwable t) {
            primary = t;
        }
        OtpRedisItTeardown.finish(primary, c.stoppers, c::cleanup, state,
                reason -> ownership.noteState("ABANDONED", reason));
    }

    /**
     * Đóng lượt. Không abandoned: xóa key ĐÃ ĐĂNG KÝ còn sót trong namespace, key trong namespace mà chưa đăng ký chỉ
     * được ghi lại (không xóa) và làm lượt FAIL. Abandoned: không dọn, ghi trạng thái để recovery riêng. Luôn đóng
     * kết nối của lượt (không phải cleanup).
     * <p>
     * PREP-fix1: dọn key ({@code KEYS_CLEANED}) và đóng kết nối ({@code CONNECTION_CLOSED}) là hai bước riêng;
     * {@code CLEANED} chỉ được ghi khi CẢ HAI thành công. Đóng kết nối lỗi → abandoned + {@code CLOSE_FAILED}.
     * <p>
     * PREP-fix2: bước đóng nằm trong {@code finally} nên luôn được thử ở lần gọi đầu (cờ {@code closed} chỉ chặn lần
     * gọi lại); dọn key/ghi hồ sơ lỗi kể cả {@link Error} (vd. AssertionError) → abandoned. Ném lại lỗi ĐẦU TIÊN
     * (lỗi gốc), các lỗi sau (đóng, ghi hồ sơ) là suppressed.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        List<Throwable> errors = new ArrayList<>();
        boolean keysCleaned = false;
        try {
            if (state.isAbandoned()) {
                ownership.noteState("ABANDONED", "không dọn khi đóng lượt; giữ hồ sơ để recovery riêng");
            } else {
                List<String> unclaimed = new ArrayList<>();
                for (String key : backend.scanKeys(ownership.prefix() + "*")) {
                    if (ownership.isClaimed(key)) {
                        backend.delete(key);
                        ownership.noteDeleted(key);
                    } else {
                        unclaimed.add(key);
                        ownership.noteLeftover(key, "unclaimed");
                    }
                }
                List<String> remaining = backend.scanKeys(ownership.prefix() + "*");
                if (!unclaimed.isEmpty() || remaining.size() != unclaimed.size()) {
                    state.mark("còn key trong namespace sau khi dọn");
                    errors.add(new IllegalStateException("Redis IT OTP: còn " + remaining.size()
                            + " key trong namespace của lượt (xem hồ sơ ownership)"));
                    ownership.noteState("LEFTOVER", "còn " + remaining.size() + " key trong namespace");
                } else {
                    ownership.noteState("KEYS_CLEANED", null);
                    keysCleaned = true;
                }
            }
        } catch (RuntimeException | Error e) {
            state.mark("đóng lượt lỗi (" + e.getClass().getSimpleName() + ")");
            errors.add(e);
        } finally {
            CloseFailedException closeFailure = closeBackend(backend, state);
            if (closeFailure != null) {
                errors.add(closeFailure);
                noteInto(errors, "CLOSE_FAILED", "không xác nhận đóng được kết nối; cần recovery riêng");
            } else {
                noteInto(errors, "CONNECTION_CLOSED", null);
                if (keysCleaned && errors.isEmpty()) {
                    noteInto(errors, "CLEANED", null);
                }
            }
        }
        if (!errors.isEmpty()) {
            Throwable primary = errors.get(0);
            errors.subList(1, errors.size()).forEach(primary::addSuppressed);
            if (primary instanceof Error error) {
                throw error;
            }
            throw (RuntimeException) primary;
        }
    }

    private void noteInto(List<Throwable> errors, String stateName, String reason) {
        try {
            ownership.noteState(stateName, reason);
        } catch (RuntimeException | Error e) {
            state.mark("ghi hồ sơ ownership lỗi khi đóng lượt");
            errors.add(e);
        }
    }

    // ---- ca ----

    /** Phạm vi một ca: SĐT giả riêng, key đã đăng ký, worker riêng. */
    final class Case {
        private final List<OtpRedisItTeardown.Stopper> stoppers = new ArrayList<>();
        private final List<String> keys = new ArrayList<>();
        private OtpRedisItTeardown.Workers workers;

        /** Cấp một SĐT giả mới và đăng ký bền 3 key ch/cnt/cd của nó TRƯỚC mọi lệnh ghi. */
        String phone() {
            String phone = String.format("09%08d", 10_000_000 + phones.incrementAndGet());
            for (String key : ownership.phoneKeys(phone)) {
                ownership.claim(key);
                keys.add(key);
            }
            return phone;
        }

        String key(String phone, String suffix) {
            String key = RedisOtpStore.keyBase(ownership.prefix(), OtpPurpose.LOGIN, phone) + suffix;
            if (!keys.contains(key)) {
                throw new IllegalStateException("key không thuộc ca này");
            }
            ownership.requireOwned(key);
            return key;
        }

        List<String> keys(String phone, String... suffixes) {
            List<String> list = new ArrayList<>();
            for (String suffix : suffixes) {
                list.add(key(phone, suffix));
            }
            return list;
        }

        OtpStore store() {
            return Objects.requireNonNull(store, "backend không có template (chỉ dùng trong IT thật)");
        }

        StringRedisTemplate redis() {
            return Objects.requireNonNull(backend.template(), "backend không có template (chỉ dùng trong IT thật)");
        }

        // fixture: mọi lệnh ghi đi qua ownership.write (key phải trong phạm vi lượt, đăng ký trước khi ghi)

        void hash(String phone, Map<String, String> fields, Long ttlMillis) {
            String key = key(phone, "ch");
            ownership.write(List.of(key), () -> {
                redis().delete(key);
                redis().opsForHash().putAll(key, fields);
                if (ttlMillis != null) {
                    redis().expire(key, Duration.ofMillis(ttlMillis));
                }
                return null;
            });
        }

        void string(String phone, String suffix, String value, Long ttlMillis) {
            String key = key(phone, suffix);
            ownership.write(List.of(key), () -> {
                if (ttlMillis == null) {
                    redis().opsForValue().set(key, value);
                } else {
                    redis().opsForValue().set(key, value, Duration.ofMillis(ttlMillis));
                }
                return null;
            });
        }

        /** Key sai kiểu (có TTL 300 s) để kiểm script từ chối. */
        void wrongType(String phone, String suffix, DataType type) {
            String key = key(phone, suffix);
            ownership.write(List.of(key), () -> {
                redis().delete(key);
                switch (type) {
                    case STRING -> redis().opsForValue().set(key, "1");
                    case HASH -> redis().opsForHash().put(key, "x", "1");
                    case LIST -> redis().opsForList().rightPush(key, "1");
                    case SET -> redis().opsForSet().add(key, "1");
                    case ZSET -> redis().opsForZSet().add(key, "1", 1.0);
                    default -> throw new IllegalArgumentException("kiểu không hỗ trợ");
                }
                redis().expire(key, Duration.ofMillis(300_000L));
                return null;
            });
        }

        void delete(String phone, String suffix) {
            String key = key(phone, suffix);
            redis().delete(key);
        }

        void persist(String phone, String suffix) {
            String key = key(phone, suffix);
            ownership.write(List.of(key), () -> redis().persist(key));
        }

        DataType type(String phone, String suffix) {
            return redis().type(key(phone, suffix));
        }

        long pttl(String phone, String suffix) {
            byte[] raw = key(phone, suffix).getBytes(StandardCharsets.UTF_8);
            Long value = redis().execute((RedisCallback<Long>) c -> c.keyCommands().pTtl(raw));
            return value == null ? Long.MIN_VALUE : value;
        }

        /** Chờ (thăm dò) tới khi key không còn; trả false nếu quá hạn. Chỉ đọc. */
        boolean awaitGone(String phone, String suffix, Duration timeout, Duration poll) throws InterruptedException {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (type(phone, suffix) != DataType.NONE) {
                if (System.nanoTime() > deadline) {
                    return false;
                }
                Thread.sleep(poll.toMillis());
            }
            return true;
        }

        String get(String phone, String suffix) {
            return redis().opsForValue().get(key(phone, suffix));
        }

        String field(String phone, String field) {
            Object value = redis().opsForHash().get(key(phone, "ch"), field);
            return value == null ? null : value.toString();
        }

        Snapshot snapshot(String phone, String suffix) {
            String key = key(phone, suffix);
            DataType type = redis().type(key);
            Object content = switch (type) {
                case NONE -> null;
                case STRING -> redis().opsForValue().get(key);
                case HASH -> {
                    TreeMap<String, String> map = new TreeMap<>();
                    redis().opsForHash().entries(key).forEach((k, v) -> map.put(k.toString(), v.toString()));
                    yield map;
                }
                case LIST -> redis().opsForList().range(key, 0, -1);
                case SET -> new TreeSet<>(Objects.requireNonNull(redis().opsForSet().members(key)));
                case ZSET -> {
                    TreeMap<String, Double> map = new TreeMap<>();
                    for (ZSetOperations.TypedTuple<String> t : Objects.requireNonNull(
                            redis().opsForZSet().rangeWithScores(key, 0, -1))) {
                        map.put(t.getValue(), t.getScore());
                    }
                    yield map;
                }
                default -> type.code();
            };
            return new Snapshot(type, pttl(phone, suffix), content);
        }

        /** Gọi trực tiếp một trong 3 đối tượng script production với ARGV tùy ý (key vẫn phải thuộc ca). */
        Object script(RedisScript<?> script, String phone, List<String> suffixes, String... args) {
            if (script != RedisOtpStore.ISSUE && script != RedisOtpStore.VERIFY && script != RedisOtpStore.INVALIDATE) {
                throw new IllegalArgumentException("chỉ gọi script production của RedisOtpStore");
            }
            List<String> scriptKeys = new ArrayList<>();
            for (String suffix : suffixes) {
                scriptKeys.add(key(phone, suffix));
            }
            return ownership.write(scriptKeys, () -> (Object) redis().execute(script, scriptKeys, (Object[]) args));
        }

        /** Đăng ký thêm một bước dừng (test offline dùng bước dừng giả). */
        void addStopper(OtpRedisItTeardown.Stopper stopper) {
            stoppers.add(stopper);
        }

        OtpRedisItTeardown.Workers workers(int size) {
            if (workers == null) {
                workers = new OtpRedisItTeardown.Workers(size, WORKER_GRACE, WORKER_FORCE);
                stoppers.add(workers);
            } else if (workers.size() < size) {
                throw new IllegalStateException("ca chỉ có " + workers.size() + " worker");
            }
            return workers;
        }

        /** Chạy các tác vụ cùng lúc (rào xuất phát chung) trên worker của ca; tối đa {@link #RACE_TIMEOUT}. */
        <T> List<T> race(List<Callable<T>> tasks) throws Exception {
            OtpRedisItTeardown.Workers pool = workers(tasks.size());
            CountDownLatch ready = new CountDownLatch(tasks.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.pool().submit(() -> {
                    ready.countDown();
                    if (!go.await(RACE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                        throw new IllegalStateException("không nhận tín hiệu xuất phát");
                    }
                    return task.call();
                }));
            }
            if (!ready.await(RACE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("worker không sẵn sàng");
            }
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(RACE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS));
            }
            return results;
        }

        /** Dọn key của ca (chỉ chạy khi teardown đã xác nhận worker dừng). */
        void cleanup() {
            List<RuntimeException> failures = new ArrayList<>();
            for (String key : keys) {
                try {
                    ownership.requireOwned(key);
                    backend.delete(key);
                    if (backend.exists(key)) {
                        throw new IllegalStateException("key vẫn còn sau khi xóa");
                    }
                    ownership.noteDeleted(key);
                } catch (RuntimeException e) {
                    failures.add(e);
                }
            }
            if (!failures.isEmpty()) {
                IllegalStateException failure = new IllegalStateException("dọn key của ca lỗi (" + failures.size() + " key)");
                failures.forEach(failure::addSuppressed);
                throw failure;
            }
        }
    }

    /** Ảnh chụp key giữ trong RAM; {@link #toString} không in nội dung. */
    record Snapshot(DataType type, long pttl, Object content) {
        /** Kiểu và nội dung trùng; TTL không bị kéo dài, -1 vẫn là -1, -2 vẫn là -2. */
        boolean unchangedSince(Snapshot before) {
            if (type != before.type || !Objects.equals(content, before.content)) {
                return false;
            }
            if (before.pttl < 0) {
                return pttl == before.pttl;
            }
            return pttl > 0 && pttl <= before.pttl;
        }

        @Override
        public String toString() {
            return "Snapshot[type=" + type + ", pttl=" + pttl + "]";
        }
    }

    /** {@link OtpStore} chỉ nhận SĐT có key đã được lượt đăng ký; ủy quyền cho {@link RedisOtpStore} thật. */
    static final class OwnedOtpStore implements OtpStore {
        private final RedisOtpStore delegate;
        private final OtpRedisItOwnership ownership;

        OwnedOtpStore(RedisOtpStore delegate, OtpRedisItOwnership ownership) {
            this.delegate = delegate;
            this.ownership = ownership;
        }

        private void requireOwned(OtpPurpose purpose, String phone) {
            if (purpose != OtpPurpose.LOGIN) {
                throw new IllegalArgumentException("Redis IT chỉ dùng mục đích LOGIN");
            }
            ownership.phoneKeys(phone).forEach(ownership::requireOwned);
        }

        @Override
        public IssueOutcome issue(OtpPurpose purpose, String phone, String challengeId, String codeHash) {
            requireOwned(purpose, phone);
            return delegate.issue(purpose, phone, challengeId, codeHash);
        }

        @Override
        public VerifyOutcome verify(OtpPurpose purpose, String phone, String challengeId, String codeHash) {
            requireOwned(purpose, phone);
            return delegate.verify(purpose, phone, challengeId, codeHash);
        }

        @Override
        public InvalidateStatus invalidate(OtpPurpose purpose, String phone, String challengeId) {
            requireOwned(purpose, phone);
            return delegate.invalidate(purpose, phone, challengeId);
        }
    }

    // ---- backend thật ----

    /** Lettuce tới đích đã qua guard; chỉ tạo trong {@link #open} sau {@link OtpRedisItTarget#resolve}. */
    static final class LettuceBackend implements Backend {
        private static final Pattern CLIENT_DB = Pattern.compile("(?:^|\\s)db=(\\d+)(?:\\s|$)");

        private final LettuceConnectionFactory factory;
        private final StringRedisTemplate redis;

        LettuceBackend(LettuceConnectionFactory factory) {
            this.factory = factory;
            this.redis = new StringRedisTemplate(factory);
        }

        static Backend connect(OtpRedisItTarget.Settings settings, String runId) {
            return connect(newFactory(settings, runId), LettuceBackend::new);
        }

        /**
         * Khởi tạo/start factory rồi dựng backend (template). Lỗi ở bất kỳ bước nào → {@code destroy()} factory trước
         * khi ném lại lỗi gốc; destroy lỗi → gắn {@link CloseFailedException} dạng suppressed để {@link #open} đánh dấu
         * abandoned. Test offline gọi đúng hàm này với factory giả.
         */
        static Backend connect(LettuceConnectionFactory factory, Function<LettuceConnectionFactory, Backend> build) {
            try {
                factory.afterPropertiesSet();
                factory.start();
                return Objects.requireNonNull(build.apply(factory), "dựng backend trả null");
            } catch (RuntimeException | Error e) {
                try {
                    factory.destroy();
                } catch (RuntimeException | Error destroyFailure) {
                    e.addSuppressed(new CloseFailedException("không giải phóng được connection factory khởi tạo dở ("
                            + destroyFailure.getClass().getSimpleName() + ")", destroyFailure));
                }
                throw e;
            }
        }

        /** Chỉ dựng cấu hình; constructor factory chưa cấp phát client/kết nối. */
        private static LettuceConnectionFactory newFactory(OtpRedisItTarget.Settings settings, String runId) {
            quietClientLogs();
            RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(settings.host(), settings.port());
            config.setDatabase(settings.db());
            if (settings.username() != null) {
                config.setUsername(settings.username());
            }
            config.setPassword(RedisPassword.of(settings.password()));
            LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                    .commandTimeout(Duration.ofSeconds(2))
                    .shutdownTimeout(Duration.ofMillis(200))
                    .clientName("pk-otp-it-" + runId)
                    .build();
            LettuceConnectionFactory factory = new LettuceConnectionFactory(config, client);
            factory.setShareNativeConnection(false);   // mỗi thao tác một kết nối riêng: worker đua trên kết nối khác nhau
            return factory;
        }

        /** Hạ log client Redis xuống WARN bằng code (không thêm file cấu hình) để log không chứa lệnh/tham số. */
        private static void quietClientLogs() {
            if (LoggerFactory.getILoggerFactory() instanceof ch.qos.logback.classic.LoggerContext context) {
                for (String name : List.of("io.lettuce", "io.netty", "reactor", "org.springframework.data.redis")) {
                    context.getLogger(name).setLevel(ch.qos.logback.classic.Level.WARN);
                }
            }
        }

        @Override
        public String ping() {
            return redis.execute((RedisCallback<String>) RedisConnection::ping);
        }

        @Override
        public String redisMode() {
            Properties info = redis.execute((RedisCallback<Properties>) c -> c.serverCommands().info("server"));
            return info == null ? null : info.getProperty("redis_mode");
        }

        @Override
        public long connectionDb() {
            Object reply = redis.execute((RedisCallback<Object>) c ->
                    c.execute("CLIENT", "INFO".getBytes(StandardCharsets.UTF_8)));
            String text = reply instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : String.valueOf(reply);
            Matcher matcher = CLIENT_DB.matcher(text);
            if (!matcher.find()) {
                throw new IllegalStateException("Redis IT OTP: không đọc được DB của kết nối (CLIENT INFO)");
            }
            return Long.parseLong(matcher.group(1));
        }

        @Override
        public long countKeys(String matchPattern) {
            return scanKeys(matchPattern).size();
        }

        @Override
        public List<String> scanKeys(String matchPattern) {
            List<String> keys = new ArrayList<>();
            try (Cursor<String> cursor = redis.scan(ScanOptions.scanOptions().match(matchPattern).count(100).build())) {
                cursor.forEachRemaining(keys::add);
            }
            return keys;
        }

        @Override
        public boolean exists(String key) {
            return Boolean.TRUE.equals(redis.hasKey(key));
        }

        @Override
        public void delete(String key) {
            redis.delete(key);
        }

        @Override
        public StringRedisTemplate template() {
            return redis;
        }

        @Override
        public void close() {
            factory.destroy();
        }
    }
}
