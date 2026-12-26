package com.dcm.demo.controller;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.dto.request.PatientRequest;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.PatientMapperImpl;
import com.dcm.demo.mapper.AppointmentMapperImpl;
import com.dcm.demo.mapper.UserMapperImpl;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Relationship;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.RelationshipRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.impl.PatientServiceImpl;
import com.dcm.demo.service.impl.AppointmentServiceImpl;
import com.dcm.demo.service.impl.SendMessage;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.MedicalRecordAccess;
import com.dcm.demo.service.medical.PatientOwnershipGuard;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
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

import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MEDICAL-WORKFLOW-1: căn cứ sở hữu hồ sơ bệnh nhân. Security chain thật tới {@link PatientController};
 * {@link PatientOwnershipGuard}, {@link MedicalRecordAccess}, {@link PatientServiceImpl}, mapper sinh mã THẬT;
 * repository mock giữ dữ liệu giả. Không triển khai lại OTP liên kết (syncRelationship giữ nguyên, ngoài phạm vi).
 */
@SpringJUnitWebConfig(PatientOwnershipHttpTest.Config.class)
class PatientOwnershipHttpTest {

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
    @Import({SecurityConfig.class, PatientController.class, AppointmentController.class, GlobalExceptionHandler.class, MedicalRecordAccess.class,
            PatientOwnershipGuard.class})
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean BookingActorResolver bookingActorResolver(UserRepository repo) { return new BookingActorResolver(repo); }
        @Bean MedicalRecordRepository medicalRecordRepository() { return mock(MedicalRecordRepository.class); }
        @Bean RelationshipRepository relationshipRepository() { return mock(RelationshipRepository.class); }
        @Bean PatientRepository patientRepository() { return mock(PatientRepository.class); }
        @Bean AppointmentRepository appointmentRepository() { return mock(AppointmentRepository.class); }
        @Bean UserService userService() { return mock(UserService.class); }
        // fix1: đọc khóa bệnh nhân + đếm phiếu bằng bản giả; KHÔNG chứng minh khóa MySQL
        @Bean RowLocks rowLocks() { return mock(RowLocks.class); }
        // D8-PKG: phụ thuộc mới của AppointmentController, ngoài phạm vi test này
        @Bean com.dcm.demo.service.pkg.PackageAppointmentBooking packageAppointmentBooking() { return mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class); }
        @Bean com.dcm.demo.service.pkg.PackageSlotQuery packageSlotQuery() { return mock(com.dcm.demo.service.pkg.PackageSlotQuery.class); }
        @Bean com.dcm.demo.service.pkg.PackageCancelCommand packageCancelCommand() { return mock(com.dcm.demo.service.pkg.PackageCancelCommand.class); }
        @Bean
        PatientService patientService(PatientRepository repo, UserService users, UserRepository userRepo, BookingActorResolver resolver) {
            return new PatientServiceImpl(repo, users, new UserMapperImpl(), new PatientMapperImpl(), mock(SendMessage.class),
                    new com.dcm.demo.service.account.OwnerPhoneService(userRepo, repo), resolver);
        }
        @Bean
        AppointmentServiceImpl appointmentService(AppointmentRepository repo, PatientService patients, BookingActorResolver resolver) {
            // Only the read path is exercised in this test context.
            return new AppointmentServiceImpl(repo, new AppointmentMapperImpl(), null, patients, null,
                    new PatientMapperImpl(), null, null, null, null, null, null, null, resolver, null,
                    mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class));
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired UserRepository userRepo;
    @Autowired BookingActorResolver actorResolver;
    @Autowired RelationshipRepository relRepo;
    @Autowired PatientRepository patientRepo;
    @Autowired AppointmentRepository appointmentRepo;
    @Autowired UserService userService;
    @Autowired PatientService patientService;
    @Autowired RowLocks locks;
    MockMvc mvc;

    static final int ADMIN = 1, LE_TAN = 2, BS = 3, BN = 4, BN_CHUA_XAC_MINH = 5;
    static final int P_OWN = 100, P_OTHER = 101;

    final Map<Integer, User> users = new HashMap<>();
    final Map<Integer, Patient> patients = new HashMap<>();
    final Set<String> verifiedLinks = new HashSet<>();
    final Map<Integer, Long> recordCounts = new HashMap<>();

    @BeforeEach
    void setUp() {
        reset(userRepo, relRepo, patientRepo, appointmentRepo, userService, locks);
        users.clear(); patients.clear(); verifiedLinks.clear(); recordCounts.clear();
        user(ADMIN, User.Role.ADMIN);
        user(LE_TAN, User.Role.LE_TAN);
        user(BS, User.Role.BAC_SI);
        user(BN, User.Role.BENH_NHAN);
        user(BN_CHUA_XAC_MINH, User.Role.BENH_NHAN);
        patient(P_OWN, "0900000100", "Chu ho so");
        patient(P_OTHER, "0900000101", "Nguoi khac");
        verifiedLinks.add(P_OWN + ":" + BN);
        // BN_CHUA_XAC_MINH có liên kết verified=false với P_OWN → repository trả false cho truy vấn VerifiedTrue

        when(userRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(users.get(inv.<Integer>getArgument(0))));
        when(userService.getCurrentUser()).thenAnswer(inv -> actorResolver.currentActor().orElse(null));
        when(userService.createAccountByPhone(anyString())).thenAnswer(inv -> {
            User u = new User();
            u.setPhone(inv.getArgument(0));
            return u;
        });
        when(relRepo.existsByPatientIdAndUserIdAndVerifiedTrue(anyInt(), anyInt()))
                .thenAnswer(inv -> verifiedLinks.contains(inv.getArgument(0) + ":" + inv.getArgument(1)));
        when(patientRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(patients.get(inv.<Integer>getArgument(0))));
        when(patientRepo.save(any(Patient.class))).thenAnswer(inv -> inv.getArgument(0));
        when(locks.patient(anyInt())).thenAnswer(inv -> patients.get(inv.<Integer>getArgument(0)));
        when(locks.recordCountOfPatient(anyInt())).thenAnswer(inv -> recordCounts.getOrDefault(inv.<Integer>getArgument(0), 0L));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void jwtIssuedBeforeAccountLockCannotReadEitherMeEndpoint() throws Exception {
        User actor = users.get(BN);
        Patient own = patients.get(P_OWN);
        actor.setPhone(own.getPhone());
        Relationship legacy = new Relationship();
        legacy.setUser(actor);
        legacy.setPatient(own);
        legacy.setVerified(true);
        actor.setRelationships(java.util.List.of(legacy));
        when(patientRepo.findByPhone(own.getPhone())).thenReturn(Optional.of(own));
        Appointment appointment = new Appointment();
        appointment.setId(42);
        appointment.setPatient(own);
        appointment.setDoctor(new Doctor());
        PageRequest page = PageRequest.of(0, 10);
        when(appointmentRepo.findMyAppointment(P_OWN, null, null, page))
                .thenReturn(new PageImpl<>(java.util.List.of(appointment), page, 1));

        String bearer = "Bearer " + token(BN, actor.getRole().name());
        mvc.perform(request(HttpMethod.GET, "/api/patients/me").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(P_OWN));
        mvc.perform(request(HttpMethod.GET, "/api/appointments/me").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].id").value(42));

        actor.setStatus(false);
        clearInvocations(patientRepo, appointmentRepo);
        for (String endpoint : java.util.List.of("/api/patients/me", "/api/appointments/me")) {
            expectError(mvc.perform(request(HttpMethod.GET, endpoint).header("Authorization", bearer)),
                    ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        verifyNoInteractions(patientRepo, appointmentRepo);
    }

    @Test
    void myPatientReportsOnlyTheSelfLinkOfThePhoneSelectedPatient() throws Exception {
        User actor = users.get(BN);
        Patient own = patients.get(P_OWN);
        actor.setPhone(own.getPhone());
        when(patientRepo.findByPhone(own.getPhone())).thenReturn(Optional.of(own));

        Relationship self = new Relationship();
        self.setUser(actor);
        self.setPatient(own);
        self.setRelational("BAN_THAN");
        self.setVerified(false);
        Relationship relative = new Relationship();
        relative.setPatient(patients.get(P_OTHER));
        relative.setRelational("CON");
        relative.setVerified(true);
        actor.setRelationships(java.util.List.of(relative, self));
        expectError(as(BN, HttpMethod.GET, "/api/patients/me", null), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);

        self.setVerified(true);
        assertSelfLinkStatus("VERIFIED");
        self.setVerified(null);
        expectError(as(BN, HttpMethod.GET, "/api/patients/me", null), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);

        actor.setRelationships(java.util.List.of(relative));
        expectError(as(BN, HttpMethod.GET, "/api/patients/me", null), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        relative.setRelational("BAN_THAN");
        expectError(as(BN, HttpMethod.GET, "/api/patients/me", null), ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
    }

    private void assertSelfLinkStatus(String expected) throws Exception {
        as(BN, HttpMethod.GET, "/api/patients/me", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(P_OWN))
                .andExpect(jsonPath("$.data.selfLinkStatus").value(expected));
    }

    private void user(int id, User.Role role) {
        User u = User.builder().id(id).email("u" + id + "@pk-local.test").role(role).build();
        u.setStatus(true);
        users.put(id, u);
    }

    private void patient(int id, String phone, String name) {
        Patient p = new Patient();
        p.setId(id);
        p.setPhone(phone);
        p.setFullName(name);
        patients.put(id, p);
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

    private Patient savedPatient() {
        ArgumentCaptor<Patient> captor = ArgumentCaptor.forClass(Patient.class);
        verify(patientRepo).save(captor.capture());
        return captor.getValue();
    }

    // ---------------- POST /api/patients ----------------

    @Test
    void createWithAccountsIsStaffOnly() throws Exception {
        String body = "{\"fullName\":\"Moi\",\"phone\":\"0900000999\",\"phoneLink\":\"0900000998\"}";
        expectError(as(null, HttpMethod.POST, "/api/patients", body), ErrorCode.UNAUTHENTICATED);
        for (int actor : new int[]{BN, BS}) {
            expectError(as(actor, HttpMethod.POST, "/api/patients", body), ErrorCode.PATIENT_FORBIDDEN);
        }
        verify(patientRepo, never()).save(any());
        verify(userService, never()).createAccountByPhone(anyString());
    }

    @Test
    void staffCreateAlwaysMakesANewPatientEvenWithAnExistingId() throws Exception {
        as(LE_TAN, HttpMethod.POST, "/api/patients",
                "{\"id\":" + P_OTHER + ",\"fullName\":\"Ghi de\",\"phone\":\"0900000999\"}").andExpect(status().isOk());
        Patient saved = savedPatient();
        assertThat(saved.getId()).isNull();
        assertThat(saved.getRelationships()).extracting(Relationship::getVerified).containsExactly(true);
        assertThat(patients.get(P_OTHER).getFullName()).isEqualTo("Nguoi khac");
    }

    // ---------------- POST /api/patients/relationships ----------------

    @Test
    void addRelativeNeverMergesIntoAnExistingPatient() throws Exception {
        as(BN, HttpMethod.POST, "/api/patients/relationships",
                "{\"id\":" + P_OTHER + ",\"fullName\":\"Nguoi than\",\"relationshipName\":\"CON\"}").andExpect(status().isOk());
        Patient saved = savedPatient();
        assertThat(saved.getId()).isNull();
        assertThat(saved.getRelationships()).hasSize(1);
        Relationship link = saved.getRelationships().get(0);
        assertThat(link.getUser().getId()).isEqualTo(BN);
        assertThat(patients.get(P_OTHER).getFullName()).isEqualTo("Nguoi khac");
    }

    @Test
    void addRelativeIsForPatientAccountsOnly() throws Exception {
        for (int actor : new int[]{LE_TAN, BS}) {
            expectError(as(actor, HttpMethod.POST, "/api/patients/relationships", "{\"fullName\":\"X\"}"), ErrorCode.PATIENT_FORBIDDEN);
        }
        expectError(as(null, HttpMethod.POST, "/api/patients/relationships", "{\"fullName\":\"X\"}"), ErrorCode.UNAUTHENTICATED);
        verify(patientRepo, never()).save(any());
    }

    // ---------------- PUT /api/patients ----------------

    @Test
    void patientEditsOwnLinkedProfileButNotThePhone() throws Exception {
        as(BN, HttpMethod.PUT, "/api/patients",
                "{\"id\":" + P_OWN + ",\"fullName\":\"Ten moi\",\"phone\":\"0900000100\"}").andExpect(status().isOk());
        assertThat(patients.get(P_OWN).getFullName()).isEqualTo("Ten moi");
        clearInvocations(patientRepo);

        expectError(as(BN, HttpMethod.PUT, "/api/patients",
                "{\"id\":" + P_OWN + ",\"fullName\":\"Ten moi\",\"phone\":\"0900000777\"}"), ErrorCode.PATIENT_PHONE_LOCKED);
        verify(patientRepo, never()).save(any());
        verify(userService, never()).save(any());
        assertThat(patients.get(P_OWN).getPhone()).isEqualTo("0900000100");
    }

    @Test
    void patientCannotEditUnlinkedOrUnverifiedProfiles() throws Exception {
        expectError(as(BN, HttpMethod.PUT, "/api/patients", "{\"id\":" + P_OTHER + ",\"fullName\":\"Chiem\"}"),
                ErrorCode.PATIENT_FORBIDDEN);
        expectError(as(BN_CHUA_XAC_MINH, HttpMethod.PUT, "/api/patients", "{\"id\":" + P_OWN + ",\"fullName\":\"Chiem\"}"),
                ErrorCode.PATIENT_FORBIDDEN);
        expectError(as(BS, HttpMethod.PUT, "/api/patients", "{\"id\":" + P_OWN + ",\"fullName\":\"Chiem\"}"),
                ErrorCode.PATIENT_FORBIDDEN);
        expectError(as(BN, HttpMethod.PUT, "/api/patients", "{\"fullName\":\"Thieu id\"}"), ErrorCode.MR_REQUEST_INVALID);
        verify(patientRepo, never()).save(any());
        assertThat(patients.get(P_OTHER).getFullName()).isEqualTo("Nguoi khac");
        assertThat(patients.get(P_OWN).getFullName()).isEqualTo("Chu ho so");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {ADMIN, LE_TAN})
    void staffKeepsTheExistingEditFlowIncludingPhone(int staff) throws Exception {
        Patient patient = patients.get(P_OTHER);
        User account = users.get(BN);
        account.setPhone(patient.getPhone());
        Relationship self = new Relationship();
        self.setPatient(patient);
        self.setUser(account);
        self.setRelational("BAN_THAN");
        self.setVerified(true);
        patient.getRelationships().add(self);
        account.setRelationships(java.util.List.of(self));
        as(staff, HttpMethod.PUT, "/api/patients",
                "{\"id\":" + P_OTHER + ",\"fullName\":\"Sua boi le tan\",\"phone\":\"+84900000555\"}").andExpect(status().isOk());
        assertThat(patients.get(P_OTHER).getPhone()).isEqualTo("0900000555");
        assertThat(account.getPhone()).isEqualTo("0900000555");
        assertThat(patients.get(P_OTHER).getFullName()).isEqualTo("Sua boi le tan");
    }

    // ---------------- fix1 #1: SĐT trắng/rỗng/khác — đường HTTP thật tới service thật ----------------

    private void assertNoPhoneOrAccountChange() {
        verify(patientRepo, never()).save(any());
        verify(userService, never()).findByPhone(any());
        verify(userService, never()).save(any());
        assertThat(patients.get(P_OWN).getPhone()).isEqualTo("0900000100");
        assertThat(patients.get(P_OWN).getFullName()).isEqualTo("Chu ho so");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {" ", "", "   ", "\t", " 0900000100", "0900000100 ", "0900000777"})
    void patientCannotChangePhoneIncludingBlankOrPaddedValues(String phone) throws Exception {
        String json = new ObjectMapper().writeValueAsString(phone);
        expectError(as(BN, HttpMethod.PUT, "/api/patients",
                "{\"id\":" + P_OWN + ",\"fullName\":\"Ten moi\",\"phone\":" + json + "}"), ErrorCode.PATIENT_PHONE_LOCKED);
        assertNoPhoneOrAccountChange();
    }

    @Test
    void absentOrNullPhoneKeepsTheServerPhoneAndNeverTouchesAccounts() throws Exception {
        as(BN, HttpMethod.PUT, "/api/patients", "{\"id\":" + P_OWN + ",\"fullName\":\"Ten A\"}").andExpect(status().isOk());
        as(BN, HttpMethod.PUT, "/api/patients", "{\"id\":" + P_OWN + ",\"fullName\":\"Ten B\",\"phone\":null}").andExpect(status().isOk());
        as(BN, HttpMethod.PUT, "/api/patients", "{\"id\":" + P_OWN + ",\"fullName\":\"Ten C\",\"phone\":\"0900000100\"}")
                .andExpect(status().isOk());
        assertThat(patients.get(P_OWN).getPhone()).isEqualTo("0900000100");
        assertThat(patients.get(P_OWN).getFullName()).isEqualTo("Ten C");
        verify(userService, never()).findByPhone(any());
        verify(userService, never()).save(any());
    }

    // ---------------- fix1 #5: DELETE bệnh nhân ----------------

    @Test
    void deletePatientRequiresActiveStaffBeforeAnyDelete() throws Exception {
        expectError(as(null, HttpMethod.DELETE, "/api/patients/" + P_OTHER, null), ErrorCode.UNAUTHENTICATED);
        for (int actor : new int[]{BN, BS}) {
            expectError(as(actor, HttpMethod.DELETE, "/api/patients/" + P_OTHER, null), ErrorCode.PATIENT_FORBIDDEN);
        }
        verify(patientRepo, never()).delete(any(Patient.class));
        verify(patientRepo, never()).deleteById(any());
        assertThat(patients).containsKey(P_OTHER);
    }

    @Test
    void staffCannotDeleteAPatientWhoHasMedicalRecords() throws Exception {
        recordCounts.put(P_OTHER, 1L);
        for (int actor : new int[]{LE_TAN, ADMIN}) {
            expectError(as(actor, HttpMethod.DELETE, "/api/patients/" + P_OTHER, null), ErrorCode.PATIENT_HAS_RECORDS);
        }
        verify(patientRepo, never()).delete(any(Patient.class));
        // khóa bệnh nhân trước, rồi mới đếm phiếu bằng đọc khóa
        org.mockito.InOrder order = inOrder(locks);
        order.verify(locks).patient(P_OTHER);
        order.verify(locks).recordCountOfPatient(P_OTHER);
    }

    @Test
    void staffDeletesAPatientWithoutRecordsAndUnknownIdIs404() throws Exception {
        expectError(as(LE_TAN, HttpMethod.DELETE, "/api/patients/999", null), ErrorCode.MR_PATIENT_NOT_FOUND);
        verify(patientRepo, never()).delete(any(Patient.class));
        as(LE_TAN, HttpMethod.DELETE, "/api/patients/" + P_OTHER, null).andExpect(status().isNoContent());
        verify(patientRepo).delete(patients.get(P_OTHER));
    }

    // ---------------- đăng ký nội bộ (không qua controller) ----------------

    @Test
    void internalRegistrationStillCreatesAVerifiedLinkAndIgnoresClientId() {
        PatientRequest request = new PatientRequest();
        request.setId(P_OTHER);
        request.setFullName("Dang ky");
        User account = users.get(BN);
        patientService.createPatient(request, account);
        Patient saved = savedPatient();
        assertThat(saved.getId()).isNull();
        assertThat(saved.getRelationships()).singleElement()
                .satisfies(r -> {
                    assertThat(r.getUser()).isSameAs(account);
                    assertThat(r.getVerified()).isTrue();
                });
    }
}
