package com.dcm.demo.config;

import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * D8-PKG-REVIEW3B: sổ các đăng ký {@code /topic/package-records/{id}} đã qua kiểm quyền lúc SUBSCRIBE, để
 * {@link PackageOutboundGuard} kiểm LẠI quyền xem của đúng người đăng ký trước MỖI khung gửi ra. Khóa theo (phiên, mã đăng ký);
 * giữ {@link Authentication} của khung SUBSCRIBE (quyền thật vẫn đọc lại từ DB mỗi lần: vai trò, phân công, bác sĩ hoạt động).
 * Hủy đăng ký/ngắt phiên → xóa khỏi sổ.
 */
@Component
public class PackageSubscriptionRegistry {
    public record Subscription(Authentication auth, Integer recordId) {
    }

    private final Map<String, Subscription> subscriptions = new ConcurrentHashMap<>();

    private static String key(String sessionId, String subscriptionId) {
        return sessionId + "\u0000" + subscriptionId;
    }

    public void register(String sessionId, String subscriptionId, Authentication auth, Integer recordId) {
        if (sessionId != null && subscriptionId != null) {
            subscriptions.put(key(sessionId, subscriptionId), new Subscription(auth, recordId));
        }
    }

    public Optional<Subscription> find(String sessionId, String subscriptionId) {
        if (sessionId == null || subscriptionId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(subscriptions.get(key(sessionId, subscriptionId)));
    }

    public void remove(String sessionId, String subscriptionId) {
        if (sessionId != null && subscriptionId != null) {
            subscriptions.remove(key(sessionId, subscriptionId));
        }
    }

    public void removeSession(String sessionId) {
        if (sessionId != null) {
            String prefix = sessionId + "\u0000";
            subscriptions.keySet().removeIf(k -> k.startsWith(prefix));
        }
    }

    public int size() {
        return subscriptions.size();
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        removeSession(event.getSessionId());
    }
}
