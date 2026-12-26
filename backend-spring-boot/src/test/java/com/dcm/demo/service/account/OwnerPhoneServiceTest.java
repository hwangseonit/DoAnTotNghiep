package com.dcm.demo.service.account;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OwnerPhoneServiceTest {
    @Test
    void secondWriterChecksEquivalentNumberOnlyAfterFirstCompletes() throws Exception {
        UserRepository users = mock(UserRepository.class);
        OwnerPhoneService phones = new OwnerPhoneService(users, mock(PatientRepository.class));
        AtomicReference<List<User>> committed = new AtomicReference<>(List.of());
        when(users.findAllByPhoneIn(List.of("0900000123", "+84900000123")))
                .thenAnswer(call -> committed.get());
        var executor = Executors.newSingleThreadExecutor();
        var entering = new CountDownLatch(1);
        var acquired = new CountDownLatch(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            phones.serializeWrites();
            assertThat(phones.availablePhone("0900000123", 1)).isEqualTo("0900000123");
            var second = executor.submit(() -> {
                TransactionSynchronizationManager.initSynchronization();
                try {
                    entering.countDown();
                    phones.serializeWrites();
                    acquired.countDown();
                    assertThatThrownBy(() -> phones.availablePhone("+84900000123", 2))
                            .isInstanceOfSatisfying(AppException.class, error ->
                                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_PHONE_IN_USE));
                } finally {
                    completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);
                }
            });
            assertThat(entering.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(acquired.await(150, TimeUnit.MILLISECONDS)).isFalse();
            User winner = new User();
            winner.setId(1);
            committed.set(List.of(winner));
            completeTransaction(TransactionSynchronization.STATUS_COMMITTED);
            second.get(3, TimeUnit.SECONDS);
        } finally {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);
            }
            executor.shutdownNow();
        }
    }

    private static void completeTransaction(int status) {
        var callbacks = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationManager.clearSynchronization();
        callbacks.forEach(callback -> callback.afterCompletion(status));
    }
}
