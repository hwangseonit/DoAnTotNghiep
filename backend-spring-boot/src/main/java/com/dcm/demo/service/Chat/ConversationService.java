package com.dcm.demo.service.Chat;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.helpers.FilterHelper;
import org.springframework.dao.DataIntegrityViolationException;
import com.dcm.demo.model.Conversation;
import com.dcm.demo.model.Message;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.ConversationRepository;
import com.dcm.demo.service.Chat.dto.ConversationDTO;
import com.dcm.demo.service.Chat.dto.MessageDTO;
import com.dcm.demo.service.Chat.dto.MessageResponse;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationService {
    private final ConversationRepository repository;
    private final UserService userService;
    private final PatientService patientService;
    private final MessageService messageService;
    private final ConversationAccess access;
    private final StaffRoomProvisioner staffRooms;
    private final ConversationDisplayName displayNames;

    public List<ConversationDTO> getAll() {
        User user = access.currentUser();
        User.Role role = user.getRole();

        if (role.equals(User.Role.LE_TAN)) {
            Specification<Conversation> spec = FilterHelper.equal("responder", "LE_TAN");

            return repository.findAll(spec).stream()
                    .map(it -> {
                        ConversationDTO dto = toDTO(it);
                        dto.setNewMessage(!it.getLastReadAdmin().equals(it.getLastMessage()));
                        return dto;
                    })
                    .toList();
        }
        // CHATBOT-HISTORY-FIX2: danh sách phòng thường chỉ dành cho bệnh nhân (vai trò khác trước đây rơi vào nhánh bệnh nhân và lỗi)
        if (!role.equals(User.Role.BENH_NHAN)) {
            throw new AppException(ErrorCode.CHAT_FORBIDDEN);
        }
        // Lấy hoặc tạo phòng LỄ TÂN theo loại phòng (trước: chỉ tạo khi chưa có phòng NÀO → bệnh nhân đã có phòng AI không mở được
        // chat lễ tân); tạo qua StaffRoomProvisioner để hai yêu cầu đồng thời chỉ sinh một phòng.
        List<Conversation> conversations = repository.findByPatientIdAndResponder(user.getId(), ConversationAccess.STAFF);
        if (conversations.isEmpty()) {
            Conversation room;
            try {
                room = staffRooms.getOrCreate(user.getId());
            } catch (DataIntegrityViolationException e) {
                // lưới an toàn UNIQUE khoa_phong_le_tan (V1) chặn bản trùng → phòng đã do yêu cầu khác tạo, đọc lại
                log.info("Staff room for user {} was created concurrently; re-reading", user.getId());
                room = staffRooms.getOrCreate(user.getId());
            }
            conversations = List.of(room);
            log.info("Staff room {} for patient user {}", room.getId(), user.getId());
        }
        return new ArrayList<>(conversations.stream()
                .map(it -> {
                    ConversationDTO dto = toDTO(it);
                    dto.setNewMessage(!it.getLastReadPatient().equals(it.getLastMessage()));
                    return dto;
                })
                .toList());
    }

    public List<ConversationDTO> getAllAiConversations() {
        User user = access.currentUser();

        return repository.findByPatientIdAndResponder(user.getId(), "AI").stream()
                .map(this::toDTO)
                .toList();
    }

    public MessageResponse loadMessageFirst(Integer conversationId) {
        User user = access.currentUser();
        Conversation conversation = access.require(ConversationAccess.Action.READ, user, conversationId);
        User.Role role = user.getRole();

//tham so khoi tao
        Integer lastReadId = 0;


        if (role.equals(User.Role.LE_TAN)) {
            lastReadId = conversation.getLastReadAdmin();
        } else {
            lastReadId = conversation.getLastReadPatient();
        }
        int totalMessage = messageService.countMessageByConversation(conversation.getId());
        Message lastMessage = messageService.findLastestMessageByConversationId(conversation.getId()).orElse(null);

        Integer latestMessageId = lastMessage != null ? lastMessage.getId() : 0;
        int totalRead = messageService.countReadMessage(conversationId, lastReadId);
        int totalUnread = totalMessage - totalRead;
        List<Message> messages;

//      truong hop chua doc tin nhan nao
        if (lastReadId.equals(latestMessageId)) {
            messages = messageService.findLatestMessage(conversationId);
        }
//      truong hop doc xung quanh tin nhan 30
        else {
            messages = messageService.findMessagesAroundUnread(
                    conversationId,
                    lastReadId
            );
        }
        List<MessageDTO> messageDTOs = messageService.toDTOs(messages);
        updateLastRead(conversationId, role, latestMessageId);
        return MessageResponse.builder()
                .messages(messageDTOs)
                .totalMessage(totalMessage + 1)
                .totalUnread(totalUnread)
                .lastReadId(lastReadId)
                .hasMoreOld(!messages.isEmpty() && messages.get(0).getId() > 1)
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public void clearMessage(Integer conversationId) {
        Conversation conversation = access.require(ConversationAccess.Action.CLEAR, access.currentUser(), conversationId);
        conversation.setLastReadAdmin(0);
        conversation.setLastReadPatient(0);
        conversation.setLastMessage(0);
        conversation.setMessages(new ArrayList<>());
        repository.save(conversation);
    }

    public MessageResponse loadMoreOldMessage(Integer conversationId, Integer messageId) {
        access.require(ConversationAccess.Action.READ, access.currentUser(), conversationId);
        List<Message> messages = messageService.findMessageBeforeId(conversationId, messageId);
        List<MessageDTO> messageDTOs = messageService.toDTOs(messages);
        return MessageResponse.builder()
                .messages(messageDTOs)
                .hasMoreOld(!messages.isEmpty() && messages.get(0).getId() > 1)
                .build();
    }

    public ConversationDTO create(String responder) {
        User user = access.currentUser();

        if (responder.equals(ConversationAccess.STAFF)) {
            // phòng lễ tân luôn qua get-or-create (một phòng/bệnh nhân)
            if (!user.getRole().equals(User.Role.BENH_NHAN)) {
                throw new AppException(ErrorCode.CHAT_FORBIDDEN);
            }
            return toDTO(staffRooms.getOrCreate(user.getId()));
        }
        // hội thoại AI là chức năng của bệnh nhân; phòng tạo ra phải đọc lại được theo ConversationAccess
        if (!user.getRole().equals(User.Role.BENH_NHAN)) {
            throw new AppException(ErrorCode.CHAT_FORBIDDEN);
        }

        Conversation conversation = new Conversation();
        conversation.setPatient(user);
        conversation.setResponder("AI");
        conversation.setName("New Chat");
        conversation.setLastMessage(0);
        conversation.setLastReadAdmin(0);
        conversation.setLastReadPatient(0);
        repository.save(conversation);
        return toDTO(conversation);
    }


    ConversationDTO updateLastRead(Integer conversationId, User.Role role, Integer lastReadId) {
        Conversation conversation = repository.findById(conversationId)
                .orElseThrow(() -> new RuntimeException("Conversation not found with id: " + conversationId));
        if (role.equals(User.Role.LE_TAN)) {
            conversation.setLastReadAdmin(lastReadId);
        } else {
            conversation.setLastReadPatient(lastReadId);
        }
        repository.save(conversation);
        return toDTO(conversation);
    }

    public ConversationDTO updateName(Integer conversationId, String name){
        Conversation conversation = access.require(ConversationAccess.Action.RENAME, access.currentUser(), conversationId);
        conversation.setName(name);
        repository.save(conversation);
        return toDTO(conversation);
    }

    public List<ConversationDTO> toDTOs(List<Conversation> conversations) {
        return conversations.stream().map(this::toDTO).toList();
    }

    public ConversationDTO toDTO(Conversation conversation) {
        ConversationDTO dto = new ConversationDTO();
        dto.setId(conversation.getId());
        dto.setPatientName(ConversationAccess.STAFF.equals(conversation.getResponder())
                ? displayNames.ofOwner(conversation.getPatient() == null ? null : conversation.getPatient().getId())
                : conversation.getName());
        dto.setResponder(conversation.getResponder());
        return dto;
    }

}
