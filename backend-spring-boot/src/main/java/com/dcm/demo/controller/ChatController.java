package com.dcm.demo.controller;

import com.dcm.demo.model.User;
import com.dcm.demo.service.Chat.ConversationAccess;
import com.dcm.demo.service.Chat.ConversationService;
import com.dcm.demo.service.Chat.MessageService;
import com.dcm.demo.service.Chat.dto.ConversationDTO;
import com.dcm.demo.service.Chat.dto.MessageDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

import java.security.Principal;

@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatController {

    private final SimpMessagingTemplate messagingTemplate;
    private final MessageService messageService;
    private final ConversationService conversationService;
    private final ConversationAccess access;

    /**
     * Chat lễ tân qua WebSocket. CHATBOT-HISTORY-FIX2: chỉ phòng LE_TAN, người gửi phải là bệnh nhân sở hữu phòng hoặc lễ tân;
     * tin luôn mang người gửi thật (không để null — null dành cho tin AI). Bị từ chối → không lưu, không phát.
     */
    @MessageMapping("/chat.send")
    public void sendMessage(@Payload MessageDTO request, Principal principal) {
        try {
            User me = access.currentUser();
            access.require(ConversationAccess.Action.STAFF_MESSAGE, me, request == null ? null : request.getConversationId());
            request.setSenderId(me.getId());
            MessageDTO newMessage = messageService.create(request);

            messagingTemplate.convertAndSend(
                    "/topic/chat/" + newMessage.getConversationId(),
                    newMessage);
        } catch (Exception e) {
            log.error("❌ Error processing chat message:fffffff {}", e.getMessage(), e);
            throw e; // Re-throw để Spring WebSocket xử lý
        }
    }

    @ResponseBody
    @PostMapping("/api/chat")
    public MessageDTO restSendMessage(@RequestBody MessageDTO request) {
        // CHATBOT-HISTORY-FIX2: lưu lịch sử chat AI — có conversationId thì phải là phòng AI của chính người gọi;
        // không có thì tạo phòng AI mới (chỉ bệnh nhân). Phòng lễ tân/phòng người khác → 403.
        User me = access.currentUser();
        if (request.getConversationId() != null) {
            access.require(ConversationAccess.Action.AI_MESSAGE, me, request.getConversationId());
        }
        boolean isNewConversation = false;
        if(request.getConversationId() == null){
            ConversationDTO conversationDTO = conversationService.create("AI");
            request.setConversationId(conversationDTO.getId());
            isNewConversation = true;
        }
        MessageDTO newMessage = messageService.create(request);
        newMessage.setCreateNewAIConversation(isNewConversation);
        return newMessage;
    }
}
