package com.dcm.demo.controller;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.dto.request.ParamRequest;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.LabOrderMapperImpl;
import com.dcm.demo.mapper.LabResultMapperImpl;
import com.dcm.demo.mapper.ParamMapperImpl;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.LabOrder.TestStatus;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.LabResultDetail;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.MedicalRecord.RecordStatus;
import com.dcm.demo.model.Medicine;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Prescription;
import com.dcm.demo.model.PrescriptionDetail;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.User;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.LabResultDetailRepository;
import com.dcm.demo.repository.LabResultRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.MedicineRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.PrescriptionDetailRepository;
import com.dcm.demo.repository.PrescriptionRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.impl.LabOrderServiceImpl;
import com.dcm.demo.service.impl.LabResultServiceImpl;
import com.dcm.demo.service.impl.PrescriptionServiceImpl;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.LabOrderService;
import com.dcm.demo.service.interfaces.LabProcessingService;
import com.dcm.demo.service.interfaces.LabResultService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.PrescriptionService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.LabWorkflow;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.PrescriptionWorkflow;
import com.dcm.demo.service.medical.RowLocks;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MEDICAL-WORKFLOW-1: bản ghi con (chỉ định, kết quả xét nghiệm, đơn thuốc) qua security chain thật tới
 * {@link LabOrderController}, {@link LabResultController}, {@link PrescriptionController}. {@link LabWorkflow},
 * {@link PrescriptionWorkflow}, {@link MedicalRecordAccess}, {@link LabOrderServiceImpl}, {@link LabResultServiceImpl},
 * {@link PrescriptionServiceImpl} và mapper sinh mã là THẬT; repository là mock giữ dữ liệu giả trong bộ nhớ.
 * {@link LabProcessingService} (upload ảnh/hoàn tất có đẩy file) và hóa đơn/khoa là adapter mock. Không DB/Redis.
 */
@SpringJUnitWebConfig(MedicalChildWritersHttpTest.Config.class)
class MedicalChildWritersHttpTest {

    static final byte[] SECRET = new byte[32];
    static {
        new java.security.SecureRandom().nextBytes(SECRET);
    }

    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(SECRET));
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, LabOrderController.class, LabResultController.class, PrescriptionController.class,
            GlobalExceptionHandler.class, MedicalRecordAccess.class, LabWorkflow.class, PrescriptionWorkflow.class})
    static class Config {
        // D8-PKG: bộ kiểm bước gói ngoài phạm vi test này (phiếu không có tiến trình bước → không đổi hành vi)
        @org.springframework.context.annotation.Bean
        com.dcm.demo.service.pkg.PackageStepGuard packageStepGuard() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.pkg.PackageStepGuard.class);
        }

        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean BookingActorResolver bookingActorResolver(UserRepository repo) { return new BookingActorResolver(repo); }
        @Bean MedicalRecordRepository medicalRecordRepository() { return mock(MedicalRecordRepository.class); }
        @Bean RelationshipRepository relationshipRepository() { return mock(RelationshipRepository.class); }
        @Bean LabOrderRepository labOrderRepository() { return mock(LabOrderRepository.class); }
        @Bean LabResultRepository labResultRepository() { return mock(LabResultRepository.class); }
        @Bean LabResultDetailRepository labResultDetailRepository() { return mock(LabResultDetailRepository.class); }
        @Bean DoctorRepository doctorRepository() { return mock(DoctorRepository.class); }
        @Bean PrescriptionRepository prescriptionRepository() { return mock(PrescriptionRepository.class); }
        @Bean PrescriptionDetailRepository prescriptionDetailRepository() { return mock(PrescriptionDetailRepository.class); }
        @Bean MedicineRepository medicineRepository() { return mock(MedicineRepository.class); }
        @Bean ImageLabRepository imageLabRepository() { return mock(ImageLabRepository.class); }
        @Bean UserService userService() { return mock(UserService.class); }
        @Bean HealthPlanService healthPlanService() { return mock(HealthPlanService.class); }
        @Bean MedicalRecordService medicalRecordService() { return mock(MedicalRecordService.class); }
        @Bean DoctorService doctorService() { return mock(DoctorService.class); }
        @Bean InvoiceService invoiceService() { return mock(InvoiceService.class); }
        @Bean DepartmentService departmentService() { return mock(DepartmentService.class); }
        @Bean LabProcessingService labProcessingService() { return mock(LabProcessingService.class); }
        // fix1: định tuyến + đọc khóa thay bằng bản giả map-backed; KHÔNG chứng minh khóa/refresh/snapshot MySQL (cần IT)
        @Bean RowLocks rowLocks() { return mock(RowLocks.class); }
        @Bean
        LabOrderService labOrderService(LabOrderRepository repo, UserService users, HealthPlanService plans,
                                        MedicalRecordService records, DoctorService doctors, InvoiceService invoices,
                                        DepartmentService departments, ImageLabRepository images) {
            return new LabOrderServiceImpl(repo, users, plans, records, doctors, new LabOrderMapperImpl(),
                    new LabResultMapperImpl(), invoices, departments, new ParamMapperImpl(), images);
        }
        @Bean
        LabResultService labResultService(LabOrderService labs, LabResultDetailRepository details, LabResultRepository results,
                                          ImageLabRepository images) {
            return new LabResultServiceImpl(labs, mock(ParamRepository.class), details, results, images);
        }
        @Bean
        PrescriptionService prescriptionService(PrescriptionRepository repo, MedicalRecordRepository records,
                                                PrescriptionDetailRepository details, MedicineRepository medicines) {
            return new PrescriptionServiceImpl(repo, records, details, medicines);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired UserRepository userRepo;
    @Autowired BookingActorResolver actorResolver;
    @Autowired MedicalRecordRepository recordRepo;
    @Autowired RelationshipRepository relRepo;
    @Autowired LabOrderRepository labRepo;
    @Autowired LabResultRepository resultRepo;
    @Autowired LabResultDetailRepository resultDetailRepo;
    @Autowired DoctorRepository doctorRepo;
    @Autowired PrescriptionRepository presRepo;
    @Autowired PrescriptionDetailRepository presDetailRepo;
    @Autowired MedicineRepository medicineRepo;
    @Autowired UserService userService;
    @Autowired HealthPlanService healthPlanService;
    @Autowired MedicalRecordService medicalRecordService;
    @Autowired InvoiceService invoiceService;
    @Autowired LabProcessingService labProcessingService;
    @Autowired RowLocks locks;
    MockMvc mvc;

    static final int LE_TAN = 2, BS_A = 3, BS_B = 4, BS_C = 5, BS_LAB = 6, BS_LAB2 = 7, BN = 8, BN_KHAC = 9;
    static final int DOC_A = 30, DOC_B = 40, DOC_C = 50, DOC_LAB = 70, DOC_LAB2 = 80;
    static final int P1 = 100;
    static final int R_OPEN = 1000, R_DONE = 1002, R_B = 1003;
    static final int L_NEW = 1, L_RUNNING = 2, L_WAIT_RESULT = 3, L_DONE = 4, L_FEE = 5, L_PKG = 6, L_DECOY = 7;
    static final int RES_WAIT = 200, RES_DONE = 201, DET_WAIT = 300, DET_DONE = 301;
    static final int PRES_OPEN = 90, PRES_DONE = 92, PD_OPEN = 91, PD_DONE = 93;

    final Map<Integer, User> users = new HashMap<>();
    final Map<Integer, Doctor> doctors = new HashMap<>();
    final Map<Integer, MedicalRecord> records = new HashMap<>();
    final Map<Integer, LabOrder> labs = new HashMap<>();
    final Map<Integer, LabResult> results = new HashMap<>();
    final Map<Integer, LabResultDetail> resultDetails = new HashMap<>();
    final Map<Integer, Prescription> prescriptions = new HashMap<>();
    final Map<Integer, PrescriptionDetail> presDetails = new HashMap<>();
    final Set<String> verifiedLinks = new HashSet<>();
    Department d1, d2;
    HealthPlan kb001, labPlan, labPlan2, combo, decoy;

    @BeforeEach
    void setUp() {
        reset(userRepo, recordRepo, relRepo, labRepo, resultRepo, resultDetailRepo, doctorRepo, presRepo, presDetailRepo,
                medicineRepo, userService, healthPlanService, medicalRecordService, invoiceService, labProcessingService, locks);
        users.clear(); doctors.clear(); records.clear(); labs.clear(); results.clear(); resultDetails.clear();
        prescriptions.clear(); presDetails.clear(); verifiedLinks.clear();

        d1 = Department.builder().id(1).build();
        d2 = Department.builder().id(2).build();
        Room room1 = new Room();
        room1.setRoomName("XN");
        room1.setRoomNumber("1");
        room1.setDepartment(d1);
        kb001 = plan(7, HealthPlan.EXAM_FEE_CODE, HealthPlan.ServiceType.KHAC, null);
        labPlan = plan(21, "XN-21", HealthPlan.ServiceType.XET_NGHIEM, room1);
        labPlan2 = plan(22, "XN-22", HealthPlan.ServiceType.XET_NGHIEM, room1);
        decoy = plan(R_B, "XN-DECOY", HealthPlan.ServiceType.XET_NGHIEM, room1);      // id trùng id phiếu R_B
        combo = plan(30, "GOI", HealthPlan.ServiceType.DICH_VU, null);
        combo.getHealthPlanDetails().add(new healthPlanDetail(null, combo, labPlan));
        combo.getHealthPlanDetails().add(new healthPlanDetail(null, combo, decoy));

        user(LE_TAN, User.Role.LE_TAN);
        doctor(BS_A, DOC_A, d1);
        doctor(BS_B, DOC_B, d1);
        doctor(BS_C, DOC_C, d2);
        doctor(BS_LAB, DOC_LAB, d1);
        doctor(BS_LAB2, DOC_LAB2, d1);
        user(BN, User.Role.BENH_NHAN);
        user(BN_KHAC, User.Role.BENH_NHAN);
        verifiedLinks.add(P1 + ":" + BN);

        record(R_OPEN, DOC_A, RecordStatus.DANG_KHAM, invoice(labPlan, labPlan2));
        record(R_DONE, DOC_A, RecordStatus.HOAN_THANH, invoice(labPlan));
        record(R_B, DOC_B, RecordStatus.DANG_KHAM, invoice(combo, labPlan2));

        lab(L_NEW, R_OPEN, labPlan, TestStatus.CHO_THUC_HIEN, null).setDiagnosis("ghi chu chi dinh");
        lab(L_RUNNING, R_OPEN, labPlan, TestStatus.DANG_THUC_HIEN, DOC_LAB);
        lab(L_WAIT_RESULT, R_OPEN, labPlan, TestStatus.CHO_KET_QUA, DOC_LAB);
        result(RES_WAIT, L_WAIT_RESULT, DET_WAIT);
        lab(L_DONE, R_DONE, labPlan, TestStatus.HOAN_THANH, DOC_LAB);
        result(RES_DONE, L_DONE, DET_DONE);
        lab(L_FEE, R_OPEN, kb001, TestStatus.CHO_THUC_HIEN, null);
        lab(L_PKG, R_B, labPlan, TestStatus.CHO_THUC_HIEN, null);
        lab(L_DECOY, R_B, labPlan2, TestStatus.CHO_THUC_HIEN, null);

        prescription(PRES_OPEN, R_OPEN, PD_OPEN);
        prescription(PRES_DONE, R_DONE, PD_DONE);

        when(userRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(users.get(inv.<Integer>getArgument(0))));
        when(userService.getCurrentUser()).thenAnswer(inv -> actorResolver.currentActor().orElse(null));
        when(recordRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(records.get(inv.<Integer>getArgument(0))));
        stubRowLocks();
        when(recordRepo.existsByPatientIdAndDoctorIdAndStatusIn(anyInt(), anyInt(), any())).thenAnswer(inv -> {
            Collection<RecordStatus> statuses = inv.getArgument(2);
            return records.values().stream().anyMatch(r -> Objects.equals(r.getPatient().getId(), inv.getArgument(0))
                    && r.getDoctor() != null && Objects.equals(r.getDoctor().getId(), inv.getArgument(1))
                    && statuses.contains(r.getStatus()));
        });
        when(medicalRecordService.findById(anyInt())).thenAnswer(inv -> records.get(inv.<Integer>getArgument(0)));
        when(relRepo.existsByPatientIdAndUserIdAndVerifiedTrue(anyInt(), anyInt()))
                .thenAnswer(inv -> verifiedLinks.contains(inv.getArgument(0) + ":" + inv.getArgument(1)));
        when(labRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(labs.get(inv.<Integer>getArgument(0))));
        when(labRepo.findAll()).thenAnswer(inv -> new ArrayList<>(labs.values()));
        when(labRepo.save(any(LabOrder.class))).thenAnswer(inv -> {
            LabOrder l = inv.getArgument(0);
            if (l.getId() == null) l.setId(500 + labs.size());
            labs.put(l.getId(), l);
            return l;
        });
        doAnswer(inv -> labs.remove(inv.<Integer>getArgument(0))).when(labRepo).deleteById(anyInt());
        when(resultRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(results.get(inv.<Integer>getArgument(0))));
        when(resultRepo.save(any(LabResult.class))).thenAnswer(inv -> inv.getArgument(0));
        when(resultDetailRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(resultDetails.get(inv.<Integer>getArgument(0))));
        when(resultDetailRepo.save(any(LabResultDetail.class))).thenAnswer(inv -> inv.getArgument(0));
        when(doctorRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(doctors.get(inv.<Integer>getArgument(0))));
        when(presRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(prescriptions.get(inv.<Integer>getArgument(0))));
        when(presRepo.findByMedicalRecordId(anyInt())).thenAnswer(inv -> prescriptions.values().stream()
                .filter(p -> Objects.equals(p.getMedicalRecord().getId(), inv.getArgument(0))).findFirst());
        when(presRepo.save(any(Prescription.class))).thenAnswer(inv -> inv.getArgument(0));
        when(presDetailRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(presDetails.get(inv.<Integer>getArgument(0))));
        when(presDetailRepo.save(any(PrescriptionDetail.class))).thenAnswer(inv -> inv.getArgument(0));
        when(medicineRepo.findById(anyInt())).thenAnswer(inv -> Optional.of(medicine(inv.getArgument(0))));
        when(healthPlanService.findById(anyInt())).thenAnswer(inv -> {
            int id = inv.getArgument(0);
            return id == 21 ? labPlan : id == 22 ? labPlan2 : id == 30 ? combo : null;
        });
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** Bản giả của RowLocks: định tuyến theo quan hệ đang lưu trong map, "đọc khóa" trả object hiện hành của map. */
    private void stubRowLocks() {
        when(locks.record(anyInt())).thenAnswer(inv -> records.get(inv.<Integer>getArgument(0)));
        when(locks.lab(anyInt())).thenAnswer(inv -> labs.get(inv.<Integer>getArgument(0)));
        when(locks.recordIdOfLab(anyInt())).thenAnswer(inv -> Optional.ofNullable(labs.get(inv.<Integer>getArgument(0)))
                .map(l -> l.getMedicalRecord().getId()));
        when(locks.resultOfLab(anyInt())).thenAnswer(inv -> results.values().stream()
                .filter(r -> Objects.equals(r.getLabOrder().getId(), inv.getArgument(0))).findFirst());
        when(locks.resultDetail(anyInt())).thenAnswer(inv -> resultDetails.get(inv.<Integer>getArgument(0)));
        when(locks.labIdOfResultDetail(anyInt())).thenAnswer(inv -> Optional.ofNullable(resultDetails.get(inv.<Integer>getArgument(0)))
                .map(d -> d.getLabResult().getLabOrder().getId()));
        when(locks.prescription(anyInt())).thenAnswer(inv -> prescriptions.get(inv.<Integer>getArgument(0)));
        when(locks.prescriptionDetail(anyInt())).thenAnswer(inv -> presDetails.get(inv.<Integer>getArgument(0)));
        when(locks.recordIdOfPrescription(anyInt())).thenAnswer(inv -> Optional.ofNullable(prescriptions.get(inv.<Integer>getArgument(0)))
                .map(p -> p.getMedicalRecord().getId()));
        when(locks.recordIdOfPrescriptionDetail(anyInt())).thenAnswer(inv -> Optional.ofNullable(presDetails.get(inv.<Integer>getArgument(0)))
                .map(d -> d.getPrescription().getMedicalRecord().getId()));
        when(locks.prescriptionOfRecord(anyInt())).thenAnswer(inv -> prescriptions.values().stream()
                .filter(p -> Objects.equals(p.getMedicalRecord().getId(), inv.getArgument(0))).findFirst());
        when(locks.invoiceOfRecord(anyInt())).thenAnswer(inv -> Optional.ofNullable(records.get(inv.<Integer>getArgument(0)))
                .map(MedicalRecord::getInvoice));
        // MW-LAB-DUPLICATE-1: đọc khóa mọi chỉ định của phiếu / mọi dòng phí / thành phần gói — bản giả map-backed
        when(locks.labsOfRecord(anyInt())).thenAnswer(inv -> labsOf(inv.getArgument(0)));
        when(locks.invoiceLines(any())).thenAnswer(inv -> records.values().stream().map(MedicalRecord::getInvoice)
                .filter(i -> i != null && Objects.equals(i.getId(), inv.getArgument(0))).findFirst()
                .map(Invoice::getInvoiceDetails).orElse(List.of()));
        when(locks.componentIdsOf(anyInt())).thenAnswer(inv -> componentIds(inv.getArgument(0)));
        when(locks.lockedComponentIdsOf(anyInt())).thenAnswer(inv -> componentIds(inv.getArgument(0)));
        when(labRepo.findByMedicalRecordId(anyInt())).thenAnswer(inv -> labsOf(inv.getArgument(0)));
        // fix1: bản giả InvoiceService.removeInvoiceDetail — bỏ đúng dòng được truyền (so danh tính) khỏi collection của hóa đơn
        doAnswer(inv -> inv.<Invoice>getArgument(0).getInvoiceDetails().removeIf(d -> d == inv.getArgument(1)))
                .when(invoiceService).removeInvoiceDetail(any(), any());
        // LOCK-FIX-2: định tuyến dịch vụ + căn cứ quyền "đọc khóa hiện hành" (mặc định suy từ map; test ghi đè currentXxxBasis)
        currentDoctorBasis.clear();
        currentServiceBasis.clear();
        when(locks.serviceIdOfLab(anyInt())).thenAnswer(inv -> Optional.ofNullable(labs.get(inv.<Integer>getArgument(0)))
                .map(LabOrder::getHealthPlan).map(HealthPlan::getId));
        when(locks.serviceIdOfRecord(anyInt())).thenAnswer(inv -> Optional.ofNullable(records.get(inv.<Integer>getArgument(0)))
                .map(MedicalRecord::getHealthPlan).map(HealthPlan::getId));
        when(locks.doctorBasis(anyInt())).thenAnswer(inv -> Optional.ofNullable(doctorBasisOf(inv.getArgument(0))));
        when(locks.doctorBases(any())).thenAnswer(inv -> {
            Map<Integer, RowLocks.DoctorBasis> bases = new java.util.LinkedHashMap<>();
            for (Integer id : new java.util.TreeSet<Integer>(inv.<java.util.Collection<Integer>>getArgument(0))) {
                RowLocks.DoctorBasis basis = doctorBasisOf(id);
                if (basis != null) bases.put(id, basis);
            }
            return bases;
        });
        when(locks.serviceBasis(anyInt())).thenAnswer(inv -> Optional.ofNullable(serviceBasisOf(inv.getArgument(0))));
    }

    private List<LabOrder> labsOf(Integer recordId) {
        return labs.values().stream().filter(l -> Objects.equals(l.getMedicalRecord().getId(), recordId))
                .sorted(java.util.Comparator.comparing(LabOrder::getId)).toList();
    }

    private List<Integer> componentIds(Integer planId) {
        return Objects.equals(planId, 30) ? combo.getHealthPlanDetails().stream().map(d -> d.getServiceDetail().getId()).toList() : List.of();
    }

    /** LOCK-FIX-2: "giá trị hiện hành trong DB" của căn cứ quyền; rỗng = giống quan hệ đã nạp. */
    final Map<Integer, RowLocks.DoctorBasis> currentDoctorBasis = new HashMap<>();
    final Map<Integer, RowLocks.ServiceBasis> currentServiceBasis = new HashMap<>();

    private RowLocks.DoctorBasis doctorBasisOf(Integer id) {
        if (currentDoctorBasis.containsKey(id)) return currentDoctorBasis.get(id);
        Doctor d = doctors.get(id);
        return d == null ? null : new RowLocks.DoctorBasis(id, d.getDepartment() == null ? null : d.getDepartment().getId(),
                Boolean.TRUE.equals(d.getStatus()));
    }

    private RowLocks.ServiceBasis serviceBasisOf(Integer id) {
        if (currentServiceBasis.containsKey(id)) return currentServiceBasis.get(id);
        HealthPlan p = Map.of(7, kb001, 21, labPlan, 22, labPlan2, R_B, decoy, 30, combo).get(id);
        if (p == null) return null;
        Room room = p.getRoom();
        return new RowLocks.ServiceBasis(id, HealthPlan.isExamFee(p), room == null ? null : room.getRoomId(),
                room == null || room.getDepartment() == null ? null : room.getDepartment().getId());
    }

    // ---------------- fixture ----------------

    private static HealthPlan plan(int id, String code, HealthPlan.ServiceType type, Room room) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setCode(code);
        plan.setName("Dich vu " + code);
        plan.setType(type);
        plan.setPrice(new BigDecimal("50000"));
        plan.setRoom(room);
        return plan;
    }

    private User user(int id, User.Role role) {
        User u = User.builder().id(id).email("u" + id + "@pk-local.test").role(role).build();
        u.setStatus(true);
        users.put(id, u);
        return u;
    }

    private void doctor(int userId, int doctorId, Department department) {
        User u = user(userId, User.Role.BAC_SI);
        Doctor d = new Doctor();
        d.setId(doctorId);
        d.setFullName("BS " + doctorId);
        d.setDepartment(department);
        d.setStatus(true);
        d.setUser(u);
        u.setDoctor(d);
        doctors.put(doctorId, d);
    }

    private Invoice invoice(HealthPlan... plans) {
        Invoice invoice = new Invoice();
        for (HealthPlan p : plans) {
            InvoiceDetail detail = new InvoiceDetail();
            detail.setHealthPlan(p);
            detail.setInvoice(invoice);
            invoice.getInvoiceDetails().add(detail);
        }
        return invoice;
    }

    private void record(int id, int doctorId, RecordStatus status, Invoice invoice) {
        Patient p = new Patient();
        p.setId(P1);
        MedicalRecord r = new MedicalRecord();
        r.setId(id);
        r.setCode("PK" + id);
        r.setPatient(p);
        r.setDoctor(doctors.get(doctorId));
        r.setStatus(status);
        r.setHealthPlan(kb001);
        invoice.setId(5000 + id);
        r.setInvoice(invoice);
        records.put(id, r);
    }

    private LabOrder lab(int id, int recordId, HealthPlan plan, TestStatus st, Integer performer) {
        LabOrder l = new LabOrder();
        l.setId(id);
        l.setCode("XN" + id);
        l.setMedicalRecord(records.get(recordId));
        l.setHealthPlan(plan);
        l.setStatus(st);
        l.setPerformingDoctor(performer == null ? null : doctors.get(performer));
        labs.put(id, l);
        return l;
    }

    private void result(int id, int labId, int detailId) {
        LabResult res = new LabResult();
        res.setId(id);
        res.setLabOrder(labs.get(labId));
        res.setSummary("ket qua " + id);
        LabResultDetail detail = new LabResultDetail();
        detail.setId(detailId);
        detail.setLabResult(res);
        detail.setName("Chi so");
        detail.setRange("1-5");
        detail.setValue("2");
        res.getLabResultDetails().add(detail);
        labs.get(labId).setLabResult(res);
        results.put(id, res);
        resultDetails.put(detailId, detail);
    }

    private static Medicine medicine(int id) {
        Medicine m = new Medicine();
        m.setId(id);
        m.setName("Thuoc " + id);
        return m;
    }

    private void prescription(int id, int recordId, int detailId) {
        Prescription pres = new Prescription();
        pres.setId(id);
        pres.setMedicalRecord(records.get(recordId));
        pres.setGeneralInstructions("dan do " + id);
        PrescriptionDetail detail = new PrescriptionDetail();
        detail.setId(detailId);
        detail.setPrescription(pres);
        detail.setMedicine(medicine(1));
        detail.setQuantity(1);
        pres.getPrescriptionDetails().add(detail);
        prescriptions.put(id, pres);
        presDetails.put(detailId, detail);
    }

    static String token(int userId, String role) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(String.valueOf(userId)).claim("role", role)
                .expirationTime(new Date(System.currentTimeMillis() + 600_000)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        return jwt.serialize();
    }

    private ResultActions as(Integer actorId, HttpMethod method, String url, String body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, url);
        if (actorId != null) builder.header("Authorization", "Bearer " + token(actorId, users.get(actorId).getRole().name()));
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(builder);
    }

    private void expectError(ResultActions actions, ErrorCode code) throws Exception {
        actions.andExpect(status().is(code.getHttpStatus().value())).andExpect(jsonPath("$.data").value(code.getCode()));
    }

    private void assertNoLabWrite() {
        verify(labRepo, never()).save(any());
        verify(labRepo, never()).deleteById(anyInt());
        verify(resultRepo, never()).save(any());
        verify(resultDetailRepo, never()).save(any());
        verifyNoInteractions(labProcessingService);
    }

    // ================= đọc chỉ định / kết quả =================

    @Test
    void labReadIsProjectedPerReader() throws Exception {
        for (int clinician : new int[]{BS_A, BS_LAB}) {
            as(clinician, HttpMethod.GET, "/api/lab-orders/" + L_NEW, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.diagnosis").value("ghi chu chi dinh"));
        }
        for (int reader : new int[]{LE_TAN, BN}) {
            as(reader, HttpMethod.GET, "/api/lab-orders/" + L_NEW, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.diagnosis").value(nullValue()));
            as(reader, HttpMethod.GET, "/api/lab-orders/" + L_WAIT_RESULT, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.labResultResponse").value(nullValue()));   // kết quả chưa công bố
            as(reader, HttpMethod.GET, "/api/lab-orders/" + L_DONE, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.labResultResponse.id").value(RES_DONE));
        }
        as(BS_LAB, HttpMethod.GET, "/api/lab-orders/" + L_WAIT_RESULT, null)
                .andExpect(jsonPath("$.data.labResultResponse.id").value(RES_WAIT));
        expectError(as(BS_C, HttpMethod.GET, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_FORBIDDEN);
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_NOT_FOUND);
        expectError(as(BS_C, HttpMethod.GET, "/api/lab-orders/" + L_NEW + "/params", null), ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.GET, "/api/lab-orders", null), ErrorCode.LAB_FORBIDDEN);
        as(LE_TAN, HttpMethod.GET, "/api/lab-orders", null).andExpect(status().isOk());
        assertNoLabWrite();
    }

    @Test
    void processingGetNoLongerClaimsTheLab() throws Exception {
        as(BS_LAB, HttpMethod.GET, "/api/lab-orders/processing/" + L_NEW, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CHO_THUC_HIEN"));
        assertThat(labs.get(L_NEW).getPerformingDoctor()).isNull();
        assertNoLabWrite();
    }

    @Test
    void resultDetailsArePublishedOnlyWhenLabCompleted() throws Exception {
        expectError(as(BN, HttpMethod.GET, "/api/lab-results/" + RES_WAIT + "/details", null), ErrorCode.LAB_NOT_FOUND);
        expectError(as(LE_TAN, HttpMethod.GET, "/api/lab-results/" + RES_WAIT + "/details", null), ErrorCode.LAB_NOT_FOUND);
        as(BS_LAB, HttpMethod.GET, "/api/lab-results/" + RES_WAIT + "/details", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(DET_WAIT));
        as(BN, HttpMethod.GET, "/api/lab-results/" + RES_DONE + "/details", null).andExpect(status().isOk());
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/lab-results/" + RES_DONE + "/details", null), ErrorCode.LAB_NOT_FOUND);
    }

    // ================= bác sĩ thực hiện =================

    @Test
    void acceptIsAnExplicitClaimAndSecondPerformerIsRejected() throws Exception {
        as(BS_LAB, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DANG_THUC_HIEN"));
        assertThat(labs.get(L_NEW).getPerformingDoctor().getId()).isEqualTo(DOC_LAB);
        expectError(as(BS_LAB2, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.LAB_TAKEN);
        as(BS_LAB, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null).andExpect(status().isOk());
        verify(labRepo, times(1)).save(any());
    }

    @Test
    void acceptRejectsOtherDepartmentFeeLineAndCompletedRecord() throws Exception {
        expectError(as(BS_C, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.LAB_FORBIDDEN);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_LAB, HttpMethod.POST, "/api/lab-orders/" + L_FEE + "/accept", null), ErrorCode.LAB_STATE);
        lab(8, R_DONE, labPlan, TestStatus.CHO_THUC_HIEN, null);
        expectError(as(BS_LAB, HttpMethod.POST, "/api/lab-orders/8/accept", null), ErrorCode.MR_COMPLETED);
        assertNoLabWrite();
    }

    @Test
    void statusTransitionsFollowTheExistingWorkflowOnly() throws Exception {
        expectError(as(BS_LAB2, HttpMethod.PUT, "/api/lab-orders/status",
                "{\"id\":" + L_RUNNING + ",\"status\":\"CHO_KET_QUA\"}"), ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/status",
                "{\"id\":" + L_RUNNING + ",\"status\":\"HOAN_THANH\"}"), ErrorCode.LAB_STATE);
        expectError(as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/status",
                "{\"id\":" + L_WAIT_RESULT + ",\"status\":\"CHO_THUC_HIEN\"}"), ErrorCode.LAB_STATE);
        expectError(as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/status",
                "{\"id\":" + L_DONE + ",\"status\":\"CHO_KET_QUA\"}"), ErrorCode.MR_COMPLETED);
        assertNoLabWrite();

        as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/status", "{\"id\":" + L_RUNNING + ",\"status\":\"CHO_KET_QUA\"}")
                .andExpect(status().isOk());
        verify(labProcessingService).processUpdateStatusLab(L_RUNNING, TestStatus.CHO_KET_QUA);
        as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/status", "{\"id\":" + L_WAIT_RESULT + ",\"status\":\"HOAN_THANH\"}")
                .andExpect(status().isOk());
        assertThat(labs.get(L_WAIT_RESULT).getStatus()).isEqualTo(TestStatus.HOAN_THANH);
    }

    @Test
    void completeAndResultWritersRequireThePerformerAndAResult() throws Exception {
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders/complete", "{\"labOrderId\":" + L_WAIT_RESULT + "}"),
                ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/complete", "{\"labOrderId\":" + L_RUNNING + "}"),
                ErrorCode.LAB_STATE);
        expectError(as(BS_LAB, HttpMethod.POST, "/api/lab-results", "{\"labOrderId\":" + L_WAIT_RESULT + "}"),
                ErrorCode.LAB_RESULT_EXISTS);
        expectError(as(BS_LAB2, HttpMethod.PUT, "/api/lab-results/details", "{\"id\":" + DET_WAIT + ",\"value\":\"3\"}"),
                ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_LAB, HttpMethod.PUT, "/api/lab-results/details", "{\"id\":" + DET_DONE + ",\"value\":\"9\"}"),
                ErrorCode.MR_COMPLETED);                                       // phiếu cha đã hoàn tất: không sửa ngầm
        assertNoLabWrite();
        assertThat(resultDetails.get(DET_DONE).getValue()).isEqualTo("2");

        as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/complete", "{\"labOrderId\":" + L_WAIT_RESULT + "}").andExpect(status().isOk());
        verify(labProcessingService).completeLabOrder(any(ParamRequest.class));
        as(BS_LAB, HttpMethod.PUT, "/api/lab-results/details", "{\"id\":" + DET_WAIT + ",\"value\":\"9\"}").andExpect(status().isOk());
        assertThat(resultDetails.get(DET_WAIT).getValue()).isEqualTo("9");
        assertThat(resultDetails.get(DET_WAIT).getRangeStatus()).isEqualTo(LabResultDetail.RangeStatus.CAO);
    }

    @Test
    void createResultIgnoresClientIdAndBindsToTheLockedLab() throws Exception {
        as(BS_LAB, HttpMethod.POST, "/api/lab-results",
                "{\"id\":" + RES_DONE + ",\"labOrderId\":" + L_RUNNING + ",\"summary\":\"moi\"}").andExpect(status().isOk());
        ArgumentCaptor<LabResult> saved = ArgumentCaptor.forClass(LabResult.class);
        verify(resultRepo).save(saved.capture());
        assertThat(saved.getValue().getId()).isNull();
        assertThat(saved.getValue().getLabOrder().getId()).isEqualTo(L_RUNNING);
        assertThat(results.get(RES_DONE).getSummary()).isEqualTo("ket qua " + RES_DONE);
    }

    // ================= bác sĩ khám: chỉ định =================

    @Test
    void examDoctorCreatesLabOnlyOnOwnWritableRecordAndPerformerIsNotTakenFromClient() throws Exception {
        expectError(as(BS_B, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":21}"),
                ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_DONE + ",\"healthPlanId\":21}"),
                ErrorCode.MR_COMPLETED);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":21}"),
                ErrorCode.MR_FORBIDDEN);
        assertNoLabWrite();

        // MW-LAB-DUPLICATE-1: R_OPEN đã có chỉ định cho dịch vụ 21 → dùng dịch vụ 22 (chưa có chỉ định) cho nhánh tạo thành công
        as(BS_A, HttpMethod.POST, "/api/lab-orders",
                "{\"id\":" + L_DONE + ",\"recordId\":" + R_OPEN + ",\"healthPlanId\":22,\"performingDoctorId\":" + DOC_C + "}")
                .andExpect(status().isOk());
        ArgumentCaptor<LabOrder> saved = ArgumentCaptor.forClass(LabOrder.class);
        verify(labRepo).save(saved.capture());
        assertThat(saved.getValue().getId()).isNotEqualTo(L_DONE);
        assertThat(saved.getValue().getPerformingDoctor()).isNull();
        assertThat(saved.getValue().getMedicalRecord().getId()).isEqualTo(R_OPEN);
        assertThat(labs.get(L_DONE).getMedicalRecord().getId()).isEqualTo(R_DONE);
    }

    /**
     * LOCK-FIX-1: tạo/xóa chỉ định đổi tổng hóa đơn của phiếu → khóa hóa đơn tường minh SAU khóa phiếu (và chỉ định) và
     * TRƯỚC lần ghi; bị từ chối thì không khóa hóa đơn. Chỉ kiểm thứ tự gọi trên bản giả RowLocks, không chứng minh khóa MySQL.
     */
    @Test
    void labWritersLockTheInvoiceAfterTheRecordAndBeforeChangingTotals() throws Exception {
        expectError(as(BS_B, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":21}"),
                ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_RUNNING, null), ErrorCode.LAB_STATE);
        verify(locks, never()).invoiceOfRecord(anyInt());

        as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}")
                .andExpect(status().isOk());
        InOrder create = inOrder(locks, labRepo);
        create.verify(locks).record(R_OPEN);
        create.verify(locks).labsOfRecord(R_OPEN);       // MW-LAB-DUPLICATE-1: kiểm trùng sau khóa phiếu, trước khóa hóa đơn
        create.verify(locks).invoiceOfRecord(R_OPEN);
        create.verify(labRepo).save(any(LabOrder.class));

        clearInvocations(locks, labRepo);
        // MW-LAB-DUPLICATE-1: xóa cần đối soát đúng một chỉ định ↔ một dòng phí → bỏ hai chỉ định cùng dịch vụ 21 còn lại của fixture
        labs.remove(L_RUNNING);
        labs.remove(L_WAIT_RESULT);
        as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null).andExpect(status().isNoContent());
        InOrder delete = inOrder(locks, labRepo);
        delete.verify(locks).record(R_OPEN);
        delete.verify(locks).lab(L_NEW);
        delete.verify(locks).labsOfRecord(R_OPEN);
        delete.verify(locks).invoiceOfRecord(R_OPEN);
        delete.verify(locks).invoiceLines(5000 + R_OPEN);
        delete.verify(labRepo).deleteById(L_NEW);
    }

    @Test
    void deleteUsesTheStoredParentAndPackageRuleComparesServiceIds() throws Exception {
        expectError(as(BS_LAB, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null), ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_RUNNING, null), ErrorCode.LAB_STATE);
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_FEE, null), ErrorCode.LAB_PACKAGE_ITEM);
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_PKG, null), ErrorCode.MR_FORBIDDEN);   // phiếu của BS_B
        expectError(as(BS_B, HttpMethod.DELETE, "/api/lab-orders/" + L_PKG, null), ErrorCode.LAB_PACKAGE_ITEM);
        verify(labRepo, never()).deleteById(anyInt());

        // dịch vụ không thuộc gói được xóa dù gói chứa thành phần có id trùng id phiếu (lỗi so sai đối tượng cũ)
        as(BS_B, HttpMethod.DELETE, "/api/lab-orders/" + L_DECOY, null).andExpect(status().isNoContent());
        verify(labRepo).deleteById(L_DECOY);
        // MW-LAB-DUPLICATE-1: R_OPEN có ba chỉ định cùng dịch vụ 21 (dữ liệu trùng) → xóa mơ hồ bị từ chối, không ghi gì
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_UNRECONCILED);
        verify(labRepo, never()).deleteById(L_NEW);
        assertThat(records.get(R_OPEN).getInvoice().getInvoiceDetails()).hasSize(2);
        labs.remove(L_RUNNING);
        labs.remove(L_WAIT_RESULT);
        as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null).andExpect(status().isNoContent());
        verify(labRepo).deleteById(L_NEW);
        assertThat(records.get(R_OPEN).getInvoice().getInvoiceDetails()).extracting(d -> d.getHealthPlan().getId()).containsExactly(22);
    }

    @Test
    void performerChangeChecksDoctorDepartmentAndState() throws Exception {
        expectError(as(BS_C, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB2 + "}"),
                ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_C + "}"),
                ErrorCode.MR_DOCTOR_DEPARTMENT);
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_RUNNING + ",\"performingDoctorId\":" + DOC_LAB2 + "}"),
                ErrorCode.LAB_STATE);
        assertNoLabWrite();
        as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB2 + "}")
                .andExpect(status().isOk());
        assertThat(labs.get(L_NEW).getPerformingDoctor().getId()).isEqualTo(DOC_LAB2);
    }

    // ---------------- LOCK-FIX-2: căn cứ quyền theo khoa đã khóa ----------------

    /**
     * Nhận chỉ định chưa có người thực hiện quyết định theo căn cứ khoa ĐÃ KHÓA, không theo phòng/khoa của quan hệ đã nạp:
     * phòng dịch vụ đã sang Khoa 2 → bác sĩ Khoa 1 bị từ chối, không ghi; bác sĩ C (quan hệ đã nạp: Khoa 2) nhận được
     * (đối chứng). Thứ tự: định tuyến → bác sĩ → dịch vụ → phiếu → chỉ định.
     */
    @Test
    void acceptDecidesOnTheLockedDepartmentBasisInLockOrder() throws Exception {
        currentServiceBasis.put(21, new RowLocks.ServiceBasis(21, false, 601, 2));
        expectError(as(BS_LAB, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.LAB_FORBIDDEN);
        assertNoLabWrite();
        assertThat(labs.get(L_NEW).getPerformingDoctor()).isNull();

        clearInvocations(locks);
        as(BS_C, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null).andExpect(status().isOk());
        assertThat(labs.get(L_NEW).getPerformingDoctor().getId()).isEqualTo(DOC_C);
        InOrder order = inOrder(locks);
        order.verify(locks).serviceIdOfLab(L_NEW);
        order.verify(locks).doctorBasis(DOC_C);
        order.verify(locks).serviceBasis(21);
        order.verify(locks).record(R_OPEN);
        order.verify(locks).lab(L_NEW);
    }

    @Test
    void acceptRejectsAPerformerWhoseLockedDepartmentOrStatusChanged() throws Exception {
        currentDoctorBasis.put(DOC_LAB, new RowLocks.DoctorBasis(DOC_LAB, 2, true));
        expectError(as(BS_LAB, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.LAB_FORBIDDEN);
        currentDoctorBasis.put(DOC_LAB2, new RowLocks.DoctorBasis(DOC_LAB2, 1, false));
        expectError(as(BS_LAB2, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.LAB_FORBIDDEN);
        assertNoLabWrite();
    }

    /** Dịch vụ của chỉ định khác lúc định tuyến → 409, không khóa căn cứ của dịch vụ mới, không ghi. */
    @Test
    void acceptRejectsAServiceChangedAfterRouting() throws Exception {
        when(locks.serviceIdOfLab(L_NEW)).thenReturn(Optional.of(22));
        expectError(as(BS_LAB, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.MR_SCOPE_CHANGED);
        verify(locks, never()).serviceBasis(21);
        assertNoLabWrite();
    }

    /** Đổi người thực hiện: căn cứ của người thao tác và người đích đọc khóa (id tăng dần) trước phiếu; khoa đích theo căn cứ. */
    @Test
    void performerChangeChecksTheLockedBasesOfActorAndTarget() throws Exception {
        currentDoctorBasis.put(DOC_LAB2, new RowLocks.DoctorBasis(DOC_LAB2, 2, true));
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB2 + "}"),
                ErrorCode.MR_DOCTOR_DEPARTMENT);
        currentDoctorBasis.put(DOC_LAB2, new RowLocks.DoctorBasis(DOC_LAB2, 1, false));
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB2 + "}"),
                ErrorCode.MR_DOCTOR_INVALID);
        assertNoLabWrite();

        currentDoctorBasis.put(DOC_C, new RowLocks.DoctorBasis(DOC_C, 1, true));   // quan hệ đã nạp: Khoa 2
        clearInvocations(locks);
        as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_C + "}")
                .andExpect(status().isOk());
        assertThat(labs.get(L_NEW).getPerformingDoctor().getId()).isEqualTo(DOC_C);
        InOrder order = inOrder(locks);
        order.verify(locks).doctorBases(argThat(ids -> ids.containsAll(List.of(DOC_A, DOC_C)) && ids.size() == 2));
        order.verify(locks).serviceBasis(21);
        order.verify(locks).record(R_OPEN);
        order.verify(locks).lab(L_NEW);
    }

    // ---------------- LOCK-FIX-3: trạng thái bác sĩ từ căn cứ đã khóa ----------------

    /** Tạo chỉ định: entity active nhưng căn cứ hiện hành inactive/thiếu → từ chối trước khóa phiếu/hóa đơn và trước ghi. */
    @Test
    void labCreateRejectsAnActorWhoseLockedStatusIsInactiveOrMissing() throws Exception {
        currentDoctorBasis.put(DOC_A, new RowLocks.DoctorBasis(DOC_A, 1, false));
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":21}"),
                ErrorCode.MR_FORBIDDEN);
        currentDoctorBasis.put(DOC_A, null);                                            // dòng bác sĩ không còn
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":21}"),
                ErrorCode.MR_FORBIDDEN);
        verify(locks, never()).record(anyInt());
        verify(locks, never()).invoiceOfRecord(anyInt());
        assertNoLabWrite();
        // đối chứng: entity cũ inactive nhưng căn cứ hiện hành active → tạo được
        doctors.get(DOC_A).setStatus(false);
        currentDoctorBasis.put(DOC_A, new RowLocks.DoctorBasis(DOC_A, 1, true));
        as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}").andExpect(status().isOk());
    }

    /** Đổi người thực hiện: bác sĩ khám ĐƯỢC PHÂN CÔNG nhưng căn cứ inactive → từ chối, kể cả nhánh không đổi gì (no-op). */
    @Test
    void performerChangeRejectsAnAssignedActorWhoseLockedStatusIsInactive() throws Exception {
        currentDoctorBasis.put(DOC_A, new RowLocks.DoctorBasis(DOC_A, 1, false));
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB2 + "}"),
                ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + "}"), ErrorCode.LAB_FORBIDDEN);
        currentDoctorBasis.put(DOC_A, null);
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB2 + "}"),
                ErrorCode.LAB_FORBIDDEN);
        assertNoLabWrite();
        assertThat(labs.get(L_NEW).getPerformingDoctor()).isNull();
    }

    /** Người đích: entity cũ inactive nhưng căn cứ active → được; tài khoản đích bị khóa → vẫn MR_DOCTOR_INVALID. */
    @Test
    void performerChangeUsesTheLockedStatusOfTheTargetNotTheLoadedEntity() throws Exception {
        users.get(BS_LAB).setStatus(false);
        expectError(as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB + "}"),
                ErrorCode.MR_DOCTOR_INVALID);
        assertNoLabWrite();
        doctors.get(DOC_LAB2).setStatus(false);                                          // entity cũ
        currentDoctorBasis.put(DOC_LAB2, new RowLocks.DoctorBasis(DOC_LAB2, 1, true));   // hiện hành
        as(BS_A, HttpMethod.PUT, "/api/lab-orders", "{\"id\":" + L_NEW + ",\"performingDoctorId\":" + DOC_LAB2 + "}")
                .andExpect(status().isOk());
        assertThat(labs.get(L_NEW).getPerformingDoctor().getId()).isEqualTo(DOC_LAB2);
    }

    /** Nhận chỉ định: trạng thái của người nhận theo căn cứ (entity cũ inactive nhưng căn cứ active → nhận được). */
    @Test
    void acceptUsesTheLockedStatusOfTheActingDoctor() throws Exception {
        doctors.get(DOC_LAB).setStatus(false);
        currentDoctorBasis.put(DOC_LAB, new RowLocks.DoctorBasis(DOC_LAB, 1, true));
        as(BS_LAB, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null).andExpect(status().isOk());
        assertThat(labs.get(L_NEW).getPerformingDoctor().getId()).isEqualTo(DOC_LAB);
    }

    /** Tạo chỉ định chèn khóa ngoại tới bác sĩ của phiếu và dịch vụ → khóa căn cứ đó TRƯỚC phiếu (không lấy khóa FK sau phiếu). */
    @Test
    void labCreateLocksDoctorAndServiceBeforeTheRecordAndInvoice() throws Exception {
        as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}")
                .andExpect(status().isOk());
        InOrder order = inOrder(locks, labRepo);
        order.verify(locks).doctorBasis(DOC_A);
        order.verify(locks).serviceBasis(22);
        order.verify(locks).lockedComponentIdsOf(22);    // MW-LAB-DUPLICATE-1: thành phần của dịch vụ chọn, trước khóa phiếu
        order.verify(locks).record(R_OPEN);
        order.verify(locks).labsOfRecord(R_OPEN);
        order.verify(locks).invoiceOfRecord(R_OPEN);
        order.verify(labRepo).save(any(LabOrder.class));
    }

    // ---------------- MW-LAB-DUPLICATE-1: tối đa một chỉ định cho một dịch vụ trên một phiếu ----------------

    private void assertNoChargeOrLabWrite() {
        assertNoLabWrite();
        verify(invoiceService, never()).buildInvoiceDetail(any(), any(), any(), any(), any(), any());
        verify(invoiceService, never()).updateTotal(any(), any());
        verify(locks, never()).invoiceOfRecord(anyInt());
    }

    /** Mọi trạng thái (kể cả HOAN_THANH, HUY_BO) đều chặn tạo lại cùng dịch vụ trên cùng phiếu. */
    @Test
    void createIsRejectedForEveryExistingStatusOfTheSameService() throws Exception {
        for (TestStatus status : TestStatus.values()) {
            labs.keySet().removeIf(key -> key >= 900);
            lab(900, R_OPEN, labPlan2, status, null);
            clearInvocations(locks, labRepo, invoiceService);
            expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}"),
                    ErrorCode.LAB_DUPLICATE);
            assertNoChargeOrLabWrite();
        }
    }

    @Test
    void anotherServiceOnTheSameRecordStillCreatesAndChargesOnce() throws Exception {
        // R_OPEN đã có bốn chỉ định (dịch vụ 21 ×3 và phí khám) nhưng chưa có dịch vụ 22 → tạo được, đúng một dòng phí
        as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}").andExpect(status().isOk());
        verify(labRepo, times(1)).save(any());
        verify(invoiceService, times(1)).buildInvoiceDetail(any(), eq(22), any(), any(), any(), any());
        verify(invoiceService, times(1)).updateTotal(any(), any());
    }

    /** Hai yêu cầu nối tiếp cùng phiếu–dịch vụ (mô phỏng yêu cầu thứ hai đã chờ khóa phiếu): một tạo được, một 409. */
    @Test
    void secondRequestForTheSameRecordAndServiceSeesTheFirstAndIsRejected() throws Exception {
        as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}").andExpect(status().isOk());
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}"),
                ErrorCode.LAB_DUPLICATE);
        assertThat(labs.values()).filteredOn(l -> l.getMedicalRecord().getId() == R_OPEN && l.getHealthPlan().getId() == 22).hasSize(1);
        verify(labRepo, times(1)).save(any());
        verify(invoiceService, times(1)).buildInvoiceDetail(any(), eq(22), any(), any(), any(), any());
        verify(invoiceService, times(1)).updateTotal(any(), any());
    }

    /** Thêm lẻ dịch vụ đã là thành phần của gói trên phiếu (R_B: chỉ định 21 do gói tạo) → 409. */
    @Test
    void singleServiceAlreadyPartOfThePackageIsRejected() throws Exception {
        expectError(as(BS_B, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_B + ",\"healthPlanId\":21}"),
                ErrorCode.LAB_DUPLICATE);
        assertNoChargeOrLabWrite();
    }

    /** Gói được thêm thủ công: trùng một thành phần với chỉ định đã có, hoặc thành phần lặp trong yêu cầu → 409; tập rời nhau vẫn tạo được. */
    @Test
    void manuallyAddedPackageChecksTheWholeComponentSet() throws Exception {
        // thành phần của gói 30 = {21, R_B}; R_OPEN đã có chỉ định 21
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":30}"),
                ErrorCode.LAB_DUPLICATE);
        // thành phần lặp trong chính yêu cầu
        when(locks.lockedComponentIdsOf(30)).thenReturn(List.of(22, 22));
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":30}"),
                ErrorCode.LAB_DUPLICATE);
        // gói tự chứa chính nó
        when(locks.lockedComponentIdsOf(30)).thenReturn(List.of(30));
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":30}"),
                ErrorCode.LAB_DUPLICATE);
        assertNoChargeOrLabWrite();
        // tập rời nhau → qua kiểm trùng, tạo chỉ định cho chính gói như luồng cũ
        combo.setRoom(labPlan.getRoom());
        when(locks.lockedComponentIdsOf(30)).thenReturn(List.of(22));
        as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":30}").andExpect(status().isOk());
        verify(invoiceService, times(1)).buildInvoiceDetail(any(), eq(30), any(), any(), any(), any());
        // sau đó thêm lẻ thành phần 22 của gói vừa thêm → 409 (chỉ định của gói là gói; thành phần của nó đọc qua danh mục)
        when(locks.componentIdsOf(30)).thenReturn(List.of(22));
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":22}"),
                ErrorCode.LAB_DUPLICATE);
    }

    /** Gói/dịch vụ gốc của phiếu (không có chỉ định riêng cho chính gói) cũng chặn thêm lại chính gói đó. */
    @Test
    void theRootServiceOfTheRecordCannotBeAddedAgain() throws Exception {
        records.get(R_OPEN).setHealthPlan(combo);
        when(locks.lockedComponentIdsOf(30)).thenReturn(List.of());
        expectError(as(BS_A, HttpMethod.POST, "/api/lab-orders", "{\"recordId\":" + R_OPEN + ",\"healthPlanId\":30}"),
                ErrorCode.LAB_DUPLICATE);
        assertNoChargeOrLabWrite();
    }

    // ---------------- MW-LAB-DUPLICATE-1: xóa chỉ định chỉ khi đối soát được đúng một dòng phí chưa thu ----------------

    private InvoiceDetail lineOf(int recordId, HealthPlan plan) {
        return records.get(recordId).getInvoice().getInvoiceDetails().stream()
                .filter(d -> d.getHealthPlan().getId().equals(plan.getId())).findFirst().orElseThrow();
    }

    private void leaveOnlyLab(int keepLabId) {
        labs.keySet().removeIf(key -> key != keepLabId && labs.get(key).getMedicalRecord().getId() == R_OPEN
                && labs.get(key).getHealthPlan().getId() == 21);
    }

    @Test
    void deleteIsRejectedWithoutWritesWhenTheLineIsPaidOrPartiallyPaidOrAmbiguous() throws Exception {
        leaveOnlyLab(L_NEW);
        InvoiceDetail line = lineOf(R_OPEN, labPlan);
        line.setFee(new BigDecimal("50000"));
        labs.get(L_NEW).setPrice(new BigDecimal("50000"));
        records.get(R_OPEN).getInvoice().setTotalAmount(new BigDecimal("50000"));
        lineOf(R_OPEN, labPlan2).setFee(BigDecimal.ZERO);

        line.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        line.setPaidAmount(new BigDecimal("50000"));
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_PAID);
        line.setStatus(InvoiceDetail.Status.THANH_TOAN_MOT_PHAN);
        line.setPaidAmount(new BigDecimal("20000"));
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_PAID);

        line.setStatus(InvoiceDetail.Status.CHUA_THANH_TOAN);
        line.setPaidAmount(BigDecimal.ZERO);
        InvoiceDetail twin = new InvoiceDetail();              // hai dòng phí cùng dịch vụ: không chọn thay
        twin.setHealthPlan(labPlan);
        twin.setInvoice(records.get(R_OPEN).getInvoice());
        twin.setFee(BigDecimal.ZERO);
        records.get(R_OPEN).getInvoice().getInvoiceDetails().add(twin);
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_UNRECONCILED);

        verify(labRepo, never()).deleteById(anyInt());
        verify(invoiceService, never()).updateTotal(any(), any());
        assertThat(records.get(R_OPEN).getInvoice().getInvoiceDetails()).hasSize(3);
        assertThat(records.get(R_OPEN).getInvoice().getTotalAmount()).isEqualByComparingTo("50000");
    }

    @Test
    void validDeleteRemovesTheOneLineAndSubtractsItsFeeOnce() throws Exception {
        leaveOnlyLab(L_NEW);
        InvoiceDetail line = lineOf(R_OPEN, labPlan);
        line.setFee(new BigDecimal("50000"));
        labs.get(L_NEW).setPrice(new BigDecimal("50000"));
        lineOf(R_OPEN, labPlan2).setFee(new BigDecimal("30000"));
        records.get(R_OPEN).getInvoice().setTotalAmount(new BigDecimal("80000"));

        as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null).andExpect(status().isNoContent());

        verify(labRepo).deleteById(L_NEW);
        verify(invoiceService, times(1)).removeInvoiceDetail(same(records.get(R_OPEN).getInvoice()), same(line));
        verify(invoiceService, times(1)).updateTotal(same(records.get(R_OPEN).getInvoice()), eq(new BigDecimal("-50000")));
        assertThat(records.get(R_OPEN).getInvoice().getInvoiceDetails()).extracting(d -> d.getHealthPlan().getId()).containsExactly(22);
        verify(labRepo, never()).findByMedicalRecordId(anyInt());   // fix1: không đọc lại bằng truy vấn thường
    }

    /**
     * fix1: workflow truyền cho service CHÍNH các bản ghi vừa đọc khóa. Ở đây bản đọc khóa khác với dữ liệu "snapshot"
     * (truy vấn thường của repository và collection của hóa đơn): chỉ định thứ hai / dòng đã thu chỉ có ở bản đọc khóa.
     */
    @Test
    void deleteDecidesOnTheLockedReadsNotOnTheSnapshotQueryOrTheInvoiceCollection() throws Exception {
        leaveOnlyLab(L_NEW);
        InvoiceDetail line = lineOf(R_OPEN, labPlan);
        InvoiceDetail other = lineOf(R_OPEN, labPlan2);
        line.setFee(new BigDecimal("50000"));
        labs.get(L_NEW).setPrice(new BigDecimal("50000"));
        other.setFee(BigDecimal.ZERO);
        records.get(R_OPEN).getInvoice().setTotalAmount(new BigDecimal("50000"));

        // (a) bản đọc khóa thấy chỉ định thứ hai cùng dịch vụ (commit sau snapshot); truy vấn thường chỉ thấy một
        LabOrder twin = new LabOrder();
        twin.setId(999);
        twin.setMedicalRecord(records.get(R_OPEN));
        twin.setHealthPlan(labPlan);
        twin.setStatus(TestStatus.CHO_THUC_HIEN);
        when(locks.labsOfRecord(R_OPEN)).thenReturn(List.of(labs.get(L_NEW), twin));
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_UNRECONCILED);

        // (b) bản đọc khóa thấy dòng phí đã thu (thu sau snapshot); collection của hóa đơn vẫn thấy chưa thu
        when(locks.labsOfRecord(R_OPEN)).thenAnswer(inv -> labsOf(R_OPEN));
        InvoiceDetail paidInLockedRead = new InvoiceDetail();
        paidInLockedRead.setInvoice(records.get(R_OPEN).getInvoice());
        paidInLockedRead.setHealthPlan(labPlan);
        paidInLockedRead.setFee(new BigDecimal("50000"));
        paidInLockedRead.setPaidAmount(new BigDecimal("50000"));
        paidInLockedRead.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        when(locks.invoiceLines(5000 + R_OPEN)).thenReturn(List.of(paidInLockedRead, other));
        expectError(as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null), ErrorCode.LAB_PAID);
        verify(labRepo, never()).deleteById(anyInt());
        verify(invoiceService, never()).removeInvoiceDetail(any(), any());
        verify(invoiceService, never()).updateTotal(any(), any());

        // (c) bản đọc khóa thấy đúng một dòng chưa thu → xóa đúng dòng đó
        when(locks.invoiceLines(5000 + R_OPEN)).thenReturn(List.of(line, other));
        as(BS_A, HttpMethod.DELETE, "/api/lab-orders/" + L_NEW, null).andExpect(status().isNoContent());
        verify(invoiceService, times(1)).removeInvoiceDetail(same(records.get(R_OPEN).getInvoice()), same(line));
        verify(invoiceService, never()).removeInvoiceDetail(any(), same(other));
        verify(labRepo).deleteById(L_NEW);
        verify(labRepo, never()).findByMedicalRecordId(anyInt());
    }

    // ================= đơn thuốc =================

    // ---------------- fix1 #3: hàng đợi xét nghiệm ----------------

    /**
     * Repository trả MỌI chỉ định của khoa (kể cả dòng đã thuộc bác sĩ khác — như query cũ): production phải tự chiếu theo
     * quyền từng dòng, không dựa vào mock che dữ liệu. L_WAIT_RESULT do BS_LAB nhận và có kết quả chưa công bố.
     * Red-before-fix (evidence 00-red-before-fix.log) chạy cùng kịch bản trên query cũ {@code findAllWithPagination}.
     */
    @Test
    void performerQueueDoesNotLeakUnpublishedResultsOfAnotherPerformer() throws Exception {
        org.springframework.data.domain.Page<LabOrder> leaky = new org.springframework.data.domain.PageImpl<>(
                List.of(labs.get(L_NEW), labs.get(L_WAIT_RESULT)), org.springframework.data.domain.PageRequest.of(0, 10), 2);
        when(labRepo.findPerformerQueue(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(leaky);
        String body = as(BS_LAB2, HttpMethod.GET, "/api/lab-orders/doctor", null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("ket qua " + RES_WAIT);
        as(BS_LAB2, HttpMethod.GET, "/api/lab-orders/doctor", null)
                .andExpect(jsonPath("$.data.content[?(@.id==" + L_WAIT_RESULT + ")].labResultResponse")
                        .value(org.hamcrest.Matchers.contains(nullValue())))
                .andExpect(jsonPath("$.data.content[?(@.id==" + L_NEW + ")].diagnosis")
                        .value(org.hamcrest.Matchers.contains("ghi chu chi dinh")));     // chỉ định chưa nhận cùng khoa: đủ thông tin
        // production truyền đúng khoa + bác sĩ để query lọc "chưa nhận hoặc của tôi"
        verify(labRepo, atLeastOnce()).findPerformerQueue(eq(1), eq(DOC_LAB2), any(), any(), any(), any(), any(), any());
        // chi tiết, tra mã phụ và chỉ số cùng kết luận: B không đọc được dữ liệu chưa công bố của A
        expectError(as(BS_LAB2, HttpMethod.GET, "/api/lab-orders/" + L_WAIT_RESULT, null), ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_LAB2, HttpMethod.GET, "/api/lab-orders/" + L_WAIT_RESULT + "/params", null), ErrorCode.LAB_FORBIDDEN);
        expectError(as(BS_LAB2, HttpMethod.GET, "/api/lab-results/" + RES_WAIT + "/details", null), ErrorCode.LAB_FORBIDDEN);
        // người thực hiện thật vẫn thấy kết quả của mình trong hàng đợi
        as(BS_LAB, HttpMethod.GET, "/api/lab-orders/doctor", null)
                .andExpect(jsonPath("$.data.content[?(@.id==" + L_WAIT_RESULT + ")].labResultResponse.id")
                        .value(org.hamcrest.Matchers.contains(RES_WAIT)));
        assertNoLabWrite();
    }

    // ---------------- fix1 #2: định tuyến → khóa phiếu → đọc lại con (thứ tự + tái kiểm; KHÔNG chứng minh MySQL) ----------------

    private LabOrder copyOf(LabOrder l, TestStatus status, Integer performer) {
        LabOrder c = new LabOrder();
        c.setId(l.getId());
        c.setCode(l.getCode());
        c.setMedicalRecord(l.getMedicalRecord());
        c.setHealthPlan(l.getHealthPlan());
        c.setStatus(status);
        c.setPerformingDoctor(performer == null ? null : doctors.get(performer));
        return c;
    }

    /** Bản nạp sẵn (giả lập entity cũ trong persistence context) còn "chưa nhận"; bản đọc khóa đã do BS_LAB nhận. */
    @Test
    void acceptDecidesOnTheLabReadUnderLockNotAPreloadedCopy() throws Exception {
        LabOrder current = labs.get(L_NEW);
        current.setStatus(TestStatus.DANG_THUC_HIEN);
        current.setPerformingDoctor(doctors.get(DOC_LAB));
        when(labRepo.findById(L_NEW)).thenReturn(Optional.of(copyOf(current, TestStatus.CHO_THUC_HIEN, null)));
        expectError(as(BS_LAB2, HttpMethod.POST, "/api/lab-orders/" + L_NEW + "/accept", null), ErrorCode.LAB_TAKEN);
        assertThat(current.getPerformingDoctor().getId()).isEqualTo(DOC_LAB);
        verify(labRepo, never()).save(any());
        verify(labRepo, never()).findById(L_NEW);
        org.mockito.InOrder order = inOrder(locks);
        order.verify(locks).recordIdOfLab(L_NEW);
        order.verify(locks).record(R_OPEN);
        order.verify(locks).lab(L_NEW);
    }

    @Test
    void resultWritersUseTheLockedResultNotTheLoadedAssociation() throws Exception {
        // phiếu kết quả đã được tạo và commit; liên kết ngược trên entity nạp sẵn vẫn null
        LabResult created = new LabResult();
        created.setId(250);
        created.setLabOrder(labs.get(L_RUNNING));
        results.put(250, created);
        assertThat(labs.get(L_RUNNING).getLabResult()).isNull();
        expectError(as(BS_LAB, HttpMethod.POST, "/api/lab-results", "{\"labOrderId\":" + L_RUNNING + "}"), ErrorCode.LAB_RESULT_EXISTS);
        expectError(as(BS_LAB, HttpMethod.PUT, "/api/lab-orders/status",
                "{\"id\":" + L_RUNNING + ",\"status\":\"CHO_KET_QUA\"}"), ErrorCode.LAB_RESULT_EXISTS);
        assertNoLabWrite();
    }

    @Test
    void prescriptionWritersDecideOnLockedRowsNotPreloadedCopies() throws Exception {
        // đơn của phiếu R_B đã được tạo và commit; truy vấn thường (snapshot cũ) chưa thấy
        Prescription createdMeanwhile = new Prescription();
        createdMeanwhile.setId(95);
        createdMeanwhile.setMedicalRecord(records.get(R_B));
        prescriptions.put(95, createdMeanwhile);
        when(presRepo.findByMedicalRecordId(R_B)).thenReturn(Optional.empty());
        expectError(as(BS_B, HttpMethod.POST, "/api/prescriptions", "{\"medicalRecordId\":" + R_B + "}"), ErrorCode.PRES_EXISTS);

        // phiếu R_OPEN vừa được đổi sang BS_B; BS_A (bác sĩ cũ) không còn ghi được đơn dù bản nạp sẵn còn ghi BS_A
        MedicalRecord current = records.get(R_OPEN);
        current.setDoctor(doctors.get(DOC_B));
        expectError(as(BS_A, HttpMethod.PUT, "/api/prescriptions",
                "{\"id\":" + PRES_OPEN + ",\"generalInstructions\":\"sua\"}"), ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.DELETE, "/api/prescriptions/details/" + PD_OPEN, null), ErrorCode.MR_FORBIDDEN);
        verify(presRepo, never()).save(any());
        verify(presDetailRepo, never()).deleteById(anyInt());
        org.mockito.InOrder order = inOrder(locks);
        order.verify(locks).recordIdOfPrescriptionDetail(PD_OPEN);
        order.verify(locks).record(R_OPEN);
        order.verify(locks).prescriptionDetail(PD_OPEN);
    }

    @Test
    void prescriptionReadFollowsRecordProjection() throws Exception {
        as(BS_A, HttpMethod.GET, "/api/prescriptions/medical-record/" + R_OPEN, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(PRES_OPEN));
        // người đọc công bố: phiếu chưa hoàn tất → như chưa có đơn
        as(LE_TAN, HttpMethod.GET, "/api/prescriptions/medical-record/" + R_OPEN, null)
                .andExpect(jsonPath("$.data").value(ErrorCode.MEDICINE_NOT_FOUND.getCode()));
        as(BN, HttpMethod.GET, "/api/prescriptions/medical-record/" + R_DONE, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(PRES_DONE));
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/prescriptions/medical-record/" + R_DONE, null), ErrorCode.MR_NOT_FOUND);
        expectError(as(BS_C, HttpMethod.GET, "/api/prescriptions/medical-record/" + R_OPEN, null), ErrorCode.MR_FORBIDDEN);
    }

    @Test
    void prescriptionWritersTakeParentFromStoredRows() throws Exception {
        // đơn của phiếu đã hoàn tất: medicalRecordId client trỏ phiếu đang mở không mở được quyền sửa
        expectError(as(BS_A, HttpMethod.PUT, "/api/prescriptions",
                "{\"id\":" + PRES_DONE + ",\"medicalRecordId\":" + R_OPEN + ",\"generalInstructions\":\"sua\"}"), ErrorCode.MR_COMPLETED);
        expectError(as(BS_A, HttpMethod.PUT, "/api/prescriptions/details",
                "{\"id\":" + PD_DONE + ",\"prescriptionId\":" + PRES_OPEN + ",\"medicineId\":2,\"quantity\":9}"), ErrorCode.MR_COMPLETED);
        expectError(as(BS_B, HttpMethod.DELETE, "/api/prescriptions/details/" + PD_OPEN, null), ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.POST, "/api/prescriptions", "{\"medicalRecordId\":" + R_OPEN + "}"), ErrorCode.PRES_EXISTS);
        expectError(as(BS_A, HttpMethod.POST, "/api/prescriptions", "{\"medicalRecordId\":" + R_B + "}"), ErrorCode.MR_FORBIDDEN);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/prescriptions", "{\"medicalRecordId\":" + R_B + "}"), ErrorCode.MR_FORBIDDEN);
        verify(presRepo, never()).save(any());
        verify(presDetailRepo, never()).save(any());
        verify(presDetailRepo, never()).deleteById(anyInt());
        assertThat(presDetails.get(PD_DONE).getQuantity()).isEqualTo(1);

        as(BS_B, HttpMethod.POST, "/api/prescriptions", "{\"id\":" + PRES_DONE + ",\"medicalRecordId\":" + R_B + "}")
                .andExpect(status().isOk());
        ArgumentCaptor<Prescription> pres = ArgumentCaptor.forClass(Prescription.class);
        verify(presRepo).save(pres.capture());
        assertThat(pres.getValue().getId()).isNull();
        assertThat(pres.getValue().getMedicalRecord().getId()).isEqualTo(R_B);

        // tạo chi tiết: id client bị bỏ, không chuyển chi tiết của đơn đã hoàn tất
        as(BS_A, HttpMethod.POST, "/api/prescriptions/details",
                "{\"id\":" + PD_DONE + ",\"prescriptionId\":" + PRES_OPEN + ",\"medicineId\":2,\"quantity\":3}").andExpect(status().isOk());
        ArgumentCaptor<PrescriptionDetail> detail = ArgumentCaptor.forClass(PrescriptionDetail.class);
        verify(presDetailRepo).save(detail.capture());
        assertThat(detail.getValue().getId()).isNull();
        assertThat(detail.getValue().getPrescription().getId()).isEqualTo(PRES_OPEN);
        assertThat(presDetails.get(PD_DONE).getPrescription().getId()).isEqualTo(PRES_DONE);

        as(BS_A, HttpMethod.DELETE, "/api/prescriptions/details/" + PD_OPEN, null).andExpect(status().isNoContent());
        verify(presDetailRepo).deleteById(eq(PD_OPEN));
    }
}
