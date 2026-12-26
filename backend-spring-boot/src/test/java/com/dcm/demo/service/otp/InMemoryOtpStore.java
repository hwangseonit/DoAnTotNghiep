package com.dcm.demo.service.otp;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * OTP-1 / OTP-1-fix1 / OTP-1-fix2 (test): MÔ HÌNH Java trong bộ nhớ của ba script Lua trong {@link RedisOtpStore}, gồm cùng bộ bất
 * biến (kiểu key, TTL, field, miền bộ đếm) và cùng thứ tự kiểm-trước-ghi, theo đồng hồ điều khiển được. Có hook tiêm
 * dữ liệu "hỏng" để kiểm dịch vụ fail-closed.
 * <p>
 * KHÔNG chứng minh ngữ nghĩa Lua/Redis thật (TTL thật, kiểu thật, nguyên tử khi cạnh tranh): mô hình có thể lệch so
 * với script; các ca đó thuộc lượt Redis IT riêng. Các phương thức đồng bộ hóa để mô phỏng "một thao tác không bị chen".
 */
public class InMemoryOtpStore implements OtpStore {
    public long nowMillis = 1_000_000L;
    public RuntimeException failWith;

    /** Key thô: type "hash"/"string"/khác; expiresAt null = mất expiry. */
    public static final class Raw {
        public String type;
        public Map<String, String> fields = new LinkedHashMap<>();
        public String value;
        public Long expiresAt;
    }

    public record Challenge(String id, String hash, int attempts, Long expiresAt) {
    }

    private final Map<String, Raw> keys = new HashMap<>();

    private static final Pattern UUID = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern HASH = Pattern.compile("^[0-9a-fA-F]{64}$");
    /** OTP-1-fix2: cùng quy tắc isCount của VALIDATION_LUA — "0" hoặc 1–9 rồi chữ số, tối đa 9 ký tự. */
    private static final Pattern COUNT = Pattern.compile("^(0|[1-9][0-9]{0,8})$");

    /** Giá trị nếu {@code s} là số nguyên dạng chuẩn, ngược lại null. Long.parseLong tự nhận "01"/"+1" nên chỉ gọi sau COUNT. */
    static Long count(String s) {
        return s != null && COUNT.matcher(s).matches() ? Long.parseLong(s) : null;
    }

    public void advanceSeconds(long seconds) {
        nowMillis += seconds * 1000L;
    }

    public synchronized void clear() {
        keys.clear();
    }

    public static String key(OtpPurpose purpose, String phone, String suffix) {
        return RedisOtpStore.keyBase(purpose, phone) + suffix;
    }

    // ---- hook tiêm dữ liệu (chỉ test) ----

    public synchronized Raw rawHash(OtpPurpose purpose, String phone, Map<String, String> fields, Long ttlMillis) {
        Raw r = new Raw();
        r.type = "hash";
        r.fields.putAll(fields);
        r.expiresAt = ttlMillis == null ? null : nowMillis + ttlMillis;
        keys.put(key(purpose, phone, "ch"), r);
        return r;
    }

    public synchronized Raw rawString(OtpPurpose purpose, String phone, String suffix, String value, Long ttlMillis) {
        Raw r = new Raw();
        r.type = "string";
        r.value = value;
        r.expiresAt = ttlMillis == null ? null : nowMillis + ttlMillis;
        keys.put(key(purpose, phone, suffix), r);
        return r;
    }

    public synchronized Raw rawType(OtpPurpose purpose, String phone, String suffix, String type) {
        Raw r = new Raw();
        r.type = type;
        r.expiresAt = nowMillis + 60_000L;
        keys.put(key(purpose, phone, suffix), r);
        return r;
    }

    public synchronized Raw raw(OtpPurpose purpose, String phone, String suffix) {
        expire(key(purpose, phone, suffix));
        return keys.get(key(purpose, phone, suffix));
    }

    // ---- mô hình bất biến (giống VALIDATION_LUA) ----

    private void expire(String k) {
        Raw r = keys.get(k);
        if (r != null && r.expiresAt != null && r.expiresAt <= nowMillis) keys.remove(k);
    }

    private enum State { NONE, OK, CORRUPT }

    private State challengeState(String k) {
        expire(k);
        Raw r = keys.get(k);
        if (r == null) return State.NONE;
        if (!"hash".equals(r.type) || r.expiresAt == null || r.fields.size() != 3) return State.CORRUPT;
        String id = r.fields.get("id"), h = r.fields.get("h");
        Long att = count(r.fields.get("att"));
        if (id == null || !UUID.matcher(id).matches() || h == null || !HASH.matcher(h).matches() || att == null) return State.CORRUPT;
        if (att >= OtpPolicy.MAX_WRONG_ATTEMPTS) return State.CORRUPT;
        return State.OK;
    }

    private State counterState(String k) {
        expire(k);
        Raw r = keys.get(k);
        if (r == null) return State.NONE;
        Long n = count(r.value);
        if (!"string".equals(r.type) || r.expiresAt == null || n == null) return State.CORRUPT;
        return n < 1 || n > OtpPolicy.MAX_ISSUES_PER_WINDOW ? State.CORRUPT : State.OK;
    }

    private State cooldownState(String k) {
        expire(k);
        Raw r = keys.get(k);
        if (r == null) return State.NONE;
        if (!"string".equals(r.type) || r.expiresAt == null || !"1".equals(r.value)) return State.CORRUPT;
        return State.OK;
    }

    private void maybeFail() {
        if (failWith != null) throw failWith;
    }

    @Override
    public synchronized IssueOutcome issue(OtpPurpose purpose, String phone, String challengeId, String codeHash) {
        maybeFail();
        if (!UUID.matcher(challengeId).matches() || !HASH.matcher(codeHash).matches()) return new IssueOutcome(IssueStatus.CORRUPT, 0);
        String ch = key(purpose, phone, "ch"), cnt = key(purpose, phone, "cnt"), cd = key(purpose, phone, "cd");
        State c = challengeState(ch), n = counterState(cnt), d = cooldownState(cd);
        if (c == State.CORRUPT || n == State.CORRUPT || d == State.CORRUPT) return new IssueOutcome(IssueStatus.CORRUPT, 0);
        if (d == State.OK) return new IssueOutcome(IssueStatus.COOLDOWN, keys.get(cd).expiresAt - nowMillis);
        if (n == State.OK && count(keys.get(cnt).value) >= OtpPolicy.MAX_ISSUES_PER_WINDOW) {
            return new IssueOutcome(IssueStatus.LIMIT, keys.get(cnt).expiresAt - nowMillis);
        }
        if (n == State.OK) {
            Raw r = keys.get(cnt);
            r.value = String.valueOf(count(r.value) + 1);                      // INCR giữ TTL
        } else {
            rawString(purpose, phone, "cnt", "1", OtpPolicy.ISSUE_WINDOW_SECONDS * 1000L);
        }
        rawString(purpose, phone, "cd", "1", OtpPolicy.RESEND_COOLDOWN_SECONDS * 1000L);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("id", challengeId);
        fields.put("h", codeHash);
        fields.put("att", "0");
        rawHash(purpose, phone, fields, OtpPolicy.TTL_SECONDS * 1000L);
        return new IssueOutcome(IssueStatus.OK, 0);
    }

    @Override
    public synchronized VerifyOutcome verify(OtpPurpose purpose, String phone, String challengeId, String codeHash) {
        maybeFail();
        if (!UUID.matcher(challengeId).matches() || !HASH.matcher(codeHash).matches()) return new VerifyOutcome(VerifyStatus.CORRUPT, 0);
        String ch = key(purpose, phone, "ch");
        State s = challengeState(ch);
        if (s == State.NONE) return new VerifyOutcome(VerifyStatus.NONE, 0);
        if (s == State.CORRUPT) return new VerifyOutcome(VerifyStatus.CORRUPT, 0);
        Raw r = keys.get(ch);
        if (!r.fields.get("id").equals(challengeId)) return new VerifyOutcome(VerifyStatus.STALE, 0);
        if (r.fields.get("h").equals(codeHash)) {
            keys.remove(ch);
            return new VerifyOutcome(VerifyStatus.OK, 0);
        }
        long att = count(r.fields.get("att")) + 1;                             // HINCRBY giữ TTL, không kéo dài
        r.fields.put("att", String.valueOf(att));
        if (att >= OtpPolicy.MAX_WRONG_ATTEMPTS) {
            keys.remove(ch);
            return new VerifyOutcome(VerifyStatus.LOCKED, 0);
        }
        return new VerifyOutcome(VerifyStatus.WRONG, OtpPolicy.MAX_WRONG_ATTEMPTS - att);
    }

    @Override
    public synchronized InvalidateStatus invalidate(OtpPurpose purpose, String phone, String challengeId) {
        maybeFail();
        if (!UUID.matcher(challengeId).matches()) return InvalidateStatus.CORRUPT;
        String ch = key(purpose, phone, "ch");
        State s = challengeState(ch);
        if (s == State.NONE) return InvalidateStatus.NONE;
        if (s == State.CORRUPT) return InvalidateStatus.CORRUPT;
        if (!keys.get(ch).fields.get("id").equals(challengeId)) return InvalidateStatus.NOT_CURRENT;
        keys.remove(ch);
        return InvalidateStatus.REMOVED;
    }

    /** Challenge hợp lệ hiện hành (null nếu không có hoặc hỏng). */
    public synchronized Challenge current(OtpPurpose purpose, String phone) {
        String ch = key(purpose, phone, "ch");
        if (challengeState(ch) != State.OK) return null;
        Raw r = keys.get(ch);
        return new Challenge(r.fields.get("id"), r.fields.get("h"), count(r.fields.get("att")).intValue(), r.expiresAt);
    }
}
