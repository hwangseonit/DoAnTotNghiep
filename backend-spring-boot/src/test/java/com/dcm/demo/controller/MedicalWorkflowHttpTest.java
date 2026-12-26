package com.dcm.demo.controller;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.MedicalMapper;
import com.dcm.demo.mapper.MedicalMapperImpl;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.MedicalRecord.RecordStatus;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.impl.MedicalRecordServiceImpl;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.ExportHtmlService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.InvoiceService;
import com.dcm.demo.service.interfaces.LabOrderService;
import com.dcm.demo.service.interfaces.MedicalRecordService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.ContentVersion;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import com.dcm.demo.service.medical.RowLocks;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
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
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import org.mockito.InOrder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MEDICAL-WORKFLOW-1: HTTP qua security chain thật ({@link SecurityConfig}) tới {@link MedicalController},
 * {@link InvoiceController}, {@link HtmlController}; {@link MedicalRecordWorkflow}, {@link MedicalRecordAccess},
 * {@link MedicalRecordServiceImpl} và {@link MedicalMapperImpl} THẬT. Mock tại repository (dữ liệu giả trong bộ nhớ) và
 * adapter/service ngoài phạm vi (hóa đơn, chỉ định tự động, xuất HTML, websocket). fix1: đọc khóa ({@link RowLocks})
 * là bản giả map-backed — các ca "bản nạp sẵn khác bản khóa" chỉ kiểm thứ tự gọi và việc quyết định dựa trên bản đọc
 * khóa; KHÔNG chứng minh khóa, refresh persistence context, snapshot REPEATABLE_READ hay rollback MySQL (cần IT, chưa chạy).
 */
@SpringJUnitWebConfig(MedicalWorkflowHttpTest.Config.class)
class MedicalWorkflowHttpTest {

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
    @org.springframework.data.web.config.EnableSpringDataWebSupport
    @Import({SecurityConfig.class, MedicalController.class, InvoiceController.class, HtmlController.class,
            GlobalExceptionHandler.class, MedicalRecordAccess.class, MedicalRecordWorkflow.class})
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
        @Bean PatientRepository patientRepository() { return mock(PatientRepository.class); }
        @Bean DoctorRepository doctorRepository() { return mock(DoctorRepository.class); }
        @Bean InvoiceRepository invoiceRepository() { return mock(InvoiceRepository.class); }
        @Bean LabOrderService labOrderService() { return mock(LabOrderService.class); }
        @Bean InvoiceService invoiceService() { return mock(InvoiceService.class); }
        @Bean HealthPlanService healthPlanService() { return mock(HealthPlanService.class); }
        @Bean DoctorService doctorService() { return mock(DoctorService.class); }
        @Bean UserService userService() { return mock(UserService.class); }
        @Bean ExportHtmlService exportHtmlService() { return mock(ExportHtmlService.class); }
        // fix1: đọc khóa thay bằng bản giả map-backed; KHÔNG chứng minh khóa/refresh/snapshot MySQL (cần IT)
        @Bean RowLocks rowLocks() { return mock(RowLocks.class); }
        @Bean MedicalMapper medicalMapper() { return new MedicalMapperImpl(); }
        @Bean
        MedicalRecordService medicalRecordService(MedicalRecordRepository repo, DoctorService doctors, UserService users,
                                                  RelationshipRepository rel, HealthPlanService plans, MedicalMapper mapper,
                                                  InvoiceService invoices, LabOrderRepository labs) {
            return new MedicalRecordServiceImpl(repo, doctors, mock(PatientService.class), users, rel, plans, mapper,
                    mock(SimpMessagingTemplate.class), invoices, mock(InvoiceDetailRepository.class), labs,
                    mock(AppointmentRepository.class));
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired UserRepository userRepo;
    @Autowired BookingActorResolver actorResolver;
    @Autowired MedicalRecordRepository recordRepo;
    @Autowired RelationshipRepository relRepo;
    @Autowired LabOrderRepository labRepo;
    @Autowired PatientRepository patientRepo;
    @Autowired DoctorRepository doctorRepo;
    @Autowired InvoiceRepository invoiceRepo;
    @Autowired LabOrderService labOrderService;
    @Autowired InvoiceService invoiceService;
    @Autowired HealthPlanService healthPlanService;
    @Autowired DoctorService doctorService;
    @Autowired UserService userService;
    @Autowired ExportHtmlService exportHtmlService;
    @Autowired RowLocks locks;
    MockMvc mvc;

    // ---- dữ liệu giả ----
    static final int ADMIN = 1, LE_TAN = 2, BS_A = 3, BS_B = 4, BS_C = 5, BS_OFF = 6, BN = 7, BN_KHAC = 8, LE_TAN_KHOA = 9;
    static final int DOC_A = 30, DOC_B = 40, DOC_C = 50, DOC_OFF = 60;
    static final int P1 = 100, P2 = 101;
    static final int R_DRAFT_A = 1000, R_POOL = 1001, R_DONE_A = 1002, R_ASSIGNED_B = 1003, R_LEGACY = 1004,
            R_LABS = 1005, R_APPT = 1006;

    final Map<Integer, User> users = new HashMap<>();
    final Map<Integer, Doctor> doctors = new HashMap<>();
    final Map<Integer, MedicalRecord> records = new HashMap<>();
    final Map<Integer, Invoice> invoices = new HashMap<>();
    final List<LabOrder> labs = new ArrayList<>();
    final Set<String> verifiedLinks = new HashSet<>();
    final Map<String, List<Patient>> byCccd = new HashMap<>();
    final Map<Integer, Patient> patientsById = new HashMap<>();
    final Map<Integer, HealthPlan> plansById = new HashMap<>();
    Department d1, d2;
    HealthPlan kb001, serviceD1;

    @BeforeEach
    void setUp() {
        reset(userRepo, recordRepo, relRepo, labRepo, patientRepo, doctorRepo, invoiceRepo, labOrderService, invoiceService,
                healthPlanService, doctorService, userService, exportHtmlService, locks);
        patientsById.clear();
        plansById.clear();
        users.clear(); doctors.clear(); records.clear(); invoices.clear(); labs.clear(); verifiedLinks.clear(); byCccd.clear();

        d1 = Department.builder().id(1).name("Khoa 1").build();
        d2 = Department.builder().id(2).name("Khoa 2").build();
        kb001 = plan(7, HealthPlan.EXAM_FEE_CODE, HealthPlan.ServiceType.KHAC, null);
        Room room1 = new Room();
        room1.setRoomName("P");
        room1.setRoomNumber("101");
        room1.setDepartment(d1);
        serviceD1 = plan(20, "CK-1", HealthPlan.ServiceType.CHUYEN_KHOA, room1);

        user(ADMIN, User.Role.ADMIN, true);
        user(LE_TAN, User.Role.LE_TAN, true);
        user(LE_TAN_KHOA, User.Role.LE_TAN, false);
        doctor(BS_A, DOC_A, d1, true);
        doctor(BS_B, DOC_B, d1, true);
        doctor(BS_C, DOC_C, d2, true);
        doctor(BS_OFF, DOC_OFF, d1, false);
        user(BN, User.Role.BENH_NHAN, true);
        user(BN_KHAC, User.Role.BENH_NHAN, true);
        verifiedLinks.add(P1 + ":" + BN);

        record(R_DRAFT_A, P1, DOC_A, RecordStatus.DANG_KHAM, kb001, "ho", "kham nhap", "chan doan nhap", "ke hoach nhap", "ghi chu");
        record(R_POOL, P1, null, RecordStatus.CHO_KHAM, serviceD1, "dau dau", null, null, null, null);
        record(R_DONE_A, P1, DOC_A, RecordStatus.HOAN_THANH, kb001, "sot", "kham xong", "chan doan xong", "ke hoach xong", null);
        record(R_ASSIGNED_B, P2, DOC_B, RecordStatus.CHO_KHAM, kb001, "ho", null, null, null, null);
        record(R_LEGACY, P2, DOC_A, RecordStatus.HOAN_THANH, kb001, "ho", "kham", null, "ke hoach", null);
        record(R_LABS, P2, DOC_A, RecordStatus.CHO_XET_NGHIEM, kb001, "ho", "kham", "cd", "kh", null);
        record(R_APPT, P2, DOC_B, RecordStatus.CHO_KHAM, kb001, "ho", null, null, null, null);
        records.get(R_APPT).setAppointment(new Appointment());
        lab(1, R_LABS, serviceD1, LabOrder.TestStatus.DANG_THUC_HIEN);
        lab(2, R_LABS, kb001, LabOrder.TestStatus.HOAN_THANH);

        when(userRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(users.get(inv.<Integer>getArgument(0))));
        when(userService.getCurrentUser()).thenAnswer(inv -> actorResolver.currentActor().orElse(null));
        when(recordRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(records.get(inv.<Integer>getArgument(0))));
        when(locks.record(anyInt())).thenAnswer(inv -> records.get(inv.<Integer>getArgument(0)));
        when(recordRepo.save(any(MedicalRecord.class))).thenAnswer(inv -> {
            MedicalRecord r = inv.getArgument(0);
            if (r.getId() == null) r.setId(5000 + records.size());
            records.put(r.getId(), r);
            return r;
        });
        when(recordRepo.findByPatientId(anyInt())).thenAnswer(inv -> records.values().stream()
                .filter(r -> Objects.equals(r.getPatient().getId(), inv.getArgument(0))).toList());
        when(recordRepo.existsByPatientIdAndDoctorIdAndStatusIn(anyInt(), anyInt(), any())).thenAnswer(inv -> {
            Collection<RecordStatus> statuses = inv.getArgument(2);
            return records.values().stream().anyMatch(r -> Objects.equals(r.getPatient().getId(), inv.getArgument(0))
                    && r.getDoctor() != null && Objects.equals(r.getDoctor().getId(), inv.getArgument(1))
                    && statuses.contains(r.getStatus()));
        });
        when(recordRepo.findAll(any(), any(), any(), any(), any(), any(), any(Pageable.class))).thenAnswer(inv -> {
            RecordStatus st = inv.getArgument(3);
            Integer doctorId = inv.getArgument(4);
            Integer departmentId = inv.getArgument(5);
            List<MedicalRecord> rows = records.values().stream()
                    .filter(r -> st == null || r.getStatus() == st)
                    .filter(r -> doctorId == null || (r.getDoctor() != null && doctorId.equals(r.getDoctor().getId())))
                    .filter(r -> departmentId == null || (r.getDoctor() == null && r.getHealthPlan().getRoom() != null
                            && departmentId.equals(r.getHealthPlan().getRoom().getDepartment().getId())))
                    .toList();
            return new PageImpl<>(rows, inv.getArgument(6), rows.size());
        });
        when(relRepo.existsByPatientIdAndUserIdAndVerifiedTrue(anyInt(), anyInt()))
                .thenAnswer(inv -> verifiedLinks.contains(inv.getArgument(0) + ":" + inv.getArgument(1)));
        when(locks.labsOfRecord(anyInt())).thenAnswer(inv -> labs.stream()
                .filter(l -> Objects.equals(l.getMedicalRecord().getId(), inv.getArgument(0))).toList());
        for (int pid : new int[]{P1, P2}) {
            Patient p = new Patient();
            p.setId(pid);
            patientsById.put(pid, p);
        }
        when(locks.patient(anyInt())).thenAnswer(inv -> patientsById.get(inv.<Integer>getArgument(0)));
        // fix2: tài nguyên khóa trước bệnh nhân
        plansById.put(kb001.getId(), kb001);
        plansById.put(serviceD1.getId(), serviceD1);
        when(locks.doctor(anyInt())).thenAnswer(inv -> doctors.get(inv.<Integer>getArgument(0)));
        when(locks.healthPlan(anyInt())).thenAnswer(inv -> plansById.get(inv.<Integer>getArgument(0)));
        // fix3: thành phần trực tiếp — định tuyến (snapshot) và tái kiểm sau khóa (hiện hành); mặc định cùng dữ liệu map
        when(locks.componentIdsOf(anyInt())).thenAnswer(inv -> componentIds(inv.getArgument(0)));
        when(locks.lockedComponentIdsOf(anyInt())).thenAnswer(inv -> componentIds(inv.getArgument(0)));
        when(patientRepo.findAllByCccd(anyString())).thenAnswer(inv -> byCccd.getOrDefault(inv.<String>getArgument(0), List.of()));
        when(doctorRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(doctors.get(inv.<Integer>getArgument(0))));
        when(locks.invoice(anyInt())).thenAnswer(inv -> invoices.get(inv.<Integer>getArgument(0)));
        // LOCK-FIX-2: căn cứ quyền "đọc khóa hiện hành" — mặc định suy từ map; test ghi đè currentDoctorBasis/currentServiceBasis
        // để mô phỏng dữ liệu DB đã đổi so với quan hệ đã nạp. Quyết định vẫn do workflow/MedicalRecordAccess thật thực hiện.
        currentDoctorBasis.clear();
        currentServiceBasis.clear();
        when(locks.serviceIdOfRecord(anyInt())).thenAnswer(inv -> Optional.ofNullable(records.get(inv.<Integer>getArgument(0)))
                .map(MedicalRecord::getHealthPlan).map(HealthPlan::getId));
        when(locks.doctorBasis(anyInt())).thenAnswer(inv -> Optional.ofNullable(doctorBasisOf(inv.getArgument(0))));
        when(locks.doctorBases(any())).thenAnswer(inv -> {
            Map<Integer, RowLocks.DoctorBasis> bases = new java.util.LinkedHashMap<>();
            for (Integer id : new java.util.TreeSet<Integer>(inv.<Collection<Integer>>getArgument(0))) {
                RowLocks.DoctorBasis basis = doctorBasisOf(id);
                if (basis != null) bases.put(id, basis);
            }
            return bases;
        });
        when(locks.serviceBasis(anyInt())).thenAnswer(inv -> Optional.ofNullable(serviceBasisOf(inv.getArgument(0))));
        // service tạo phiếu đọc lại hóa đơn theo id: trong JPA thật là cùng instance đã khóa trong persistence context
        when(invoiceService.findById(anyInt())).thenAnswer(inv -> invoices.get(inv.<Integer>getArgument(0)));
        when(healthPlanService.getExamFeePlan()).thenReturn(kb001);
        when(healthPlanService.findById(20)).thenReturn(serviceD1);
        when(doctorService.findById(anyInt())).thenAnswer(inv -> doctors.get(inv.<Integer>getArgument(0)));
        when(exportHtmlService.exportMedicalRecordHtml(anyInt())).thenReturn("<html>phieu</html>");
        when(exportHtmlService.exportInvoiceHtml(anyInt())).thenReturn("<html>hoa don</html>");
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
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
        HealthPlan p = plansById.get(id);
        if (p == null) return null;
        Room room = p.getRoom();
        return new RowLocks.ServiceBasis(id, HealthPlan.isExamFee(p), room == null ? null : room.getRoomId(),
                room == null || room.getDepartment() == null ? null : room.getDepartment().getId());
    }

    private static HealthPlan plan(int id, String code, HealthPlan.ServiceType type, Room room) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setCode(code);
        plan.setName("Dich vu " + code);
        plan.setType(type);
        plan.setPrice(BigDecimal.ZERO);
        plan.setRoom(room);
        return plan;
    }

    private User user(int id, User.Role role, Boolean status) {
        User u = User.builder().id(id).email("u" + id + "@pk-local.test").name("User " + id).role(role).build();
        u.setStatus(status);
        users.put(id, u);
        return u;
    }

    private void doctor(int userId, int doctorId, Department department, boolean active) {
        User u = user(userId, User.Role.BAC_SI, true);
        Degree degree = new Degree();
        degree.setExaminationFee(new BigDecimal("100000"));
        Doctor d = new Doctor();
        d.setId(doctorId);
        d.setFullName("BS " + doctorId);
        d.setDepartment(department);
        d.setDegree(degree);
        d.setStatus(active);
        d.setUser(u);
        u.setDoctor(d);
        doctors.put(doctorId, d);
    }

    private void record(int id, int patientId, Integer doctorId, RecordStatus status, HealthPlan plan, String symptoms,
                        String exam, String diagnosis, String treatment, String note) {
        Patient p = new Patient();
        p.setId(patientId);
        p.setFullName("Benh nhan " + patientId);
        MedicalRecord r = new MedicalRecord();
        r.setId(id);
        r.setCode("PK" + id);
        r.setPatient(p);
        r.setDoctor(doctorId == null ? null : doctors.get(doctorId));
        r.setStatus(status);
        r.setHealthPlan(plan);
        r.setSymptoms(symptoms);
        r.setClinicalExamination(exam);
        r.setDiagnosis(diagnosis);
        r.setTreatmentPlan(treatment);
        r.setNote(note);
        records.put(id, r);
    }

    private void lab(int id, int recordId, HealthPlan plan, LabOrder.TestStatus st) {
        LabOrder l = new LabOrder();
        l.setId(id);
        l.setMedicalRecord(records.get(recordId));
        l.setHealthPlan(plan);
        l.setStatus(st);
        labs.add(l);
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

    private static String clinical(String symptoms, String exam, String diagnosis, String plan, String note, String version) {
        return "{\"symptoms\":" + q(symptoms) + ",\"clinicalExamination\":" + q(exam) + ",\"diagnosis\":" + q(diagnosis)
                + ",\"treatmentPlan\":" + q(plan) + ",\"note\":" + q(note) + ",\"expectedVersion\":" + q(version) + "}";
    }

    private static String q(String s) {
        return s == null ? "null" : "\"" + s + "\"";
    }

    private String version(int recordId) {
        return ContentVersion.of(records.get(recordId));
    }

    private void expectError(ResultActions actions, ErrorCode code) throws Exception {
        actions.andExpect(status().is(code.getHttpStatus().value())).andExpect(jsonPath("$.data").value(code.getCode()));
    }

    // ================= xác thực / endpoint cũ =================

    @Test
    void anonymousAndLockedAccountsAreRejectedBeforeAnyWrite() throws Exception {
        expectError(as(null, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.UNAUTHENTICATED);
        expectError(as(null, HttpMethod.GET, "/api/medical-record/" + R_DRAFT_A, null), ErrorCode.UNAUTHENTICATED);
        expectError(as(LE_TAN_KHOA, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":30,\"expectedDoctorId\":40}"), ErrorCode.MR_FORBIDDEN);
        verify(recordRepo, never()).save(any());
    }

    @Test
    void legacyFreeFormWriteEndpointsAreClosed() throws Exception {
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record",
                "{\"id\":1000,\"diagnosis\":\"ghi de\"}"), ErrorCode.MR_USE_ACTION);
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/status",
                "{\"id\":1000,\"status\":\"HOAN_THANH\"}"), ErrorCode.MR_USE_ACTION);
        verify(recordRepo, never()).save(any());
        assertThat(records.get(R_DRAFT_A).getStatus()).isEqualTo(RecordStatus.DANG_KHAM);
    }

    // ================= đọc và che bản nháp =================

    @Test
    void assignedDoctorSeesDraftAndVersionOthersSeeOnlyPublishedFields() throws Exception {
        as(BS_A, HttpMethod.GET, "/api/medical-record/" + R_DRAFT_A, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.diagnosis").value("chan doan nhap"))
                .andExpect(jsonPath("$.data.doctorId").value(DOC_A))
                .andExpect(jsonPath("$.data.appointmentLinked").value(false))
                .andExpect(jsonPath("$.data.contentVersion").value(version(R_DRAFT_A)));
        for (int reader : new int[]{LE_TAN, ADMIN, BN}) {
            as(reader, HttpMethod.GET, "/api/medical-record/" + R_DRAFT_A, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.symptoms").value("ho"))
                    .andExpect(jsonPath("$.data.clinicalExamination").value(nullValue()))
                    .andExpect(jsonPath("$.data.diagnosis").value(nullValue()))
                    .andExpect(jsonPath("$.data.treatmentPlan").value(nullValue()))
                    .andExpect(jsonPath("$.data.note").value(nullValue()))
                    .andExpect(jsonPath("$.data.contentVersion").value(nullValue()));
        }
        // nội dung hoàn tất: nhân viên và bệnh nhân có liên kết đọc được, không có version (không sửa)
        for (int reader : new int[]{LE_TAN, ADMIN, BN}) {
            as(reader, HttpMethod.GET, "/api/medical-record/" + R_DONE_A, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.diagnosis").value("chan doan xong"))
                    .andExpect(jsonPath("$.data.contentVersion").value(nullValue()));
        }
        verify(recordRepo, never()).save(any());
    }

    @Test
    void readersWithoutRelationGetForbiddenOrNotFound() throws Exception {
        expectError(as(BS_C, HttpMethod.GET, "/api/medical-record/" + R_DRAFT_A, null), ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_B, HttpMethod.GET, "/api/medical-record/" + R_DRAFT_A, null), ErrorCode.MR_FORBIDDEN);
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/medical-record/" + R_DRAFT_A, null), ErrorCode.MR_NOT_FOUND);
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/medical-record/9999", null), ErrorCode.MR_NOT_FOUND);
        // phiếu chung của khoa: bác sĩ cùng khoa đọc dạng công bố; khác khoa 403
        as(BS_B, HttpMethod.GET, "/api/medical-record/" + R_POOL, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contentVersion").value(nullValue()));
        expectError(as(BS_C, HttpMethod.GET, "/api/medical-record/" + R_POOL, null), ErrorCode.MR_FORBIDDEN);
        // bác sĩ ngừng hoạt động không có quyền đọc như bác sĩ
        expectError(as(BS_OFF, HttpMethod.GET, "/api/medical-record/" + R_POOL, null), ErrorCode.MR_FORBIDDEN);
    }

    @Test
    void historyMasksOtherDoctorsDraftsAndRequiresCareOrLink() throws Exception {
        // BS_B được phân công R_ASSIGNED_B (CHO_KHAM) của P2 → đang phụ trách P2
        as(BS_B, HttpMethod.GET, "/api/medical-record/patient/" + P2, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + R_LABS + "')].diagnosis").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.data[?(@.id=='" + R_LABS + "')].contentVersion").value(org.hamcrest.Matchers.contains((Object) null)));
        // BS_A thấy nháp của chính mình trong lịch sử
        as(BS_A, HttpMethod.GET, "/api/medical-record/patient/" + P2, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + R_LABS + "')].diagnosis").value(org.hamcrest.Matchers.contains("cd")));
        expectError(as(BS_C, HttpMethod.GET, "/api/medical-record/patient/" + P2, null), ErrorCode.MR_FORBIDDEN);
        as(BN, HttpMethod.GET, "/api/medical-record/patient/" + P1, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + R_DRAFT_A + "')].diagnosis").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.data[?(@.id=='" + R_DONE_A + "')].diagnosis").value(org.hamcrest.Matchers.contains("chan doan xong")));
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/medical-record/patient/" + P1, null), ErrorCode.MR_NOT_FOUND);
    }

    @Test
    void listsAreRoleScopedAndMasked() throws Exception {
        expectError(as(BS_A, HttpMethod.GET, "/api/medical-record", null), ErrorCode.MR_FORBIDDEN);
        expectError(as(BN, HttpMethod.GET, "/api/medical-record", null), ErrorCode.MR_FORBIDDEN);
        as(LE_TAN, HttpMethod.GET, "/api/medical-record?limit=50", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[?(@.id=='" + R_DRAFT_A + "')].diagnosis").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.data.content[?(@.id=='" + R_DONE_A + "')].diagnosis").value(org.hamcrest.Matchers.contains("chan doan xong")));
        // tab chung: chỉ phiếu chưa có bác sĩ CHO_KHAM của khoa, bất kể status client gửi
        as(BS_B, HttpMethod.GET, "/api/medical-record/doctor?isAllDepartment=true&status=HOAN_THANH", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].id").value(String.valueOf(R_POOL)));
        expectError(as(LE_TAN, HttpMethod.GET, "/api/medical-record/doctor", null), ErrorCode.MR_FORBIDDEN);
    }

    @Test
    void cccdLookupNeedsExactlyOneMatchAndAVerifiedLink() throws Exception {
        Patient p1 = new Patient();
        p1.setId(P1);
        Patient p2 = new Patient();
        p2.setId(P2);
        byCccd.put("001", List.of(p1));
        byCccd.put("TRUNG", List.of(p1, p2));
        as(BN, HttpMethod.GET, "/api/medical-record/me/001", null).andExpect(status().isOk());
        expectError(as(BN, HttpMethod.GET, "/api/medical-record/me/TRUNG", null), ErrorCode.MR_NOT_FOUND);
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/medical-record/me/001", null), ErrorCode.MR_NOT_FOUND);
        expectError(as(LE_TAN, HttpMethod.GET, "/api/medical-record/me/001", null), ErrorCode.MR_FORBIDDEN);
    }

    // ================= bắt đầu / nhận phiếu =================

    @Test
    void startClaimsPoolRecordAtomicallyAndRejectsOthers() throws Exception {
        as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("DONE"))
                .andExpect(jsonPath("$.data.doctorId").value(DOC_B))
                .andExpect(jsonPath("$.data.status").value("DANG_KHAM"));
        assertThat(records.get(R_POOL).getDoctor().getId()).isEqualTo(DOC_B);
        // người đến sau
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.MR_CLAIMED);
        // gửi lặp của chính người nhận
        as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null)
                .andExpect(jsonPath("$.data.outcome").value("ALREADY"));
        verify(recordRepo, times(1)).save(any());
    }

    @Test
    void startRejectsWrongDepartmentOtherDoctorsRecordStaffAndCompleted() throws Exception {
        expectError(as(BS_C, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_OFF, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.MR_FORBIDDEN);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.MR_FORBIDDEN);
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/start", null), ErrorCode.MR_CLAIMED);
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DONE_A + "/start", null), ErrorCode.MR_COMPLETED);
        verify(recordRepo, never()).save(any());
        assertThat(records.get(R_POOL).getDoctor()).isNull();
    }

    /**
     * LOCK-FIX-2: nhận phiếu chung quyết định theo căn cứ khoa ĐÃ KHÓA (bản giả của đọc khóa chia sẻ hiện hành), không theo
     * phòng/khoa đã nạp trong quan hệ. Cả hai chiều: căn cứ đã đổi khiến khoa không còn khớp → từ chối, không ghi; quan hệ
     * đã nạp cũ nói khác khoa nhưng căn cứ hiện hành khớp → nhận được (đối chứng, không phải từ chối mọi thao tác).
     */
    @Test
    void claimDecidesOnTheLockedDepartmentBasisNotTheLoadedRoom() throws Exception {
        // phòng của dịch vụ 20 vừa chuyển sang Khoa 2 (quan hệ đã nạp vẫn nói Khoa 1)
        currentServiceBasis.put(20, new RowLocks.ServiceBasis(20, false, 501, 2));
        expectError(as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.MR_FORBIDDEN);
        verify(recordRepo, never()).save(any());
        assertThat(records.get(R_POOL).getDoctor()).isNull();
        // bác sĩ C (quan hệ đã nạp: Khoa 2) — căn cứ hiện hành Khoa 2 khớp phòng mới → nhận được
        as(BS_C, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("DONE"))
                .andExpect(jsonPath("$.data.doctorId").value(DOC_C));
    }

    @Test
    void claimRejectsADoctorWhoseLockedDepartmentOrStatusChanged() throws Exception {
        currentDoctorBasis.put(DOC_B, new RowLocks.DoctorBasis(DOC_B, 2, true));     // đã chuyển khoa
        expectError(as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.MR_FORBIDDEN);
        currentDoctorBasis.put(DOC_A, new RowLocks.DoctorBasis(DOC_A, 1, false));    // vừa bị khóa hoạt động
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null), ErrorCode.MR_FORBIDDEN);
        verify(recordRepo, never()).save(any());
        currentDoctorBasis.clear();
        as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null).andExpect(status().isOk());
    }

    /** LOCK-FIX-2: thứ tự khóa bác sĩ → dịch vụ (→ phòng) → phiếu; dịch vụ đã định tuyến khác dịch vụ hiện hành → 409, không khóa thêm. */
    @Test
    void claimLocksTheBasisBeforeTheRecordAndRejectsAServiceChangedAfterRouting() throws Exception {
        as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null).andExpect(status().isOk());
        InOrder order = inOrder(locks);
        order.verify(locks).serviceIdOfRecord(R_POOL);
        order.verify(locks).doctorBasis(DOC_B);
        order.verify(locks).serviceBasis(20);
        order.verify(locks).record(R_POOL);

        clearInvocations(locks, recordRepo);
        when(locks.serviceIdOfRecord(R_ASSIGNED_B)).thenReturn(Optional.of(20));     // định tuyến thấy dịch vụ 20, phiếu hiện hành là KB001
        expectError(as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/start", null), ErrorCode.MR_SCOPE_CHANGED);
        InOrder changed = inOrder(locks);
        changed.verify(locks).serviceBasis(20);
        changed.verify(locks).record(R_ASSIGNED_B);
        verify(locks, never()).serviceBasis(7);
        verify(recordRepo, never()).save(any());
    }

    /** LOCK-FIX-2: đổi bác sĩ kiểm khoa/hoạt động của bác sĩ ĐÍCH theo căn cứ đã khóa (trước khóa phiếu). */
    @Test
    void reassignChecksTheTargetsLockedBasis() throws Exception {
        currentDoctorBasis.put(DOC_B, new RowLocks.DoctorBasis(DOC_B, 2, true));     // quan hệ đã nạp: Khoa 1
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/reassign",
                "{\"doctorId\":" + DOC_B + ",\"expectedDoctorId\":null}"), ErrorCode.MR_DOCTOR_DEPARTMENT);
        currentDoctorBasis.put(DOC_A, new RowLocks.DoctorBasis(DOC_A, 1, false));
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/reassign",
                "{\"doctorId\":" + DOC_A + ",\"expectedDoctorId\":null}"), ErrorCode.MR_DOCTOR_INVALID);
        verify(recordRepo, never()).save(any());
        currentDoctorBasis.put(DOC_C, new RowLocks.DoctorBasis(DOC_C, 1, true));     // quan hệ đã nạp: Khoa 2 → hiện hành Khoa 1
        clearInvocations(locks);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/reassign",
                "{\"doctorId\":" + DOC_C + ",\"expectedDoctorId\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.doctorId").value(DOC_C));
        InOrder order = inOrder(locks);
        order.verify(locks).doctorBasis(DOC_C);
        order.verify(locks).serviceBasis(20);
        order.verify(locks).record(R_POOL);
    }

    /**
     * LOCK-FIX-3: trạng thái bác sĩ (bac_si.trang_thai) của bác sĩ ĐÍCH lấy từ căn cứ đã khóa, không từ entity đã nạp:
     * entity cũ "không hoạt động" nhưng căn cứ hiện hành hoạt động → đổi được; tài khoản (User) không hoạt động, bác sĩ không
     * tồn tại vẫn bị chặn như trước.
     */
    @Test
    void reassignUsesTheLockedDoctorStatusOfTheTargetNotTheLoadedEntity() throws Exception {
        currentDoctorBasis.put(DOC_OFF, new RowLocks.DoctorBasis(DOC_OFF, 1, true));   // entity: status=false
        as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/reassign",
                "{\"doctorId\":" + DOC_OFF + ",\"expectedDoctorId\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.doctorId").value(DOC_OFF));

        users.get(BS_C).setStatus(false);                                               // tài khoản bị khóa
        currentDoctorBasis.put(DOC_C, new RowLocks.DoctorBasis(DOC_C, 1, true));
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":" + DOC_C + ",\"expectedDoctorId\":" + DOC_B + "}"), ErrorCode.MR_DOCTOR_INVALID);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":999,\"expectedDoctorId\":" + DOC_B + "}"), ErrorCode.MR_DOCTOR_INVALID);
        assertThat(records.get(R_ASSIGNED_B).getDoctor().getId()).isEqualTo(DOC_B);
    }

    /** LOCK-FIX-3: trạng thái của bác sĩ THAO TÁC khi nhận phiếu cũng lấy từ căn cứ đã khóa (cả hai chiều). */
    @Test
    void claimUsesTheLockedStatusOfTheActingDoctor() throws Exception {
        currentDoctorBasis.put(DOC_OFF, new RowLocks.DoctorBasis(DOC_OFF, 1, true));   // entity cũ: status=false
        as(BS_OFF, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/start", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.doctorId").value(DOC_OFF));
        currentDoctorBasis.put(DOC_B, new RowLocks.DoctorBasis(DOC_B, 1, false));      // entity: status=true
        expectError(as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/start", null), ErrorCode.MR_FORBIDDEN);
        assertThat(records.get(R_ASSIGNED_B).getStatus()).isEqualTo(RecordStatus.CHO_KHAM);
    }

    @Test
    void openingTheRecordDoesNotWrite() throws Exception {
        as(BS_B, HttpMethod.GET, "/api/medical-record/" + R_ASSIGNED_B, null).andExpect(status().isOk());
        assertThat(records.get(R_ASSIGNED_B).getStatus()).isEqualTo(RecordStatus.CHO_KHAM);
        verify(recordRepo, never()).save(any());
    }

    // ================= lưu nháp =================

    @Test
    void draftSavesWithMatchingVersionAndRejectsStale() throws Exception {
        String v = version(R_DRAFT_A);
        as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                clinical("ho", "kham moi", "cd moi", "kh moi", null, v)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("DONE"));
        assertThat(records.get(R_DRAFT_A).getDiagnosis()).isEqualTo("cd moi");
        assertThat(records.get(R_DRAFT_A).getNote()).isNull();                 // NULL gửi tường minh được lưu
        // bản cũ (version trước khi lưu) → STALE, không ghi đè
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                clinical("ho", "kham khac", "cd khac", "kh", null, v)), ErrorCode.MR_STALE);
        assertThat(records.get(R_DRAFT_A).getDiagnosis()).isEqualTo("cd moi");
        verify(recordRepo, times(1)).save(any());
    }

    @Test
    void draftIdenticalContentIsNoOpEvenWithOldVersion() throws Exception {
        MedicalRecord r = records.get(R_DRAFT_A);
        as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                clinical(r.getSymptoms(), r.getClinicalExamination(), r.getDiagnosis(), r.getTreatmentPlan(), r.getNote(), "v1:cu"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.outcome").value("ALREADY"));
        verify(recordRepo, never()).save(any());
    }

    @Test
    void draftChecksPermissionAndStateBeforeNoOp() throws Exception {
        MedicalRecord r = records.get(R_DRAFT_A);
        String same = clinical(r.getSymptoms(), r.getClinicalExamination(), r.getDiagnosis(), r.getTreatmentPlan(), r.getNote(), null);
        expectError(as(BS_B, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft", same), ErrorCode.MR_FORBIDDEN);
        expectError(as(LE_TAN, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft", same), ErrorCode.MR_FORBIDDEN);
        MedicalRecord done = records.get(R_DONE_A);
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DONE_A + "/draft",
                clinical(done.getSymptoms(), done.getClinicalExamination(), done.getDiagnosis(), done.getTreatmentPlan(),
                        done.getNote(), null)), ErrorCode.MR_COMPLETED);
        // CHO_KHAM (chưa bắt đầu) không ghi nội dung
        MedicalRecord waiting = records.get(R_ASSIGNED_B);
        expectError(as(BS_B, HttpMethod.PUT, "/api/medical-record/" + R_ASSIGNED_B + "/draft",
                clinical("x", null, null, null, null, version(R_ASSIGNED_B))), ErrorCode.MR_STATE);
        assertThat(waiting.getSymptoms()).isEqualTo("ho");
        verify(recordRepo, never()).save(any());
    }

    @Test
    void draftRequiresEveryFieldPresent() throws Exception {
        String v = version(R_DRAFT_A);
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                "{\"diagnosis\":\"chi mot truong\",\"expectedVersion\":\"" + v + "\"}"), ErrorCode.MR_REQUEST_INVALID);
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                "{\"symptoms\":null,\"clinicalExamination\":null,\"diagnosis\":null,\"treatmentPlan\":null,\"note\":null}"),
                ErrorCode.MR_REQUEST_INVALID);                                  // thiếu expectedVersion
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft", null), ErrorCode.MR_REQUEST_INVALID);
        verify(recordRepo, never()).save(any());
        assertThat(records.get(R_DRAFT_A).getDiagnosis()).isEqualTo("chan doan nhap");
    }

    // ================= chờ xét nghiệm / hoàn tất =================

    @Test
    void awaitLabsNeedsPendingNonFeeLab() throws Exception {
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/await-labs", null), ErrorCode.MR_NO_LABS);
        lab(3, R_DRAFT_A, kb001, LabOrder.TestStatus.CHO_THUC_HIEN);           // KB001 không tính
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/await-labs", null), ErrorCode.MR_NO_LABS);
        lab(4, R_DRAFT_A, serviceD1, LabOrder.TestStatus.CHO_THUC_HIEN);
        as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/await-labs", null)
                .andExpect(jsonPath("$.data.outcome").value("DONE"))
                .andExpect(jsonPath("$.data.status").value("CHO_XET_NGHIEM"));
        as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_LABS + "/await-labs", null)
                .andExpect(jsonPath("$.data.outcome").value("ALREADY"));
    }

    @Test
    void completeSavesTheSubmittedContentAndIsIdempotentOnlyForSameContent() throws Exception {
        String body = clinical("ho", "kham cuoi", "cd cuoi", "kh cuoi", "ghi chu cuoi", version(R_DRAFT_A));
        as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/complete", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("DONE"))
                .andExpect(jsonPath("$.data.status").value("HOAN_THANH"));
        MedicalRecord r = records.get(R_DRAFT_A);
        assertThat(r.getStatus()).isEqualTo(RecordStatus.HOAN_THANH);
        assertThat(r.getDiagnosis()).isEqualTo("cd cuoi");                      // nội dung đang nhập được lưu cùng lệnh
        as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/complete", body)
                .andExpect(jsonPath("$.data.outcome").value("ALREADY"));
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/complete",
                clinical("ho", "kham cuoi", "cd SUA", "kh cuoi", "ghi chu cuoi", null)), ErrorCode.MR_COMPLETED);
        assertThat(r.getDiagnosis()).isEqualTo("cd cuoi");
        verify(recordRepo, times(1)).save(any());
    }

    @Test
    void completeRejectsIncompleteStalePendingLabsAndForeignDoctor() throws Exception {
        String v = version(R_DRAFT_A);
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/complete",
                clinical("ho", "  ", "cd", "kh", null, v)), ErrorCode.MR_INCOMPLETE);
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/complete",
                clinical("ho", "k", "cd", "kh", null, "v1:cu")), ErrorCode.MR_STALE);
        expectError(as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/complete",
                clinical("ho", "k", "cd", "kh", null, v)), ErrorCode.MR_FORBIDDEN);
        MedicalRecord labsRecord = records.get(R_LABS);
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_LABS + "/complete",
                clinical("ho", "kham", "cd", "kh", null, version(R_LABS))), ErrorCode.MR_LABS_PENDING);
        assertThat(labsRecord.getStatus()).isEqualTo(RecordStatus.CHO_XET_NGHIEM);
        verify(recordRepo, never()).save(any());
    }

    @Test
    void legacyInvalidCompletedRecordIsNotLegitimizedByNoOp() throws Exception {
        MedicalRecord legacy = records.get(R_LEGACY);
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_LEGACY + "/complete",
                clinical(legacy.getSymptoms(), legacy.getClinicalExamination(), legacy.getDiagnosis(),
                        legacy.getTreatmentPlan(), legacy.getNote(), null)), ErrorCode.MR_COMPLETED);
        // hoàn tất hợp lệ mà còn chỉ định chưa kết thúc cũng không ALREADY
        lab(5, R_DONE_A, serviceD1, LabOrder.TestStatus.CHO_THUC_HIEN);
        MedicalRecord done = records.get(R_DONE_A);
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_DONE_A + "/complete",
                clinical(done.getSymptoms(), done.getClinicalExamination(), done.getDiagnosis(), done.getTreatmentPlan(),
                        done.getNote(), null)), ErrorCode.MR_COMPLETED);
        verify(recordRepo, never()).save(any());
    }

    // ================= đổi bác sĩ =================

    @Test
    void reassignMovesWriteAccessToTheNewDoctor() throws Exception {
        as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":" + DOC_A + ",\"expectedDoctorId\":" + DOC_B + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("DONE"))
                .andExpect(jsonPath("$.data.doctorId").value(DOC_A));
        // bác sĩ cũ mất quyền bắt đầu/đọc; bác sĩ mới bắt đầu được
        expectError(as(BS_B, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/start", null), ErrorCode.MR_CLAIMED);
        as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/start", null)
                .andExpect(jsonPath("$.data.outcome").value("DONE"));
        // expected cũ → phân công đã đổi
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":" + DOC_B + ",\"expectedDoctorId\":" + DOC_B + "}"), ErrorCode.MR_STATE);
        expectError(as(ADMIN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":" + DOC_B + ",\"expectedDoctorId\":" + DOC_B + "}"), ErrorCode.MR_ASSIGNMENT_CHANGED);
    }

    @Test
    void reassignRejectsInvalidTargetsAndStates() throws Exception {
        String toA = "{\"doctorId\":" + DOC_A + ",\"expectedDoctorId\":" + DOC_B + "}";
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign", toA), ErrorCode.MR_FORBIDDEN);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_APPT + "/reassign", toA), ErrorCode.MR_APPOINTMENT_LINKED);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":" + DOC_OFF + ",\"expectedDoctorId\":" + DOC_B + "}"), ErrorCode.MR_DOCTOR_INVALID);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":999,\"expectedDoctorId\":" + DOC_B + "}"), ErrorCode.MR_DOCTOR_INVALID);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":" + DOC_A + "}"), ErrorCode.MR_REQUEST_INVALID);
        // lễ tân chỉ khi CHO_KHAM; hoàn tất thì không ai đổi
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/reassign",
                "{\"doctorId\":" + DOC_B + ",\"expectedDoctorId\":" + DOC_A + "}"), ErrorCode.MR_STATE);
        expectError(as(ADMIN, HttpMethod.POST, "/api/medical-record/" + R_DONE_A + "/reassign",
                "{\"doctorId\":" + DOC_B + ",\"expectedDoctorId\":" + DOC_A + "}"), ErrorCode.MR_COMPLETED);
        // phiếu dịch vụ có khoa: bác sĩ khác khoa bị chặn; phiếu KB001 không ép khoa
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_POOL + "/reassign",
                "{\"doctorId\":" + DOC_C + ",\"expectedDoctorId\":null}"), ErrorCode.MR_DOCTOR_DEPARTMENT);
        verify(recordRepo, never()).save(any());
        as(LE_TAN, HttpMethod.POST, "/api/medical-record/" + R_ASSIGNED_B + "/reassign",
                "{\"doctorId\":" + DOC_C + ",\"expectedDoctorId\":" + DOC_B + "}").andExpect(status().isOk());
        // ADMIN sửa phiếu đang khám
        as(ADMIN, HttpMethod.POST, "/api/medical-record/" + R_DRAFT_A + "/reassign",
                "{\"doctorId\":" + DOC_B + ",\"expectedDoctorId\":" + DOC_A + "}").andExpect(status().isOk());
        as(BS_B, HttpMethod.GET, "/api/medical-record/" + R_DRAFT_A, null)
                .andExpect(jsonPath("$.data.diagnosis").value("chan doan nhap"));     // bác sĩ mới nhận nháp
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                clinical("x", null, null, null, null, version(R_DRAFT_A))), ErrorCode.MR_FORBIDDEN);
    }

    // ================= tạo phiếu trực tiếp =================

    @Test
    void createDirectIsStaffOnlyAndServerDecidesInitialState() throws Exception {
        String body = "{\"id\":" + R_DONE_A + ",\"patientId\":" + P1 + ",\"doctorId\":" + DOC_A
                + ",\"healthPlanId\":0,\"status\":\"HOAN_THANH\",\"symptoms\":\"ho\"}";
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record", body), ErrorCode.MR_FORBIDDEN);
        expectError(as(BN, HttpMethod.POST, "/api/medical-record", body), ErrorCode.MR_FORBIDDEN);
        verify(recordRepo, never()).save(any());

        as(LE_TAN, HttpMethod.POST, "/api/medical-record", body).andExpect(status().isOk());
        MedicalRecord created = records.values().stream().filter(r -> r.getId() >= 5000).findFirst().orElseThrow();
        assertThat(created.getStatus()).isEqualTo(RecordStatus.CHO_KHAM);
        assertThat(records.get(R_DONE_A).getDiagnosis()).isEqualTo("chan doan xong");   // id client không ghi đè
        verify(labOrderService).createLabOrderFromHealthPlan(created, 0);
        verify(invoiceService).createInvoiceForCash(created);
    }

    @Test
    void createDirectRejectsClinicalContentInvalidDoctorAndLinkedInvoice() throws Exception {
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"healthPlanId\":20,\"diagnosis\":\"tu dien\"}"), ErrorCode.MR_FIELD_NOT_ALLOWED);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"doctorId\":" + DOC_OFF + ",\"healthPlanId\":0}"), ErrorCode.MR_DOCTOR_INVALID);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":777,\"healthPlanId\":20}"), ErrorCode.MR_PATIENT_NOT_FOUND);
        Invoice linked = new Invoice();
        linked.setId(70);
        linked.setMedicalRecord(records.get(R_DONE_A));
        invoices.put(70, linked);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"healthPlanId\":20,\"invoiceId\":70}"), ErrorCode.MR_INVOICE_LINKED);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"healthPlanId\":20,\"appointmentId\":5}"), ErrorCode.RECEPTION_REQUIRED);
        verify(recordRepo, never()).save(any());
        verifyNoInteractions(labOrderService);
    }

    // ================= hóa đơn / in =================

    @Test
    void invoiceJsonForStaffAndLinkedPatientWithNullMethodAndAmounts() throws Exception {
        Invoice invoice = new Invoice();
        invoice.setId(80);
        invoice.setCode("HD80");
        invoice.setMedicalRecord(records.get(R_DONE_A));
        invoice.setPatient(records.get(R_DONE_A).getPatient());
        invoice.setPaymentMethod(null);
        invoice.setTotalAmount(null);
        invoice.setPaidAmount(null);
        records.get(R_DONE_A).setInvoice(invoice);
        for (int reader : new int[]{LE_TAN, BN}) {
            as(reader, HttpMethod.GET, "/api/medical-record/" + R_DONE_A + "/invoice", null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.code").value("HD80"))
                    .andExpect(jsonPath("$.data.paymentMethod").value(nullValue()))
                    .andExpect(jsonPath("$.data.totalAmount").value(nullValue()));
        }
        expectError(as(BS_A, HttpMethod.GET, "/api/medical-record/" + R_DONE_A + "/invoice", null), ErrorCode.INVOICE_FORBIDDEN);
        expectError(as(BN_KHAC, HttpMethod.GET, "/api/medical-record/" + R_DONE_A + "/invoice", null), ErrorCode.MR_NOT_FOUND);
        // chi tiết phiếu có hóa đơn NULL số tiền không còn lỗi
        as(LE_TAN, HttpMethod.GET, "/api/medical-record/" + R_DONE_A, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(nullValue()));
    }

    @Test
    void htmlExportIsStaffOnly() throws Exception {
        for (int reader : new int[]{BS_A, BN}) {
            expectError(as(reader, HttpMethod.GET, "/api/html/medical-record/" + R_DONE_A, null), ErrorCode.MR_FORBIDDEN);
            expectError(as(reader, HttpMethod.GET, "/api/html/invoice/" + R_DONE_A, null), ErrorCode.INVOICE_FORBIDDEN);
        }
        expectError(as(null, HttpMethod.GET, "/api/html/medical-record/" + R_DONE_A, null), ErrorCode.UNAUTHENTICATED);
        verifyNoInteractions(exportHtmlService);
        as(LE_TAN, HttpMethod.GET, "/api/html/medical-record/" + R_DONE_A, null).andExpect(status().isOk())
                .andExpect(content().string("<html>phieu</html>"));
        as(ADMIN, HttpMethod.GET, "/api/html/invoice/" + R_DONE_A, null).andExpect(status().isOk());
    }

    // ---------------- fix1 #4: ghép hóa đơn QR ----------------

    @Test
    void createDirectRejectsQrInvoiceOfAnotherPatientBeforeAnyWrite() throws Exception {
        Invoice other = new Invoice();
        other.setId(71);
        Patient p2 = new Patient();
        p2.setId(P2);
        other.setPatient(p2);
        invoices.put(71, other);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"healthPlanId\":20,\"invoiceId\":71}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value("MR_409_INVOICE_PATIENT"));
        verify(recordRepo, never()).save(any());
        verifyNoInteractions(labOrderService);
        assertThat(other.getMedicalRecord()).isNull();
        assertThat(other.getPatient().getId()).isEqualTo(P2);
    }

    // ---------------- fix2 #1: thứ tự khóa tạo phiếu trực tiếp = tài nguyên → bệnh nhân → hóa đơn ----------------
    // InOrder chỉ chứng minh THỨ TỰ GỌI trên bản giả RowLocks, không chứng minh không deadlock trên MySQL (cần IT).

    private Invoice ownedInvoice(int id, int patientId) {
        Invoice inv = new Invoice();
        inv.setId(id);
        inv.setPatient(patientsById.get(patientId));
        invoices.put(id, inv);
        return inv;
    }

    @Test
    void createDirectDoctorBranchLocksDoctorThenPatientThenInvoice() throws Exception {
        Invoice same = ownedInvoice(73, P1);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"doctorId\":" + DOC_A + ",\"healthPlanId\":0,\"invoiceId\":73}").andExpect(status().isOk());
        org.mockito.InOrder order = inOrder(locks, recordRepo);
        order.verify(locks).doctor(DOC_A);
        order.verify(locks).patient(P1);
        order.verify(locks).invoice(73);
        order.verify(recordRepo).save(any());
        verify(locks, never()).healthPlan(any());
        assertThat(same.getMedicalRecord()).isNotNull();
        verify(labOrderService).createLabOrderFromHealthPlan(any(), eq(0));
    }

    @Test
    void createDirectServiceBranchLocksPackageAndComponentsInIdOrderBeforePatient() throws Exception {
        HealthPlan c25 = plan(25, "XN-25", HealthPlan.ServiceType.XET_NGHIEM, serviceD1.getRoom());
        HealthPlan c22 = plan(22, "XN-22", HealthPlan.ServiceType.XET_NGHIEM, serviceD1.getRoom());
        HealthPlan pkg = plan(30, "GOI-30", HealthPlan.ServiceType.DICH_VU, null);
        pkg.getHealthPlanDetails().add(new com.dcm.demo.model.healthPlanDetail(null, pkg, c25));
        pkg.getHealthPlanDetails().add(new com.dcm.demo.model.healthPlanDetail(null, pkg, c22));
        plansById.put(30, pkg);
        plansById.put(25, c25);
        plansById.put(22, c22);
        when(healthPlanService.findById(30)).thenReturn(pkg);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record", "{\"patientId\":" + P1 + ",\"healthPlanId\":30}").andExpect(status().isOk());
        // fix3: toàn tập {gói, thành phần} theo id tăng dần (gói 30 không còn đứng trước thành phần 22, 25)
        org.mockito.InOrder order = inOrder(locks, recordRepo);
        order.verify(locks).healthPlan(22);
        order.verify(locks).healthPlan(25);
        order.verify(locks).healthPlan(30);
        order.verify(locks).lockedComponentIdsOf(30);
        order.verify(locks).patient(P1);
        order.verify(recordRepo).save(any());
        verify(locks, never()).doctor(any());

        // đường có cả bác sĩ và dịch vụ (service hiện cho phép): bác sĩ → dịch vụ → bệnh nhân (cùng thứ tự booking/D8)
        clearInvocations(locks, recordRepo);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"doctorId\":" + DOC_A + ",\"healthPlanId\":20}").andExpect(status().isOk());
        org.mockito.InOrder both = inOrder(locks, recordRepo);
        both.verify(locks).doctor(DOC_A);
        both.verify(locks).healthPlan(20);
        both.verify(locks).patient(P1);
        both.verify(recordRepo).save(any());
    }

    // ---------------- fix3: thứ tự khóa TOÀN TẬP dịch vụ (cấu hình gói lồng của review: 30 ⊃ {10, 20}, 20 ⊃ {10}) ----------------

    private List<Integer> componentIds(Integer planId) {
        HealthPlan p = plansById.get(planId);
        return p == null ? List.of() : p.getHealthPlanDetails().stream().map(d -> d.getServiceDetail().getId()).toList();
    }

    private HealthPlan nestedPackages() {
        HealthPlan s10 = plan(10, "XN-10", HealthPlan.ServiceType.XET_NGHIEM, serviceD1.getRoom());
        HealthPlan p20 = plan(20, "GOI-20", HealthPlan.ServiceType.DICH_VU, serviceD1.getRoom());
        p20.getHealthPlanDetails().add(new com.dcm.demo.model.healthPlanDetail(null, p20, s10));
        HealthPlan p30 = plan(30, "GOI-30", HealthPlan.ServiceType.DICH_VU, null);
        p30.getHealthPlanDetails().add(new com.dcm.demo.model.healthPlanDetail(null, p30, s10));
        p30.getHealthPlanDetails().add(new com.dcm.demo.model.healthPlanDetail(null, p30, p20));
        plansById.put(10, s10);
        plansById.put(20, p20);
        plansById.put(30, p30);
        when(healthPlanService.findById(20)).thenReturn(p20);
        when(healthPlanService.findById(30)).thenReturn(p30);
        return p30;
    }

    @Test
    void nestedPackage30LocksServicesAscending10Then20Then30AfterDoctorAndBeforePatientInvoice() throws Exception {
        nestedPackages();
        ownedInvoice(73, P1);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"doctorId\":" + DOC_A + ",\"healthPlanId\":30,\"invoiceId\":73}").andExpect(status().isOk());
        org.mockito.InOrder order = inOrder(locks, recordRepo);
        order.verify(locks).doctor(DOC_A);
        order.verify(locks).healthPlan(10);
        order.verify(locks).healthPlan(20);
        order.verify(locks).healthPlan(30);
        order.verify(locks).lockedComponentIdsOf(30);
        order.verify(locks).patient(P1);
        order.verify(locks).invoice(73);
        order.verify(recordRepo).save(any());
        verify(locks, times(1)).healthPlan(10);
        verify(locks, times(1)).healthPlan(20);
        verify(locks, times(1)).healthPlan(30);
        // chỉ thành phần TRỰC TIẾP của gói được chọn (luồng chỉ định không đệ quy): không đọc thành phần của gói 20
        verify(locks, never()).lockedComponentIdsOf(20);
    }

    @Test
    void nestedPackage20LocksOnly10Then20AndNever30() throws Exception {
        nestedPackages();
        as(LE_TAN, HttpMethod.POST, "/api/medical-record", "{\"patientId\":" + P1 + ",\"healthPlanId\":20}").andExpect(status().isOk());
        org.mockito.InOrder order = inOrder(locks, recordRepo);
        order.verify(locks).healthPlan(10);
        order.verify(locks).healthPlan(20);
        order.verify(locks).patient(P1);
        order.verify(recordRepo).save(any());
        verify(locks, never()).healthPlan(30);
    }

    @Test
    void duplicateAndSelfComponentIdsAreLockedOnceInOneOrder() throws Exception {
        HealthPlan s10 = plan(10, "XN-10", HealthPlan.ServiceType.XET_NGHIEM, serviceD1.getRoom());
        HealthPlan p32 = plan(32, "GOI-32", HealthPlan.ServiceType.DICH_VU, null);
        for (HealthPlan c : new HealthPlan[]{s10, serviceD1, s10, p32}) {
            p32.getHealthPlanDetails().add(new com.dcm.demo.model.healthPlanDetail(null, p32, c));
        }
        plansById.put(10, s10);
        plansById.put(32, p32);
        when(healthPlanService.findById(32)).thenReturn(p32);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record", "{\"patientId\":" + P1 + ",\"healthPlanId\":32}").andExpect(status().isOk());
        org.mockito.InOrder order = inOrder(locks);
        order.verify(locks).healthPlan(10);
        order.verify(locks).healthPlan(20);
        order.verify(locks).healthPlan(32);
        order.verify(locks).patient(P1);
        verify(locks, times(1)).healthPlan(10);
        verify(locks, times(1)).healthPlan(32);
    }

    @Test
    void componentSetChangedAfterRoutingIsRejectedBeforeAnyWrite() throws Exception {
        nestedPackages();
        ownedInvoice(73, P1);
        // định tuyến (snapshot) thấy {10, 20}; bản đọc khóa hiện hành đã thêm 40 / đã bớt 20
        for (List<Integer> current : List.of(List.of(10, 20, 40), List.of(10))) {
            when(locks.lockedComponentIdsOf(30)).thenReturn(current);
            as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                    "{\"patientId\":" + P1 + ",\"healthPlanId\":30,\"invoiceId\":73}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.data").value("MR_409_SERVICE_CHANGED"));
        }
        verify(locks, never()).patient(any());
        verify(locks, never()).invoice(any());
        verify(locks, never()).healthPlan(40);
        verify(recordRepo, never()).save(any());
        verifyNoInteractions(labOrderService, invoiceService);
        assertThat(invoices.get(73).getMedicalRecord()).isNull();
    }

    @Test
    void createDirectRejectsInvalidResourcesBeforeLockingPatientOrWriting() throws Exception {
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"doctorId\":" + DOC_OFF + ",\"healthPlanId\":0}"), ErrorCode.MR_DOCTOR_INVALID);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"doctorId\":999,\"healthPlanId\":0}"), ErrorCode.MR_DOCTOR_INVALID);
        as(LE_TAN, HttpMethod.POST, "/api/medical-record", "{\"patientId\":" + P1 + ",\"healthPlanId\":999}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data").value("MR_400_REQ"));
        verify(locks, never()).patient(any());
        verify(locks, never()).invoice(any());
        verify(recordRepo, never()).save(any());
        verifyNoInteractions(labOrderService, invoiceService);
    }

    // ---------------- fix2 #2: hóa đơn chưa có bệnh nhân không được tự gán ----------------

    /**
     * Hóa đơn chưa gắn phiếu, bệnh nhân NULL, mang đủ dấu vết do server QR V1 tạo (payosOrder, CHUYEN_KHOAN, mã HD…):
     * các dấu vết này xác định LƯỢT QR nhưng không xác định BỆNH NHÂN, nên vẫn bị từ chối để đối soát. Body kèm "căn cứ"
     * do client tự khai (cờ qr, invoicePatientId) cũng không được chấp nhận.
     */
    @Test
    void createDirectRejectsInvoiceWithoutServerOwnerEvenWithQrTraceOrClientClaims() throws Exception {
        Invoice qr = new Invoice();
        qr.setId(72);
        qr.setCode("HD1761550000");
        qr.setPayosOrder(1761550000L);
        qr.setPaymentMethod(Invoice.PaymentMethod.CHUYEN_KHOAN);
        invoices.put(72, qr);
        for (String body : new String[]{
                "{\"patientId\":" + P1 + ",\"healthPlanId\":20,\"invoiceId\":72}",
                "{\"patientId\":" + P1 + ",\"healthPlanId\":20,\"invoiceId\":72,\"qr\":true,\"invoicePatientId\":" + P1 + "}"}) {
            as(LE_TAN, HttpMethod.POST, "/api/medical-record", body)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.data").value("MR_409_INVOICE_UNRECONCILED"));
        }
        assertThat(qr.getPatient()).isNull();
        assertThat(qr.getMedicalRecord()).isNull();
        verify(recordRepo, never()).save(any());
        verifyNoInteractions(labOrderService);
        verify(invoiceService, never()).save(any());
    }

    /** Quyết định dựa trên bản đọc khóa: bản nạp sẵn (giả lập snapshot cũ) nói "chưa gắn" nhưng bản khóa đã gắn. */
    @Test
    void createDirectDecidesOnTheLockedInvoiceNotAPreloadedCopy() throws Exception {
        Invoice stale = new Invoice();
        stale.setId(74);
        Invoice current = new Invoice();
        current.setId(74);
        current.setMedicalRecord(records.get(R_DONE_A));
        when(invoiceRepo.findById(74)).thenReturn(Optional.of(stale));
        invoices.put(74, current);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/medical-record",
                "{\"patientId\":" + P1 + ",\"healthPlanId\":20,\"invoiceId\":74}"), ErrorCode.MR_INVOICE_LINKED);
        verify(recordRepo, never()).save(any());
        verifyNoInteractions(labOrderService);
    }

    // ---------------- fix1 #2: đọc hiện hành sau khóa (thứ tự gọi + tái kiểm; KHÔNG chứng minh MySQL) ----------------

    private MedicalRecord staleCopyOf(MedicalRecord r, Doctor doctor) {
        MedicalRecord c = new MedicalRecord();
        c.setId(r.getId());
        c.setPatient(r.getPatient());
        c.setHealthPlan(r.getHealthPlan());
        c.setStatus(r.getStatus());
        c.setDoctor(doctor);
        c.setSymptoms(r.getSymptoms());
        c.setClinicalExamination(r.getClinicalExamination());
        c.setDiagnosis(r.getDiagnosis());
        c.setTreatmentPlan(r.getTreatmentPlan());
        c.setNote(r.getNote());
        return c;
    }

    @Test
    void completeUsesLockedLabsTakenAfterTheRecordLock() throws Exception {
        LabOrder done = new LabOrder();
        done.setId(1);
        done.setMedicalRecord(records.get(R_LABS));
        done.setHealthPlan(serviceD1);
        done.setStatus(LabOrder.TestStatus.HOAN_THANH);
        when(labRepo.findByMedicalRecordId(R_LABS)).thenReturn(List.of(done));   // truy vấn thường: snapshot cũ "đã xong"
        expectError(as(BS_A, HttpMethod.POST, "/api/medical-record/" + R_LABS + "/complete",
                clinical("ho", "kham", "cd", "kh", null, version(R_LABS))), ErrorCode.MR_LABS_PENDING);
        verify(labRepo, never()).findByMedicalRecordId(any());
        org.mockito.InOrder order = inOrder(locks);
        order.verify(locks).record(R_LABS);
        order.verify(locks).labsOfRecord(R_LABS);
        verify(recordRepo, never()).save(any());
    }

    @Test
    void draftDecidesOnTheLockedRecordNotAPreloadedCopy() throws Exception {
        MedicalRecord current = records.get(R_DRAFT_A);
        current.setDoctor(doctors.get(DOC_B));                              // đã đổi bác sĩ và commit trước khi A lấy khóa
        when(recordRepo.findById(R_DRAFT_A)).thenReturn(Optional.of(staleCopyOf(current, doctors.get(DOC_A))));
        expectError(as(BS_A, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                clinical("x", null, null, null, null, ContentVersion.of(staleCopyOf(current, doctors.get(DOC_A))))),
                ErrorCode.MR_FORBIDDEN);
        verify(recordRepo, never()).save(any());
        as(BS_B, HttpMethod.PUT, "/api/medical-record/" + R_DRAFT_A + "/draft",
                clinical("x", null, null, null, null, version(R_DRAFT_A))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("DONE"));
    }

    @Test
    void invoiceListAndCashPaymentAreStaffOnly() throws Exception {
        String pay = "{\"medicalRecordId\":" + R_DONE_A + ",\"healthPlanIds\":[7],\"totalAmount\":1000}";
        for (Integer actor : new Integer[]{BS_A, BN, LE_TAN_KHOA}) {
            as(actor, HttpMethod.GET, "/api/invoices", null).andExpect(status().isForbidden());
            as(actor, HttpMethod.POST, "/api/invoices/pay-cash", pay).andExpect(status().isForbidden());
        }
        expectError(as(null, HttpMethod.POST, "/api/invoices/pay-cash", pay), ErrorCode.UNAUTHENTICATED);
        verify(invoiceService, never()).findAll(any(), any(), any(), any(), any(), any());
        verify(invoiceService, never()).updatePaidAmount(any(), any());
        when(invoiceService.findAll(any(), any(), any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of(), org.springframework.data.domain.PageRequest.of(0, 10), 0));
        as(LE_TAN, HttpMethod.GET, "/api/invoices", null).andExpect(status().isOk());
        verify(invoiceService).findAll(any(), any(), any(), any(), any(), any());
    }

    // ================= MW-CASH-PAYMENT-F2: thu tiền mặt trên bản đọc khóa =================

    /**
     * Lễ tân thu tiền: workflow khóa phiếu → hóa đơn → dòng phí và truyền CHÍNH hóa đơn/dòng vừa khóa cho service, không đọc
     * lại collection hay truy vấn thường; số tiền chuyển nguyên giá trị để service so với số còn phải thu. InvoiceService là
     * mock ở đây (quy tắc đối soát có test riêng InvoiceServiceImplPayCashTest).
     */
    @Test
    void cashPaymentLocksRecordInvoiceAndLinesInOrderAndDecidesOnTheLockedRows() throws Exception {
        Invoice inv = new Invoice();
        inv.setId(77);
        com.dcm.demo.model.InvoiceDetail lockedLine = new com.dcm.demo.model.InvoiceDetail();
        lockedLine.setId(501);
        when(locks.invoiceOfRecord(R_DONE_A)).thenReturn(Optional.of(inv));
        when(locks.invoiceLines(77)).thenReturn(List.of(lockedLine));

        as(LE_TAN, HttpMethod.POST, "/api/invoices/pay-cash",
                "{\"medicalRecordId\":" + R_DONE_A + ",\"healthPlanIds\":[20],\"totalAmount\":50000}").andExpect(status().isOk());

        InOrder order = inOrder(locks, invoiceService);
        order.verify(locks).record(R_DONE_A);
        order.verify(locks).invoiceOfRecord(R_DONE_A);
        order.verify(locks).invoiceLines(77);
        order.verify(invoiceService).payCash(same(inv), eq(List.of(lockedLine)), eq(List.of(20)),
                argThat(a -> a.compareTo(new java.math.BigDecimal("50000")) == 0));
        verify(invoiceService, never()).updatePaidAmount(any(), any());
        verify(recordRepo, never()).findById(any());
    }

    @Test
    void cashPaymentRejectionsMapToTheirCodesAndInvalidRequestsTakeNoLock() throws Exception {
        Invoice inv = new Invoice();
        inv.setId(78);
        when(locks.invoiceOfRecord(R_DONE_A)).thenReturn(Optional.of(inv));
        when(locks.invoiceLines(78)).thenReturn(List.of());
        for (ErrorCode code : new ErrorCode[]{ErrorCode.PAY_AMBIGUOUS, ErrorCode.PAY_ALREADY_PAID, ErrorCode.PAY_AMOUNT_MISMATCH,
                ErrorCode.PAY_STALE, ErrorCode.PAY_UNRECONCILED}) {
            doThrow(new com.dcm.demo.exception.AppException(code)).when(invoiceService).payCash(any(), any(), any(), any());
            expectError(as(LE_TAN, HttpMethod.POST, "/api/invoices/pay-cash",
                    "{\"medicalRecordId\":" + R_DONE_A + ",\"healthPlanIds\":[20],\"totalAmount\":1}"), code);
        }
        reset(locks, invoiceService);
        for (String bad : new String[]{"{\"healthPlanIds\":[20],\"totalAmount\":1}",
                "{\"medicalRecordId\":" + R_DONE_A + ",\"healthPlanIds\":[],\"totalAmount\":1}",
                "{\"medicalRecordId\":" + R_DONE_A + ",\"healthPlanIds\":[20]}"}) {
            expectError(as(LE_TAN, HttpMethod.POST, "/api/invoices/pay-cash", bad), ErrorCode.PAY_INVALID);
        }
        verifyNoInteractions(locks, invoiceService);

        when(locks.record(anyInt())).thenReturn(null);
        expectError(as(LE_TAN, HttpMethod.POST, "/api/invoices/pay-cash",
                "{\"medicalRecordId\":424242,\"healthPlanIds\":[20],\"totalAmount\":1}"), ErrorCode.RECORD_NOTFOUND);
        when(locks.record(R_DONE_A)).thenReturn(records.get(R_DONE_A));
        when(locks.invoiceOfRecord(R_DONE_A)).thenReturn(Optional.empty());
        expectError(as(LE_TAN, HttpMethod.POST, "/api/invoices/pay-cash",
                "{\"medicalRecordId\":" + R_DONE_A + ",\"healthPlanIds\":[20],\"totalAmount\":1}"), ErrorCode.PAY_UNRECONCILED);
        verify(invoiceService, never()).payCash(any(), any(), any(), any());
    }
}
