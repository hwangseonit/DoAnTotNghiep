package com.dcm.demo.service.otp;

/** OTP-1: kênh gửi mã không khả dụng hoặc nhà cung cấp không nhận yêu cầu. Thông điệp không chứa mã hay SĐT. */
public class OtpDeliveryException extends RuntimeException {
    public OtpDeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
