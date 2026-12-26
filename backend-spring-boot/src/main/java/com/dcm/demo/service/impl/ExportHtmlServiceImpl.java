package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.HtmlExportDto;
import com.dcm.demo.model.*;
import com.dcm.demo.service.interfaces.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExportHtmlServiceImpl implements ExportHtmlService {
    /** Tên hiển thị ở đầu bản in (vị trí hẹp nên dùng dạng ngắn của "Hệ thống quản lý phòng khám đa khoa thông minh"). Địa chỉ/điện thoại/email/MST chưa có dữ liệu thật nên không truyền, mẫu tự ẩn dòng. */
    static final String CLINIC_NAME = "PHÒNG KHÁM ĐA KHOA THÔNG MINH";

    private final TemplateEngine templateEngine;
    private final MedicalRecordService medicalRecordService;
    private final DepartmentService departmentService;
    private final InvoiceService invoiceService;
    private final UserService userService;
    /** Chỉ dùng khi dịch vụ trên phiếu không có phòng (gói dùng chung phòng); không bắt buộc để các test dựng bằng constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.pkg.PackageStore packageStore;

    @Override
    public String exportMedicalRecordHtml(Integer id) {
        MedicalRecord medicalRecord = medicalRecordService.findById(id);
        Patient patient = medicalRecord.getPatient();
        Doctor doctor = medicalRecord.getDoctor();

        Map<String, Object> params = new LinkedHashMap<>();

        params.put("clinicName", CLINIC_NAME);
        params.put("patientName", patient.getFullName());
        params.put("patientGender", patient.getGender() != null ? patient.getGender().toString() : "");
        params.put("patientAddress", patient.getAddress());
        params.put("patientPhone", patient.getPhone());
        params.put("patientBirthDate", patient.getBirth());
        params.put("insuranceNumber", "1023888519");

        params.put("appointmentDate", medicalRecord.getDate().toLocalDate());
        params.put("appointmentTime", medicalRecord.getDate().toLocalTime());

        Locale locale = new Locale("vi", "VN");
        NumberFormat currencyVN = NumberFormat.getCurrencyInstance(locale);
        String formattedFee;// ví dụ examFee = 150000 → "150.000 ₫"

        if (doctor != null) {
            params.put("doctorName", doctor.getFullName());
            params.put("roomName", departmentService.getRoomFromDepartment(doctor.getDepartment()));
            params.put("departmentName", doctor.getDepartment().getName());
            formattedFee = currencyVN.format(medicalRecord.getFee());
        } else {

            HealthPlan healthPlan = medicalRecord.getHealthPlan();
            Room room = healthPlan.getRoom();
            String departmentName;
            String roomText;
            if (room != null) {
                Department department = room.getDepartment();
                departmentName = department == null ? "" : department.getName();
                roomText = room.getRoomName() + " - " + room.getRoomNumber();
            } else {
                // gói không có phòng cấp gói: in phòng và khoa của bước Khám (không để lỗi NPE, không bịa phòng)
                com.dcm.demo.service.pkg.PackageStore.ExamRoomInfo exam = examRoomOf(healthPlan);
                departmentName = exam == null || exam.departmentName() == null ? "" : exam.departmentName();
                roomText = exam == null ? "" : exam.roomName() + " - " + exam.roomNumber();
            }

            params.put("service", "Dịch vụ khám");
            params.put("doctorName", healthPlan.getName());
            params.put("departmentName", departmentName);
            params.put("roomName", roomText);
            formattedFee = currencyVN.format(healthPlan.getPrice());
        }

        params.put("examFee", formattedFee);
        Context ctx = new Context();
        ctx.setVariables(params);

        return templateEngine.process("pdfs/phieukham.html", ctx);
    }

    private com.dcm.demo.service.pkg.PackageStore.ExamRoomInfo examRoomOf(HealthPlan healthPlan) {
        if (packageStore == null || healthPlan == null) {
            return null;
        }
        try {
            return packageStore.examRoomOfPackage(healthPlan.getId()).orElse(null);
        } catch (org.springframework.dao.DataAccessException e) {
            log.warn("Không đọc được phòng bước Khám của dịch vụ {}: {}", healthPlan.getId(), e.getClass().getSimpleName());
            return null; // schema chưa có bảng gói: in phiếu không có phòng thay vì lỗi
        }
    }

    @Override
    public String exportInvoiceHtml(Integer medicalRecordId) {
        MedicalRecord medicalRecord = medicalRecordService.findById(medicalRecordId);
        Invoice invoice = medicalRecord.getInvoice();
        Patient patient = medicalRecord.getPatient();
        Doctor doctor = medicalRecord.getDoctor();

        Map<String, Object> params = new LinkedHashMap<>();

        params.put("clinicName", CLINIC_NAME);
        params.put("patientName", patient.getFullName());
        params.put("patientGender", patient.getGender() != null ? patient.getGender().toString() : "");
        params.put("patientAddress", patient.getAddress());
        params.put("patientPhone", patient.getPhone());
        params.put("patientCode", patient.getCode());
        params.put("patientBirthDate", patient.getBirth());
        params.put("insuranceNumber", "1023888519");

        List<HtmlExportDto> htmlExportDTOs = new ArrayList<>();
        invoice.getInvoiceDetails().forEach(invoiceDetail -> {
            HtmlExportDto htmlExportDto = new HtmlExportDto();
            htmlExportDto.setName(invoiceDetail.getDescription());
            htmlExportDto.setUnit("1");
            htmlExportDto.setQuantity(1);
            htmlExportDto.setPrice(invoiceDetail.getFee());
            htmlExportDto.setTotal(invoiceDetail.getFee());
            htmlExportDTOs.add(htmlExportDto);
        });
        params.put("medicalServices", htmlExportDTOs);
        params.put("subtotal", invoice.getTotalAmount());
        params.put("totalAmount", invoice.getTotalAmount());
        params.put("medicalServicesTotal", invoice.getTotalAmount());

        params.put("paidAmount", invoice.getPaidAmount());
        // D8-R2-FE-fix3: thiếu tổng/đã thu thì không tính số còn lại (không coi NULL là 0); template hiển thị "Chưa ghi nhận"
        params.put("remainingAmount", invoice.getTotalAmount() == null || invoice.getPaidAmount() == null
                ? null : invoice.getTotalAmount().subtract(invoice.getPaidAmount()));

        params.put("insuranceRate", 0);
        params.put("insuranceAmount", BigDecimal.ZERO);

        params.put("discountPercent", 0);
        params.put("discount", BigDecimal.ZERO);
        // D8-R2-FE-fix2: hóa đơn tiếp nhận S = 0 (D8-R1) có phương thức NULL hợp lệ; không gọi toString trên NULL,
        // không tự gán tiền mặt. Ghi chú thanh toán phân biệt "không cần thu" với dữ liệu thiếu/mâu thuẫn.
        // fix3: phương thức toàn hóa đơn NULL nhưng các khoản đã thu ghi phương thức trên từng dòng (thu bổ sung) là hợp lệ;
        // hiển thị phương thức theo từng khoản, không suy ra một phương thức chung.
        PaymentSummary payment = summarizePayment(invoice);
        params.put("paymentMethod", invoice.getPaymentMethod() == null ? null : invoice.getPaymentMethod().name());
        params.put("paymentNote", payment.note());
        params.put("paidLineMethods", payment.paidLineMethods());
        // Người thu lấy từ hóa đơn đã lưu; người đang in hiển thị ở nhãn riêng, không thay người thu
        User cashier = invoice.getCashier();
        params.put("cashierName", cashier == null ? null : cashier.getName());
        User printer = userService.getCurrentUser();
        params.put("printedByName", printer == null ? null : printer.getName());
        Context ctx = new Context();
        ctx.setVariables(params);

        return templateEngine.process("pdfs/hoadon.html", ctx);
    }

    static final String NOTE_NO_CHARGE = "Không cần thu";
    static final String NOTE_NOT_COLLECTED = "Chưa thu";
    static final String NOTE_AMOUNTS_MISSING = "Thiếu số liệu tổng tiền hoặc số đã thu của hóa đơn: cần đối soát";
    static final String NOTE_LINE_DATA_MISSING = "Thiếu số liệu phí hoặc số đã thu của khoản trong hóa đơn: cần đối soát";
    static final String NOTE_METHOD_MISSING = "Đã ghi nhận số tiền thu nhưng thiếu hình thức thanh toán: cần đối soát";
    static final String NOTE_INCONSISTENT = "Dữ liệu thanh toán của hóa đơn mâu thuẫn: cần đối soát";

    /** Kết quả phân loại cho bản in: ghi chú (null = không ghi chú) và phương thức theo từng khoản đã thu (có thể rỗng). */
    record PaymentSummary(String note, List<String> paidLineMethods) {
    }

    static String paymentNote(Invoice invoice) {
        return summarizePayment(invoice).note();
    }

    /**
     * Phân loại thanh toán của hóa đơn cho bản in, không ghi lại dữ liệu.
     * <ul>
     *   <li>tổng hoặc đã thu NULL → thiếu số liệu (không coi là 0, không tính số còn lại);</li>
     *   <li>tổng/đã thu âm, hoặc đã thu &gt; tổng → mâu thuẫn;</li>
     *   <li>có hình thức thanh toán toàn hóa đơn → không ghi chú (luồng trực tiếp/E4 giữ nguyên);</li>
     *   <li>không có hình thức toàn hóa đơn (vd. tiếp nhận S = 0): dựa trên các dòng. Khoản đã thu = dòng có số đã thu
     *       &gt; 0; phương thức đặt sẵn trên dòng chưa thu (vd. chỉ định xét nghiệm) không được coi là đã thu.
     *     <ul>
     *       <li>dòng thiếu phí/đã thu → thiếu số liệu của khoản; giá trị âm hoặc đã thu &gt; phí của dòng → mâu thuẫn;</li>
     *       <li>đã thu = 0: có dòng ghi đã thu → mâu thuẫn; tổng = 0 và mọi dòng phí = 0 → không cần thu;
     *           tổng = 0 mà có dòng phí khác 0 → mâu thuẫn; tổng &gt; 0 → chưa thu;</li>
     *       <li>đã thu &gt; 0: không có dòng nào ghi đã thu → thiếu hình thức; tổng các dòng đã thu khác số đã thu của
     *           hóa đơn → mâu thuẫn; có khoản đã thu thiếu phương thức → thiếu hình thức; còn lại hợp lệ, hiển thị
     *           phương thức theo từng khoản (không suy ra một phương thức chung).</li>
     *     </ul>
     *   </li>
     * </ul>
     */
    static PaymentSummary summarizePayment(Invoice invoice) {
        BigDecimal total = invoice.getTotalAmount();
        BigDecimal paid = invoice.getPaidAmount();
        if (total == null || paid == null) {
            return note(NOTE_AMOUNTS_MISSING);
        }
        if (total.signum() < 0 || paid.signum() < 0 || paid.compareTo(total) > 0) {
            return note(NOTE_INCONSISTENT);
        }
        if (invoice.getPaymentMethod() != null) {
            return note(null);
        }

        List<InvoiceDetail> details = invoice.getInvoiceDetails() == null ? List.of() : invoice.getInvoiceDetails();
        BigDecimal paidLinesTotal = BigDecimal.ZERO;
        boolean anyFeeNonZero = false;
        boolean paidLineWithoutMethod = false;
        List<String> paidLineMethods = new ArrayList<>();
        for (InvoiceDetail detail : details) {
            if (detail == null || detail.getFee() == null || detail.getPaidAmount() == null) {
                return note(NOTE_LINE_DATA_MISSING);
            }
            // fix4: một dòng thu vượt phí của chính nó là mâu thuẫn, kể cả khi tổng các dòng đã thu khớp hóa đơn
            if (detail.getFee().signum() < 0 || detail.getPaidAmount().signum() < 0
                    || detail.getPaidAmount().compareTo(detail.getFee()) > 0) {
                return note(NOTE_INCONSISTENT);
            }
            anyFeeNonZero |= detail.getFee().signum() != 0;
            if (detail.getPaidAmount().signum() > 0) {
                paidLinesTotal = paidLinesTotal.add(detail.getPaidAmount());
                if (detail.getPaymentMethod() == null) {
                    paidLineWithoutMethod = true;
                } else {
                    String name = detail.getDescription() == null ? "Khoản thu" : detail.getDescription();
                    paidLineMethods.add(name + ": " + methodLabel(detail.getPaymentMethod()));
                }
            }
        }

        if (paid.signum() == 0) {
            if (paidLinesTotal.signum() > 0) {
                return note(NOTE_INCONSISTENT);
            }
            if (total.signum() == 0) {
                return note(anyFeeNonZero ? NOTE_INCONSISTENT : NOTE_NO_CHARGE);
            }
            return note(NOTE_NOT_COLLECTED);
        }
        if (paidLinesTotal.signum() == 0) {
            return note(NOTE_METHOD_MISSING);
        }
        if (paidLinesTotal.compareTo(paid) != 0) {
            return note(NOTE_INCONSISTENT);
        }
        if (paidLineWithoutMethod) {
            return note(NOTE_METHOD_MISSING);
        }
        return new PaymentSummary(null, List.copyOf(paidLineMethods));
    }

    private static PaymentSummary note(String note) {
        return new PaymentSummary(note, List.of());
    }

    private static String methodLabel(Invoice.PaymentMethod method) {
        return switch (method) {
            case TIEN_MAT -> "Tiền mặt";
            case CHUYEN_KHOAN -> "Chuyển khoản";
        };
    }


}
