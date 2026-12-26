package com.dcm.demo.service.booking;

import com.dcm.demo.model.Notification;
import com.dcm.demo.service.interfaces.NotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Thông báo đặt lịch qua @TransactionalEventListener thật trong context Spring tối thiểu, với transaction manager
 * giả (không DB): commit → gửi đúng một lần trong transaction mới; rollback hoặc không có transaction → không gửi.
 */
class AppointmentBookedListenerTest {

    @Configuration
    @EnableTransactionManagement
    static class Config {
    }

    /** Ghi lại begin/commit/rollback; hỗ trợ đồng bộ hóa transaction như manager thật. */
    static final class RecordingTxManager extends AbstractPlatformTransactionManager {
        final List<String> log = new ArrayList<>();

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            log.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            log.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            log.add("rollback");
        }
    }

    private final NotificationService notificationService = mock(NotificationService.class);
    private final RecordingTxManager txManager = new RecordingTxManager();
    private AnnotationConfigApplicationContext context;
    private ApplicationEventPublisher publisher;
    private TransactionTemplate bookingTx;

    @BeforeEach
    void start() {
        context = new AnnotationConfigApplicationContext();
        context.register(Config.class);
        context.registerBean(PlatformTransactionManager.class, () -> txManager);
        context.registerBean(NotificationService.class, () -> notificationService);
        context.registerBean(AppointmentBookedListener.class);
        context.refresh();
        publisher = context;
        bookingTx = new TransactionTemplate(txManager);
    }

    @AfterEach
    void stop() {
        context.close();
    }

    @Test
    void sendsOnlyAfterCommitInANewTransaction() {
        bookingTx.executeWithoutResult(status -> {
            publisher.publishEvent(new AppointmentBookedEvent(41, "Benh nhan A da dat lich kham "));
            verifyNoInteractions(notificationService); // chưa commit thì chưa gửi
        });

        verify(notificationService).send("Benh nhan A da dat lich kham ", Notification.NotificationType.DAT_LICH, 41);
        assertThat(txManager.log).containsExactly("begin", "commit", "begin", "commit");
    }

    @Test
    void rollbackNeverSends() {
        bookingTx.executeWithoutResult(status -> {
            publisher.publishEvent(new AppointmentBookedEvent(42, "x"));
            status.setRollbackOnly();
        });
        assertThatCode(() -> bookingTx.executeWithoutResult(status -> {
            publisher.publishEvent(new AppointmentBookedEvent(43, "y"));
            throw new IllegalStateException("loi sau khi phat su kien");
        })).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(notificationService);
        assertThat(txManager.log).containsExactly("begin", "rollback", "begin", "rollback");
    }

    @Test
    void eventOutsideATransactionIsNotDelivered() {
        publisher.publishEvent(new AppointmentBookedEvent(44, "z"));

        verifyNoInteractions(notificationService);
    }

    @Test
    void notificationFailureDoesNotSurfaceAfterTheBookingCommitted() {
        doThrow(new IllegalStateException("websocket down")).when(notificationService).send(anyString(), any(), any());

        assertThatCode(() -> bookingTx.executeWithoutResult(status ->
                publisher.publishEvent(new AppointmentBookedEvent(45, "w")))).doesNotThrowAnyException();

        verify(notificationService).send(anyString(), any(), any());
        assertThat(txManager.log).containsExactly("begin", "commit", "begin", "rollback");
    }
}
