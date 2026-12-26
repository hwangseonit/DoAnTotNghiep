package com.dcm.demo.repository;

import com.dcm.demo.model.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, Integer>, JpaSpecificationExecutor<Conversation> {
    List<Conversation> findByPatientId(Integer userId);
    List<Conversation> findByPatientIdAndResponder(Integer userId, String responder);

    /** CHATBOT-HISTORY-FIX2: đọc KHÓA (SELECT … FOR UPDATE) phòng lễ tân của người dùng — luôn thấy bản đã commit mới nhất. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Conversation c WHERE c.patient.id = :userId AND c.responder = 'LE_TAN' ORDER BY c.id")
    List<Conversation> findStaffRoomsForUpdate(@org.springframework.data.repository.query.Param("userId") Integer userId);

}
