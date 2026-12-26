package com.dcm.demo.service.booking;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.TransactionTimedOutException;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bộ phân loại nguồn lỗi của probe IT, trên chuỗi exception dựng tay — KHÔNG có DB. Chỉ kiểm nhãn phân loại; loại
 * exception/SQLState/mã lỗi MySQL thực tế chỉ được xác nhận khi IT chạy.
 */
class BookingItProbeDiagnoseTest {

    @Test
    void mysqlLockWaitTimeoutIsDistinguishedFromApplicationTimeout() {
        BookingItProbe.Failure mysql = BookingItProbe.diagnose(new CannotAcquireLockException("x",
                new SQLException("Lock wait timeout exceeded; nội dung bí mật", "40001", 1205)));
        assertThat(mysql.source()).isEqualTo(BookingItProbe.Source.MYSQL_LOCK_WAIT_TIMEOUT);
        assertThat(mysql.vendorCode()).isEqualTo(1205);
        assertThat(mysql.sqlState()).isEqualTo("40001");

        BookingItProbe.Failure cancelled = BookingItProbe.diagnose(new QueryTimeoutException("x",
                new SQLTimeoutException("Statement cancelled", "70100", 1317)));
        assertThat(cancelled.source()).isEqualTo(BookingItProbe.Source.APPLICATION_TIMEOUT);

        assertThat(BookingItProbe.diagnose(new TransactionTimedOutException("deadline")).source())
                .isEqualTo(BookingItProbe.Source.APPLICATION_TIMEOUT);
    }

    @Test
    void deadlockAndUnrelatedErrorsAreNotCountedAsApplicationTimeout() {
        assertThat(BookingItProbe.diagnose(new CannotAcquireLockException("x",
                new SQLException("Deadlock", "40001", 1213))).source()).isEqualTo(BookingItProbe.Source.DEADLOCK);
        assertThat(BookingItProbe.diagnose(new IllegalStateException("x")).source()).isEqualTo(BookingItProbe.Source.OTHER);
        assertThat(BookingItProbe.diagnose(new SQLException("Access denied", "28000", 1045)).source())
                .isEqualTo(BookingItProbe.Source.OTHER);
    }

    @Test
    void diagnosisKeepsOnlyClassNamesNotMessages() {
        BookingItProbe.Failure failure = BookingItProbe.diagnose(new CannotAcquireLockException("SELECT … mật khẩu",
                new SQLException("jdbc:mysql://user:pw@host nội dung bí mật", "40001", 1205)));

        assertThat(failure.chain()).containsExactly(CannotAcquireLockException.class.getName(), SQLException.class.getName());
        assertThat(failure.toString()).doesNotContain("mật khẩu").doesNotContain("pw@host").doesNotContain("bí mật");
    }
}
