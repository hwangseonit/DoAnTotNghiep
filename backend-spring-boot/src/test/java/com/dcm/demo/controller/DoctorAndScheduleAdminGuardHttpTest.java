package com.dcm.demo.controller;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.DoctorMapper;
import com.dcm.demo.mapper.DoctorMapperImpl;
import com.dcm.demo.mapper.ScheduleMapper;
import com.dcm.demo.mapper.ScheduleMapperImpl;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DegreeRepository;
import com.dcm.demo.repository.DepartmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.account.OwnerPhoneService;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.impl.DoctorServiceImpl;
import com.dcm.demo.service.impl.MeService;
import com.dcm.demo.service.impl.ScheduleQueryService;
import com.dcm.demo.service.impl.ScheduleServiceImpl;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.ScheduleService;
import com.dcm.demo.service.interfaces.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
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
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DOCTOR-ADMIN-GUARD: kiểm bảo vệ quyền ADMIN qua security chain thật ({@link SecurityConfig}) tới
 * {@link DoctorController} (POST/PUT /api/doctors) và {@link ScheduleController} (POST /api/schedules).
 * Khách (ẩn danh) → 401; sai vai trò / tài khoản khóa / claim ADMIN giả → 403 trước mọi ghi DB;
 * ADMIN đang hoạt động → 200. GET /api/doctors vẫn mở cho khách.
 */
@SpringJUnitWebConfig(DoctorAndScheduleAdminGuardHttpTest.Config.class)
class DoctorAndScheduleAdminGuardHttpTest {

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
    @Import({SecurityConfig.class, DoctorController.class, ScheduleController.class,
            GlobalExceptionHandler.class, OwnerPhoneService.class})
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean PatientRepository patientRepository() { return mock(PatientRepository.class); }
        @Bean DoctorRepository doctorRepository() { return mock(DoctorRepository.class); }
        @Bean DegreeRepository degreeRepository() { return mock(DegreeRepository.class); }
        @Bean DepartmentRepository departmentRepository() { return mock(DepartmentRepository.class); }
        @Bean ScheduleRepository scheduleRepository() { return mock(ScheduleRepository.class); }
        @Bean LeaveRepository leaveRepository() { return mock(LeaveRepository.class); }
        @Bean BookingActorResolver bookingActorResolver(UserRepository repo) { return new BookingActorResolver(repo); }
        @Bean AccountGuard accountGuard(BookingActorResolver resolver) { return new AccountGuard(resolver); }
        @Bean DoctorMapper doctorMapper() { return new DoctorMapperImpl(); }
        @Bean ScheduleMapper scheduleMapper() { return new ScheduleMapperImpl(); }
        @Bean DoctorService doctorService(UserRepository users,
                                          @Qualifier("passwordEncoder") PasswordEncoder encoder,
                                          DoctorRepository doctors, OwnerPhoneService phones,
                                          DegreeRepository degrees, DoctorMapper mapper,
                                          DepartmentRepository departments, AccountGuard guard) {
            return new DoctorServiceImpl(mock(UserService.class), encoder, doctors, phones, degrees, mapper, departments, guard);
        }
        @Bean ScheduleService scheduleService(DoctorService doctorService, ScheduleRepository schedules,
                                              LeaveRepository leaves, ScheduleMapper mapper, AccountGuard guard,
                                              DoctorRepository doctors) {
            return new ScheduleServiceImpl(doctorService, mock(UserService.class), schedules, leaves,
                    mapper, mock(ScheduleQueryService.class), guard, doctors);
        }
        @Bean MeService meService() { return mock(MeService.class); }
    }

    @Autowired WebApplicationContext context;
    @Autowired UserRepository userRepo;
    @Autowired DoctorRepository doctorRepo;
    @Autowired DegreeRepository degreeRepo;
    @Autowired DepartmentRepository departmentRepo;
    @Autowired ScheduleRepository scheduleRepo;

    MockMvc mvc;
    final Map<Integer, User> users = new HashMap<>();

    static final int ADMIN = 1, LE_TAN = 2, BAC_SI = 3, BENH_NHAN = 4, ADMIN_LOCKED = 5, ADMIN_NULL = 6;

    static final String CREATE_DOCTOR_JSON = """
            {"fullName":"Bác Sĩ Mới","phone":"0911111111","address":"Hà Nội","birth":"1990-05-01","gender":"NAM","departmentId":1,"degreeId":1,"exp":5,"email":"bsmoi@example.com","profileImage":"http://127.0.0.1:5173/doctors/moi.jpg"}
            """;
    static final String UPDATE_DOCTOR_JSON = """
            {"id":10,"fullName":"Bác Sĩ Sửa","phone":"0911111111","address":"Hà Nội","birth":"1990-05-01","gender":"NAM","departmentId":1,"degreeId":1,"exp":6,"profileImage":"http://127.0.0.1:5173/doctors/sua.jpg"}
            """;
    static final String CREATE_SCHEDULE_JSON = """
            {"doctorId":10,"day":"MONDAY","startTime":"08:00","endTime":"09:00"}
            """;

    @BeforeEach
    void setUp() {
        users.clear();
        put(ADMIN, User.Role.ADMIN, true);
        put(LE_TAN, User.Role.LE_TAN, true);
        put(BAC_SI, User.Role.BAC_SI, true);
        put(BENH_NHAN, User.Role.BENH_NHAN, true);
        put(ADMIN_LOCKED, User.Role.ADMIN, false);
        put(ADMIN_NULL, User.Role.ADMIN, null);

        reset(userRepo, doctorRepo, degreeRepo, departmentRepo, scheduleRepo);
        when(userRepo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(users.get(inv.<Integer>getArgument(0))));
        when(userRepo.findAllByPhoneIn(any())).thenReturn(List.of());

        Degree degree = new Degree();
        degree.setDegreeId(1);
        degree.setCode("BS");
        degree.setDegreeName("Bác sĩ");
        degree.setExaminationFee(new BigDecimal("100000"));
        Department department = new Department();
        department.setId(1);
        department.setName("Khoa Nội");
        department.setRooms(new ArrayList<>());

        Doctor existing = new Doctor();
        existing.setId(10);
        existing.setFullName("Bác Sĩ Cũ");
        existing.setPosition("BS. Bác Sĩ Cũ");
        existing.setDegree(degree);
        existing.setDepartment(department);
        existing.setProfileImage("/doctors/cu.jpg");

        when(degreeRepo.findById(1)).thenReturn(Optional.of(degree));
        when(departmentRepo.findById(1)).thenReturn(Optional.of(department));
        when(doctorRepo.findById(10)).thenReturn(Optional.of(existing));
        when(doctorRepo.lockById(10)).thenReturn(Optional.of(existing));
        when(doctorRepo.findAllByOrderByDepartmentIdAscDegreeExaminationFeeDesc()).thenReturn(List.of(existing));
        when(doctorRepo.save(any(Doctor.class))).thenAnswer(inv -> {
            Doctor d = inv.getArgument(0);
            if (d.getId() == null) d.setId(99);
            return d;
        });
        List<Schedule> savedSchedules = new ArrayList<>();
        when(scheduleRepo.findByDayAndDoctorId(any(), anyInt())).thenAnswer(inv -> {
            var day = inv.getArgument(0);
            int docId = inv.getArgument(1);
            return savedSchedules.stream()
                    .filter(s -> s.getDay() == day && s.getDoctor() != null && docId == s.getDoctor().getId())
                    .toList();
        });
        when(scheduleRepo.save(any(Schedule.class))).thenAnswer(inv -> {
            Schedule s = inv.getArgument(0);
            if (s.getId() == null) s.setId(55 + savedSchedules.size());
            savedSchedules.add(s);
            return s;
        });

        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private void put(int id, User.Role role, Boolean status) {
        User u = new User();
        u.setId(id);
        u.setRole(role);
        u.setStatus(status);
        u.setName("User " + id);
        u.setPhone("090000000" + id);
        users.put(id, u);
    }

    private static String token(int userId, String role) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(String.valueOf(userId))
                .claim("role", role)
                .issueTime(new Date())
                .expirationTime(new Date(System.currentTimeMillis() + 300_000))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        return jwt.serialize();
    }

    private ResultActions call(HttpMethod method, String url, Integer actorId, String tokenRole, String body)
            throws Exception {
        MockHttpServletRequestBuilder req = request(method, url);
        if (body != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (actorId != null) {
            req.header("Authorization", "Bearer " + token(actorId, tokenRole));
        }
        return mvc.perform(req);
    }

    static Stream<Arguments> protectedEndpoints() {
        return Stream.of(
                Arguments.of(HttpMethod.POST, "/api/doctors", CREATE_DOCTOR_JSON),
                Arguments.of(HttpMethod.PUT, "/api/doctors", UPDATE_DOCTOR_JSON),
                Arguments.of(HttpMethod.DELETE, "/api/doctors/10", null),
                Arguments.of(HttpMethod.POST, "/api/schedules", CREATE_SCHEDULE_JSON),
                Arguments.of(HttpMethod.DELETE, "/api/schedules/55", null)
        );
    }

    private void assertNoWritesOrDeletes() {
        verify(doctorRepo, never()).save(any());
        verify(doctorRepo, never()).deleteById(any());
        verify(scheduleRepo, never()).save(any());
        verify(scheduleRepo, never()).deleteById(any());
    }

    @ParameterizedTest
    @MethodSource("protectedEndpoints")
    void anonymousGuestGets401BeforeAnyWrite(HttpMethod method, String url, String body) throws Exception {
        call(method, url, null, null, body)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.data").value("AUTH_401_REQUIRED"));
        assertNoWritesOrDeletes();
    }

    @ParameterizedTest
    @MethodSource("protectedEndpoints")
    void nonAdminRolesGet403BeforeAnyWrite(HttpMethod method, String url, String body) throws Exception {
        for (int actor : new int[]{LE_TAN, BAC_SI, BENH_NHAN}) {
            call(method, url, actor, users.get(actor).getRole().name(), body)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.data").value("ACCOUNT_403"));
        }
        assertNoWritesOrDeletes();
    }

    @ParameterizedTest
    @MethodSource("protectedEndpoints")
    void forgedAdminClaimWithNonAdminDbRoleGets403(HttpMethod method, String url, String body) throws Exception {
        call(method, url, BENH_NHAN, "ADMIN", body)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value("ACCOUNT_403"));
        assertNoWritesOrDeletes();
    }

    @ParameterizedTest
    @MethodSource("protectedEndpoints")
    void lockedOrNullAdminGets403(HttpMethod method, String url, String body) throws Exception {
        for (int actor : new int[]{ADMIN_LOCKED, ADMIN_NULL}) {
            call(method, url, actor, "ADMIN", body)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.data").value("ACCOUNT_403"));
        }
        assertNoWritesOrDeletes();
    }

    @Test
    void activeAdminCanCreateAndUpdateDoctorAndCreateSchedule() throws Exception {
        call(HttpMethod.POST, "/api/doctors", ADMIN, "ADMIN", CREATE_DOCTOR_JSON)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(99))
                .andExpect(jsonPath("$.data.profileImage").value("http://127.0.0.1:5173/doctors/moi.jpg"));

        call(HttpMethod.PUT, "/api/doctors", ADMIN, "ADMIN", UPDATE_DOCTOR_JSON)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(10))
                .andExpect(jsonPath("$.data.profileImage").value("http://127.0.0.1:5173/doctors/sua.jpg"));

        call(HttpMethod.POST, "/api/schedules", ADMIN, "ADMIN", CREATE_SCHEDULE_JSON)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(55))
                .andExpect(jsonPath("$.data.day").value("MONDAY"));
    }

    @Test
    void activeAdminCanDeleteDoctorAndSchedule() throws Exception {
        call(HttpMethod.DELETE, "/api/doctors/10", ADMIN, "ADMIN", null)
                .andExpect(status().isOk());
        verify(doctorRepo).deleteById(10);

        call(HttpMethod.DELETE, "/api/schedules/55", ADMIN, "ADMIN", null)
                .andExpect(status().isOk());
        verify(scheduleRepo).deleteById(55);
    }

    @Test
    void publicDoctorsListRemainsAccessibleToGuest() throws Exception {
        mvc.perform(request(HttpMethod.GET, "/api/doctors"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].profileImage").value("/doctors/cu.jpg"));
    }

    @Test
    void postWithIdIsRejectedBeforeSaving() throws Exception {
        String doctorWithId = """
                {"id":10,"fullName":"Ghi Đè","phone":"0911111111","address":"Hà Nội","birth":"1990-05-01","gender":"NAM","departmentId":1,"degreeId":1,"exp":5,"email":"x@example.com"}
                """;
        String scheduleWithId = """
                {"id":55,"doctorId":10,"day":"MONDAY","startTime":"08:00","endTime":"09:00"}
                """;

        call(HttpMethod.POST, "/api/doctors", ADMIN, "ADMIN", doctorWithId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("REQ_400_ID_NOT_ALLOWED"));

        call(HttpMethod.POST, "/api/schedules", ADMIN, "ADMIN", scheduleWithId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("REQ_400_ID_NOT_ALLOWED"));

        assertNoWritesOrDeletes();
        verify(doctorRepo, never()).lockById(any());
    }

    @Test
    void createScheduleRequiresDoctorIdAndDay() throws Exception {
        call(HttpMethod.POST, "/api/schedules", ADMIN, "ADMIN",
                "{\"doctorId\":10,\"startTime\":\"08:00\",\"endTime\":\"09:00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("SCH_400_REQ"));

        call(HttpMethod.POST, "/api/schedules", ADMIN, "ADMIN",
                "{\"day\":\"MONDAY\",\"startTime\":\"08:00\",\"endTime\":\"09:00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("SCH_400_REQ"));

        assertNoWritesOrDeletes();
        verify(doctorRepo, never()).lockById(any());
    }

    @Test
    void duplicateScheduleSubmitIsRejectedWith409AndSavedOnlyOnce() throws Exception {
        call(HttpMethod.POST, "/api/schedules", ADMIN, "ADMIN", CREATE_SCHEDULE_JSON)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(55));

        call(HttpMethod.POST, "/api/schedules", ADMIN, "ADMIN", CREATE_SCHEDULE_JSON)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value("SCH_409_DUPLICATE"));

        verify(doctorRepo, times(2)).lockById(10);
        verify(scheduleRepo, times(1)).save(any(Schedule.class));
    }
}
