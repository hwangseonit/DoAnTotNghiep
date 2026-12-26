package com.dcm.demo.service.booking;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.controller.AppointmentController;
import com.dcm.demo.controller.AppointmentReceptionController;
import com.dcm.demo.controller.InvoiceController;
import com.dcm.demo.controller.LabOrderController;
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
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Nghiệm thu HTTP thật (cổng loopback, Tomcat nhúng, SecurityConfig + JWT ký thật, Jackson tự cấu hình như ứng dụng) cho đủ 6 gói
 * trên pk_booking_it. Mỗi gói đi hết: danh mục → suất → đặt (bệnh nhân) → danh sách → tiếp nhận (lễ tân, thu tiền mặt) →
 * xét nghiệm (nhận chỉ định) → bước khám → hoàn tất phiếu (bác sĩ). Thêm hủy/đặt lại, điều chỉnh nguồn lực, quyền cơ bản.
 * <p>
 * Giới hạn: workflow xét nghiệm dùng LabProcessingService mock nên hoàn thành chỉ định được đặt bằng JDBC; Redis/mail/PayOS/
 * WebSocket là mock; không chạy JAR đóng gói và không có Redis thật. Báo cáo hình dạng phản hồi (tên khóa + kiểu JSON, không giá
 * trị) ghi ra {@code pk.gate.report} nếu có.
 */
@SpringBootTest(classes = PackageHttpGateIT.HttpConfig.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.config.name=pk-http-gate-none", "spring.main.banner-mode=off",
                "spring.jackson.default-property-inclusion=always"})
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageHttpGateIT {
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
            LabOrderController.class, MedicalController.class, InvoiceController.class})
    static class HttpConfig {
        @Bean
        com.dcm.demo.service.account.OwnerPhoneService ownerPhones() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.account.OwnerPhoneService.class);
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
    private final List<String> failures = new ArrayList<>();
    private final List<Map<String, Object>> log = new ArrayList<>();
    private int checks;
    private final Map<String, String> samples = new LinkedHashMap<>();
    private SixPackageItFixture.World w;

    record Resp(int status, JsonNode json, String raw) {
        JsonNode data() {
            return json.path("data");
        }

        String code() {
            return data().isTextual() ? data().asText() : null;
        }
    }

    // ------------------------------------------------------------------------------------------------ hạ tầng

    private String token(int id, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(String.valueOf(id)).claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        return jwt.serialize();
    }

    private Resp call(String label, String method, String path, Integer user, String role, Object body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .header("Accept", "application/json");
            if (user != null) {
                b.header("Authorization", "Bearer " + token(user, role));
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
            Resp resp = new Resp(r.statusCode(), node, r.body());
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("label", label);
            entry.put("method", method);
            entry.put("path", path.replaceAll("\\d+", "{n}"));
            entry.put("role", role);
            entry.put("status", r.statusCode());
            entry.put("envelopeKeys", keys(node));
            entry.put("dataShape", shape(node.path("data")));
            log.add(entry);
            return resp;
        } catch (Exception e) {
            failures.add(label + ": ngoại lệ HTTP " + e);
            return new Resp(-1, json.createObjectNode(), "");
        }
    }

    private static List<String> keys(JsonNode n) {
        List<String> k = new ArrayList<>();
        n.fieldNames().forEachRemaining(k::add);
        return k;
    }

    /** Hình dạng: kiểu JSON; mảng → độ dài + hình phần tử đầu; đối tượng → khóa:kiểu (lồng sâu 2 cấp); chuỗi lỗi → giá trị mã. */
    private Object shape(JsonNode n) {
        return shape(n, 0);
    }

    private Object shape(JsonNode n, int depth) {
        if (n.isMissingNode()) {
            return "MISSING";
        }
        if (n.isArray()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("array", n.size());
            if (n.size() > 0) {
                m.put("element", shape(n.get(0), depth));
            }
            return m;
        }
        if (n.isObject()) {
            Map<String, Object> m = new LinkedHashMap<>();
            n.fields().forEachRemaining(e -> m.put(e.getKey(), depth >= 2 ? e.getValue().getNodeType().name() : shape(e.getValue(), depth + 1)));
            return m;
        }
        if (n.isTextual() && n.asText().matches("[A-Z]+_\\d{3}(_[A-Z_]+)?")) {
            return "CODE:" + n.asText();
        }
        return n.getNodeType().name();
    }

    private void check(String label, boolean ok, String detail) {
        checks++;
        if (!ok) {
            failures.add(label + ": " + detail);
        }
    }

    private Resp expect(Resp r, int status, String code, String label) {
        boolean ok = r.status() == status && (code == null || code.equals(r.code()));
        check(label, ok, "mong " + status + (code == null ? "" : " " + code) + ", nhận " + r.status()
                + (r.code() != null ? " " + r.code() : ""));
        return r;
    }

    private void section(String name, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            failures.add(name + ": ngoại lệ " + t);
        }
    }

    private static boolean sameMoney(JsonNode node, BigDecimal expected) {
        return node.isNumber() && node.decimalValue().compareTo(expected) == 0;
    }

    private JsonNode find(JsonNode array, String field, int value) {
        for (JsonNode e : array) {
            if (e.path(field).asInt(-1) == value) {
                return e;
            }
        }
        return null;
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private LocalTime nextBucket() {
        LocalDateTime earliest = LocalDateTime.now(clock).plusMinutes(40);
        int minutes = earliest.getHour() * 60 + earliest.getMinute();
        int bucket = ((minutes + 29) / 30) * 30;
        assumeTrue(earliest.toLocalDate().equals(today()) && bucket <= 22 * 60 + 30,
                "không còn khung hôm nay đủ cho ca tiếp nhận (chạy lại trước 22:00 giờ VN)");
        return LocalTime.of(bucket / 60, bucket % 60);
    }

    // ------------------------------------------------------------------------------------------------ kịch bản

    @Test
    void sixPackagesEndToEndOverRealHttp() throws Exception {
        LocalTime time = nextBucket();
        w = fixture.create(UUID.randomUUID().toString().substring(0, 6));
        try {
            fixture.allocateAllDay(w, today());
            fixture.allocateAllDay(w, today().plusDays(1));
            run(time);
        } finally {
            writeReport();
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
        assertTrue(failures.isEmpty(), "Sai lệch (" + failures.size() + "/" + checks + "): " + String.join(" | ", failures));
    }

    private void run(LocalTime time) {
        int admin = w.adminId;
        int staff = w.staffId;
        int bn = w.patientUser;
        List<SixPackageItFixture.Pkg> pkgs = w.packages;
        Map<Integer, Integer> slotOf = new LinkedHashMap<>();
        Map<Integer, Integer> slotToday = new LinkedHashMap<>();
        Map<Integer, Integer> apptToday = new LinkedHashMap<>();
        LocalDate tomorrow = today().plusDays(1);
        LocalTime tomorrowTime = LocalTime.of(8, 0);
        Map<Integer, Integer> appointmentOf = new LinkedHashMap<>();

        section("quyền/xác thực", () -> {
            Resp none = call("admin-resources-khong-token", "GET", "/api/admin/resources", null, null, null);
            check("khong-token", none.status() == 401 || none.status() == 403, "nhận " + none.status());
            Resp bad = call("admin-resources-token-sai", "GET", "/api/admin/resources", 0, "ADMIN", null);
            check("token-hop-le-nhung-id-khong-ton-tai-khong-500", bad.status() < 500, "nhận " + bad.status());
        });

        section("quản trị: mở suất", () -> {
            for (var p : pkgs) {
                Resp r = expect(call("admin-tao-suat-" + p.key(), "POST", "/api/admin/package-slots", admin, "ADMIN",
                        Map.of("packageId", p.id(), "date", today().toString(), "time", time.toString(), "capacity", 3, "state", "OPEN")),
                        200, null, "tao-suat " + p.key());
                int slot = r.data().path("slotId").asInt(0);
                check("slotId " + p.key(), slot > 0, "thiếu data.slotId: " + r.data());
                slotToday.put(p.id(), slot);
                Resp rt = expect(call("admin-tao-suat-ngay-mai-" + p.key(), "POST", "/api/admin/package-slots", admin, "ADMIN",
                        Map.of("packageId", p.id(), "date", tomorrow.toString(), "time", tomorrowTime.toString(), "capacity", 3, "state", "OPEN")),
                        200, null, "tao-suat-ngay-mai " + p.key());
                slotOf.put(p.id(), rt.data().path("slotId").asInt(0));
                Resp list = expect(call("admin-ds-suat-" + p.key(), "GET", "/api/admin/package-slots?packageId=" + p.id() + "&date=" + today(),
                        admin, "ADMIN", null), 200, null, "ds-suat-admin " + p.key());
                check("ds-suat-admin-mang " + p.key(), list.data().isArray() && list.data().size() == 1, "data " + list.data());
            }
            expect(call("admin-ds-suat-thieu-ngay", "GET", "/api/admin/package-slots?packageId=" + pkgs.get(0).id(), admin, "ADMIN", null),
                    400, "ADM_400_REQUEST", "ds-suat-thieu-ngay");
            Resp res = expect(call("admin-nguon-luc", "GET", "/api/admin/resources", admin, "ADMIN", null), 200, null, "ds-nguon-luc");
            check("ds-nguon-luc-mang", res.data().isArray() && res.data().size() >= 14, "kích thước " + res.data().size());
        });

        section("danh mục 6 gói", () -> {
            Resp r = expect(call("ds-goi", "GET", "/api/packages", bn, "BENH_NHAN", null), 200, null, "GET /api/packages");
            check("ds-goi-mang", r.data().isArray(), "data không là mảng");
            for (var p : pkgs) {
                JsonNode n = find(r.data(), "id", p.id());
                check("goi-co-trong-ds " + p.key(), n != null, "không thấy gói " + p.id());
                if (n == null) {
                    continue;
                }
                check("gia " + p.key(), sameMoney(n.path("price"), p.price()), "price " + n.path("price"));
                check("salesOpen " + p.key(), n.path("salesOpen").asBoolean(false), "salesOpen " + n.path("salesOpen"));
                check("versionId " + p.key(), n.path("versionId").asInt(-1) == p.versionId(), "versionId " + n.path("versionId"));
                check("version-so " + p.key(), n.path("version").isInt(), "version " + n.path("version"));
                JsonNode steps = n.path("steps");
                check("so-buoc " + p.key(), steps.size() == p.spec().steps().size(), "steps " + steps.size());
                for (int i = 0; i < Math.min(steps.size(), p.spec().steps().size()); i++) {
                    var spec = p.spec().steps().get(i);
                    check("buoc " + p.key() + "#" + spec.order(), steps.get(i).path("order").asInt(-1) == spec.order()
                            && spec.type().equals(steps.get(i).path("type").asText())
                            && steps.get(i).path("prerequisiteStepIds").size() == spec.prerequisites().size(),
                            "bước " + steps.get(i));
                }
            }
        });

        section("suất + đặt lịch bệnh nhân", () -> {
            for (int i = 0; i < pkgs.size(); i++) {
                var p = pkgs.get(i);
                Resp slots = expect(call("ds-suat-" + p.key(), "GET", "/api/appointments/package-slots?packageId=" + p.id() + "&date=" + tomorrow,
                        bn, "BENH_NHAN", null), 200, null, "GET package-slots " + p.key());
                JsonNode s = find(slots.data(), "slotId", slotOf.getOrDefault(p.id(), -1));
                check("suat-con-cho " + p.key(), s != null && s.path("remaining").asInt(-1) == 3 && "OPEN".equals(s.path("state").asText()),
                        "suất " + s);
                Resp book = expect(call("dat-" + p.key(), "POST", "/api/appointments", bn, "BENH_NHAN",
                        Map.of("patientId", w.patients.get(i), "healthPlanId", p.id(), "date", tomorrow.toString(), "time", tomorrowTime.toString(),
                                "symptoms", "IT 6 goi")), 200, null, "dat " + p.key());
                JsonNode d = book.data();
                appointmentOf.put(p.id(), d.path("id").asInt(0));
                check("dat-id " + p.key(), d.path("id").asInt(0) > 0, "data " + d);
                check("dat-slotId " + p.key(), d.path("slotId").asInt(-1) == slotOf.getOrDefault(p.id(), -2), "slotId " + d.path("slotId"));
                check("dat-packageVersionId " + p.key(), d.path("packageVersionId").asInt(-1) == p.versionId(), "ver " + d.path("packageVersionId"));
                check("dat-lockedPrice " + p.key(), sameMoney(d.path("lockedPrice"), p.price()), "lockedPrice " + d.path("lockedPrice"));
                check("dat-long-nhau " + p.key(), d.has("patientResponse") && d.has("healthPlanResponse"), "khóa " + keys(d));
                Resp after = call("ds-suat-sau-dat-" + p.key(), "GET", "/api/appointments/package-slots?packageId=" + p.id() + "&date=" + tomorrow,
                        bn, "BENH_NHAN", null);
                JsonNode s2 = find(after.data(), "slotId", slotOf.getOrDefault(p.id(), -1));
                // nhóm bác sĩ có 2 người: gói thứ hai cùng nhóm làm nhóm hết chỗ ở khung khám nên suất báo FULL (đúng theo nguồn lực)
                String group = p.spec().steps().get(p.spec().steps().size() - 1).groupKey();
                boolean saturated = false;
                for (int j = 0; j < i; j++) {
                    var q = pkgs.get(j).spec().steps();
                    saturated |= group.equals(q.get(q.size() - 1).groupKey());
                }
                check("suat-sau-dat " + p.key(), s2 != null && (saturated
                        ? s2.path("remaining").asInt(-1) == 0 && "FULL".equals(s2.path("state").asText())
                                && "APPT_409_PACKAGE_RESOURCE_FULL".equals(s2.path("reasonCode").asText())
                        : s2.path("remaining").asInt(-1) == 2 && "OPEN".equals(s2.path("state").asText())), "suất " + s2);
            }
        });

        section("danh sách lịch gói", () -> {
            Resp r = expect(call("ds-lich-goi-bn", "GET", "/api/appointments/packages", bn, "BENH_NHAN", null), 200, null, "ds-lich-goi BN");
            check("ds-lich-goi-bn-mang-phang", r.data().isArray() && r.data().size() == 6, "data " + shape(r.data()));
            for (var e : appointmentOf.entrySet()) {
                JsonNode n = find(r.data(), "id", e.getValue());
                check("ds-lich-goi-co " + e.getKey(), n != null && "DA_XAC_NHAN".equals(n.path("status").asText())
                        && n.has("recordId") && n.has("cancelReason") && n.path("date").isTextual() && n.path("time").isTextual(),
                        "mục " + n);
            }
            Resp lt = expect(call("ds-lich-goi-lt", "GET", "/api/appointments/packages?status=DA_XAC_NHAN&date=" + tomorrow, staff, "LE_TAN", null),
                    200, null, "ds-lich-goi LT");
            check("ds-lich-goi-lt-ge-6", lt.data().isArray() && lt.data().size() >= 6, "kích thước " + lt.data().size());
            expect(call("ds-lich-goi-bs", "GET", "/api/appointments/packages", w.groupDoctorUsers.get("HUY").get(0), "BAC_SI", null),
                    403, null, "ds-lich-goi BS bị chặn");
            Resp stranger = call("ds-lich-goi-nguoi-la", "GET", "/api/appointments/packages", w.strangerUser, "BENH_NHAN", null);
            check("ds-lich-goi-nguoi-la-rong", stranger.status() == 200 && stranger.data().isArray() && stranger.data().isEmpty(),
                    "nhận " + stranger.status() + " " + stranger.data());
        });

        section("hủy rồi đặt lại (GOI6)", () -> {
            var p = pkgs.get(5);
            int appt = appointmentOf.get(p.id());
            expect(call("huy-lt-thieu-ly-do", "POST", "/api/appointments/" + appt + "/cancel", staff, "LE_TAN", Map.of()),
                    400, "APPT_400_CANCEL_REASON", "huy LT thiếu lý do");
            expect(call("huy-bn-la", "POST", "/api/appointments/" + appt + "/cancel", w.strangerUser, "BENH_NHAN", Map.of("reason", "x")),
                    403, "APPT_403", "huy bệnh nhân ngoài quyền");
            Resp ok = expect(call("huy-bn", "POST", "/api/appointments/" + appt + "/cancel", bn, "BENH_NHAN", Map.of("reason", "IT huy")),
                    200, null, "huy BN");
            check("huy-outcome", "CANCELLED".equals(ok.data().path("outcome").asText()), "data " + ok.data());
            check("huy-het-giu-cho", fixture.holdsOf(List.of(appt)) == 0, "còn giữ chỗ");
            Resp again = call("huy-lan-2", "POST", "/api/appointments/" + appt + "/cancel", bn, "BENH_NHAN", Map.of("reason", "IT huy"));
            check("huy-lan-2-409-hoac-EXISTING", again.status() == 409 || (again.status() == 200
                    && "EXISTING".equals(again.data().path("outcome").asText())), "nhận " + again.status() + " " + again.data());
            Resp list = call("ds-lich-goi-sau-huy", "GET", "/api/appointments/packages?status=HUY", staff, "LE_TAN", null);
            JsonNode n = find(list.data(), "id", appt);
            check("ds-co-lich-huy-kem-ly-do", n != null && "HUY".equals(n.path("status").asText()) && n.path("cancelReason").asText("").contains("IT huy"),
                    "mục " + n);
            Resp slots = call("ds-suat-sau-huy", "GET", "/api/appointments/package-slots?packageId=" + p.id() + "&date=" + tomorrow, bn, "BENH_NHAN", null);
            check("suat-tra-lai-3", find(slots.data(), "slotId", slotOf.get(p.id())).path("remaining").asInt(-1) == 3, "suất " + slots.data());
            Resp rebook = expect(call("dat-lai-GOI6", "POST", "/api/appointments", bn, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(5), "healthPlanId", p.id(), "date", tomorrow.toString(), "time", tomorrowTime.toString(),
                            "symptoms", "IT dat lai")), 200, null, "đặt lại GOI6");
            appointmentOf.put(p.id(), rebook.data().path("id").asInt(0));
        });

        section("điều chỉnh nguồn lực (admin)", () -> {
            var p = pkgs.get(0);
            Resp book = expect(call("dat-dieu-chinh", "POST", "/api/appointments", staff, "LE_TAN",
                    Map.of("patientId", w.patients.get(6), "healthPlanId", p.id(), "date", today().toString(), "time", time.toString(),
                            "symptoms", "IT dieu chinh")), 200, null, "đặt cho điều chỉnh");
            int appt = book.data().path("id").asInt(0);
            long holds = fixture.holdsOf(List.of(appt));
            int cbcStep = p.stepIds().get(2);
            Resp adj = expect(call("dieu-chinh", "POST", "/api/admin/appointments/" + appt + "/resource-adjustment", admin, "ADMIN",
                    Map.of("stepId", cbcStep, "newResourceId", w.roomResources.get("R204B"), "reason", "IT dieu chinh")), 200, null, "điều chỉnh");
            check("dieu-chinh-tra-AppointmentDto", adj.data().path("id").asInt(-1) == appt, "data " + shape(adj.data()));
            check("dieu-chinh-giu-nguyen-so-giu", fixture.holdsOf(List.of(appt)) == holds, "số giữ đổi");
            expect(call("dieu-chinh-lt", "POST", "/api/admin/appointments/" + appt + "/resource-adjustment", staff, "LE_TAN",
                    Map.of("stepId", cbcStep, "newResourceId", w.roomResources.get("R204A"), "reason", "x")), 403, null, "điều chỉnh LT bị chặn");
            expect(call("huy-admin", "POST", "/api/appointments/" + appt + "/cancel", admin, "ADMIN", Map.of("reason", "IT don")),
                    200, null, "hủy lịch điều chỉnh");
        });

        section("đặt hôm nay: bệnh nhân bị chặn, quầy đặt được", () -> {
            expect(call("dat-bn-hom-nay", "POST", "/api/appointments", bn, "BENH_NHAN",
                    Map.of("patientId", w.patients.get(0), "healthPlanId", pkgs.get(0).id(), "date", today().toString(), "time", time.toString(),
                            "symptoms", "IT")), 400, "APPT_400_DATE", "bệnh nhân đặt trong ngày bị chặn");
            for (int i = 0; i < pkgs.size(); i++) {
                var p = pkgs.get(i);
                Resp book = expect(call("dat-quay-" + p.key(), "POST", "/api/appointments", staff, "LE_TAN",
                        Map.of("patientId", w.patients.get(i), "healthPlanId", p.id(), "date", today().toString(), "time", time.toString(),
                                "symptoms", "IT quay")), 200, null, "đặt tại quầy hôm nay " + p.key());
                apptToday.put(p.id(), book.data().path("id").asInt(0));
                check("dat-quay-slotId " + p.key(), book.data().path("slotId").asInt(-1) == slotToday.getOrDefault(p.id(), -2),
                        "slotId " + book.data().path("slotId"));
            }
        });

        for (int i = 0; i < pkgs.size(); i++) {
            int index = i;
            section("tiếp nhận + bước + hoàn tất " + pkgs.get(i).key(), () -> flow(pkgs.get(index), apptToday.getOrDefault(pkgs.get(index).id(), 0)));
        }

        section("tổng hợp", () -> {
            Resp recs = expect(call("ds-phieu-goi", "GET", "/api/package-records?date=" + today(), staff, "LE_TAN", null), 200, null, "ds-phieu-goi");
            check("ds-phieu-goi-ge-6", recs.data().isArray() && recs.data().size() >= 6, "kích thước " + recs.data().size());
            expect(call("ds-phieu-goi-bn", "GET", "/api/package-records", bn, "BENH_NHAN", null), 403, null, "ds-phieu-goi BN bị chặn");
            Resp todayList = expect(call("ds-lich-goi-hom-nay-sau-tiep-nhan", "GET", "/api/appointments/packages?date=" + today(), staff, "LE_TAN", null),
                    200, null, "ds-lich-goi sau tiếp nhận");
            for (var p : pkgs) {
                JsonNode n = find(todayList.data(), "id", apptToday.getOrDefault(p.id(), -1));
                check("ds-lich-goi-co-recordId " + p.key(), n != null && "HOAN_THANH".equals(n.path("status").asText())
                        && n.path("recordId").asInt(0) > 0, "mục " + n);
                if (n != null && p == pkgs.get(0)) {
                    samples.put("appointment.date", n.path("date").asText());
                    samples.put("appointment.time", n.path("time").asText());
                }
            }
            check("khong-vuot-suc-chua", fixture.overbookedCells(w) == 0, "có ô vượt sức chứa");
        });
    }

    private void flow(SixPackageItFixture.Pkg p, int appointment) {
        int staff = w.staffId;
        int bn = w.patientUser;
        String key = p.key();
        var specSteps = p.spec().steps();
        Resp rec = expect(call("tiep-nhan-" + key, "POST", "/api/appointments/" + appointment + "/reception", staff, "LE_TAN",
                Map.of("paymentCollected", true)), 200, null, "tiếp nhận " + key);
        JsonNode d = rec.data();
        check("tn-CREATED " + key, "CREATED".equals(d.path("outcome").asText()), "outcome " + d.path("outcome"));
        int recordId = d.path("recordId").asInt(0);
        check("tn-recordId " + key, recordId > 0 && d.path("recordCode").isTextual(), "recordId " + d.path("recordId"));
        check("tn-hoa-don " + key, sameMoney(d.path("invoice").path("total"), p.price()) && sameMoney(d.path("invoice").path("paid"), p.price())
                && sameMoney(d.path("invoice").path("due"), BigDecimal.ZERO), "invoice " + shape(d.path("invoice")));
        check("tn-so-buoc " + key, d.path("steps").size() == specSteps.size(), "steps " + d.path("steps").size());
        check("tn-buoc1-xong " + key, "HOAN_THANH".equals(d.path("steps").path(0).path("state").asText()), "bước 1 " + d.path("steps").path(0));
        check("tn-khong-phat-sinh " + key, d.path("extras").isArray() && d.path("extras").isEmpty(), "extras " + d.path("extras"));
        Resp dup = expect(call("tiep-nhan-lan-2-" + key, "POST", "/api/appointments/" + appointment + "/reception", staff, "LE_TAN",
                Map.of("paymentCollected", true)), 200, null, "tiếp nhận lặp " + key);
        check("tn-EXISTING " + key, "EXISTING".equals(dup.data().path("outcome").asText()) && dup.data().path("recordId").asInt(-1) == recordId,
                "data " + dup.data().path("outcome"));
        Resp state = expect(call("trang-thai-tiep-nhan-" + key, "GET", "/api/appointments/" + appointment + "/reception", staff, "LE_TAN", null),
                200, null, "GET reception " + key);
        check("tn-RECEIVED " + key, "RECEIVED".equals(state.data().path("state").asText()), "state " + state.data().path("state"));
        expect(call("huy-sau-tiep-nhan-" + key, "POST", "/api/appointments/" + appointment + "/cancel", staff, "LE_TAN", Map.of("reason", "IT")),
                409, "APPT_409_CANCEL_AFTER_RECEPTION", "hủy sau tiếp nhận " + key);

        Resp own = expect(call("buoc-bn-" + key, "GET", "/api/medical-record/" + recordId + "/steps", bn, "BENH_NHAN", null), 200, null,
                "GET steps BN " + key);
        check("buoc-bn-recordId " + key, own.data().path("recordId").asInt(-1) == recordId, "data " + own.data().path("recordId"));
        expect(call("buoc-bn-la-" + key, "GET", "/api/medical-record/" + recordId + "/steps", w.strangerUser, "BENH_NHAN", null),
                403, "STEP_403_FORBIDDEN", "GET steps bệnh nhân lạ " + key);

        int khamIndex = specSteps.size() - 1;
        String group = specSteps.get(khamIndex).groupKey();
        int doctorUser = w.groupDoctorUsers.get(group).get(0);
        int labUser = w.labDoctorUsers.get(0);

        JsonNode steps = steps(recordId, staff, "LE_TAN");
        JsonNode kham = steps.get(khamIndex);
        // vượt bước: bắt đầu khám khi xét nghiệm chưa xong
        expect(call("khoi-dong-kham-som-" + key, "POST", stepPath(recordId, kham, "start"), doctorUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", kham.path("version").asInt())), 409, "STEP_409_ORDER", "vượt bước KHAM " + key);

        for (int s = 1; s < khamIndex; s++) {
            JsonNode lab = steps(recordId, staff, "LE_TAN").get(s);
            int labOrder = lab.path("labOrderId").asInt(0);
            check("lab-co-chi-dinh " + key + "#" + (s + 1), labOrder > 0, "labOrderId " + lab.path("labOrderId"));
            expect(call("nhan-chi-dinh-" + key + "-" + (s + 1), "POST", "/api/lab-orders/" + labOrder + "/accept", labUser, "BAC_SI", null),
                    200, null, "nhận chỉ định " + key + "#" + (s + 1));
        }
        JsonNode running = steps(recordId, staff, "LE_TAN");
        for (int s = 1; s < khamIndex; s++) {
            check("lab-dang-thuc-hien " + key + "#" + (s + 1), "DANG_THUC_HIEN".equals(running.get(s).path("state").asText()),
                    "state " + running.get(s).path("state"));
            fixture.finishLab(running.get(s).path("labOrderId").asInt());
        }
        for (int s = 1; s < khamIndex; s++) {
            JsonNode lab = steps(recordId, staff, "LE_TAN").get(s);
            Resp done = expect(call("hoan-thanh-buoc-lab-" + key + "-" + (s + 1), "POST", stepPath(recordId, lab, "complete"), labUser, "BAC_SI",
                    Map.of("note", "IT", "expectedVersion", lab.path("version").asInt())), 200, null, "hoàn thành bước xét nghiệm " + key + "#" + (s + 1));
            check("buoc-lab-HOAN_THANH " + key + "#" + (s + 1), "HOAN_THANH".equals(done.data().path("state").asText())
                    && done.data().path("performedBy").isTextual() && done.data().path("performedById").asInt(-1) == labUser,
                    "StepView " + shape(done.data()));
        }
        kham = steps(recordId, staff, "LE_TAN").get(khamIndex);
        check("kham-san-sang " + key, kham.path("canStart").asBoolean(false) && kham.path("blockedBy").isEmpty(), "bước khám " + kham);
        expect(call("bat-dau-kham-" + key, "POST", stepPath(recordId, kham, "start"), doctorUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", kham.path("version").asInt())), 200, null, "bắt đầu khám " + key);
        Resp mid = expect(call("buoc-khi-dang-kham-" + key, "GET", "/api/medical-record/" + recordId + "/steps", doctorUser, "BAC_SI", null),
                200, null, "GET steps bác sĩ " + key);
        check("phieu-DANG_KHAM " + key, "DANG_KHAM".equals(mid.data().path("recordStatus").asText()), "recordStatus " + mid.data().path("recordStatus"));
        expect(call("hoan-tat-phieu-thieu-buoc-" + key, "POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI", completeBody("")),
                409, "MR_409_STEPS_PENDING", "hoàn tất phiếu khi khám chưa xong " + key);
        kham = steps(recordId, staff, "LE_TAN").get(khamIndex);
        expect(call("hoan-thanh-buoc-kham-" + key, "POST", stepPath(recordId, kham, "complete"), doctorUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", kham.path("version").asInt())), 200, null, "hoàn thành bước khám " + key);
        Resp detail = expect(call("chi-tiet-phieu-" + key, "GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null), 200, null,
                "GET phiếu bác sĩ " + key);
        String version = detail.data().path("contentVersion").asText("");
        check("co-contentVersion " + key, !version.isBlank(), "thiếu contentVersion");
        Resp complete = expect(call("hoan-tat-phieu-" + key, "POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI",
                completeBody(version)), 200, null, "hoàn tất phiếu " + key);
        Resp finalSteps = call("buoc-cuoi-" + key, "GET", "/api/medical-record/" + recordId + "/steps", bn, "BENH_NHAN", null);
        check("phieu-HOAN_THANH " + key, "HOAN_THANH".equals(finalSteps.data().path("recordStatus").asText()), "recordStatus " + finalSteps.data().path("recordStatus"));
        boolean all = true;
        for (JsonNode s : finalSteps.data().path("steps")) {
            all &= "HOAN_THANH".equals(s.path("state").asText());
        }
        check("moi-buoc-HOAN_THANH " + key, all, "bước " + finalSteps.data().path("steps"));
        check("tong-da-thu-dung " + key, fixture.count("SELECT COALESCE(SUM(h.so_tien_thanh_toan), 0) FROM hoa_don_thanh_toan h"
                + " JOIN phieu_kham_benh r ON r.id_phieu_kham = h.id_phieu_kham WHERE r.id_dat_lich = :a",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("a", appointment)) == p.price().longValue(), "tổng thu");
        expect(call("hoan-tat-lan-2-" + key, "POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI", completeBody(version)),
                200, null, "hoàn tất phiếu lặp (cùng nội dung) " + key);
    }

    private Map<String, String> completeBody(String version) {
        return Map.of("symptoms", "IT trieu chung", "clinicalExamination", "IT kham", "diagnosis", "IT chan doan",
                "treatmentPlan", "IT huong xu tri", "note", "", "expectedVersion", version);
    }

    private JsonNode steps(int recordId, int user, String role) {
        return call("lam-moi-buoc", "GET", "/api/medical-record/" + recordId + "/steps", user, role, null).data().path("steps");
    }

    private String stepPath(int recordId, JsonNode step, String action) {
        return "/api/medical-record/" + recordId + "/steps/" + step.path("stepId").asInt() + "/" + action;
    }

    private void writeReport() {
        String path = System.getProperty("pk.gate.report");
        if (path == null || path.isBlank()) {
            return;
        }
        try {
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("checks", checks);
            report.put("failures", failures);
            // mỗi (method, path, status, role) chỉ giữ một hình dạng đại diện
            Map<String, Map<String, Object>> distinct = new LinkedHashMap<>();
            for (Map<String, Object> e : log) {
                if (!"lam-moi-buoc".equals(e.get("label"))) {
                    distinct.putIfAbsent(e.get("method") + " " + e.get("path") + " " + e.get("status") + " " + e.get("role"), e);
                }
            }
            report.put("calls", log.size());
            report.put("formatSamples", samples);
            report.put("shapes", new ArrayList<>(distinct.values()));
            Files.writeString(Path.of(path), json.writerWithDefaultPrettyPrinter().writeValueAsString(report), StandardCharsets.UTF_8);
        } catch (Exception e) {
            failures.add("ghi báo cáo: " + e);
        }
    }
}
