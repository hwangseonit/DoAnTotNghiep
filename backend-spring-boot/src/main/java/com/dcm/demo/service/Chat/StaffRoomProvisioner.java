package com.dcm.demo.service.Chat;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Conversation;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.ConversationRepository;
import com.dcm.demo.service.interfaces.PatientService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * CHATBOT-HISTORY-FIX2: lấy hoặc tạo phòng chat LỄ TÂN của một bệnh nhân — đúng MỘT phòng kể cả khi nhiều yêu cầu đồng thời.
 * <p>
 * Trước: {@code ConversationService.getAll} chỉ tạo phòng lễ tân khi bệnh nhân CHƯA có phòng nào → bệnh nhân đã có phòng AI
 * không bao giờ có phòng lễ tân. Sau khi bỏ UNIQUE (V1), điều kiện "chưa có phòng" dựa trên đọc thường cũng không chặn được
 * hai yêu cầu đồng thời cùng tạo.
 * <p>
 * Cách làm: một giao dịch riêng (REQUIRES_NEW) khóa dòng {@code nguoi_dung} của bệnh nhân ({@code SELECT … FOR UPDATE}) để tuần tự
 * hóa theo người dùng, rồi đọc KHÓA phòng lễ tân (current read, thấy bản ghi vừa commit của yêu cầu trước), chỉ tạo khi chưa có.
 * Lưới an toàn ở DB: V1 thêm UNIQUE trên cột sinh {@code khoa_phong_le_tan}; nếu vẫn va chạm, nơi gọi đọc lại.
 */
@Component
@RequiredArgsConstructor
public class StaffRoomProvisioner {
    @PersistenceContext
    private EntityManager em;
    private final ConversationRepository repository;
    private final PatientService patientService;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Conversation getOrCreate(Integer userId) {
        User user = em.find(User.class, userId, LockModeType.PESSIMISTIC_WRITE);
        if (user == null) {
            throw new AppException(ErrorCode.CHAT_UNAUTHENTICATED);
        }
        List<Conversation> rooms = repository.findStaffRoomsForUpdate(userId);
        if (!rooms.isEmpty()) {
            return rooms.get(0);
        }
        Conversation room = new Conversation();
        room.setPatient(user);
        room.setResponder(ConversationAccess.STAFF);
        room.setName(roomName(user));
        room.setLastMessage(0);
        room.setLastReadAdmin(0);
        room.setLastReadPatient(0);
        return repository.saveAndFlush(room);
    }

    /** Tên phòng như trước ("Họ tên - SĐT" theo hồ sơ bệnh nhân); không có hồ sơ khớp SĐT thì dùng tên tài khoản (trước đây lỗi NPE). */
    private String roomName(User user) {
        Patient patient = user.getPhone() == null ? null : patientService.findByPhone(user.getPhone());
        if (patient != null) {
            return patient.getFullName() + " - " + patient.getPhone();
        }
        String name = user.getName() != null && !user.getName().isBlank() ? user.getName() : "Bệnh nhân #" + user.getId();
        return user.getPhone() != null ? name + " - " + user.getPhone() : name;
    }
}
