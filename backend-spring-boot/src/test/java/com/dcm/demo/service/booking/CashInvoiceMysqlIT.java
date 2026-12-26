package com.dcm.demo.service.booking;

import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.InvoiceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * IT hóa đơn tiền mặt (E4) trên MySQL thật — CHƯA CHẠY.
 * <p>
 * Chỉ chạy khi chọn trực tiếp lớp này kèm -Dpk.booking.it=true; đích bị khóa vào 127.0.0.1:13306/pk_booking_it, user
 * pk_booking_it ({@link BookingItTarget}) trước khi tạo DataSource; context {@link CashInvoiceItConfig}, schema chỉ
 * validate. Gọi {@link InvoiceService#createInvoiceForCash} THẬT (proxy @Transactional, repository JPA, MySQL) trong một
 * transaction thử nghiệm do test mở; KHÔNG đi qua MedicalRecordServiceImpl.create hay HTTP, nên chỉ chứng minh service
 * hóa đơn trong transaction này, chưa chứng minh toàn API tạo phiếu.
 * <p>
 * Không có transaction tự rollback bao ngoài test: ca commit kết thúc transaction thật rồi đọc lại bằng kết nối độc lập;
 * ca rollback flush rồi ném lỗi kiểm soát trước commit, sau đó đọc độc lập để chứng minh không còn bản ghi. Dọn dữ liệu
 * chỉ theo bệnh nhân/dịch vụ của lượt, chạy SAU khi đã lấy bằng chứng, và lỗi dọn không che lỗi ban đầu
 * ({@link ItThreadControl#runWithTeardown}).
 */
@SpringJUnitConfig(CashInvoiceItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class CashInvoiceMysqlIT {

    @Autowired
    private InvoiceService invoiceService;
    @Autowired
    private HealthPlanService healthPlanService;
    @Autowired
    private ExaminationServiceRepository serviceRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private CashInvoiceItFixture fixture;

    /** Lỗi kiểm soát do ca rollback chủ động ném trước commit. */
    static final class ControlledRollback extends RuntimeException {
        ControlledRollback() {
            super("lỗi kiểm soát của IT để buộc rollback trước commit");
        }
    }

    private record Captured(Integer recordId, Integer invoiceId) {
    }

    @BeforeEach
    void prepare() {
        // Tra cứu danh mục đi vào repository THẬT (cùng transaction); nhánh KB001 (getExamFeePlan) cố ý không cấu hình
        reset(healthPlanService);
        when(healthPlanService.findById(any())).thenAnswer(call -> serviceRepository.findById(call.getArgument(0)).orElseThrow());
    }

    private TransactionTemplate newTransaction() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private CashInvoiceItFixture.Ids start(AtomicReference<CashInvoiceItFixture.Ids> holder) {
        assertThat(AopUtils.isAopProxy(invoiceService)).as("InvoiceService phải là proxy @Transactional thật").isTrue();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("không có transaction bao ngoài test").isFalse();
        CashInvoiceItFixture.Ids ids = fixture.create(tag());
        holder.set(ids);
        assertThat(fixture.startProblems(ids)).as("trạng thái ban đầu").isEmpty();
        return ids;
    }

    private void cleanupAndCheck(CashInvoiceItFixture.Ids ids, boolean expectNoBusinessRows) {
        if (ids == null) {
            return;
        }
        Map<String, Integer> deleted = fixture.cleanup(ids);
        assertThat(fixture.remaining(ids)).as("còn sót dữ liệu của lượt " + ids.tag() + " sau cleanup " + deleted).isZero();
        if (expectNoBusinessRows) {
            assertThat(deleted).as("cleanup của ca rollback không được phải xóa phiếu/hóa đơn nào")
                    .containsEntry("chi_tiet_hoa_don", 0).containsEntry("hoa_don_thanh_toan", 0).containsEntry("phieu_kham_benh", 0);
        }
    }

    // ---------------------------------------------------------------- A. commit

    @Test
    void cashInvoiceCommitsWithThePatientOfItsRecord() throws Throwable {
        AtomicReference<CashInvoiceItFixture.Ids> holder = new AtomicReference<>();
        ItThreadControl.runWithTeardown(() -> {
            CashInvoiceItFixture.Ids ids = start(holder);

            Captured captured = newTransaction().execute(status -> {
                MedicalRecord record = fixture.persistRecordInCurrentTransaction(ids);
                invoiceService.createInvoiceForCash(record);
                fixture.flushCurrentTransaction();
                return new Captured(record.getId(), fixture.invoiceIdInCurrentTransaction(record.getId()));
            });
            // Transaction đã commit và đóng; mọi lần đọc dưới đây dùng kết nối mới, ngoài transaction đó
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(captured).isNotNull();

            List<Map<String, Object>> records = fixture.committedRecord(captured.recordId());
            assertThat(records).singleElement().satisfies(r -> {
                assertThat(((Number) r.get("id_benh_nhan")).intValue()).isEqualTo(ids.patientId());
                assertThat(((Number) r.get("id_goi_kham")).intValue()).isEqualTo(ids.planId());
                assertThat(r.get("id_bac_si")).isNull();
            });

            List<Map<String, Object>> invoices = fixture.committedInvoicesOfRecord(captured.recordId());
            assertThat(invoices).singleElement().satisfies(i -> {
                assertThat(((Number) i.get("id_hoa_don")).intValue()).isEqualTo(captured.invoiceId());
                assertThat(((Number) i.get("id_benh_nhan")).intValue()).as("hóa đơn thuộc bệnh nhân của phiếu").isEqualTo(ids.patientId());
                assertThat(((Number) i.get("id_phieu_kham")).intValue()).isEqualTo(captured.recordId());
                assertThat(String.valueOf(i.get("phuong_thuc"))).isEqualTo("TIEN_MAT");
                assertThat(String.valueOf(i.get("ma_hoa_don"))).startsWith("HD");
                assertThat(new java.math.BigDecimal(String.valueOf(i.get("tong_tien")))).isEqualByComparingTo(CashInvoiceItFixture.PRICE);
                assertThat(new java.math.BigDecimal(String.valueOf(i.get("so_tien_thanh_toan")))).isEqualByComparingTo(CashInvoiceItFixture.PRICE);
                assertThat(String.valueOf(i.get("trang_thai"))).isEqualTo("DA_THANH_TOAN");
            });

            List<Map<String, Object>> details = fixture.committedDetailsOfInvoice(captured.invoiceId());
            assertThat(details).singleElement().satisfies(d -> {
                assertThat(((Number) d.get("id_dich_vu")).intValue()).isEqualTo(ids.planId());
                assertThat(new java.math.BigDecimal(String.valueOf(d.get("phi_dich_vu")))).isEqualByComparingTo(CashInvoiceItFixture.PRICE);
                assertThat(new java.math.BigDecimal(String.valueOf(d.get("so_tien_thanh_toan")))).isEqualByComparingTo(CashInvoiceItFixture.PRICE);
                assertThat(String.valueOf(d.get("phuong_thuc_thanh_toan"))).isEqualTo("TIEN_MAT");
                assertThat(String.valueOf(d.get("trang_thai"))).isEqualTo("DA_THANH_TOAN");
                assertThat(String.valueOf(d.get("mo_ta"))).isEqualTo(ids.planName());
            });

            assertThat(fixture.committedBusinessRows(ids)).as("đúng 1 phiếu, 1 hóa đơn, 1 dòng của lượt")
                    .containsExactly(Map.entry("phieu_kham_benh", 1L), Map.entry("hoa_don_thanh_toan", 1L),
                            Map.entry("chi_tiet_hoa_don", 1L));
            verify(healthPlanService, never()).getExamFeePlan();
        }, () -> cleanupAndCheck(holder.get(), false));
    }

    // ---------------------------------------------------------------- B. rollback

    @Test
    void flushedCashInvoiceIsRolledBackWithItsRecordWhenTheTransactionFails() throws Throwable {
        AtomicReference<CashInvoiceItFixture.Ids> holder = new AtomicReference<>();
        ItThreadControl.runWithTeardown(() -> {
            CashInvoiceItFixture.Ids ids = start(holder);
            AtomicReference<Captured> captured = new AtomicReference<>();
            AtomicReference<long[]> visibleInsideBeforeRollback = new AtomicReference<>();
            ControlledRollback controlled = new ControlledRollback();

            assertThatThrownBy(() -> newTransaction().execute(status -> {
                MedicalRecord record = fixture.persistRecordInCurrentTransaction(ids);
                invoiceService.createInvoiceForCash(record);
                fixture.flushCurrentTransaction();
                Integer invoiceId = fixture.invoiceIdInCurrentTransaction(record.getId());
                captured.set(new Captured(record.getId(), invoiceId));
                // Bằng chứng flush đã ghi xuống MySQL trong transaction (cùng kết nối), trước khi lỗi xảy ra
                visibleInsideBeforeRollback.set(new long[]{
                        fixture.countInCurrentTransaction("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ?1", record.getId()),
                        fixture.countInCurrentTransaction("SELECT COUNT(*) FROM hoa_don_thanh_toan WHERE id_hoa_don = ?1"
                                + " AND id_benh_nhan IS NOT NULL", invoiceId),
                        fixture.countInCurrentTransaction("SELECT COUNT(*) FROM chi_tiet_hoa_don WHERE id_hoa_don = ?1", invoiceId)});
                throw controlled;
            })).as("lỗi lan ra phải đúng là lỗi kiểm soát, không phải lỗi DB khác").isSameAs(controlled);

            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(captured.get()).as("đã tới bước tạo hóa đơn trước lỗi").isNotNull();
            assertThat(visibleInsideBeforeRollback.get()).as("phiếu, hóa đơn có bệnh nhân, dòng hóa đơn đã được flush")
                    .containsExactly(1L, 1L, 1L);

            // Đọc bằng kết nối độc lập SAU rollback: không còn bản ghi nghiệp vụ nào của ca
            assertThat(fixture.committedByIds(captured.get().recordId(), captured.get().invoiceId()))
                    .as("không còn phiếu/hóa đơn/dòng theo ID đã bắt").isZero();
            assertThat(fixture.committedBusinessRows(ids)).as("không còn phiếu/hóa đơn/dòng của lượt")
                    .containsExactly(Map.entry("phieu_kham_benh", 0L), Map.entry("hoa_don_thanh_toan", 0L),
                            Map.entry("chi_tiet_hoa_don", 0L));
        }, () -> cleanupAndCheck(holder.get(), true));
    }
}
