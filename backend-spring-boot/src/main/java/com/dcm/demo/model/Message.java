package com.dcm.demo.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "tin_nhan")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Message {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_phong_chat", nullable = false)
    private Conversation conversation;

    @ManyToOne(fetch = FetchType.LAZY)
    // CHATBOT-HISTORY-FIX: sender = null là tin trả lời của AI (MessageService/web đều dựa vào senderId null); cột phải cho NULL.
    @JoinColumn(name = "id_nguoi_gui")
    private User sender;

    // CHATBOT-HISTORY-FIX: câu trả lời AI thường dài hơn 255 ký tự (lỗi 1406). VARCHAR giữ cùng kiểu với bản cũ nên ddl-auto=validate
    // của JAR cũ và mới đều qua; độ dài cột do migration V1 nới lên 8000.
    @Column(name = "noi_dung", length = 8000)
    private String message;

    @CreationTimestamp
    @Column(name = "thoi_gian_gui")
    private LocalDateTime sentTime;

    @OneToMany(mappedBy = "message", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<MessageImage> images = new ArrayList<>();
}
