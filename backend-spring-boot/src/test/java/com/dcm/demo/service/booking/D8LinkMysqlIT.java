package com.dcm.demo.service.booking;

import com.dcm.demo.config.ClockConfig;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.repository.MedicalRecordRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * IT liên kết lịch–phiếu (D8-link) trên MySQL thật — CHƯA CHẠY. Chỉ có ý nghĩa SAU KHI migration
 * local-dev/migrations/D8-link/V1 đã áp cho pk_booking_it (trước đó Hibernate validate từ chối vì thiếu cột id_dat_lich).
 * <p>
 * Chỉ chạy khi chọn trực tiếp lớp này kèm -Dpk.booking.it=true; đích bị khóa vào 127.0.0.1:13306/pk_booking_it, user
 * pk_booking_it ({@link BookingItTarget}) trước khi tạo DataSource; context {@link D8LinkItConfig}, schema chỉ validate.
 * Mỗi ghi được COMMIT thật trong transaction riêng; mọi kiểm tra đọc lại bằng kết nối độc lập. Ràng buộc được chứng
 * minh bằng mã lỗi MySQL (1062 UNIQUE, 1452 FK) KÈM tên ràng buộc bị vi phạm (uk_/fk_ do V1 tạo), không bằng annotation
 * hay mock; ca FK có đối chứng cùng câu INSERT với lịch tồn tại. Dọn theo ID của lượt
 * ({@link ItThreadControl#runWithTeardown}); lỗi dọn không che lỗi ban đầu.
 */
@SpringJUnitConfig(D8LinkItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class D8LinkMysqlIT {
    private static final int MYSQL_DUPLICATE_KEY = 1062;
    private static final int MYSQL_FK_NO_PARENT = 1452;

    @Autowired
    private MedicalRecordRepository medicalRecordRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private D8LinkItFixture fixture;

    private static final String UNIQUE_LINK = "uk_phieu_kham_benh_id_dat_lich";
    private static final String FK_LINK = "fk_phieu_kham_benh_dat_lich";
    private static final Pattern DUPLICATE_KEY_NAME = Pattern.compile("for key '([^']+)'");
    private static final Pattern FK_CONSTRAINT_NAME = Pattern.compile("CONSTRAINT `([^`]+)`");

    private record Found(Integer recordId, Integer appointmentId, Integer invoiceId) {
    }

    /** Mã lỗi nhà cung cấp và TÊN ràng buộc bị vi phạm (đã bỏ tiền tố schema/table); không giữ message hay SQL. */
    private record Violation(Integer vendorCode, String constraint) {
    }

    /**
     * Đi theo chuỗi cause tới SQLException đầu tiên, trích tên ràng buộc từ message MySQL:
     * 1062 "Duplicate entry … for key '[table.]name'" và 1452 "… CONSTRAINT `name` FOREIGN KEY …". Chỉ trả tên đã chuẩn hóa.
     */
    private static Violation violatedConstraint(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof SQLException sql) {
                String message = String.valueOf(sql.getMessage());
                Matcher matcher = sql.getErrorCode() == MYSQL_DUPLICATE_KEY ? DUPLICATE_KEY_NAME.matcher(message)
                        : FK_CONSTRAINT_NAME.matcher(message);
                String name = matcher.find() ? matcher.group(1) : null;
                if (name != null) {
                    name = name.replace("`", "");
                    name = name.substring(name.lastIndexOf('.') + 1);
                }
                return new Violation(sql.getErrorCode(), name);
            }
        }
        return new Violation(null, null);
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private D8LinkItFixture.Ids start(AtomicReference<D8LinkItFixture.Ids> holder) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("không có transaction bao ngoài test").isFalse();
        D8LinkItFixture.Ids ids = fixture.create(tag(), LocalDate.now(ClockConfig.CLINIC_ZONE).plusDays(3));
        holder.set(ids);
        assertThat(fixture.startProblems(ids)).as("trạng thái ban đầu").isEmpty();
        return ids;
    }

    private void cleanupAndCheck(D8LinkItFixture.Ids ids) {
        if (ids == null) {
            return;
        }
        Map<String, Integer> deleted = fixture.cleanup(ids);
        assertThat(fixture.remaining(ids)).as("còn sót dữ liệu của lượt " + ids.tag() + " sau cleanup " + deleted).isZero();
    }

    /** Gọi repository THẬT trong một transaction chỉ đọc; trả ID (đọc trong transaction để không chạm lazy ngoài phiên). */
    private Optional<Found> findByAppointment(Integer appointmentId) {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        readOnly.setReadOnly(true);
        return readOnly.execute(status -> medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId)
                .map((MedicalRecord record) -> new Found(record.getId(), record.getAppointment().getId(),
                        record.getInvoice() == null ? null : record.getInvoice().getId())));
    }

    // ---------------------------------------------------------------- phiếu trực tiếp

    @Test
    void directRecordsWithoutAppointmentKeepANullLinkAndManyAreAllowed() throws Throwable {
        AtomicReference<D8LinkItFixture.Ids> holder = new AtomicReference<>();
        ItThreadControl.runWithTeardown(() -> {
            D8LinkItFixture.Ids ids = start(holder);

            fixture.commitRecord(ids, null, "-n1");
            fixture.commitRecord(ids, null, "-n2");

            assertThat(fixture.recordsOfPatient(ids)).as("hai phiếu trực tiếp đều được commit").isEqualTo(2);
            assertThat(fixture.unlinkedRecordsOfPatient(ids)).as("cả hai có id_dat_lich NULL (UNIQUE cho phép nhiều NULL)").isEqualTo(2);
        }, () -> cleanupAndCheck(holder.get()));
    }

    // ---------------------------------------------------------------- UNIQUE: một lịch tối đa một phiếu

    @Test
    void oneAppointmentCannotBeLinkedToTwoRecords() throws Throwable {
        AtomicReference<D8LinkItFixture.Ids> holder = new AtomicReference<>();
        ItThreadControl.runWithTeardown(() -> {
            D8LinkItFixture.Ids ids = start(holder);
            Integer appointment = ids.appointment(0);
            Integer first = fixture.commitRecord(ids, appointment, "-a1");

            Throwable second = catchThrowable(() -> fixture.commitRecord(ids, appointment, "-a2"));

            assertThat(second).as("phiếu thứ hai cho cùng lịch phải bị từ chối").isNotNull();
            // Mã phiếu khác nhau (-a1/-a2) nên UNIQUE ma_phieu_kham không thể là nguyên nhân; xác nhận đúng ràng buộc liên kết
            assertThat(violatedConstraint(second)).as("MySQL từ chối bằng chính UNIQUE liên kết lịch, chuỗi lỗi "
                            + BookingItProbe.diagnose(second).chain())
                    .isEqualTo(new Violation(MYSQL_DUPLICATE_KEY, UNIQUE_LINK));
            assertThat(fixture.recordsLinkedTo(appointment)).as("chỉ phiếu đầu tiên còn liên kết với lịch").containsExactly(first);
            assertThat(fixture.recordsOfPatient(ids)).as("phiếu thứ hai không được commit").isEqualTo(1);
        }, () -> cleanupAndCheck(holder.get()));
    }

    // ---------------------------------------------------------------- FK: lịch phải tồn tại

    @Test
    void foreignKeyRejectsALinkToAMissingAppointment() throws Throwable {
        AtomicReference<D8LinkItFixture.Ids> holder = new AtomicReference<>();
        ItThreadControl.runWithTeardown(() -> {
            D8LinkItFixture.Ids ids = start(holder);
            Integer existing = ids.appointment(3);

            // Đối chứng: CÙNG câu INSERT trực tiếp, chỉ khác là lịch tồn tại → phải thành công (các cột bắt buộc khác hợp lệ)
            fixture.insertRecordRawLink(ids, existing, "-ok");
            assertThat(fixture.recordsLinkedTo(existing)).as("đối chứng INSERT với lịch tồn tại").hasSize(1);

            Integer missing = fixture.missingAppointmentId();
            Throwable rejected = catchThrowable(() -> fixture.insertRecordRawLink(ids, missing, "-fk"));

            assertThat(rejected).as("liên kết tới lịch không tồn tại phải bị DB từ chối").isNotNull();
            assertThat(violatedConstraint(rejected)).as("MySQL từ chối bằng chính FK liên kết lịch, chuỗi lỗi "
                            + BookingItProbe.diagnose(rejected).chain())
                    .isEqualTo(new Violation(MYSQL_FK_NO_PARENT, FK_LINK));
            assertThat(fixture.recordsLinkedTo(missing)).isEmpty();
            assertThat(fixture.recordsOfPatient(ids)).as("chỉ còn phiếu đối chứng").isEqualTo(1);
        }, () -> cleanupAndCheck(holder.get()));
    }

    // ---------------------------------------------------------------- truy xuất theo lịch

    @Test
    void findByAppointmentReturnsTheLinkedRecordWithOrWithoutInvoiceAndNothingForAnUnlinkedAppointment() throws Throwable {
        AtomicReference<D8LinkItFixture.Ids> holder = new AtomicReference<>();
        ItThreadControl.runWithTeardown(() -> {
            D8LinkItFixture.Ids ids = start(holder);
            Integer withInvoice = ids.appointment(1);
            Integer withoutInvoice = ids.appointment(2);
            Integer unlinked = ids.appointment(3);
            Integer recordB = fixture.commitRecord(ids, withInvoice, "-b");
            Integer invoiceB = fixture.commitInvoice(ids, recordB, "-b");
            Integer recordC = fixture.commitRecord(ids, withoutInvoice, "-c");
            fixture.commitRecord(ids, null, "-d");

            assertThat(findByAppointment(withInvoice)).as("lịch có phiếu và hóa đơn")
                    .contains(new Found(recordB, withInvoice, invoiceB));
            assertThat(findByAppointment(withoutInvoice)).as("lịch có phiếu, chưa có hóa đơn")
                    .contains(new Found(recordC, withoutInvoice, null));
            assertThat(findByAppointment(unlinked)).as("lịch chưa có phiếu (phiếu trực tiếp không được tính)").isEmpty();
            assertThat(fixture.recordsLinkedTo(withInvoice)).containsExactly(recordB);
            assertThat(fixture.recordsLinkedTo(withoutInvoice)).containsExactly(recordC);
            assertThat(fixture.recordsLinkedTo(unlinked)).isEmpty();
        }, () -> cleanupAndCheck(holder.get()));
    }
}
