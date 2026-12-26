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
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * D8-PKG đơn giản: gói 1, 3, 6 nạp bằng đúng loader đóng bán (pk.loader.sql đã ghim) trên pk_booking_it, rồi đi LUỒNG DỊCH VỤ CHUNG
 * qua HTTP: đóng bán bị chặn → quản trị mở bán → bệnh nhân xem giờ khả dụng và đặt lịch (không suất, không giữ chỗ) → chống trùng giờ
 * của bệnh nhân và sức chứa → lịch có trong danh sách chung → lễ tân tiếp nhận (một phiếu, một hóa đơn theo giá gói, chỉ định thành
 * phần giá 0) → tiếp nhận lặp không tạo thêm → bác sĩ cùng khoa nhận phiếu (bác sĩ khác khoa bị từ chối) → xét nghiệm thành phần đúng
 * bộ phận phụ trách → hoàn tất. Kèm một ca khám thường (phiếu chung quầy) để chứng minh luồng cũ không đổi.
 * Chạy với {@code -Dpk.it.realLab=true}. Ngày đặt là NGÀY MAI (đúng quy tắc kênh bệnh nhân); trước khi tiếp nhận (chỉ đúng ngày hẹn)
 * bài thử chuyển ngày hẹn sang hôm nay bằng SQL trên DB cô lập (bước chuẩn bị, không phải hành vi của ứng dụng).
 */
@SpringBootTest(classes = PackageSimpleFlowHttpIT.HttpConfig.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.config.name=pk-http-simple-flow", "spring.main.banner-mode=off",
                "spring.jackson.default-property-inclusion=always", "pk.d8pkg.enabled=true", "pk.booking.service.capacity=2"})
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageSimpleFlowHttpIT {
    private static final byte[] SECRET = new SecureRandom().generateSeed(32);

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
            HealthPlanController.class, HtmlController.class, com.dcm.demo.controller.SpecialtyController.class})
    static class HttpConfig {
        @Bean
        com.dcm.demo.service.account.OwnerPhoneService ownerPhones() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.account.OwnerPhoneService.class);
        }

        @Bean
        com.dcm.demo.service.interfaces.ParamService paramService() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.interfaces.ParamService.class);
        }

        /** Danh sách phiếu của bác sĩ dùng UserService.getCurrentUser(): trả người dùng thật của JWT (mock mặc định của cấu hình trả null). */
        @Bean
        @org.springframework.context.annotation.Primary
        com.dcm.demo.service.interfaces.UserService currentUserService(com.dcm.demo.repository.UserRepository users) {
            com.dcm.demo.service.interfaces.UserService service = org.mockito.Mockito.mock(com.dcm.demo.service.interfaces.UserService.class);
            org.mockito.Mockito.when(service.getCurrentUser()).thenAnswer(inv -> {
                var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
                return auth == null ? null : users.findById(Integer.valueOf(auth.getName())).orElse(null);
            });
            return service;
        }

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

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();
    private final List<String> passed = new ArrayList<>();
    private SixPackageItFixture.World w;

    record Resp(int status, JsonNode json, String raw) {
        JsonNode data() {
            return json.has("data") ? json.path("data") : json;
        }

        String code() {
            return json.path("data").isTextual() ? json.path("data").asText() : null;
        }
    }

    private Resp call(String method, String path, Integer user, String role, Object body) throws Exception {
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
    }

    private long dbLong(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? -1 : v;
    }

    private JsonNode ok(String label, Resp r) {
        assertEquals(200, r.status(), label + ": " + r.raw());
        passed.add(label);
        return r.data();
    }

    private void err(String label, Resp r, int status, String code) {
        assertEquals(status, r.status(), label + ": " + r.raw());
        assertEquals(code, r.code(), label + ": " + r.raw());
        passed.add(label);
    }

    private void check(String label, boolean cond, String detail) {
        assertTrue(cond, label + ": " + detail);
        passed.add(label);
    }

    private LocalDate tomorrow() {
        return LocalDate.now(clock).plusDays(1);
    }

    private List<String> availableTimes(Resp availability) {
        List<String> times = new ArrayList<>();
        for (JsonNode group : availability.data().path("groups")) {
            group.path("availableTimes").forEach(t -> times.add(t.asText()));
        }
        return times;
    }

    @Test
    void closedPackagesBookReceiveAndExamineThroughTheCommonFlow() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        assertTrue(Boolean.getBoolean("pk.it.realLab"), "cần xét nghiệm thật");
        w = fixture.createLoaderBase(UUID.randomUUID().toString().substring(0, 6));
        String legacy8 = String.valueOf(jdbc.queryForList("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", w.labServices.get("LEGACY8")));
        try {
            fixture.loadClosed(w);
            assertEquals(List.of("GOI1", "GOI3", "GOI6"), w.packages.stream().map(SixPackageItFixture.Pkg::key).toList());
            assertEquals(0, dbLong("SELECT COUNT(*) FROM suat_goi_kham"));
            assertEquals(0, dbLong("SELECT COUNT(*) FROM phan_bo_bac_si"));
            passed.add("nạp loader: G1/G3/G6 đóng bán, 0 suất, 0 phân bổ bác sĩ");
            int n = 0;
            // thời điểm nằm trong lưới giờ dịch vụ, khác nhau theo gói để chứng minh chống trùng riêng bằng cùng một bệnh nhân
            for (var pkg : w.packages) {
                String group = switch (pkg.key()) { case "GOI1" -> "HUY"; case "GOI3" -> "NH"; default -> "TUAN"; };
                String otherDept = switch (group) { case "HUY" -> "KTQ"; case "NH" -> "NOI"; default -> "KB"; };
                int doctorUser = w.groupDoctorUsers.get(group).get(0);
                int outsiderUser = fixture.extraDoctor(w, "ngoai-" + pkg.key(), otherDept)[1];
                int expectedLabs = pkg.key().equals("GOI1") ? 2 : 1;
                int p1 = w.patients.get(0);
                int p2 = w.patients.get(1);
                int expectedFee = pkg.price().intValueExact();
                String label = pkg.key() + ": ";

                // ---- 1. đóng bán: giờ khả dụng và đặt lịch đều bị chặn với mã rõ ràng
                String date = tomorrow().toString();
                Resp closedAvailability = call("GET", "/api/appointments/service-availability?serviceId=" + pkg.id() + "&date=" + date,
                        w.patientUser, "BENH_NHAN", null);
                err(label + "đóng bán: xem giờ khả dụng trả APPT_409_PACKAGE_NOT_ON_SALE", closedAvailability, 409, "APPT_409_PACKAGE_NOT_ON_SALE");
                long apptBefore = dbLong("SELECT COUNT(*) FROM dat_lich_kham");
                err(label + "đóng bán: đặt lịch bị chặn APPT_409_PACKAGE_NOT_ON_SALE", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                        Map.of("patientId", p1, "healthPlanId", pkg.id(), "date", date, "time", "08:00:00")), 409, "APPT_409_PACKAGE_NOT_ON_SALE");
                assertEquals(apptBefore, dbLong("SELECT COUNT(*) FROM dat_lich_kham"));

                // ---- 2. quản trị mở bán (lệnh quản trị hiện có); không tạo suất, không phân bổ bác sĩ
                JsonNode detail = ok(label + "danh mục: chi tiết gói", call("GET", "/api/services/optional/" + pkg.id(), null, null, null));
                check(label + "danh mục: gói đang đóng bán", detail.path("salesOpen").isBoolean() && !detail.path("salesOpen").asBoolean(), detail.toString());
                ok(label + "quản trị: mở bán", call("PUT", "/api/admin/packages/" + pkg.id() + "/sales", w.adminId, "ADMIN",
                        Map.of("salesOpen", true, "expectedVersion", detail.path("version").asInt())));
                assertEquals(0, dbLong("SELECT COUNT(*) FROM suat_goi_kham"));
                assertEquals(0, dbLong("SELECT COUNT(*) FROM phan_bo_bac_si"));

                // ---- 3. bệnh nhân xem giờ khả dụng (luồng dịch vụ chung) và đặt
                Resp availability = call("GET", "/api/appointments/service-availability?serviceId=" + pkg.id() + "&date=" + date,
                        w.patientUser, "BENH_NHAN", null);
                ok(label + "giờ khả dụng 200", availability);
                List<String> times = availableTimes(availability);
                check(label + "giờ khả dụng: có giờ trong lưới 30 phút", times.size() >= 10 && times.contains("08:00:00"), times.toString());
                check(label + "giờ khả dụng: giá = giá gói chốt", availability.data().path("price").asInt() == expectedFee, availability.data().toString());
                String time = times.get(n * 2); // khác giờ giữa các gói
                JsonNode booked = ok(label + "bệnh nhân đặt lịch (ngày mai)", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                        Map.of("patientId", p1, "healthPlanId", pkg.id(), "date", date, "time", time, "symptoms", "IT gói")));
                int appt = booked.path("id").asInt();
                check(label + "lịch: trạng thái DA_XAC_NHAN, giá chốt, phiên bản gói, không suất",
                        "DA_XAC_NHAN".equals(booked.path("status").asText()) && booked.path("lockedPrice").asInt() == expectedFee
                                && booked.path("packageVersionId").asInt() == pkg.versionId() && booked.path("slotId").isNull(), booked.toString());
                assertEquals(0, dbLong("SELECT COUNT(*) FROM giu_cho WHERE id_dat_lich = ?", appt));
                assertEquals(0, dbLong("SELECT COUNT(*) FROM suat_goi_kham"));

                // ---- 4. chống trùng và sức chứa do backend quyết định
                err(label + "chống trùng: cùng bệnh nhân, cùng giờ bị APPT_409_PATIENT", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                        Map.of("patientId", p1, "healthPlanId", pkg.id(), "date", date, "time", time)), 409, "APPT_409_PATIENT");
                JsonNode second = ok(label + "sức chứa 2: bệnh nhân khác đặt cùng giờ (chỗ thứ hai)", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                        Map.of("patientId", p2, "healthPlanId", pkg.id(), "date", date, "time", time)));
                check(label + "chỗ thứ hai: lịch DA_XAC_NHAN", "DA_XAC_NHAN".equals(second.path("status").asText()), second.toString());
                err(label + "sức chứa: bệnh nhân thứ ba, cùng giờ đã đủ chỗ APPT_409_SERVICE_FULL",
                        call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                                Map.of("patientId", w.patients.get(2), "healthPlanId", pkg.id(), "date", date, "time", time)), 409, "APPT_409_SERVICE_FULL");
                List<String> after = availableTimes(call("GET", "/api/appointments/service-availability?serviceId=" + pkg.id() + "&date=" + date,
                        w.patientUser, "BENH_NHAN", null));
                check(label + "giờ khả dụng sau khi đặt: không còn giờ vừa đặt", !after.contains(time) && after.size() == times.size() - 1, after.toString());
                err(label + "giờ ngoài lưới bị APPT_400_SERVICE_SLOT", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                        Map.of("patientId", p2, "healthPlanId", pkg.id(), "date", date, "time", "12:00:00")), 400, "APPT_400_SERVICE_SLOT");
                err(label + "người lạ không đặt cho hồ sơ không liên kết", call("POST", "/api/appointments", w.strangerUser, "BENH_NHAN",
                        Map.of("patientId", p2, "healthPlanId", pkg.id(), "date", date, "time", "16:30:00")), 403, "APPT_403");

                // ---- 5. lịch gói nằm trong danh sách chung của lễ tân và của bệnh nhân
                JsonNode staffList = ok(label + "danh sách lịch chung (lễ tân)", call("GET", "/api/appointments?limit=100", w.staffId, "LE_TAN", null));
                check(label + "lịch gói có trong danh sách lịch chung của lễ tân (kèm tên gói)", contains(staffList, appt, pkg.id()),
                        "staff=" + staffList);

                // ---- 6. tiếp nhận: chỉ đúng ngày hẹn
                err(label + "tiếp nhận trước ngày hẹn bị RCP_409_DATE", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                        Map.of("paymentCollected", true)), 409, "RCP_409_DATE");
                jdbc.update("UPDATE dat_lich_kham SET ngay_kham = ? WHERE id_dat_lich = ?", LocalDate.now(clock), appt); // chuẩn bị, không phải hành vi ứng dụng
                JsonNode viewBefore = ok(label + "GET tiếp nhận trước khi nhận", call("GET", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN", null));
                check(label + "GET báo serviceReceptionSupported=true (gói khám)", viewBefore.path("serviceReceptionSupported").asBoolean(false), viewBefore.toString());
                err(label + "tiếp nhận không xác nhận thu tiền bị RCP_400_PAYMENT", call("POST", "/api/appointments/" + appt + "/reception",
                        w.staffId, "LE_TAN", Map.of("paymentCollected", false)), 400, "RCP_400_PAYMENT");
                assertEquals(0, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_dat_lich = ?", appt));
                JsonNode received = ok(label + "tiếp nhận bằng màn hiện có", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                        Map.of("paymentCollected", true)));
                check(label + "tiếp nhận: CREATED, một hóa đơn theo giá gói", "CREATED".equals(received.path("outcome").asText())
                        && received.path("invoice").path("total").asInt() == expectedFee && received.path("invoice").path("due").asInt() == 0, received.toString());
                int recordId = received.path("recordId").asInt();
                assertEquals(1, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_dat_lich = ?", appt));
                assertEquals(1, dbLong("SELECT COUNT(*) FROM hoa_don_thanh_toan WHERE id_phieu_kham = ?", recordId));
                assertEquals(1, dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don WHERE h.id_phieu_kham = ?", recordId));
                assertEquals(expectedLabs, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ?", recordId));
                assertEquals(0, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? AND gia <> 0", recordId));
                assertEquals(0, dbLong("SELECT COUNT(*) FROM tien_trinh_buoc WHERE id_phieu_kham = ?", recordId));
                assertEquals(0, dbLong("SELECT COUNT(*) FROM giu_cho WHERE id_dat_lich = ?", appt));
                assertEquals("HOAN_THANH", jdbc.queryForObject("SELECT trang_thai FROM dat_lich_kham WHERE id_dat_lich = ?", String.class, appt));
                passed.add(label + "tiếp nhận: 1 phiếu, 1 hóa đơn, 1 dòng phí gói, " + expectedLabs + " chỉ định giá 0, không tiến trình bước, không giữ chỗ");

                // ---- 7. tiếp nhận lặp: không thêm phiếu, hóa đơn, chỉ định
                long[] counts = {dbLong("SELECT COUNT(*) FROM phieu_kham_benh"), dbLong("SELECT COUNT(*) FROM hoa_don_thanh_toan"),
                        dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don"), dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem")};
                for (int again = 0; again < 2; again++) {
                    JsonNode repeat = ok(label + "tiếp nhận lặp #" + (again + 1), call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                            Map.of("paymentCollected", true)));
                    check(label + "tiếp nhận lặp trả EXISTING cùng phiếu", "EXISTING".equals(repeat.path("outcome").asText())
                            && repeat.path("recordId").asInt() == recordId, repeat.toString());
                }
                assertEquals(counts[0], dbLong("SELECT COUNT(*) FROM phieu_kham_benh"));
                assertEquals(counts[1], dbLong("SELECT COUNT(*) FROM hoa_don_thanh_toan"));
                assertEquals(counts[2], dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don"));
                assertEquals(counts[3], dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem"));
                passed.add(label + "tiếp nhận lặp: số phiếu, hóa đơn, dòng phí, chỉ định không đổi");

                // ---- 8. bác sĩ cùng khoa nhận phiếu; khác khoa bị từ chối; thấy hạng mục của gói
                Resp pool = call("GET", "/api/medical-record/doctor?isAllDepartment=true&limit=50", doctorUser, "BAC_SI", null);
                check(label + "phiếu chung của khoa có phiếu gói", pool.status() == 200 && containsRecord(pool.data(), recordId), "status " + pool.status() + " " + pool.raw());
                Resp outsiderPool = call("GET", "/api/medical-record/doctor?isAllDepartment=true&limit=50", outsiderUser, "BAC_SI", null);
                check(label + "phiếu chung của khoa khác không có phiếu gói", outsiderPool.status() == 200 && !containsRecord(outsiderPool.data(), recordId), outsiderPool.raw());
                err(label + "bác sĩ khác khoa không nhận được phiếu (MR_403)", call("POST", "/api/medical-record/" + recordId + "/start", outsiderUser, "BAC_SI", null), 403, "MR_403");
                JsonNode started = ok(label + "bác sĩ cùng khoa nhận phiếu", call("POST", "/api/medical-record/" + recordId + "/start", doctorUser, "BAC_SI", null));
                check(label + "phiếu DANG_KHAM đúng bác sĩ", "DANG_KHAM".equals(started.path("status").asText()), started.toString());
                JsonNode detailRecord = ok(label + "bác sĩ xem phiếu", call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null));
                int shownLabs = 0;
                for (JsonNode d : detailRecord.path("invoiceDetailsResponse")) {
                    shownLabs += d.path("multipleLab").size();
                }
                check(label + "hóa đơn hiển thị đủ " + expectedLabs + " xét nghiệm thành phần của gói", shownLabs == expectedLabs, detailRecord.toString());
                notNull(detailRecord);

                // ---- 9. chuyển chỉ định đến bộ phận phụ trách và hoàn tất
                ok(label + "chuyển chờ xét nghiệm", call("POST", "/api/medical-record/" + recordId + "/await-labs", doctorUser, "BAC_SI", null));
                for (Map<String, Object> lab : jdbc.queryForList("SELECT c.id_chi_dinh AS id, d.ma_dich_vu AS code FROM chi_dinh_xet_nghiem c"
                        + " JOIN dich_vu_kham d ON d.id_dich_vu = c.id_dich_vu WHERE c.id_phieu_kham = ? ORDER BY c.id_chi_dinh", recordId)) {
                    int labId = ((Number) lab.get("id")).intValue();
                    boolean cbc = "XN_MAU_TQ".equals(lab.get("code"));
                    int performer = cbc ? w.labDoctorUsers.get(0) : w.groupDoctorUsers.get("NH").get(0);
                    int wrong = cbc ? w.groupDoctorUsers.get("NH").get(0) : w.labDoctorUsers.get(0);
                    check(label + "chỉ định " + lab.get("code") + ": bộ phận khác không nhận được", call("POST", "/api/lab-orders/" + labId + "/accept", wrong, "BAC_SI", null).status() == 403, "đã nhận nhầm");
                    realLab(label, labId, performer);
                }
                JsonNode record = ok(label + "đọc phiếu trước khi hoàn tất", call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null));
                JsonNode done = ok(label + "hoàn tất phiếu", call("POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI",
                        Map.of("symptoms", "IT gói", "clinicalExamination", "IT", "diagnosis", "IT", "treatmentPlan", "IT", "note", "",
                                "expectedVersion", record.path("contentVersion").asText())));
                assertEquals("HOAN_THANH", done.path("status").asText());
                System.out.println("[IT-simple] " + pkg.key() + ": đóng bán, mở bán, giờ khả dụng, đặt, chống trùng/sức chứa, danh sách chung, tiếp nhận 1 lần, nhận phiếu cùng khoa, xét nghiệm, hoàn tất");
                n++;
            }

            // ---- 10. ca khám thường (phiếu chung quầy) không đổi hành vi khi D8-PKG bật
            String code = "ITNORMAL" + w.tag;
            jdbc.update("INSERT INTO phieu_kham_benh (ma_phieu_kham, id_benh_nhan, id_goi_kham, trang_thai) VALUES (?,?,?,'CHO_KHAM')",
                    code, w.patients.get(2), w.labServices.get("LEGACY8"));
            int normal = Math.toIntExact(dbLong("SELECT id_phieu_kham FROM phieu_kham_benh WHERE ma_phieu_kham=?", code));
            int nhUser = w.groupDoctorUsers.get("NH").get(0);
            int outsiderUser = fixture.extraDoctor(w, "ngoai-thuong", "KTQ")[1];
            err("khám thường: bác sĩ khác khoa không nhận (MR_403)", call("POST", "/api/medical-record/" + normal + "/start", outsiderUser, "BAC_SI", null), 403, "MR_403");
            JsonNode normalStarted = ok("khám thường: bác sĩ cùng khoa nhận phiếu", call("POST", "/api/medical-record/" + normal + "/start", nhUser, "BAC_SI", null));
            assertEquals("DANG_KHAM", normalStarted.path("status").asText());
            JsonNode normalRecord = ok("khám thường: đọc phiếu", call("GET", "/api/medical-record/" + normal, nhUser, "BAC_SI", null));
            JsonNode normalDone = ok("khám thường: hoàn tất", call("POST", "/api/medical-record/" + normal + "/complete", nhUser, "BAC_SI",
                    Map.of("symptoms", "IT", "clinicalExamination", "IT", "diagnosis", "IT", "treatmentPlan", "IT", "note", "",
                            "expectedVersion", normalRecord.path("contentVersion").asText())));
            assertEquals("HOAN_THANH", normalDone.path("status").asText());

            assertEquals(legacy8, String.valueOf(jdbc.queryForList("SELECT * FROM dich_vu_kham WHERE id_dich_vu = ?", w.labServices.get("LEGACY8"))),
                    "dịch vụ cũ ID 8 phải giữ nguyên");
            passed.add("dịch vụ cũ (ID 8 tương đương) giữ nguyên dòng dữ liệu");
            passed.forEach(s -> System.out.println("[IT-simple] PASS " + s));
        } finally {
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
    }

    /**
     * Hồi quy P1: thành phần của dòng gói lấy theo phiên bản ĐÃ CHỐT trên lịch, không theo phiên bản hiện hành. Đặt G1 ở phiên bản có CBC,
     * admin đổi phiên bản hiện hành sang bản BỎ CBC, rồi tiếp nhận lịch cũ: CBC vẫn có chỉ định, vẫn hiện dưới phí gói và vẫn không xóa được.
     */
    @Test
    void lockedVersionKeepsComponentsAfterCurrentVersionDropsThem() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        w = fixture.createLoaderBase(UUID.randomUUID().toString().substring(0, 6));
        try {
            fixture.loadClosed(w);
            var g1 = w.packages.get(0);
            int cbc = w.labServices.get("CBC");
            int doctorUser = w.groupDoctorUsers.get("HUY").get(0);
            JsonNode detail = ok("G1: chi tiết gói", call("GET", "/api/services/optional/" + g1.id(), null, null, null));
            ok("G1: mở bán", call("PUT", "/api/admin/packages/" + g1.id() + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", true, "expectedVersion", detail.path("version").asInt())));
            String date = tomorrow().toString();
            int appt = ok("G1: đặt lịch ở phiên bản có CBC", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", g1.id(), "date", date, "time", "08:00:00"))).path("id").asInt();
            assertEquals(g1.versionId(), jdbc.queryForObject("SELECT id_phien_ban_goi FROM dat_lich_kham WHERE id_dat_lich = ?", Integer.class, appt));
            assertEquals(1, dbLong("SELECT COUNT(*) FROM buoc_goi WHERE id_phien_ban = ? AND id_dich_vu_xet_nghiem = ?", g1.versionId(), cbc));

            // admin tạo phiên bản mới BỎ CBC (đánh số lại bước, bỏ tiên quyết trỏ tới CBC) và nó thành phiên bản hiện hành
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT id_buoc, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong, id_nguon_luc_nhan_luc,"
                    + " id_dich_vu_xet_nghiem, offset_phut, thoi_luong_phut FROM buoc_goi WHERE id_phien_ban = ? ORDER BY thu_tu", g1.versionId());
            Map<Integer, Integer> orderOf = new LinkedHashMap<>();
            List<Map<String, Object>> steps = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                if (r.get("id_dich_vu_xet_nghiem") != null && ((Number) r.get("id_dich_vu_xet_nghiem")).intValue() == cbc) {
                    continue;
                }
                int order = steps.size() + 1;
                orderOf.put(((Number) r.get("id_buoc")).intValue(), order);
                List<Integer> pre = new ArrayList<>();
                for (Integer p : jdbc.queryForList("SELECT id_buoc_tien_quyet FROM buoc_goi_tien_quyet WHERE id_buoc = ?", Integer.class, r.get("id_buoc"))) {
                    if (orderOf.containsKey(p)) {
                        pre.add(orderOf.get(p));
                    }
                }
                Object required = r.get("bat_buoc");
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("order", order);
                m.put("type", r.get("loai"));
                m.put("name", r.get("ten"));
                m.put("required", Boolean.TRUE.equals(required) || (required instanceof Number n && n.intValue() != 0));
                m.put("roomResourceId", r.get("id_nguon_luc_phong"));
                m.put("staffResourceId", r.get("id_nguon_luc_nhan_luc"));
                m.put("labServiceId", r.get("id_dich_vu_xet_nghiem"));
                m.put("offsetMinutes", r.get("offset_phut"));
                m.put("durationMinutes", r.get("thoi_luong_phut"));
                m.put("prerequisiteOrders", pre);
                steps.add(m);
            }
            ok("admin: tạo phiên bản mới bỏ CBC", call("POST", "/api/admin/packages/" + g1.id() + "/versions", w.adminId, "ADMIN",
                    Map.of("price", g1.price(), "steps", steps)));
            int current = jdbc.queryForObject("SELECT id_phien_ban_hien_hanh FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, g1.id());
            check("phiên bản hiện hành đã đổi và không còn CBC", current != g1.versionId()
                    && dbLong("SELECT COUNT(*) FROM buoc_goi WHERE id_phien_ban = ? AND id_dich_vu_xet_nghiem = ?", current, cbc) == 0, "current=" + current);
            assertEquals(g1.versionId(), jdbc.queryForObject("SELECT id_phien_ban_goi FROM dat_lich_kham WHERE id_dat_lich = ?", Integer.class, appt));

            // tiếp nhận lịch cũ: chỉ định theo phiên bản đã chốt (có CBC)
            jdbc.update("UPDATE dat_lich_kham SET ngay_kham = ? WHERE id_dat_lich = ?", LocalDate.now(clock), appt); // chuẩn bị trên DB cô lập
            JsonNode received = ok("tiếp nhận lịch cũ", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)));
            int recordId = received.path("recordId").asInt();
            assertEquals(2, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ?", recordId));
            assertEquals(1, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? AND id_dich_vu = ?", recordId, cbc));
            int cbcLab = Math.toIntExact(dbLong("SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? AND id_dich_vu = ?", recordId, cbc));

            // chi tiết phiếu: CBC vẫn hiện dưới dòng phí gói (đọc bằng bác sĩ cùng khoa sau khi nhận phiếu)
            ok("bác sĩ cùng khoa nhận phiếu", call("POST", "/api/medical-record/" + recordId + "/start", doctorUser, "BAC_SI", null));
            JsonNode record = ok("đọc chi tiết phiếu", call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null));
            boolean shown = false;
            int multiple = 0;
            for (JsonNode d : record.path("invoiceDetailsResponse")) {
                for (JsonNode lab : d.path("multipleLab")) {
                    multiple++;
                    shown |= lab.path("healthPlanId").asInt(-1) == cbc;
                }
            }
            check("CBC vẫn hiện dưới phí gói (2 xét nghiệm)", shown && multiple == 2, "multipleLab=" + multiple + " " + record.path("invoiceDetailsResponse"));

            // và vẫn được bảo vệ khi xóa
            Resp del = call("DELETE", "/api/lab-orders/" + cbcLab, doctorUser, "BAC_SI", null);
            check("xóa chỉ định CBC bị chặn LAB_409_PACKAGE", del.status() == 409 && "LAB_409_PACKAGE".equals(del.code()), "status " + del.status() + " " + del.raw());
            assertEquals(2, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ?", recordId));
            passed.forEach(p -> System.out.println("[IT-p1] PASS " + p));
        } finally {
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
    }

    /**
     * Hồi quy P1 (phiên bản chốt RỖNG xét nghiệm): G1 chốt phiên bản chỉ có Tiếp nhận + Khám (0 xét nghiệm). Bác sĩ thêm CBC ngoài
     * gói: CBC hiện dưới DÒNG PHÍ RIÊNG (không bị coi là thành phần gói theo cấu hình cũ CBC+Glucose của G1) và xóa được theo quy tắc
     * chỉ định lẻ (chưa thu, đúng một dòng phí).
     */
    @Test
    void lockedVersionWithoutLabsTreatsAddedCbcAsExtra() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        w = fixture.createLoaderBase(UUID.randomUUID().toString().substring(0, 6));
        try {
            fixture.loadClosed(w);
            var g1 = w.packages.get(0);
            int cbc = w.labServices.get("CBC");
            int doctorUser = w.groupDoctorUsers.get("HUY").get(0);
            // giống pk_local: G1 (id 6) có cấu hình thành phần cũ CBC + Glucose; fixture không tạo nên thêm trên DB cô lập (xóa ở finally)
            jdbc.update("INSERT INTO chi_tiet_dich_vu (id_goi_kham, id_xet_nghiem) VALUES (?, ?), (?, ?)", g1.id(), cbc, g1.id(), w.labServices.get("GLUCOSE"));
            check("cấu hình cũ của G1 có CBC (để ca này có ý nghĩa)",
                    dbLong("SELECT COUNT(*) FROM chi_tiet_dich_vu WHERE id_goi_kham = ? AND id_xet_nghiem = ?", g1.id(), cbc) == 1, "không có CBC trong cấu hình cũ");

            // phiên bản mới chỉ gồm các bước không phải xét nghiệm, thành hiện hành TRƯỚC khi đặt → lịch chốt phiên bản 0 xét nghiệm
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT id_buoc, loai, ten, bat_buoc, id_nguon_luc_phong, id_nguon_luc_nhan_luc,"
                    + " offset_phut, thoi_luong_phut FROM buoc_goi WHERE id_phien_ban = ? AND loai <> 'XET_NGHIEM' ORDER BY thu_tu", g1.versionId());
            List<Map<String, Object>> steps = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                Object required = r.get("bat_buoc");
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("order", steps.size() + 1);
                m.put("type", r.get("loai"));
                m.put("name", r.get("ten"));
                m.put("required", Boolean.TRUE.equals(required) || (required instanceof Number n && n.intValue() != 0));
                m.put("roomResourceId", r.get("id_nguon_luc_phong"));
                m.put("staffResourceId", r.get("id_nguon_luc_nhan_luc"));
                m.put("labServiceId", null);
                m.put("offsetMinutes", r.get("offset_phut"));
                m.put("durationMinutes", r.get("thoi_luong_phut"));
                m.put("prerequisiteOrders", steps.isEmpty() ? List.of() : List.of(steps.size()));
                steps.add(m);
            }
            ok("admin: tạo phiên bản 0 xét nghiệm", call("POST", "/api/admin/packages/" + g1.id() + "/versions", w.adminId, "ADMIN",
                    Map.of("price", g1.price(), "steps", steps)));
            int locked = jdbc.queryForObject("SELECT id_phien_ban_hien_hanh FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, g1.id());
            assertEquals(0, dbLong("SELECT COUNT(*) FROM buoc_goi WHERE id_phien_ban = ? AND loai = 'XET_NGHIEM'", locked));
            JsonNode detail = ok("G1: chi tiết gói", call("GET", "/api/services/optional/" + g1.id(), null, null, null));
            ok("G1: mở bán", call("PUT", "/api/admin/packages/" + g1.id() + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", true, "expectedVersion", detail.path("version").asInt())));
            int appt = ok("G1: đặt lịch ở phiên bản 0 xét nghiệm", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", g1.id(), "date", tomorrow().toString(), "time", "08:00:00"))).path("id").asInt();
            assertEquals(locked, jdbc.queryForObject("SELECT id_phien_ban_goi FROM dat_lich_kham WHERE id_dat_lich = ?", Integer.class, appt));

            jdbc.update("UPDATE dat_lich_kham SET ngay_kham = ? WHERE id_dat_lich = ?", LocalDate.now(clock), appt); // chuẩn bị trên DB cô lập
            int recordId = ok("tiếp nhận", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                    Map.of("paymentCollected", true))).path("recordId").asInt();
            assertEquals(0, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ?", recordId));

            // bác sĩ cùng khoa nhận phiếu và thêm CBC ngoài gói
            ok("bác sĩ cùng khoa nhận phiếu", call("POST", "/api/medical-record/" + recordId + "/start", doctorUser, "BAC_SI", null));
            ok("bác sĩ thêm CBC ngoài gói", call("POST", "/api/lab-orders", doctorUser, "BAC_SI", Map.of("recordId", recordId, "healthPlanId", cbc)));
            int cbcLab = Math.toIntExact(dbLong("SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? AND id_dich_vu = ?", recordId, cbc));
            long linesBefore = dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don WHERE h.id_phieu_kham = ?", recordId);
            assertEquals(2, linesBefore);

            JsonNode record = ok("đọc chi tiết phiếu", call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null));
            JsonNode packageLine = null;
            JsonNode cbcLine = null;
            for (JsonNode d : record.path("invoiceDetailsResponse")) {
                if (d.path("healthPlanId").asInt(-1) == g1.id()) {
                    packageLine = d;
                } else if (d.path("healthPlanId").asInt(-1) == cbc) {
                    cbcLine = d;
                }
            }
            check("dòng phí gói không chứa CBC (phiên bản chốt 0 xét nghiệm)", packageLine != null && packageLine.path("multipleLab").size() == 0,
                    String.valueOf(packageLine));
            check("CBC hiện dưới dòng phí riêng", cbcLine != null && "SINGLE".equals(cbcLine.path("typeService").asText())
                    && cbcLine.path("singleLab").path("id").asInt(-1) == cbcLab && !cbcLine.path("labLinkConflict").asBoolean(false), String.valueOf(cbcLine));

            Resp del = call("DELETE", "/api/lab-orders/" + cbcLab, doctorUser, "BAC_SI", null);
            check("xóa CBC lẻ được (204)", del.status() == 204, "status " + del.status() + " " + del.raw());
            assertEquals(0, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ?", recordId));
            assertEquals(1, dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don WHERE h.id_phieu_kham = ?", recordId));
            passed.forEach(p -> System.out.println("[IT-p1b] PASS " + p));
        } finally {
            if (!w.packages.isEmpty()) {
                jdbc.update("DELETE FROM chi_tiet_dich_vu WHERE id_goi_kham = ?", w.packages.get(0).id());
            }
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
    }

    /**
     * Khám chuyên khoa đặt theo dịch vụ (quy tắc chốt 11/11/2026): dịch vụ khám đơn có phòng (ở đây KHAM_DINH_DUONG, phòng A01 khoa Khám
     * bệnh) mặc định đóng → admin bật bán từng dịch vụ → bệnh nhân xem giờ và đặt → chống trùng → hủy trước tiếp nhận → lễ tân tiếp nhận một
     * phiếu, một hóa đơn theo giá chốt, tiếp nhận lặp không ghi thêm → bác sĩ cùng khoa nhận, khác khoa bị từ chối → hoàn tất. Xét nghiệm lẻ
     * và gói khám không mở được qua đường này.
     */
    @Test
    void specialtyServiceBookReceiveAndExamine() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        w = fixture.createLoaderBase(UUID.randomUUID().toString().substring(0, 6));
        try {
            fixture.loadClosed(w);
            int svc = w.labServices.get("LEGACY8");
            int cbc = w.labServices.get("CBC");
            int g1 = w.packages.get(0).id();
            int fee = jdbc.queryForObject("SELECT gia FROM dich_vu_kham WHERE id_dich_vu = ?", java.math.BigDecimal.class, svc).intValueExact();
            int doctorUser = w.groupDoctorUsers.get("NH").get(0);
            int outsiderUser = fixture.extraDoctor(w, "ngoai-ck", "NOI")[1];
            String date = tomorrow().toString();
            String sp = "CK: ";

            // ---- danh mục: có dịch vụ chuyên khoa và xét nghiệm lẻ (từ 14/11/2026), đều mặc định đóng; không có gói khám
            JsonNode catalog = ok(sp + "danh mục dịch vụ chuyên khoa", call("GET", "/api/specialty-services", null, null, null));
            JsonNode entry = null;
            JsonNode labEntry = null;
            for (JsonNode e : catalog) {
                if (e.path("id").asInt() == svc) {
                    entry = e;
                }
                if (e.path("id").asInt() == cbc) {
                    labEntry = e;
                }
                check(sp + "danh mục không chứa gói khám (" + e.path("code").asText() + ")", e.path("id").asInt() != g1, e.toString());
            }
            check(sp + "xét nghiệm lẻ có trong danh mục, loại XET_NGHIEM, mặc định đóng", labEntry != null
                    && "XET_NGHIEM".equals(labEntry.path("type").asText()) && !labEntry.path("salesOpen").asBoolean(true), String.valueOf(labEntry));
            check(sp + "dịch vụ khám có loại DICH_VU", entry != null && "DICH_VU".equals(entry.path("type").asText()), String.valueOf(entry));
            check(sp + "dịch vụ có trong danh mục, mặc định đóng, có phòng và khoa", entry != null && !entry.path("salesOpen").asBoolean(true)
                    && !entry.path("roomNumber").asText("").isEmpty() && !entry.path("departmentName").asText("").isEmpty(), String.valueOf(entry));

            // ---- đóng bán: xem giờ và đặt đều bị chặn với mã riêng; xét nghiệm lẻ vẫn đóng như cũ
            err(sp + "đóng bán: xem giờ APPT_409_SERVICE_NOT_ON_SALE", call("GET", "/api/appointments/service-availability?serviceId=" + svc + "&date=" + date,
                    w.patientUser, "BENH_NHAN", null), 409, "APPT_409_SERVICE_NOT_ON_SALE");
            err(sp + "đóng bán: đặt lịch APPT_409_SERVICE_NOT_ON_SALE", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", svc, "date", date, "time", "08:00:00")), 409, "APPT_409_SERVICE_NOT_ON_SALE");
            err(sp + "xét nghiệm lẻ đang đóng: đặt lịch APPT_409_SERVICE_NOT_ON_SALE", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", cbc, "date", date, "time", "08:00:00")), 409, "APPT_409_SERVICE_NOT_ON_SALE");

            // ---- lệnh admin bật bán: quyền, đối tượng hợp lệ, phiên bản lạc quan
            int version = entry.path("version").asInt();
            err(sp + "bệnh nhân không bật bán được", call("PUT", "/api/admin/specialty-services/" + svc + "/sales", w.patientUser, "BENH_NHAN",
                    Map.of("salesOpen", true, "expectedVersion", version)), 403, "ADM_403_FORBIDDEN");
            err(sp + "không bật bán gói khám qua đường này", call("PUT", "/api/admin/specialty-services/" + g1 + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", true, "expectedVersion", 0)), 400, "ADM_400_REQUEST");
            // từ 14/11/2026 xét nghiệm lẻ bật/tắt được qua đường này (luồng đầy đủ: labSelfBookingReceiveCreatesLabOrder); bật rồi tắt lại để
            // phần còn lại của ca giữ nguyên trạng thái ban đầu
            JsonNode labOpened = ok(sp + "admin bật bán xét nghiệm lẻ", call("PUT", "/api/admin/specialty-services/" + cbc + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", true, "expectedVersion", 0)));
            ok(sp + "admin tắt lại xét nghiệm lẻ", call("PUT", "/api/admin/specialty-services/" + cbc + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", false, "expectedVersion", labOpened.path("version").asInt())));
            err(sp + "phiên bản cũ bị ADM_409_STALE", call("PUT", "/api/admin/specialty-services/" + svc + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", true, "expectedVersion", version + 7)), 409, "ADM_409_STALE");
            JsonNode opened = ok(sp + "admin bật bán", call("PUT", "/api/admin/specialty-services/" + svc + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", true, "expectedVersion", version)));
            check(sp + "đang bán sau khi bật", opened.path("salesOpen").asBoolean(false), opened.toString());

            // ---- xem giờ và đặt (luồng dịch vụ chung)
            Resp availability = call("GET", "/api/appointments/service-availability?serviceId=" + svc + "&date=" + date, w.patientUser, "BENH_NHAN", null);
            ok(sp + "giờ khả dụng 200", availability);
            List<String> times = availableTimes(availability);
            check(sp + "giờ khả dụng có giá dịch vụ", availability.data().path("price").asInt() == fee && times.size() >= 10, availability.raw());
            String time = times.get(0);
            JsonNode booked = ok(sp + "bệnh nhân đặt lịch", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", svc, "date", date, "time", time, "symptoms", "IT chuyên khoa")));
            int appt = booked.path("id").asInt();
            check(sp + "lịch DA_XAC_NHAN, giá chốt, không phiên bản gói, không suất", "DA_XAC_NHAN".equals(booked.path("status").asText())
                    && booked.path("totalAmount").asInt() == fee && booked.path("packageVersionId").isNull() && booked.path("slotId").isNull(), booked.toString());
            err(sp + "chống trùng giờ của bệnh nhân", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", svc, "date", date, "time", time)), 409, "APPT_409_PATIENT");

            // ---- hủy trước tiếp nhận (lịch thứ hai của người khác)
            int other = ok(sp + "đặt lịch thứ hai", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(1), "healthPlanId", svc, "date", date, "time", times.get(1)))).path("id").asInt();
            JsonNode cancelled = ok(sp + "bệnh nhân hủy lịch trước tiếp nhận", call("POST", "/api/appointments/" + other + "/cancel", w.patientUser, "BENH_NHAN",
                    Map.of("reason", "IT đổi kế hoạch")));
            check(sp + "lịch đã hủy", "HUY".equals(cancelled.path("status").asText())
                    && "HUY".equals(jdbc.queryForObject("SELECT trang_thai FROM dat_lich_kham WHERE id_dat_lich = ?", String.class, other)), cancelled.toString());

            // ---- tiếp nhận: một phiếu, một hóa đơn theo giá chốt; lặp không ghi thêm
            jdbc.update("UPDATE dat_lich_kham SET ngay_kham = ? WHERE id_dat_lich = ?", LocalDate.now(clock), appt); // chuẩn bị trên DB cô lập
            // review #1: GET tiếp nhận báo lịch theo dịch vụ này tiếp nhận được để dashboard mở hộp thoại
            JsonNode viewBefore = ok(sp + "GET tiếp nhận trước khi nhận", call("GET", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN", null));
            check(sp + "GET báo serviceReceptionSupported=true, NOT_RECEIVED, không bác sĩ", "NOT_RECEIVED".equals(viewBefore.path("state").asText())
                    && viewBefore.path("serviceReceptionSupported").asBoolean(false) && viewBefore.path("doctorId").isNull(), viewBefore.toString());
            err(sp + "tiếp nhận chưa xác nhận thu tiền", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                    Map.of("paymentCollected", false)), 400, "RCP_400_PAYMENT");
            JsonNode received = ok(sp + "lễ tân tiếp nhận", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                    Map.of("paymentCollected", true)));
            int recordId = received.path("recordId").asInt();
            check(sp + "tiếp nhận CREATED, hóa đơn = giá chốt", "CREATED".equals(received.path("outcome").asText())
                    && received.path("invoiceTotal").asInt() == fee && received.path("invoicePaid").asInt() == fee, received.toString());
            assertEquals(1, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_dat_lich = ?", appt));
            assertEquals(1, dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don WHERE h.id_phieu_kham = ? AND d.id_dich_vu = ?", recordId, svc));
            assertEquals(0, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ?", recordId));
            long[] counts = {dbLong("SELECT COUNT(*) FROM phieu_kham_benh"), dbLong("SELECT COUNT(*) FROM hoa_don_thanh_toan"),
                    dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don"), dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem")};
            JsonNode again = ok(sp + "tiếp nhận lặp", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)));
            check(sp + "tiếp nhận lặp EXISTING cùng phiếu", "EXISTING".equals(again.path("outcome").asText()) && again.path("recordId").asInt() == recordId, again.toString());
            assertEquals(counts[0], dbLong("SELECT COUNT(*) FROM phieu_kham_benh"));
            assertEquals(counts[1], dbLong("SELECT COUNT(*) FROM hoa_don_thanh_toan"));
            assertEquals(counts[2], dbLong("SELECT COUNT(*) FROM chi_tiet_hoa_don"));
            assertEquals(counts[3], dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem"));
            err(sp + "không hủy được sau tiếp nhận", call("POST", "/api/appointments/" + appt + "/cancel", w.patientUser, "BENH_NHAN",
                    Map.of("reason", "IT")), 409, "APPT_409_CANCEL_AFTER_RECEPTION");

            // ---- bác sĩ cùng khoa nhận phiếu, khác khoa bị từ chối, hoàn tất
            Resp pool = call("GET", "/api/medical-record/doctor?isAllDepartment=true&limit=50", doctorUser, "BAC_SI", null);
            check(sp + "phiếu chung của khoa có phiếu", pool.status() == 200 && containsRecord(pool.data(), recordId), pool.raw());
            err(sp + "bác sĩ khác khoa không nhận được", call("POST", "/api/medical-record/" + recordId + "/start", outsiderUser, "BAC_SI", null), 403, "MR_403");
            ok(sp + "bác sĩ cùng khoa nhận phiếu", call("POST", "/api/medical-record/" + recordId + "/start", doctorUser, "BAC_SI", null));
            JsonNode record = ok(sp + "đọc phiếu", call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null));
            JsonNode done = ok(sp + "hoàn tất phiếu", call("POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI",
                    Map.of("symptoms", "IT", "clinicalExamination", "IT", "diagnosis", "IT", "treatmentPlan", "IT", "note", "",
                            "expectedVersion", record.path("contentVersion").asText())));
            assertEquals("HOAN_THANH", done.path("status").asText());

            // ---- admin tắt bán: lịch mới bị chặn lại
            int v2 = opened.path("version").asInt();
            ok(sp + "admin tắt bán", call("PUT", "/api/admin/specialty-services/" + svc + "/sales", w.adminId, "ADMIN", Map.of("salesOpen", false, "expectedVersion", v2)));
            err(sp + "sau khi tắt: xem giờ bị chặn", call("GET", "/api/appointments/service-availability?serviceId=" + svc + "&date=" + date,
                    w.patientUser, "BENH_NHAN", null), 409, "APPT_409_SERVICE_NOT_ON_SALE");
            passed.forEach(p -> System.out.println("[IT-ck] PASS " + p));
        } finally {
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
    }

    // ================= Hồi quy review SPECIALTY (13/11/2026): mỗi phát hiện một ca độc lập để đối chứng được với mã cũ =================

    /** Dựng thế giới thử đã nạp loader; trả id dịch vụ khám chuyên khoa (KHAM_DINH_DUONG của fixture). */
    private int specialtyWorld() throws Exception {
        w = fixture.createLoaderBase(UUID.randomUUID().toString().substring(0, 6));
        fixture.loadClosed(w);
        return w.labServices.get("LEGACY8");
    }

    private void cleanupSpecialtyWorld(int svc) {
        if (svc > 0) {
            // phiên bản do ca thử tạo cho dịch vụ cũ: gỡ để dọn dữ liệu thử như ban đầu
            jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = NULL WHERE id_dich_vu = ?", svc);
            jdbc.update("DELETE t FROM buoc_goi_tien_quyet t JOIN buoc_goi b ON b.id_buoc = t.id_buoc JOIN phien_ban_goi v ON v.id_phien_ban = b.id_phien_ban WHERE v.id_dich_vu = ?", svc);
            jdbc.update("DELETE b FROM buoc_goi b JOIN phien_ban_goi v ON v.id_phien_ban = b.id_phien_ban WHERE v.id_dich_vu = ?", svc);
            jdbc.update("DELETE FROM phien_ban_goi WHERE id_dich_vu = ?", svc);
        }
        fixture.cleanup(w);
        assertEquals(0, fixture.remaining(w));
    }

    private JsonNode openSales(int svc) throws Exception {
        int version = jdbc.queryForObject("SELECT version_goi FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, svc);
        return ok("mở bán dịch vụ " + svc, call("PUT", "/api/admin/specialty-services/" + svc + "/sales", w.adminId, "ADMIN",
                Map.of("salesOpen", true, "expectedVersion", version)));
    }

    private int book(int svc, int patientIndex, String time) throws Exception {
        return ok("đặt lịch " + time, call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                Map.of("patientId", w.patients.get(patientIndex), "healthPlanId", svc, "date", tomorrow().toString(), "time", time))).path("id").asInt();
    }

    private JsonNode receiveToday(int appt, boolean collected) throws Exception {
        jdbc.update("UPDATE dat_lich_kham SET ngay_kham = ? WHERE id_dat_lich = ?", LocalDate.now(clock), appt); // chuẩn bị trên DB cô lập
        return ok("tiếp nhận lịch " + appt, call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                Map.of("paymentCollected", collected)));
    }

    /**
     * Xét nghiệm lẻ tự đặt (quyết định người dùng 14/11/2026): admin bật bán từng xét nghiệm → bệnh nhân xem giờ, đặt, hủy được → lễ tân tiếp nhận
     * một phiếu, một hóa đơn MỘT dòng theo giá xét nghiệm (tiền mặt) và hệ thống tạo chỉ định xét nghiệm gửi tới phòng của xét nghiệm (giống phiếu
     * tạo tại quầy, kèm dòng phí khám nội bộ KB001 giá 0 đã hoàn thành); chỉ định KHÔNG thêm dòng phí; tiếp nhận lặp không tạo thêm chỉ định.
     */
    @Test
    void labSelfBookingReceiveCreatesLabOrder() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        Integer kb001 = null;
        try {
            svc = specialtyWorld();
            int cbc = w.labServices.get("CBC");
            if (jdbc.queryForObject("SELECT COUNT(*) FROM dich_vu_kham WHERE UPPER(ma_dich_vu) = 'KB001'", Integer.class) == 0) {
                // DB cô lập không có KB001: tạo đúng dạng mục phí nội bộ (KHAC, giá 0, ngừng hoạt động, không phòng) rồi dọn ở cuối
                jdbc.update("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, version_goi) VALUES ('KB001', 'Phí khám bệnh', 'KHAC', 0, b'0', 0)");
                kb001 = jdbc.queryForObject("SELECT id_dich_vu FROM dich_vu_kham WHERE ma_dich_vu = 'KB001'", Integer.class);
            }
            int price = jdbc.queryForObject("SELECT gia FROM dich_vu_kham WHERE id_dich_vu = ?", java.math.BigDecimal.class, cbc).intValueExact();
            String date = tomorrow().toString();

            openSales(cbc);
            JsonNode slots = ok("XN: xem giờ xét nghiệm đang bán", call("GET", "/api/appointments/service-availability?serviceId=" + cbc + "&date=" + date,
                    w.patientUser, "BENH_NHAN", null));
            check("XN: có nhóm giờ", slots.path("groups").isArray() && slots.path("groups").size() > 0, slots.toString());

            int appt = book(cbc, 0, "08:00:00");
            Map<String, Object> row = jdbc.queryForMap("SELECT id_bac_si, tong_tien, trang_thai, id_phien_ban_goi FROM dat_lich_kham WHERE id_dat_lich = ?", appt);
            check("XN: lịch không bác sĩ, không phiên bản gói, đúng giá xét nghiệm", row.get("id_bac_si") == null && row.get("id_phien_ban_goi") == null
                    && ((java.math.BigDecimal) row.get("tong_tien")).intValueExact() == price, row.toString());

            int other = book(cbc, 1, "08:30:00");
            ok("XN: bệnh nhân hủy lịch xét nghiệm trước tiếp nhận", call("POST", "/api/appointments/" + other + "/cancel", w.patientUser, "BENH_NHAN",
                    Map.of("reason", "IT")));
            check("XN: lịch đã hủy", "HUY".equals(jdbc.queryForObject("SELECT trang_thai FROM dat_lich_kham WHERE id_dat_lich = ?", String.class, other)), "");

            JsonNode received = receiveToday(appt, true);
            check("XN: tiếp nhận CREATED", "CREATED".equals(received.path("outcome").asText()), received.toString());
            int recordId = received.path("recordId").asInt();
            check("XN: mã phiếu PKL{lịch}", ("PKL" + appt).equals(jdbc.queryForObject("SELECT ma_phieu_kham FROM phieu_kham_benh WHERE id_phieu_kham = ?",
                    String.class, recordId)), "");

            List<Map<String, Object>> lines = jdbc.queryForList("SELECT d.id_dich_vu, d.phi_dich_vu, d.phuong_thuc_thanh_toan FROM chi_tiet_hoa_don d"
                    + " JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don WHERE h.id_phieu_kham = ?", recordId);
            check("XN: hóa đơn đúng một dòng = giá xét nghiệm, tiền mặt", lines.size() == 1 && ((Number) lines.get(0).get("id_dich_vu")).intValue() == cbc
                    && ((java.math.BigDecimal) lines.get(0).get("phi_dich_vu")).intValueExact() == price
                    && "TIEN_MAT".equals(lines.get(0).get("phuong_thuc_thanh_toan")), lines.toString());

            List<Map<String, Object>> labs = jdbc.queryForList("SELECT c.id_dich_vu, c.gia, c.trang_thai, c.phong_thuc_hien, d.ma_dich_vu FROM chi_dinh_xet_nghiem c"
                    + " JOIN dich_vu_kham d ON d.id_dich_vu = c.id_dich_vu WHERE c.id_phieu_kham = ? ORDER BY c.id_chi_dinh", recordId);
            long labOfTest = labs.stream().filter(l -> ((Number) l.get("id_dich_vu")).intValue() == cbc
                    && ((java.math.BigDecimal) l.get("gia")).intValueExact() == price && l.get("phong_thuc_hien") != null).count();
            long examFee = labs.stream().filter(l -> "KB001".equalsIgnoreCase(String.valueOf(l.get("ma_dich_vu")))
                    && ((java.math.BigDecimal) l.get("gia")).signum() == 0 && "HOAN_THANH".equals(l.get("trang_thai"))).count();
            check("XN: một chỉ định của chính xét nghiệm (có phòng thực hiện) + một dòng KB001 giá 0 đã hoàn thành, không gì khác",
                    labs.size() == 2 && labOfTest == 1 && examFee == 1, labs.toString());

            JsonNode again = ok("XN: tiếp nhận lặp", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)));
            check("XN: tiếp nhận lặp EXISTING, không thêm chỉ định", "EXISTING".equals(again.path("outcome").asText())
                    && jdbc.queryForObject("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ?", Integer.class, recordId) == 2, again.toString());
            passed.forEach(p -> System.out.println("[IT-lab-self] PASS " + p));
        } finally {
            cleanupSpecialtyWorld(svc);
            if (kb001 != null) {
                jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu = ?", kb001);
            }
        }
    }

    /** #2: dịch vụ loại CHUYEN_KHOA không vào danh mục và không bật bán được. */
    @Test
    void reviewChuyenKhoaTypeNotOpened() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            jdbc.update("UPDATE dich_vu_kham SET loai = 'CHUYEN_KHOA' WHERE id_dich_vu = ?", svc);
            check("#2 CHUYEN_KHOA không có trong danh mục", !catalogHas(svc), "có trong danh mục");
            err("#2 CHUYEN_KHOA không bật bán được", call("PUT", "/api/admin/specialty-services/" + svc + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", true, "expectedVersion", 0)), 400, "ADM_400_REQUEST");
            jdbc.update("UPDATE dich_vu_kham SET loai = 'DICH_VU' WHERE id_dich_vu = ?", svc);
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    /** #4: một dòng loai NULL không làm hỏng GET danh mục. */
    @Test
    void reviewNullTypeDoesNotBreakCatalog() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            int cbc = w.labServices.get("CBC");
            jdbc.update("UPDATE dich_vu_kham SET loai = NULL WHERE id_dich_vu = ?", cbc);
            try {
                Resp catalog = call("GET", "/api/specialty-services", null, null, null);
                check("#4 danh mục vẫn 200 và có dịch vụ hợp lệ khi có dòng loai NULL", catalog.status() == 200 && catalogHas(svc), catalog.raw());
            } finally {
                jdbc.update("UPDATE dich_vu_kham SET loai = 'XET_NGHIEM' WHERE id_dich_vu = ?", cbc);
            }
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    /**
     * #3 + P2: còn lịch theo dịch vụ chưa xử lý thì không chuyển dịch vụ thành gói; hủy xong thì chuyển được và gói mới KHÔNG kế thừa trạng thái
     * đang bán của dịch vụ khám (xem giờ/đặt lịch đều APPT_409_PACKAGE_NOT_ON_SALE cho tới khi admin bật bán gói).
     */
    @Test
    void reviewConversionBlockedWhilePendingAndStartsClosed() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            int fee = jdbc.queryForObject("SELECT gia FROM dich_vu_kham WHERE id_dich_vu = ?", java.math.BigDecimal.class, svc).intValueExact();
            openSales(svc);
            int pending = book(svc, 1, "08:30:00");
            List<Map<String, Object>> steps = stepsOf(w.packages.get(1).versionId());
            err("#3 tạo phiên bản gói khi còn lịch chưa xử lý bị chặn", call("POST", "/api/admin/packages/" + svc + "/versions", w.adminId, "ADMIN",
                    Map.of("price", fee, "steps", steps)), 409, "ADM_409_SERVICE_HAS_APPOINTMENTS");
            check("#3 dịch vụ vẫn chưa thành gói", jdbc.queryForObject("SELECT id_phien_ban_hien_hanh FROM dich_vu_kham WHERE id_dich_vu = ?",
                    Integer.class, svc) == null, "đã có phiên bản");
            ok("hủy lịch còn lại", call("POST", "/api/appointments/" + pending + "/cancel", w.patientUser, "BENH_NHAN", Map.of("reason", "IT")));
            check("dịch vụ đang mở bán trước khi chuyển loại", jdbc.queryForObject("SELECT CAST(dang_ban AS UNSIGNED) FROM dich_vu_kham WHERE id_dich_vu = ?",
                    Integer.class, svc) == 1, "không mở bán");
            ok("#3 hết lịch chưa xử lý: tạo phiên bản gói được", call("POST", "/api/admin/packages/" + svc + "/versions", w.adminId, "ADMIN",
                    Map.of("price", fee, "steps", steps)));
            check("P2 gói mới không kế thừa đang bán (dang_ban=0)", jdbc.queryForObject("SELECT CAST(dang_ban AS UNSIGNED) FROM dich_vu_kham WHERE id_dich_vu = ?",
                    Integer.class, svc) == 0, "vẫn đang bán");
            err("P2 xem giờ gói mới: APPT_409_PACKAGE_NOT_ON_SALE", call("GET", "/api/appointments/service-availability?serviceId=" + svc + "&date=" + tomorrow(),
                    w.patientUser, "BENH_NHAN", null), 409, "APPT_409_PACKAGE_NOT_ON_SALE");
            err("P2 đặt lịch gói mới: APPT_409_PACKAGE_NOT_ON_SALE", call("POST", "/api/appointments", w.patientUser, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", svc, "date", tomorrow().toString(), "time", "09:00:00")), 409, "APPT_409_PACKAGE_NOT_ON_SALE");
            passed.forEach(p -> System.out.println("[IT-review3] PASS " + p));
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    /** P1: lịch chuyên khoa ĐÃ tiếp nhận vẫn đọc lại được và tiếp nhận lặp trả EXISTING sau khi dịch vụ được chuyển thành gói. */
    @Test
    void reviewReceivedSpecialtySurvivesConversion() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            int fee = jdbc.queryForObject("SELECT gia FROM dich_vu_kham WHERE id_dich_vu = ?", java.math.BigDecimal.class, svc).intValueExact();
            openSales(svc);
            int appt = book(svc, 0, "08:00:00");
            int recordId = receiveToday(appt, true).path("recordId").asInt();
            ok("chuyển dịch vụ thành gói (không còn lịch chờ)", call("POST", "/api/admin/packages/" + svc + "/versions", w.adminId, "ADMIN",
                    Map.of("price", fee, "steps", stepsOf(w.packages.get(1).versionId()))));
            JsonNode view = ok("P1 GET tiếp nhận sau chuyển loại", call("GET", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN", null));
            check("P1 GET vẫn RECEIVED cùng phiếu, báo tiếp nhận được", "RECEIVED".equals(view.path("state").asText())
                    && view.path("recordId").asInt() == recordId && view.path("serviceReceptionSupported").asBoolean(false), view.toString());
            JsonNode again = ok("P1 tiếp nhận lặp sau chuyển loại", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                    Map.of("paymentCollected", true)));
            check("P1 tiếp nhận lặp EXISTING cùng phiếu", "EXISTING".equals(again.path("outcome").asText()) && again.path("recordId").asInt() == recordId, again.toString());
            assertEquals(1, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_dat_lich = ?", appt));
            err("P1 hủy sau tiếp nhận vẫn báo đúng lý do", call("POST", "/api/appointments/" + appt + "/cancel", w.patientUser, "BENH_NHAN",
                    Map.of("reason", "IT")), 409, "APPT_409_CANCEL_AFTER_RECEPTION");
            passed.forEach(p -> System.out.println("[IT-review-p1] PASS " + p));
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    /**
     * #5: tiếp nhận lặp báo mâu thuẫn khi phiếu trỏ sai dịch vụ hoặc dòng phí ban đầu không phải tiền mặt; KHÔNG báo nhầm với dữ liệu hợp lệ:
     * phí phát sinh do bác sĩ thêm sau tiếp nhận, và lịch S = 0 (không thu, không phương thức).
     */
    @Test
    void reviewReceptionConsistency() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            int cbc = w.labServices.get("CBC");
            int doctorUser = w.groupDoctorUsers.get("NH").get(0);
            openSales(svc);
            int appt = book(svc, 0, "08:00:00");
            int recordId = receiveToday(appt, true).path("recordId").asInt();
            String repeat = "/api/appointments/" + appt + "/reception";

            jdbc.update("UPDATE phieu_kham_benh SET id_goi_kham = ? WHERE id_phieu_kham = ?", cbc, recordId);
            err("#5 phiếu sai dịch vụ: RCP_409_INCONSISTENT", call("POST", repeat, w.staffId, "LE_TAN", Map.of("paymentCollected", true)), 409, "RCP_409_INCONSISTENT");
            jdbc.update("UPDATE phieu_kham_benh SET id_goi_kham = ? WHERE id_phieu_kham = ?", svc, recordId);

            jdbc.update("UPDATE chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don SET d.phuong_thuc_thanh_toan = 'CHUYEN_KHOAN'"
                    + " WHERE h.id_phieu_kham = ? AND d.id_dich_vu = ?", recordId, svc);
            err("#5 dòng phí ban đầu chuyển khoản: RCP_409_INCONSISTENT", call("POST", repeat, w.staffId, "LE_TAN", Map.of("paymentCollected", true)), 409, "RCP_409_INCONSISTENT");
            jdbc.update("UPDATE chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don SET d.phuong_thuc_thanh_toan = 'TIEN_MAT'"
                    + " WHERE h.id_phieu_kham = ? AND d.id_dich_vu = ?", recordId, svc);

            // hợp lệ: bác sĩ thêm chỉ định phát sinh (dòng phí chưa thu) sau tiếp nhận → vẫn EXISTING
            ok("bác sĩ nhận phiếu", call("POST", "/api/medical-record/" + recordId + "/start", doctorUser, "BAC_SI", null));
            ok("bác sĩ thêm chỉ định phát sinh", call("POST", "/api/lab-orders", doctorUser, "BAC_SI", Map.of("recordId", recordId, "healthPlanId", w.labServices.get("GLUCOSE"))));
            JsonNode withExtra = ok("#5 có phí phát sinh: tiếp nhận lặp", call("POST", repeat, w.staffId, "LE_TAN", Map.of("paymentCollected", true)));
            check("#5 có phí phát sinh vẫn EXISTING", "EXISTING".equals(withExtra.path("outcome").asText()), withExtra.toString());

            // hợp lệ: lịch S = 0 (không thu tiền) → CREATED rồi EXISTING
            int version = jdbc.queryForObject("SELECT version_goi FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, svc);
            jdbc.update("UPDATE dich_vu_kham SET gia = 0 WHERE id_dich_vu = ?", svc);
            int free = book(svc, 1, "09:00:00");
            JsonNode created = receiveToday(free, false);
            check("#5 S=0: tiếp nhận không cần xác nhận thu, hóa đơn 0", "CREATED".equals(created.path("outcome").asText())
                    && created.path("invoiceTotal").asInt(-1) == 0, created.toString());
            JsonNode freeAgain = ok("#5 S=0: tiếp nhận lặp", call("POST", "/api/appointments/" + free + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", false)));
            check("#5 S=0 vẫn EXISTING", "EXISTING".equals(freeAgain.path("outcome").asText()), freeAgain.toString());
            assertTrue(version >= 0);
            passed.forEach(p -> System.out.println("[IT-review5] PASS " + p));
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    /** Review lần 3: hủy → dịch vụ được chuyển thành gói → gửi lại lệnh hủy (mất phản hồi) vẫn trả EXISTING, không APPT_409_CANCEL_NOT_ALLOWED. */
    @Test
    void reviewRepeatedCancelSurvivesConversion() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            int fee = jdbc.queryForObject("SELECT gia FROM dich_vu_kham WHERE id_dich_vu = ?", java.math.BigDecimal.class, svc).intValueExact();
            openSales(svc);
            int appt = book(svc, 0, "08:00:00");
            JsonNode first = ok("hủy lần đầu", call("POST", "/api/appointments/" + appt + "/cancel", w.patientUser, "BENH_NHAN", Map.of("reason", "IT")));
            check("hủy lần đầu CANCELLED", "CANCELLED".equals(first.path("outcome").asText()), first.toString());
            ok("chuyển dịch vụ thành gói (không còn lịch chờ)", call("POST", "/api/admin/packages/" + svc + "/versions", w.adminId, "ADMIN",
                    Map.of("price", fee, "steps", stepsOf(w.packages.get(1).versionId()))));
            JsonNode again = ok("hủy lặp sau chuyển loại", call("POST", "/api/appointments/" + appt + "/cancel", w.patientUser, "BENH_NHAN", Map.of("reason", "IT")));
            check("hủy lặp trả EXISTING, lịch vẫn HUY", "EXISTING".equals(again.path("outcome").asText())
                    && "HUY".equals(jdbc.queryForObject("SELECT trang_thai FROM dat_lich_kham WHERE id_dat_lich = ?", String.class, appt)), again.toString());
            // người không liên quan vẫn không hủy lặp được (kiểm quyền chạy trước định tuyến)
            err("người lạ không gọi được hủy lặp", call("POST", "/api/appointments/" + appt + "/cancel", w.strangerUser, "BENH_NHAN", Map.of("reason", "IT")), 403, "APPT_403");
            passed.forEach(p -> System.out.println("[IT-review-cancel] PASS " + p));
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    /** #5 nhánh riêng (để đối chứng độc lập): chỉ dòng phí ban đầu bị đổi sang chuyển khoản → tiếp nhận lặp RCP_409_INCONSISTENT, không EXISTING. */
    @Test
    void reviewReceptionTransferMethodInconsistent() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            openSales(svc);
            int appt = book(svc, 0, "08:00:00");
            int recordId = receiveToday(appt, true).path("recordId").asInt();
            jdbc.update("UPDATE chi_tiet_hoa_don d JOIN hoa_don_thanh_toan h ON h.id_hoa_don = d.id_hoa_don SET d.phuong_thuc_thanh_toan = 'CHUYEN_KHOAN'"
                    + " WHERE h.id_phieu_kham = ? AND d.id_dich_vu = ?", recordId, svc);
            err("#5b chỉ dòng phí chuyển khoản: RCP_409_INCONSISTENT", call("POST", "/api/appointments/" + appt + "/reception", w.staffId, "LE_TAN",
                    Map.of("paymentCollected", true)), 409, "RCP_409_INCONSISTENT");
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    /** Tắt bán TRƯỚC tiếp nhận: lịch đã đặt vẫn tiếp nhận được; giá đổi SAU lúc đặt: hóa đơn theo giá chốt. */
    @Test
    void reviewClosedBeforeReceptionAndPriceChanged() throws Exception {
        assumeTrue(System.getProperty("pk.loader.sql") != null, "cần loader SQL đã ghim");
        int svc = -1;
        try {
            svc = specialtyWorld();
            int fee = jdbc.queryForObject("SELECT gia FROM dich_vu_kham WHERE id_dich_vu = ?", java.math.BigDecimal.class, svc).intValueExact();
            JsonNode opened = openSales(svc);
            int appt = book(svc, 0, "08:00:00");
            ok("tắt bán trước tiếp nhận", call("PUT", "/api/admin/specialty-services/" + svc + "/sales", w.adminId, "ADMIN",
                    Map.of("salesOpen", false, "expectedVersion", opened.path("version").asInt())));
            jdbc.update("UPDATE dich_vu_kham SET gia = gia + 50000 WHERE id_dich_vu = ?", svc);
            JsonNode received = receiveToday(appt, true);
            check("tiếp nhận được sau khi đã tắt bán; hóa đơn theo giá chốt", "CREATED".equals(received.path("outcome").asText())
                    && received.path("invoiceTotal").asInt() == fee, received.toString());
        } finally {
            cleanupSpecialtyWorld(svc);
        }
    }

    private boolean catalogHas(int serviceId) throws Exception {
        for (JsonNode e : call("GET", "/api/specialty-services", null, null, null).data()) {
            if (e.path("id").asInt() == serviceId) {
                return true;
            }
        }
        return false;
    }

    /** Các bước của một phiên bản có sẵn, dạng body tạo phiên bản (giữ nguồn lực và tiên quyết theo thứ tự). */
    private List<Map<String, Object>> stepsOf(int versionId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id_buoc, loai, ten, bat_buoc, id_nguon_luc_phong, id_nguon_luc_nhan_luc,"
                + " id_dich_vu_xet_nghiem, offset_phut, thoi_luong_phut FROM buoc_goi WHERE id_phien_ban = ? ORDER BY thu_tu", versionId);
        Map<Integer, Integer> orderOf = new LinkedHashMap<>();
        List<Map<String, Object>> steps = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            int order = steps.size() + 1;
            orderOf.put(((Number) r.get("id_buoc")).intValue(), order);
            List<Integer> pre = new ArrayList<>();
            for (Integer p : jdbc.queryForList("SELECT id_buoc_tien_quyet FROM buoc_goi_tien_quyet WHERE id_buoc = ?", Integer.class, r.get("id_buoc"))) {
                if (orderOf.containsKey(p)) {
                    pre.add(orderOf.get(p));
                }
            }
            Object required = r.get("bat_buoc");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("order", order);
            m.put("type", r.get("loai"));
            m.put("name", r.get("ten"));
            m.put("required", Boolean.TRUE.equals(required) || (required instanceof Number n && n.intValue() != 0));
            m.put("roomResourceId", r.get("id_nguon_luc_phong"));
            m.put("staffResourceId", r.get("id_nguon_luc_nhan_luc"));
            m.put("labServiceId", r.get("id_dich_vu_xet_nghiem"));
            m.put("offsetMinutes", r.get("offset_phut"));
            m.put("durationMinutes", r.get("thoi_luong_phut"));
            m.put("prerequisiteOrders", pre);
            steps.add(m);
        }
        return steps;
    }

    private void notNull(JsonNode node) {
        assertNotNull(node);
    }

    private boolean contains(JsonNode page, int appointmentId, int serviceId) {
        JsonNode rows = page.has("content") ? page.path("content") : page;
        for (JsonNode e : rows) {
            if (e.path("id").asInt(-1) == appointmentId && e.path("healthPlanResponse").path("id").asInt(-1) == serviceId) {
                return true;
            }
        }
        return false;
    }

    private boolean containsRecord(JsonNode page, int recordId) {
        JsonNode rows = page.has("content") ? page.path("content") : page;
        for (JsonNode e : rows) {
            if (e.path("id").asInt(-1) == recordId) {
                return true;
            }
        }
        return false;
    }

    private void realLab(String label, int labOrder, int performerUser) throws Exception {
        ok(label + "xét nghiệm " + labOrder + ": bộ phận phụ trách nhận chỉ định", call("POST", "/api/lab-orders/" + labOrder + "/accept", performerUser, "BAC_SI", null));
        ok(label + "xét nghiệm " + labOrder + ": chuyển CHO_KET_QUA", call("PUT", "/api/lab-orders/status", performerUser, "BAC_SI", Map.of("id", labOrder, "status", "CHO_KET_QUA")));
        Resp order = call("GET", "/api/lab-orders/" + labOrder, performerUser, "BAC_SI", null);
        int rowId = order.data().path("labResultResponse").path("paramResults").path(0).path("id").asInt(-1);
        Map<String, Object> screen = new LinkedHashMap<>();
        screen.put("labOrderId", labOrder);
        screen.put("resultDetails", "IT ket qua");
        screen.put("summary", "IT ket luan");
        screen.put("note", "IT ghi chu");
        screen.put("explanation", "IT giai thich");
        screen.put("paramDetails", List.of(Map.of("paramId", rowId, "value", "5.0")));
        ok(label + "xét nghiệm " + labOrder + ": hoàn thành", call("PUT", "/api/lab-orders/complete", performerUser, "BAC_SI", screen));
    }
}
