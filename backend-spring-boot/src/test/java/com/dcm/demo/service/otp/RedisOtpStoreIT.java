package com.dcm.demo.service.otp;

import com.dcm.demo.dto.response.OtpChallengeResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.OtpRateLimitException;
import com.dcm.demo.model.User;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.otp.OtpRedisItRun.Case;
import com.dcm.demo.service.otp.OtpRedisItRun.Snapshot;
import com.dcm.demo.service.otp.OtpStore.InvalidateStatus;
import com.dcm.demo.service.otp.OtpStore.IssueStatus;
import com.dcm.demo.service.otp.OtpStore.VerifyOutcome;
import com.dcm.demo.service.otp.OtpStore.VerifyStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.connection.DataType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static com.dcm.demo.service.otp.OtpPurpose.LOGIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * OTP-Redis-IT-PREP: Redis IT cho {@link RedisOtpStore} và 3 script production trên Redis THẬT — VIẾT, CHƯA CHẠY.
 * <p>
 * Chỉ chạy khi chọn đích danh lớp này kèm {@code -Dpk.otp.redis.it=true}, logical DB đã duyệt trong
 * {@link OtpRedisItTarget#APPROVED_DB} (hiện chưa duyệt → {@code @BeforeAll} từ chối trước khi kết nối) và credential
 * qua biến môi trường. Namespace {@code pk:otp:it:<runId>:v1:}; mỗi ca SĐT giả riêng; ownership/teardown theo
 * {@link OtpRedisItRun}. Kết quả mong đợi viết từ hợp đồng OTP đã chốt, KHÔNG dùng mô hình {@link InMemoryOtpStore}
 * làm oracle. Không in mã, hash hay giá trị key.
 * <p>
 * Nhóm: A store/script bình thường · B dữ liệu hỏng/ARGV bất thường (mọi ca CORRUPT) · R resend/invalidate ·
 * C cạnh tranh (2 worker, {@value #ROUNDS} vòng, chỉ lấy mẫu thứ tự xen kẽ) · D hết hạn với TTL NGẮN tiêm vào (không
 * phải TTL production) · E dịch vụ thật trên Redis thật (sender/UserService giả).
 */
@EnabledIfSystemProperty(named = OtpRedisItTarget.ENABLE_PROPERTY, matches = "true")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class RedisOtpStoreIT {
    static final int ROUNDS = 10;
    static final long TTL_MS = OtpPolicy.TTL_SECONDS * 1000L;
    static final long COOLDOWN_MS = OtpPolicy.RESEND_COOLDOWN_SECONDS * 1000L;
    static final long WINDOW_MS = OtpPolicy.ISSUE_WINDOW_SECONDS * 1000L;
    static final String MAX_WRONG = String.valueOf(OtpPolicy.MAX_WRONG_ATTEMPTS);
    static final String CODE = "123456";
    static final String OTHER_CODE = "654321";
    static final List<String> ALL = List.of("ch", "cnt", "cd");
    static final List<String> CH = List.of("ch");
    static final Duration SHORT_WAIT = Duration.ofSeconds(5);
    static final Duration POLL = Duration.ofMillis(100);

    private static OtpRedisItRun run;

    @BeforeAll
    static void openRun() {
        run = OtpRedisItRun.open(RedisOtpStoreIT.class.getSimpleName());
    }

    @AfterAll
    static void closeRun() {
        if (run != null) {
            run.close();
        }
    }

    // ---- helper ----

    static String newId() {
        return UUID.randomUUID().toString();
    }

    static String hash(String id, String code) {
        return OtpChallengeService.hash(id, code);
    }

    static Map<String, String> fields(String id, String hash, String att) {
        Map<String, String> f = new LinkedHashMap<>();
        if (id != null) f.put("id", id);
        if (hash != null) f.put("h", hash);
        if (att != null) f.put("att", att);
        return f;
    }

    /** ARGV của ISSUE theo hợp đồng (cùng thứ tự RedisOtpStore truyền; RedisOtpStoreTest kiểm phía store). */
    static String[] issueArgs(String id, String hash) {
        return new String[]{id, hash, String.valueOf(TTL_MS), String.valueOf(COOLDOWN_MS), String.valueOf(WINDOW_MS),
                String.valueOf(OtpPolicy.MAX_ISSUES_PER_WINDOW), MAX_WRONG};
    }

    /** Kết quả thô ISSUE/VERIFY: đúng List [String, Long]. */
    static long assertPair(Object raw, String status) {
        assertThat(raw).as("kết quả script là List").isInstanceOf(List.class);
        List<?> list = (List<?>) raw;
        assertThat(list).as("kết quả script có 2 phần tử").hasSize(2);
        assertThat(list.get(0)).as("phần tử 1 là String").isInstanceOf(String.class).isEqualTo(status);
        assertThat(list.get(1)).as("phần tử 2 là Long").isInstanceOf(Long.class);
        return (Long) list.get(1);
    }

    static void assertUnchanged(Case c, String phone, String suffix, Snapshot before) {
        assertThat(c.snapshot(phone, suffix).unchangedSince(before))
                .as("key %s không đổi (kiểu, nội dung, TTL không kéo dài)", suffix).isTrue();
    }

    static void assertAbsent(Case c, String phone, String... suffixes) {
        for (String suffix : suffixes) {
            assertThat(c.type(phone, suffix)).as("key %s không được tạo", suffix).isEqualTo(DataType.NONE);
        }
    }

    static void assertTtl(Case c, String phone, String suffix, long max, long slack) {
        long pttl = c.pttl(phone, suffix);
        assertThat(pttl).as("PTTL %s", suffix).isGreaterThan(max - slack).isLessThanOrEqualTo(max);
    }

    static void assertStoredChallenge(Case c, String phone, String id, String hash, String att) {
        assertThat(c.type(phone, "ch")).isEqualTo(DataType.HASH);
        @SuppressWarnings("unchecked")
        Map<String, String> content = (Map<String, String>) c.snapshot(phone, "ch").content();
        assertThat(content.keySet()).as("đúng 3 field").containsExactlyInAnyOrder("id", "h", "att");
        assertThat(id.equals(content.get("id"))).as("id challenge đúng").isTrue();
        assertThat(hash.equals(content.get("h"))).as("hash lưu đúng (không in giá trị)").isTrue();
        assertThat(content.get("att")).as("att").isEqualTo(att);
    }

    // ================= A. store/script bình thường =================

    @Test
    void issueWritesChallengeCounterCooldownWithProductionTtlsAndRawResultTypes() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            String h = hash(id, CODE);
            assertThat(assertPair(c.script(RedisOtpStore.ISSUE, p, ALL, issueArgs(id, h)), "OK")).isZero();
            assertStoredChallenge(c, p, id, h, "0");
            assertThat(c.get(p, "cnt")).isEqualTo("1");
            assertThat(c.get(p, "cd")).isEqualTo("1");
            // PTTL ban đầu: chứng minh TTL được ĐẶT, không phải đã quan sát hết hạn
            assertTtl(c, p, "ch", TTL_MS, 5_000);
            assertTtl(c, p, "cnt", WINDOW_MS, 5_000);
            assertTtl(c, p, "cd", COOLDOWN_MS, 5_000);
        });
    }

    @Test
    void correctCodeIsAcceptedOnceThenTheChallengeIsGone() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.OK);
            assertPair(c.script(RedisOtpStore.VERIFY, p, CH, id, hash(id, CODE), MAX_WRONG), "OK");
            assertAbsent(c, p, "ch");
            assertPair(c.script(RedisOtpStore.VERIFY, p, CH, id, hash(id, CODE), MAX_WRONG), "NONE");
            assertThat(c.store().verify(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(VerifyStatus.NONE);
            assertThat(c.get(p, "cnt")).isEqualTo("1");
            assertThat(c.get(p, "cd")).isEqualTo("1");
        });
    }

    @Test
    void fiveWrongAttemptsLockAndDeleteWithoutExtendingTheTtl() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            c.store().issue(LOGIN, p, id, hash(id, CODE));
            long ttl = c.pttl(p, "ch");
            assertThat(assertPair(c.script(RedisOtpStore.VERIFY, p, CH, id, hash(id, OTHER_CODE), MAX_WRONG), "WRONG"))
                    .isEqualTo(4L);
            assertThat(c.field(p, "att")).isEqualTo("1");
            for (int attempt = 2; attempt <= 4; attempt++) {
                VerifyOutcome o = c.store().verify(LOGIN, p, id, hash(id, OTHER_CODE));
                assertThat(o.status()).isEqualTo(VerifyStatus.WRONG);
                assertThat(o.remainingAttempts()).isEqualTo(5 - attempt);
                assertThat(c.field(p, "att")).isEqualTo(String.valueOf(attempt));
                long now = c.pttl(p, "ch");
                assertThat(now).as("TTL không bị kéo dài khi nhập sai").isPositive().isLessThanOrEqualTo(ttl);
                ttl = now;
            }
            assertThat(c.store().verify(LOGIN, p, id, hash(id, OTHER_CODE)).status()).isEqualTo(VerifyStatus.LOCKED);
            assertAbsent(c, p, "ch");
            assertThat(c.store().verify(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(VerifyStatus.NONE);
            assertThat(c.get(p, "cnt")).isEqualTo("1");
            assertThat(c.get(p, "cd")).isEqualTo("1");
        });
    }

    @Test
    void cooldownRejectsAResendWithoutWritingAnything() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            c.store().issue(LOGIN, p, id, hash(id, CODE));
            Snapshot ch = c.snapshot(p, "ch"), cnt = c.snapshot(p, "cnt"), cd = c.snapshot(p, "cd");
            OtpStore.IssueOutcome o = c.store().issue(LOGIN, p, newId(), hash(newId(), CODE));
            assertThat(o.status()).isEqualTo(IssueStatus.COOLDOWN);
            assertThat(o.retryAfterMillis()).isPositive().isLessThanOrEqualTo(COOLDOWN_MS);
            String other = newId();
            assertThat(assertPair(c.script(RedisOtpStore.ISSUE, p, ALL, issueArgs(other, hash(other, CODE))), "COOLDOWN"))
                    .isPositive().isLessThanOrEqualTo(COOLDOWN_MS);
            assertUnchanged(c, p, "ch", ch);
            assertUnchanged(c, p, "cnt", cnt);
            assertUnchanged(c, p, "cd", cd);
        });
    }

    @Test
    void quotaAllowsTheFifthIssueThenLimitsWithoutResettingTheWindow() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            c.string(p, "cnt", "4", 1_000_000L);
            String id = newId();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.OK);
            assertThat(c.get(p, "cnt")).isEqualTo("5");
            assertThat(c.pttl(p, "cnt")).as("INCR giữ TTL cửa sổ, không đặt lại").isPositive()
                    .isLessThanOrEqualTo(1_000_000L);
            c.delete(p, "cd");
            Snapshot ch = c.snapshot(p, "ch"), cnt = c.snapshot(p, "cnt");
            OtpStore.IssueOutcome o = c.store().issue(LOGIN, p, newId(), hash(newId(), CODE));
            assertThat(o.status()).isEqualTo(IssueStatus.LIMIT);
            assertThat(o.retryAfterMillis()).isPositive().isLessThanOrEqualTo(cnt.pttl());
            String other = newId();
            assertPair(c.script(RedisOtpStore.ISSUE, p, ALL, issueArgs(other, hash(other, CODE))), "LIMIT");
            assertUnchanged(c, p, "ch", ch);
            assertUnchanged(c, p, "cnt", cnt);
            assertAbsent(c, p, "cd");
        });
    }

    /** Đối chứng biên HỢP LỆ (B7 cũ): kết quả theo thao tác, không phải CORRUPT. */
    @Test
    void validBoundaryValuesFollowTheirOperation() throws Throwable {
        run.inCase(c -> {
            String id = newId();
            String h = hash(id, CODE);
            String p1 = c.phone();
            c.hash(p1, fields(id, h, "0"), TTL_MS);
            assertThat(c.store().verify(LOGIN, p1, id, h).status()).isEqualTo(VerifyStatus.OK);
            assertAbsent(c, p1, "ch");

            String p2 = c.phone();
            c.hash(p2, fields(id, h, "4"), TTL_MS);
            assertThat(c.store().verify(LOGIN, p2, id, hash(id, OTHER_CODE)).status()).isEqualTo(VerifyStatus.LOCKED);
            assertAbsent(c, p2, "ch");

            String p3 = c.phone();
            c.hash(p3, fields(id, h, "4"), TTL_MS);
            assertThat(c.store().verify(LOGIN, p3, id, h).status()).isEqualTo(VerifyStatus.OK);

            String p4 = c.phone();
            c.string(p4, "cnt", "1", 3_000_000L);
            assertThat(c.store().issue(LOGIN, p4, id, h).status()).isEqualTo(IssueStatus.OK);
            assertThat(c.get(p4, "cnt")).isEqualTo("2");
            assertThat(c.pttl(p4, "cnt")).isPositive().isLessThanOrEqualTo(3_000_000L);

            String p5 = c.phone();
            c.string(p5, "cnt", "5", 3_000_000L);
            Snapshot cnt = c.snapshot(p5, "cnt");
            assertThat(c.store().issue(LOGIN, p5, id, h).status()).isEqualTo(IssueStatus.LIMIT);
            assertUnchanged(c, p5, "cnt", cnt);
            assertAbsent(c, p5, "ch", "cd");
        });
    }

    // ================= R. resend / invalidate: A không nhận, sửa hay xóa B =================

    @Test
    void resendReplacesTheChallengeAndOldChallengeACannotAcceptModifyOrDeleteB() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String idA = newId(), idB = newId();
            String hA = hash(idA, CODE), hB = hash(idB, OTHER_CODE);
            c.store().issue(LOGIN, p, idA, hA);
            long cntTtl = c.pttl(p, "cnt");
            c.delete(p, "cd");      // dựng ca: bỏ cooldown trong namespace của lượt thay vì chờ 60 s
            assertThat(c.store().issue(LOGIN, p, idB, hB).status()).isEqualTo(IssueStatus.OK);
            assertThat(c.get(p, "cnt")).isEqualTo("2");
            assertThat(c.pttl(p, "cnt")).isPositive().isLessThanOrEqualTo(cntTtl);
            assertStoredChallenge(c, p, idB, hB, "0");
            assertTtl(c, p, "ch", TTL_MS, 5_000);
            Snapshot b = c.snapshot(p, "ch");

            assertThat(c.store().verify(LOGIN, p, idA, hA).status()).isEqualTo(VerifyStatus.STALE);
            assertThat(c.store().verify(LOGIN, p, idA, hB).status()).isEqualTo(VerifyStatus.STALE);
            assertThat(c.store().invalidate(LOGIN, p, idA)).isEqualTo(InvalidateStatus.NOT_CURRENT);
            assertUnchanged(c, p, "ch", b);
            assertThat(c.store().verify(LOGIN, p, idB, hB).status()).isEqualTo(VerifyStatus.OK);
        });
    }

    @Test
    void invalidateDistinguishesRemovedNoneAndNotCurrentAndKeepsCounterAndCooldown() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            Object none = c.script(RedisOtpStore.INVALIDATE, p, CH, id, MAX_WRONG);
            assertThat(none).isInstanceOf(Long.class).isEqualTo(0L);
            assertThat(c.store().invalidate(LOGIN, p, id)).isEqualTo(InvalidateStatus.NONE);

            c.store().issue(LOGIN, p, id, hash(id, CODE));
            Snapshot cnt = c.snapshot(p, "cnt"), cd = c.snapshot(p, "cd");
            assertThat(c.store().invalidate(LOGIN, p, newId())).isEqualTo(InvalidateStatus.NOT_CURRENT);
            Object removed = c.script(RedisOtpStore.INVALIDATE, p, CH, id, MAX_WRONG);
            assertThat(removed).isInstanceOf(Long.class).isEqualTo(1L);
            assertAbsent(c, p, "ch");
            assertUnchanged(c, p, "cnt", cnt);
            assertUnchanged(c, p, "cd", cd);
        });
    }

    // ================= B. dữ liệu hỏng: mọi ca CORRUPT, không ghi/tiêu thụ/xóa/sửa/kéo dài TTL =================

    /** Bốn thao tác trên challenge hỏng: VERIFY đúng/sai, INVALIDATE, ISSUE — đều CORRUPT, key không đổi. */
    static void assertEveryScriptRejectsTheChallenge(Case c, String p, String id, String h) {
        Snapshot before = c.snapshot(p, "ch");
        assertThat(c.store().verify(LOGIN, p, id, h).status()).isEqualTo(VerifyStatus.CORRUPT);
        assertUnchanged(c, p, "ch", before);
        assertThat(c.store().verify(LOGIN, p, id, hash(id, OTHER_CODE)).status()).isEqualTo(VerifyStatus.CORRUPT);
        assertUnchanged(c, p, "ch", before);
        assertPair(c.script(RedisOtpStore.VERIFY, p, CH, id, h, MAX_WRONG), "CORRUPT");
        assertThat(c.store().invalidate(LOGIN, p, id)).isEqualTo(InvalidateStatus.CORRUPT);
        assertThat(c.script(RedisOtpStore.INVALIDATE, p, CH, id, MAX_WRONG)).isInstanceOf(Long.class).isEqualTo(-1L);
        assertUnchanged(c, p, "ch", before);
        String other = newId();
        assertThat(c.store().issue(LOGIN, p, other, hash(other, CODE)).status()).isEqualTo(IssueStatus.CORRUPT);
        assertUnchanged(c, p, "ch", before);
        assertAbsent(c, p, "cnt", "cd");
    }

    @ParameterizedTest
    @ValueSource(strings = {"5", "9", "-1", "1.5", "abc", "", "00", "01", "007", "+1", " 1", "1 ", "1e0", "0x1", "-0"})
    void corruptAttemptCountIsRejectedByEveryScript(String att) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            String h = hash(id, CODE);
            c.hash(p, fields(id, h, att), TTL_MS);
            assertEveryScriptRejectsTheChallenge(c, p, id, h);
        });
    }

    enum ChallengeDamage { NO_TTL, STRING_TYPE, LIST_TYPE, SET_TYPE, ZSET_TYPE, MISSING_ID, MISSING_HASH, MISSING_ATT,
        EXTRA_FIELD, BAD_ID, SHORT_HASH, NON_HEX_HASH }

    @ParameterizedTest
    @EnumSource(ChallengeDamage.class)
    void malformedChallengeIsRejectedByEveryScript(ChallengeDamage damage) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            String h = hash(id, CODE);
            switch (damage) {
                case NO_TTL -> c.hash(p, fields(id, h, "0"), null);
                case STRING_TYPE -> c.wrongType(p, "ch", DataType.STRING);
                case LIST_TYPE -> c.wrongType(p, "ch", DataType.LIST);
                case SET_TYPE -> c.wrongType(p, "ch", DataType.SET);
                case ZSET_TYPE -> c.wrongType(p, "ch", DataType.ZSET);
                case MISSING_ID -> c.hash(p, fields(null, h, "0"), TTL_MS);
                case MISSING_HASH -> c.hash(p, fields(id, null, "0"), TTL_MS);
                case MISSING_ATT -> c.hash(p, fields(id, h, null), TTL_MS);
                case EXTRA_FIELD -> {
                    Map<String, String> f = fields(id, h, "0");
                    f.put("x", "1");
                    c.hash(p, f, TTL_MS);
                }
                case BAD_ID -> c.hash(p, fields("khong-phai-uuid", h, "0"), TTL_MS);
                case SHORT_HASH -> c.hash(p, fields(id, h.substring(1), "0"), TTL_MS);
                case NON_HEX_HASH -> c.hash(p, fields(id, "g" + h.substring(1), "0"), TTL_MS);
            }
            assertEveryScriptRejectsTheChallenge(c, p, id, h);
        });
    }

    static Stream<Arguments> corruptCounterValues() {
        List<Arguments> list = new ArrayList<>();
        for (String value : new String[]{"0", "6", "-1", "1.5", "abc", "", "00", "01", "+1", "1e0"}) {
            list.add(Arguments.of(value, true));
            list.add(Arguments.of(value, false));
        }
        return list.stream();
    }

    /** Counter hỏng → CORRUPT kể cả đang cooldown hợp lệ (không bị che thành 429); ch/cnt/cd không đổi. */
    @ParameterizedTest
    @MethodSource("corruptCounterValues")
    void corruptCounterIsRejectedEvenDuringCooldown(String value, boolean cooling) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id0 = newId();
            c.hash(p, fields(id0, hash(id0, CODE), "0"), TTL_MS);
            c.string(p, "cnt", value, 3_000_000L);
            if (cooling) {
                c.string(p, "cd", "1", 30_000L);
            }
            assertIssueRejectedAndNothingChanged(c, p, cooling);
        });
    }

    static Stream<Arguments> counterDamage() {
        List<Arguments> list = new ArrayList<>();
        for (String damage : new String[]{"NO_TTL", "HASH_TYPE", "LIST_TYPE"}) {
            list.add(Arguments.of(damage, true));
            list.add(Arguments.of(damage, false));
        }
        return list.stream();
    }

    @ParameterizedTest
    @MethodSource("counterDamage")
    void malformedCounterIsRejectedEvenDuringCooldown(String damage, boolean cooling) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            switch (damage) {
                case "NO_TTL" -> c.string(p, "cnt", "2", null);
                case "HASH_TYPE" -> c.wrongType(p, "cnt", DataType.HASH);
                case "LIST_TYPE" -> c.wrongType(p, "cnt", DataType.LIST);
                default -> throw new IllegalArgumentException(damage);
            }
            if (cooling) {
                c.string(p, "cd", "1", 30_000L);
            }
            assertIssueRejectedAndNothingChanged(c, p, cooling);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "0", "", "01", "NO_TTL", "LIST_TYPE"})
    void corruptCooldownIsRejected(String damage) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            switch (damage) {
                case "NO_TTL" -> c.string(p, "cd", "1", null);
                case "LIST_TYPE" -> c.wrongType(p, "cd", DataType.LIST);
                default -> c.string(p, "cd", damage, 30_000L);
            }
            Snapshot cd = c.snapshot(p, "cd");
            String id = newId();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.CORRUPT);
            assertUnchanged(c, p, "cd", cd);
            assertAbsent(c, p, "ch", "cnt");
        });
    }

    static void assertIssueRejectedAndNothingChanged(Case c, String p, boolean cooling) {
        Snapshot ch = c.snapshot(p, "ch"), cnt = c.snapshot(p, "cnt"), cd = c.snapshot(p, "cd");
        String id = newId();
        assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).as("CORRUPT, không phải COOLDOWN/LIMIT")
                .isEqualTo(IssueStatus.CORRUPT);
        assertPair(c.script(RedisOtpStore.ISSUE, p, ALL, issueArgs(id, hash(id, CODE))), "CORRUPT");
        assertUnchanged(c, p, "ch", ch);
        assertUnchanged(c, p, "cnt", cnt);
        assertUnchanged(c, p, "cd", cd);
        assertThat(c.type(p, "cd")).isEqualTo(cooling ? DataType.STRING : DataType.NONE);
    }

    static Stream<Arguments> badIssueArgs() {
        return Stream.of(Arguments.of(0, "khong-phai-uuid"), Arguments.of(1, "xyz"), Arguments.of(2, "0"),
                Arguments.of(2, "0300000"), Arguments.of(2, "-1"), Arguments.of(2, ""), Arguments.of(3, "0"),
                Arguments.of(4, "01"), Arguments.of(5, "05"), Arguments.of(6, "0"));
    }

    /** ARGV bất thường gọi thẳng script ISSUE production: CORRUPT, không tạo key nào. */
    @ParameterizedTest
    @MethodSource("badIssueArgs")
    void issueScriptRejectsMalformedArguments(int index, String value) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            String[] args = issueArgs(id, hash(id, CODE));
            args[index] = value;
            assertThat(assertPair(c.script(RedisOtpStore.ISSUE, p, ALL, args), "CORRUPT")).isZero();
            assertAbsent(c, p, "ch", "cnt", "cd");
        });
    }

    static Stream<Arguments> badVerifyArgs() {
        return Stream.of(Arguments.of(0, "khong-phai-uuid"), Arguments.of(1, "xyz"), Arguments.of(2, "0"),
                Arguments.of(2, "05"));
    }

    @ParameterizedTest
    @MethodSource("badVerifyArgs")
    void verifyScriptRejectsMalformedArgumentsWithoutTouchingTheChallenge(int index, String value) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            String h = hash(id, CODE);
            c.hash(p, fields(id, h, "0"), TTL_MS);
            Snapshot before = c.snapshot(p, "ch");
            String[] args = {id, h, MAX_WRONG};
            args[index] = value;
            assertPair(c.script(RedisOtpStore.VERIFY, p, CH, args), "CORRUPT");
            assertUnchanged(c, p, "ch", before);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"id:khong-phai-uuid", "max:05", "max:0"})
    void invalidateScriptRejectsMalformedArgumentsWithoutTouchingTheChallenge(String spec) throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            c.hash(p, fields(id, hash(id, CODE), "0"), TTL_MS);
            Snapshot before = c.snapshot(p, "ch");
            String value = spec.substring(spec.indexOf(':') + 1);
            String[] args = spec.startsWith("id:") ? new String[]{value, MAX_WRONG} : new String[]{id, value};
            assertThat(c.script(RedisOtpStore.INVALIDATE, p, CH, args)).isInstanceOf(Long.class).isEqualTo(-1L);
            assertUnchanged(c, p, "ch", before);
        });
    }

    @Test
    void requestAMeetingACorruptChallengeBLeavesBUntouched() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String idA = newId(), idB = newId();
            c.hash(p, fields(idB, hash(idB, CODE), "7"), TTL_MS);
            Snapshot b = c.snapshot(p, "ch");
            assertThat(c.store().verify(LOGIN, p, idA, hash(idA, CODE)).status()).isEqualTo(VerifyStatus.CORRUPT);
            assertThat(c.store().invalidate(LOGIN, p, idA)).isEqualTo(InvalidateStatus.CORRUPT);
            assertThat(c.store().issue(LOGIN, p, idA, hash(idA, CODE)).status()).isEqualTo(IssueStatus.CORRUPT);
            assertUnchanged(c, p, "ch", b);
            assertAbsent(c, p, "cnt", "cd");
        });
    }

    // ================= C. cạnh tranh: 2 worker, ROUNDS vòng (lấy mẫu, không chứng minh mọi thứ tự) =================

    @Test
    void twoConcurrentCorrectVerificationsSucceedExactlyOnce() throws Throwable {
        run.inCase(c -> {
            for (int round = 0; round < ROUNDS; round++) {
                String p = c.phone();
                String id = newId();
                String h = hash(id, CODE);
                c.store().issue(LOGIN, p, id, h);
                Callable<VerifyStatus> verify = () -> c.store().verify(LOGIN, p, id, h).status();
                assertThat(c.race(List.of(verify, verify))).containsExactlyInAnyOrder(VerifyStatus.OK, VerifyStatus.NONE);
                assertAbsent(c, p, "ch");
            }
        });
    }

    @Test
    void lastWrongAttemptRacingTheCorrectCodeNeverYieldsBoth() throws Throwable {
        run.inCase(c -> {
            Map<String, Integer> seen = new TreeMap<>();
            for (int round = 0; round < ROUNDS; round++) {
                String p = c.phone();
                String id = newId();
                String h = hash(id, CODE);
                c.hash(p, fields(id, h, "4"), TTL_MS);
                List<VerifyStatus> res = c.race(List.<Callable<VerifyStatus>>of(
                        () -> c.store().verify(LOGIN, p, id, hash(id, OTHER_CODE)).status(),
                        () -> c.store().verify(LOGIN, p, id, h).status()));
                boolean correctFirst = res.equals(List.of(VerifyStatus.NONE, VerifyStatus.OK));
                boolean lockedFirst = res.equals(List.of(VerifyStatus.LOCKED, VerifyStatus.NONE));
                assertThat(correctFirst || lockedFirst).as("chỉ {OK,NONE} hoặc {LOCKED,NONE}").isTrue();
                assertAbsent(c, p, "ch");
                seen.merge(correctFirst ? "OK_truoc" : "LOCKED_truoc", 1, Integer::sum);
            }
            System.out.println("[OTP-REDIS-IT] lan sai cuoi vs ma dung, " + ROUNDS + " vong: " + seen);
        });
    }

    @Test
    void resendOfBRacingVerifyOfOldChallengeA() throws Throwable {
        run.inCase(c -> {
            for (int round = 0; round < ROUNDS; round++) {
                String p = c.phone();
                String idA = newId(), idB = newId();
                String hA = hash(idA, CODE), hB = hash(idB, OTHER_CODE);
                c.store().issue(LOGIN, p, idA, hA);
                c.delete(p, "cd");
                List<Object> res = c.race(List.<Callable<Object>>of(
                        () -> c.store().issue(LOGIN, p, idB, hB).status(),
                        () -> c.store().verify(LOGIN, p, idA, hA).status()));
                assertThat(res.get(0)).isEqualTo(IssueStatus.OK);
                assertThat(res.get(1)).isIn(VerifyStatus.OK, VerifyStatus.STALE);
                assertStoredChallenge(c, p, idB, hB, "0");
            }
        });
    }

    @Test
    void invalidateOfARacingIssueOfBNeverRemovesB() throws Throwable {
        run.inCase(c -> {
            for (int round = 0; round < ROUNDS; round++) {
                String p = c.phone();
                String idA = newId(), idB = newId();
                String hB = hash(idB, OTHER_CODE);
                c.store().issue(LOGIN, p, idA, hash(idA, CODE));
                c.delete(p, "cd");
                List<Object> res = c.race(List.<Callable<Object>>of(
                        () -> c.store().invalidate(LOGIN, p, idA),
                        () -> c.store().issue(LOGIN, p, idB, hB).status()));
                assertThat(res.get(0)).isIn(InvalidateStatus.REMOVED, InvalidateStatus.NOT_CURRENT);
                assertThat(res.get(1)).isEqualTo(IssueStatus.OK);
                assertStoredChallenge(c, p, idB, hB, "0");
            }
        });
    }

    /** Sáu lần nhập sai từ hai worker: đúng 4 WRONG (còn 4,3,2,1), 1 LOCKED, 1 NONE. */
    @Test
    void sixWrongAttemptsFromTwoWorkersLockExactlyOnce() throws Throwable {
        run.inCase(c -> {
            for (int round = 0; round < ROUNDS; round++) {
                String p = c.phone();
                String id = newId();
                c.store().issue(LOGIN, p, id, hash(id, CODE));
                Callable<List<VerifyOutcome>> threeWrong = () -> {
                    List<VerifyOutcome> out = new ArrayList<>();
                    for (int i = 0; i < 3; i++) {
                        out.add(c.store().verify(LOGIN, p, id, hash(id, OTHER_CODE)));
                    }
                    return out;
                };
                List<VerifyOutcome> all = c.race(List.of(threeWrong, threeWrong)).stream().flatMap(List::stream).toList();
                assertThat(all).hasSize(6);
                assertThat(all.stream().filter(o -> o.status() == VerifyStatus.WRONG).map(VerifyOutcome::remainingAttempts))
                        .containsExactlyInAnyOrder(4L, 3L, 2L, 1L);
                assertThat(all.stream().filter(o -> o.status() == VerifyStatus.LOCKED)).hasSize(1);
                assertThat(all.stream().filter(o -> o.status() == VerifyStatus.NONE)).hasSize(1);
                assertAbsent(c, p, "ch");
            }
        });
    }

    /** Bốn lần cấp mã đồng thời từ hai worker: đúng 1 OK, 3 COOLDOWN, counter = 1. */
    @Test
    void concurrentIssuesWriteExactlyOnce() throws Throwable {
        run.inCase(c -> {
            for (int round = 0; round < ROUNDS; round++) {
                String p = c.phone();
                List<String> ids = List.of(newId(), newId(), newId(), newId());
                Callable<List<IssueStatus>> first = () -> List.of(
                        c.store().issue(LOGIN, p, ids.get(0), hash(ids.get(0), CODE)).status(),
                        c.store().issue(LOGIN, p, ids.get(1), hash(ids.get(1), CODE)).status());
                Callable<List<IssueStatus>> second = () -> List.of(
                        c.store().issue(LOGIN, p, ids.get(2), hash(ids.get(2), CODE)).status(),
                        c.store().issue(LOGIN, p, ids.get(3), hash(ids.get(3), CODE)).status());
                List<IssueStatus> all = c.race(List.of(first, second)).stream().flatMap(List::stream).toList();
                assertThat(all).containsExactlyInAnyOrder(IssueStatus.OK, IssueStatus.COOLDOWN, IssueStatus.COOLDOWN,
                        IssueStatus.COOLDOWN);
                assertThat(c.get(p, "cnt")).isEqualTo("1");
                assertThat(c.field(p, "att")).isEqualTo("0");
                assertThat(Set.copyOf(ids)).contains(c.field(p, "id"));
            }
        });
    }

    // ================= D. hết hạn với TTL NGẮN tiêm vào (hành vi script, không phải TTL production) =================

    @Test
    void anExpiredChallengeIsNone() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = newId();
            String h = hash(id, CODE);
            c.hash(p, fields(id, h, "0"), 1_500L);
            assertThat(c.awaitGone(p, "ch", SHORT_WAIT, POLL)).as("challenge TTL ngắn đã hết hạn").isTrue();
            assertThat(c.store().verify(LOGIN, p, id, h).status()).isEqualTo(VerifyStatus.NONE);
            assertAbsent(c, p, "ch", "cnt", "cd");
        });
    }

    @Test
    void anExpiredCounterOpensANewWindow() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            c.string(p, "cnt", "5", 1_500L);
            String id = newId();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.LIMIT);
            assertThat(c.awaitGone(p, "cnt", SHORT_WAIT, POLL)).as("counter TTL ngắn đã hết hạn").isTrue();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.OK);
            assertThat(c.get(p, "cnt")).isEqualTo("1");
            assertTtl(c, p, "cnt", WINDOW_MS, 5_000);
        });
    }

    @Test
    void anExpiredCooldownAllowsTheNextIssue() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            c.string(p, "cnt", "1", 3_000_000L);
            c.string(p, "cd", "1", 1_500L);
            String id = newId();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.COOLDOWN);
            assertThat(c.awaitGone(p, "cd", SHORT_WAIT, POLL)).as("cooldown TTL ngắn đã hết hạn").isTrue();
            long cntTtl = c.pttl(p, "cnt");
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.OK);
            assertThat(c.get(p, "cnt")).isEqualTo("2");
            assertThat(c.pttl(p, "cnt")).isPositive().isLessThanOrEqualTo(cntTtl);
        });
    }

    // ================= E. dịch vụ thật trên Redis thật (sender/UserService giả) =================

    static final class Service {
        final List<String> codes = new ArrayList<>();
        final UserService users = mock(UserService.class);
        final OtpChallengeService service;

        Service(Case c, String... activePhones) {
            when(users.findByPhone(anyString())).thenReturn(Optional.empty());
            for (String phone : activePhones) {
                User user = new User();
                user.setStatus(true);
                user.setRole(User.Role.BENH_NHAN);
                when(users.findByPhone(phone)).thenReturn(Optional.of(user));
            }
            LoginOtpSender sender = (phone, code) -> codes.add(code);   // mã chỉ nằm trong RAM của test
            service = new OtpChallengeService(c.store(), sender, users);
        }
    }

    static void assertError(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    @Test
    void serviceMapsACorruptChallengeTo503WithoutConsumingIt() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            Service s = new Service(c, p);
            String id = newId();
            c.hash(p, fields(id, hash(id, CODE), "00"), TTL_MS);
            Snapshot before = c.snapshot(p, "ch");
            assertError(() -> s.service.verifyLogin(p, id, CODE), ErrorCode.OTP_UNAVAILABLE);
            assertError(() -> s.service.verifyLogin(p, id, OTHER_CODE), ErrorCode.OTP_UNAVAILABLE);
            assertUnchanged(c, p, "ch", before);
        });
    }

    @Test
    void serviceMapsACorruptCounterUnderCooldownTo503WithoutSending() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            Service s = new Service(c, p);
            c.string(p, "cnt", "01", 3_000_000L);
            c.string(p, "cd", "1", 30_000L);
            Snapshot cnt = c.snapshot(p, "cnt"), cd = c.snapshot(p, "cd");
            assertError(() -> s.service.issueLogin(p), ErrorCode.OTP_UNAVAILABLE);
            assertThat(s.codes).isEmpty();
            assertUnchanged(c, p, "cnt", cnt);
            assertUnchanged(c, p, "cd", cd);
            assertAbsent(c, p, "ch");
        });
    }

    @Test
    void serviceCooldownIs429WithRetryAfter() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            Service s = new Service(c, p);
            assertThatCode(() -> s.service.issueLogin(p)).doesNotThrowAnyException();
            assertThat(s.codes).hasSize(1);
            assertThatThrownBy(() -> s.service.issueLogin(p)).isInstanceOfSatisfying(OtpRateLimitException.class, e -> {
                assertThat(e.getErrorCode()).isEqualTo(ErrorCode.OTP_RESEND_COOLDOWN);
                assertThat(e.getRetryAfterSeconds()).isBetween(1L, (long) OtpPolicy.RESEND_COOLDOWN_SECONDS);
            });
            assertThat(s.codes).hasSize(1);
        });
    }

    @Test
    void serviceVerifiesOnceRejectsReuseAndUnregisteredPhonesCannotVerify() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String unknown = c.phone();
            Service s = new Service(c, p);
            OtpChallengeResponse r = s.service.issueLogin(p);
            String code = s.codes.get(0);
            assertThatCode(() -> s.service.verifyLogin(p, r.challengeId(), code)).doesNotThrowAnyException();
            assertError(() -> s.service.verifyLogin(p, r.challengeId(), code), ErrorCode.OTP_CHALLENGE_EXPIRED);

            OtpChallengeResponse dumb = s.service.issueLogin(unknown);
            assertThat(s.codes).hasSize(1);   // SĐT chưa đăng ký: không gửi mã
            assertError(() -> s.service.verifyLogin(unknown, dumb.challengeId(), "000000"), ErrorCode.OTP_CODE_INVALID);
            assertThat(c.field(unknown, "att")).isEqualTo("1");
        });
    }
}
