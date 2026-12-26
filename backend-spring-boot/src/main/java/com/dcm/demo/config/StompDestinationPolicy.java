package com.dcm.demo.config;

import org.springframework.messaging.simp.stomp.StompCommand;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CHATBOT-HISTORY-FIX3: luật ĐÍCH cho khung STOMP do CLIENT gửi lên (quy tắc thuần, không I/O — kiểm bằng unit test).
 * <ul>
 *   <li>SEND: chỉ tới đích ứng dụng {@code /app/**} (đi qua @MessageMapping → controller kiểm quyền ghi và xác định người gửi).
 *       Trước đây client SEND thẳng {@code /topic/chat/{id}} (tiền tố broker) thì SimpleBroker phát ngay cho người đang nghe,
 *       bỏ qua controller, không lưu DB.</li>
 *   <li>SUBSCRIBE: không chứa ký tự mẫu của AntPathMatcher ({@code * ? { }}) — SimpleBroker so khớp mẫu nên một đăng ký mẫu
 *       nghe được đích khác; trước đây chỉ chặn {@code *} và {@code {}, nên {@code ?} ở đích KHÔNG bắt đầu bằng /topic/chat
 *       (vd. {@code /topic/?hat/1}) né được kiểm quyền mà vẫn khớp {@code /topic/chat/1}.
 *       Mọi đích bắt đầu {@code /topic/chat} phải đúng dạng {@code /topic/chat/<id>} (id dương, không số 0 đầu) → cần kiểm quyền ĐỌC phòng.</li>
 *   <li>Lệnh khác: không xét đích.</li>
 * </ul>
 */
public final class StompDestinationPolicy {
    public enum Decision { ALLOW, DENY, CHECK_CHAT_READ, CHECK_PACKAGE_RECORD_READ }

    public record Result(Decision decision, Integer roomId, String reason) {
        static Result allow() { return new Result(Decision.ALLOW, null, null); }
        static Result deny(String reason) { return new Result(Decision.DENY, null, reason); }
    }

    public static final String APP_PREFIX = "/app/";
    private static final Pattern CHAT_ROOM = Pattern.compile("^/topic/chat/([1-9][0-9]{0,8})$");
    /** D8-PKG-STEPS-SIMPLE: sự kiện tiến trình bước của một phiếu gói; quyền đăng ký = quyền xem tiến trình. */
    private static final Pattern PACKAGE_RECORD = Pattern.compile("^/topic/package-records/([1-9][0-9]{0,8})$");
    private static final String PATTERN_CHARS = "*?{}";

    private StompDestinationPolicy() {
    }

    public static Result evaluate(StompCommand command, String destination) {
        if (command == StompCommand.SEND) {
            if (destination == null || !destination.startsWith(APP_PREFIX)) {
                return Result.deny("CHAT_403: client chỉ được gửi tới /app/** (qua controller)");
            }
            return Result.allow();
        }
        if (command == StompCommand.SUBSCRIBE) {
            if (destination == null || destination.isBlank()) {
                return Result.deny("CHAT_403: thiếu đích đăng ký");
            }
            for (char c : PATTERN_CHARS.toCharArray()) {
                if (destination.indexOf(c) >= 0) {
                    return Result.deny("CHAT_403: không cho phép đăng ký theo mẫu");
                }
            }
            if (destination.startsWith("/topic/chat")) {
                Matcher m = CHAT_ROOM.matcher(destination);
                if (!m.matches()) {
                    return Result.deny("CHAT_403: đích chat phải là /topic/chat/<id phòng>");
                }
                return new Result(Decision.CHECK_CHAT_READ, Integer.valueOf(m.group(1)), null);
            }
            if (destination.startsWith("/topic/package-records")) {
                Matcher m = PACKAGE_RECORD.matcher(destination);
                if (!m.matches()) {
                    return Result.deny("STEP_403: đích phải là /topic/package-records/<id phiếu>");
                }
                return new Result(Decision.CHECK_PACKAGE_RECORD_READ, Integer.valueOf(m.group(1)), null);
            }
            return Result.allow();
        }
        return Result.allow();
    }
}
