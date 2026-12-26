package com.dcm.demo.service.booking;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * Ranh giới transaction dùng chung cho các lệnh đi theo giao thức khóa đặt lịch (đặt lịch, lệnh trạng thái, tiếp nhận):
 * REQUIRES_NEW + READ_COMMITTED + timeout {@value #TIMEOUT_SECONDS}s, mở bằng TransactionTemplate để không phụ thuộc
 * isolation của transaction bên ngoài; lỗi khóa phát sinh cả khi flush/commit được dịch ở NGOÀI ranh giới thành 409.
 */
@Slf4j
public final class BookingTransactions {
    public static final int TIMEOUT_SECONDS = 10;

    private BookingTransactions() {
    }

    public static <T> T run(PlatformTransactionManager transactionManager, String name, Supplier<T> work) {
        try {
            return template(transactionManager, name).execute(status -> work.get());
        } catch (PessimisticLockingFailureException | QueryTimeoutException | TransactionTimedOutException
                 | jakarta.persistence.LockTimeoutException | jakarta.persistence.PessimisticLockException e) {
//          chi cac loi cho khoa/deadlock/het thoi gian da xac dinh; loi DB khac giu nguyen
            log.warn("{} không lấy được khóa ({})", name, e.getClass().getSimpleName());
            throw new AppException(ErrorCode.APPOINTMENT_LOCK_CONFLICT);
        }
    }

    private static TransactionTemplate template(PlatformTransactionManager transactionManager, String name) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        template.setTimeout(TIMEOUT_SECONDS);
        template.setName(name);
        return template;
    }
}
