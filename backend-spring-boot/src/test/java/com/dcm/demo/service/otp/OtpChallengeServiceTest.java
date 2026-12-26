package com.dcm.demo.service.otp;

import com.dcm.demo.dto.response.OtpChallengeResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.OtpRateLimitException;
import com.dcm.demo.model.User;
import com.dcm.demo.service.interfaces.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * OTP-1: logic cấp/xác minh challenge đăng nhập với {@link InMemoryOtpStore} (đồng hồ điều khiển được) và kênh gửi giả.
 * Không chứng minh script Lua/Redis thật (TTL thật, nguyên tử khi cạnh tranh): các ca đó thuộc lượt Redis IT riêng.
 */
class OtpChallengeServiceTest {
    static final String ACTIVE = "0900000004", LOCKED = "0900000005", NULL_STATUS = "0900000006", UNKNOWN = "0900000999";

    InMemoryOtpStore store;
    UserService users;
    final List<String[]> sent = new ArrayList<>();
    RuntimeException sendFailure;
    OtpChallengeService service;

    @BeforeEach
    void setUp() {
        store = new InMemoryOtpStore();
        users = mock(UserService.class);
        when(users.findByPhone(anyString())).thenReturn(Optional.empty());
        when(users.findByPhone(ACTIVE)).thenReturn(Optional.of(user(true)));
        when(users.findByPhone(LOCKED)).thenReturn(Optional.of(user(false)));
        when(users.findByPhone(NULL_STATUS)).thenReturn(Optional.of(user(null)));
        LoginOtpSender sender = (phone, code) -> {
            if (sendFailure != null) throw sendFailure;
            sent.add(new String[]{phone, code});
        };
        service = new OtpChallengeService(store, sender, users);
    }

    private static User user(Boolean status) {
        User u = new User();
        u.setStatus(status);
        u.setRole(User.Role.BENH_NHAN);
        return u;
    }

    private String lastCode() {
        return sent.get(sent.size() - 1)[1];
    }

    private static String otherCode(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private static void assertError(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    // ---- cấp mã ----

    @Test
    void challengeCannotFollowNumberToDifferentAccount() {
        User first = user(true);
        first.setId(11);
        when(users.findByPhone(ACTIVE)).thenReturn(Optional.of(first));
        OtpChallengeResponse oldChallenge = service.issueLogin("+84" + ACTIVE.substring(1));
        String code = lastCode();
        User next = user(true);
        next.setId(12);
        when(users.findByPhone(ACTIVE)).thenReturn(Optional.of(next));
        assertError(() -> service.verifyLogin(ACTIVE, oldChallenge.challengeId(), code), ErrorCode.OTP_CODE_INVALID);
    }

    @Test
    void issueForActiveAccountSendsSixDigitCodeAndReturnsContractWithoutTheCode() {
        OtpChallengeResponse r = service.issueLogin(ACTIVE);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0)[0]).isEqualTo(ACTIVE);
        assertThat(lastCode()).matches("^[0-9]{6}$");
        assertThat(r.challengeId()).matches("^[0-9a-f-]{36}$");
        assertThat(r.resendAfterSeconds()).isEqualTo(60);
        assertThat(r.expiresInSeconds()).isEqualTo(300);
        assertThat(r.toString()).doesNotContain(lastCode());
        // chỉ hash được lưu, không lưu mã rõ
        InMemoryOtpStore.Challenge stored = store.current(OtpPurpose.LOGIN, ACTIVE);
        assertThat(stored.id()).isEqualTo(r.challengeId());
        assertThat(stored.hash()).isNotEqualTo(lastCode()).doesNotContain(lastCode()).hasSize(64);
        assertThat(stored.hash()).isEqualTo(OtpChallengeService.hash(r.challengeId(), lastCode()));
    }

    @Test
    void generatedCodesKeepLeadingZerosAndAreAlwaysSixDigits() {
        for (int i = 0; i < 2000; i++) {
            assertThat(OtpChallengeService.newCode()).matches("^[0-9]{6}$");
        }
    }

    @Test
    void unregisteredLockedAndNullStatusGetTheSameResponseShapeButNoCodeAndCannotVerify() {
        for (String phone : List.of(UNKNOWN, LOCKED, NULL_STATUS)) {
            OtpChallengeResponse r = service.issueLogin(phone);
            assertThat(r.resendAfterSeconds()).isEqualTo(60);
            assertThat(r.expiresInSeconds()).isEqualTo(300);
            assertThat(r.challengeId()).isNotBlank();
            // challenge "câm": không mã 6 chữ số nào khớp; thử đủ 5 lần thì bị khóa, không bao giờ OK
            for (int i = 0; i < 4; i++) {
                String guess = String.format("%06d", i);
                assertError(() -> service.verifyLogin(phone, r.challengeId(), guess), ErrorCode.OTP_CODE_INVALID);
            }
            assertError(() -> service.verifyLogin(phone, r.challengeId(), "123456"), ErrorCode.OTP_ATTEMPTS_EXCEEDED);
        }
        assertThat(sent).isEmpty();
        // cooldown áp như nhau (không lộ trạng thái qua giới hạn)
        assertThatThrownBy(() -> service.issueLogin(UNKNOWN)).isInstanceOf(OtpRateLimitException.class);
    }

    @Test
    void resendWithinCooldownIs429WithServerWaitThenAllowedAfterSixtySeconds() {
        service.issueLogin(ACTIVE);
        store.advanceSeconds(20);
        assertThatThrownBy(() -> service.issueLogin(ACTIVE)).isInstanceOfSatisfying(OtpRateLimitException.class, e -> {
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.OTP_RESEND_COOLDOWN);
            assertThat(e.getRetryAfterSeconds()).isEqualTo(40);
        });
        store.advanceSeconds(40);
        assertThatCode(() -> service.issueLogin(ACTIVE)).doesNotThrowAnyException();
        assertThat(sent).hasSize(2);
    }

    @Test
    void fixedWindowAllowsFiveIssuesFromTheFirstThenLimitsUntilTheWindowEnds() {
        for (int i = 0; i < 5; i++) {
            service.issueLogin(ACTIVE);
            store.advanceSeconds(60);
        }
        // lần thứ 6 ở phút thứ 5: còn 3600 − 300 = 3300 giây
        assertThatThrownBy(() -> service.issueLogin(ACTIVE)).isInstanceOfSatisfying(OtpRateLimitException.class, e -> {
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.OTP_ISSUE_LIMIT);
            assertThat(e.getRetryAfterSeconds()).isEqualTo(3300);
        });
        store.advanceSeconds(3300);
        assertThatCode(() -> service.issueLogin(ACTIVE)).doesNotThrowAnyException();
        assertThat(sent).hasSize(6);
    }

    // ---- xác minh ----

    @Test
    void correctCodeVerifiesOnceAndIsThenConsumed() {
        OtpChallengeResponse r = service.issueLogin(ACTIVE);
        String code = lastCode();
        assertThatCode(() -> service.verifyLogin(ACTIVE, r.challengeId(), code)).doesNotThrowAnyException();
        assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), code), ErrorCode.OTP_CHALLENGE_EXPIRED);
    }

    @Test
    void fiveWrongAttemptsLockTheChallengeAndTheCorrectCodeNoLongerWorks() {
        OtpChallengeResponse r = service.issueLogin(ACTIVE);
        String code = lastCode();
        for (int i = 0; i < 4; i++) {
            assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), otherCode(code)), ErrorCode.OTP_CODE_INVALID);
        }
        assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), otherCode(code)), ErrorCode.OTP_ATTEMPTS_EXCEEDED);
        assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), code), ErrorCode.OTP_CHALLENGE_EXPIRED);
    }

    @Test
    void malformedCodeOrChallengeIsRejectedWithoutConsumingAnAttempt() {
        OtpChallengeResponse r = service.issueLogin(ACTIVE);
        String code = lastCode();
        for (String bad : new String[]{null, "", "12345", "1234567", "12a456", " 12345", "١٢٣٤٥٦"}) {
            assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), bad), ErrorCode.OTP_CODE_INVALID);
        }
        for (String badId : new String[]{null, "", "abc", r.challengeId().toUpperCase() + "x"}) {
            assertError(() -> service.verifyLogin(ACTIVE, badId, code), ErrorCode.OTP_REQUEST_INVALID);
        }
        assertError(() -> service.verifyLogin("09-abc", r.challengeId(), code), ErrorCode.OTP_REQUEST_INVALID);
        assertThat(store.current(OtpPurpose.LOGIN, ACTIVE).attempts()).isZero();
        assertThatCode(() -> service.verifyLogin(ACTIVE, r.challengeId(), code)).doesNotThrowAnyException();
    }

    @Test
    void challengeExpiresAfterThreeHundredSeconds() {
        OtpChallengeResponse r = service.issueLogin(ACTIVE);
        String code = lastCode();
        store.advanceSeconds(299);
        assertThat(store.current(OtpPurpose.LOGIN, ACTIVE)).isNotNull();
        store.advanceSeconds(1);
        assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), code), ErrorCode.OTP_CHALLENGE_EXPIRED);
    }

    @Test
    void oldChallengeAIsNotAcceptedAndCannotTouchNewChallengeB() {
        OtpChallengeResponse a = service.issueLogin(ACTIVE);
        String codeA = lastCode();
        store.advanceSeconds(60);
        OtpChallengeResponse b = service.issueLogin(ACTIVE);
        String codeB = lastCode();
        // A cũ (kể cả đúng mã của A, hoặc mã của B kèm id A) bị từ chối, không làm tăng số sai của B
        assertError(() -> service.verifyLogin(ACTIVE, a.challengeId(), codeA), ErrorCode.OTP_CHALLENGE_EXPIRED);
        assertError(() -> service.verifyLogin(ACTIVE, a.challengeId(), codeB), ErrorCode.OTP_CHALLENGE_EXPIRED);
        assertThat(store.current(OtpPurpose.LOGIN, ACTIVE).id()).isEqualTo(b.challengeId());
        assertThat(store.current(OtpPurpose.LOGIN, ACTIVE).attempts()).isZero();
        // vô hiệu A (vd. gửi A thất bại tới muộn) không xóa B
        assertThat(store.invalidate(OtpPurpose.LOGIN, ACTIVE, a.challengeId())).isEqualTo(OtpStore.InvalidateStatus.NOT_CURRENT);
        assertThatCode(() -> service.verifyLogin(ACTIVE, b.challengeId(), codeB)).doesNotThrowAnyException();
    }

    @Test
    void deliveryFailureIs503InvalidatesOnlyThatChallengeAndKeepsCooldown() {
        sendFailure = new OtpDeliveryException("kênh gửi không khả dụng", null);
        assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        assertThat(store.current(OtpPurpose.LOGIN, ACTIVE)).isNull();        // challenge của lần gửi lỗi bị vô hiệu
        sendFailure = null;
        assertThatThrownBy(() -> service.issueLogin(ACTIVE)).isInstanceOf(OtpRateLimitException.class); // giữ cooldown
        store.advanceSeconds(60);
        assertThatCode(() -> service.issueLogin(ACTIVE)).doesNotThrowAnyException();
    }

    @Test
    void storageFailureIs503OnIssueAndVerifyWithoutFallbackOrSending() {
        store.failWith = new RedisConnectionFailureException("redis down");
        assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        assertThat(sent).isEmpty();
        assertError(() -> service.verifyLogin(ACTIVE, "00000000-0000-4000-8000-000000000000", "123456"), ErrorCode.OTP_UNAVAILABLE);
    }

    // ---- OTP-1-fix1: dữ liệu vi phạm bất biến → 503, không nhận mã, không ghi/xóa/sửa. Dùng MÔ HÌNH InMemoryOtpStore
    // (cùng bất biến với script Lua); không chứng minh ngữ nghĩa Lua trên Redis thật. ----

    private static java.util.Map<String, String> fields(String id, String hash, String att) {
        java.util.Map<String, String> f = new java.util.LinkedHashMap<>();
        if (id != null) f.put("id", id);
        if (hash != null) f.put("h", hash);
        if (att != null) f.put("att", att);
        return f;
    }

    @Test
    void verifyRejectsAChallengeThatLostItsExpiryEvenWithTheCorrectCode() {
        OtpChallengeResponse r = service.issueLogin(ACTIVE);
        String code = lastCode();
        // cùng id/hash đúng nhưng mất TTL (PTTL = -1)
        store.rawHash(OtpPurpose.LOGIN, ACTIVE, fields(r.challengeId(), OtpChallengeService.hash(r.challengeId(), code), "0"), null);
        assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), code), ErrorCode.OTP_UNAVAILABLE);
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch")).isNotNull();   // không tiêu thụ, không sửa
    }

    @Test
    void verifyRejectsExhaustedOrMalformedChallengesInsteadOfAcceptingTheCode() {
        String id = "11111111-1111-4111-8111-111111111111";
        String code = "123456";
        String h = OtpChallengeService.hash(id, code);
        List<java.util.Map<String, String>> broken = List.of(
                fields(id, h, "5"),                       // đã hết số lần thử (att = max)
                fields(id, h, "9"),                       // att ngoài miền
                fields(id, h, "-1"), fields(id, h, "1.5"), fields(id, h, "abc"),
                fields(id, h, null),                      // thiếu att
                fields(id, "xyz", "0"),                   // hash sai định dạng
                fields("khong-phai-uuid", h, "0"));
        for (java.util.Map<String, String> f : broken) {
            store.rawHash(OtpPurpose.LOGIN, ACTIVE, f, 300_000L);
            assertError(() -> service.verifyLogin(ACTIVE, id, code), ErrorCode.OTP_UNAVAILABLE);
            assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch").fields).isEqualTo(f);   // không ghi/xóa
        }
        java.util.Map<String, String> extra = fields(id, h, "0");
        extra.put("x", "1");                              // thừa field
        store.rawHash(OtpPurpose.LOGIN, ACTIVE, extra, 300_000L);
        assertError(() -> service.verifyLogin(ACTIVE, id, code), ErrorCode.OTP_UNAVAILABLE);
        store.rawType(OtpPurpose.LOGIN, ACTIVE, "ch", "string");   // sai kiểu
        assertError(() -> service.verifyLogin(ACTIVE, id, code), ErrorCode.OTP_UNAVAILABLE);
    }

    @Test
    void issueRejectsCorruptCountersAndDoesNotRestartTheWindow() {
        for (String bad : new String[]{"0", "-1", "1.5", "abc", "6", ""}) {
            store.clear();
            store.rawString(OtpPurpose.LOGIN, ACTIVE, "cnt", bad, 3_600_000L);
            assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
            assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt").value).isEqualTo(bad);
            assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch")).isNull();
        }
        store.clear();
        store.rawString(OtpPurpose.LOGIN, ACTIVE, "cnt", "2", null);          // counter mất TTL
        assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt").value).isEqualTo("2");
        assertThat(sent).isEmpty();
    }

    @Test
    void issueDoesNotHideCorruptionBehindTheCooldownBranchOrOverwriteABrokenChallenge() {
        // đang cooldown hợp lệ nhưng counter hỏng → 503, không phải 429
        store.rawString(OtpPurpose.LOGIN, ACTIVE, "cd", "1", 30_000L);
        store.rawString(OtpPurpose.LOGIN, ACTIVE, "cnt", "0", 3_600_000L);
        assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        // cooldown hỏng (mất TTL hoặc sai giá trị)
        store.clear();
        store.rawString(OtpPurpose.LOGIN, ACTIVE, "cd", "1", null);
        assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        store.clear();
        store.rawString(OtpPurpose.LOGIN, ACTIVE, "cd", "2", 30_000L);
        assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        // challenge cũ hỏng (mất TTL) → không bị xóa/ghi đè như trạng thái bình thường
        store.clear();
        String oldId = "22222222-2222-4222-8222-222222222222";
        java.util.Map<String, String> old = fields(oldId, OtpChallengeService.hash(oldId, "000000"), "0");
        store.rawHash(OtpPurpose.LOGIN, ACTIVE, old, null);
        assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch").fields).isEqualTo(old);
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt")).isNull();
        assertThat(sent).isEmpty();
    }

    @Test
    void requestAMeetingACorruptChallengeBGets503AndLeavesBUntouched() {
        String idA = "33333333-3333-4333-8333-333333333333";
        String idB = "44444444-4444-4444-8444-444444444444";
        java.util.Map<String, String> b = fields(idB, OtpChallengeService.hash(idB, "111111"), "7"); // B hỏng
        store.rawHash(OtpPurpose.LOGIN, ACTIVE, b, 300_000L);
        assertError(() -> service.verifyLogin(ACTIVE, idA, "111111"), ErrorCode.OTP_UNAVAILABLE);
        assertThat(store.invalidate(OtpPurpose.LOGIN, ACTIVE, idA)).isEqualTo(OtpStore.InvalidateStatus.CORRUPT);
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch").fields).isEqualTo(b);
    }

    @Test
    void wrongAttemptsDoNotExtendTheChallengeTtl() {
        OtpChallengeResponse r = service.issueLogin(ACTIVE);
        Long before = store.current(OtpPurpose.LOGIN, ACTIVE).expiresAt();
        store.advanceSeconds(100);
        assertError(() -> service.verifyLogin(ACTIVE, r.challengeId(), otherCode(lastCode())), ErrorCode.OTP_CODE_INVALID);
        assertThat(store.current(OtpPurpose.LOGIN, ACTIVE).expiresAt()).isEqualTo(before);
    }

    @Test
    void deliveryFailureWithACorruptChallengeStill503AndDoesNotTouchIt() {
        // gửi lỗi; trong lúc đó challenge bị ghi hỏng (vd. tác nhân ngoài) → INVALIDATE báo CORRUPT, không xóa
        sendFailure = new OtpDeliveryException("kênh gửi không khả dụng", null);
        LoginOtpSender corrupting = (phone, code) -> {
            store.raw(OtpPurpose.LOGIN, phone, "ch").expiresAt = null;
            throw sendFailure;
        };
        OtpChallengeService svc = new OtpChallengeService(store, corrupting, users);
        assertError(() -> svc.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch")).isNotNull();
    }

    // ---- OTP-1-fix2: att/cnt chỉ nhận số nguyên dạng chuẩn ("0" hoặc 1–9 rồi chữ số), vì INCR/HINCRBY của Redis từ
    // chối số 0 đứng đầu. Kiểm trạng thái trước/sau trên MÔ HÌNH InMemoryOtpStore; TTL ở đây là TTL của mô hình Java,
    // không phải Redis. ----

    private static final String[] NON_CANONICAL = {"00", "01", "007", "+1", "-0", " 1", "1 ", "1.0", "1e0", "0x1", "١"};

    @Test
    void verifyRejectsALeadingZeroAttemptCountForBothTheCorrectAndAWrongCodeAndLeavesTheChallengeAsIs() {
        String id = "55555555-5555-4555-8555-555555555555";
        String code = "123456";
        java.util.Map<String, String> f = fields(id, OtpChallengeService.hash(id, code), "00");
        long expiresAt = store.rawHash(OtpPurpose.LOGIN, ACTIVE, f, 300_000L).expiresAt;

        assertError(() -> service.verifyLogin(ACTIVE, id, code), ErrorCode.OTP_UNAVAILABLE);             // mã đúng
        assertError(() -> service.verifyLogin(ACTIVE, id, otherCode(code)), ErrorCode.OTP_UNAVAILABLE);  // mã sai
        assertThat(store.invalidate(OtpPurpose.LOGIN, ACTIVE, id)).isEqualTo(OtpStore.InvalidateStatus.CORRUPT);

        InMemoryOtpStore.Raw after = store.raw(OtpPurpose.LOGIN, ACTIVE, "ch");
        assertThat(after).isNotNull();                        // không tiêu thụ, không xóa
        assertThat(after.fields).isEqualTo(f);                // att vẫn "00": không tăng, không chuẩn hóa
        assertThat(after.expiresAt).isEqualTo(expiresAt);     // TTL mô hình không đổi
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt")).isNull();
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cd")).isNull();

        for (String bad : NON_CANONICAL) {
            java.util.Map<String, String> g = fields(id, OtpChallengeService.hash(id, code), bad);
            store.rawHash(OtpPurpose.LOGIN, ACTIVE, g, 300_000L);
            assertError(() -> service.verifyLogin(ACTIVE, id, code), ErrorCode.OTP_UNAVAILABLE);
            assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch").fields).isEqualTo(g);
        }
    }

    @Test
    void issueRejectsALeadingZeroCounterEvenDuringCooldownAndChangesNoKey() {
        String oldId = "66666666-6666-4666-8666-666666666666";
        java.util.Map<String, String> old = fields(oldId, OtpChallengeService.hash(oldId, "000000"), "0");
        for (boolean cooling : new boolean[]{true, false}) {
            store.clear();
            long chExp = store.rawHash(OtpPurpose.LOGIN, ACTIVE, old, 200_000L).expiresAt;
            long cntExp = store.rawString(OtpPurpose.LOGIN, ACTIVE, "cnt", "01", 3_000_000L).expiresAt;
            Long cdExp = cooling ? store.rawString(OtpPurpose.LOGIN, ACTIVE, "cd", "1", 30_000L).expiresAt : null;

            assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);   // 503, không phải 429

            InMemoryOtpStore.Raw ch = store.raw(OtpPurpose.LOGIN, ACTIVE, "ch");
            assertThat(ch.fields).isEqualTo(old);
            assertThat(ch.expiresAt).isEqualTo(chExp);
            InMemoryOtpStore.Raw cnt = store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt");
            assertThat(cnt.value).isEqualTo("01");
            assertThat(cnt.expiresAt).isEqualTo(cntExp);
            InMemoryOtpStore.Raw cd = store.raw(OtpPurpose.LOGIN, ACTIVE, "cd");
            if (cooling) {
                assertThat(cd.value).isEqualTo("1");
                assertThat(cd.expiresAt).isEqualTo(cdExp);
            } else {
                assertThat(cd).isNull();
            }
        }
        for (String bad : NON_CANONICAL) {
            store.clear();
            store.rawString(OtpPurpose.LOGIN, ACTIVE, "cnt", bad, 3_000_000L);
            store.rawString(OtpPurpose.LOGIN, ACTIVE, "cd", "1", 30_000L);
            assertError(() -> service.issueLogin(ACTIVE), ErrorCode.OTP_UNAVAILABLE);
            assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt").value).isEqualTo(bad);
            assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch")).isNull();
        }
        assertThat(sent).isEmpty();
    }

    @Test
    void canonicalZeroAndOneAreStillAcceptedWithinEachFieldsDomain() {
        String id = "77777777-7777-4777-8777-777777777777";
        String code = "123456";
        String h = OtpChallengeService.hash(id, code);
        // att = "0": mã đúng được nhận và tiêu thụ
        store.rawHash(OtpPurpose.LOGIN, ACTIVE, fields(id, h, "0"), 300_000L);
        assertThatCode(() -> service.verifyLogin(ACTIVE, id, code)).doesNotThrowAnyException();
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch")).isNull();
        // att = "1": mã sai tăng lên "2", TTL mô hình không đổi
        long chExp = store.rawHash(OtpPurpose.LOGIN, ACTIVE, fields(id, h, "1"), 300_000L).expiresAt;
        assertError(() -> service.verifyLogin(ACTIVE, id, otherCode(code)), ErrorCode.OTP_CODE_INVALID);
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch").fields.get("att")).isEqualTo("2");
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch").expiresAt).isEqualTo(chExp);
        // cnt = "1", không cooldown: được cấp, counter lên "2", giữ TTL cửa sổ (mô hình)
        store.clear();
        long cntExp = store.rawString(OtpPurpose.LOGIN, ACTIVE, "cnt", "1", 3_000_000L).expiresAt;
        assertThatCode(() -> service.issueLogin(ACTIVE)).doesNotThrowAnyException();
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt").value).isEqualTo("2");
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt").expiresAt).isEqualTo(cntExp);
        assertThat(store.current(OtpPurpose.LOGIN, ACTIVE).attempts()).isZero();
        // cnt = "1" kèm cooldown "1" hợp lệ: 429 cooldown, không ghi
        store.clear();
        store.rawString(OtpPurpose.LOGIN, ACTIVE, "cnt", "1", 3_000_000L);
        store.rawString(OtpPurpose.LOGIN, ACTIVE, "cd", "1", 30_000L);
        assertThatThrownBy(() -> service.issueLogin(ACTIVE)).isInstanceOfSatisfying(OtpRateLimitException.class, e -> {
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.OTP_RESEND_COOLDOWN);
            assertThat(e.getRetryAfterSeconds()).isEqualTo(30);
        });
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "cnt").value).isEqualTo("1");
        assertThat(store.raw(OtpPurpose.LOGIN, ACTIVE, "ch")).isNull();
        assertThat(sent).hasSize(1);
    }

    @Test
    void invalidPhoneIsRejectedBeforeTouchingStorage() {
        for (String bad : new String[]{null, "", "abc", "0900 000 004", "09*", "1".repeat(16)}) {
            assertError(() -> service.issueLogin(bad), ErrorCode.OTP_REQUEST_INVALID);
        }
        assertThat(sent).isEmpty();
    }
}
