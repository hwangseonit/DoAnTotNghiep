package com.dcm.demo.controller;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.UserMapper;
import com.dcm.demo.mapper.UserMapperImpl;
import com.dcm.demo.mapper.PatientMapperImpl;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Relationship;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.account.OwnerPhoneService;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.impl.AuthServiceImpl;
import com.dcm.demo.service.impl.MeService;
import com.dcm.demo.service.impl.NotificationSendingService;
import com.dcm.demo.service.impl.PatientServiceImpl;
import com.dcm.demo.service.impl.SendMessage;
import com.dcm.demo.service.impl.UserServiceImpl;
import com.dcm.demo.service.interfaces.AuthService;
import com.dcm.demo.service.interfaces.EmailService;
import com.dcm.demo.service.interfaces.JwtService;
import com.dcm.demo.service.interfaces.NotificationService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.PatientOwnershipGuard;
import com.dcm.demo.service.otp.OtpChallengeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ACCOUNT-GUARD-1: HTTP qua security chain thật ({@link SecurityConfig}: JWT resource server, whitelist hiện hành) tới
 * {@link UserController}/{@link AuthController} và service thật ({@link UserServiceImpl}, {@link AuthServiceImpl},
 * {@link AccountGuard}, {@link BookingActorResolver}). Context Spring tối thiểu, KHÔNG Boot ứng dụng, không nạp
 * application.yml, không DB/Redis/adapter ngoài: {@link UserRepository} là mock giữ dữ liệu giả trong bộ nhớ; secret JWT
 * sinh ngẫu nhiên cho lượt test. Không chứng minh MySQL/runtime thật.
 */
@SpringJUnitWebConfig(AccountGuardHttpTest.Config.class)
@TestPropertySource(properties = {"ID_PHONE=test", "API_KEY_PHONE=test"})
class AccountGuardHttpTest {

    static final byte[] SECRET = new byte[32];
    static {
        new java.security.SecureRandom().nextBytes(SECRET);
    }

    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(SECRET));
    }

    static final String STRONG = "mat-khau-moi-du-15";           // 18 ký tự
    static final String STRONG_2 = "mat-khau-thu-hai-du-15";

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, UserController.class, AuthController.class, PatientController.class, GlobalExceptionHandler.class, OwnerPhoneService.class})
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean UserMapper userMapper() { return new UserMapperImpl(); }
        @Bean BookingActorResolver bookingActorResolver(UserRepository repo) { return new BookingActorResolver(repo); }
        @Bean AccountGuard accountGuard(BookingActorResolver resolver) { return new AccountGuard(resolver); }
        @Bean UserService userService(UserRepository repo, UserMapper mapper,
                                      @Qualifier("passwordEncoder") PasswordEncoder encoder, AccountGuard guard, OwnerPhoneService phones) {
            return new UserServiceImpl(repo, mapper, mock(EmailService.class), encoder, guard, phones);
        }
        @Bean JwtService jwtService() { return mock(JwtService.class); }
        @Bean PatientRepository patientRepository() { return mock(PatientRepository.class); }
        @Bean PatientOwnershipGuard patientOwnershipGuard() { return mock(PatientOwnershipGuard.class); }
        @Bean PatientService patientService(PatientRepository repo, UserService users, UserMapper mapper,
                                            OwnerPhoneService phones, BookingActorResolver resolver) {
            return new PatientServiceImpl(repo, users, mapper, new PatientMapperImpl(), mock(SendMessage.class), phones, resolver);
        }
        @Bean OtpChallengeService otpChallengeService() { return mock(OtpChallengeService.class); }
        @Bean
        @SuppressWarnings("unchecked")
        AuthService authService(UserService userService, JwtService jwtService, PatientService patientService,
                                @Qualifier("passwordEncoder") PasswordEncoder encoder, UserMapper mapper, AccountGuard guard,
                                OtpChallengeService otp) {
            return new AuthServiceImpl(userService, jwtService, patientService, encoder, mapper,
                    mock(SendMessage.class), mock(RedisTemplate.class), guard, otp);
        }
        @Bean MeService meService() { return mock(MeService.class); }
        @Bean NotificationService notificationService() { return mock(NotificationService.class); }
        @Bean NotificationSendingService notificationSendingService() { return mock(NotificationSendingService.class); }
    }

    @Autowired WebApplicationContext context;
    @Autowired UserRepository repo;
    @Autowired UserService userService;
    @Autowired @Qualifier("passwordEncoder") PasswordEncoder encoder;
    @Autowired JwtService jwtService;
    @Autowired PatientRepository patientRepo;
    @Autowired OtpChallengeService otp;
    MockMvc mvc;
    final Map<Integer, User> users = new HashMap<>();

    static final int ADMIN = 1, ADMIN_2 = 2, LE_TAN = 3, BAC_SI = 4, BENH_NHAN = 5, ADMIN_LOCKED = 6, ADMIN_NULL = 7;

    @BeforeEach
    void setUp() {
        users.clear();
        put(ADMIN, User.Role.ADMIN, true, "old-admin-pw");
        put(ADMIN_2, User.Role.ADMIN, true, "old-admin2-pw");
        put(LE_TAN, User.Role.LE_TAN, true, "old-letan");
        put(BAC_SI, User.Role.BAC_SI, true, "old-bacsi");
        put(BENH_NHAN, User.Role.BENH_NHAN, true, "abc123");       // mật khẩu cũ ngắn: vẫn đăng nhập/đổi được
        put(ADMIN_LOCKED, User.Role.ADMIN, false, "old-locked");
        put(ADMIN_NULL, User.Role.ADMIN, null, "old-null");
        org.mockito.Mockito.reset(repo, patientRepo);
        clearInvocations(jwtService);
        when(repo.findById(anyInt())).thenAnswer(inv -> Optional.ofNullable(users.get(inv.<Integer>getArgument(0))));
        when(repo.findAllByPhoneIn(any())).thenAnswer(inv -> users.values().stream()
                .filter(user -> user.getPhone() != null && inv.<List<String>>getArgument(0).contains(user.getPhone())).toList());
        when(patientRepo.save(any(Patient.class))).thenAnswer(inv -> inv.getArgument(0));
        when(repo.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId(100 + users.size());
            users.put(u.getId(), u);
            return u;
        });
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private void put(int id, User.Role role, Boolean status, String rawPassword) {
        User u = User.builder().id(id).email("u" + id + "@pk-local.test").name("User " + id).role(role)
                .password(encoder.encode(rawPassword)).build();
        u.setStatus(status);
        users.put(id, u);
    }

    /** JWT HS256 cùng dạng JwtServiceImpl: subject = id, claim role (có thể khác role trong DB). */
    static String token(int userId, String role) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(String.valueOf(userId)).claim("role", role)
                .expirationTime(new Date(System.currentTimeMillis() + 600_000)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        return jwt.serialize();
    }

    private ResultActions call(MockHttpServletRequestBuilder builder, Integer actorId, String tokenRole, String body)
            throws Exception {
        if (actorId != null) builder.header("Authorization", "Bearer " + token(actorId, tokenRole));
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(builder);
    }

    private ResultActions callAs(int actorId, HttpMethod method, String url, String body) throws Exception {
        return call(request(method, url), actorId, users.get(actorId).getRole().name(), body);
    }

    private void assertNoWrite() {
        verify(repo, never()).save(any(User.class));
        verify(repo, never()).deleteById(anyInt());
    }

    // ---- 4 endpoint quản trị: ẩn danh / sai role / khóa / NULL / role token giả ----

    static Stream<Arguments> adminEndpoints() {
        String create = "{\"email\":\"moi@pk-local.test\",\"name\":\"Moi\",\"phone\":\"0900000099\",\"role\":\"ADMIN\",\"password\":\"" + STRONG + "\"}";
        String update = "{\"id\":" + LE_TAN + ",\"email\":\"x@pk-local.test\",\"name\":\"X\",\"role\":\"ADMIN\"}";
        String reset = "{\"id\":" + LE_TAN + ",\"newPassword\":\"" + STRONG + "\"}";
        return Stream.of(
                Arguments.of(HttpMethod.POST, "/api/users", create),
                Arguments.of(HttpMethod.PUT, "/api/users", update),
                Arguments.of(HttpMethod.DELETE, "/api/users/" + BAC_SI, null),
                Arguments.of(HttpMethod.POST, "/api/users/change-password", reset));
    }

    @ParameterizedTest
    @MethodSource("adminEndpoints")
    void anonymousIs401BeforeAnyWrite(HttpMethod method, String url, String body) throws Exception {
        call(request(method, url), null, null, body)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.data").value(ErrorCode.UNAUTHENTICATED.getCode()));
        assertNoWrite();
    }

    @ParameterizedTest
    @MethodSource("adminEndpoints")
    void nonAdminRolesAre403BeforeAnyWrite(HttpMethod method, String url, String body) throws Exception {
        for (int actor : new int[]{LE_TAN, BAC_SI, BENH_NHAN}) {
            callAs(actor, method, url, body)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_FORBIDDEN.getCode()));
        }
        assertNoWrite();
    }

    @ParameterizedTest
    @MethodSource("adminEndpoints")
    void lockedOrNullStatusAdminIs403BeforeAnyWrite(HttpMethod method, String url, String body) throws Exception {
        for (int actor : new int[]{ADMIN_LOCKED, ADMIN_NULL}) {
            callAs(actor, method, url, body)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_FORBIDDEN.getCode()));
        }
        assertNoWrite();
    }

    @ParameterizedTest
    @MethodSource("adminEndpoints")
    void roleClaimInTokenIsNotTrustedOverDatabase(HttpMethod method, String url, String body) throws Exception {
        // token ghi ADMIN nhưng DB là LE_TAN
        call(request(method, url), LE_TAN, "ADMIN", body)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_FORBIDDEN.getCode()));
        assertNoWrite();
    }

    @Test
    void invalidTokenIsRejectedBySecurityChain() throws Exception {
        mvc.perform(request(HttpMethod.PUT, "/api/users").header("Authorization", "Bearer khong-phai-jwt")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"id\":3,\"role\":\"ADMIN\"}"))
                .andExpect(status().isUnauthorized());
        assertNoWrite();
    }

    // ---- POST /api/users ----

    @Test
    void nonAdminCannotCreateAnAdminToBypass() throws Exception {
        String body = "{\"email\":\"vong@pk-local.test\",\"name\":\"Vong\",\"role\":\"ADMIN\",\"password\":\"" + STRONG + "\"}";
        callAs(LE_TAN, HttpMethod.POST, "/api/users", body).andExpect(status().isForbidden());
        call(request(HttpMethod.POST, "/api/users"), null, null, body).andExpect(status().isUnauthorized());
        assertNoWrite();
        assertThat(users.values()).noneMatch(u -> "vong@pk-local.test".equals(u.getEmail()));
    }

    @Test
    void adminCreatesAccountWithPasswordHashedOnceAndNoPasswordInResponse() throws Exception {
        String raw = "  mat khau co dau cach  ";                      // không trim
        String body = "{\"id\":" + LE_TAN + ",\"email\":\"bs-moi@pk-local.test\",\"name\":\"BS Moi\",\"phone\":\"0900000098\","
                + "\"role\":\"BAC_SI\",\"password\":\"" + raw + "\"}";
        String response = callAs(ADMIN, HttpMethod.POST, "/api/users", body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("BAC_SI"))
                .andReturn().getResponse().getContentAsString();

        assertThat(response).doesNotContain("password").doesNotContain(raw.trim()).doesNotContain("$2a$");
        User created = users.values().stream().filter(u -> "bs-moi@pk-local.test".equals(u.getEmail())).findFirst().orElseThrow();
        assertThat(created.getId()).isNotEqualTo(LE_TAN);                // id client gửi bị bỏ, không ghi đè
        assertThat(users.get(LE_TAN).getEmail()).isEqualTo("u3@pk-local.test");
        assertThat(created.getPassword()).isNotEqualTo(raw).startsWith("$2");
        assertThat(encoder.matches(raw, created.getPassword())).isTrue();
        assertThat(encoder.matches(raw.trim(), created.getPassword())).isFalse();
        assertThat(created.getStatus()).isTrue();
    }

    @Test
    void createRejectsMissingRoleInvalidRoleAndPasswordOutsidePolicy() throws Exception {
        callAs(ADMIN, HttpMethod.POST, "/api/users", "{\"email\":\"a@pk-local.test\",\"password\":\"" + STRONG + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_ROLE_INVALID.getCode()));
        callAs(ADMIN, HttpMethod.POST, "/api/users", "{\"email\":\"a@pk-local.test\",\"role\":\"SIEU_ADMIN\",\"password\":\"" + STRONG + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.REQUEST_MALFORMED.getCode()));
        callAs(ADMIN, HttpMethod.POST, "/api/users", "{\"email\":\"a@pk-local.test\",\"role\":\"LE_TAN\",\"password\":\"12345678901234\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_TOO_SHORT.getCode()));
        callAs(ADMIN, HttpMethod.POST, "/api/users", "{\"email\":\"a@pk-local.test\",\"role\":\"LE_TAN\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_TOO_SHORT.getCode()));
        callAs(ADMIN, HttpMethod.POST, "/api/users", "{\"email\":\"a@pk-local.test\",\"role\":\"LE_TAN\",\"password\":\"" + "a".repeat(73) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_TOO_LONG.getCode()));
        assertNoWrite();
    }

    // ---- PUT /api/users ----

    private String updatePhoneBody(String phoneField) {
        return "{\"id\":" + LE_TAN + ",\"email\":\"lt@pk-local.test\",\"name\":\"LT\",\"role\":\"LE_TAN\"" + phoneField + "}";
    }

    @Test
    void adminUpdatesPhoneAndCanReadAndFindTheAccountByItsNewPhone() throws Exception {
        users.get(LE_TAN).setPhone("0900000001");
        String body = updatePhoneBody(",\"phone\":\"0900000002\"");
        callAs(ADMIN, HttpMethod.PUT, "/api/users", body)
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("0900000002"));
        verify(repo).save(users.get(LE_TAN));
        callAs(ADMIN, HttpMethod.GET, "/api/users/" + LE_TAN, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.phone").value("0900000002"));
        assertThat(userService.findByPhone("0900000002").map(User::getId)).contains(LE_TAN);
        assertThat(userService.findByPhone("0900000001")).isEmpty();
        callAs(ADMIN, HttpMethod.PUT, "/api/users", body)
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"phone\":null", ",\"phone\":\"\"", ",\"phone\":\"   \""})
    void missingOrBlankPhoneKeepsOldPhone(String phoneField) throws Exception {
        users.get(LE_TAN).setPhone("0900000001");
        callAs(ADMIN, HttpMethod.PUT, "/api/users", updatePhoneBody(phoneField))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("0900000001"));
    }

    @Test
    void duplicateOrInvalidPhoneIsRejectedBeforeSaving() throws Exception {
        users.get(LE_TAN).setPhone("0900000001");
        users.get(BAC_SI).setPhone("0900000002");
        callAs(ADMIN, HttpMethod.PUT, "/api/users", updatePhoneBody(",\"phone\":\"0900000002\""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_PHONE_IN_USE.getCode()));
        callAs(ADMIN, HttpMethod.PUT, "/api/users", updatePhoneBody(",\"phone\":\"09000ABC02\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_PHONE_INVALID.getCode()));
        assertNoWrite();
        assertThat(users.get(LE_TAN).getPhone()).isEqualTo("0900000001");
    }

    @Test
    void adminUpdatesAnotherAccountIncludingAnotherAdmin() throws Exception {
        callAs(ADMIN, HttpMethod.PUT, "/api/users", "{\"id\":" + LE_TAN + ",\"email\":\"lt@pk-local.test\",\"name\":\"LT\",\"role\":\"BAC_SI\"}")
                .andExpect(status().isOk());
        assertThat(users.get(LE_TAN).getRole()).isEqualTo(User.Role.BAC_SI);
        assertThat(users.get(LE_TAN).getName()).isEqualTo("LT");
        callAs(ADMIN, HttpMethod.PUT, "/api/users", "{\"id\":" + ADMIN_2 + ",\"email\":\"a2@pk-local.test\",\"name\":\"A2\",\"role\":\"LE_TAN\"}")
                .andExpect(status().isOk());
        assertThat(users.get(ADMIN_2).getRole()).isEqualTo(User.Role.LE_TAN);
    }

    @Test
    void adminCannotChangeOwnRoleButMayEditOwnNameAndEmail() throws Exception {
        callAs(ADMIN, HttpMethod.PUT, "/api/users", "{\"id\":" + ADMIN + ",\"email\":\"u1@pk-local.test\",\"name\":\"A\",\"role\":\"LE_TAN\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_SELF_FORBIDDEN.getCode()));
        assertNoWrite();
        assertThat(users.get(ADMIN).getRole()).isEqualTo(User.Role.ADMIN);

        callAs(ADMIN, HttpMethod.PUT, "/api/users", "{\"id\":" + ADMIN + ",\"email\":\"admin-moi@pk-local.test\",\"name\":\"Admin Moi\",\"role\":\"ADMIN\"}")
                .andExpect(status().isOk());
        assertThat(users.get(ADMIN).getName()).isEqualTo("Admin Moi");
        assertThat(users.get(ADMIN).getRole()).isEqualTo(User.Role.ADMIN);
    }

    @Test
    void updateWithoutRoleOrIdIsRejectedAndRoleIsNeverNulled() throws Exception {
        callAs(ADMIN, HttpMethod.PUT, "/api/users", "{\"id\":" + LE_TAN + ",\"email\":\"lt@pk-local.test\",\"name\":\"LT\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_ROLE_INVALID.getCode()));
        callAs(ADMIN, HttpMethod.PUT, "/api/users", "{\"email\":\"lt@pk-local.test\",\"role\":\"LE_TAN\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_REQUEST_INVALID.getCode()));
        assertNoWrite();
        assertThat(users.get(LE_TAN).getRole()).isEqualTo(User.Role.LE_TAN);
    }

    // ---- DELETE /api/users/{id} ----

    @Test
    void adminDeletesAnotherAccountButNotItself() throws Exception {
        callAs(ADMIN, HttpMethod.DELETE, "/api/users/" + ADMIN, null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_SELF_FORBIDDEN.getCode()));
        assertNoWrite();

        callAs(ADMIN, HttpMethod.DELETE, "/api/users/" + BAC_SI, null).andExpect(status().isNoContent());
        verify(repo).deleteById(BAC_SI);
    }

    // ---- POST /api/users/change-password (ADMIN đặt lại người khác) ----

    @Test
    void adminResetsAnotherAccountWithoutOldPasswordIncludingAnotherAdmin() throws Exception {
        callAs(ADMIN, HttpMethod.POST, "/api/users/change-password", "{\"id\":" + LE_TAN + ",\"newPassword\":\"" + STRONG + "\"}")
                .andExpect(status().isNoContent());
        assertThat(encoder.matches(STRONG, users.get(LE_TAN).getPassword())).isTrue();

        callAs(ADMIN, HttpMethod.POST, "/api/users/change-password", "{\"id\":" + ADMIN_2 + ",\"newPassword\":\"" + STRONG_2 + "\"}")
                .andExpect(status().isNoContent());
        assertThat(encoder.matches(STRONG_2, users.get(ADMIN_2).getPassword())).isTrue();
    }

    @Test
    void adminCannotUseAdminResetOnItselfAndPolicyIsEnforced() throws Exception {
        String before = users.get(ADMIN).getPassword();
        callAs(ADMIN, HttpMethod.POST, "/api/users/change-password", "{\"id\":" + ADMIN + ",\"newPassword\":\"" + STRONG + "\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_SELF_FORBIDDEN.getCode()));
        callAs(ADMIN, HttpMethod.POST, "/api/users/change-password", "{\"id\":" + LE_TAN + ",\"newPassword\":\"ngan-qua\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_TOO_SHORT.getCode()));
        callAs(ADMIN, HttpMethod.POST, "/api/users/change-password",
                        "{\"id\":" + LE_TAN + ",\"newPassword\":\"" + STRONG + "\",\"confirmNewPassword\":\"" + STRONG_2 + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_CONFIRM_MISMATCH.getCode()));
        callAs(ADMIN, HttpMethod.POST, "/api/users/change-password", "{\"newPassword\":\"" + STRONG + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_REQUEST_INVALID.getCode()));
        assertNoWrite();
        assertThat(users.get(ADMIN).getPassword()).isEqualTo(before);
    }

    // ---- POST /api/auth/reset-password (tự đổi) ----

    private static String selfBody(String userIdJson, String oldPw, String newPw, String confirm) {
        StringBuilder sb = new StringBuilder("{");
        if (userIdJson != null) sb.append("\"userId\":").append(userIdJson).append(',');
        if (oldPw != null) sb.append("\"oldPassword\":\"").append(oldPw).append("\",");
        sb.append("\"password\":\"").append(newPw).append("\",\"confirmPassword\":\"").append(confirm).append("\"}");
        return sb.toString();
    }

    @Test
    void selfChangeRequiresAuthenticationAndActiveAccount() throws Exception {
        call(request(HttpMethod.POST, "/api/auth/reset-password"), null, null, selfBody("5", "abc123", STRONG, STRONG))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.data").value(ErrorCode.UNAUTHENTICATED.getCode()));
        callAs(ADMIN_LOCKED, HttpMethod.POST, "/api/auth/reset-password", selfBody(null, "old-locked", STRONG, STRONG))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_FORBIDDEN.getCode()));
        callAs(ADMIN_NULL, HttpMethod.POST, "/api/auth/reset-password", selfBody(null, "old-null", STRONG, STRONG))
                .andExpect(status().isForbidden());
        assertNoWrite();
    }

    @Test
    void selfChangeRejectsWrongOldPasswordMismatchAndShortPassword() throws Exception {
        callAs(BENH_NHAN, HttpMethod.POST, "/api/auth/reset-password", selfBody("5", "sai-mat-khau", STRONG, STRONG))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_OLD_INVALID.getCode()));
        callAs(BENH_NHAN, HttpMethod.POST, "/api/auth/reset-password", selfBody("5", null, STRONG, STRONG))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_OLD_INVALID.getCode()));
        callAs(BENH_NHAN, HttpMethod.POST, "/api/auth/reset-password", selfBody("5", "abc123", STRONG, STRONG_2))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_CONFIRM_MISMATCH.getCode()));
        callAs(BENH_NHAN, HttpMethod.POST, "/api/auth/reset-password", selfBody("5", "abc123", "ngan-qua-14-kt", "ngan-qua-14-kt"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_TOO_SHORT.getCode()));
        assertNoWrite();
        assertThat(encoder.matches("abc123", users.get(BENH_NHAN).getPassword())).isTrue();
    }

    @Test
    void selfChangeIgnoresUserIdInBodyAndNeverChangesAnotherAccount() throws Exception {
        String otherBefore = users.get(LE_TAN).getPassword();
        // userId trỏ tài khoản khác (LE_TAN) → chỉ đổi chính chủ BENH_NHAN; mật khẩu cũ kiểm theo chính chủ
        callAs(BENH_NHAN, HttpMethod.POST, "/api/auth/reset-password", selfBody(String.valueOf(LE_TAN), "abc123", STRONG, STRONG))
                .andExpect(status().isOk());
        assertThat(encoder.matches(STRONG, users.get(BENH_NHAN).getPassword())).isTrue();
        assertThat(users.get(LE_TAN).getPassword()).isEqualTo(otherBefore);

        // mật khẩu cũ của tài khoản khác không mở được đổi cho chính chủ
        callAs(BENH_NHAN, HttpMethod.POST, "/api/auth/reset-password", selfBody(String.valueOf(LE_TAN), "old-letan", STRONG_2, STRONG_2))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value(ErrorCode.PASSWORD_OLD_INVALID.getCode()));
        assertThat(users.get(LE_TAN).getPassword()).isEqualTo(otherBefore);
    }

    @Test
    void selfChangeWorksWithoutUserIdOrWithNullUserIdForAnyActiveRole() throws Exception {
        // không gửi userId (dạng body mobile)
        callAs(LE_TAN, HttpMethod.POST, "/api/auth/reset-password", selfBody(null, "old-letan", STRONG, STRONG))
                .andExpect(status().isOk());
        assertThat(encoder.matches(STRONG, users.get(LE_TAN).getPassword())).isTrue();
        // userId null tường minh; ADMIN tự đổi qua đường chính chủ (cần mật khẩu cũ)
        callAs(ADMIN, HttpMethod.POST, "/api/auth/reset-password", selfBody("null", "old-admin-pw", STRONG_2, STRONG_2))
                .andExpect(status().isOk());
        assertThat(encoder.matches(STRONG_2, users.get(ADMIN).getPassword())).isTrue();
    }

    // ---- đăng nhập không bị chính sách mật khẩu mới chặn ----

    static Stream<Arguments> phoneChangeProfiles() {
        return Stream.of(Arguments.of(true, false), Arguments.of(true, true),
                Arguments.of(false, false), Arguments.of(false, true));
    }

    // Regressions for both wrong-profile disclosure and loss of profile access.
    @ParameterizedTest(name = "linked={0}, new phone matches another profile={1}")
    @MethodSource("phoneChangeProfiles")
    void accountPhoneChangeRequiresVerifiedOwnerAndPreservesProfileSelection(boolean linked, boolean collision) throws Exception {
        String oldPhone = "0900000100", newPhone = "0900000101";
        User account = users.get(BENH_NHAN);
        account.setPhone(oldPhone);
        Patient own = patient(100, oldPhone, "Hồ sơ chính chủ");
        Patient other = patient(101, newPhone, "Hồ sơ người khác");
        Relationship self = new Relationship();
        self.setUser(account);
        self.setPatient(own);
        self.setRelational(linked ? "BAN_THAN" : null);
        self.setVerified(true);
        account.setRelationships(List.of(self));
        if (linked) own.getRelationships().add(self);
        when(patientRepo.findByPhone(oldPhone)).thenReturn(Optional.of(own));
        when(patientRepo.existsByPhoneInAndIdNot(any(), anyInt())).thenReturn(collision);
        when(repo.findByEmailOrPhone(any(String.class), any(String.class))).thenAnswer(inv ->
                repo.findByPhone(inv.getArgument(1)));
        String patientToken = token(BENH_NHAN, "BENH_NHAN");
        when(jwtService.generate(BENH_NHAN, "BENH_NHAN", 6000)).thenReturn(patientToken);

        // Control: both login methods and /me select the correct profile before changing the number.
        for (String type : List.of("PASSWORD", "OTP")) {
            patientLogin(oldPhone, type).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.userResponse.name").value(own.getFullName()));
        }
        patientMe(patientToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(own.getId()))
                .andExpect(jsonPath("$.data.selfLinkStatus").value(linked ? "VERIFIED" : "NO_LINK"));
        clearInvocations(repo, patientRepo, otp);
        ResultActions update = callAs(ADMIN, HttpMethod.PUT, "/api/users",
                patientUpdateBody("BENH_NHAN", ",\"phone\":\"+84900000101\""));
        boolean changed = linked && !collision;
        if (changed) {
            update.andExpect(status().isOk()).andExpect(jsonPath("$.phone").value(newPhone));
        } else {
            update.andExpect(status().isConflict())
                    .andExpect(jsonPath("$.data").value((linked ? ErrorCode.ACCOUNT_PATIENT_PHONE_IN_USE
                            : ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT).getCode()));
            assertNoWrite();
            verify(patientRepo, never()).save(any(Patient.class));
            assertThat(account.getName()).isEqualTo("User 5");
        }
        String currentPhone = changed ? newPhone : oldPhone;
        assertThat(account.getPhone()).isEqualTo(currentPhone);
        assertThat(own.getPhone()).isEqualTo(currentPhone);
        assertThat(other.getPhone()).isEqualTo(newPhone);
        for (String type : List.of("PASSWORD", "OTP")) {
            patientLogin(currentPhone, type).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.accessToken").value(patientToken))
                    .andExpect(jsonPath("$.data.userResponse.name").value(own.getFullName()));
        }
        verify(otp).verifyLogin(currentPhone, "fake-challenge", "123456");
        patientMe(patientToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(own.getId()));
        assertThat(account.getRelationships()).containsExactly(self);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"phone\":\"legacy-number\""})
    void adminCanEditOtherPatientFieldsWithoutChangingPhone(String phoneField) throws Exception {
        User account = users.get(BENH_NHAN);
        account.setPhone("legacy-number");
        callAs(ADMIN, HttpMethod.PUT, "/api/users", patientUpdateBody("BENH_NHAN", phoneField))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("legacy-number"));
        assertThat(account.getName()).isEqualTo("Patient Updated");
        assertThat(account.getEmail()).isEqualTo("patient-updated@pk-local.test");
        verify(repo).save(account);
    }

    @Test
    void roleChangeCannotUnlockPatientPhoneInSameOrLaterRequest() throws Exception {
        User account = users.get(BENH_NHAN);
        account.setPhone("0900000100");
        String newPhone = ",\"phone\":\"0900000101\"";
        callAs(ADMIN, HttpMethod.PUT, "/api/users", patientUpdateBody("LE_TAN", newPhone))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_PATIENT_ROLE_LOCKED.getCode()));
        callAs(ADMIN, HttpMethod.PUT, "/api/users", patientUpdateBody("LE_TAN", ""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_PATIENT_ROLE_LOCKED.getCode()));
        callAs(ADMIN, HttpMethod.PUT, "/api/users", patientUpdateBody("BENH_NHAN", newPhone))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT.getCode()));
        assertNoWrite();
        assertThat(account.getRole()).isEqualTo(User.Role.BENH_NHAN);
        assertThat(account.getPhone()).isEqualTo("0900000100");
    }

    private String patientUpdateBody(String role, String phoneField) {
        return "{\"id\":" + BENH_NHAN + ",\"email\":\"patient-updated@pk-local.test\","
                + "\"name\":\"Patient Updated\",\"role\":\"" + role + "\"" + phoneField + "}";
    }

    private static Patient patient(int id, String phone, String name) {
        Patient patient = new Patient();
        patient.setId(id);
        patient.setPhone(phone);
        patient.setFullName(name);
        return patient;
    }

    @Test
    void failedAccountSaveAfterPatientSaveMarksTheSharedTransactionForRollback() {
        User account = users.get(BENH_NHAN);
        account.setPhone("0900000100");
        Patient own = patient(100, account.getPhone(), "Chính chủ");
        Relationship self = new Relationship();
        self.setUser(account);
        self.setPatient(own);
        self.setRelational("BAN_THAN");
        self.setVerified(true);
        account.setRelationships(List.of(self));
        own.getRelationships().add(self);
        var guard = mock(AccountGuard.class);
        when(guard.requireActiveAdmin()).thenReturn(users.get(ADMIN));
        var service = new UserServiceImpl(repo, new UserMapperImpl(), mock(EmailService.class), encoder,
                guard, new OwnerPhoneService(repo, patientRepo));
        var manager = mock(org.springframework.transaction.PlatformTransactionManager.class);
        var tx = new org.springframework.transaction.support.SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(tx);
        var proxy = new org.springframework.aop.framework.ProxyFactory(service);
        proxy.addAdvice(new org.springframework.transaction.interceptor.TransactionInterceptor(
                manager, new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource()));
        var request = new com.dcm.demo.dto.request.UserRequest();
        request.setId(BENH_NHAN);
        request.setRole(User.Role.BENH_NHAN);
        request.setPhone("0900000102");
        when(repo.save(account)).thenThrow(new IllegalStateException("simulated account save failure"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ((UserService) proxy.getProxy()).updateUser(request))
                .isInstanceOf(IllegalStateException.class).hasMessage("simulated account save failure");
        verify(patientRepo).save(own);
        verify(manager).rollback(tx);
        verify(manager, never()).commit(any());
    }

    private ResultActions patientLogin(String phone, String type) throws Exception {
        String password = "OTP".equals(type) ? "123456" : "abc123";
        return call(request(HttpMethod.POST, "/api/auth/login"), null, null,
                "{\"username\":\"" + phone + "\",\"type\":\"" + type + "\",\"password\":\"" + password
                        + "\",\"challengeId\":\"fake-challenge\"}");
    }

    private ResultActions patientMe(String token) throws Exception {
        return mvc.perform(request(HttpMethod.GET, "/api/patients/me").header("Authorization", "Bearer " + token));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void phoneAloneOrConflictingLegacyLinksCannotSelectAProfile(boolean conflictingLinks) throws Exception {
        String phone = "0900000100";
        User account = users.get(BENH_NHAN);
        account.setPhone(phone);
        Patient matched = patient(100, phone, "Hồ sơ trùng số");
        when(patientRepo.findByPhone(phone)).thenReturn(Optional.of(matched));
        if (conflictingLinks) {
            account.setRelationships(List.of(legacyLink(account, matched),
                    legacyLink(account, patient(101, "0900000101", "Hồ sơ khác"))));
        }
        for (String type : List.of("PASSWORD", "OTP")) {
            patientLogin(phone, type).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT.getCode()));
        }
        patientMe(token(BENH_NHAN, "BENH_NHAN")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.data").value(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT.getCode()));
        verify(jwtService, never()).generate(anyInt(), any(), anyInt());
    }

    private static Relationship legacyLink(User account, Patient patient) {
        Relationship link = new Relationship();
        link.setUser(account);
        link.setPatient(patient);
        link.setVerified(true);
        return link;
    }

    @Test
    void loginWithExistingShortPasswordStillWorks() throws Exception {
        when(repo.findByEmail(any())).thenAnswer(inv -> users.values().stream()
                .filter(u -> u.getEmail().equals(inv.getArgument(0))).findFirst());
        when(repo.findByEmailOrPhone(any(), any())).thenAnswer(inv -> users.values().stream()
                .filter(u -> u.getEmail().equals(inv.getArgument(0))).findFirst());
        Patient patient = patient(100, "0900000004", "Bệnh nhân Giả");
        when(patientRepo.findByPhone("0900000004")).thenReturn(Optional.of(patient));
        when(jwtService.generate(anyInt(), any(), anyInt())).thenReturn("token-gia");
        // OTP-1: đăng nhập ứng dụng bệnh nhân tra hồ sơ theo SĐT của tài khoản (thiếu SĐT → 403, không còn NPE)
        users.get(BENH_NHAN).setPhone("0900000004");
        users.get(BENH_NHAN).setRelationships(List.of(legacyLink(users.get(BENH_NHAN), patient)));

        // mật khẩu cũ 6/9 ký tự (dưới 15) vẫn đăng nhập được; ô đăng nhập không áp tối thiểu mới
        call(request(HttpMethod.POST, "/api/auth/login"), null, null,
                        "{\"username\":\"u5@pk-local.test\",\"password\":\"abc123\",\"type\":\"PASSWORD\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("token-gia"));
        call(request(HttpMethod.POST, "/api/auth/dashboard/login"), null, null,
                        "{\"username\":\"u3@pk-local.test\",\"password\":\"old-letan\"}")
                .andExpect(status().isOk());
        call(request(HttpMethod.POST, "/api/auth/dashboard/login"), null, null,
                        "{\"username\":\"u3@pk-local.test\",\"password\":\"sai\"}")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.data").value(ErrorCode.AUTH_FAILED.getCode()));
        assertNoWrite();
    }
}
