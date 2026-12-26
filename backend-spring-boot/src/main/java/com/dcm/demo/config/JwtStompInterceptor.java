package com.dcm.demo.config;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.service.Chat.ConversationAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.MessageDeliveryException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtStompInterceptor implements ExecutorChannelInterceptor {
    private final AuthenticationManager jwtAuthManager;
    private final ConversationAccess conversationAccess;
    private final com.dcm.demo.service.pkg.PackageRecordAccess packageRecordAccess;
    /** D8-PKG-REVIEW3B: sổ đăng ký package-records đã qua kiểm quyền; {@link PackageOutboundGuard} kiểm lại mỗi khung gửi ra. */
    private final PackageSubscriptionRegistry packageSubscriptions;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null)
            return message;

        if (StompCommand.CONNECT.equals(accessor.getCommand()) || StompCommand.SEND.equals(accessor.getCommand())
                || StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            String authHeader = accessor.getFirstNativeHeader("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7);

                try {
                    // Authenticate token
                    Authentication preAuth = new BearerTokenAuthenticationToken(token);
                    Authentication auth = jwtAuthManager.authenticate(preAuth);

                    // Set user for WebSocket message
                    accessor.setUser(auth);

                    // Lưu authentication vào message header để truyền sang thread khác
                    accessor.setHeader("simpAuthentication", auth);

                    log.info("✅ WebSocket authentication successful for user: {} (Command: {}, Thread: {})",
                            auth.getName(), accessor.getCommand(), Thread.currentThread().getName());
                } catch (Exception e) {
                    log.error("❌ WebSocket authentication failed: {}", e.getMessage(), e);
                }
            }
        }
        if (StompCommand.SUBSCRIBE.equals(accessor.getCommand()) || StompCommand.SEND.equals(accessor.getCommand())) {
            checkDestination(accessor, message);
        }
        if (StompCommand.UNSUBSCRIBE.equals(accessor.getCommand())) {
            packageSubscriptions.remove(accessor.getSessionId(), accessor.getSubscriptionId());
        }
        return message;
    }

    /**
     * CHATBOT-HISTORY-FIX2/FIX3: kiểm ĐÍCH của khung SEND/SUBSCRIBE theo {@link StompDestinationPolicy}.
     * <ul>
     *   <li>SEND ngoài /app/** (vd. thẳng /topic/chat/{id}) bị từ chối → tin client chỉ đi qua controller
     *       ({@code ChatController.sendMessage} kiểm quyền ghi, gán người gửi, lưu DB rồi mới phát).</li>
     *   <li>SUBSCRIBE theo mẫu (* ? { }) bị từ chối; /topic/chat/&lt;id&gt; chỉ được khi người dùng của phiên (CONNECT) hoặc
     *       Authorization của khung có quyền ĐỌC phòng theo ConversationAccess.</li>
     * </ul>
     * Bị từ chối → ném lỗi → máy chủ trả khung ERROR, không tạo đăng ký / không chuyển tin. Topic khác giữ nguyên hành vi.
     */
    private void checkDestination(StompHeaderAccessor accessor, Message<?> message) {
        String dest = accessor.getDestination();
        StompDestinationPolicy.Result r = StompDestinationPolicy.evaluate(accessor.getCommand(), dest);
        if (r.decision() == StompDestinationPolicy.Decision.DENY) {
            log.warn("⛔ STOMP {} {} bị từ chối: {}", accessor.getCommand(), dest, r.reason());
            throw new MessageDeliveryException(message, r.reason());
        }
        if (r.decision() != StompDestinationPolicy.Decision.CHECK_CHAT_READ
                && r.decision() != StompDestinationPolicy.Decision.CHECK_PACKAGE_RECORD_READ) {
            return;
        }
        Authentication auth = accessor.getUser() instanceof Authentication a ? a
                : (Authentication) accessor.getHeader("simpAuthentication");
        if (r.decision() == StompDestinationPolicy.Decision.CHECK_PACKAGE_RECORD_READ) {
            // D8-PKG-STEPS-SIMPLE: quyền đăng ký = quyền xem tiến trình phiếu (PackageRecordAccess dùng chung với REST)
            try {
                packageRecordAccess.requireRead(conversationAccess.userOf(auth), r.roomId());
                packageSubscriptions.register(accessor.getSessionId(), accessor.getSubscriptionId(), auth, r.roomId());
            } catch (AppException e) {
                log.warn("⛔ STOMP SUBSCRIBE {} bị từ chối: {}", dest, e.getErrorCode().getCode());
                throw new MessageDeliveryException(message, e.getErrorCode().getCode() + ": " + e.getErrorCode().getMessage());
            }
            return;
        }
        try {
            conversationAccess.require(ConversationAccess.Action.READ, conversationAccess.userOf(auth), r.roomId());
        } catch (AppException e) {
            log.warn("⛔ STOMP SUBSCRIBE {} bị từ chối: {}", dest, e.getErrorCode().getCode());
            throw new MessageDeliveryException(message, e.getErrorCode().getCode() + ": " + e.getErrorCode().getMessage());
        }
    }

    @Override
    public Message<?> beforeHandle(Message<?> message, MessageChannel channel,
            org.springframework.messaging.MessageHandler handler) {
        // Được gọi trong thread của message handler - SAU KHI thread switch
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor != null) {
            Authentication auth = (Authentication) accessor.getHeader("simpAuthentication");
            if (auth != null) {
                // Set SecurityContext cho thread này
                SecurityContextHolder.getContext().setAuthentication(auth);
                log.info("✅ Set authentication in handler thread: {} (Thread: {})",
                        auth.getName(), Thread.currentThread().getName());
            }
        }
        return message;
    }

    @Override
    public void afterMessageHandled(Message<?> message, MessageChannel channel,
            org.springframework.messaging.MessageHandler handler,
            Exception ex) {
        // Clear SecurityContext sau khi handler xong
        SecurityContextHolder.clearContext();
        log.debug("🧹 Cleared SecurityContext after handler (Thread: {})",
                Thread.currentThread().getName());
    }
}