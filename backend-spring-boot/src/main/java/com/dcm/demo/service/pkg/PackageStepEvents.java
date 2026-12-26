package com.dcm.demo.service.pkg;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * D8-PKG-STEPS-SIMPLE: sự kiện WebSocket của tiến trình bước, phát SAU COMMIT (rollback thì không phát; không có giao dịch thì
 * phát ngay). Đích {@code /topic/package-records/{recordId}}; quyền đăng ký do {@code StompDestinationPolicy} +
 * {@code PackageRecordAccess}. Payload chỉ có id và trạng thái, không dữ liệu y tế/định danh. Lỗi broker chỉ ghi log,
 * không làm hỏng lệnh đã commit.
 */
@Slf4j
@Component
public class PackageStepEvents {
    public static final String TOPIC_PREFIX = "/topic/package-records/";

    private final ObjectProvider<SimpMessagingTemplate> messaging;
    private final Clock clock;

    public PackageStepEvents(ObjectProvider<SimpMessagingTemplate> messaging, Clock clock) {
        this.messaging = messaging;
        this.clock = clock;
    }

    public static String topic(Integer recordId) {
        return TOPIC_PREFIX + recordId;
    }

    /** Tiếp nhận vừa sinh tiến trình của phiếu. */
    public void stepsCreated(Integer recordId) {
        send(recordId, payload("STEPS_CREATED", recordId, null, null, null, null, null));
    }

    /** Một bước đổi trạng thái (nhận/hoàn thành/bỏ qua; chỉ định được nhận hoặc HOAN_THANH). */
    public void stepChanged(Integer recordId, Integer stepId, int order, String type, String state, int version) {
        send(recordId, payload("STEP_CHANGED", recordId, stepId, order, type, state, version));
    }

    /** Kết luận đã lưu và phiếu HOAN_THANH. */
    public void recordConcluded(Integer recordId) {
        send(recordId, payload("RECORD_CONCLUDED", recordId, null, null, null, "HOAN_THANH", null));
    }

    private Map<String, Object> payload(String event, Integer recordId, Integer stepId, Integer order, String type, String state,
                                        Integer version) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("event", event);
        p.put("recordId", recordId);
        p.put("stepId", stepId);
        p.put("order", order);
        p.put("type", type);
        p.put("state", state);
        p.put("version", version);
        p.put("at", LocalDateTime.now(clock).toString());
        return p;
    }

    private void send(Integer recordId, Map<String, Object> payload) {
        if (recordId == null) {
            return;
        }
        Runnable send = () -> {
            try {
                SimpMessagingTemplate template = messaging.getIfAvailable();
                if (template != null) {
                    template.convertAndSend(topic(recordId), payload);
                }
            } catch (RuntimeException e) {
                log.warn("[package-events] không phát được sự kiện {} của phiếu {}: {}", payload.get("event"), recordId, e.getClass().getSimpleName());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}
