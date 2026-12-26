package com.dcm.demo.service.booking;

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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * D8-PKG TẮT ({@code pk.d8pkg.enabled=false}) trên context gồm cả controller gói: route gói không tồn tại (404), danh mục dịch vụ giữ
 * nguyên hình dạng cũ (không trường gói), hàng rào bước không chạm bảng V2. (Việc backend khởi động được khi schema CHƯA áp V2 được
 * kiểm riêng bằng JAR trên DB sao cấu trúc từ pk_local.)
 */
@SpringBootTest(classes = PackageCatalogSyncHttpIT.HttpConfig.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.config.name=pk-http-gate-none", "spring.main.banner-mode=off",
                "spring.jackson.default-property-inclusion=always", "pk.d8pkg.enabled=false"})
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageDisabledHttpIT {
    @DynamicPropertySource
    static void jwt(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(PackageCatalogSyncHttpIT.SECRET));
    }

    @LocalServerPort int port;
    @Autowired SixPackageItFixture fixture;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> get(String path, int user, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(String.valueOf(user)).claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(PackageCatalogSyncHttpIT.SECRET));
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Accept", "application/json")
                .header("Authorization", "Bearer " + jwt.serialize()).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    void disabledFeatureHidesPackageRoutesAndKeepsLegacyCatalogShape() throws Exception {
        var w = fixture.create(UUID.randomUUID().toString().substring(0, 6), true);
        try {
            int bn = w.patientUser;
            assertEquals(404, get("/api/packages", bn, "BENH_NHAN").statusCode(), "GET /api/packages khi tắt");
            assertEquals(404, get("/api/admin/resources", w.adminId, "ADMIN").statusCode(), "route admin gói khi tắt");
            assertEquals(404, get("/api/appointments/package-slots?packageId=1&date=2026-12-01", bn, "BENH_NHAN").statusCode(), "suất gói khi tắt");

            HttpResponse<String> services = get("/api/services", bn, "BENH_NHAN");
            assertEquals(200, services.statusCode());
            JsonNode list = json.readTree(services.body());
            assertTrue(list.isArray() && list.size() >= 9, "danh mục dịch vụ còn đủ mục: " + list.size());
            for (JsonNode n : list) {
                assertFalse(n.has("onlinePackage") || n.has("steps") || n.has("salesOpen") || n.has("versionId"), "mục có trường gói khi tắt: " + n);
            }
            int packageId = w.packages.get(0).id();
            JsonNode detail = json.readTree(get("/api/services/optional/" + packageId, bn, "BENH_NHAN").body()).path("data");
            assertEquals(packageId, detail.path("id").asInt());
            assertFalse(detail.has("onlinePackage") || detail.has("steps") || detail.has("salesOpen") || detail.has("versionId"), "chi tiết có trường gói khi tắt");
        } finally {
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
    }
}
