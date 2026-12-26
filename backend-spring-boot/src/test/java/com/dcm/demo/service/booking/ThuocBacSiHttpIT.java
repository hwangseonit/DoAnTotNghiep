package com.dcm.demo.service.booking;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.controller.MedicineController;
import com.dcm.demo.controller.PrescriptionController;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.service.impl.MedicineServiceImpl;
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
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THUOC-GD1: luồng bác sĩ trên danh mục thuốc vừa nạp thử vào pk_booking_it, qua HTTP thật (Tomcat nhúng loopback,
 * SecurityConfig + JWT ký thật, controller/workflow/repository thật): tìm thuốc (GET /api/medicines?keyword=) → chọn đúng dòng
 * theo tên + hàm lượng + dạng bào chế + đơn vị → tạo đơn (POST /api/prescriptions) → thêm chi tiết (POST /api/prescriptions/details)
 * → đọc lại (GET /api/prescriptions/medical-record/{id}) và đối chiếu DB. Thêm một ca chặn: bác sĩ không được phân công không ghi được.
 * <p>
 * Ca kiểm đọc từ tệp TSV {@code -Dpk.thuoc.cases} (ma_dong, keyword, ten_thuoc, ham_luong, dang_bao_che, don_vi_tinh, dang_muoi);
 * báo cáo (không có bí mật) ghi ra {@code -Dpk.thuoc.report}. Dữ liệu phụ (khoa, bác sĩ, bệnh nhân, phiếu, đơn) do
 * {@link MedicalWorkflowItFixture} tạo theo tag và dọn trong finally; KHÔNG xóa/sửa dòng thuốc của bản nạp.
 * Giới hạn: Redis/mail/SMS/WebSocket là mock; không chạy JAR đóng gói.
 */
@SpringBootTest(classes = ThuocBacSiHttpIT.HttpConfig.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.config.name=pk-thuoc-http-none", "spring.main.banner-mode=off",
                "spring.jackson.default-property-inclusion=always"})
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class ThuocBacSiHttpIT {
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
    @Import({MedicalWorkflowItConfig.class, SecurityConfig.class, GlobalExceptionHandler.class, MedicineController.class,
            MedicineServiceImpl.class, PrescriptionController.class})
    static class HttpConfig {
    }

    record Case(String ma, String keyword, String ten, String hamLuong, String dang, String donVi, boolean muoi) {
    }

    record Resp(int status, JsonNode json) {
        JsonNode data() {
            return json.path("data");
        }
    }

    @LocalServerPort int port;
    @Autowired MedicalWorkflowItFixture fixture;
    @Autowired JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();
    private final List<String> failures = new ArrayList<>();
    private final List<String> report = new ArrayList<>();
    private int checks;

    private String token(int userId, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(String.valueOf(userId)).claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        return jwt.serialize();
    }

    private Resp call(String method, String path, int userId, Object body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", "application/json").header("Authorization", "Bearer " + token(userId, "BAC_SI"));
        if (body != null) {
            b.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode node = r.body() == null || r.body().isBlank() ? json.createObjectNode() : json.readTree(r.body());
        return new Resp(r.statusCode(), node);
    }

    private void check(String label, boolean ok, String detail) {
        checks++;
        report.add((ok ? "[PASS] " : "[FAIL] ") + label + " — " + detail);
        if (!ok) {
            failures.add(label + ": " + detail);
        }
    }

    private static boolean same(JsonNode m, Case c) {
        return c.ten().equals(m.path("name").asText()) && c.hamLuong().equals(m.path("concentration").asText())
                && c.dang().equals(m.path("dosageForm").asText()) && c.donVi().equals(m.path("unit").asText());
    }

    private static String show(JsonNode m) {
        return m.path("name").asText() + " | " + m.path("concentration").asText() + " | " + m.path("dosageForm").asText()
                + " | " + m.path("unit").asText();
    }

    private List<Case> cases() throws Exception {
        String file = System.getProperty("pk.thuoc.cases");
        assertTrue(file != null && Files.isRegularFile(Path.of(file)), "thiếu -Dpk.thuoc.cases");
        List<String> lines = Files.readAllLines(Path.of(file), StandardCharsets.UTF_8);
        List<Case> out = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) {
                continue;
            }
            String[] p = line.replace("﻿", "").split("\t", -1);
            // dang_muoi: ten_muoi | duoi_dang | khong (FIX1); "co" của bản cũ vẫn tính là dạng muối
            out.add(new Case(p[0], p[1], p[2], p[3], p[4], p[5], !"khong".equals(p[6])));
        }
        return out;
    }

    @Test
    void doctorSearchesPicksExactStrengthAndFormPrescribesAndReadsBack() throws Exception {
        List<Case> cases = cases();
        check("C0 tệp ca có ≥1 ca dạng muối", cases.stream().anyMatch(Case::muoi) && !cases.isEmpty(), cases.size() + " ca");
        String tag = "TH" + HexFormat.of().formatHex(new SecureRandom().generateSeed(3));
        MedicalWorkflowItFixture.Ids ids = fixture.create(tag);
        Map<String, Integer> cleaned = null;
        try {
            Integer recordId = fixture.record(ids, 0, ids.doctorA(), MedicalRecord.RecordStatus.DANG_KHAM, null, "R1", "IT thuoc");
            int doctorUser = ids.userOf(ids.doctorA());
            int otherDoctorUser = ids.userOf(ids.doctorB());

            // 1. tìm thuốc và chọn đúng quy cách
            Map<String, Integer> chosen = new LinkedHashMap<>();
            for (Case c : cases) {
                Resp r = call("GET", "/api/medicines?keyword=" + URLEncoder.encode(c.keyword(), StandardCharsets.UTF_8)
                        + "&page=1&limit=200", doctorUser, null);
                JsonNode content = r.data().path("content");
                List<JsonNode> hits = new ArrayList<>();
                List<String> sameName = new ArrayList<>();
                content.forEach(m -> {
                    if (same(m, c)) {
                        hits.add(m);
                    }
                    if (m.path("name").asText().equalsIgnoreCase(c.ten())) {
                        sameName.add(m.path("concentration").asText() + "/" + m.path("dosageForm").asText());
                    }
                });
                check("S1 tìm '" + c.keyword() + "' (" + c.ma() + ")", r.status() == 200 && content.isArray() && content.size() > 0,
                        "HTTP " + r.status() + ", " + content.size() + " kết quả / tổng " + r.data().path("totalElements").asText("?"));
                check("S2 chọn đúng " + c.ma() + " trong kết quả", hits.size() == 1,
                        "khớp đủ 4 trường: " + hits.size() + "; cùng tên có " + sameName.size() + " quy cách " + sameName);
                if (hits.size() == 1) {
                    chosen.put(c.ma(), hits.get(0).path("id").asInt());
                }
            }

            // 2. tạo đơn và thêm chi tiết
            Resp pres = call("POST", "/api/prescriptions", doctorUser, Map.of("medicalRecordId", recordId, "generalInstructions", "IT THUOC-GD1"));
            int presId = pres.data().path("id").asInt();
            check("P1 bác sĩ phụ trách tạo đơn", pres.status() == 200 && presId > 0, "HTTP " + pres.status());
            Map<String, Integer> detailOf = new LinkedHashMap<>();
            int qty = 1;
            for (Case c : cases) {
                Integer medId = chosen.get(c.ma());
                if (medId == null) {
                    continue;
                }
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("prescriptionId", presId);
                body.put("medicineId", medId);
                body.put("quantity", qty);
                body.put("usageInstructions", "Ngày " + qty + " lần (IT)");
                Resp d = call("POST", "/api/prescriptions/details", doctorUser, body);
                check("P2 thêm " + c.ma() + " vào đơn", d.status() == 200 && same(d.data().path("medicineResponse"), c)
                                && d.data().path("quantity").asInt() == qty,
                        "HTTP " + d.status() + ", phản hồi: " + show(d.data().path("medicineResponse")));
                detailOf.put(c.ma(), d.data().path("id").asInt());
                qty++;
            }

            // 3. bác sĩ không phụ trách bị chặn, không ghi thêm dòng
            Integer firstMed = chosen.values().stream().findFirst().orElse(null);
            long before = jdbc.queryForObject("SELECT COUNT(*) FROM chi_tiet_don_thuoc WHERE id_don_thuoc = ?", Long.class, presId);
            Resp denied = call("POST", "/api/prescriptions/details", otherDoctorUser,
                    Map.of("prescriptionId", presId, "medicineId", firstMed == null ? 0 : firstMed, "quantity", 9));
            long after = jdbc.queryForObject("SELECT COUNT(*) FROM chi_tiet_don_thuoc WHERE id_don_thuoc = ?", Long.class, presId);
            check("P3 bác sĩ không phụ trách bị chặn", denied.status() == 403 && before == after,
                    "HTTP " + denied.status() + " " + denied.data().asText("") + ", số dòng đơn " + before + " → " + after);

            // 4. đọc lại qua API và đối chiếu DB
            Resp read = call("GET", "/api/prescriptions/medical-record/" + recordId, doctorUser, null);
            JsonNode details = read.data().path("detailResponses");
            check("R1 đọc lại đơn", read.status() == 200 && read.data().path("id").asInt() == presId
                    && details.size() == detailOf.size(), "HTTP " + read.status() + ", " + details.size() + " dòng");
            for (Case c : cases) {
                Integer detailId = detailOf.get(c.ma());
                if (detailId == null) {
                    continue;
                }
                JsonNode found = null;
                for (JsonNode d : details) {
                    if (d.path("id").asInt() == detailId) {
                        found = d;
                    }
                }
                check("R2 API đọc lại đúng quy cách " + c.ma(), found != null && same(found.path("medicineResponse"), c)
                        && found.path("medicineResponse").path("id").asInt() == chosen.get(c.ma()),
                        found == null ? "không thấy dòng" : show(found.path("medicineResponse")));
                Map<String, Object> db = jdbc.queryForMap("SELECT ct.id_thuoc, t.ten_thuoc, t.ham_luong, t.dang_bao_che, t.don_vi_tinh"
                        + " FROM chi_tiet_don_thuoc ct JOIN thuoc t ON t.id_thuoc = ct.id_thuoc WHERE ct.id_chi_tiet = ?", detailId);
                check("R3 DB lưu đúng id và quy cách " + c.ma(), chosen.get(c.ma()).equals(((Number) db.get("id_thuoc")).intValue())
                                && c.ten().equals(db.get("ten_thuoc")) && c.hamLuong().equals(db.get("ham_luong"))
                                && c.dang().equals(db.get("dang_bao_che")) && c.donVi().equals(db.get("don_vi_tinh")),
                        db.get("ten_thuoc") + " | " + db.get("ham_luong") + " | " + db.get("dang_bao_che") + " | " + db.get("don_vi_tinh"));
            }
        } finally {
            cleaned = fixture.cleanup(ids);
            long remaining = fixture.remaining(ids);
            check("Z dọn dữ liệu phụ của lượt (giữ nguyên bản nạp thuốc)", remaining == 0
                    && Integer.valueOf(1).equals(cleaned.get("thuoc")), "còn " + remaining + ", đã xóa " + cleaned);
            String out = System.getProperty("pk.thuoc.report");
            if (out != null) {
                report.add("TONG " + (checks - failures.size()) + "/" + checks + " PASS");
                Files.write(Path.of(out), report, StandardCharsets.UTF_8);
            }
        }
        assertEquals(List.of(), failures);
    }
}
