package com.dcm.demo.service.otp;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * OTP-1: {@link OtpStore} trên Redis. Dùng {@link StringRedisTemplate} riêng (không đổi template JSON dùng chung) và
 * namespace mới {@value #PREFIX}{@code <MỤC_ĐÍCH>:{<sđt>}:} — không đọc/ghi key legacy {@code otp:<sđt>}.
 * Keys của một SĐT dùng chung hash tag {@code {sđt}} để cùng slot nếu chạy Redis Cluster.
 * <p>
 * <b>Bất biến</b> (OTP-1-fix1). Key không tồn tại (hoặc đã hết hạn) là trạng thái sạch. Key tồn tại phải đúng toàn bộ
 * bất biến, nếu không là CORRUPT (→ 503) và script KHÔNG ghi, không xóa, không "sửa" dữ liệu, không kéo dài TTL:
 * <ul>
 *   <li>{@code ch} — HASH đúng 3 field: {@code id} UUID 36 ký tự, {@code h} 64 ký tự hex, {@code att} số nguyên
 *       {@code 0 ≤ att < maxWrong} dạng chuẩn ({@code "0"} hoặc 1–9 rồi chữ số; OTP-1-fix2: {@code "00"}/{@code "01"},
 *       dấu, khoảng trắng là hỏng — áp dụng cho mọi số nguyên của bất biến và tham số); có TTL ({@code PTTL ≠ -1}). Challenge đã hết lượt thử không tồn tại hợp lệ, nên
 *       không thể nhận mã đúng;</li>
 *   <li>{@code cnt} — STRING số nguyên {@code 1 ≤ cnt ≤ maxIssues}, có TTL (cửa sổ cố định đặt ở lần cấp đầu);</li>
 *   <li>{@code cd} — STRING {@code "1"}, có TTL (cooldown).</li>
 * </ul>
 * {@code PTTL = 0} (đang hết hạn) được coi như không tồn tại. Mỗi thao tác là MỘT script Lua (không lệnh khác chen
 * giữa). Lua KHÔNG có rollback: mọi kiểm tra chạy xong trước lệnh ghi đầu tiên. Script không bao giờ tạo key không TTL
 * (counter mới được ghi bằng {@code SET … PX}).
 * <p>
 * Mức chứng minh hiện tại: cấu trúc script và ánh xạ kết quả được kiểm ở unit test; ngữ nghĩa Lua thật (TTL, kiểu,
 * cạnh tranh) CHƯA chạy trên Redis — thuộc lượt Redis IT riêng.
 */
@Component
public class RedisOtpStore implements OtpStore {
    static final String PREFIX = "pk:otp:v1:";

    /**
     * Hàm kiểm bất biến dùng chung, ghép vào đầu cả ba script để không lệch nhau. Trả trạng thái 'none' | 'ok' |
     * 'corrupt'; với 'ok' trả thêm giá trị đã kiểm.
     */
    static final String VALIDATION_LUA = """
            local function isUuid(s)
              return type(s) == 'string' and #s == 36
                and s:match('^%x%x%x%x%x%x%x%x%-%x%x%x%x%-%x%x%x%x%-%x%x%x%x%-%x%x%x%x%x%x%x%x%x%x%x%x$') ~= nil
            end
            local function isHash(s)
              return type(s) == 'string' and #s == 64 and s:match('^%x+$') ~= nil
            end
            -- số nguyên không âm dạng chuẩn: '0' hoặc 1–9 rồi chữ số (INCR/HINCRBY của Redis từ chối số 0 đứng đầu,
            -- dấu, khoảng trắng); không chuẩn hóa giá trị lệch
            local function isCount(s)
              return type(s) == 'string' and #s >= 1 and #s <= 9 and (s == '0' or s:match('^[1-9]%d*$') ~= nil)
            end
            local function isPositiveInt(s)
              return isCount(s) and tonumber(s) >= 1
            end
            -- PTTL: -2 không tồn tại, -1 tồn tại nhưng mất expiry, 0 đang hết hạn
            local function ttlState(key)
              local p = redis.call('PTTL', key)
              if p == -1 then return 'corrupt', p end
              if p <= 0 then return 'none', p end
              return 'ok', p
            end
            local function checkChallenge(key, maxWrong)
              local t = redis.call('TYPE', key).ok
              if t == 'none' then return 'none' end
              if t ~= 'hash' then return 'corrupt' end
              local ts = ttlState(key)
              if ts ~= 'ok' then return ts end
              if redis.call('HLEN', key) ~= 3 then return 'corrupt' end
              local id = redis.call('HGET', key, 'id')
              local h = redis.call('HGET', key, 'h')
              local att = redis.call('HGET', key, 'att')
              if (not isUuid(id)) or (not isHash(h)) or (not isCount(att)) then return 'corrupt' end
              if tonumber(att) >= maxWrong then return 'corrupt' end
              return 'ok', id, h, tonumber(att)
            end
            local function checkCounter(key, maxIssues)
              local t = redis.call('TYPE', key).ok
              if t == 'none' then return 'none' end
              if t ~= 'string' then return 'corrupt' end
              local ts, p = ttlState(key)
              if ts ~= 'ok' then return ts end
              local v = redis.call('GET', key)
              if not isCount(v) then return 'corrupt' end
              local n = tonumber(v)
              if n < 1 or n > maxIssues then return 'corrupt' end
              return 'ok', n, p
            end
            local function checkCooldown(key)
              local t = redis.call('TYPE', key).ok
              if t == 'none' then return 'none' end
              if t ~= 'string' then return 'corrupt' end
              local ts, p = ttlState(key)
              if ts ~= 'ok' then return ts end
              if redis.call('GET', key) ~= '1' then return 'corrupt' end
              return 'ok', p
            end
            """;

    /**
     * KEYS: ch, cnt, cd. ARGV: challengeId, codeHash, ttlMs, cooldownMs, windowMs, maxIssues, maxWrong.
     * Kiểm tham số và TOÀN BỘ trạng thái (kể cả khi đang cooldown) trước mọi nhánh trả sớm hay ghi.
     */
    static final String ISSUE_LUA = VALIDATION_LUA + """
            if (not isUuid(ARGV[1])) or (not isHash(ARGV[2])) or (not isPositiveInt(ARGV[3])) or (not isPositiveInt(ARGV[4]))
                or (not isPositiveInt(ARGV[5])) or (not isPositiveInt(ARGV[6])) or (not isPositiveInt(ARGV[7])) then
              return {'CORRUPT', 0}
            end
            local maxIssues = tonumber(ARGV[6])
            local chState = checkChallenge(KEYS[1], tonumber(ARGV[7]))
            local cntState, count, cntTtl = checkCounter(KEYS[2], maxIssues)
            local cdState, cdTtl = checkCooldown(KEYS[3])
            if chState == 'corrupt' or cntState == 'corrupt' or cdState == 'corrupt' then
              return {'CORRUPT', 0}
            end
            if cdState == 'ok' then return {'COOLDOWN', cdTtl} end
            if cntState == 'ok' and count >= maxIssues then return {'LIMIT', cntTtl} end
            if cntState == 'ok' then
              redis.call('INCR', KEYS[2])
            else
              redis.call('SET', KEYS[2], '1', 'PX', ARGV[5])
            end
            redis.call('SET', KEYS[3], '1', 'PX', ARGV[4])
            redis.call('DEL', KEYS[1])
            redis.call('HSET', KEYS[1], 'id', ARGV[1], 'h', ARGV[2], 'att', '0')
            redis.call('PEXPIRE', KEYS[1], ARGV[3])
            return {'OK', 0}
            """;

    /**
     * KEYS: ch. ARGV: challengeId, codeHash, maxWrong. Challenge hỏng → CORRUPT, không đụng; khác challengeId → STALE,
     * không đụng. Chỉ challenge hợp lệ đúng ID mới bị tăng số sai hoặc tiêu thụ; không kéo dài TTL.
     */
    static final String VERIFY_LUA = VALIDATION_LUA + """
            if (not isUuid(ARGV[1])) or (not isHash(ARGV[2])) or (not isPositiveInt(ARGV[3])) then
              return {'CORRUPT', 0}
            end
            local maxWrong = tonumber(ARGV[3])
            local st, id, h, att = checkChallenge(KEYS[1], maxWrong)
            if st == 'none' then return {'NONE', 0} end
            if st ~= 'ok' then return {'CORRUPT', 0} end
            if id ~= ARGV[1] then return {'STALE', 0} end
            if h == ARGV[2] then
              redis.call('DEL', KEYS[1])
              return {'OK', 0}
            end
            att = redis.call('HINCRBY', KEYS[1], 'att', 1)
            if att >= maxWrong then
              redis.call('DEL', KEYS[1])
              return {'LOCKED', 0}
            end
            return {'WRONG', maxWrong - att}
            """;

    /**
     * KEYS: ch. ARGV: challengeId, maxWrong. Trả 1 = đã vô hiệu, 0 = không có challenge, 2 = challenge hiện hành là
     * challenge khác (không đụng), -1 = challenge hỏng (không đụng). Không chạm cnt/cd.
     */
    static final String INVALIDATE_LUA = VALIDATION_LUA + """
            if (not isUuid(ARGV[1])) or (not isPositiveInt(ARGV[2])) then return -1 end
            local st, id = checkChallenge(KEYS[1], tonumber(ARGV[2]))
            if st == 'none' then return 0 end
            if st ~= 'ok' then return -1 end
            if id ~= ARGV[1] then return 2 end
            redis.call('DEL', KEYS[1])
            return 1
            """;

    @SuppressWarnings("rawtypes")
    static final RedisScript<List> ISSUE = new DefaultRedisScript<>(ISSUE_LUA, List.class);
    @SuppressWarnings("rawtypes")
    static final RedisScript<List> VERIFY = new DefaultRedisScript<>(VERIFY_LUA, List.class);
    static final RedisScript<Long> INVALIDATE = new DefaultRedisScript<>(INVALIDATE_LUA, Long.class);

    /**
     * OTP-Redis-IT-PREP: namespace riêng cho Redis IT, một run ID 12 hex mỗi lượt. Chỉ constructor package-private
     * nhận prefix này; bean production luôn dùng {@link #PREFIX}. Script không đổi (chỉ dùng KEYS[]).
     */
    static final Pattern IT_PREFIX = Pattern.compile("^pk:otp:it:[0-9a-f]{12}:v1:$");

    private final StringRedisTemplate redis;
    private final String prefix;

    @Autowired
    public RedisOtpStore(RedisConnectionFactory connectionFactory) {
        this(new StringRedisTemplate(connectionFactory));
    }

    RedisOtpStore(StringRedisTemplate redis) {
        this(redis, PREFIX);
    }

    /** Chỉ cho test cùng package: {@link #PREFIX} hoặc prefix IT hợp lệ; mọi giá trị khác bị từ chối. */
    RedisOtpStore(StringRedisTemplate redis, String prefix) {
        if (!PREFIX.equals(prefix) && (prefix == null || !IT_PREFIX.matcher(prefix).matches())) {
            throw new IllegalArgumentException("prefix OTP không hợp lệ");
        }
        this.redis = redis;
        this.prefix = prefix;
    }

    static String keyBase(OtpPurpose purpose, String phone) {
        return keyBase(PREFIX, purpose, phone);
    }

    static String keyBase(String prefix, OtpPurpose purpose, String phone) {
        return prefix + purpose.name() + ":{" + phone + "}:";
    }

    @Override
    public IssueOutcome issue(OtpPurpose purpose, String phone, String challengeId, String codeHash) {
        String base = keyBase(prefix, purpose, phone);
        List<?> result = redis.execute(ISSUE, List.of(base + "ch", base + "cnt", base + "cd"),
                challengeId, codeHash,
                String.valueOf(OtpPolicy.TTL_SECONDS * 1000L),
                String.valueOf(OtpPolicy.RESEND_COOLDOWN_SECONDS * 1000L),
                String.valueOf(OtpPolicy.ISSUE_WINDOW_SECONDS * 1000L),
                String.valueOf(OtpPolicy.MAX_ISSUES_PER_WINDOW),
                String.valueOf(OtpPolicy.MAX_WRONG_ATTEMPTS));
        String status = statusOf(result);
        long value = valueOf(result);
        return switch (status) {
            case "OK" -> new IssueOutcome(IssueStatus.OK, 0);
            case "COOLDOWN" -> new IssueOutcome(IssueStatus.COOLDOWN, value);
            case "LIMIT" -> new IssueOutcome(IssueStatus.LIMIT, value);
            default -> new IssueOutcome(IssueStatus.CORRUPT, 0);
        };
    }

    @Override
    public VerifyOutcome verify(OtpPurpose purpose, String phone, String challengeId, String codeHash) {
        List<?> result = redis.execute(VERIFY, List.of(keyBase(prefix, purpose, phone) + "ch"),
                challengeId, codeHash, String.valueOf(OtpPolicy.MAX_WRONG_ATTEMPTS));
        String status = statusOf(result);
        long value = valueOf(result);
        return switch (status) {
            case "OK" -> new VerifyOutcome(VerifyStatus.OK, 0);
            case "WRONG" -> new VerifyOutcome(VerifyStatus.WRONG, value);
            case "LOCKED" -> new VerifyOutcome(VerifyStatus.LOCKED, 0);
            case "STALE" -> new VerifyOutcome(VerifyStatus.STALE, 0);
            case "NONE" -> new VerifyOutcome(VerifyStatus.NONE, 0);
            default -> new VerifyOutcome(VerifyStatus.CORRUPT, 0);
        };
    }

    @Override
    public InvalidateStatus invalidate(OtpPurpose purpose, String phone, String challengeId) {
        Long result = redis.execute(INVALIDATE, List.of(keyBase(prefix, purpose, phone) + "ch"),
                challengeId, String.valueOf(OtpPolicy.MAX_WRONG_ATTEMPTS));
        if (result == null) {
            return InvalidateStatus.CORRUPT;
        }
        return switch (result.intValue()) {
            case 1 -> InvalidateStatus.REMOVED;
            case 0 -> InvalidateStatus.NONE;
            case 2 -> InvalidateStatus.NOT_CURRENT;
            default -> InvalidateStatus.CORRUPT;
        };
    }

    private static String statusOf(List<?> result) {
        if (result == null || result.size() != 2 || !(result.get(0) instanceof String status)) {
            return "CORRUPT";
        }
        return status;
    }

    private static long valueOf(List<?> result) {
        if (result == null || result.size() != 2 || !(result.get(1) instanceof Number n)) {
            return 0;
        }
        return n.longValue();
    }
}
