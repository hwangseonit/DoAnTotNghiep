package com.dcm.demo.service.impl;

import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.UserService;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * D8-R2-FE-fix2/fix3: bản in hóa đơn tương thích dữ liệu D8-R1 và khoản thu bổ sung (không DB/Spring context). Render thật template
 * {@code templates/pdfs/hoadon.html} bằng {@link SpringTemplateEngine} (SpEL như production), dữ liệu phiếu/hóa đơn giả.
 */
class ExportHtmlServiceImplTest {
    private final MedicalRecordService medicalRecordService = mock(MedicalRecordService.class);
    private final UserService userService = mock(UserService.class);
    private final ExportHtmlServiceImpl service = new ExportHtmlServiceImpl(engine(), medicalRecordService,
            mock(DepartmentService.class), mock(InvoiceService.class), userService);

    private static SpringTemplateEngine engine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        resolver.setCacheable(false);
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    private static User user(int id, String name) {
        User user = new User();
        user.setId(id);
        user.setName(name);
        return user;
    }

    private static InvoiceDetail line(String description, String fee, Invoice.PaymentMethod method) {
        InvoiceDetail detail = new InvoiceDetail();
        detail.setDescription(description);
        detail.setFee(new BigDecimal(fee));
        detail.setPaymentMethod(method);
        return detail;
    }

    /** Dòng đã thu đủ (như luồng thu bổ sung tiền mặt/QR): trạng thái đã thanh toán, số đã thu = phí, phương thức trên dòng. */
    private static InvoiceDetail paidLine(String description, String fee, Invoice.PaymentMethod method) {
        InvoiceDetail detail = line(description, fee, method);
        detail.setPaidAmount(new BigDecimal(fee));
        detail.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        return detail;
    }

    private static BigDecimal amount(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    /** Phiếu 901 + hóa đơn với tổng/đã thu (có thể NULL)/phương thức/người thu cho trước. */
    private Invoice stubRecord(String total, String paid, Invoice.PaymentMethod method, User cashier, InvoiceDetail... lines) {
        Patient patient = new Patient();
        patient.setId(3);
        patient.setFullName("Bệnh nhân Giả");
        patient.setCode("BN0003");
        patient.setGender(User.Gender.NAM);
        patient.setBirth(LocalDate.of(1990, 1, 2));
        Invoice invoice = new Invoice();
        invoice.setCode("HDL11");
        invoice.setTotalAmount(amount(total));
        invoice.setPaidAmount(amount(paid));
        invoice.setPaymentMethod(method);
        invoice.setCashier(cashier);
        for (InvoiceDetail detail : lines) {
            detail.setInvoice(invoice);
            invoice.getInvoiceDetails().add(detail);
        }
        MedicalRecord record = new MedicalRecord();
        record.setId(901);
        record.setPatient(patient);
        record.setInvoice(invoice);
        invoice.setMedicalRecord(record);
        when(medicalRecordService.findById(901)).thenReturn(record);
        return invoice;
    }

    @Test
    void zeroFeeReceptionInvoiceWithNullMethodRendersNoChargeWithoutCashOrCashier() {
        stubRecord("0", "0", null, null, line("Phí khám bệnh", "0", null));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains("Không cần thu");
        assertThat(html).doesNotContain("Hình thức thanh toán").doesNotContain("Tiền mặt");
        assertThat(html).doesNotContain("Người thu:");
        assertThat(html).contains("Người in:").contains("Lễ tân In");
    }

    @Test
    void cashierComesFromTheStoredInvoiceNotFromTheUserPrinting() {
        stubRecord("200000", "200000", Invoice.PaymentMethod.TIEN_MAT, user(5, "Thu Ngân A"),
                line("Phí khám bệnh", "200000", Invoice.PaymentMethod.TIEN_MAT));
        when(userService.getCurrentUser()).thenReturn(user(8, "Lễ Tân B"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains("Tiền mặt");
        assertThat(html).containsPattern("Người thu:</strong> <span>Thu Ngân A</span>");
        assertThat(html).containsPattern("Người in:</strong> <span>Lễ Tân B</span>");
        assertThat(html).doesNotContain("Không cần thu").doesNotContain("cần đối soát");
    }

    @Test
    void legacyInvoiceWithoutStoredCashierShowsNotRecordedInsteadOfThePrinter() {
        // luồng trực tiếp/E4 cũ: có phương thức, không lưu người thu
        stubRecord("150000", "150000", Invoice.PaymentMethod.TIEN_MAT, null,
                line("Khám chuyên khoa", "150000", Invoice.PaymentMethod.TIEN_MAT));
        when(userService.getCurrentUser()).thenReturn(user(8, "Lễ Tân B"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains("Tiền mặt");
        assertThat(html).containsPattern("Người thu:</strong> <span>Chưa ghi nhận</span>");
        assertThat(html).doesNotContain("Người thu:</strong> <span>Lễ Tân B</span>");
        assertThat(html).contains("Khám chuyên khoa");
    }

    @Test
    void zeroFeeReceptionFollowedByAnUnpaidAdditionalChargeIsNotCollectedRatherThanFree() {
        stubRecord("300000", "0", null, null,
                line("Phí khám bệnh", "0", null), line("Xét nghiệm máu", "300000", null));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains("Chưa thu").contains("Xét nghiệm máu");
        assertThat(html).doesNotContain("Không cần thu").doesNotContain("Hình thức thanh toán");
    }

    @Test
    void missingOrContradictoryPaymentDataIsFlaggedForReconciliationNotTreatedAsFree() {
        Invoice paidWithoutMethod = new Invoice();
        paidWithoutMethod.setTotalAmount(new BigDecimal("200000"));
        paidWithoutMethod.setPaidAmount(new BigDecimal("200000"));
        assertThat(ExportHtmlServiceImpl.paymentNote(paidWithoutMethod)).isEqualTo(ExportHtmlServiceImpl.NOTE_METHOD_MISSING);

        Invoice zeroTotalWithChargedLine = new Invoice();
        zeroTotalWithChargedLine.setTotalAmount(BigDecimal.ZERO);
        zeroTotalWithChargedLine.setPaidAmount(BigDecimal.ZERO);
        zeroTotalWithChargedLine.getInvoiceDetails().add(line("Phí khám bệnh", "100000", null));
        assertThat(ExportHtmlServiceImpl.paymentNote(zeroTotalWithChargedLine)).isEqualTo(ExportHtmlServiceImpl.NOTE_INCONSISTENT);

        Invoice overpaid = new Invoice();
        overpaid.setTotalAmount(new BigDecimal("100000"));
        overpaid.setPaidAmount(new BigDecimal("150000"));
        overpaid.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
        assertThat(ExportHtmlServiceImpl.paymentNote(overpaid)).isEqualTo(ExportHtmlServiceImpl.NOTE_INCONSISTENT);

        Invoice nullTotals = new Invoice();
        nullTotals.setTotalAmount(null);
        nullTotals.setPaidAmount(null);
        assertThat(ExportHtmlServiceImpl.paymentNote(nullTotals)).isEqualTo(ExportHtmlServiceImpl.NOTE_AMOUNTS_MISSING);
    }

    // --- D8-R2-FE-fix3: khoản bổ sung hợp lệ (phương thức trên dòng, invoice.method NULL) và số liệu NULL ---

    @Test
    void zeroFeeReceptionThenAdditionalChargePaidInCashOnTheLineIsNotFlaggedForReconciliation() {
        // S = 0 (R1: dòng phí khám 0đ, chưa thu, không phương thức) → chỉ định xét nghiệm → thu tiền mặt qua
        // updateMedicalRecordInvoiceForCash: dòng ghi TIEN_MAT + đã thu = phí; invoice.method/cashier giữ NULL
        Invoice invoice = stubRecord("300000", "300000", null, null,
                line("Phí khám bệnh", "0", null), paidLine("Xét nghiệm máu", "300000", Invoice.PaymentMethod.TIEN_MAT));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).doesNotContain("cần đối soát").doesNotContain("Không cần thu").doesNotContain("Chưa thu");
        assertThat(html).contains("Hình thức theo từng khoản đã thu:").contains("Xét nghiệm máu: Tiền mặt");
        assertThat(html).doesNotContain("Phí khám bệnh: ");
        assertThat(html).doesNotContain("Hình thức thanh toán:"); // không suy ra phương thức chung cho cả hóa đơn
        assertThat(html).containsPattern("Người thu:</strong> <span>Chưa ghi nhận</span>");
        assertThat(html).containsPattern("Người in:</strong> <span>Lễ tân In</span>");
        assertThat(html).doesNotContain("Còn lại:");
        // không ghi lại dữ liệu hóa đơn
        assertThat(invoice.getPaymentMethod()).isNull();
        assertThat(invoice.getCashier()).isNull();
    }

    @Test
    void additionalChargesPaidWithDifferentMethodsAreListedPerLineWithoutASingleMethod() {
        stubRecord("500000", "500000", null, null,
                line("Phí khám bệnh", "0", null),
                paidLine("Xét nghiệm máu", "300000", Invoice.PaymentMethod.TIEN_MAT),
                paidLine("Siêu âm", "200000", Invoice.PaymentMethod.CHUYEN_KHOAN));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains("Xét nghiệm máu: Tiền mặt").contains("Siêu âm: Chuyển khoản");
        assertThat(html).doesNotContain("Hình thức thanh toán:").doesNotContain("cần đối soát");
    }

    @Test
    void partiallyCollectedAdditionalChargesIgnorePresetMethodOnUnpaidLines() {
        // chỉ định xét nghiệm đặt sẵn TIEN_MAT trên dòng chưa thu (LabOrderServiceImpl): không được coi là đã thu
        InvoiceDetail unpaidPreset = line("Siêu âm", "200000", Invoice.PaymentMethod.TIEN_MAT);
        stubRecord("500000", "300000", null, null,
                line("Phí khám bệnh", "0", null),
                paidLine("Xét nghiệm máu", "300000", Invoice.PaymentMethod.TIEN_MAT),
                unpaidPreset);
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains("Xét nghiệm máu: Tiền mặt").doesNotContain("Siêu âm: Tiền mặt");
        assertThat(html).containsPattern("Còn lại:</span>\\s*<span>200,000 đ</span>");
        assertThat(html).doesNotContain("cần đối soát");

        Invoice nothingCollected = new Invoice();
        nothingCollected.setTotalAmount(new BigDecimal("200000"));
        nothingCollected.setPaidAmount(BigDecimal.ZERO);
        nothingCollected.getInvoiceDetails().add(line("Phí khám bệnh", "0", null));
        nothingCollected.getInvoiceDetails().add(line("Siêu âm", "200000", Invoice.PaymentMethod.TIEN_MAT));
        ExportHtmlServiceImpl.PaymentSummary summary = ExportHtmlServiceImpl.summarizePayment(nothingCollected);
        assertThat(summary.note()).isEqualTo(ExportHtmlServiceImpl.NOTE_NOT_COLLECTED);
        assertThat(summary.paidLineMethods()).isEmpty();
    }

    @Test
    void nullTotalIsRenderedAsMissingWithoutNpeAndWithoutTreatingItAsZero() {
        Invoice invoice = stubRecord(null, "0", null, null, line("Phí khám bệnh", "0", null));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains(ExportHtmlServiceImpl.NOTE_AMOUNTS_MISSING);
        assertThat(html).containsPattern("TỔNG THANH TOÁN:</span>\\s*<span>Chưa ghi nhận</span>");
        assertThat(html).containsPattern("Tổng cộng:</span>\\s*<span>Chưa ghi nhận</span>");
        assertThat(html).doesNotContain("Còn lại:").doesNotContain("Không cần thu");
        assertThat(invoice.getTotalAmount()).isNull();
    }

    @Test
    void nullPaidAmountIsRenderedAsMissingWithoutNpeEvenWithAnInvoiceMethod() {
        // trước fix3: subtract(NULL) ném NPE trước khi tới phân loại
        Invoice invoice = stubRecord("200000", null, Invoice.PaymentMethod.TIEN_MAT, null,
                line("Phí khám bệnh", "200000", Invoice.PaymentMethod.TIEN_MAT));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains(ExportHtmlServiceImpl.NOTE_AMOUNTS_MISSING);
        assertThat(html).containsPattern("Đã thanh toán:</span>\\s*<span>Chưa ghi nhận</span>");
        assertThat(html).containsPattern("TỔNG THANH TOÁN:</span>\\s*<span>200,000 đ</span>");
        assertThat(html).doesNotContain("Còn lại:");
        assertThat(invoice.getPaidAmount()).isNull();
    }

    @Test
    void lineLevelGapsAndContradictionsAreStillFlagged() {
        Invoice paidLineWithoutMethod = new Invoice();
        paidLineWithoutMethod.setTotalAmount(new BigDecimal("300000"));
        paidLineWithoutMethod.setPaidAmount(new BigDecimal("300000"));
        paidLineWithoutMethod.getInvoiceDetails().add(paidLine("Xét nghiệm máu", "300000", null));
        assertThat(ExportHtmlServiceImpl.paymentNote(paidLineWithoutMethod)).isEqualTo(ExportHtmlServiceImpl.NOTE_METHOD_MISSING);

        Invoice lineSumMismatch = new Invoice();
        lineSumMismatch.setTotalAmount(new BigDecimal("500000"));
        lineSumMismatch.setPaidAmount(new BigDecimal("500000"));
        lineSumMismatch.getInvoiceDetails().add(paidLine("Xét nghiệm máu", "300000", Invoice.PaymentMethod.TIEN_MAT));
        lineSumMismatch.getInvoiceDetails().add(line("Siêu âm", "200000", null));
        assertThat(ExportHtmlServiceImpl.paymentNote(lineSumMismatch)).isEqualTo(ExportHtmlServiceImpl.NOTE_INCONSISTENT);

        Invoice linePaidButInvoiceNot = new Invoice();
        linePaidButInvoiceNot.setTotalAmount(new BigDecimal("300000"));
        linePaidButInvoiceNot.setPaidAmount(BigDecimal.ZERO);
        linePaidButInvoiceNot.getInvoiceDetails().add(paidLine("Xét nghiệm máu", "300000", Invoice.PaymentMethod.TIEN_MAT));
        assertThat(ExportHtmlServiceImpl.paymentNote(linePaidButInvoiceNot)).isEqualTo(ExportHtmlServiceImpl.NOTE_INCONSISTENT);

        Invoice lineFeeMissing = new Invoice();
        lineFeeMissing.setTotalAmount(new BigDecimal("300000"));
        lineFeeMissing.setPaidAmount(new BigDecimal("300000"));
        InvoiceDetail noFee = paidLine("Xét nghiệm máu", "300000", Invoice.PaymentMethod.TIEN_MAT);
        noFee.setFee(null);
        lineFeeMissing.getInvoiceDetails().add(noFee);
        assertThat(ExportHtmlServiceImpl.paymentNote(lineFeeMissing)).isEqualTo(ExportHtmlServiceImpl.NOTE_LINE_DATA_MISSING);
    }

    // --- D8-R2-FE-fix4: thu vượt phí ở một dòng dù tổng các dòng đã thu khớp số đã thu của hóa đơn ---

    @Test
    void lineCollectedAboveItsFeeIsFlaggedEvenWhenTotalsMatch() {
        InvoiceDetail overCollected = line("Xét nghiệm máu", "50000", Invoice.PaymentMethod.TIEN_MAT);
        overCollected.setPaidAmount(new BigDecimal("100000"));
        overCollected.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        InvoiceDetail unpaid = line("Siêu âm", "150000", null);
        Invoice invoice = stubRecord("200000", "100000", null, null, overCollected, unpaid);
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains(ExportHtmlServiceImpl.NOTE_INCONSISTENT);
        assertThat(html).doesNotContain("Hình thức theo từng khoản đã thu:").doesNotContain("Xét nghiệm máu: Tiền mặt");
        // không sửa số liệu hay phương thức/người thu
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("200000");
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("100000");
        assertThat(overCollected.getFee()).isEqualByComparingTo("50000");
        assertThat(overCollected.getPaidAmount()).isEqualByComparingTo("100000");
        assertThat(invoice.getPaymentMethod()).isNull();
        assertThat(invoice.getCashier()).isNull();
    }

    @Test
    void renderedInvoiceFlagsPaidAmountNotBackedByPaidLines() {
        stubRecord("500000", "500000", null, null,
                paidLine("Xét nghiệm máu", "300000", Invoice.PaymentMethod.TIEN_MAT), line("Siêu âm", "200000", null));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains(ExportHtmlServiceImpl.NOTE_INCONSISTENT);
        assertThat(html).doesNotContain("Hình thức theo từng khoản đã thu:").doesNotContain("Tiền mặt");
    }

    @Test
    void renderedInvoiceShowsTheReconciliationNoteForPaidWithoutMethod() {
        stubRecord("200000", "200000", null, null, line("Phí khám bệnh", "200000", null));
        when(userService.getCurrentUser()).thenReturn(user(7, "Lễ tân In"));

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains(ExportHtmlServiceImpl.NOTE_METHOD_MISSING);
        assertThat(html).doesNotContain("Không cần thu").doesNotContain("Tiền mặt");
    }
}
