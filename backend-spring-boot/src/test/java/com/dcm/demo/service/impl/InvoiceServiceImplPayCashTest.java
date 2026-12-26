package com.dcm.demo.service.impl;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.InvoiceMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * MW-CASH-PAYMENT-F2: {@link InvoiceServiceImpl#payCash} chạy thật trên hóa đơn/dòng phí dựng sẵn (vai trò bản đọc khóa do
 * workflow truyền vào); repository là mock. Chứng minh quy tắc đối soát và "từ chối thì không ghi gì"; KHÔNG chứng minh khóa
 * InnoDB hay tuần tự hóa thật (thuộc MySQL IT m1–m3).
 */
class InvoiceServiceImplPayCashTest {
    static final int INVOICE = 900;
    static final int S10 = 10, S40 = 40, P20 = 20, OTHER = 99;

    InvoiceRepository invoices;
    InvoiceDetailRepository lines;
    InvoiceServiceImpl service;
    Invoice invoice;
    final List<InvoiceDetail> locked = new ArrayList<>();
    int nextLineId = 1;

    @BeforeEach
    void setUp() {
        invoices = mock(InvoiceRepository.class);
        lines = mock(InvoiceDetailRepository.class);
        service = new InvoiceServiceImpl(invoices, lines, mock(DoctorService.class), mock(HealthPlanService.class),
                mock(InvoiceMapper.class), mock(RedisTemplate.class));
        invoice = new Invoice();
        invoice.setId(INVOICE);
        invoice.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
        locked.clear();
    }

    private InvoiceDetail line(int serviceId, String fee, String paid, InvoiceDetail.Status status) {
        HealthPlan plan = new HealthPlan();
        plan.setId(serviceId);
        InvoiceDetail line = new InvoiceDetail();
        line.setId(nextLineId++);
        line.setInvoice(invoice);
        line.setHealthPlan(plan);
        line.setFee(new BigDecimal(fee));
        line.setPaidAmount(new BigDecimal(paid));
        line.setStatus(status);
        line.setPaymentMethod(status == InvoiceDetail.Status.CHUA_THANH_TOAN ? null : Invoice.PaymentMethod.CHUYEN_KHOAN);
        locked.add(line);
        return line;
    }

    /** Tổng/đã thu khớp đúng các dòng đã dựng (hóa đơn đối soát được). */
    private void totals(String total, String paid) {
        invoice.setTotalAmount(new BigDecimal(total));
        invoice.setPaidAmount(new BigDecimal(paid));
        invoice.setStatus(Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
    }

    private record Snapshot(String total, String paid, Invoice.PaymentStatus status, List<String> lineStates) {
    }

    private Snapshot snapshot() {
        return new Snapshot(invoice.getTotalAmount() == null ? null : invoice.getTotalAmount().toPlainString(),
                invoice.getPaidAmount() == null ? null : invoice.getPaidAmount().toPlainString(), invoice.getStatus(),
                locked.stream().map(l -> l.getId() + ":" + l.getFee() + ":" + l.getPaidAmount() + ":" + l.getStatus() + ":"
                        + l.getPaymentMethod()).toList());
    }

    private void assertRejectedUntouched(ErrorCode expected, List<Integer> serviceIds, String amount) {
        Snapshot before = snapshot();
        Throwable thrown = catchThrowable(() -> service.payCash(invoice, locked, serviceIds,
                amount == null ? null : new BigDecimal(amount)));
        assertThat(thrown).isInstanceOf(AppException.class);
        assertThat(((AppException) thrown).getErrorCode()).isEqualTo(expected);
        assertThat(snapshot()).as("từ chối thì hóa đơn và mọi dòng giữ nguyên").isEqualTo(before);
        verify(lines, never()).save(any());
        verify(invoices, never()).save(any());
    }

    // ---------------- thu hợp lệ ----------------

    @Test
    void paysTheOneUnpaidLineWithTheServerComputedAmountAndLeavesOtherLinesAlone() {
        InvoiceDetail exam = line(7, "100000", "100000", InvoiceDetail.Status.DA_THANH_TOAN);
        InvoiceDetail target = line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        InvoiceDetail other = line(S40, "40000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("190000", "100000");

        service.payCash(invoice, locked, List.of(S10), new BigDecimal("50000"));

        assertThat(target.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);
        assertThat(target.getPaidAmount()).isEqualByComparingTo("50000");
        assertThat(target.getPaymentMethod()).isEqualTo(Invoice.PaymentMethod.TIEN_MAT);
        assertThat(other.getStatus()).as("dòng không được yêu cầu giữ nguyên").isEqualTo(InvoiceDetail.Status.CHUA_THANH_TOAN);
        assertThat(other.getPaidAmount()).isEqualByComparingTo("0");
        assertThat(exam.getPaymentMethod()).isEqualTo(Invoice.PaymentMethod.CHUYEN_KHOAN);
        assertThat(invoice.getPaidAmount()).as("cộng đúng số còn phải thu một lần").isEqualByComparingTo("150000");
        assertThat(invoice.getStatus()).isEqualTo(Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
        verify(lines, times(1)).save(same(target));
        verify(invoices, times(1)).save(same(invoice));
    }

    @Test
    void payingEverythingLeftMarksTheInvoicePaidEvenWhenTheScalesDiffer() {
        line(7, "100000.00", "100000.00", InvoiceDetail.Status.DA_THANH_TOAN);
        line(S10, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        line(S40, "40000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("190000.00", "100000.00");

        service.payCash(invoice, locked, List.of(S10, S40), new BigDecimal("90000"));

        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("190000");
        assertThat(invoice.getStatus()).as("so sánh theo giá trị, không theo scale").isEqualTo(Invoice.PaymentStatus.DA_THANH_TOAN);
        verify(lines, times(2)).save(any());
    }

    @Test
    void aPartiallyPaidLineIsChargedOnlyTheRemainder() {
        InvoiceDetail partial = line(S10, "50000", "20000", InvoiceDetail.Status.THANH_TOAN_MOT_PHAN);
        totals("50000", "20000");

        assertRejectedUntouched(ErrorCode.PAY_AMOUNT_MISMATCH, List.of(S10), "50000");   // cả phí, không trừ phần đã thu

        service.payCash(invoice, locked, List.of(S10), new BigDecimal("30000"));
        assertThat(partial.getPaidAmount()).isEqualByComparingTo("50000");
        assertThat(partial.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("50000");
        assertThat(invoice.getStatus()).isEqualTo(Invoice.PaymentStatus.DA_THANH_TOAN);
    }

    @Test
    void aPackageLineIsPaidByThePackageIdWithoutTouchingALoneLineOfItsComponent() {
        InvoiceDetail pkg = line(P20, "120000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);   // gói P20 chứa S10
        InvoiceDetail lone = line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("170000", "0");

        service.payCash(invoice, locked, List.of(P20), new BigDecimal("120000"));

        assertThat(pkg.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);
        assertThat(lone.getStatus()).isEqualTo(InvoiceDetail.Status.CHUA_THANH_TOAN);
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("120000");
    }

    // ---------------- lỗi cũ: thu lặp / thu nhầm / tính sai tổng ----------------

    @Test
    void theClientAmountIsNeverAddedWhenItDiffersFromWhatTheLinesOwe() {
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("50000", "0");
        assertRejectedUntouched(ErrorCode.PAY_AMOUNT_MISMATCH, List.of(S10), "500000");
        assertRejectedUntouched(ErrorCode.PAY_AMOUNT_MISMATCH, List.of(S10), "1");
    }

    @Test
    void legacyDuplicateLinesOfTheSameServiceAreAmbiguousAndNothingIsPaid() {
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("100000", "0");
        assertRejectedUntouched(ErrorCode.PAY_AMBIGUOUS, List.of(S10), "50000");
        assertRejectedUntouched(ErrorCode.PAY_AMBIGUOUS, List.of(S10), "100000");
        assertRejectedUntouched(ErrorCode.PAY_AMBIGUOUS, List.of(S10, S10), "100000");   // caller gửi lặp id như dashboard
    }

    @Test
    void aDuplicateWithOnePaidCopyIsStillAmbiguousRatherThanPickingTheUnpaidOne() {
        line(S10, "50000", "50000", InvoiceDetail.Status.DA_THANH_TOAN);
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("100000", "50000");
        assertRejectedUntouched(ErrorCode.PAY_AMBIGUOUS, List.of(S10), "50000");
    }

    @Test
    void aSecondSubmitAfterSuccessIsAlreadyPaidAndAddsNothing() {
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("50000", "0");
        service.payCash(invoice, locked, List.of(S10), new BigDecimal("50000"));
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("50000");

        Snapshot after = snapshot();
        Throwable again = catchThrowable(() -> service.payCash(invoice, locked, List.of(S10), new BigDecimal("50000")));
        assertThat(((AppException) again).getErrorCode()).isEqualTo(ErrorCode.PAY_ALREADY_PAID);
        assertThat(snapshot()).as("gửi lặp không cộng thêm").isEqualTo(after);
        verify(invoices, times(1)).save(any());
    }

    @Test
    void aRequestMixingAPaidAndAnUnpaidLineIsRejectedWhole() {
        line(S10, "50000", "50000", InvoiceDetail.Status.DA_THANH_TOAN);
        line(S40, "40000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("90000", "50000");
        assertRejectedUntouched(ErrorCode.PAY_ALREADY_PAID, List.of(S10, S40), "40000");
    }

    @Test
    void aServiceWithoutALineOnTheLockedInvoiceIsStale() {
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("50000", "0");
        assertRejectedUntouched(ErrorCode.PAY_STALE, List.of(S40), "40000");          // vd. chỉ định vừa bị xóa
        assertRejectedUntouched(ErrorCode.PAY_STALE, List.of(S10, OTHER), "50000");
    }

    // ---------------- hóa đơn không đối soát được ----------------

    @Test
    void unreconciledInvoicesAreRejectedBeforeAnyWrite() {
        InvoiceDetail l = line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("90000", "0");                                                           // tổng ≠ Σ phí dòng
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");

        totals("50000", "10000");                                                       // đã thu cấp hóa đơn vượt: 10.000 + 50.000 > 50.000
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");

        totals("50000", "0");
        invoice.setPaidAmount(null);
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");

        totals("50000", "0");
        l.setPaidAmount(new BigDecimal("10000"));                                       // CHUA_THANH_TOAN nhưng đã thu > 0
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "40000");

        l.setPaidAmount(BigDecimal.ZERO);
        Invoice foreign = new Invoice();
        foreign.setId(INVOICE + 1);
        l.setInvoice(foreign);                                                          // dòng không thuộc hóa đơn đã khóa
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");

        Throwable none = catchThrowable(() -> service.payCash(null, List.of(), List.of(S10), BigDecimal.TEN));
        assertThat(((AppException) none).getErrorCode()).isEqualTo(ErrorCode.PAY_UNRECONCILED);
    }

    /**
     * F2-fix1: Σ đã thu các dòng ≠ đã thu cấp hóa đơn nhưng lần thu mới KHÔNG làm vượt tổng → vẫn phải từ chối. Mọi ca đều có
     * Σ phí = tổng hóa đơn, số thu đúng số còn phải thu và đã thu mới ≤ tổng; chỉ kiểm Σ đã thu (mới) bắt được.
     */
    @Test
    void lineAndInvoicePaidTotalsThatDisagreeAreUnreconciledEvenWhenTheNewPaymentFitsTheTotal() {
        line(7, "100000", "100000", InvoiceDetail.Status.DA_THANH_TOAN);
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        line(S40, "40000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);

        totals("190000", "0");            // hóa đơn thấp hơn Σ dòng (100.000): 0 + 50.000 ≤ 190.000
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");
        totals("190000", "60000");        // hóa đơn thấp hơn một phần: 60.000 + 50.000 ≤ 190.000
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");
        totals("190000", "130000");       // hóa đơn cao hơn Σ dòng: 130.000 + 50.000 ≤ 190.000
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");
        totals("190000", "100000.01");    // lệch 0,01 vẫn là lệch
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "50000");
    }

    @Test
    void aPartiallyPaidLineWithAMismatchedInvoicePaidIsRejectedAndEqualValuesInAnyScaleAreAccepted() {
        InvoiceDetail partial = line(S10, "50000.00", "20000.00", InvoiceDetail.Status.THANH_TOAN_MOT_PHAN);
        line(S40, "40000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("90000.00", "10000.00");   // dòng đã thu 20.000, hóa đơn 10.000
        assertRejectedUntouched(ErrorCode.PAY_UNRECONCILED, List.of(S10), "30000");

        totals("90000", "20000");         // cùng giá trị, khác scale → chấp nhận
        service.payCash(invoice, locked, List.of(S10), new BigDecimal("30000"));
        assertThat(partial.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("50000");
        assertThat(invoice.getStatus()).isEqualTo(Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
    }

    @Test
    void invalidRequestsAreRejectedBeforeAnyWrite() {
        line(S10, "50000", "0", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("50000", "0");
        assertRejectedUntouched(ErrorCode.PAY_INVALID, List.of(), "0");
        assertRejectedUntouched(ErrorCode.PAY_INVALID, null, "50000");
        assertRejectedUntouched(ErrorCode.PAY_INVALID, java.util.Arrays.asList(S10, null), "50000");
        assertRejectedUntouched(ErrorCode.PAY_INVALID, List.of(S10), null);
        assertRejectedUntouched(ErrorCode.PAY_INVALID, List.of(S10), "-1");
        assertRejectedUntouched(ErrorCode.PAY_INVALID, List.of(S10, S10), "100000");   // lặp id nhưng chỉ có một dòng
    }
}
