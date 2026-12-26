package com.dcm.demo.service.otp;

import com.dcm.demo.service.account.OwnerPhoneService;

import com.dcm.demo.dto.response.OtpChallengeResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.OtpRateLimitException;
import com.dcm.demo.model.User;
import com.dcm.demo.service.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * OTP-1: cấp và xác minh challenge OTP đăng nhập (hợp đồng ở {@link OtpPolicy}).
 * <ul>
 *   <li>Xin mã: luôn trả cùng một dạng {@link OtpChallengeResponse}; chỉ gửi mã khi SĐT thuộc tài khoản đang hoạt động.
 *       SĐT chưa đăng ký hoặc tài khoản khóa/status NULL nhận challenge "câm": hash lưu là hash của 32 byte ngẫu nhiên,
 *       không mã 6 chữ số nào khớp, nên challenge này không bao giờ xác minh được và không thể dẫn tới cấp token.</li>
 *   <li>Lưu {@code SHA-256(challengeId ":" mã)}, không lưu mã rõ. challengeId (UUID ngẫu nhiên) là salt riêng cho từng
 *       challenge. Hash này KHÔNG chống được dò ngoại tuyến nếu Redis bị đọc (chỉ 10^6 khả năng); bảo vệ thực sự là
 *       TTL ngắn, dùng một lần, giới hạn số sai và hạn mức cấp mã. Muốn chống dò ngoại tuyến cần HMAC với khóa bí mật
 *       riêng (cấu hình secret mới, chưa được duyệt ở lượt này).</li>
 *   <li>Redis lỗi → 503, không fallback. Kênh gửi lỗi → vô hiệu đúng challenge vừa cấp, giữ cooldown/hạn mức, 503.</li>
 *   <li>OTP-1-fix1: dữ liệu Redis vi phạm bất biến (CORRUPT) → 503 ở cả cấp lẫn xác minh, không nhận mã, không tự sửa.</li>
 * </ul>
 * Không ghi mã ra log. REGISTER/RELATIONSHIP không đi qua dịch vụ này.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OtpChallengeService {
    private static final Pattern CODE = Pattern.compile("^[0-9]{" + OtpPolicy.CODE_LENGTH + "}$");
    private static final Pattern CHALLENGE_ID =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OtpStore store;
    private final LoginOtpSender sender;
    private final UserService userService;

    /** POST /api/auth/send-otp. */
    public OtpChallengeResponse issueLogin(String inputPhone) {
        String phone = requirePhone(inputPhone);
        User account = userService.findByPhone(phone).orElse(null);
        boolean deliverable = account != null && Boolean.TRUE.equals(account.getStatus());
        String challengeId = UUID.randomUUID().toString();
        String code = deliverable ? newCode() : null;
        String codeHash = deliverable ? hash(challengeId, code, account.getId()) : hash(challengeId, unguessable(), null);

        OtpStore.IssueOutcome outcome = callStore(() -> store.issue(OtpPurpose.LOGIN, phone, challengeId, codeHash));
        switch (outcome.status()) {
            case OK -> { }
            case COOLDOWN -> throw new OtpRateLimitException(ErrorCode.OTP_RESEND_COOLDOWN, ceilSeconds(outcome.retryAfterMillis()));
            case LIMIT -> throw new OtpRateLimitException(ErrorCode.OTP_ISSUE_LIMIT, ceilSeconds(outcome.retryAfterMillis()));
            default -> throw new AppException(ErrorCode.OTP_UNAVAILABLE);
        }

        if (deliverable) {
            try {
                sender.send(phone, code);
            } catch (RuntimeException e) {
                try {
                    OtpStore.InvalidateStatus invalidated = store.invalidate(OtpPurpose.LOGIN, phone, challengeId);
                    if (invalidated == OtpStore.InvalidateStatus.CORRUPT) {
                        log.warn("[OTP] Challenge vi phạm bất biến khi vô hiệu sau gửi thất bại; không đụng tới dữ liệu");
                    }
                } catch (RuntimeException invalidateFailure) {
                    log.warn("[OTP] Không vô hiệu được challenge sau khi gửi thất bại (challenge tự hết hạn theo TTL)");
                }
                log.warn("[OTP] Gửi mã đăng nhập thất bại: {}", e.getClass().getSimpleName());
                throw new AppException(ErrorCode.OTP_UNAVAILABLE);
            }
        }
        return new OtpChallengeResponse(challengeId, OtpPolicy.RESEND_COOLDOWN_SECONDS, OtpPolicy.TTL_SECONDS);
    }

    /**
     * Xác minh mã cho đúng challenge hiện hành của SĐT. Đúng thì challenge bị tiêu thụ; mọi trường hợp khác ném lỗi 400
     * (hoặc 503 khi hạ tầng lỗi). Mã sai định dạng bị từ chối trước khi chạm lưu trữ (không tính là một lần thử).
     */
    public void verifyLogin(String inputPhone, String challengeId, String code) {
        String phone = requirePhone(inputPhone);
        if (challengeId == null || !CHALLENGE_ID.matcher(challengeId).matches()) {
            throw new AppException(ErrorCode.OTP_REQUEST_INVALID);
        }
        if (code == null || !CODE.matcher(code).matches()) {
            throw new AppException(ErrorCode.OTP_CODE_INVALID);
        }
        Integer accountId = userService.findByPhone(phone).map(User::getId).orElse(null);
        OtpStore.VerifyOutcome outcome =
                callStore(() -> store.verify(OtpPurpose.LOGIN, phone, challengeId, hash(challengeId, code, accountId)));
        switch (outcome.status()) {
            case OK -> { }
            case WRONG -> throw new AppException(ErrorCode.OTP_CODE_INVALID);
            case LOCKED -> throw new AppException(ErrorCode.OTP_ATTEMPTS_EXCEEDED);
            case STALE, NONE -> throw new AppException(ErrorCode.OTP_CHALLENGE_EXPIRED);
            default -> throw new AppException(ErrorCode.OTP_UNAVAILABLE);
        }
    }

    private static String requirePhone(String phone) {
        if (!OwnerPhoneService.isValid(phone)) {
            throw new AppException(ErrorCode.OTP_REQUEST_INVALID);
        }
        return OwnerPhoneService.canonical(phone);
    }

    private static <T> T callStore(Supplier<T> call) {
        try {
            return call.get();
        } catch (DataAccessException e) {
            log.warn("[OTP] Lưu trữ OTP lỗi: {}", e.getClass().getSimpleName());
            throw new AppException(ErrorCode.OTP_UNAVAILABLE);
        }
    }

    static String newCode() {
        return String.format("%0" + OtpPolicy.CODE_LENGTH + "d", RANDOM.nextInt(1_000_000));
    }

    private static String unguessable() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    static String hash(String challengeId, String code) {
        return hash(challengeId, code, null);
    }

    private static String hash(String challengeId, String code, Integer accountId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((challengeId + ":" + accountId + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }

    private static long ceilSeconds(long millis) {
        return Math.max(1, (millis + 999) / 1000);
    }
}
