package com.dcm.demo.service.Chat;

import com.dcm.demo.model.User;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.dcm.demo.service.Chat.ConversationAccess.Action.AI_MESSAGE;
import static com.dcm.demo.service.Chat.ConversationAccess.Action.CLEAR;
import static com.dcm.demo.service.Chat.ConversationAccess.Action.READ;
import static com.dcm.demo.service.Chat.ConversationAccess.Action.RENAME;
import static com.dcm.demo.service.Chat.ConversationAccess.Action.STAFF_MESSAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** CHATBOT-HISTORY-FIX2: ma trận quyền hội thoại (hành động × vai trò × chủ/không chủ × loại phòng), quy tắc thuần. */
class ConversationAccessTest {
    private static final int OWNER = 10;
    private static final int OTHER = 20;

    /** Kỳ vọng viết tay, độc lập với cài đặt. */
    private static boolean expected(ConversationAccess.Action a, User.Role role, boolean isOwner, String room) {
        boolean patientOwner = isOwner && role == User.Role.BENH_NHAN;
        if ("AI".equals(room)) {
            return patientOwner && (a == READ || a == AI_MESSAGE || a == RENAME || a == CLEAR);
        }
        if ("LE_TAN".equals(room)) {
            return (a == READ || a == STAFF_MESSAGE) && (patientOwner || role == User.Role.LE_TAN);
        }
        return false;
    }

    @Test
    void fullMatrixMatchesTheRules() {
        List<String> mismatches = new ArrayList<>();
        int cases = 0;
        for (ConversationAccess.Action a : ConversationAccess.Action.values()) {
            for (User.Role role : User.Role.values()) {
                for (boolean isOwner : new boolean[]{true, false}) {
                    for (String room : new String[]{"AI", "LE_TAN", "KHAC"}) {
                        cases++;
                        boolean got = ConversationAccess.allowed(a, isOwner ? OWNER : OTHER, role, OWNER, room);
                        if (got != expected(a, role, isOwner, room)) {
                            mismatches.add(a + "/" + role + "/" + (isOwner ? "chu" : "khac") + "/" + room + " -> " + got);
                        }
                    }
                }
            }
        }
        assertEquals(5 * 4 * 2 * 3, cases);
        assertEquals(List.of(), mismatches);
    }

    @Test
    void keyCases() {
        // bệnh nhân khác không đọc/ghi phòng AI hay phòng lễ tân của người khác
        assertFalse(ConversationAccess.allowed(READ, OTHER, User.Role.BENH_NHAN, OWNER, "AI"));
        assertFalse(ConversationAccess.allowed(READ, OTHER, User.Role.BENH_NHAN, OWNER, "LE_TAN"));
        assertFalse(ConversationAccess.allowed(STAFF_MESSAGE, OTHER, User.Role.BENH_NHAN, OWNER, "LE_TAN"));
        // lễ tân không đọc phòng AI của bệnh nhân; đọc và nhắn phòng lễ tân
        assertFalse(ConversationAccess.allowed(READ, OTHER, User.Role.LE_TAN, OWNER, "AI"));
        assertEquals(true, ConversationAccess.allowed(STAFF_MESSAGE, OTHER, User.Role.LE_TAN, OWNER, "LE_TAN"));
        // không ghi tin AI vào phòng lễ tân; không nhắn kiểu lễ tân vào phòng AI
        assertFalse(ConversationAccess.allowed(AI_MESSAGE, OWNER, User.Role.BENH_NHAN, OWNER, "LE_TAN"));
        assertFalse(ConversationAccess.allowed(STAFF_MESSAGE, OWNER, User.Role.BENH_NHAN, OWNER, "AI"));
        // bác sĩ/admin bị từ chối; thiếu dữ liệu bị từ chối
        assertFalse(ConversationAccess.allowed(READ, OTHER, User.Role.BAC_SI, OWNER, "LE_TAN"));
        assertFalse(ConversationAccess.allowed(READ, OTHER, User.Role.ADMIN, OWNER, "LE_TAN"));
        assertFalse(ConversationAccess.allowed(READ, null, User.Role.BENH_NHAN, OWNER, "AI"));
        assertFalse(ConversationAccess.allowed(READ, OWNER, null, OWNER, "AI"));
        assertFalse(ConversationAccess.allowed(READ, OWNER, User.Role.BENH_NHAN, OWNER, null));
    }
}
