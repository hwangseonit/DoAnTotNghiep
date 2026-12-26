package com.dcm.demo.service.otp;

/**
 * OTP-1: kênh gửi mã đăng nhập (adapter, để sau nối SMS thật). Chỉ vận chuyển; không sinh, lưu hay ghi log mã.
 * Không gửi được → ném {@link OtpDeliveryException}; không bao giờ báo thành công khi chưa gửi.
 */
public interface LoginOtpSender {
    void send(String phone, String code);
}
