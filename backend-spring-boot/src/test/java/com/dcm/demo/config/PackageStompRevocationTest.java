package com.dcm.demo.config;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.service.Chat.ConversationAccess;
import com.dcm.demo.service.pkg.PackageRecordAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AuthenticationManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * D8-PKG-REVIEW3B: phiên WebSocket đã đăng ký {@code /topic/package-records/{id}} phải NGỪNG nhận tiến độ khi mất quyền xem phiếu.
 * Dùng broker đơn giản THẬT của Spring (SimpleBrokerMessageHandler) + kênh gửi ra có {@link PackageOutboundGuard}; quyền xem là
 * {@link PackageRecordAccess} giả lập (quy tắc thật được kiểm ở IT MySQL). Đăng ký qua {@link JwtStompInterceptor} thật.
 */
class PackageStompRevocationTest {
    private static final String TOPIC = "/topic/package-records/7";

    private PackageSubscriptionRegistry registry;
    private PackageRecordAccess access;
    private ConversationAccess conversation;
    private JwtStompInterceptor inbound;
    private SimpMessagingTemplate template;
    private final List<Message<?>> delivered = new ArrayList<>();
    private final Set<Integer> mayRead = new HashSet<>();
    private SimpleBrokerMessageHandler broker;

    private static User user(int id) {
        User u = new User();
        u.setId(id);
        u.setRole(User.Role.BAC_SI);
        return u;
    }

    private static Authentication auth(int id) {
        return new UsernamePasswordAuthenticationToken(String.valueOf(id), "n/a", List.of());
    }

    @BeforeEach
    void setUp() {
        registry = new PackageSubscriptionRegistry();
        access = mock(PackageRecordAccess.class);
        conversation = mock(ConversationAccess.class);
        when(conversation.userOf(any())).thenAnswer(inv -> user(Integer.parseInt(((Authentication) inv.getArgument(0)).getName())));
        when(access.canRead(any(), any())).thenAnswer(inv -> mayRead.contains(((User) inv.getArgument(0)).getId()));
        Mockito.doAnswer(inv -> {
            if (!mayRead.contains(((User) inv.getArgument(0)).getId())) {
                throw new AppException(ErrorCode.STEP_FORBIDDEN);
            }
            return null;
        }).when(access).requireRead(any(), any());
        AuthenticationManager jwt = mock(AuthenticationManager.class);
        when(jwt.authenticate(any())).thenAnswer(inv -> {
            String token = (String) ((org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken)
                    inv.getArgument(0)).getToken();
            return auth(Integer.parseInt(token));
        });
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

    /** CONNECT thật vào broker: SimpleBrokerMessageHandler chỉ gửi cho phiên đã CONNECT. */
    private void connect(String session) {
        SimpMessageHeaderAccessor c = SimpMessageHeaderAccessor.create(SimpMessageType.CONNECT);
        c.setSessionId(session);
        broker.handleMessage(MessageBuilder.createMessage(new byte[0], c.getMessageHeaders()));
    }

    /** SUBSCRIBE qua JwtStompInterceptor thật (kiểm quyền + ghi sổ) rồi chuyển cho broker thật, như đường vào của máy chủ. */
    private void subscribe(String session, String subscription, int userId, String destination) {
        StompHeaderAccessor h = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        h.setSessionId(session);
        h.setSubscriptionId(subscription);
        h.setDestination(destination);
        h.setNativeHeader("Authorization", "Bearer " + userId);
        h.setLeaveMutable(true);
        connect(session);
        Message<byte[]> frame = MessageBuilder.createMessage(new byte[0], h.getMessageHeaders());
        Message<?> passed = inbound.preSend(frame, null);
        SimpMessageHeaderAccessor simp = SimpMessageHeaderAccessor.create(SimpMessageType.SUBSCRIBE);
        simp.setSessionId(session);
        simp.setSubscriptionId(subscription);
        simp.setDestination(destination);
        broker.handleMessage(MessageBuilder.createMessage(new byte[0], simp.getMessageHeaders()));
        assertTrue(passed != null);
    }

    private void unsubscribe(String session, String subscription) {
        StompHeaderAccessor h = StompHeaderAccessor.create(StompCommand.UNSUBSCRIBE);
        h.setSessionId(session);
        h.setSubscriptionId(subscription);
        h.setLeaveMutable(true);
        inbound.preSend(MessageBuilder.createMessage(new byte[0], h.getMessageHeaders()), null);
    }

    private int deliveredTo(String session) {
        return (int) delivered.stream().filter(m -> SimpMessageHeaderAccessor.getMessageType(m.getHeaders()) == SimpMessageType.MESSAGE
                && session.equals(SimpMessageHeaderAccessor.getSessionId(m.getHeaders()))).count();
    }

    @Test
    void subscriberStopsReceivingWhenViewRightIsLost_otherSubscribersKeepReceiving() {
        mayRead.addAll(Set.of(1, 2));
        subscribe("sA", "sub-0", 1, TOPIC);
        subscribe("sB", "sub-0", 2, TOPIC);
        assertEquals(2, registry.size());

        template.convertAndSend(TOPIC, "STEP_CHANGED#1");
        assertEquals(1, deliveredTo("sA"), "A còn quyền → nhận");
        assertEquals(1, deliveredTo("sB"), "B còn quyền → nhận");

        mayRead.remove(1);   // phiếu giao bác sĩ khác / bác sĩ ngừng hoạt động: A mất quyền xem
        template.convertAndSend(TOPIC, "STEP_CHANGED#2");
        assertEquals(1, deliveredTo("sA"), "A mất quyền → khung thứ hai KHÔNG tới A");
        assertEquals(2, deliveredTo("sB"), "B vẫn nhận");
        assertEquals(1, registry.size(), "đăng ký của A bị gỡ khỏi sổ");

        mayRead.add(1);      // có lại quyền nhưng đăng ký cũ đã bị gỡ: phải đăng ký lại mới nhận tiếp (đóng cửa khi không có trong sổ)
        template.convertAndSend(TOPIC, "STEP_CHANGED#3");
        assertEquals(1, deliveredTo("sA"));
        subscribe("sA", "sub-1", 1, TOPIC);
        template.convertAndSend(TOPIC, "STEP_CHANGED#4");
        assertEquals(2, deliveredTo("sA"), "đăng ký lại sau khi có quyền → nhận tiếp");
    }

    @Test
    void subscriptionRefusedWhenNoRightAtSubscribeTime_andNothingRegistered() {
        StompHeaderAccessor h = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        h.setSessionId("sC");
        h.setSubscriptionId("sub-0");
        h.setDestination(TOPIC);
        h.setNativeHeader("Authorization", "Bearer 9");
        h.setLeaveMutable(true);
        Message<byte[]> frame = MessageBuilder.createMessage(new byte[0], h.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> inbound.preSend(frame, null));
        assertEquals(0, registry.size());
    }

    @Test
    void subscriptionNotInRegistryNeverReceives_failClosed() {
        // đăng ký thẳng vào broker, không qua JwtStompInterceptor (không có trong sổ kiểm quyền)
        connect("sD");
        SimpMessageHeaderAccessor simp = SimpMessageHeaderAccessor.create(SimpMessageType.SUBSCRIBE);
        simp.setSessionId("sD");
        simp.setSubscriptionId("sub-0");
        simp.setDestination(TOPIC);
        broker.handleMessage(MessageBuilder.createMessage(new byte[0], simp.getMessageHeaders()));
        template.convertAndSend(TOPIC, "STEP_CHANGED");
        assertEquals(0, deliveredTo("sD"));
    }

    @Test
    void unsubscribeAndDisconnectRemoveFromRegistry_otherDestinationsUnaffected() {
        mayRead.add(1);
        subscribe("sE", "sub-0", 1, TOPIC);
        subscribe("sE", "sub-1", 1, "/topic/package-records/8");
        assertEquals(2, registry.size());
        unsubscribe("sE", "sub-0");
        assertEquals(1, registry.size());
        registry.removeSession("sE");
        assertEquals(0, registry.size());

        // đích khác (không phải package-records) không đi qua chốt chặn: vẫn tới người đã đăng ký
        SimpMessageHeaderAccessor simp = SimpMessageHeaderAccessor.create(SimpMessageType.SUBSCRIBE);
        connect("sF");
        simp.setSessionId("sF");
        simp.setSubscriptionId("sub-0");
        simp.setDestination("/topic/other/1");
        broker.handleMessage(MessageBuilder.createMessage(new byte[0], simp.getMessageHeaders()));
        template.convertAndSend("/topic/other/1", "x");
        assertEquals(1, deliveredTo("sF"));
    }

    @Test
    void checkErrorFailsClosed() {
        mayRead.add(1);
        subscribe("sG", "sub-0", 1, TOPIC);
        Mockito.doThrow(new AppException(ErrorCode.CHAT_UNAUTHENTICATED)).when(conversation).userOf(any());
        template.convertAndSend(TOPIC, "STEP_CHANGED");
        assertEquals(0, deliveredTo("sG"));
        assertEquals(0, registry.size());
    }
}
