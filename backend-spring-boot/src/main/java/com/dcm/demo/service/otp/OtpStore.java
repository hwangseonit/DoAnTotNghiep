package com.dcm.demo.service.otp;

/**
 * OTP-1: lưu trữ challenge OTP. Mỗi thao tác phải nguyên tử phía lưu trữ (bản Redis: một script Lua mỗi thao tác).
 * Chỉ lưu hash của mã, không lưu mã rõ. Lỗi hạ tầng được ném ra (DataAccessException), không nuốt.
 */
public interface OtpStore {

    /**
     * Cấp challenge mới thay challenge cũ: kiểm cooldown và hạn mức cửa sổ cố định, nếu được thì ghi challenge
     * {@code (challengeId, codeHash, số sai = 0)} với TTL, đặt cooldown và tăng bộ đếm.
     */
    IssueOutcome issue(OtpPurpose purpose, String phone, String challengeId, String codeHash);

    /**
     * Xác minh: chỉ khi challenge hiện hành đúng {@code challengeId}. Đúng hash → tiêu thụ (xóa); sai → tăng số sai,
     * đủ giới hạn thì xóa. Challenge khác (đã thay) không bị đọc ghi.
     */
    VerifyOutcome verify(OtpPurpose purpose, String phone, String challengeId, String codeHash);

    /**
     * Vô hiệu challenge chỉ khi nó vẫn là {@code challengeId} (dùng khi gửi thất bại). Giữ cooldown và bộ đếm.
     * OTP-1-fix1: phân biệt đã vô hiệu / không có challenge / challenge hiện hành là cái khác / challenge hỏng; hai
     * trường hợp sau không bị đụng tới.
     */
    InvalidateStatus invalidate(OtpPurpose purpose, String phone, String challengeId);

    /** CORRUPT: key tồn tại nhưng vi phạm bất biến (sai kiểu, mất TTL, sai field/định dạng, bộ đếm ngoài miền). */
    enum IssueStatus { OK, COOLDOWN, LIMIT, CORRUPT }

    enum VerifyStatus { OK, WRONG, LOCKED, STALE, NONE, CORRUPT }

    enum InvalidateStatus { REMOVED, NONE, NOT_CURRENT, CORRUPT }

    /** {@code retryAfterMillis} > 0 khi COOLDOWN/LIMIT. */
    record IssueOutcome(IssueStatus status, long retryAfterMillis) {
    }

    /** {@code remainingAttempts} chỉ có nghĩa khi WRONG. */
    record VerifyOutcome(VerifyStatus status, long remainingAttempts) {
    }
}
