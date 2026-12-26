package com.dcm.demo.config;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.service.Chat.ConversationAccess;
import com.dcm.demo.service.booking.BookingPatientAccess;
import com.dcm.demo.service.pkg.PackageRecordAccess;
import com.dcm.demo.service.pkg.PackageStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * D8-PKG-REVIEW3B-FIX2: tài khoản bị khóa (status=false hoặc NULL) ngừng nhận tiến độ. Dùng {@link PackageRecordAccess} THẬT
 * (quy tắc tài khoản đang hoạt động đặt trong {@code requireRead}, dùng chung REST/SUBSCRIBE/chốt chặn gửi ra), broker đơn giản
 * thật của Spring và {@link JwtStompInterceptor} thật. Thứ tự: đăng ký hợp lệ → khóa tài khoản → phát sự kiện.
 */
class PackageStompAccountLockTest {
    private static final String TOPIC = "/topic/package-records/7";

    private final Map<Integer, User> users = new HashMap<>();
    private PackageSubscriptionRegistry registry;
    private JwtStompInterceptor inbound;
    private SimpMessagingTemplate template;
    private SimpleBrokerMessageHandler broker;
    private final List<Message<?>> delivered = new ArrayList<>();

    private User account(int id, Boolean status) {
        User u = new User();
        u.setId(id);
        u.setRole(User.Role.ADMIN);   // ADMIN: xem mọi phiếu — chỉ còn quy tắc "tài khoản đang hoạt động" quyết định
        u.setStatus(status);
        users.put(id, u);
        return u;
    }

    @BeforeEach
    void setUp() {
        registry = new PackageSubscriptionRegistry();
        // PackageRecordAccess thật; chỉ truy vấn tuyến phiếu (phiếu gói số 7) được giả lập
        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T query(String sql, ResultSetExtractor<T> rse, Object... args) {
                return (T) new PackageRecordAccess.Route(1, 1, null, null);
            }
        };
        PackageRecordAccess access = new PackageRecordAccess(mock(PackageStore.class), mock(BookingPatientAccess.class), jdbc);
        ConversationAccess conversation = mock(ConversationAccess.class);
        when(conversation.userOf(any())).thenAnswer(inv -> {
            User u = users.get(Integer.parseInt(((Authentication) inv.getArgument(0)).getName()));
            if (u == null) {
                throw new AppException(ErrorCode.CHAT_UNAUTHENTICATED);
            }
            return u;
        });
        AuthenticationManager jwt = mock(AuthenticationManager.class);
        when(jwt.authenticate(any())).thenAnswer(inv -> new UsernamePasswordAuthenticationToken(
                ((BearerTokenAuthenticationToken) inv.getArgument(0)).getToken(), "n/a", List.of()));
        inbound = new JwtStompInterceptor(jwt, conversation, access, registry);

        ExecutorSubscribableChannel clientInbound = new ExecutorSubscribableChannel();
        ExecutorSubscribableChannel clientOutbound = new ExecutorSubscribableChannel();
        ExecutorSubscribableChannel brokerChannel = new ExecutorSubscribableChannel();
        clientOutbound.addInterceptor(new PackageOutboundGuard(registry, access, conversation));
        clientOutbound.subscribe(delivered::add);
        broker = new SimpleBrokerMessageHandler(clientInbound, clientOutbound, brokerChannel, List.of("/topic"));
        broker.start();
        template = new SimpMessagingTemplate(brokerChannel);
    }

    private Message<?> subscribeFrame(String session, String subscription, int userId) {
        StompHeaderAccessor h = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        h.setSessionId(session);
        h.setSubscriptionId(subscription);
        h.setDestination(TOPIC);
        h.setNativeHeader("Authorization", "Bearer " + userId);
        h.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], h.getMessageHeaders());
    }

    private void subscribe(String session, String subscription, int userId) {
        SimpMessageHeaderAccessor connect = SimpMessageHeaderAccessor.create(SimpMessageType.CONNECT);
        connect.setSessionId(session);
        broker.handleMessage(MessageBuilder.createMessage(new byte[0], connect.getMessageHeaders()));
        inbound.preSend(subscribeFrame(session, subscription, userId), null);
        SimpMessageHeaderAccessor simp = SimpMessageHeaderAccessor.create(SimpMessageType.SUBSCRIBE);
        simp.setSessionId(session);
        simp.setSubscriptionId(subscription);
        simp.setDestination(TOPIC);
        broker.handleMessage(MessageBuilder.createMessage(new byte[0], simp.getMessageHeaders()));
    }

    private int deliveredTo(String session) {
        return (int) delivered.stream().filter(m -> SimpMessageHeaderAccessor.getMessageType(m.getHeaders()) == SimpMessageType.MESSAGE
                && session.equals(SimpMessageHeaderAccessor.getSessionId(m.getHeaders()))).count();
    }

    @Test
    void lockedAccountStopsReceiving_activeSubscribersKeepReceiving() {
        User locked = account(1, true);
        User nulled = account(2, true);
        account(3, true);
        subscribe("sLocked", "sub-0", 1);
        subscribe("sNull", "sub-0", 2);
        subscribe("sActive", "sub-0", 3);

        template.convertAndSend(TOPIC, "STEP_CHANGED#1");
        assertEquals(1, deliveredTo("sLocked"));
        assertEquals(1, deliveredTo("sNull"));
        assertEquals(1, deliveredTo("sActive"));

        locked.setStatus(false);   // quản trị khóa tài khoản sau khi đã đăng ký hợp lệ
        nulled.setStatus(null);    // trạng thái NULL cũng không phải "đang hoạt động"
        template.convertAndSend(TOPIC, "STEP_CHANGED#2");
        assertEquals(1, deliveredTo("sLocked"), "status=false → không nhận khung sau khi bị khóa");
        assertEquals(1, deliveredTo("sNull"), "status=NULL → không nhận");
        assertEquals(2, deliveredTo("sActive"), "người còn quyền vẫn nhận");
        assertEquals(1, registry.size(), "hai đăng ký bị gỡ, còn một");
    }

    @Test
    void lockedAccountCannotSubscribe() {
        account(4, false);
        account(5, null);
        assertThrows(MessageDeliveryException.class, () -> inbound.preSend(subscribeFrame("sX", "sub-0", 4), null));
        assertThrows(MessageDeliveryException.class, () -> inbound.preSend(subscribeFrame("sY", "sub-0", 5), null));
        assertEquals(0, registry.size());
    }
}
