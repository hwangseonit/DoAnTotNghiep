package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.mapper.HealthPlanMapper;
import com.dcm.demo.mapper.InvoiceMapper;
import com.dcm.demo.mapper.LabOrderMapper;
import com.dcm.demo.mapper.LabResultMapper;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.RoomRepository;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.RowLocks;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;

import java.math.BigDecimal;
import java.util.List;

import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * SERVICE-KSK: ca nghiệm thu offline cho gói "Gói khám sức khỏe cơ bản" GOI_KSK_CB tạo phiếu TẠI QUẦY theo cấu hình đề xuất
 * (pk_local chưa ghi): gói 450.000 (đề xuất) phòng 101A khoa Nội (id 3); thành phần CBC XN_MAU_TQ (204A, Khoa Xét nghiệm id 4)
 * và Glucose PKLT-MW-XN01 (PKLT-XN01, khoa 1). Dùng LabOrderServiceImpl / InvoiceServiceImpl / HealthPlanServiceImpl THẬT
 * trên repository mock — kiểm đúng code tính tiền và tạo chỉ định hiện hành, không đổi nghiệp vụ.
 */
class KskPackageCounterFlowTest {

    private static final BigDecimal PACKAGE_PRICE = new BigDecimal("450000");

    private final Room room101A = room(5, "Phòng khám Nội tổng quát", "101A", 3);
    private final Room room204A = room(6, "Phòng Xét nghiệm", "204A", 4);
    private final Room roomXn01 = room(3, "Phòng xét nghiệm khoa thử nghiệm", "PKLT-XN01", 1);

    private final HealthPlan glucose = plan(4, "PKLT-MW-XN01", HealthPlan.ServiceType.XET_NGHIEM, "80000", true, roomXn01);
    private final HealthPlan cbc = plan(5, "XN_MAU_TQ", HealthPlan.ServiceType.XET_NGHIEM, "150000", true, room204A);
    private final HealthPlan ksk = kskPackage();
    private final HealthPlan oldPackage = plan(1, "PKLT-DV-01", HealthPlan.ServiceType.DICH_VU, "150000", true, null);

    private HealthPlan kskPackage() {
        HealthPlan plan = plan(6, "GOI_KSK_CB", HealthPlan.ServiceType.DICH_VU, "450000", true, room101A);
        plan.getHealthPlanDetails().add(new healthPlanDetail(null, plan, cbc));
        plan.getHealthPlanDetails().add(new healthPlanDetail(null, plan, glucose));
        return plan;
    }

    private static Room room(Integer id, String name, String number, Integer departmentId) {
        Room room = ExamFeeFixtures.room(name, number);
        room.setRoomId(id);
        Department department = new Department();
        department.setId(departmentId);
        room.setDepartment(department);
        return room;
    }

    private static MedicalRecord counterRecord(Doctor doctor, HealthPlan plan) {
        MedicalRecord record = new MedicalRecord();
        record.setId(41);
        Patient patient = new Patient();
        patient.setId(3);
        record.setPatient(patient);
        record.setDoctor(doctor);
        record.setHealthPlan(plan);
        record.setStatus(MedicalRecord.RecordStatus.CHO_KHAM);
        if (doctor != null) {
            record.setFee(DOCTOR_FEE);
        }
        return record;
    }

    // ---------------------------------------------------------------- chỉ định thành phần (createLabOrderFromHealthPlan)

    private final LabOrderRepository labRepository = mock(LabOrderRepository.class);
    private final DepartmentService departmentService = mock(DepartmentService.class);

    private LabOrderServiceImpl labService() {
        when(departmentService.getRoomFromDepartment(any())).thenReturn("Phòng khám Nội tổng quát - 101A");
        return new LabOrderServiceImpl(labRepository, mock(UserService.class),
                catalog(mock(ExaminationServiceRepository.class), ksk, cbc, glucose, examFee(2)),
                mock(MedicalRecordService.class), mock(DoctorService.class), mock(LabOrderMapper.class),
                mock(LabResultMapper.class), mock(InvoiceService.class), departmentService, mock(ParamMapper.class),
                mock(ImageLabRepository.class));
    }

    private List<LabOrder> savedLabs(int expected) {
        ArgumentCaptor<LabOrder> captor = ArgumentCaptor.forClass(LabOrder.class);
        verify(labRepository, times(expected)).save(captor.capture());
        return captor.getAllValues();
    }

    @Test
    void counterPackageCreatesExactlyTheTwoComponentOrdersInTheirOwnRoomsAtZeroPrice() {
        labService().createLabOrderFromHealthPlan(counterRecord(null, ksk), 6);

        List<LabOrder> labs = savedLabs(2);
        assertThat(labs).extracting(LabOrder::getHealthPlan).containsExactly(cbc, glucose);
        assertThat(labs).allSatisfy(lab -> {
            assertThat(lab.getPrice()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(lab.getPerformingDoctor()).isNull();               // người thực hiện nhận theo khoa của phòng
            assertThat(lab.getStatus()).isEqualTo(LabOrder.TestStatus.CHO_THUC_HIEN);
            assertThat(HealthPlan.isExamFee(lab.getHealthPlan())).isFalse(); // không có dòng phí khám KB001
        });
        assertThat(labs).extracting(LabOrder::getRoom)
                .containsExactly("Phòng Xét nghiệm - 204A", "Phòng xét nghiệm khoa thử nghiệm - PKLT-XN01");
    }

    @Test
    void choosingADoctorAtTheCounterStillAddsNoExamFeeOrderToThePackage() {
        labService().createLabOrderFromHealthPlan(counterRecord(doctor(4), ksk), 6);

        List<LabOrder> labs = savedLabs(2);
        assertThat(labs).extracting(LabOrder::getHealthPlan).containsExactly(cbc, glucose);
        assertThat(labs).noneMatch(lab -> HealthPlan.isExamFee(lab.getHealthPlan()));
        assertThat(labs).allSatisfy(lab -> assertThat(lab.getPrice()).isEqualByComparingTo(BigDecimal.ZERO));
    }

    // ---------------------------------------------------------------- hóa đơn tiền mặt (createInvoiceForCash)

    private final InvoiceRepository invoiceRepository = mock(InvoiceRepository.class);
    private final InvoiceDetailRepository detailRepository = mock(InvoiceDetailRepository.class);

    @SuppressWarnings("unchecked")
    private InvoiceServiceImpl invoiceService() {
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(call -> call.getArgument(0));
        return new InvoiceServiceImpl(invoiceRepository, detailRepository, mock(DoctorService.class),
                catalog(mock(ExaminationServiceRepository.class), ksk, cbc, glucose, examFee(2)),
                mock(InvoiceMapper.class), mock(RedisTemplate.class));
    }

    private void assertSinglePaidPackageLine(MedicalRecord record) {
        ArgumentCaptor<InvoiceDetail> lines = ArgumentCaptor.forClass(InvoiceDetail.class);
        verify(detailRepository, times(1)).save(lines.capture());
        InvoiceDetail line = lines.getValue();
        assertThat(line.getHealthPlan()).isSameAs(ksk);
        assertThat(line.getFee()).isEqualByComparingTo(PACKAGE_PRICE);
        assertThat(line.getPaidAmount()).isEqualByComparingTo(PACKAGE_PRICE);
        assertThat(line.getStatus()).isEqualTo(InvoiceDetail.Status.DA_THANH_TOAN);

        ArgumentCaptor<Invoice> invoices = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository, atLeastOnce()).save(invoices.capture());
        Invoice invoice = invoices.getValue();
        assertThat(invoice.getMedicalRecord()).isSameAs(record);
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo(PACKAGE_PRICE);
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo(PACKAGE_PRICE);
        assertThat(invoice.getStatus()).isEqualTo(Invoice.PaymentStatus.DA_THANH_TOAN);
    }

    @Test
    void cashInvoiceHasExactlyOnePaidLineAtThePackagePrice() {
        MedicalRecord record = counterRecord(null, ksk);
        invoiceService().createInvoiceForCash(record);
        assertSinglePaidPackageLine(record);
    }

    @Test
    void cashInvoiceIgnoresTheDoctorFeeWhenTheCounterAlsoPicksADoctor() {
        MedicalRecord record = counterRecord(doctor(4), ksk);   // DOCTOR_FEE 100.000 không được cộng thêm
        invoiceService().createInvoiceForCash(record);
        assertSinglePaidPackageLine(record);
    }

    // ---------------------------------------------------------------- định tuyến phiếu và người thực hiện

    private static RowLocks.ServiceBasis basis(HealthPlan plan) {
        Room room = plan.getRoom();
        return new RowLocks.ServiceBasis(plan.getId(), false, room.getRoomId(), room.getDepartment().getId());
    }

    @Test
    void packageRecordGoesToThePoolOfTheDepartmentOfRoom101A() {
        MedicalRecord record = counterRecord(null, ksk);
        assertThat(MedicalRecordAccess.isPoolEligible(record, new RowLocks.DoctorBasis(4, 3, true), basis(ksk))).isTrue();
        assertThat(MedicalRecordAccess.isPoolEligible(record, new RowLocks.DoctorBasis(5, 3, true), basis(ksk))).isTrue();
        assertThat(MedicalRecordAccess.isPoolEligible(record, new RowLocks.DoctorBasis(6, 4, true), basis(ksk))).isFalse();
        assertThat(MedicalRecordAccess.isPoolEligible(record, new RowLocks.DoctorBasis(1, 1, true), basis(ksk))).isFalse();
    }

    @Test
    void oldPackageWithoutRoomIsInNoDepartmentPool() {
        MedicalRecord record = counterRecord(null, oldPackage);
        assertThat(MedicalRecordAccess.isPoolEligible(record, new RowLocks.DoctorBasis(4, 3, true),
                new RowLocks.ServiceBasis(1, false, null, null))).isFalse();
    }

    @Test
    void eachComponentIsPerformedOnlyByTheDepartmentOfItsOwnRoom() {
        LabOrder cbcLab = new LabOrder();
        cbcLab.setHealthPlan(cbc);
        LabOrder glucoseLab = new LabOrder();
        glucoseLab.setHealthPlan(glucose);

        assertThat(MedicalRecordAccess.isLabPerformerEligible(cbcLab, new RowLocks.DoctorBasis(6, 4, true), basis(cbc))).isTrue();
        assertThat(MedicalRecordAccess.isLabPerformerEligible(cbcLab, new RowLocks.DoctorBasis(4, 3, true), basis(cbc))).isFalse();
        assertThat(MedicalRecordAccess.isLabPerformerEligible(glucoseLab, new RowLocks.DoctorBasis(1, 1, true), basis(glucose))).isTrue();
        assertThat(MedicalRecordAccess.isLabPerformerEligible(glucoseLab, new RowLocks.DoctorBasis(6, 4, true), basis(glucose))).isFalse();
    }

    // ---------------------------------------------------------------- trang chi tiết: phòng gói và phòng thành phần theo API

    private HealthPlanServiceImpl catalogService() {
        HealthPlanMapper mapper = mock(HealthPlanMapper.class);
        when(mapper.toResponse(any(HealthPlan.class))).thenAnswer(call -> {
            HealthPlan plan = call.getArgument(0);
            HealthPlanResponse response = new HealthPlanResponse();
            response.setId(plan.getId());
            response.setCode(plan.getCode());
            response.setName(plan.getName());
            response.setType(plan.getType());
            response.setPrice(plan.getPrice().doubleValue());
            return response;
        });
        return new HealthPlanServiceImpl(mock(ExaminationServiceRepository.class), mapper, mock(RoomRepository.class),
                mock(ParamRepository.class));
    }

    @Test
    void packageDetailShowsItsOwnRoomPriceAndComponentRooms() {
        HealthPlanResponse response = catalogService().buildResponse(ksk);

        assertThat(response.getRoomName()).isEqualTo("Phòng khám Nội tổng quát - 101A");
        assertThat(response.getPrice()).isEqualTo(450000d);
        assertThat(response.getSubPlans()).extracting(HealthPlanResponse::getCode).containsExactly("XN_MAU_TQ", "PKLT-MW-XN01");
        assertThat(response.getSubPlans()).extracting(HealthPlanResponse::getRoomName)
                .containsExactly("Phòng Xét nghiệm - 204A", "Phòng xét nghiệm khoa thử nghiệm - PKLT-XN01");
    }

    @Test
    void oldPackageWithoutRoomStillBuildsWithoutARoom() {
        HealthPlanResponse response = catalogService().buildResponse(oldPackage);

        assertThat(response.getRoomName()).isNull();
        assertThat(response.getSubPlans()).isEmpty();
    }
}
