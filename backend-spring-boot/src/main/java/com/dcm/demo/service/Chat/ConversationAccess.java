package com.dcm.demo.service.Chat;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Conversation;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.ConversationRepository;
import com.dcm.demo.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * CHATBOT-HISTORY-FIX2: quyền với hội thoại theo CHỦ SỞ HỮU, VAI TRÒ và LOẠI PHÒNG (dùng chung cho REST và WebSocket).
 * <ul>
 *   <li>Phòng AI ({@code nguoi_phan_hoi='AI'}): chỉ bệnh nhân sở hữu được đọc, ghi tin (lưu lịch sử chat AI), đổi tên, xóa tin.</li>
 *   <li>Phòng lễ tân ({@code 'LE_TAN'}): bệnh nhân sở hữu hoặc người dùng vai trò LE_TAN được đọc và nhắn tin;
 *       không ai đổi tên/xóa tin qua API hội thoại (tên phòng do hệ thống đặt).</li>
 *   <li>Vai trò khác (BAC_SI, ADMIN) và người không sở hữu: bị từ chối.</li>
 * </ul>
 * Người dùng hiện tại lấy từ SecurityContext (REST, hoặc luồng xử lý STOMP đã được JwtStompInterceptor gắn xác thực);
 * phiên ẩn danh → 401 thay vì lỗi 500 khi đọc id từ "anonymousUser".
 */
@Component
@RequiredArgsConstructor
public class ConversationAccess {
    public static final String AI = "AI";
    public static final String STAFF = "LE_TAN";

    public enum Action { READ, STAFF_MESSAGE, AI_MESSAGE, RENAME, CLEAR }

    private final ConversationRepository conversations;
    private final UserRepository users;

    /** Quy tắc thuần (không I/O). */
    public static boolean allowed(Action action, Integer actorId, User.Role role, Integer ownerId, String responder) {
        if (action == null || actorId == null || role == null || responder == null) {
            return false;
        }
        boolean owner = ownerId != null && ownerId.equals(actorId) && role == User.Role.BENH_NHAN;
        boolean ai = AI.equals(responder);
        boolean staffRoom = STAFF.equals(responder);
        return switch (action) {
            case READ, STAFF_MESSAGE -> ai ? (action == Action.READ && owner) : staffRoom && (owner || role == User.Role.LE_TAN);
            case AI_MESSAGE, RENAME, CLEAR -> ai && owner;
        };
    }

    /** Người dùng đang đăng nhập; ẩn danh/không có xác thực → CHAT_401. */
    public User currentUser() {
        return userOf(SecurityContextHolder.getContext().getAuthentication());
    }

    public User userOf(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throw new AppException(ErrorCode.CHAT_UNAUTHENTICATED);
        }
        Integer id;
        try {
            id = Integer.valueOf(auth.getName());
        } catch (NumberFormatException e) {
            throw new AppException(ErrorCode.CHAT_UNAUTHENTICATED);
        }
        return users.findById(id).orElseThrow(() -> new AppException(ErrorCode.CHAT_UNAUTHENTICATED));
    }

    /** Tải hội thoại và kiểm quyền; không có → CHAT_404, không được phép → CHAT_403. */
    public Conversation require(Action action, User actor, Integer conversationId) {
        if (actor == null) {
            throw new AppException(ErrorCode.CHAT_UNAUTHENTICATED);
        }
        if (conversationId == null) {
            throw new AppException(ErrorCode.CHAT_NOT_FOUND);
        }
        Conversation c = conversations.findById(conversationId).orElseThrow(() -> new AppException(ErrorCode.CHAT_NOT_FOUND));
        Integer ownerId = c.getPatient() == null ? null : c.getPatient().getId();
        if (!allowed(action, actor.getId(), actor.getRole(), ownerId, c.getResponder())) {
            throw new AppException(ErrorCode.CHAT_FORBIDDEN);
        }
        return c;
    }
}
