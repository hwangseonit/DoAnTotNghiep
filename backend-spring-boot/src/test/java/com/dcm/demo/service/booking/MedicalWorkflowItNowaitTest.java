package com.dcm.demo.service.booking;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phân loại kết quả {@code FOR UPDATE NOWAIT} của ca K4 ({@link MedicalWorkflowMysqlIT#observeNowait}), không DB:
 * JDBC giả chỉ để tái hiện ba nhánh (thành công / 3572 / mã khác) và việc đóng statement. Không chứng minh MySQL thật
 * trả 3572 cho dòng bị khóa — điều đó do assert dòng đích trong K4 kiểm khi chạy IT.
 */
class MedicalWorkflowItNowaitTest {
    private final Connection connection = mock(Connection.class);
    private final PreparedStatement statement = mock(PreparedStatement.class);
    private final ResultSet resultSet = mock(ResultSet.class);

    MedicalWorkflowItNowaitTest() throws SQLException {
        when(connection.prepareStatement(anyString())).thenReturn(statement);
    }

    @Test
    void successfulQueryWithTheRowIsLockAcquiredAndClosesEverything() throws SQLException {
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);

        MedicalWorkflowMysqlIT.LockObservation result = MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5);

        assertThat(result).isEqualTo(MedicalWorkflowMysqlIT.LockObservation.LAY_DUOC_KHOA);
        verify(connection).prepareStatement("SELECT id_bac_si FROM bac_si WHERE id_bac_si = ? FOR UPDATE NOWAIT");
        verify(statement).setInt(1, 5);
        verify(resultSet).close();
        verify(statement).close();
    }

    @Test
    void vendorCode3572IsLocked() throws SQLException {
        when(statement.executeQuery()).thenThrow(new SQLException("lock nowait", "HY000", 3572));

        assertThat(MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5))
                .isEqualTo(MedicalWorkflowMysqlIT.LockObservation.BI_KHOA);
        verify(statement).close();
    }

    @Test
    void anyOtherSqlErrorFailsWithCodeAndCauseInsteadOfBeingCalledLocked() throws SQLException {
        SQLException other = new SQLException("bảng không tồn tại", "42S02", 1146);
        when(statement.executeQuery()).thenThrow(other);

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5));

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasCause(other)
                .hasMessageContaining("vendorCode=1146").hasMessageContaining("SQLState=42S02")
                .hasMessageNotContaining("bảng không tồn tại");
        verify(statement).close();
    }

    @Test
    void lockWaitTimeoutOrDeadlockCodesAreNotTreatedAsNowaitLocked() throws SQLException {
        for (int code : new int[]{1205, 1213, 0}) {
            PreparedStatement ps = mock(PreparedStatement.class);
            when(connection.prepareStatement(anyString())).thenReturn(ps);
            when(ps.executeQuery()).thenThrow(new SQLException("x", "HY000", code));

            assertThat(catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "t", "id", 1)))
                    .as("mã " + code).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void missingRowIsAnErrorNotAnAcquiredLock() throws SQLException {
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(false);

        assertThat(catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("không có dòng");
        verify(resultSet).close();
        verify(statement).close();
    }

    /** fix2 (review fix1): query 3572 nhưng đóng statement lỗi → không trả BI_KHOA, không mất lỗi đóng. */
    @Test
    void closeFailureAfterA3572QueryIsAnErrorNotLocked() throws SQLException {
        SQLException closeFailure = new SQLException("close", "08S01", 0);
        when(statement.executeQuery()).thenThrow(new SQLException("lock nowait", "HY000", 3572));
        doThrow(closeFailure).when(statement).close();

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5));

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasCause(closeFailure)
                .hasMessageContaining("đóng").hasMessageContaining("SQLState=08S01").hasMessageNotContaining("close");
    }

    /** fix2: lỗi ĐÓNG mang mã 3572 vẫn là lỗi — phân loại 3572 chỉ áp cho giai đoạn truy vấn. */
    @Test
    void closeFailureCarrying3572IsStillAnErrorBecauseClassificationIsByPhase() throws SQLException {
        SQLException closeFailure = new SQLException("close", "HY000", 3572);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        doThrow(closeFailure).when(resultSet).close();

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5));

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasCause(closeFailure).hasMessageContaining("đóng");
        verify(statement).close();
    }

    /** fix2: ResultSet và Statement cùng đóng lỗi → lỗi thứ hai là suppressed của lỗi đóng đầu, không mất lỗi nào. */
    @Test
    void bothCloseFailuresAreKept() throws SQLException {
        SQLException rsClose = new SQLException("rs", "08S01", 0);
        SQLException psClose = new SQLException("ps", "08S01", 0);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        doThrow(rsClose).when(resultSet).close();
        doThrow(psClose).when(statement).close();

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5));

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasCause(rsClose);
        assertThat(rsClose.getSuppressed()).containsExactly(psClose);
    }

    /** fix2: lỗi truy vấn khác 3572 là lỗi chính; lỗi đóng đi kèm là suppressed. */
    @Test
    void queryFailureStaysPrimaryAndCarriesTheCloseFailure() throws SQLException {
        SQLException query = new SQLException("q", "42S02", 1146);
        SQLException psClose = new SQLException("ps", "08S01", 0);
        when(statement.executeQuery()).thenThrow(query);
        doThrow(psClose).when(statement).close();

        Throwable thrown = catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5));

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasCause(query).hasMessageContaining("vendorCode=1146");
        assertThat(thrown.getSuppressed()).containsExactly(psClose);
    }

    @Test
    void closeFailureAfterASuccessfulQueryIsAnErrorNotAnAcquiredLock() throws SQLException {
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        doThrow(new SQLException("close", "08S01", 0)).when(resultSet).close();

        assertThat(catchThrowable(() -> MedicalWorkflowMysqlIT.observeNowait(connection, "bac_si", "id_bac_si", 5)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SQLState=08S01");
        verify(statement).close();
    }
}
