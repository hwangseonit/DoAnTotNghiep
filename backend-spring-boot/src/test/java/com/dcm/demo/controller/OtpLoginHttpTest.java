package com.dcm.demo.controller;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.UserMapper;
import com.dcm.demo.mapper.UserMapperImpl;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.impl.AuthServiceImpl;
import com.dcm.demo.service.impl.SendMessage;
import com.dcm.demo.service.impl.UserServiceImpl;
import com.dcm.demo.service.interfaces.AuthService;
import com.dcm.demo.service.interfaces.EmailService;
import com.dcm.demo.service.interfaces.JwtService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.otp.InMemoryOtpStore;
import com.dcm.demo.service.otp.LoginOtpSender;
import com.dcm.demo.service.otp.OtpChallengeService;
import com.dcm.demo.service.otp.OtpDeliveryException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OTP-1: HTTP qua security chain thật ({@link SecurityConfig}) tới {@link AuthController} và service thật
 * ({@link AuthServiceImpl}, {@link OtpChallengeService}, {@link UserServiceImpl}). Lưu trữ OTP là {@link InMemoryOtpStore}
 * (đồng hồ điều khiển được, KHÔNG phải Redis), kênh gửi là bản giả ghi lại mã; repository/patient service là mock dữ liệu
 * giả. Context tối thiểu, không Boot app, không nạp application.yml, không DB/Redis/SMS. Không chứng minh runtime thật.
 */
@SpringJUnitWebConfig(OtpLoginHttpTest.Config.class)
@TestPropertySource(properties = {"ID_PHONE=test", "API_KEY_PHONE=test"})
class OtpLoginHttpTest {

    static final byte[] SECRET = new byte[32];
    static {
        new java.security.SecureRandom().nextBytes(SECRET);
    }

    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(SECRET));
    }

    /** Kênh gửi giả: ghi lại (SĐT, mã) để test nhập đúng mã; có thể bật lỗi gửi. */
    static class CapturingSender implements LoginOtpSender {
        final List<String[]> sent = new ArrayList<>();
        RuntimeException failure;

        @Override
        public void send(String phone, String code) {
            if (failure != null) throw failure;
            sent.add(new String[]{phone, code});
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, AuthController.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean UserMapper userMapper() { return new UserMapperImpl(); }
        @Bean BookingActorResolver bookingActorResolver(UserRepository repo) { return new BookingActorResolver(repo); }
        @Bean AccountGuard accountGuard(BookingActorResolver resolver) { return new AccountGuard(resolver); }
        @Bean UserService userService(UserRepository repo, UserMapper mapper,
                                      @Qualifier("passwordEncoder") PasswordEncoder encoder, AccountGuard guard) {
            return new UserServiceImpl(repo, mapper, mock(EmailService.class), encoder, guard, new com.dcm.demo.service.account.OwnerPhoneService(repo, mock(com.dcm.demo.repository.PatientRepository.class)));
        }
        @Bean InMemoryOtpStore otpStore() { return new InMemoryOtpStore(); }
        @Bean CapturingSender loginOtpSender() { return new CapturingSender(); }
        @Bean OtpChallengeService otpChallengeService(InMemoryOtpStore store, CapturingSender sender, UserService users) {
            return new OtpChallengeService(store, sender, users);
        }
        @Bean JwtService jwtService() { return mock(JwtService.class); }
        @Bean PatientService patientService() { return mock(PatientService.class); }
        @Bean
        @SuppressWarnings("unchecked")
        AuthService authService(UserService userService, JwtService jwtService, PatientService patientService,
                                @Qualifier("passwordEncoder") PasswordEncoder encoder, UserMapper mapper, AccountGuard guard,
                                OtpChallengeService otp) {
            return new AuthServiceImpl(userService, jwtService, patientService, encoder, mapper,
                    mock(SendMessage.class), mock(RedisTemplate.class), guard, otp);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired UserRepository repo;
    @Autowired @Qualifier("passwordEncoder") PasswordEncoder encoder;
    @Autowired JwtService jwtService;
    @Autowired PatientService patientService;
    @Autowired InMemoryOtpStore store;
    @Autowired CapturingSender sender;
    MockMvc mvc;
    final ObjectMapper json = new ObjectMapper();
    final Map<String, User> byPhone = new HashMap<>();
    final Map<String, Patient> patients = new HashMap<>();

    static final String ACTIVE = "0900000004", LOCKED = "0900000005", NULL_STATUS = "0900000006",
            NO_PATIENT = "0900000007", UNKNOWN = "0900000999";

    @BeforeEach
    void setUp() {
        byPhone.clear();
        patients.clear();
        store.clear();
        store.nowMillis += 10_000_000L;          // bỏ cooldown/hạn mức của test trước
        store.failWith = null;
        sender.sent.clear();
        sender.failure = null;
        put(1, ACTIVE, true, "abc123", true);    // mật khẩu cũ ngắn, vẫn đăng nhập được
        put(2, LOCKED, false, "old-locked", true);
        put(3, NULL_STATUS, null, "old-null", true);
        put(4, NO_PATIENT, true, "old-nopatient", false);
        reset(repo, jwtService, patientService);
        when(repo.findAllByPhoneIn(any())).thenAnswer(inv -> inv.<java.util.List<String>>getArgument(0).stream().map(byPhone::get).filter(java.util.Objects::nonNull).toList());
        when(repo.findByEmailOrPhone(anyString(), anyString())).thenAnswer(inv -> byPhone.values().stream()
                .filter(u -> u.getPhone().equals(inv.getArgument(1)) || u.getEmail().equals(inv.getArgument(0))).findFirst());
        when(repo.findByEmail(anyString())).thenAnswer(inv -> byPhone.values().stream()
                .filter(u -> u.getEmail().equals(inv.getArgument(0))).findFirst());
        when(patientService.findByPhone(anyString())).thenAnswer(inv -> patients.get(inv.<String>getArgument(0)));
        when(jwtService.generate(anyInt(), anyString(), anyInt())).thenReturn("token-gia");
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private void put(int id, String phone, Boolean status, String rawPassword, boolean hasPatient) {
        User u = User.builder().id(id).phone(phone).email("u" + id + "@pk-local.test").name("User " + id)
                .role(User.Role.BENH_NHAN).password(encoder.encode(rawPassword)).build();
        u.setStatus(status);
        byPhone.put(phone, u);
        if (hasPatient) {
            Patient p = new Patient();
            p.setId(100 + id);
            p.setFullName("Bệnh nhân " + id);
            patients.put(phone, p);
            // CODEX-REVIEW-FIX: tài khoản cũ hợp lệ có liên kết đăng ký cũ (vai_tro NULL, đã xác thực) tới đúng hồ sơ theo số
            com.dcm.demo.model.Relationship legacy = new com.dcm.demo.model.Relationship();
            legacy.setUser(u);
            legacy.setPatient(p);
            legacy.setVerified(true);
            u.setRelationships(new ArrayList<>(List.of(legacy)));
        }
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Xin mã, trả challengeId; mã thật lấy từ kênh gửi giả. */
    private String issue(String phone) throws Exception {
        String body = postJson("/api/auth/send-otp", "{\"to\":\"" + phone + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("data").path("challengeId").asText();
    }

    private String lastCode() {
        return sender.sent.get(sender.sent.size() - 1)[1];
    }

    private ResultActions loginOtp(String phone, String challengeId, String code) throws Exception {
        String id = challengeId == null ? "" : ",\"challengeId\":\"" + challengeId + "\"";
        return postJson("/api/auth/login", "{\"username\":\"" + phone + "\",\"password\":\"" + code + "\",\"type\":\"OTP\"" + id + "}");
    }

    private void assertNoToken() {
        verify(jwtService, never()).generate(anyInt(), anyString(), anyInt());
    }

    // ---- xin mã ----

    @Test
    void sendOtpReturnsTheContractWithoutTheCodeAndTheSameShapeForUnknownLockedAndNullStatus() throws Exception {
        String body = postJson("/api/auth/send-otp", "{\"to\":\"" + ACTIVE + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challengeId").isString())
                .andExpect(jsonPath("$.data.resendAfterSeconds").value(60))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300))
                .andReturn().getResponse().getContentAsString();
        assertThat(sender.sent).hasSize(1);
        assertThat(body).doesNotContain(lastCode());
        JsonNode shape = json.readTree(body);

        for (String phone : List.of(UNKNOWN, LOCKED, NULL_STATUS)) {
            String other = postJson("/api/auth/send-otp", "{\"to\":\"" + phone + "\"}")
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            JsonNode node = json.readTree(other);
            assertThat(node.fieldNames()).toIterable().containsExactlyElementsOf(() -> shape.fieldNames());
            assertThat(node.path("data").fieldNames()).toIterable().containsExactlyElementsOf(() -> shape.path("data").fieldNames());
            assertThat(node.path("message").asText()).isEqualTo(shape.path("message").asText());
        }
        assertThat(sender.sent).hasSize(1);   // không gửi cho số chưa đăng ký/tài khoản khóa
    }

    @Test
    void resendWithinCooldownIs429WithRetryAfterHeader() throws Exception {
        issue(ACTIVE);
        store.advanceSeconds(15);
        postJson("/api/auth/send-otp", "{\"to\":\"" + ACTIVE + "\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "45"))
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_RESEND_COOLDOWN.getCode()));
    }

    /**
     * OTP-1-fix1: qua cấu hình CORS thật của {@link SecurityConfig}, request cross-origin từ web local (5173 → API) nhận 429
     * có Retry-After VÀ header này được expose cho JavaScript. MockMvc không phải trình duyệt: chỉ chứng minh server gửi
     * đúng header CORS, không chứng minh hàng rào CORS của trình duyệt thật.
     */
    @Test
    void crossOriginRateLimitExposesRetryAfterToTheBrowser() throws Exception {
        String origin = "http://127.0.0.1:5173";
        mvc.perform(post("/api/auth/send-otp").header(HttpHeaders.ORIGIN, origin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"to\":\"" + ACTIVE + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin));
        store.advanceSeconds(10);
        String exposed = mvc.perform(post("/api/auth/send-otp").header(HttpHeaders.ORIGIN, origin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"to\":\"" + ACTIVE + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "50"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
                .andReturn().getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS);
        assertThat(exposed).isNotNull();
        assertThat(java.util.Arrays.stream(exposed.split(",")).map(String::trim)).contains(HttpHeaders.RETRY_AFTER);

        // preflight của web local vẫn được chấp nhận như trước (không đổi origin/method/credentials)
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/api/auth/send-otp")
                        .header(HttpHeaders.ORIGIN, origin)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
    }

    @Test
    void deliveryOrStorageFailureIs503AndNeverReportsSent() throws Exception {
        sender.failure = new OtpDeliveryException("kênh gửi không khả dụng", null);
        postJson("/api/auth/send-otp", "{\"to\":\"" + ACTIVE + "\"}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_UNAVAILABLE.getCode()));
        sender.failure = null;
        store.nowMillis += 10_000_000L;
        store.failWith = new RedisConnectionFailureException("redis down");
        postJson("/api/auth/send-otp", "{\"to\":\"" + ACTIVE + "\"}").andExpect(status().isServiceUnavailable());
        loginOtp(ACTIVE, UUID.randomUUID().toString(), "123456").andExpect(status().isServiceUnavailable());
        assertNoToken();
    }

    // ---- đăng nhập OTP ----

    @Test
    void fixedCodeAndMissingChallengeNeverGrantAToken() throws Exception {
        loginOtp(ACTIVE, null, "123456")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_REQUEST_INVALID.getCode()));
        loginOtp(ACTIVE, UUID.randomUUID().toString(), "123456")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_CHALLENGE_EXPIRED.getCode()));
        String id = issue(ACTIVE);
        String wrong = lastCode().equals("123456") ? "654321" : "123456";
        loginOtp(ACTIVE, id, wrong)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_CODE_INVALID.getCode()));
        assertNoToken();
    }

    @Test
    void correctCodeForTheCurrentChallengeLogsInOnceAndCannotBeReused() throws Exception {
        String id = issue(ACTIVE);
        String code = lastCode();
        loginOtp(ACTIVE, id, code)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("token-gia"));
        verify(jwtService, times(1)).generate(eq(1), eq("BENH_NHAN"), eq(6000));   // giữ thời hạn JWT hiện có
        loginOtp(ACTIVE, id, code)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_CHALLENGE_EXPIRED.getCode()));
        verify(jwtService, times(1)).generate(anyInt(), anyString(), anyInt());
    }

    @Test
    void oldChallengeIsRejectedAfterResendAndTheNewOneStillWorks() throws Exception {
        String idA = issue(ACTIVE);
        String codeA = lastCode();
        store.advanceSeconds(60);
        String idB = issue(ACTIVE);
        String codeB = lastCode();
        loginOtp(ACTIVE, idA, codeA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_CHALLENGE_EXPIRED.getCode()));
        assertNoToken();
        loginOtp(ACTIVE, idB, codeB).andExpect(status().isOk());
    }

    @Test
    void fiveWrongCodesLockTheChallengeWith400NotA401() throws Exception {
        String id = issue(ACTIVE);
        String wrong = lastCode().equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 4; i++) {
            loginOtp(ACTIVE, id, wrong).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.data").value(ErrorCode.OTP_CODE_INVALID.getCode()));
        }
        loginOtp(ACTIVE, id, wrong).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_ATTEMPTS_EXCEEDED.getCode()));
        loginOtp(ACTIVE, id, lastCode()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_CHALLENGE_EXPIRED.getCode()));
        assertNoToken();
    }

    @Test
    void validOtpButAccountLockedOrNullStatusAfterIssueIs403WithoutToken() throws Exception {
        String id = issue(ACTIVE);
        String code = lastCode();
        byPhone.get(ACTIVE).setStatus(false);
        loginOtp(ACTIVE, id, code).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.AUTH_ACCOUNT_INACTIVE.getCode()));

        byPhone.get(ACTIVE).setStatus(true);
        store.advanceSeconds(60);
        String id2 = issue(ACTIVE);
        String code2 = lastCode();
        byPhone.get(ACTIVE).setStatus(null);
        loginOtp(ACTIVE, id2, code2).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.AUTH_ACCOUNT_INACTIVE.getCode()));
        assertNoToken();
        assertThat(byPhone.get(ACTIVE).getStatus()).isNull();   // không tự sửa dữ liệu
    }

    @Test
    void validOtpWithoutPatientProfileIs403AndMissingUserIsRejectedWithoutNpe() throws Exception {
        String id = issue(NO_PATIENT);
        loginOtp(NO_PATIENT, id, lastCode()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.AUTH_PATIENT_PROFILE_MISSING.getCode()));

        String id2 = issue(ACTIVE);
        String code2 = lastCode();
        byPhone.remove(ACTIVE);                                // tài khoản bị xóa sau khi xin mã
        loginOtp(ACTIVE, id2, code2).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.OTP_CODE_INVALID.getCode()));
        assertNoToken();
    }

    // ---- đăng nhập mật khẩu bệnh nhân và dashboard ----

    @Test
    void patientPasswordLoginKeepsBehaviourAndChecksStatusOnlyAfterCorrectPassword() throws Exception {
        postJson("/api/auth/login", "{\"username\":\"" + ACTIVE + "\",\"password\":\"abc123\",\"type\":\"PASSWORD\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.accessToken").value("token-gia"));
        // không gửi type: vẫn là đăng nhập mật khẩu, không NPE
        postJson("/api/auth/login", "{\"username\":\"" + ACTIVE + "\",\"password\":\"abc123\"}").andExpect(status().isOk());
        postJson("/api/auth/login", "{\"username\":\"" + ACTIVE + "\",\"password\":\"sai\",\"type\":\"PASSWORD\"}")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data").value(ErrorCode.AUTH_FAILED.getCode()));
        // tài khoản khóa: sai mật khẩu không lộ trạng thái; đúng mật khẩu → 403
        postJson("/api/auth/login", "{\"username\":\"" + LOCKED + "\",\"password\":\"sai\",\"type\":\"PASSWORD\"}")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data").value(ErrorCode.AUTH_FAILED.getCode()));
        postJson("/api/auth/login", "{\"username\":\"" + LOCKED + "\",\"password\":\"old-locked\",\"type\":\"PASSWORD\"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value(ErrorCode.AUTH_ACCOUNT_INACTIVE.getCode()));
        postJson("/api/auth/login", "{\"username\":\"" + NULL_STATUS + "\",\"password\":\"old-null\",\"type\":\"PASSWORD\"}")
                .andExpect(status().isForbidden());
        postJson("/api/auth/login", "{\"username\":\"" + NO_PATIENT + "\",\"password\":\"old-nopatient\",\"type\":\"PASSWORD\"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value(ErrorCode.AUTH_PATIENT_PROFILE_MISSING.getCode()));
        verify(jwtService, times(2)).generate(anyInt(), anyString(), anyInt());
    }

    @Test
    void dashboardLoginChecksStatusAfterCorrectPassword() throws Exception {
        byPhone.get(ACTIVE).setRole(User.Role.LE_TAN);
        byPhone.get(LOCKED).setRole(User.Role.LE_TAN);
        postJson("/api/auth/dashboard/login", "{\"username\":\"u1@pk-local.test\",\"password\":\"abc123\"}")
                .andExpect(status().isOk());
        verify(jwtService).generate(eq(1), eq("LE_TAN"), eq(600));                 // giữ thời hạn JWT dashboard
        postJson("/api/auth/dashboard/login", "{\"username\":\"u2@pk-local.test\",\"password\":\"sai\"}")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data").value(ErrorCode.AUTH_FAILED.getCode()));
        postJson("/api/auth/dashboard/login", "{\"username\":\"u2@pk-local.test\",\"password\":\"old-locked\"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value(ErrorCode.AUTH_ACCOUNT_INACTIVE.getCode()));
        postJson("/api/auth/dashboard/login", "{\"username\":\"u3@pk-local.test\",\"password\":\"old-null\"}")
                .andExpect(status().isForbidden());
        verify(jwtService, times(1)).generate(anyInt(), anyString(), anyInt());
        verify(repo, never()).save(any(User.class));                               // không tự sửa trạng thái
    }
}
