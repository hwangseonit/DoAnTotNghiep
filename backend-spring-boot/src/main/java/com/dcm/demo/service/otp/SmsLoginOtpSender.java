package com.dcm.demo.service.otp;

import com.dcm.demo.service.impl.SendMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * OTP-1: kênh gửi mã đăng nhập qua bean {@link SendMessage}. Cố ý đi qua bean này (không tự giữ credential SMS):
 * ở profile local, registry cô lập đã thay {@code sendMessage} bằng {@code LocalSendMessage} (fail-closed), nên đường
 * LOGIN không thể gọi SMS thật ở local. Mọi lỗi của kênh được quy về {@link OtpDeliveryException}.
 */
@Component
@RequiredArgsConstructor
public class SmsLoginOtpSender implements LoginOtpSender {
    private final SendMessage sendMessage;

    @Override
    public void send(String phone, String code) {
        try {
            sendMessage.sendLoginCode(phone, code);
        } catch (RuntimeException e) {
            throw new OtpDeliveryException("Kênh gửi mã đăng nhập không khả dụng", e);
        }
    }
}
