package com.dcm.demo.service.booking;

import com.dcm.demo.model.Notification;
import com.dcm.demo.service.interfaces.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Thông báo "đặt lịch thành công" chỉ phát sau khi lịch đã commit; rollback thì không phát.
 * Ghi thông báo trong transaction REQUIRES_NEW riêng; lỗi thông báo chỉ ghi log, không ảnh hưởng lịch đã lưu.
 */
@Slf4j
@Component
public class AppointmentBookedListener {
    private final NotificationService notificationService;
    private final TransactionTemplate requiresNew;

    public AppointmentBookedListener(NotificationService notificationService,
                                     PlatformTransactionManager transactionManager) {
        this.notificationService = notificationService;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBooked(AppointmentBookedEvent event) {
        try {
            requiresNew.executeWithoutResult(status -> notificationService.send(
                    event.title(), Notification.NotificationType.DAT_LICH, event.appointmentId()));
        } catch (RuntimeException e) {
            log.warn("Không gửi được thông báo đặt lịch id={} ({})", event.appointmentId(), e.getClass().getSimpleName());
        }
    }
}
