package com.dcm.demo.exception;

/** OTP-1: xin mã khi đang cooldown hoặc đã hết hạn mức; trả 429 kèm header Retry-After (giây, làm tròn lên, ≥ 1). */
public class OtpRateLimitException extends AppException {
    private final long retryAfterSeconds;

    public OtpRateLimitException(ErrorCode errorCode, long retryAfterSeconds) {
        super(errorCode);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
