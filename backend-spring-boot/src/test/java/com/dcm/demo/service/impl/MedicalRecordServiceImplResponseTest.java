package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.InvoiceDetailResponse;
import com.dcm.demo.dto.response.MedicalResponse;
import com.dcm.demo.dto.response.PatientResponse;
import com.dcm.demo.mapper.MedicalMapperImpl;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import com.dcm.demo.service.interfaces.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real service projection, generated mapper and ConvertUtil; mocks only supply stored objects. No persistence. */
class MedicalRecordServiceImplResponseTest {
    private final MedicalRecordRepository records = mock(MedicalRecordRepository.class);
    private final LabOrderRepository labs = mock(LabOrderRepository.class);
    private final PatientService patients = mock(PatientService.class);
    private final UserService users = mock(UserService.class);
    private final RelationshipRepository relationships = mock(RelationshipRepository.class);
    private final MedicalRecordServiceImpl service = new MedicalRecordServiceImpl(records,
            mock(DoctorService.class), patients, users, relationships, mock(HealthPlanService.class),
            new MedicalMapperImpl(), mock(SimpMessagingTemplate.class), mock(InvoiceService.class),
            mock(InvoiceDetailRepository.class), labs, mock(AppointmentRepository.class));

    @Test
    void sharedMapperDoesNotReadLabsAndSummaryJsonContainsNullLabOrders() {
        MedicalRecord entity = spy(new MedicalRecord());
        LabOrder lab = new LabOrder();
        lab.setId(99);
        doReturn(List.of(lab)).when(entity).getLabOrders();

        MedicalResponse summary = new MedicalMapperImpl().toResponse(entity);

        verify(entity, never()).getLabOrders();
        assertThat(summary.getLabOrders()).isNull();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(summary);
        assertThat(json.has("labOrders")).isTrue();
        assertThat(json.get("labOrders").isNull()).isTrue();
    }

    /** Chỉ định đang lưu của phiếu 101 (MW-LAB-DUPLICATE-1: đọc phiếu nạp toàn bộ chỉ định rồi nhóm theo dịch vụ). */
    private final List<LabOrder> stored = new ArrayList<>();

    {
        when(labs.findByMedicalRecordId(101)).thenAnswer(inv -> new ArrayList<>(stored));
    }

    private static HealthPlan plan(int id, String name, HealthPlan.ServiceType type) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setName(name);
        plan.setType(type);
        return plan;
    }

    private MedicalRecord record(HealthPlan root) {
        Patient patient = new Patient();
        patient.setId(7);
        patient.setFullName("Fixture patient");
        Doctor doctor = new Doctor();
        doctor.setId(8);
        doctor.setFullName("Fixture doctor");
        MedicalRecord record = new MedicalRecord();
        record.setId(101);
        record.setCode("TEST-MR-101");
        record.setPatient(patient);
        record.setDoctor(doctor);
        record.setHealthPlan(root);
        record.setDate(LocalDateTime.of(2026, 10, 31, 2, 0));
        record.setStatus(MedicalRecord.RecordStatus.CHO_XET_NGHIEM);
        record.setSymptoms("Saved symptoms");
        record.setTotal(new BigDecimal("200000"));
        when(records.findById(101)).thenReturn(Optional.of(record));
        return record;
    }

    private InvoiceDetail charge(MedicalRecord record, HealthPlan plan, int id, int fee, int paid) {
        InvoiceDetail detail = new InvoiceDetail();
        detail.setId(id);
        detail.setHealthPlan(plan);
        detail.setFee(BigDecimal.valueOf(fee));
        detail.setPaidAmount(BigDecimal.valueOf(paid));
        detail.setStatus(paid == fee ? InvoiceDetail.Status.DA_THANH_TOAN : InvoiceDetail.Status.CHUA_THANH_TOAN);
        detail.setDescription("Charge " + id);
        if (plan.getType() != HealthPlan.ServiceType.DICH_VU) {
            LabOrder lab = new LabOrder();
            lab.setId(id + 100);
            lab.setCode("LAB-" + id);
            lab.setMedicalRecord(record);
            lab.setHealthPlan(plan);
            lab.setStatus(HealthPlan.EXAM_FEE_CODE.equals(plan.getCode())
                    ? LabOrder.TestStatus.HOAN_THANH : LabOrder.TestStatus.DANG_THUC_HIEN);
            stored.add(lab);
        }
        return detail;
    }

    private void invoice(MedicalRecord record, int total, int paid, List<InvoiceDetail> lines) {
        Invoice invoice = new Invoice();
        invoice.setId(55);
        invoice.setMedicalRecord(record);
        invoice.setPatient(record.getPatient());
        invoice.setTotalAmount(BigDecimal.valueOf(total));
        invoice.setPaidAmount(BigDecimal.valueOf(paid));
        invoice.setInvoiceDetails(lines);
        for (InvoiceDetail line : lines) line.setInvoice(invoice);
        record.setInvoice(invoice);
    }

    private static void assertRecord(MedicalResponse response) {
        assertThat(response.getId()).isEqualTo("101");
        assertThat(response.getCode()).isEqualTo("TEST-MR-101");
        assertThat(response.getPatientId()).isEqualTo(7);
        assertThat(response.getPatientName()).isEqualTo("Fixture patient");
        assertThat(response.getDoctorId()).isEqualTo(8);
        assertThat(response.getDoctorName()).isEqualTo("Fixture doctor");
        assertThat(response.getStatus()).isEqualTo(MedicalRecord.RecordStatus.CHO_XET_NGHIEM);
        assertThat(response.getSymptoms()).isEqualTo("Saved symptoms");
        assertThat(response.getAppointmentLinked()).isFalse();
    }

    private MedicalRecord withSupplement(boolean reversed) {
        HealthPlan root = plan(30, "Original package", HealthPlan.ServiceType.DICH_VU);
        HealthPlan component = plan(31, "Package component", HealthPlan.ServiceType.XET_NGHIEM);
        root.setHealthPlanDetails(List.of(new healthPlanDetail(null, root, component)));
        HealthPlan extra = plan(40, "Additional lab", HealthPlan.ServiceType.XET_NGHIEM);
        MedicalRecord record = record(root);
        LabOrder componentOrder = new LabOrder();
        componentOrder.setId(500);
        componentOrder.setCode("LAB-COMPONENT");
        componentOrder.setHealthPlan(component);
        componentOrder.setStatus(LabOrder.TestStatus.HOAN_THANH);
        stored.add(componentOrder);
        InvoiceDetail original = charge(record, root, 1, 120000, 120000);
        InvoiceDetail additional = charge(record, extra, 2, 80000, 0);
        invoice(record, 200000, 120000, reversed ? List.of(additional, original) : List.of(original, additional));
        return record;
    }

    private void assertPackageAndSupplement(MedicalResponse response) {
        assertRecord(response);
        assertThat(response.getHealthPlanId()).isEqualTo(30);
        assertThat(response.getHealthPlanName()).isEqualTo("Original package");
        assertThat(response.getTotal()).isEqualTo(200000);
        assertThat(response.getPaid()).isEqualTo(120000);
        assertThat(response.getInvoiceDetailsResponse()).hasSize(2);
        InvoiceDetailResponse original = response.getInvoiceDetailsResponse().stream()
                .filter(x -> x.getHealthPlanId().equals(30)).findFirst().orElseThrow();
        assertThat(original.getHealthPlanName()).isEqualTo("Original package");
        assertThat(original.getHealthPlanPrice()).isEqualTo(120000);
        assertThat(original.getPaid()).isEqualTo(120000);
        assertThat(original.getStatus()).isEqualTo("DA_THANH_TOAN");
        assertThat(original.getTypeService()).isEqualTo("MULTIPLE");
        assertThat(original.getMultipleLab()).hasSize(1);
        assertThat(original.getMultipleLab().get(0).getId()).isEqualTo(500);
        assertThat(original.getMultipleLab().get(0).getName()).isEqualTo("Package component");
        assertThat(original.getMultipleLab().get(0).getStatus()).isEqualTo("HOAN_THANH");
        InvoiceDetailResponse extra = response.getInvoiceDetailsResponse().stream()
                .filter(x -> x.getHealthPlanId().equals(40)).findFirst().orElseThrow();
        assertThat(extra.getHealthPlanName()).isEqualTo("Additional lab");
        assertThat(extra.getHealthPlanPrice()).isEqualTo(80000);
        assertThat(extra.getPaid()).isZero();
        assertThat(extra.getStatus()).isEqualTo("CHUA_THANH_TOAN");
        assertThat(extra.getTypeService()).isEqualTo("SINGLE");
        assertThat(extra.getSingleLab().getId()).isEqualTo(102);
        assertThat(extra.getSingleLab().getName()).isEqualTo("Additional lab");
        assertThat(extra.getSingleLab().getStatus()).isEqualTo("DANG_THUC_HIEN");
        // MW-LAB-DUPLICATE-1: ghép duy nhất → không có cờ xung đột; danh sách cấp phiếu theo id tăng dần
        assertThat(original.isLabLinkConflict()).isFalse();
        assertThat(extra.isLabLinkConflict()).isFalse();
        assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(102, 500);
        assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getHealthPlanId).containsExactly(40, 31);
        verify(records, never()).save(any());
    }

    // ---------------------------------------------------------------- MW-LAB-DUPLICATE-1: dữ liệu trùng / thiếu

    private LabOrder storedLab(MedicalRecord record, HealthPlan plan, int id, LabOrder.TestStatus status) {
        LabOrder lab = new LabOrder();
        lab.setId(id);
        lab.setCode("LAB-" + id);
        lab.setMedicalRecord(record);
        lab.setHealthPlan(plan);
        lab.setStatus(status);
        stored.add(lab);
        return lab;
    }

    private static InvoiceDetail rawLine(HealthPlan plan, int id, int fee, int paid) {
        InvoiceDetail detail = new InvoiceDetail();
        detail.setId(id);
        detail.setHealthPlan(plan);
        detail.setFee(BigDecimal.valueOf(fee));
        detail.setPaidAmount(BigDecimal.valueOf(paid));
        detail.setStatus(paid == fee ? InvoiceDetail.Status.DA_THANH_TOAN : InvoiceDetail.Status.CHUA_THANH_TOAN);
        detail.setDescription("Charge " + id);
        return detail;
    }

    private static InvoiceDetailResponse line(MedicalResponse response, int healthPlanId) {
        return response.getInvoiceDetailsResponse().stream().filter(x -> x.getHealthPlanId().equals(healthPlanId))
                .findFirst().orElseThrow();
    }

    @Test
    void duplicateLabsOfOneServiceKeepDetailAndMeReadableAndFlagTheAmbiguousLine() {
        HealthPlan lab40 = plan(40, "Additional lab", HealthPlan.ServiceType.XET_NGHIEM);
        HealthPlan lab41 = plan(41, "Other lab", HealthPlan.ServiceType.XET_NGHIEM);
        MedicalRecord record = record(null);
        // lưu cố ý đảo thứ tự id để kiểm danh sách cấp phiếu được sắp theo id
        storedLab(record, lab40, 902, LabOrder.TestStatus.HOAN_THANH);
        storedLab(record, lab41, 903, LabOrder.TestStatus.DANG_THUC_HIEN);
        storedLab(record, lab40, 901, LabOrder.TestStatus.HUY_BO);
        invoice(record, 130000, 50000, List.of(rawLine(lab40, 1, 80000, 0), rawLine(lab41, 2, 50000, 50000)));
        PatientResponse currentPatient = new PatientResponse();
        currentPatient.setId(7);
        when(patients.me()).thenReturn(currentPatient);
        when(records.findByPatientIdOrderByDateDesc(7)).thenReturn(List.of(record));

        for (MedicalResponse response : List.of(service.getDetailById(101), service.me().get(0))) {
            InvoiceDetailResponse duplicated = line(response, 40);
            assertThat(duplicated.getSingleLab()).isNull();
            assertThat(duplicated.isLabLinkConflict()).isTrue();
            assertThat(duplicated.getTypeService()).isEqualTo("SINGLE");
            assertThat(duplicated.getMultipleLab()).isNull();
            assertThat(duplicated.getHealthPlanPrice()).isEqualTo(80000);
            assertThat(duplicated.getPaid()).isZero();
            assertThat(duplicated.getStatus()).isEqualTo("CHUA_THANH_TOAN");
            InvoiceDetailResponse unique = line(response, 41);
            assertThat(unique.isLabLinkConflict()).isFalse();
            assertThat(unique.getSingleLab().getId()).isEqualTo(903);
            assertThat(unique.getPaid()).isEqualTo(50000);
            assertThat(response.getTotal()).isEqualTo(130000);
            assertThat(response.getPaid()).isEqualTo(50000);
            // danh sách cấp phiếu: đủ ba chỉ định, theo id, đúng dịch vụ và trạng thái; không chọn một chỉ định thay cho dòng phí
            assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(901, 902, 903);
            assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getHealthPlanId)
                    .containsExactly(40, 40, 41);
            assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getStatus)
                    .containsExactly("HUY_BO", "HOAN_THANH", "DANG_THUC_HIEN");
        }
        verify(records, never()).save(any());
    }

    @Test
    void missingLabOrTwoChargeLinesForOneServiceAreFlaggedNotFatal() {
        HealthPlan missing = plan(40, "Lab without order", HealthPlan.ServiceType.XET_NGHIEM);
        HealthPlan doubled = plan(41, "Lab charged twice", HealthPlan.ServiceType.XET_NGHIEM);
        MedicalRecord record = record(null);
        storedLab(record, doubled, 903, LabOrder.TestStatus.CHO_THUC_HIEN);
        invoice(record, 180000, 0, List.of(rawLine(missing, 1, 80000, 0), rawLine(doubled, 2, 50000, 0),
                rawLine(doubled, 3, 50000, 0)));

        MedicalResponse response = service.getDetailById(101);

        assertThat(line(response, 40).getSingleLab()).isNull();
        assertThat(line(response, 40).isLabLinkConflict()).isTrue();
        assertThat(response.getInvoiceDetailsResponse()).filteredOn(x -> x.getHealthPlanId().equals(41))
                .hasSize(2).allSatisfy(x -> {
                    assertThat(x.getSingleLab()).isNull();
                    assertThat(x.isLabLinkConflict()).isTrue();
                    assertThat(x.getHealthPlanPrice()).isEqualTo(50000);
                });
        assertThat(response.getTotal()).isEqualTo(180000);
        assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(903);
    }

    @Test
    void packageComponentWithTwoLabsKeepsTheListAndFlagsThePackageLine() {
        HealthPlan root = plan(30, "Original package", HealthPlan.ServiceType.DICH_VU);
        HealthPlan component = plan(31, "Package component", HealthPlan.ServiceType.XET_NGHIEM);
        root.setHealthPlanDetails(List.of(new healthPlanDetail(null, root, component)));
        MedicalRecord record = record(root);
        storedLab(record, component, 500, LabOrder.TestStatus.HOAN_THANH);
        storedLab(record, component, 501, LabOrder.TestStatus.CHO_THUC_HIEN);
        invoice(record, 120000, 120000, List.of(rawLine(root, 1, 120000, 120000)));

        InvoiceDetailResponse packageLine = line(service.getDetailById(101), 30);

        assertThat(packageLine.getTypeService()).isEqualTo("MULTIPLE");
        assertThat(packageLine.getMultipleLab()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(500, 501);
        assertThat(packageLine.isLabLinkConflict()).isTrue();
        assertThat(packageLine.getHealthPlanPrice()).isEqualTo(120000);
        assertThat(packageLine.getStatus()).isEqualTo("DA_THANH_TOAN");
    }

    /**
     * fix1: hóa đơn có gói chứa xét nghiệm X và thêm một dòng phí lẻ X. Một chỉ định X duy nhất khớp CẢ HAI dòng → không ghép
     * singleLab cho dòng lẻ, đánh dấu xung đột trên cả hai dòng; chỉ định vẫn có trong labOrders; tiền/trạng thái giữ nguyên.
     */
    @Test
    void loneChargeForAServiceThatAPackageAlsoContainsIsAmbiguousOnBothLines() {
        HealthPlan root = plan(30, "Original package", HealthPlan.ServiceType.DICH_VU);
        HealthPlan component = plan(31, "Package component", HealthPlan.ServiceType.XET_NGHIEM);
        root.setHealthPlanDetails(List.of(new healthPlanDetail(null, root, component)));
        MedicalRecord record = record(root);
        storedLab(record, component, 500, LabOrder.TestStatus.DANG_THUC_HIEN);
        invoice(record, 150000, 120000, List.of(rawLine(root, 1, 120000, 120000), rawLine(component, 2, 30000, 0)));

        MedicalResponse response = service.getDetailById(101);

        InvoiceDetailResponse lone = line(response, 31);
        assertThat(lone.getSingleLab()).isNull();
        assertThat(lone.isLabLinkConflict()).isTrue();
        assertThat(lone.getTypeService()).isEqualTo("SINGLE");
        assertThat(lone.getHealthPlanPrice()).isEqualTo(30000);
        assertThat(lone.getPaid()).isZero();
        assertThat(lone.getStatus()).isEqualTo("CHUA_THANH_TOAN");
        InvoiceDetailResponse packageLine = line(response, 30);
        assertThat(packageLine.getTypeService()).isEqualTo("MULTIPLE");
        assertThat(packageLine.getMultipleLab()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(500);
        assertThat(packageLine.isLabLinkConflict()).isTrue();
        assertThat(packageLine.getHealthPlanPrice()).isEqualTo(120000);
        assertThat(packageLine.getPaid()).isEqualTo(120000);
        assertThat(packageLine.getStatus()).isEqualTo("DA_THANH_TOAN");
        assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(500);
        assertThat(response.getTotal()).isEqualTo(150000);
        assertThat(response.getPaid()).isEqualTo(120000);
    }

    @Test
    void twoPackagesContainingTheSameComponentAreBothFlaggedWithOneLab() {
        HealthPlan first = plan(30, "First package", HealthPlan.ServiceType.DICH_VU);
        HealthPlan second = plan(32, "Second package", HealthPlan.ServiceType.DICH_VU);
        HealthPlan component = plan(31, "Shared component", HealthPlan.ServiceType.XET_NGHIEM);
        first.setHealthPlanDetails(List.of(new healthPlanDetail(null, first, component)));
        second.setHealthPlanDetails(List.of(new healthPlanDetail(null, second, component)));
        MedicalRecord record = record(first);
        storedLab(record, component, 500, LabOrder.TestStatus.HOAN_THANH);
        invoice(record, 200000, 0, List.of(rawLine(first, 1, 120000, 0), rawLine(second, 2, 80000, 0)));

        MedicalResponse response = service.getDetailById(101);

        assertThat(response.getInvoiceDetailsResponse()).hasSize(2).allSatisfy(x -> {
            assertThat(x.isLabLinkConflict()).isTrue();
            assertThat(x.getTypeService()).isEqualTo("MULTIPLE");
            assertThat(x.getMultipleLab()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(500);
        });
        assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(500);
        assertThat(response.getTotal()).isEqualTo(200000);
    }

    @Test
    void packageAndLoneChargeForDifferentServicesStayUnambiguous() {
        HealthPlan root = plan(30, "Original package", HealthPlan.ServiceType.DICH_VU);
        HealthPlan component = plan(31, "Package component", HealthPlan.ServiceType.XET_NGHIEM);
        HealthPlan extra = plan(40, "Additional lab", HealthPlan.ServiceType.XET_NGHIEM);
        root.setHealthPlanDetails(List.of(new healthPlanDetail(null, root, component)));
        MedicalRecord record = record(root);
        storedLab(record, component, 500, LabOrder.TestStatus.HOAN_THANH);
        storedLab(record, extra, 501, LabOrder.TestStatus.CHO_THUC_HIEN);
        invoice(record, 200000, 120000, List.of(rawLine(root, 1, 120000, 120000), rawLine(extra, 2, 80000, 0)));

        MedicalResponse response = service.getDetailById(101);

        assertThat(line(response, 30).isLabLinkConflict()).isFalse();
        assertThat(line(response, 40).isLabLinkConflict()).isFalse();
        assertThat(line(response, 40).getSingleLab().getId()).isEqualTo(501);
        assertThat(line(response, 30).getMultipleLab()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(500);
    }

    @Test
    void packageWithOneLabPerComponentOrMissingComponentLabIsNotFlagged() {
        HealthPlan root = plan(30, "Original package", HealthPlan.ServiceType.DICH_VU);
        HealthPlan first = plan(31, "First component", HealthPlan.ServiceType.XET_NGHIEM);
        HealthPlan second = plan(32, "Second component", HealthPlan.ServiceType.XET_NGHIEM);
        root.setHealthPlanDetails(List.of(new healthPlanDetail(null, root, first), new healthPlanDetail(null, root, second)));
        MedicalRecord record = record(root);
        storedLab(record, first, 500, LabOrder.TestStatus.HOAN_THANH);   // thành phần 32 chưa có chỉ định
        invoice(record, 120000, 120000, List.of(rawLine(root, 1, 120000, 120000)));

        InvoiceDetailResponse packageLine = line(service.getDetailById(101), 30);

        assertThat(packageLine.getMultipleLab()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(500);
        assertThat(packageLine.isLabLinkConflict()).isFalse();
    }

    @Test
    void labsAreListedEvenWithoutAnInvoiceAndWithoutAnyLab() {
        MedicalRecord record = record(null);
        assertThat(service.getDetailById(101).getLabOrders()).isEmpty();
        storedLab(record, plan(40, "Lab", HealthPlan.ServiceType.XET_NGHIEM), 700, LabOrder.TestStatus.CHO_THUC_HIEN);
        MedicalResponse response = service.getDetailById(101);
        assertThat(record.getInvoice()).isNull();
        assertThat(response.getInvoiceDetailsResponse()).isNull();
        assertThat(response.getLabOrders()).extracting(InvoiceDetailResponse.LabDetail::getId).containsExactly(700);
    }

    /** labOrders chỉ mang các trường hiển thị của singleLab/multipleLab: thêm trường (ghi chú chỉ định, kết quả…) phải sửa test này có chủ đích. */
    @Test
    void labOrdersExposeOnlyDisplayFieldsNeverOrderNotesOrResults() {
        assertThat(java.util.Arrays.stream(InvoiceDetailResponse.LabDetail.class.getDeclaredFields())
                .map(java.lang.reflect.Field::getName).toList())
                .containsExactlyInAnyOrder("id", "healthPlanId", "code", "name", "doctorPerforming", "room", "createdAt", "status");
        HealthPlan lab = plan(40, "Lab", HealthPlan.ServiceType.XET_NGHIEM);
        MedicalRecord record = record(null);
        LabOrder pending = storedLab(record, lab, 700, LabOrder.TestStatus.CHO_KET_QUA);
        pending.setDiagnosis("ghi chu chi dinh chua cong bo");
        LabResult unpublished = new LabResult();
        unpublished.setSummary("ket qua chua cong bo");
        pending.setLabResult(unpublished);

        String json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(service.getDetailById(101).getLabOrders()).toString();

        assertThat(json).doesNotContain("ghi chu chi dinh chua cong bo").doesNotContain("ket qua chua cong bo");
    }

    @Test
    void originalServiceSurvivesAnAdditionalLabCharge() {
        withSupplement(false);
        assertPackageAndSupplement(service.getDetailById(101));
    }

    @Test
    void reversingInvoiceLinesDoesNotChangeTheOriginalServiceOrDetailContents() {
        MedicalRecord record = withSupplement(true);
        assertPackageAndSupplement(service.getDetailById(101));
        assertThat(record.getInvoice().getInvoiceDetails()).extracting(x -> x.getHealthPlan().getId())
                .containsExactly(40, 30); // Projection does not reorder the stored lines.
    }

    @Test
    void doctorRecordWithoutRootDoesNotBorrowKb001OrLabFromInvoice() {
        MedicalRecord record = record(null);
        HealthPlan fee = plan(2, "Exam fee", HealthPlan.ServiceType.KHAC);
        fee.setCode(HealthPlan.EXAM_FEE_CODE);
        HealthPlan lab = plan(40, "Additional lab", HealthPlan.ServiceType.XET_NGHIEM);
        invoice(record, 180000, 100000, List.of(charge(record, fee, 3, 100000, 100000),
                charge(record, lab, 4, 80000, 0)));

        MedicalResponse response = service.getDetailById(101);

        assertRecord(response);
        assertThat(response.getHealthPlanId()).isNull();
        assertThat(response.getHealthPlanName()).isNull();
        assertThat(response.getTotal()).isEqualTo(180000);
        assertThat(response.getPaid()).isEqualTo(100000);
        assertThat(response.getInvoiceDetailsResponse()).extracting(InvoiceDetailResponse::getHealthPlanId)
                .containsExactly(2, 40);
        assertThat(response.getInvoiceDetailsResponse()).extracting(InvoiceDetailResponse::getHealthPlanPrice)
                .containsExactly(100000, 80000);
        assertThat(response.getInvoiceDetailsResponse().get(0).getSingleLab().getStatus()).isEqualTo("HOAN_THANH");
        assertThat(response.getInvoiceDetailsResponse().get(1).getSingleLab().getStatus()).isEqualTo("DANG_THUC_HIEN");
        assertThat(record.getHealthPlan()).isNull();
        verify(records, never()).save(any());
    }

    @Test
    void noInvoiceStillUsesRootRelationAndPreservesRecordTotal() {
        MedicalRecord record = record(plan(30, "Original package", HealthPlan.ServiceType.DICH_VU));
        MedicalResponse response = service.getDetailById(101);
        assertRecord(response);
        assertThat(response.getHealthPlanId()).isEqualTo(30);
        assertThat(response.getHealthPlanName()).isEqualTo("Original package");
        assertThat(response.getTotal()).isEqualTo(200000);
        assertThat(response.getPaid()).isNull();
        assertThat(response.getInvoiceDetailsResponse()).isNull();
        assertThat(record.getInvoice()).isNull();
    }

    @Test
    void emptyInvoiceStillUsesRootRelationAndItsOwnTotals() {
        MedicalRecord record = record(plan(30, "Original package", HealthPlan.ServiceType.DICH_VU));
        invoice(record, 0, 0, List.of());
        MedicalResponse response = service.getDetailById(101);
        assertRecord(response);
        assertThat(response.getHealthPlanId()).isEqualTo(30);
        assertThat(response.getHealthPlanName()).isEqualTo("Original package");
        assertThat(response.getTotal()).isZero();
        assertThat(response.getPaid()).isZero();
        assertThat(response.getInvoiceDetailsResponse()).isEmpty();
    }

    @Test
    void noRootAndNoInvoiceKeepBothFieldsNull() {
        record(null);
        MedicalResponse response = service.getDetailById(101);
        assertRecord(response);
        assertThat(response.getHealthPlanId()).isNull();
        assertThat(response.getHealthPlanName()).isNull();
    }

    @Test
    void detailMeHistoryListsAndLegacyMapperPathUseTheSameRoot() {
        MedicalRecord record = withSupplement(false);
        Patient patient = record.getPatient();
        PatientResponse currentPatient = new PatientResponse();
        currentPatient.setId(7);
        when(patients.me()).thenReturn(currentPatient);
        when(patients.findByCccd("fixture-identity")).thenReturn(patient);
        when(records.findByPatientIdOrderByDateDesc(7)).thenReturn(List.of(record));
        when(records.findByPatientId(7)).thenReturn(List.of(record));
        when(records.findAll(isNull(), isNull(), isNull(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(record)));
        User actor = new User();
        actor.setId(9);
        actor.setDoctor(record.getDoctor());
        when(users.getCurrentUser()).thenReturn(actor);
        when(relationships.findByPatientIdAndUserId(7, 9)).thenReturn(Optional.of(new Relationship()));

        List<MedicalResponse> responses = List.of(service.getDetailById(101), service.me().get(0),
                service.findByPatientId(7).get(0), service.findAll(null, null, null, Pageable.unpaged()).getContent().get(0),
                service.findAllByDoctor(null, null, null, false, Pageable.unpaged()).getContent().get(0),
                service.getRelationMedicalRecord("fixture-identity").get(0));

        for (MedicalResponse response : responses) {
            assertThat(response.getHealthPlanId()).isEqualTo(30);
            assertThat(response.getHealthPlanName()).isEqualTo("Original package");
        }
        assertThat(responses.get(0).getInvoiceDetailsResponse()).hasSize(2);
        assertThat(responses.get(1).getInvoiceDetailsResponse()).hasSize(2);
        assertThat(responses.get(2).getInvoiceDetailsResponse()).hasSize(2);
        assertThat(responses.get(3).getInvoiceDetailsResponse()).isNull();
        assertThat(responses.get(4).getInvoiceDetailsResponse()).isNull();
        assertThat(responses.get(5).getInvoiceDetailsResponse()).isNull();
        verify(records, never()).save(any());
    }
}
