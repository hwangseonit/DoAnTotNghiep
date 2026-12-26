package com.dcm.demo.service.booking;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.controller.AppointmentController;
import com.dcm.demo.controller.AppointmentReceptionController;
import com.dcm.demo.controller.HealthPlanController;
import com.dcm.demo.controller.HtmlController;
import com.dcm.demo.controller.InvoiceController;
import com.dcm.demo.controller.LabOrderController;
import com.dcm.demo.controller.LabResultController;
import com.dcm.demo.controller.MedicalController;
import com.dcm.demo.controller.PackageAdminController;
import com.dcm.demo.controller.PackageQueryController;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * D8-PKG — gói 3 theo bản chốt: mã mới {@code GOI_TU_VAN_DINH_DUONG}, PHÒNG CẤP GÓI = NULL (vì {@code dich_vu_kham.id_phong} là UNIQUE
 * và dịch vụ cũ {@code KHAM_DINH_DUONG} đang giữ phòng A01), bước tư vấn (KHAM) dùng nguồn lực phòng A01, dịch vụ cũ giữ nguyên.
 * Chạy thật qua HTTP trên pk_booking_it: danh mục → mở suất → đặt lịch → tiếp nhận → xét nghiệm thật → bác sĩ ĐÚNG NHÓM nhận phiếu →
 * hoàn tất. Hai biến thể dữ liệu:
 * <ul>
 *   <li>A — phòng cấp gói NULL (phương án cần kiểm);</li>
 *   <li>B — phòng cấp gói là một phòng RIÊNG cùng khoa, không dịch vụ nào dùng (cách xử lý chỉ bằng dữ liệu).</li>
 * </ul>
 * Lớp này GHI NHẬN hành vi của từng biến thể vào báo cáo ({@code -Dpk.gate.report}); mong đợi theo biến thể đặt bằng
 * {@code -Dpk.g3.expectA=PASS|BLOCKED} để cùng một kịch bản dùng được trước và sau khi sửa backend.
 * <p>
 * Kết quả đo 11/11/2026 trên backend TRƯỚC khi sửa P1 (chạy với -Dpk.g3.expectA=BLOCKED): biến thể A bị chặn ở bước bác sĩ đúng nhóm nhận phiếu
 * ({@code STEP_403_FORBIDDEN}: {@code PackageStepCommand} lấy khoa từ phòng CẤP GÓI qua {@code PackageStore.departmentOfService};
 * đọc phiếu trước khi nhận cũng {@code MR_403} do {@code MedicalRecordAccess.departmentOf}); biến thể B đi hết luồng. Khi backend
 * đã lấy khoa từ phòng của bước KHAM lúc phòng cấp gói NULL (P1, mặc định PASS) biến thể A phải đi hết luồng, kèm in phiếu và các
 * ca bác sĩ cùng khoa nhưng ngoài nhóm bị từ chối.
 */
@SpringBootTest(classes = PackageNullRoomHttpIT.HttpConfig.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.config.name=pk-http-gate-none", "spring.main.banner-mode=off",
                "spring.jackson.default-property-inclusion=always", "pk.d8pkg.enabled=true"})
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageNullRoomHttpIT {
    private static final byte[] SECRET = new SecureRandom().generateSeed(32);
    static final String G3_CODE = "GOI_TU_VAN_DINH_DUONG";
    static final String LEGACY_CODE = "KHAM_DINH_DUONG";

    @DynamicPropertySource
    static void jwt(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(SECRET));
    }

    @Configuration
    @EnableWebSecurity
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, HttpMessageConvertersAutoConfiguration.class, JacksonAutoConfiguration.class,
            ErrorMvcAutoConfiguration.class, SecurityAutoConfiguration.class, SecurityFilterAutoConfiguration.class})
    @Import({PackageWorkflowItConfig.class, SecurityConfig.class, GlobalExceptionHandler.class, PackageQueryController.class,
            PackageAdminController.class, AppointmentController.class, AppointmentReceptionController.class,
            LabOrderController.class, LabResultController.class, MedicalController.class, InvoiceController.class,
            HealthPlanController.class, HtmlController.class})
    static class HttpConfig {
        @Bean
        com.dcm.demo.service.account.OwnerPhoneService ownerPhones() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.account.OwnerPhoneService.class);
        }

        @Bean
        com.dcm.demo.service.interfaces.ParamService paramService() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.interfaces.ParamService.class);
        }

        /** Ứng dụng thật chạy open-in-view mặc định; context tối giản cần bù để đọc chi tiết dịch vụ (lazy). */
        @Bean
        org.springframework.web.servlet.config.annotation.WebMvcConfigurer openEntityManagerInView(
                jakarta.persistence.EntityManagerFactory entityManagerFactory) {
            org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor interceptor =
                    new org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor();
            interceptor.setEntityManagerFactory(entityManagerFactory);
            return new org.springframework.web.servlet.config.annotation.WebMvcConfigurer() {
                @Override
                public void addInterceptors(org.springframework.web.servlet.config.annotation.InterceptorRegistry registry) {
                    registry.addWebRequestInterceptor(interceptor);
                }
            };
        }

        /** In phiếu thật: ExportHtmlServiceImpl với bộ dựng template thật (templates/pdfs/phieukham.html). */
        @Bean
        com.dcm.demo.service.interfaces.ExportHtmlService exportHtmlService(com.dcm.demo.service.interfaces.MedicalRecordService medicalRecords,
                com.dcm.demo.service.interfaces.DepartmentService departments, com.dcm.demo.service.interfaces.InvoiceService invoices,
                com.dcm.demo.service.interfaces.UserService users) {
            org.thymeleaf.templateresolver.ClassLoaderTemplateResolver resolver = new org.thymeleaf.templateresolver.ClassLoaderTemplateResolver();
            resolver.setPrefix("templates/");
            resolver.setTemplateMode(org.thymeleaf.templatemode.TemplateMode.HTML);
            resolver.setCharacterEncoding("UTF-8");
            resolver.setCacheable(false);
            org.thymeleaf.spring6.SpringTemplateEngine engine = new org.thymeleaf.spring6.SpringTemplateEngine();
            engine.setTemplateResolver(resolver);
            return new com.dcm.demo.service.impl.ExportHtmlServiceImpl(engine, medicalRecords, departments, invoices, users);
        }

        @Bean
        SixPackageItFixture sixPackageItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
            return new SixPackageItFixture(transactionManager, jdbcTemplate);
        }
    }

    @LocalServerPort int port;
    @Autowired SixPackageItFixture fixture;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Autowired com.dcm.demo.repository.ExaminationServiceRepository services;

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();
    private final Map<String, Object> report = new LinkedHashMap<>();
    private int calls;

    /** Kết quả của một biến thể: các bước đã qua, bước bị chặn đầu tiên, quan sát. */
    private static final class Run {
        final String name;
        final List<String> passed = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final Map<String, Object> observations = new LinkedHashMap<>();
        String blockedAt;

        Run(String name) {
            this.name = name;
        }
    }

    private Run run;
    private SixPackageItFixture.World w;

    record Resp(int status, JsonNode json, String raw) {
        JsonNode data() {
            return json.has("data") ? json.path("data") : json;
        }

        String code() {
            return json.path("data").isTextual() ? json.path("data").asText() : null;
        }
    }

    private Resp call(String method, String path, Integer user, String role, Object body) {
        try {
            calls++;
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Accept", "application/json");
            if (user != null) {
                var claims = new JWTClaimsSet.Builder().subject(String.valueOf(user)).claim("role", role)
                        .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
                var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
                jwt.sign(new MACSigner(SECRET));
                b.header("Authorization", "Bearer " + jwt.serialize());
            }
            if (body != null) {
                b.header("Content-Type", "application/json").method(method,
                        HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode node;
            try {
                node = r.body() == null || r.body().isBlank() ? json.createObjectNode() : json.readTree(r.body());
            } catch (Exception e) {
                node = json.createObjectNode();
            }
            return new Resp(r.statusCode(), node, r.body());
        } catch (Exception e) {
            run.failures.add(method + " " + path + ": ngoại lệ HTTP " + e);
            return new Resp(-1, json.createObjectNode(), "");
        }
    }

    /** Một bước của luồng: đạt thì ghi vào passed; không đạt thì ghi failure và (nếu chưa có) điểm chặn đầu tiên. */
    private boolean step(String label, boolean ok, String detail) {
        if (ok) {
            run.passed.add(label);
        } else {
            run.failures.add(label + ": " + detail);
            if (run.blockedAt == null) {
                run.blockedAt = label + " — " + detail;
            }
        }
        return ok;
    }

    private boolean http(String label, Resp r, int status) {
        return step(label, r.status() == status, "mong " + status + ", nhận " + r.status() + (r.code() != null ? " " + r.code() : ""));
    }

    private void observe(String key, Object value) {
        run.observations.put(key, value);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private LocalTime nextBucket() {
        LocalDateTime earliest = LocalDateTime.now(clock).plusMinutes(40);
        int minutes = earliest.getHour() * 60 + earliest.getMinute();
        int bucket = ((minutes + 29) / 30) * 30;
        assumeTrue(earliest.toLocalDate().equals(today()) && bucket <= 22 * 60, "không còn khung hôm nay đủ cho ca tiếp nhận (chạy trước 21:00 giờ VN)");
        return LocalTime.of(bucket / 60, bucket % 60);
    }

    private long dbLong(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? -1 : v;
    }

    private String row(String sql, Object... args) {
        return String.valueOf(jdbc.queryForList(sql, args));
    }

    private JsonNode steps(int recordId) {
        return call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null).data().path("steps");
    }

    private String stepPath(int recordId, JsonNode step, String action) {
        return "/api/medical-record/" + recordId + "/steps/" + step.path("stepId").asInt() + "/" + action;
    }

    private static List<String> keys(JsonNode n) {
        List<String> out = new ArrayList<>();
        n.fieldNames().forEachRemaining(out::add);
        return out;
    }

    // ------------------------------------------------------------------------------------------------ kịch bản

    @Test
    void closedLoaderPackagesUseOnlyTheGroupCheckedExamRoute() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        assertTrue(Boolean.getBoolean("pk.it.realLab"), "cần xét nghiệm thật");
        LocalTime time = nextBucket();
        if (time.isBefore(LocalTime.of(7, 0))) {
            time = LocalTime.of(7, 0);
        }
        assertTrue(!time.plusMinutes(90).isAfter(LocalTime.of(16, 30)),
                "ba ca và bước khám cuối phải nằm trong giờ sức chứa của loader");
        w = fixture.createLoaderBase(UUID.randomUUID().toString().substring(0, 6));
        run = new Run("loader-G1-G3-G6");
        String legacy8 = row("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", w.labServices.get("LEGACY8"));
        String legacyPackage = row("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", w.labServices.get("OLD_PACKAGE"));
        try {
            fixture.loadClosed(w);
            assertEquals(List.of("GOI1", "GOI3", "GOI6"), w.packages.stream().map(SixPackageItFixture.Pkg::key).toList());
            assertEquals(0, dbLong("SELECT COUNT(*) FROM suat_goi_kham"));
            assertEquals(0, dbLong("SELECT COUNT(*) FROM phan_bo_bac_si"));
            assertEquals(0, dbLong("SELECT COUNT(*) FROM dich_vu_kham WHERE ma_dich_vu IN ('GOI_KSK_TQ','GOI_TIEU_DUONG','GOI_THAN_HUYET_HOC','XN_CREATININ')"));
            assertEquals(1, dbLong("SELECT COUNT(*) FROM dich_vu_kham WHERE ma_dich_vu='GOI_TU_VAN_DINH_DUONG' AND id_phong IS NULL"));
            int n = 0;
            for (var pkg : w.packages) {
                String group = switch (pkg.key()) { case "GOI1" -> "HUY"; case "GOI3" -> "NH"; default -> "TUAN"; };
                String dept = switch (group) { case "HUY" -> "NOI"; case "NH" -> "KB"; default -> "KTQ"; };
                int doctor = w.groupDoctorUsers.get(group).get(0);
                int outsider = fixture.extraDoctor(w, "outside-" + pkg.key(), dept)[1];
                JsonNode listed = requireOk(call("GET", "/api/services/optional/" + pkg.id(), null, null, null));
                assertTrue(listed.path("salesOpen").isBoolean() && !listed.path("salesOpen").asBoolean(), pkg.key());
                assertEquals(pkg.versionId(), listed.path("versionId").asInt());
                int expectedCbc = pkg.key().equals("GOI3") ? 0 : 1;
                assertEquals(expectedCbc, dbLong("SELECT COUNT(*) FROM buoc_goi WHERE id_phien_ban = ?"
                        + " AND id_dich_vu_xet_nghiem = ? AND id_nguon_luc_nhan_luc = ?",
                        pkg.versionId(), w.labServices.get("CBC"), w.groupResources.get("XN_KHANH")));
                LocalTime slotTime = time.plusMinutes(n * 30L);
                allocate("NH", w.groupDoctors.get("NH").get(0), slotTime);
                allocate("XN_KHANH", w.labDoctors.get(0), slotTime);
                allocate(group, w.groupDoctors.get(group).get(0), slotTime.plusMinutes(30));
                requireOk(call("PUT", "/api/admin/packages/" + pkg.id() + "/sales", w.adminId, "ADMIN",
                        Map.of("salesOpen", true, "expectedVersion", listed.path("version").asInt())));
                requireOk(call("POST", "/api/admin/package-slots", w.adminId, "ADMIN",
                        Map.of("packageId", pkg.id(), "date", today().toString(), "time", slotTime.toString(), "capacity", 1)));
                int appt = requireOk(call("POST", "/api/appointments", w.staffId, "LE_TAN",
                        Map.of("patientId", w.patients.get(n), "healthPlanId", pkg.id(), "date", today().toString(),
                                "time", slotTime.toString(), "symptoms", "IT loader"))).path("id").asInt();
                assertEquals(expectedCbc, dbLong("SELECT COUNT(*) FROM giu_cho WHERE id_dat_lich = ? AND id_nguon_luc = ?",
                        appt, w.groupResources.get("XN_KHANH")), pkg.key());
                JsonNode received = requireOk(call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                        Map.of("paymentCollected", true)));
                assertEquals(pkg.price().intValueExact(), received.path("invoice").path("total").asInt());
                int id = received.path("recordId").asInt();
                assertTrue(id > 0);
                String holds = row("SELECT * FROM giu_cho WHERE id_dat_lich = ? ORDER BY id", appt);
                String oldStart = "/api/medical-record/" + id + "/start";
                JsonNode exam = steps(id).get(steps(id).size() - 1);
                requireError(call("POST", oldStart, outsider, "BAC_SI", null), 409, "MR_409_USE_ACTION");
                requireError(call("POST", oldStart, doctor, "BAC_SI", null), 409, "MR_409_USE_ACTION");
                for (int i = 1; i < received.path("steps").size() - 1; i++) {
                    boolean cbc = pkg.key().equals("GOI6") || (pkg.key().equals("GOI1") && i == 2);
                    assertTrue(realLab(id, i, cbc ? w.labDoctorUsers.get(0) : w.groupDoctorUsers.get("NH").get(0)), run.failures.toString());
                }
                requireError(call("POST", stepPath(id, exam, "start"), outsider, "BAC_SI",
                        Map.of("expectedVersion", exam.path("version").asInt())), 403, "STEP_403_FORBIDDEN");
                assertEquals(1, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham=? AND id_bac_si IS NULL AND trang_thai='CHO_KHAM'", id));
                assertEquals("CHO", steps(id).get(received.path("steps").size() - 1).path("state").asText());
                assertEquals(holds, row("SELECT * FROM giu_cho WHERE id_dat_lich = ? ORDER BY id", appt));
                requireOk(call("POST", stepPath(id, exam, "start"), doctor, "BAC_SI", Map.of("expectedVersion", exam.path("version").asInt())));
                assertEquals(1, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham=? AND id_bac_si=? AND trang_thai='DANG_KHAM'",
                        id, w.groupDoctors.get(group).get(0)));
                JsonNode running = steps(id).get(received.path("steps").size() - 1);
                requireOk(call("POST", stepPath(id, running, "complete"), doctor, "BAC_SI", Map.of("expectedVersion", running.path("version").asInt())));
                JsonNode record = requireOk(call("GET", "/api/medical-record/" + id, doctor, "BAC_SI", null));
                JsonNode done = requireOk(call("POST", "/api/medical-record/" + id + "/complete", doctor, "BAC_SI",
                        Map.of("symptoms", "IT loader", "clinicalExamination", "IT", "diagnosis", "IT", "treatmentPlan", "IT",
                                "note", "", "expectedVersion", record.path("contentVersion").asText())));
                assertEquals("HOAN_THANH", done.path("status").asText(), pkg.key());
                run.passed.add(pkg.key() + ": loader, booking, reception, lab, legacy guard, group claim, completion");
                System.out.println("[IT-loader] " + run.passed.get(run.passed.size() - 1));
                n++;
            }
            assertEquals(legacy8, row("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", w.labServices.get("LEGACY8")));
            assertEquals(legacyPackage, row("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", w.labServices.get("OLD_PACKAGE")));
            assertTrue(run.failures.isEmpty(), run.failures.toString());
        } finally {
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
    }

    private void allocate(String group, int doctor, LocalTime time) {
        jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si,ngay,khung,id_nguon_luc) VALUES (?,?,?,?)"
                        + " ON DUPLICATE KEY UPDATE id_nguon_luc = id_nguon_luc", doctor, today(), time, w.groupResources.get(group));
    }

    private JsonNode requireOk(Resp response) {
        assertEquals(200, response.status(), response.raw());
        return response.data();
    }

    private void requireError(Resp response, int status, String code) {
        assertEquals(status, response.status(), response.raw());
        assertEquals(code, response.code());
    }

    @Test
    void ordinaryPoolRecordStillStartsWithPackageFeatureOn() {
        w = fixture.createLoaderBase(UUID.randomUUID().toString().substring(0, 6));
        try {
            String code = "ITSTART" + w.tag;
            jdbc.update("INSERT INTO phieu_kham_benh (ma_phieu_kham, id_benh_nhan, id_goi_kham, trang_thai)"
                            + " VALUES (?,?,?,'CHO_KHAM')", code, w.patients.get(0), w.labServices.get("LEGACY8"));
            int id = Math.toIntExact(dbLong("SELECT id_phieu_kham FROM phieu_kham_benh WHERE ma_phieu_kham=?", code));
            int doctorId = w.groupDoctors.get("NH").get(0);
            JsonNode result = requireOk(call("POST", "/api/medical-record/" + id + "/start",
                    w.groupDoctorUsers.get("NH").get(0), "BAC_SI", null));
            assertEquals("DANG_KHAM", result.path("status").asText());
            assertEquals(doctorId, result.path("doctorId").asInt());
            assertEquals(1, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham=? AND id_bac_si=? AND trang_thai='DANG_KHAM'",
                    id, doctorId));
        } finally {
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
    }

    @Test
    void packageThreeWithoutPackageRoom() throws Exception {
        assumeTrue(Boolean.getBoolean("pk.it.realLab"), "cần -Dpk.it.realLab=true (nhập kết quả xét nghiệm thật)");
        LocalTime time = nextBucket();
        Run a = variant("A-phong-cap-goi-NULL", time, false);
        Run b = variant("B-phong-cap-goi-rieng-cung-khoa", time, true);
        writeReport(List.of(a, b));

        String expectA = System.getProperty("pk.g3.expectA", "PASS");
        boolean aPassed = a.blockedAt == null && a.failures.isEmpty();
        assertTrue(b.blockedAt == null && b.failures.isEmpty(), "Biến thể B (phòng cấp gói riêng) phải đi hết luồng: " + b.failures);
        if ("BLOCKED".equals(expectA)) {
            assertTrue(!aPassed && a.blockedAt != null && a.blockedAt.startsWith("bác sĩ đúng nhóm nhận phiếu"),
                    "Mong biến thể A bị chặn ở bước nhận phiếu; thực tế: blockedAt=" + a.blockedAt + " failures=" + a.failures);
        } else {
            assertTrue(aPassed, "Biến thể A (phòng cấp gói NULL) chưa đi hết luồng; chặn tại: " + a.blockedAt + " | " + a.failures);
        }
    }

    private Run variant(String name, LocalTime time, boolean dedicatedRoom) {
        run = new Run(name);
        w = fixture.create(UUID.randomUUID().toString().substring(0, 6), true);
        try {
            fixture.allocateAllDay(w, today());
            scenario(time, dedicatedRoom);
        } catch (Throwable t) {
            run.failures.add("ngoại lệ kịch bản: " + t);
            if (run.blockedAt == null) {
                run.blockedAt = "ngoại lệ kịch bản — " + t;
            }
        } finally {
            fixture.cleanup(w);
            long left = fixture.remaining(w);
            observe("don-dep.con-sot", left);
            assertEquals(0, left, "dữ liệu thử còn sót sau khi dọn");
        }
        return run;
    }

    private void scenario(LocalTime time, boolean dedicatedRoom) {
        var g3 = w.packages.get(2);
        int a01 = w.rooms.get("A01");
        int kbDept = w.depts.get("KB");

        // ---- dựng dữ liệu theo bản chốt: gói 3 mã mới, phòng cấp gói NULL (hoặc phòng riêng), dịch vụ cũ giữ A01
        boolean unique = dbLong("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE()"
                + " AND table_name = 'dich_vu_kham' AND column_name = 'id_phong' AND non_unique = 0") > 0;
        observe("schema.dich_vu_kham.id_phong-UNIQUE", unique);
        Integer packageRoom = null;
        if (dedicatedRoom) {
            jdbc.update("INSERT INTO phong_kham (ten_phong_kham, so_phong, id_khoa) VALUES (?, ?, ?)", "IT G3 phong cap goi " + w.tag, "G" + w.tag + "PK", kbDept);
            packageRoom = jdbc.queryForObject("SELECT id_phong_kham FROM phong_kham WHERE so_phong = ?", Integer.class, "G" + w.tag + "PK");
            w.rooms.put("G3PKG", packageRoom);
        }
        jdbc.update("UPDATE dich_vu_kham SET ma_dich_vu = ?, id_phong = ? WHERE id_dich_vu = ?", G3_CODE, packageRoom, g3.id());
        jdbc.update("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, version_goi, mo_ta)"
                + " VALUES (?, ?, 'DICH_VU', 200000, b'1', ?, 0, ?)", LEGACY_CODE, "IT Kham tu van dinh duong (cu) " + w.tag, a01, "IT dich vu cu");
        int legacy = jdbc.queryForObject("SELECT id_dich_vu FROM dich_vu_kham WHERE ma_dich_vu = ?", Integer.class, LEGACY_CODE);
        w.labServices.put("LEGACY8", legacy); // để cleanup xóa đúng dòng này
        String legacyBefore = row("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", legacy);
        if (unique) {
            String error = null;
            try {
                jdbc.update("UPDATE dich_vu_kham SET id_phong = ? WHERE id_dich_vu = ?", a01, g3.id());
                jdbc.update("UPDATE dich_vu_kham SET id_phong = ? WHERE id_dich_vu = ?", packageRoom, g3.id());
            } catch (Exception e) {
                error = e.getClass().getSimpleName();
            }
            observe("goi3-dung-chung-A01-voi-dich-vu-cu", error == null ? "ĐƯỢC (không có ràng buộc)" : "BỊ CHẶN bởi UNIQUE: " + error);
        }
        observe("du-lieu.goi3", row("SELECT ma_dich_vu, id_phong, dang_ban, id_phien_ban_hien_hanh IS NOT NULL AS co_phien_ban FROM dich_vu_kham WHERE id_dich_vu = ?", g3.id()));
        observe("du-lieu.buoc-kham-goi3", row("SELECT b.thu_tu, b.loai, p.so_phong, p.id_khoa AS khoa_phong, r2.id_khoa AS khoa_nhom FROM buoc_goi b"
                + " JOIN nguon_luc r ON r.id_nguon_luc = b.id_nguon_luc_phong JOIN phong_kham p ON p.id_phong_kham = r.id_phong"
                + " LEFT JOIN nguon_luc r2 ON r2.id_nguon_luc = b.id_nguon_luc_nhan_luc WHERE b.id_phien_ban = ? AND b.loai = 'KHAM'", g3.versionId()));

        // ---- 1. danh mục
        Resp packages = call("GET", "/api/packages", w.patientUser, "BENH_NHAN", null);
        JsonNode listed = null;
        for (JsonNode e : packages.data()) {
            if (e.path("id").asInt(-1) == g3.id()) {
                listed = e;
            }
        }
        if (!step("danh mục: GET /api/packages có gói 3 mã mới", packages.status() == 200 && listed != null && G3_CODE.equals(listed.path("code").asText()),
                "status " + packages.status() + " gói " + listed)) {
            return;
        }
        observe("api.packages.goi3", Map.of("code", listed.path("code").asText(), "roomNumber", String.valueOf(listed.path("roomNumber")),
                "roomName", String.valueOf(listed.path("roomName")), "salesOpen", listed.path("salesOpen").asBoolean(), "khoa", keys(listed)));
        JsonNode khamView = listed.path("steps").get(listed.path("steps").size() - 1);
        step("danh mục: bước tư vấn (KHAM) mang phòng A01", "KHAM".equals(khamView.path("type").asText())
                && khamView.path("roomNumber").asText("").equals(jdbc.queryForObject("SELECT so_phong FROM phong_kham WHERE id_phong_kham = ?", String.class, a01)),
                "bước " + khamView);
        Resp detail = call("GET", "/api/services/optional/" + g3.id(), null, null, null);
        http("danh mục: GET /api/services/optional/{gói 3}", detail, 200);
        observe("api.services.optional.goi3", Map.of("status", detail.status(), "roomNumber", String.valueOf(detail.data().path("roomNumber")),
                "roomName", String.valueOf(detail.data().path("roomName")), "versionId", String.valueOf(detail.data().path("versionId")),
                "steps", detail.data().path("steps").size()));
        Resp legacyDetail = call("GET", "/api/services/optional/" + legacy, null, null, null);
        step("dịch vụ cũ: chi tiết vẫn đọc được, giá 200.000, còn phòng A01, không phải gói đặt trực tuyến",
                legacyDetail.status() == 200 && legacyDetail.data().path("price").asInt(-1) == 200000
                        && !legacyDetail.data().path("roomNumber").isNull() && legacyDetail.data().path("versionId").isNull(),
                "status " + legacyDetail.status() + " data " + legacyDetail.data());
        Resp list = call("GET", "/api/services/optional", null, null, null);
        int g3Count = 0;
        int legacyCount = 0;
        for (JsonNode e : list.data()) {
            g3Count += e.path("id").asInt(-1) == g3.id() ? 1 : 0;
            legacyCount += e.path("id").asInt(-1) == legacy ? 1 : 0;
        }
        step("danh mục: danh sách Dịch vụ y tế có gói 3 và dịch vụ cũ, mỗi mục một lần", list.status() == 200 && g3Count == 1 && legacyCount == 1,
                "status " + list.status() + " gói3=" + g3Count + " cũ=" + legacyCount);

        // danh sách công khai (GET /api/services) và danh sách quản trị phân trang (GET /api/services/admin, truy vấn JOIN Room)
        Resp publicList = call("GET", "/api/services?keyword=Tu%20van%20dinh%20duong", w.adminId, "ADMIN", null);
        int inPublic = 0;
        for (JsonNode e : publicList.data()) {
            inPublic += e.path("id").asInt(-1) == g3.id() ? 1 : 0;
        }
        step("danh sách dịch vụ công khai (GET /api/services) có gói 3 dù phòng cấp gói NULL", publicList.status() == 200 && (dedicatedRoom || inPublic == 1),
                "status " + publicList.status() + " số lần gặp " + inPublic);
        // truy vấn của danh sách quản trị phân trang (GET /api/services/admin) gọi trực tiếp: context IT tối giản không có bộ giải Pageable của MVC
        var adminPage = services.findAll("Tu van dinh duong", null, null, null, com.dcm.demo.model.HealthPlan.EXAM_FEE_CODE,
                org.springframework.data.domain.PageRequest.of(0, 50));
        observe("quan-tri.tong-so-phan-trang", adminPage.getTotalElements());
        long inAdmin = adminPage.getContent().stream().filter(h -> h.getId().equals(g3.id())).count();
        observe("quan-tri.truy-van-danh-sach-phan-trang", "số lần gặp gói 3: " + inAdmin);
        step("quản trị: truy vấn danh sách dịch vụ phân trang có gói 3 (một lần)", inAdmin == 1, "số lần gặp " + inAdmin
                + " (ExaminationServiceRepository.findAll dùng JOIN Room nên loại dịch vụ không có phòng)");

        // ---- 2. quản trị: bật/tắt bán (kiểm bước Khám hợp lệ không cần phòng cấp gói)
        int version = listed.path("version").asInt();
        Resp off = call("PUT", "/api/admin/packages/" + g3.id() + "/sales", w.adminId, "ADMIN", Map.of("salesOpen", false, "expectedVersion", version));
        http("quản trị: tắt bán gói 3", off, 200);
        Resp on = call("PUT", "/api/admin/packages/" + g3.id() + "/sales", w.adminId, "ADMIN",
                Map.of("salesOpen", true, "expectedVersion", off.data().path("version").asInt(version + 1)));
        if (!http("quản trị: bật bán gói 3 (kiểm bước Khám hợp lệ)", on, 200)) {
            return;
        }

        // ---- 3. mở suất thử, xem suất, đặt lịch
        if (!http("mở suất thử", call("POST", "/api/admin/package-slots", w.adminId, "ADMIN", Map.of("packageId", g3.id(), "date", today().toString(),
                "time", time.toString(), "capacity", 2, "state", "OPEN")), 200)) {
            return;
        }
        Resp slots = call("GET", "/api/appointments/package-slots?packageId=" + g3.id() + "&date=" + today(), w.staffId, "LE_TAN", null);
        step("suất hiện trong danh sách suất của gói", slots.status() == 200 && slots.data().isArray() && slots.data().size() == 1,
                "status " + slots.status() + " data " + slots.data());
        Resp book = call("POST", "/api/appointments", w.staffId, "LE_TAN", Map.of("patientId", w.patients.get(0), "healthPlanId", g3.id(),
                "date", today().toString(), "time", time.toString(), "symptoms", "IT G3"));
        if (!http("đặt lịch gói 3", book, 200)) {
            return;
        }
        int appointment = book.data().path("id").asInt(0);
        observe("dat-lich", Map.of("id", appointment, "lockedPrice", String.valueOf(book.data().path("lockedPrice")),
                "packageVersionId", String.valueOf(book.data().path("packageVersionId"))));
        Resp mine = call("GET", "/api/appointments/packages", w.patientUser, "BENH_NHAN", null);
        step("bệnh nhân thấy lịch gói 3 trong danh sách của mình", mine.status() == 200 && mine.data().toString().contains("\"id\":" + appointment),
                "status " + mine.status());

        // ---- 4. tiếp nhận
        Resp rec = call("POST", "/api/appointments/" + appointment + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true));
        if (!http("tiếp nhận (thu tiền)", rec, 200)) {
            observe("tiep-nhan.loi", rec.raw());
            return;
        }
        int recordId = rec.data().path("recordId").asInt(0);
        step("tiếp nhận tạo phiếu và hóa đơn theo giá gói", recordId > 0 && rec.data().path("invoice").path("total").asInt(-1) == g3.price().intValue(),
                "recordId " + recordId + " invoice " + rec.data().path("invoice"));
        Resp again = call("POST", "/api/appointments/" + appointment + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true));
        step("tiếp nhận lặp trả EXISTING", again.status() == 200 && "EXISTING".equals(again.data().path("outcome").asText()), "nhận " + again.status() + " " + again.data().path("outcome"));

        // ---- 5. xét nghiệm Glucose thật (bác sĩ nhóm NH, khoa của phòng XN01)
        int nh0 = w.groupDoctorUsers.get("NH").get(0);
        if (!realLab(recordId, 1, nh0)) {
            return;
        }

        // ---- 6. hàng chờ và nhận phiếu
        JsonNode khamStep = steps(recordId).get(2);
        Resp readBefore = call("GET", "/api/medical-record/" + recordId, nh0, "BAC_SI", null);
        observe("doc-phieu-truoc-khi-nhan.bac-si-dung-nhom", readBefore.status() + (readBefore.code() != null ? " " + readBefore.code() : ""));
        Resp queue = call("GET", "/api/package-records?date=" + today(), nh0, "BAC_SI", null);
        observe("hang-cho.bac-si-dung-nhom-thay-phieu", queue.status() + " " + queue.data().toString().contains("\"recordId\":" + recordId));
        Resp wrong = call("POST", stepPath(recordId, khamStep, "start"), w.groupDoctorUsers.get("HUY").get(0), "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt()));
        step("bác sĩ khác khoa không nhận được phiếu", wrong.status() == 403, "nhận " + wrong.status() + " " + wrong.code());

        // ---- đọc phiếu trước khi nhận (khoa của bước Khám khi phòng cấp gói NULL) và in phiếu
        if (!dedicatedRoom) {
            step("đọc phiếu trước khi nhận: bác sĩ đúng khoa của bước Khám được xem (200)", readBefore.status() == 200,
                    "nhận " + readBefore.status() + " " + readBefore.code());
            Resp otherDeptRead = call("GET", "/api/medical-record/" + recordId, w.groupDoctorUsers.get("HUY").get(0), "BAC_SI", null);
            step("đọc phiếu trước khi nhận: bác sĩ khác khoa bị MR_403", otherDeptRead.status() == 403 && "MR_403".equals(otherDeptRead.code()),
                    "nhận " + otherDeptRead.status() + " " + otherDeptRead.code());
        }
        // phòng in trên phiếu: có phòng cấp gói thì phòng đó (hành vi cũ); phòng cấp gói NULL thì phòng của bước Khám (A01)
        String roomOfExam = jdbc.queryForObject("SELECT p.so_phong FROM phong_kham p WHERE p.id_phong_kham = ?", String.class, dedicatedRoom ? w.rooms.get("G3PKG") : a01);
        Resp printBefore = call("GET", "/api/html/medical-record/" + recordId, w.staffId, "LE_TAN", null);
        step("in phiếu khi chưa có bác sĩ (HTTP 200, có phòng của bước Khám, không NPE)",
                printBefore.status() == 200 && printBefore.raw().contains(roomOfExam) && printBefore.raw().contains("Tu van dinh duong"),
                "nhận " + printBefore.status() + " chứa phòng=" + printBefore.raw().contains(roomOfExam));
        observe("in-phieu.truoc-khi-nhan", printBefore.status());

        // ---- bác sĩ CÙNG KHOA nhưng NGOÀI nhóm đã giữ chỗ bị từ chối; phiếu, bước, giữ chỗ không đổi
        int[] outsider = fixture.extraDoctor(w, "NGOAI", "KB");
        int[] reallocated = fixture.extraDoctor(w, "NHOMKHAC", "KB");
        String khamBucket = today() + " " + time.plusMinutes(30);
        Resp alloc = call("PUT", "/api/admin/doctor-allocations", w.adminId, "ADMIN",
                Map.of("doctorId", reallocated[0], "bucketStart", khamBucket, "resourceId", w.groupResources.get("HUY")));
        http("chuẩn bị: phân bổ bác sĩ phụ (khoa Khám bệnh) vào NHÓM KHÁC ở khung khám", alloc, 200);
        long holdsBefore = fixture.holdsOfWorld(w);
        for (int[] who : new int[][]{outsider, reallocated}) {
            String kind = who == outsider ? "không phân bổ nhóm nào" : "phân bổ nhóm khác";
            Resp read = call("GET", "/api/medical-record/" + recordId, who[1], "BAC_SI", null);
            observe("doc-phieu-truoc-khi-nhan.cung-khoa-ngoai-nhom(" + kind + ")", read.status() + (read.code() != null ? " " + read.code() : ""));
            Resp denied = call("POST", stepPath(recordId, khamStep, "start"), who[1], "BAC_SI",
                    Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt()));
            step("cùng khoa nhưng ngoài nhóm đã giữ chỗ (" + kind + ") bị từ chối STEP_403_FORBIDDEN",
                    denied.status() == 403 && "STEP_403_FORBIDDEN".equals(denied.code()), "nhận " + denied.status() + " " + denied.code());
            if (!dedicatedRoom) {
                Resp legacyStart = call("POST", "/api/medical-record/" + recordId + "/start", who[1], "BAC_SI", null);
                step("cùng khoa ngoài nhóm không nhận được phiếu qua /api/medical-record/{id}/start (" + kind + ")",
                        legacyStart.status() == 409 && "MR_409_USE_ACTION".equals(legacyStart.code()),
                        "nhận " + legacyStart.status() + " " + legacyStart.code());
            }
        }
        step("từ chối không gán bác sĩ cho phiếu", dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si IS NULL", recordId) == 1, "phiếu đã gán bác sĩ");
        step("từ chối không chạy bước tư vấn", !"DANG_THUC_HIEN".equals(steps(recordId).get(2).path("state").asText()), "bước đã chạy");
        step("từ chối không đổi giữ chỗ", fixture.holdsOfWorld(w) == holdsBefore, "giu_cho đổi");

        Resp start = call("POST", stepPath(recordId, khamStep, "start"), nh0, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt()));
        observe("nhan-phieu.bac-si-dung-nhom", start.status() + (start.code() != null ? " " + start.code() : ""));
        observe("nhan-phieu.phong-cap-goi-trong-DB", row("SELECT id_phong FROM dich_vu_kham WHERE id_dich_vu = ?", g3.id()));
        if (!step("bác sĩ đúng nhóm nhận phiếu (bắt đầu bước tư vấn)", start.status() == 200,
                "nhận " + start.status() + " " + start.code() + "; phiếu vẫn chưa có bác sĩ: "
                        + (dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si IS NULL", recordId) == 1))) {
            return;
        }
        int doctorId = w.groupDoctors.get("NH").get(0);
        step("nhận phiếu không đổi số giữ chỗ", fixture.holdsOfWorld(w) == holdsBefore, "giu_cho đổi sau khi nhận");
        Resp outsiderAfter = call("GET", "/api/medical-record/" + recordId, outsider[1], "BAC_SI", null);
        step("sau khi nhận: bác sĩ khác (cùng khoa) không còn đọc được phiếu của người khác", outsiderAfter.status() == 403, "nhận " + outsiderAfter.status());
        Resp printAfter = call("GET", "/api/html/medical-record/" + recordId, w.staffId, "LE_TAN", null);
        step("in phiếu sau khi có bác sĩ (HTTP 200)", printAfter.status() == 200, "nhận " + printAfter.status());
        step("phiếu gán đúng bác sĩ nhận", dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si = ?", recordId, doctorId) == 1, "bác sĩ của phiếu sai");

        // ---- 7. hoàn thành bước và hoàn tất phiếu như màn Khám bệnh
        khamStep = steps(recordId).get(2);
        http("hoàn thành bước tư vấn", call("POST", stepPath(recordId, khamStep, "complete"), nh0, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt())), 200);
        Resp exam = call("GET", "/api/medical-record/" + recordId, nh0, "BAC_SI", null);
        if (!http("màn Khám bệnh: GET phiếu", exam, 200)) {
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("symptoms", exam.data().path("symptoms").isNull() ? null : exam.data().path("symptoms").asText());
        body.put("clinicalExamination", "IT kham lam sang");
        body.put("diagnosis", "IT chan doan");
        body.put("treatmentPlan", "IT huong xu tri");
        body.put("note", null);
        body.put("expectedVersion", exam.data().path("contentVersion").asText(""));
        Resp done = call("POST", "/api/medical-record/" + recordId + "/complete", nh0, "BAC_SI", body);
        step("hoàn tất phiếu (request màn Khám bệnh)", done.status() == 200 && "HOAN_THANH".equals(done.data().path("status").asText()),
                "nhận " + done.status() + " " + done.code() + " " + done.data());
        Resp progress = call("GET", "/api/medical-record/" + recordId + "/steps", w.patientUser, "BENH_NHAN", null);
        boolean all = progress.status() == 200 && progress.data().path("steps").size() == 3;
        for (JsonNode s : progress.data().path("steps")) {
            all &= "HOAN_THANH".equals(s.path("state").asText());
        }
        step("bệnh nhân xem tiến trình: phiếu hoàn tất, đủ 3 bước", all && "HOAN_THANH".equals(progress.data().path("recordStatus").asText()),
                "status " + progress.status() + " " + progress.data().path("recordStatus"));

        if (dedicatedRoom) {
            // Gói có phòng cấp gói cũng phải nhận qua bước KHAM.
            Resp book2 = call("POST", "/api/appointments", w.staffId, "LE_TAN", Map.of("patientId", w.patients.get(1), "healthPlanId", g3.id(),
                    "date", today().toString(), "time", time.toString(), "symptoms", "IT quan sat"));
            if (book2.status() == 200) {
                Resp rec2 = call("POST", "/api/appointments/" + book2.data().path("id").asInt(0) + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true));
                int record2 = rec2.data().path("recordId").asInt(0);
                int[] out2 = fixture.extraDoctor(w, "NGOAI2", "KB");
                Resp legacy2 = call("POST", "/api/medical-record/" + record2 + "/start", out2[1], "BAC_SI", null);
                step("gói có phòng cấp gói cũng chặn /start cũ", legacy2.status() == 409 && "MR_409_USE_ACTION".equals(legacy2.code())
                        && dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si IS NULL", record2) == 1,
                        "nhận " + legacy2.status() + " " + legacy2.code());
            }
        }

        // ---- 8. dịch vụ cũ không đổi sau cả luồng
        step("dịch vụ cũ KHAM_DINH_DUONG giữ nguyên từng cột sau cả luồng", legacyBefore.equals(row("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", legacy)),
                "dòng dịch vụ cũ đã đổi");
    }

    /** Nhập kết quả xét nghiệm thật bằng đúng request của form (paramId = id dòng kết quả, khóa explanation). */
    private boolean realLab(int recordId, int stepIndex, int performerUser) {
        JsonNode lab = steps(recordId).get(stepIndex);
        int labOrder = lab.path("labOrderId").asInt(0);
        if (!step("xét nghiệm: bước có chỉ định", labOrder > 0, "labOrderId " + lab.path("labOrderId"))) {
            return false;
        }
        if (!http("xét nghiệm: bác sĩ khoa của phòng nhận chỉ định", call("POST", "/api/lab-orders/" + labOrder + "/accept", performerUser, "BAC_SI", null), 200)) {
            return false;
        }
        http("xét nghiệm: chuyển CHO_KET_QUA", call("PUT", "/api/lab-orders/status", performerUser, "BAC_SI", Map.of("id", labOrder, "status", "CHO_KET_QUA")), 200);
        Resp order = call("GET", "/api/lab-orders/" + labOrder, performerUser, "BAC_SI", null);
        int rowId = order.data().path("labResultResponse").path("paramResults").path(0).path("id").asInt(-1);
        Map<String, Object> screen = new LinkedHashMap<>();
        screen.put("labOrderId", labOrder);
        screen.put("resultDetails", "IT ket qua");
        screen.put("summary", "IT ket luan");
        screen.put("note", "IT ghi chu");
        screen.put("explanation", "IT giai thich");
        screen.put("paramDetails", List.of(Map.of("paramId", rowId, "value", "5.0")));
        if (!http("xét nghiệm: hoàn thành bằng id dòng kết quả", call("PUT", "/api/lab-orders/complete", performerUser, "BAC_SI", screen), 200)) {
            return false;
        }
        return step("xét nghiệm: bước tự HOAN_THANH", "HOAN_THANH".equals(steps(recordId).get(stepIndex).path("state").asText()),
                "state " + steps(recordId).get(stepIndex).path("state"));
    }

    private void writeReport(List<Run> runs) {
        String path = System.getProperty("pk.gate.report");
        if (path == null || path.isBlank()) {
            return;
        }
        try {
            report.put("calls", calls);
            for (Run r : runs) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("ketQua", r.blockedAt == null && r.failures.isEmpty() ? "ĐI HẾT LUỒNG" : "BỊ CHẶN");
                one.put("chanTai", r.blockedAt);
                one.put("buocDat", r.passed);
                one.put("saiLech", r.failures);
                one.put("quanSat", r.observations);
                report.put(r.name, one);
            }
            Files.writeString(Path.of(path), json.writerWithDefaultPrettyPrinter().writeValueAsString(report), StandardCharsets.UTF_8);
        } catch (Exception e) {
            System.err.println("Không ghi được báo cáo: " + e);
        }
    }
}
