package com.dcm.demo.dto.response;

/**
 * OTP-1: kết quả xin mã đăng nhập. Cùng một dạng cho mọi SĐT (đã đăng ký, chưa đăng ký, tài khoản khóa); không chứa mã.
 * {@code resendAfterSeconds} là cooldown gửi lại, tách khỏi {@code expiresInSeconds} là hạn dùng mã.
 */
public record OtpChallengeResponse(String challengeId, long resendAfterSeconds, long expiresInSeconds) {
}
