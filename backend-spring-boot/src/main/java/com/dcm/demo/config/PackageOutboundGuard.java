package com.dcm.demo.config;

import com.dcm.demo.service.Chat.ConversationAccess;
import com.dcm.demo.service.pkg.PackageRecordAccess;
import com.dcm.demo.service.pkg.PackageStepEvents;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * D8-PKG-REVIEW3B: chốt chặn kênh GỬI RA tới client. Quyền đăng ký {@code /topic/package-records/{id}} chỉ được kiểm lúc SUBSCRIBE
 * ({@link JwtStompInterceptor}); phiên đã đăng ký rồi mất quyền xem (phiếu giao bác sĩ khác, bác sĩ ngừng hoạt động, đổi vai trò)
 * vẫn nằm trong bộ phát của broker. Vì vậy MỖI khung MESSAGE tới đích này được kiểm lại, cho đúng (phiên, mã đăng ký) của người
 * nhận, bằng {@link PackageRecordAccess#canRead} — cùng quy tắc với REST. Mất quyền (hoặc không còn trong sổ, hoặc lỗi khi kiểm)
 * → bỏ khung và xóa đăng ký khỏi sổ (đóng cửa khi lỗi). Đích khác không bị ảnh hưởng.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PackageOutboundGuard implements ChannelInterceptor {
    private final PackageSubscriptionRegistry registry;
    private final PackageRecordAccess recordAccess;
    private final ConversationAccess conversationAccess;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
            return message;
        }
        String destination = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
        if (destination == null || !destination.startsWith(PackageStepEvents.TOPIC_PREFIX)) {
            return message;
        }
        String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        String subscriptionId = SimpMessageHeaderAccessor.getSubscriptionId(message.getHeaders());
        return permits(sessionId, subscriptionId, destination) ? message : null;
    }

    /** Quyết định cho một khung tới (phiên, đăng ký, đích); xóa đăng ký khỏi sổ khi không còn quyền. */
    public boolean permits(String sessionId, String subscriptionId, String destination) {
        Optional<PackageSubscriptionRegistry.Subscription> sub = registry.find(sessionId, subscriptionId);
        if (sub.isEmpty()) {
            log.warn("⛔ STOMP MESSAGE {} bỏ: đăng ký không có trong sổ kiểm quyền", destination);
            return false;
        }
        boolean allowed;
        try {
            allowed = destination.equals(PackageStepEvents.topic(sub.get().recordId()))
                    && recordAccess.canRead(conversationAccess.userOf(sub.get().auth()), sub.get().recordId());
        } catch (RuntimeException e) {
            allowed = false;
        }
        if (!allowed) {
            registry.remove(sessionId, subscriptionId);
            log.warn("⛔ STOMP MESSAGE {} bỏ: người nhận không còn quyền xem phiếu, đã gỡ đăng ký", destination);
        }
        return allowed;
    }
}
