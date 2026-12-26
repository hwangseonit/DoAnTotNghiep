package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.LabOrderRequest;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.LabOrderMapper;
import com.dcm.demo.mapper.LabResultMapper;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.UserService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;

import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/** Chỉ định phí khám (KB001), xử lý phòng, chặn chọn KB001/gói sai cấu hình và tham số lọc danh sách. */
class LabOrderServiceImplExamFeeTest {

    private final LabOrderRepository repository = mock(LabOrderRepository.class);
    private final UserService userService = mock(UserService.class);
    private final MedicalRecordService medicalRecordService = mock(MedicalRecordService.class);
    private final DoctorService doctorService = mock(DoctorService.class);
    private final InvoiceService invoiceService = mock(InvoiceService.class);
    private final DepartmentService departmentService = mock(DepartmentService.class);
    private final ExaminationServiceRepository planRepository = mock(ExaminationServiceRepository.class);

    private LabOrderServiceImpl service(HealthPlan... plans) {
        when(departmentService.getRoomFromDepartment(any())).thenReturn("Phong khoa - A01");
        return new LabOrderServiceImpl(repository, userService, catalog(planRepository, plans), medicalRecordService,
                doctorService, mock(LabOrderMapper.class), mock(LabResultMapper.class), invoiceService, departmentService,
                mock(ParamMapper.class), mock(ImageLabRepository.class));
    }

    private List<LabOrder> savedLabOrders(int expected) {
        ArgumentCaptor<LabOrder> captor = ArgumentCaptor.forClass(LabOrder.class);
        verify(repository, times(expected)).save(captor.capture());
        return captor.getAllValues();
    }

    private static MedicalRecord record(Doctor doctor) {
        MedicalRecord record = new MedicalRecord();
        record.setId(11);
        record.setDoctor(doctor);
        record.setFee(DOCTOR_FEE);
        return record;
    }

    // ---------------------------------------------------------------- createLabOrderFromHealthPlan

    @Test
    void doctorExamCreatesCompletedKb001OrderAtRealIdWithDepartmentRoom() {
        HealthPlan kb = examFee(7);
        LabOrderServiceImpl service = service(ordinaryPackage(1), kb);

        service.createLabOrderFromHealthPlan(record(doctor(5)), 0);

        LabOrder order = savedLabOrders(1).get(0);
        assertThat(order.getHealthPlan()).isSameAs(kb);
        assertThat(order.getStatus()).isEqualTo(LabOrder.TestStatus.HOAN_THANH);
        assertThat(order.getRoom()).isEqualTo("Phong khoa - A01");
        assertThat(order.getPrice()).isEqualByComparingTo(DOCTOR_FEE);
    }

    @Test
    void doctorExamWorksWhenKb001HasIdOne() {
        HealthPlan kb = examFee(1);
        LabOrderServiceImpl service = service(kb);

        service.createLabOrderFromHealthPlan(record(doctor(5)), null);

        LabOrder order = savedLabOrders(1).get(0);
        assertThat(order.getHealthPlan()).isSameAs(kb);
        assertThat(order.getStatus()).isEqualTo(LabOrder.TestStatus.HOAN_THANH);
    }

    @Test
    void labTestWithoutDoctorAddsZeroPriceKb001LineWithNullRoomAndMainOrderInItsOwnRoom() {
        HealthPlan kb = examFee(7);
        HealthPlan lab = labTest(9, room("Phong xet nghiem", "A09"));
        LabOrderServiceImpl service = service(ordinaryPackage(1), kb, lab);

        service.createLabOrderFromHealthPlan(record(null), 9);

        List<LabOrder> orders = savedLabOrders(2);
        LabOrder fee = orders.get(0);
        assertThat(fee.getHealthPlan()).isSameAs(kb);
        assertThat(fee.getRoom()).isNull();
        assertThat(fee.getPrice()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(fee.getStatus()).isEqualTo(LabOrder.TestStatus.HOAN_THANH);

        LabOrder main = orders.get(1);
        assertThat(main.getHealthPlan()).isSameAs(lab);
        assertThat(main.getRoom()).isEqualTo("Phong xet nghiem - A09");
        assertThat(main.getStatus()).isEqualTo(LabOrder.TestStatus.CHO_THUC_HIEN);
    }

    @Test
    void ordinaryLabTestWithIdOneIsNotAutoCompletedAndNotTreatedAsFee() {
        HealthPlan lab = labTest(1, room("Phong xet nghiem", "A01"));
        LabOrderServiceImpl service = service(lab, examFee(7));

        service.createLabOrderFromHealthPlan(record(null), 1);

        List<LabOrder> orders = savedLabOrders(2);
        assertThat(orders.get(1).getHealthPlan()).isSameAs(lab);
        assertThat(orders.get(1).getStatus()).isEqualTo(LabOrder.TestStatus.CHO_THUC_HIEN);
        assertThat(orders.get(1).getRoom()).isEqualTo("Phong xet nghiem - A01");
    }

    @Test
    void mainServiceWithoutRequiredRoomFailsBeforeAnyWriteAndNeverFallsBack() {
        HealthPlan lab = labTest(9, null);
        LabOrderServiceImpl service = service(ordinaryPackage(1), examFee(7), lab);

        assertAppError(() -> service.createLabOrderFromHealthPlan(record(null), 9), ErrorCode.HEALTH_PLAN_ROOM_MISSING);
        verify(repository, never()).save(any());
    }

    @Test
    void ordinaryPackageWithIdOneCreatesOnlyComponentOrdersNoFeeLine() {
        HealthPlan lab = labTest(9, room("Phong xet nghiem", "A09"));
        HealthPlan pkg = ordinaryPackage(1, lab);
        LabOrderServiceImpl service = service(pkg, examFee(7), lab);

        service.createLabOrderFromHealthPlan(record(null), 1);

        List<LabOrder> orders = savedLabOrders(1);
        assertThat(orders.get(0).getHealthPlan()).isSameAs(lab);
        assertThat(orders.get(0).getStatus()).isEqualTo(LabOrder.TestStatus.CHO_THUC_HIEN);
        assertThat(orders).noneMatch(o -> HealthPlan.isExamFee(o.getHealthPlan()));
    }

    @Test
    void packageComponentWithoutRoomFailsBeforeAnyWrite() {
        HealthPlan ok = labTest(8, room("P", "A08"));
        HealthPlan noRoom = labTest(9, null);
        LabOrderServiceImpl service = service(ordinaryPackage(1, ok, noRoom), examFee(7), ok, noRoom);

        assertAppError(() -> service.createLabOrderFromHealthPlan(record(null), 1), ErrorCode.HEALTH_PLAN_ROOM_MISSING);
        verify(repository, never()).save(any());
    }

    @Test
    void misconfiguredPackageContainingKb001IsDetectedBeforeAnyWrite() {
        HealthPlan kb = examFee(7);
        LabOrderServiceImpl service = service(ordinaryPackage(1, kb), kb);

        assertAppError(() -> service.createLabOrderFromHealthPlan(record(null), 1), ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        verify(repository, never()).save(any());
    }

    @Test
    void selectingKb001DirectlyAsMainServiceIsRejected() {
        HealthPlan kb = examFee(7);
        LabOrderServiceImpl service = service(kb);

        assertAppError(() -> service.createLabOrderFromHealthPlan(record(null), 7), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        verify(repository, never()).save(any());
    }

    @Test
    void missingKb001StopsBeforeAnyWrite() {
        LabOrderServiceImpl service = service(labTest(9, room("P", "A09")));

        assertAppError(() -> service.createLabOrderFromHealthPlan(record(doctor(5)), 0), ErrorCode.EXAM_FEE_PLAN_MISSING);
        verify(repository, never()).save(any());
    }

    // ---------------------------------------------------------------- chỉ định thủ công

    @Test
    void manualLabOrderForKb001IsRejectedWithoutWritingOrInvoicing() {
        LabOrderServiceImpl service = service(examFee(7));
        when(medicalRecordService.findById(11)).thenReturn(record(doctor(5)));
        LabOrderRequest request = new LabOrderRequest();
        request.setRecordId(11);
        request.setHealthPlanId(7);

        assertAppError(() -> service.createLabOrder(request), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        verify(repository, never()).save(any());
        verifyNoInteractions(invoiceService);
    }

    @Test
    void manualLabOrderForOrdinaryServiceWithIdOneStillWorks() {
        HealthPlan lab = labTest(1, room("Phong xet nghiem", "A01"));
        LabOrderServiceImpl service = service(lab, examFee(7));
        MedicalRecord record = record(doctor(5));
        record.setInvoice(new Invoice());
        when(medicalRecordService.findById(11)).thenReturn(record);
        LabOrderRequest request = new LabOrderRequest();
        request.setRecordId(11);
        request.setHealthPlanId(1);

        service.createLabOrder(request);

        assertThat(savedLabOrders(1).get(0).getHealthPlan()).isSameAs(lab);
        verify(invoiceService).buildInvoiceDetail(eq(record.getInvoice()), eq(1), any(), any(), any(), any());
    }

    // ---------------------------------------------------------------- danh sách chỉ định

    @Test
    void doctorListsPassTheReservedCodeToTheNullSafeFilter() {
        LabOrderServiceImpl service = service(examFee(7));
        User user = new User();
        user.setDoctor(doctor(5));
        when(userService.getCurrentUser()).thenReturn(user);
        when(repository.findAll(anyInt(), any(), any(), any(), any(), any())).thenReturn(List.of());
        when(repository.findAllWithPagination(any(), any(), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.getByDoctorPerforming(null, null, null);
        service.getByDoctorPerforming(null, null, null, Pageable.unpaged());

        verify(repository).findAll(eq(5), isNull(), isNull(), isNull(), isNull(), eq("KB001"));
        verify(repository).findAllWithPagination(eq(3), isNull(), isNull(), isNull(), isNull(), eq("KB001"), any(Pageable.class));
    }
}
