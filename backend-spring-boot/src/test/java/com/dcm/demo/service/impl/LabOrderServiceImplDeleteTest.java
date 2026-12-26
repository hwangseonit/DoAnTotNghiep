package com.dcm.demo.service.impl;

import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.InvoiceMapper;
import com.dcm.demo.mapper.LabOrderMapper;
import com.dcm.demo.mapper.LabResultMapper;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static com.dcm.demo.service.impl.ExamFeeFixtures.assertAppError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MW-LAB-DUPLICATE-1: xóa chỉ định chỉ khi đối soát được ĐÚNG MỘT chỉ định ↔ ĐÚNG MỘT dòng phí chưa thu; mơ hồ/đã thu → 409
 * không ghi gì. Service THẬT (LabOrderServiceImpl, InvoiceServiceImpl); repository là mock giữ dữ liệu giả; không DB.
 * Chỉ chứng minh logic offline — khóa/đọc hiện hành và tranh chấp với pay-cash (F2) không được kiểm ở đây.
 */
class LabOrderServiceImplDeleteTest {
    private final LabOrderRepository labs = mock(LabOrderRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceDetailRepository charges = mock(InvoiceDetailRepository.class);
    private final LabOrderServiceImpl service = new LabOrderServiceImpl(labs, mock(UserService.class),
            mock(HealthPlanService.class), mock(MedicalRecordService.class), mock(DoctorService.class),
            mock(LabOrderMapper.class), mock(LabResultMapper.class),
            new InvoiceServiceImpl(invoices, charges, mock(DoctorService.class),
                    mock(HealthPlanService.class), mock(InvoiceMapper.class), mockRedis()),
            mock(DepartmentService.class), mock(ParamMapper.class), mock(ImageLabRepository.class));

    @SuppressWarnings("unchecked")
    private static RedisTemplate<String, Object> mockRedis() {
        return mock(RedisTemplate.class);
    }

    private final MedicalRecord record = new MedicalRecord();
    private final Invoice invoice = new Invoice();
    private final List<LabOrder> stored = new ArrayList<>();

    {
        record.setId(101);
        record.setInvoice(invoice);
        invoice.setId(55);
        invoice.setMedicalRecord(record);
        when(labs.findByMedicalRecordId(101)).thenAnswer(inv -> new ArrayList<>(stored));
        when(labs.findById(anyInt())).thenAnswer(inv -> stored.stream().filter(l -> l.getId().equals(inv.getArgument(0))).findFirst());
    }

    private static HealthPlan plan(int id, HealthPlan.ServiceType type) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setName("Plan " + id);
        plan.setType(type);
        return plan;
    }

    private LabOrder lab(int id, HealthPlan plan, String price) {
        LabOrder lab = new LabOrder();
        lab.setId(id);
        lab.setMedicalRecord(record);
        lab.setHealthPlan(plan);
        lab.setStatus(LabOrder.TestStatus.CHO_THUC_HIEN);
        lab.setPrice(new BigDecimal(price));
        stored.add(lab);
        return lab;
    }

    private InvoiceDetail line(HealthPlan plan, String fee, String paid, InvoiceDetail.Status status) {
        InvoiceDetail detail = new InvoiceDetail();
        detail.setInvoice(invoice);
        detail.setHealthPlan(plan);
        detail.setFee(new BigDecimal(fee));
        detail.setPaidAmount(new BigDecimal(paid));
        detail.setStatus(status);
        invoice.getInvoiceDetails().add(detail);
        return detail;
    }

    private void totals(String total, String paid) {
        invoice.setTotalAmount(new BigDecimal(total));
        invoice.setPaidAmount(new BigDecimal(paid));
    }

    private record Snapshot(BigDecimal total, BigDecimal paid, Invoice.PaymentStatus status, List<InvoiceDetail> lines) {
    }

    private Snapshot snapshot() {
        return new Snapshot(invoice.getTotalAmount(), invoice.getPaidAmount(), invoice.getStatus(), new ArrayList<>(invoice.getInvoiceDetails()));
    }

    private LabOrder storedLab(int labId) {
        return stored.stream().filter(l -> l.getId() == labId).findFirst().orElseThrow();
    }

    /** Gọi service như LabWorkflow: truyền CHÍNH các bản ghi "vừa khóa" (ở đây: chỉ định đang lưu, hóa đơn, các dòng phí hiện có). */
    private void remove(int labId) {
        Invoice locked = record.getInvoice();
        service.delete(storedLab(labId), new ArrayList<>(stored), locked, locked == null ? List.of() : new ArrayList<>(locked.getInvoiceDetails()));
    }

    private void assertRejectedAndUntouched(int labId, ErrorCode expected) {
        Snapshot before = snapshot();
        assertAppError(() -> remove(labId), expected);
        assertThat(snapshot()).isEqualTo(before);
        verify(labs, never()).deleteById(anyInt());
        verify(charges, never()).delete(any());
        verify(invoices, never()).save(any());
    }

    // ---------------------------------------------------------------- xóa hợp lệ

    @Test
    void validDeleteRemovesTheOneLineAndSubtractsItsFeeAndKeepsThePaidAmount() {
        HealthPlan root = plan(30, HealthPlan.ServiceType.DICH_VU);
        HealthPlan other = plan(40, HealthPlan.ServiceType.XET_NGHIEM);
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        InvoiceDetail rootLine = line(root, "120000.00", "120000.00", InvoiceDetail.Status.DA_THANH_TOAN);
        InvoiceDetail otherLine = line(other, "30000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        InvoiceDetail targetLine = line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("200000.00", "120000.00");
        lab(901, other, "30000.00");
        lab(902, target, "50000.00");

        remove(902);

        verify(labs).deleteById(902);
        verify(charges, times(1)).delete(same(targetLine));               // đúng dòng đã đối soát, một lần
        verify(charges, never()).delete(same(rootLine));
        verify(charges, never()).delete(same(otherLine));
        verify(invoices, times(1)).save(invoice);                          // tổng cập nhật đúng một lần
        assertThat(invoice.getInvoiceDetails()).extracting(d -> d.getHealthPlan().getId()).containsExactly(30, 40);
        assertThat(invoice.getInvoiceDetails()).noneMatch(d -> d == targetLine);
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("150000");
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("120000");
        assertThat(rootLine.getPaidAmount()).isEqualByComparingTo("120000");
        assertThat(otherLine.getFee()).isEqualByComparingTo("30000");
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo(rootLine.getFee().add(otherLine.getFee()));
    }

    // ---------------------------------------------------------------- mơ hồ → 409, không ghi

    @Test
    void duplicateLabsAndDuplicateLinesOfTheSameServiceAreRejectedForEitherLab() {
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("100000.00", "0.00");
        lab(901, target, "50000.00");
        lab(902, target, "50000.00");

        assertRejectedAndUntouched(901, ErrorCode.LAB_UNRECONCILED);
        assertRejectedAndUntouched(902, ErrorCode.LAB_UNRECONCILED);
    }

    @Test
    void twoLabsOneLineOrOneLabTwoLinesOrNoLineAreAllRejected() {
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("50000.00", "0.00");
        lab(901, target, "50000.00");
        lab(902, target, "50000.00");
        assertRejectedAndUntouched(902, ErrorCode.LAB_UNRECONCILED);          // hai chỉ định, một dòng

        stored.remove(1);
        line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("100000.00", "0.00");
        assertRejectedAndUntouched(901, ErrorCode.LAB_UNRECONCILED);          // một chỉ định, hai dòng

        invoice.getInvoiceDetails().clear();
        totals("0.00", "0.00");
        assertRejectedAndUntouched(901, ErrorCode.LAB_UNRECONCILED);          // không còn dòng phí

        record.setInvoice(null);
        assertAppError(() -> remove(901), ErrorCode.LAB_UNRECONCILED); // không có hóa đơn
        verify(labs, never()).deleteById(anyInt());
    }

    @Test
    void paidOrPartiallyPaidLineIsRejectedAsPaidNotAsServerError() {
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        InvoiceDetail line = line(target, "50000.00", "50000.00", InvoiceDetail.Status.DA_THANH_TOAN);
        totals("50000.00", "50000.00");
        lab(902, target, "50000.00");
        assertRejectedAndUntouched(902, ErrorCode.LAB_PAID);

        line.setStatus(InvoiceDetail.Status.THANH_TOAN_MOT_PHAN);
        line.setPaidAmount(new BigDecimal("20000.00"));
        totals("50000.00", "20000.00");
        assertRejectedAndUntouched(902, ErrorCode.LAB_PAID);

        line.setStatus(InvoiceDetail.Status.CHUA_THANH_TOAN);                  // trạng thái chưa thu nhưng đã có số tiền thu
        assertRejectedAndUntouched(902, ErrorCode.LAB_PAID);
    }

    @Test
    void moneyThatCannotBeReconciledIsRejected() {
        HealthPlan other = plan(40, HealthPlan.ServiceType.XET_NGHIEM);
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        InvoiceDetail line = line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        line(other, "30000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("80000.00", "0.00");
        LabOrder lab = lab(902, target, "50000.00");
        lab(901, other, "30000.00");

        lab.setPrice(new BigDecimal("60000.00"));                              // giá chỉ định ≠ phí dòng
        assertRejectedAndUntouched(902, ErrorCode.LAB_UNRECONCILED);
        lab.setPrice(new BigDecimal("50000.00"));

        totals("90000.00", "0.00");                                            // tổng hóa đơn ≠ tổng các dòng
        assertRejectedAndUntouched(902, ErrorCode.LAB_UNRECONCILED);

        totals("80000.00", "40000.00");                                        // sau khi trừ phí, tổng nhỏ hơn số đã thu
        assertRejectedAndUntouched(902, ErrorCode.LAB_UNRECONCILED);

        totals("80000.00", "0.00");
        line.setStatus(null);                                                  // trạng thái dòng không xác định
        assertRejectedAndUntouched(902, ErrorCode.LAB_UNRECONCILED);
        line.setStatus(InvoiceDetail.Status.CHUA_THANH_TOAN);

        line.setFee(null);                                                     // thiếu phí dòng
        assertRejectedAndUntouched(902, ErrorCode.LAB_UNRECONCILED);
    }

    // ---------------------------------------------------------------- gói

    @Test
    void componentOfAnyPackageLineOnTheInvoiceIsRejectedNotOnlyTheLastPackage() {
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        HealthPlan firstPackage = plan(30, HealthPlan.ServiceType.DICH_VU);
        HealthPlan secondPackage = plan(31, HealthPlan.ServiceType.DICH_VU);
        firstPackage.setHealthPlanDetails(List.of(new healthPlanDetail(null, firstPackage, target)));
        secondPackage.setHealthPlanDetails(List.of());
        line(firstPackage, "100000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        line(secondPackage, "20000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);   // gói cuối cùng không chứa dịch vụ
        line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("170000.00", "0.00");
        lab(902, target, "50000.00");

        assertRejectedAndUntouched(902, ErrorCode.LAB_PACKAGE_ITEM);
    }

    // ---------------------------------------------------------------- fix1: dữ liệu đã khóa là căn cứ duy nhất

    private InvoiceDetail detached(HealthPlan plan, String fee, String paid, InvoiceDetail.Status status) {
        InvoiceDetail detail = new InvoiceDetail();
        detail.setInvoice(invoice);
        detail.setHealthPlan(plan);
        detail.setFee(new BigDecimal(fee));
        detail.setPaidAmount(new BigDecimal(paid));
        detail.setStatus(status);
        return detail;
    }

    @Test
    void decisionsUseTheLockedRecordsNotThePlainQueryOrTheInvoiceCollection() {
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);   // collection (snapshot cũ): một dòng chưa thu
        totals("50000.00", "0.00");
        LabOrder lab = lab(902, target, "50000.00");                              // truy vấn thường chỉ thấy chỉ định này
        LabOrder committedTwin = new LabOrder();                                  // chỉ bản đọc khóa thấy chỉ định thứ hai
        committedTwin.setId(903);
        committedTwin.setMedicalRecord(record);
        committedTwin.setHealthPlan(target);
        committedTwin.setPrice(new BigDecimal("50000.00"));
        List<InvoiceDetail> collectionLines = new ArrayList<>(invoice.getInvoiceDetails());

        assertAppError(() -> service.delete(lab, List.of(lab, committedTwin), invoice, collectionLines), ErrorCode.LAB_UNRECONCILED);

        InvoiceDetail paidInLockedRead = detached(target, "50000.00", "50000.00", InvoiceDetail.Status.DA_THANH_TOAN);
        assertAppError(() -> service.delete(lab, List.of(lab), invoice, List.of(paidInLockedRead)), ErrorCode.LAB_PAID);

        InvoiceDetail committedExtra = detached(plan(42, HealthPlan.ServiceType.XET_NGHIEM), "30000.00", "0.00",
                InvoiceDetail.Status.CHUA_THANH_TOAN);                             // dòng commit sau snapshot: tổng dòng ≠ tổng hóa đơn
        assertAppError(() -> service.delete(lab, List.of(lab), invoice,
                List.of(collectionLines.get(0), committedExtra)), ErrorCode.LAB_UNRECONCILED);

        verify(labs, never()).findByMedicalRecordId(anyInt());                    // service không tự đọc lại bằng truy vấn thường
        verify(labs, never()).deleteById(anyInt());
        verify(charges, never()).delete(any());
        verify(invoices, never()).save(any());
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("50000");
    }

    @Test
    void deletesTheLockedLineEvenWhenTheInvoiceCollectionIsStaleAndDoesNotContainIt() {
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        InvoiceDetail lockedLine = detached(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("50000.00", "0.00");                                               // collection rỗng (cũ), dòng chỉ có trong bản đọc khóa
        LabOrder lab = lab(902, target, "50000.00");

        service.delete(lab, List.of(lab), invoice, List.of(lockedLine));

        verify(charges, times(1)).delete(same(lockedLine));
        verify(labs).deleteById(902);
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("0");
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("0");
    }

    @Test
    void aSecondDeleteOfTheSameServiceIsRejectedOnceTheFirstLineIsGone() {
        HealthPlan target = plan(41, HealthPlan.ServiceType.XET_NGHIEM);
        line(target, "50000.00", "0.00", InvoiceDetail.Status.CHUA_THANH_TOAN);
        totals("50000.00", "0.00");
        LabOrder lab = lab(902, target, "50000.00");
        remove(902);
        verify(charges, times(1)).delete(any());
        // dữ liệu khóa sau đó: không còn dòng phí của dịch vụ → từ chối, tổng không giảm lần hai
        assertAppError(() -> service.delete(lab, List.of(lab), invoice, List.of()), ErrorCode.LAB_UNRECONCILED);
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("0");
        verify(charges, times(1)).delete(any());
    }
}
