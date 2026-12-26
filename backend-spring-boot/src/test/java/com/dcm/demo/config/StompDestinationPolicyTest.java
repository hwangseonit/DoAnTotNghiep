package com.dcm.demo.config;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompCommand;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.dcm.demo.config.StompDestinationPolicy.Decision.ALLOW;
import static com.dcm.demo.config.StompDestinationPolicy.Decision.CHECK_CHAT_READ;
import static com.dcm.demo.config.StompDestinationPolicy.Decision.CHECK_PACKAGE_RECORD_READ;
import static com.dcm.demo.config.StompDestinationPolicy.Decision.DENY;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** CHATBOT-HISTORY-FIX3: luật đích STOMP cho khung client (SEND chỉ /app/**; SUBSCRIBE không mẫu; chat đúng /topic/chat/&lt;id&gt;). */
class StompDestinationPolicyTest {

    private static void expect(Map<String, Object[]> cases, StompCommand cmd, String dest, StompDestinationPolicy.Decision d, Integer room) {
        cases.put(cmd + " " + dest, new Object[]{cmd, dest, d, room});
    }

    @Test
    void destinationRules() {
        Map<String, Object[]> c = new LinkedHashMap<>();
        // SEND: chỉ qua controller
        expect(c, StompCommand.SEND, "/app/chat.send", ALLOW, null);
        expect(c, StompCommand.SEND, "/topic/chat/1", DENY, null);          // trước FIX3: broker phát thẳng, bỏ qua controller
        expect(c, StompCommand.SEND, "/topic/notifications/book.3", DENY, null);
        expect(c, StompCommand.SEND, "/queue/x", DENY, null);
        expect(c, StompCommand.SEND, "/doctor/1", DENY, null);
        expect(c, StompCommand.SEND, "/chatroom/1", DENY, null);
        expect(c, StompCommand.SEND, "app/chat.send", DENY, null);
        expect(c, StompCommand.SEND, null, DENY, null);
        // SUBSCRIBE kênh chat: đúng id cụ thể → kiểm quyền đọc
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/1", CHECK_CHAT_READ, 1);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/123456789", CHECK_CHAT_READ, 123456789);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/?", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/?hat/1", DENY, null);       // trước FIX3 lọt qua: né tiền tố /topic/chat, AntPathMatcher vẫn khớp /topic/chat/1
        expect(c, StompCommand.SUBSCRIBE, "/topic/c?at/12", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/1?", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/*", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/**", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/{id}", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/**", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/01", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/0", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/1/x", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/1abc", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chat/12345678901", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/chatroom", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, null, DENY, null);
        // D8-PKG-STEPS-SIMPLE: đích sự kiện tiến trình bước: đúng /topic/package-records/<id> mới được xét quyền; còn lại từ chối
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/7", CHECK_PACKAGE_RECORD_READ, 7);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/123456789", CHECK_PACKAGE_RECORD_READ, 123456789);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/0", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/07", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/7/x", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/*", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/?", DENY, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/package-records/12345678901", DENY, null);
        expect(c, StompCommand.SEND, "/topic/package-records/7", DENY, null);   // client không tự phát sự kiện
        // SUBSCRIBE topic khác: giữ hành vi
        expect(c, StompCommand.SUBSCRIBE, "/topic/notifications/book.3", ALLOW, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/appointments.5", ALLOW, null);
        expect(c, StompCommand.SUBSCRIBE, "/topic/invoice.7", ALLOW, null);
        // lệnh khác không xét đích
        expect(c, StompCommand.CONNECT, null, ALLOW, null);
        expect(c, StompCommand.UNSUBSCRIBE, null, ALLOW, null);
        expect(c, StompCommand.DISCONNECT, null, ALLOW, null);

        List<String> sai = new ArrayList<>();
        for (Map.Entry<String, Object[]> e : c.entrySet()) {
            Object[] v = e.getValue();
            StompDestinationPolicy.Result r = StompDestinationPolicy.evaluate((StompCommand) v[0], (String) v[1]);
            if (r.decision() != v[2] || (v[3] != null && !v[3].equals(r.roomId()))) {
                sai.add(e.getKey() + " -> " + r.decision() + "/" + r.roomId() + " (mong " + v[2] + "/" + v[3] + ")");
            }
        }
        assertEquals(List.of(), sai);
        assertEquals(45, c.size());   // 8 SEND + 20 SUBSCRIBE kênh chat/mẫu + 3 SUBSCRIBE topic khác + 3 lệnh khác
    }
}
