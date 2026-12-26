package com.dcm.demo.service.booking;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.controller.AppointmentController;
import com.dcm.demo.controller.HealthPlanController;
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

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Đồng bộ API Dịch vụ y tế ({@code /api/services}, {@code /optional}, {@code /optional/{id}}) với API Gói khám ({@code /api/packages})
 * trên cùng dữ liệu (D8-PKG bật): mỗi gói đúng một mục, cùng tên/mã/giá phiên bản hiện hành/phòng/thành phần/quy trình/trạng thái
 * mở bán; đổi giá dịch vụ lệch phiên bản thì cả hai API vẫn theo phiên bản; tắt bán đổi ở cả hai; mục không phải gói giữ nguyên.
 */
@SpringBootTest(classes = PackageCatalogSyncHttpIT.HttpConfig.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.config.name=pk-http-gate-none", "spring.main.banner-mode=off",
                "spring.jackson.default-property-inclusion=always", "pk.d8pkg.enabled=true"})
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageCatalogSyncHttpIT {
    static final byte[] SECRET = new SecureRandom().generateSeed(32);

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
            PackageAdminController.class, AppointmentController.class, HealthPlanController.class})
    static class HttpConfig {
        @Bean
        com.dcm.demo.service.account.OwnerPhoneService ownerPhones() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.account.OwnerPhoneService.class);
        }

        @Bean
        com.dcm.demo.service.interfaces.ParamService paramService() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.interfaces.ParamService.class);
        }

        /** Ứng dụng thật chạy open-in-view mặc định (bật); context tối giản không có nên chi tiết dịch vụ (lazy) cần bù ở đây. */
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
        SixPackageItFixture sixPackageItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
            return new SixPackageItFixture(transactionManager, jdbcTemplate);
        }
    }

    @LocalServerPort int port;
    @Autowired SixPackageItFixture fixture;
    @Autowired JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();
    private final List<String> failures = new ArrayList<>();
    private int checks;

    record Resp(int status, JsonNode json) {
        JsonNode data() {
            return json.has("data") ? json.path("data") : json;
        }
    }

    private Resp get(String path, int user, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(String.valueOf(user)).claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        HttpResponse<String> r = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", "application/json").header("Authorization", "Bearer " + jwt.serialize()).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Resp(r.statusCode(), r.body() == null || r.body().isBlank() ? json.createObjectNode() : json.readTree(r.body()));
    }

    private Resp put(String path, Object body, int user, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(String.valueOf(user)).claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        HttpResponse<String> r = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", "application/json").header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + jwt.serialize())
                .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Resp(r.statusCode(), r.body() == null || r.body().isBlank() ? json.createObjectNode() : json.readTree(r.body()));
    }

    private void check(String label, boolean ok, String detail) {
        checks++;
        if (!ok) {
            failures.add(label + ": " + detail);
        }
    }

    private JsonNode byId(JsonNode array, int id) {
        JsonNode found = null;
        int count = 0;
        for (JsonNode n : array) {
            if (n.path("id").asInt(-1) == id) {
                found = n;
                count++;
            }
        }
        check("moi-muc-dung-mot-lan id=" + id, count == 1, "xuất hiện " + count + " lần");
        return found;
    }

    private static boolean money(JsonNode a, JsonNode b) {
        return a.isNumber() && b.isNumber() && a.decimalValue().compareTo(b.decimalValue()) == 0;
    }

    @Test
    void servicesCatalogAndPackagesShareOneSource() throws Exception {
        var w = fixture.create(UUID.randomUUID().toString().substring(0, 6), true);
        try {
            run(w);
        } finally {
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
        assertTrue(failures.isEmpty(), "Sai lệch (" + failures.size() + "/" + checks + "): " + String.join(" | ", failures));
    }

    private void run(SixPackageItFixture.World w) throws Exception {
        int bn = w.patientUser;
        // lệch cố ý giữa giá dịch vụ và giá phiên bản của gói 1: API phải theo phiên bản hiện hành
        jdbc.update("UPDATE dich_vu_kham SET gia = 1 WHERE id_dich_vu = ?", w.packages.get(0).id());

        Resp packages = get("/api/packages", bn, "BENH_NHAN");
        Resp services = get("/api/services", bn, "BENH_NHAN");
        Resp optional = get("/api/services/optional?type=DICH_VU", bn, "BENH_NHAN");
        check("GET /api/packages 200", packages.status() == 200 && packages.data().isArray(), "status " + packages.status());
        check("GET /api/services 200 mảng", services.status() == 200 && services.json().isArray(), "status " + services.status());
        check("GET /api/services/optional 200", optional.status() == 200 && optional.data().isArray(), "status " + optional.status());
        check("sáu gói", packages.data().size() == 6, "size " + packages.data().size());

        // mọi id trong danh sách dịch vụ là duy nhất
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        boolean unique = true;
        for (JsonNode n : services.json()) {
            unique &= ids.add(n.path("id").asInt());
        }
        check("id-dich-vu-duy-nhat", unique, "trùng id trong /api/services");

        for (var p : w.packages) {
            JsonNode pkg = byId(packages.data(), p.id());
            JsonNode inServices = byId(services.json(), p.id());
            JsonNode inOptional = byId(optional.data(), p.id());
            Resp detail = get("/api/services/optional/" + p.id(), bn, "BENH_NHAN");
            JsonNode inDetail = detail.data();
            check("detail 200 " + p.key(), detail.status() == 200, "status " + detail.status());
            if (pkg == null || inServices == null || inOptional == null) {
                continue;
            }
            for (JsonNode view : new JsonNode[]{inServices, inOptional, inDetail}) {
                check("onlinePackage " + p.key(), view.path("onlinePackage").asBoolean(false), "thiếu onlinePackage");
                check("ma " + p.key(), pkg.path("code").asText().equals(view.path("code").asText()), view.path("code") + " vs " + pkg.path("code"));
                check("ten " + p.key(), pkg.path("name").asText().equals(view.path("name").asText()), "tên");
                check("gia-theo-phien-ban " + p.key(), money(pkg.path("price"), view.path("price")) && money(pkg.path("price"), new com.fasterxml.jackson.databind.node.DecimalNode(p.price())),
                        "services " + view.path("price") + " packages " + pkg.path("price") + " mong " + p.price());
                check("phong-goi " + p.key(), pkg.path("roomNumber").asText("").equals(view.path("roomNumber").asText("")) && !pkg.path("roomNumber").asText("").isEmpty(),
                        "roomNumber " + view.path("roomNumber") + " vs " + pkg.path("roomNumber"));
                check("mo-ban " + p.key(), pkg.path("salesOpen").asBoolean() == view.path("salesOpen").asBoolean(), "salesOpen");
                check("versionId " + p.key(), pkg.path("versionId").asInt(-1) == view.path("versionId").asInt(-2), "versionId");
                check("quy-trinh " + p.key(), pkg.path("steps").equals(view.path("steps")), "steps khác nhau");
                // thành phần = xét nghiệm của các bước, cùng thứ tự, trong cả hai API
                List<Integer> expectedLabs = new ArrayList<>();
                for (var s : p.spec().steps()) {
                    if (s.labKey() != null) {
                        expectedLabs.add(jdbc.queryForObject("SELECT id_dich_vu FROM dich_vu_kham WHERE ma_dich_vu = ?", Integer.class, SixPackageItFixture.LAB_CODES.get(s.labKey())));
                    }
                }
                List<Integer> subIds = new ArrayList<>();
                view.path("subPlans").forEach(n -> subIds.add(n.path("id").asInt()));
                List<Integer> componentIds = new ArrayList<>();
                pkg.path("components").forEach(n -> componentIds.add(n.path("serviceId").asInt()));
                check("thanh-phan-services " + p.key(), subIds.equals(expectedLabs), subIds + " vs " + expectedLabs);
                check("thanh-phan-packages " + p.key(), componentIds.equals(expectedLabs), componentIds + " vs " + expectedLabs);
            }
        }
        // mục không phải gói giữ nguyên (không có trường gói)
        int labId = jdbc.queryForObject("SELECT id_dich_vu FROM dich_vu_kham WHERE ma_dich_vu = ?", Integer.class, SixPackageItFixture.LAB_CODES.get("CBC"));
        JsonNode lab = byId(services.json(), labId);
        check("xet-nghiem-le-khong-co-truong-goi", lab != null && !lab.has("onlinePackage") && !lab.has("steps") && !lab.has("salesOpen"), "mục " + lab);

        // tắt bán gói 2: cả hai API đổi cùng lúc
        var p2 = w.packages.get(1);
        int version = jdbc.queryForObject("SELECT version_goi FROM dich_vu_kham WHERE id_dich_vu = ?", Integer.class, p2.id());
        Resp off = put("/api/admin/packages/" + p2.id() + "/sales", Map.of("salesOpen", false, "expectedVersion", version), w.adminId, "ADMIN");
        check("tat-ban 200", off.status() == 200, "status " + off.status());
        JsonNode pkgAfter = byId(get("/api/packages", bn, "BENH_NHAN").data(), p2.id());
        JsonNode svcAfter = byId(get("/api/services", bn, "BENH_NHAN").json(), p2.id());
        check("tat-ban-package", pkgAfter != null && !pkgAfter.path("salesOpen").asBoolean(true), "packages " + pkgAfter);
        check("tat-ban-services", svcAfter != null && !svcAfter.path("salesOpen").asBoolean(true) && svcAfter.path("onlinePackage").asBoolean(false), "services " + svcAfter);
    }
}
