package com.dcm.demo.local;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mail sender của profile local, cùng kiểu {@code JavaMailSender} mà EmailServiceImpl inject.
 *
 * <ul>
 *   <li>{@code createMimeMessage()}: hành vi gốc, chỉ tạo object trong bộ nhớ (không mở kết nối).</li>
 *   <li>{@code send(...)} → {@link #doSend}: KHÔNG gửi; chỉ đếm và ghi log số thư bị chặn,
 *       không ghi người nhận hay nội dung.</li>
 *   <li>{@link #testConnection()}: fail-closed.</li>
 * </ul>
 * Không có @Component: chỉ được đăng ký qua {@link LocalProfileConfig}.
 */
public class LocalNoopMailSender extends JavaMailSenderImpl {

    private static final Logger log = LoggerFactory.getLogger(LocalNoopMailSender.class);

    private final AtomicInteger suppressedCount = new AtomicInteger();

    @Override
    protected void doSend(MimeMessage[] mimeMessages, @Nullable Object[] originalMessages) throws MailException {
        int count = mimeMessages != null ? mimeMessages.length : 0;
        suppressedCount.addAndGet(count);
        log.info("[pk-local] Đã chặn {} thư: profile local không gửi email (không ghi người nhận/nội dung).", count);
    }

    @Override
    public void testConnection() throws MessagingException {
        throw new MessagingException("[pk-local] Kết nối SMTP bị vô hiệu hóa ở profile local.");
    }

    public int getSuppressedCount() {
        return suppressedCount.get();
    }
}