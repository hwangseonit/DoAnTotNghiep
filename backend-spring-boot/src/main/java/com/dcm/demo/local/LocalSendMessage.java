package com.dcm.demo.local;

import com.dcm.demo.dto.request.OtpRequest;
import com.dcm.demo.service.impl.SendMessage;
import org.springframework.data.redis.core.RedisTemplate;

/**
 * Adapter SMS/OTP của profile local, thay bean SendMessage (inject ở AuthServiceImpl và PatientServiceImpl).
 *
 * <ul>
 *   <li>{@link #sendOtp(OtpRequest)}: fail-closed — không gửi SMS, không báo gửi thành công.</li>
 *   <li>{@link #sendLoginCode(String, String)} (OTP-1): fail-closed như trên.</li>
 *   <li>{@code checkOtp(String, Integer)}: kế thừa nguyên bản; chỉ đọc/xóa key trong Redis (Redis local đã duyệt).</li>
 * </ul>
 * Không có @Component/@Service: chỉ được đăng ký bởi LocalIsolationRegistryPostProcessor.
 */
public class LocalSendMessage extends SendMessage {

    public LocalSendMessage(RedisTemplate<String, Object> redisTemplate) {
        super(redisTemplate);
    }

    @Override
    public void sendOtp(OtpRequest request) {
        throw new IllegalStateException("[pk-local] Gửi SMS/OTP bị vô hiệu hóa ở profile local; không có OTP nào được gửi.");
    }

    /** OTP-1: đường gửi mã đăng nhập cũng fail-closed ở local (không gửi, không giữ hay in mã); nơi gọi trả 503. */
    @Override
    public void sendLoginCode(String to, String code) {
        throw new IllegalStateException("[pk-local] Gửi mã đăng nhập OTP bị vô hiệu hóa ở profile local; không có mã nào được gửi.");
    }
}