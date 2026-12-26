package com.dcm.demo.service.otp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * OTP-1 / OTP-1-fix1: ánh xạ key/tham số/kết quả của {@link RedisOtpStore} với {@link StringRedisTemplate} mock, và kiểm
 * CẤU TRÚC chuỗi script (thứ tự kiểm-trước-ghi, không đụng key legacy). KHÔNG chạy Lua: không chứng minh ngữ nghĩa thật
 * của bất biến, TTL hay nguyên tử trên Redis (thuộc lượt Redis IT riêng).
 */
class RedisOtpStoreTest {
    static final String PHONE = "0900000004";
    static final String BASE = "pk:otp:v1:LOGIN:{0900000004}:";
    static final String ID = "11111111-1111-4111-8111-111111111111";
    static final String HASH = "a".repeat(64);

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    void issueUsesTheNewNamespaceAndPassesPolicyArgumentsInScriptOrder() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(List.of("OK", 0L));
        RedisOtpStore store = new RedisOtpStore(redis);

        assertThat(store.issue(OtpPurpose.LOGIN, PHONE, ID, HASH).status()).isEqualTo(OtpStore.IssueStatus.OK);

        ArgumentCaptor<List> keys = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(redis).execute(eq(RedisOtpStore.ISSUE), keys.capture(), args.capture());
        assertThat(keys.getValue()).containsExactly(BASE + "ch", BASE + "cnt", BASE + "cd");
        assertThat(Arrays.asList(args.getValue())).containsExactly(ID, HASH, "300000", "60000", "3600000", "5", "5");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    void verifyAndInvalidateTouchOnlyTheChallengeKey() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(eq(RedisOtpStore.VERIFY), anyList(), any(Object[].class))).thenReturn(List.of("WRONG", 3L));
        when(redis.execute(eq(RedisOtpStore.INVALIDATE), anyList(), any(Object[].class))).thenReturn(1L);
        RedisOtpStore store = new RedisOtpStore(redis);

        OtpStore.VerifyOutcome v = store.verify(OtpPurpose.LOGIN, PHONE, ID, HASH);
        assertThat(v.status()).isEqualTo(OtpStore.VerifyStatus.WRONG);
        assertThat(v.remainingAttempts()).isEqualTo(3);
        assertThat(store.invalidate(OtpPurpose.LOGIN, PHONE, ID)).isEqualTo(OtpStore.InvalidateStatus.REMOVED);

        ArgumentCaptor<List> keys = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(redis).execute(eq(RedisOtpStore.VERIFY), keys.capture(), args.capture());
        assertThat(keys.getValue()).containsExactly(BASE + "ch");
        assertThat(Arrays.asList(args.getValue())).containsExactly(ID, HASH, "5");
        verify(redis).execute(eq(RedisOtpStore.INVALIDATE), eq(List.of(BASE + "ch")), eq(ID), eq("5"));
    }

    // ---- OTP-Redis-IT-PREP: prefix riêng cho Redis IT; production giữ PREFIX ----

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    void itPrefixIsUsedForEveryScriptWhileTheDefaultConstructorKeepsTheProductionPrefix() {
        String itPrefix = "pk:otp:it:3f9c0a1b2d4e:v1:";
        String itBase = itPrefix + "LOGIN:{0900000004}:";
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(eq(RedisOtpStore.ISSUE), anyList(), any(Object[].class))).thenReturn(List.of("OK", 0L));
        when(redis.execute(eq(RedisOtpStore.VERIFY), anyList(), any(Object[].class))).thenReturn(List.of("NONE", 0L));
        when(redis.execute(eq(RedisOtpStore.INVALIDATE), anyList(), any(Object[].class))).thenReturn(0L);
        RedisOtpStore store = new RedisOtpStore(redis, itPrefix);

        store.issue(OtpPurpose.LOGIN, PHONE, ID, HASH);
        store.verify(OtpPurpose.LOGIN, PHONE, ID, HASH);
        store.invalidate(OtpPurpose.LOGIN, PHONE, ID);

        ArgumentCaptor<List> keys = ArgumentCaptor.forClass(List.class);
        verify(redis).execute(eq(RedisOtpStore.ISSUE), keys.capture(), any(Object[].class));
        assertThat(keys.getValue()).containsExactly(itBase + "ch", itBase + "cnt", itBase + "cd");
        verify(redis).execute(eq(RedisOtpStore.VERIFY), eq(List.of(itBase + "ch")), any(Object[].class));
        verify(redis).execute(eq(RedisOtpStore.INVALIDATE), eq(List.of(itBase + "ch")), any(Object[].class));

        assertThat(RedisOtpStore.keyBase(itPrefix, OtpPurpose.LOGIN, PHONE)).isEqualTo(itBase);
        assertThat(RedisOtpStore.keyBase(OtpPurpose.LOGIN, PHONE)).isEqualTo(BASE);
        assertThatCode(() -> new RedisOtpStore(redis, RedisOtpStore.PREFIX)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"pk:otp:v1:x", "otp:", "pk:otp:v1", "pk:otp:it:3f9c0a1b2d4:v1:", "pk:otp:it:3f9c0a1b2d4e0:v1:",
            "pk:otp:it:3F9C0A1B2D4E:v1:", "pk:otp:it:3f9c0a1b2d4e:v1", "pk:otp:it:3f9c0a1b2d4e:v2:",
            " pk:otp:it:3f9c0a1b2d4e:v1:", "pk:otp:it:3f9c0a1b2d4e:v1: ", "pk:otp:it:3f9c0a1b2d4*:v1:", "pk:otp:it::v1:"})
    void invalidPrefixesAreRejected(String prefix) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        assertThatThrownBy(() -> new RedisOtpStore(redis, prefix)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("prefix OTP không hợp lệ");
        verifyNoInteractions(redis);
    }

    @Test
    void theOnlyPublicConstructorIsTheProductionBeanConstructor() {
        Constructor<?>[] publicConstructors = RedisOtpStore.class.getConstructors();
        assertThat(publicConstructors).hasSize(1);
        assertThat(publicConstructors[0].getParameterTypes()).containsExactly(RedisConnectionFactory.class);
        assertThat(publicConstructors[0].isAnnotationPresent(Autowired.class)).isTrue();
        assertThat(RedisOtpStore.PREFIX).doesNotMatch(RedisOtpStore.IT_PREFIX.pattern());
    }

    @SuppressWarnings("unchecked")
    @Test
    void everyScriptReplyIsMappedAndUnexpectedRepliesBecomeCorrupt() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        RedisOtpStore store = new RedisOtpStore(redis);
        Object[][] issueCases = {
                {List.of("OK", 0L), OtpStore.IssueStatus.OK, 0L},
                {List.of("COOLDOWN", 40_000L), OtpStore.IssueStatus.COOLDOWN, 40_000L},
                {List.of("LIMIT", 3_300_000L), OtpStore.IssueStatus.LIMIT, 3_300_000L},
                {List.of("CORRUPT", 0L), OtpStore.IssueStatus.CORRUPT, 0L},
                {List.of("KHAC", 0L), OtpStore.IssueStatus.CORRUPT, 0L},
                {List.of(), OtpStore.IssueStatus.CORRUPT, 0L},
        };
        for (Object[] c : issueCases) {
            when(redis.execute(eq(RedisOtpStore.ISSUE), anyList(), any(Object[].class))).thenReturn((List<Object>) c[0]);
            OtpStore.IssueOutcome o = store.issue(OtpPurpose.LOGIN, PHONE, ID, HASH);
            assertThat(o.status()).isEqualTo(c[1]);
            assertThat(o.retryAfterMillis()).isEqualTo(c[2]);
        }
        when(redis.execute(eq(RedisOtpStore.ISSUE), anyList(), any(Object[].class))).thenReturn(null);
        assertThat(store.issue(OtpPurpose.LOGIN, PHONE, ID, HASH).status()).isEqualTo(OtpStore.IssueStatus.CORRUPT);

        for (String s : new String[]{"OK", "WRONG", "LOCKED", "STALE", "NONE", "CORRUPT"}) {
            when(redis.execute(eq(RedisOtpStore.VERIFY), anyList(), any(Object[].class))).thenReturn(List.of(s, 0L));
            assertThat(store.verify(OtpPurpose.LOGIN, PHONE, ID, HASH).status()).isEqualTo(OtpStore.VerifyStatus.valueOf(s));
        }
        when(redis.execute(eq(RedisOtpStore.VERIFY), anyList(), any(Object[].class))).thenReturn(List.of("???", 0L));
        assertThat(store.verify(OtpPurpose.LOGIN, PHONE, ID, HASH).status()).isEqualTo(OtpStore.VerifyStatus.CORRUPT);

        Object[][] invalidateCases = {
                {1L, OtpStore.InvalidateStatus.REMOVED}, {0L, OtpStore.InvalidateStatus.NONE},
                {2L, OtpStore.InvalidateStatus.NOT_CURRENT}, {-1L, OtpStore.InvalidateStatus.CORRUPT},
                {7L, OtpStore.InvalidateStatus.CORRUPT}, {null, OtpStore.InvalidateStatus.CORRUPT},
        };
        for (Object[] c : invalidateCases) {
            when(redis.execute(eq(RedisOtpStore.INVALIDATE), anyList(), any(Object[].class))).thenReturn((Long) c[0]);
            assertThat(store.invalidate(OtpPurpose.LOGIN, PHONE, ID)).isEqualTo(c[1]);
        }
    }

    /** Chỉ kiểm cấu trúc chuỗi (không phải ngữ nghĩa Lua). */
    @Test
    void scriptStructureChecksInvariantsBeforeAnyWriteAndNeverTouchesLegacyKeys() {
        for (String lua : List.of(RedisOtpStore.ISSUE_LUA, RedisOtpStore.VERIFY_LUA, RedisOtpStore.INVALIDATE_LUA)) {
            assertThat(lua).startsWith(RedisOtpStore.VALIDATION_LUA);
            assertThat(lua).doesNotContain("otp:").doesNotContainIgnoringCase("FLUSH").doesNotContain("KEYS[4]");
        }
        // Bất biến dùng chung: TTL (PTTL -1 = hỏng), số field, định dạng id/hash/att, miền att và counter
        String v = RedisOtpStore.VALIDATION_LUA;
        assertThat(v).contains("if p == -1 then return 'corrupt'").contains("HLEN").contains("tonumber(att) >= maxWrong")
                .contains("n < 1 or n > maxIssues").contains("~= '1'");
        // OTP-1-fix2: số nguyên dạng chuẩn ("0" hoặc 1–9 rồi chữ số), không nhận số 0 đứng đầu như "00"/"01"
        assertThat(v).contains("(s == '0' or s:match('^[1-9]%d*$') ~= nil)").doesNotContain("'^%d+$'");

        String issue = body(RedisOtpStore.ISSUE_LUA);
        int firstWrite = minIndex(issue, "redis.call('INCR'", "redis.call('SET'", "redis.call('DEL'", "redis.call('HSET'");
        assertThat(issue.indexOf("checkChallenge(")).isLessThan(firstWrite);
        assertThat(issue.indexOf("checkCounter(")).isLessThan(firstWrite);
        assertThat(issue.indexOf("checkCooldown(")).isLessThan(firstWrite);
        // nhánh CORRUPT đứng trước nhánh trả sớm COOLDOWN/LIMIT
        assertThat(issue.indexOf("return {'CORRUPT', 0}", issue.indexOf("checkCooldown("))).isLessThan(issue.indexOf("'COOLDOWN'"));
        assertThat(issue.indexOf("'COOLDOWN'")).isLessThan(issue.indexOf("'LIMIT'"));
        // counter mới ghi kèm TTL trong cùng lệnh; không có INCR + PEXPIRE rời cho counter mới
        assertThat(issue).contains("redis.call('SET', KEYS[2], '1', 'PX', ARGV[5])").doesNotContain("PEXPIRE', KEYS[2]");

        String verify = body(RedisOtpStore.VERIFY_LUA);
        int verifyWrite = minIndex(verify, "redis.call('DEL'", "HINCRBY");
        assertThat(verify.indexOf("checkChallenge(")).isLessThan(verifyWrite);
        assertThat(verify.indexOf("'STALE'")).isLessThan(verifyWrite);
        assertThat(verify).doesNotContain("PEXPIRE").doesNotContain("KEYS[2]");   // không kéo dài TTL, chỉ chạm ch

        String invalidate = body(RedisOtpStore.INVALIDATE_LUA);
        assertThat(invalidate.indexOf("checkChallenge(")).isLessThan(invalidate.indexOf("redis.call('DEL'"));
        assertThat(invalidate).contains("return -1").contains("return 2").doesNotContain("KEYS[2]");
        assertThat(RedisOtpStore.keyBase(OtpPurpose.LOGIN, PHONE)).isEqualTo(BASE);
    }

    private static String body(String script) {
        return script.substring(RedisOtpStore.VALIDATION_LUA.length());
    }

    private static int minIndex(String s, String... needles) {
        int min = Integer.MAX_VALUE;
        for (String n : needles) {
            int i = s.indexOf(n);
            if (i >= 0) min = Math.min(min, i);
        }
        return min;
    }
}
