package com.dcm.demo.service.impl;

import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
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
import org.springframework.core.io.ClassPathResource;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * BRAND-RENAME: nhận diện của hệ thống là "Hệ thống quản lý phòng khám đa khoa thông minh". Bản in phiếu khám/hóa đơn hiện tên
 * ngắn "PHÒNG KHÁM ĐA KHOA THÔNG MINH" ở đầu trang; không còn tên/địa chỉ/số của cơ sở khác ("Phố Nối", "Hưng Yên",
 * "0123 456 789"…) và các dòng chưa có dữ liệu thật (địa chỉ, điện thoại, email, mã số thuế) tự ẩn thay vì in chỗ trống.
 * Render thật template bằng {@link SpringTemplateEngine}; không DB/Spring context.
 */
class ExportHtmlBrandingTest {
    private static final Pattern OLD_BRAND = Pattern.compile("(?iu)(?<!\\p{L})th[aáàảãạ]i[\\s_-]?h[aàáảãạ](?!\\p{L})|thaiha");
    private static final String FULL = "Hệ thống quản lý phòng khám đa khoa thông minh";
    private static final String HEADER = "PHÒNG KHÁM ĐA KHOA THÔNG MINH";
    private static final String[] OTHER_FACILITY = {"PHỐ NỐI", "Phố Nối", "Hưng Yên", "123 Đường ABC", "0123 456 789", "pk@phonoi.vn", "0123456789"};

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

    private static String resource(String path) throws IOException {
        return new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private MedicalRecord record(Doctor doctor) {
        Patient patient = new Patient();
        patient.setId(3);
        patient.setFullName("Bệnh nhân Mẫu");
        patient.setCode("BN0003");
        patient.setGender(User.Gender.NAM);
        patient.setBirth(LocalDate.of(1990, 1, 2));
        InvoiceDetail line = new InvoiceDetail();
        line.setDescription("Phí khám bệnh");
        line.setFee(new BigDecimal("100000"));
        line.setPaidAmount(new BigDecimal("100000"));
        line.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
        Invoice invoice = new Invoice();
        invoice.setCode("HDL11");
        invoice.setTotalAmount(new BigDecimal("100000"));
        invoice.setPaidAmount(new BigDecimal("100000"));
        invoice.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
        line.setInvoice(invoice);
        invoice.getInvoiceDetails().add(line);
        MedicalRecord record = new MedicalRecord();
        record.setId(901);
        record.setPatient(patient);
        record.setDoctor(doctor);
        record.setFee(new BigDecimal("100000"));
        record.setDate(LocalDateTime.of(2026, 11, 9, 8, 30));
        record.setInvoice(invoice);
        invoice.setMedicalRecord(record);
        when(medicalRecordService.findById(901)).thenReturn(record);
        return record;
    }

    private static Doctor doctor() {
        Department department = new Department();
        department.setId(1);
        department.setName("Khoa Khám bệnh");
        Doctor doctor = new Doctor();
        doctor.setFullName("BS Mẫu");
        doctor.setDepartment(department);
        return doctor;
    }

    @Test
    void medicalRecordPrintShowsSystemNameAndHidesLinesWithoutRealData() {
        record(doctor());

        String html = service.exportMedicalRecordHtml(901);

        assertThat(html).contains(HEADER);
        assertThat(html).doesNotContainPattern(OLD_BRAND.pattern());
        for (String other : OTHER_FACILITY) {
            assertThat(html).doesNotContain(other);
        }
        // chưa có địa chỉ/điện thoại thật của cơ sở: dòng đầu trang tự ẩn (nhãn "Địa chỉ:" của bệnh nhân vẫn còn)
        assertThat(html).doesNotContain("Địa chỉ: <span></span>").doesNotContain("Điện thoại: <span></span>");
        assertThat(html).contains("BS Mẫu").contains("Khoa Khám bệnh");
    }

    @Test
    void invoicePrintShowsSystemNameAndHidesEmailTaxAndContactLines() {
        record(doctor());
        when(userService.getCurrentUser()).thenReturn(null);

        String html = service.exportInvoiceHtml(901);

        assertThat(html).contains(HEADER);
        assertThat(html).doesNotContainPattern(OLD_BRAND.pattern());
        for (String other : OTHER_FACILITY) {
            assertThat(html).doesNotContain(other);
        }
        assertThat(html).doesNotContain("Mã số thuế").doesNotContain("Email:");
        assertThat(html).doesNotContain("Điện thoại: <span></span>");
        assertThat(html).contains("Phí khám bệnh");
    }

    @Test
    void headerNameIsTheShortFormOfTheSystemName() {
        assertThat(ExportHtmlServiceImpl.CLINIC_NAME).isEqualTo(HEADER);
        assertThat(FULL.toUpperCase(java.util.Locale.forLanguageTag("vi"))).endsWith("PHÒNG KHÁM ĐA KHOA THÔNG MINH");
    }

    @Test
    void emailAndReportTemplatesUseTheSystemNameWithoutOldOrPlaceholderIdentity() throws IOException {
        String welcome = resource("templates/welcome.html");
        assertThat(welcome).contains("<title>Chào mừng đến với " + FULL + "</title>");
        assertThat(welcome).contains("🏥 Phòng khám đa khoa thông minh").contains("© 2025 " + FULL + ".");
        assertThat(welcome).doesNotContain("Phòng Khám Y Tế").doesNotContain("Phòng khám của chúng tôi");
        assertThat(welcome).doesNotContainPattern(OLD_BRAND.pattern());

        String report = resource("templates/reports/report.html");
        assertThat(report).contains("© 2025 " + FULL);
        assertThat(report).doesNotContain("[Địa chỉ phòng khám]").doesNotContain("[Số điện thoại]");
        assertThat(report).doesNotContainPattern(OLD_BRAND.pattern());

        for (String name : new String[]{"templates/appointment.html", "templates/job.html", "templates/newsletter.html",
                "templates/pdfs/phieukham.html", "templates/pdfs/hoadon.html"}) {
            String content = resource(name);
            assertThat(content).as(name).doesNotContainPattern(OLD_BRAND.pattern());
            for (String other : OTHER_FACILITY) {
                assertThat(content).as(name + " / " + other).doesNotContain(other);
            }
        }
    }
}
