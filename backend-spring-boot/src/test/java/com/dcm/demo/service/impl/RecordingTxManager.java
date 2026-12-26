package com.dcm.demo.service.impl;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Transaction manager giả (không DB) cho test đơn vị: ghi lại định nghĩa transaction và begin/commit/rollback,
 * có thể ném lỗi khi commit để mô phỏng lỗi flush/commit. Không chứng minh hành vi JPA/MySQL.
 */
final class RecordingTxManager extends AbstractPlatformTransactionManager {
    final List<TransactionDefinition> definitions = new ArrayList<>();
    final List<String> log = new ArrayList<>();
    Supplier<RuntimeException> commitFailure;

    @Override
    protected Object doGetTransaction() {
        return new Object();
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        definitions.add(definition);
        log.add("begin");
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        if (commitFailure != null) {
            log.add("commit-failed");
            throw commitFailure.get();
        }
        log.add("commit");
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        log.add("rollback");
    }
}
