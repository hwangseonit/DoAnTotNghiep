package com.dcm.demo.service.booking;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.controller.AppointmentController;
import com.dcm.demo.controller.AppointmentReceptionController;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Phần còn thiếu của nghiệm thu HTTP 6 gói (D8-PKG), chạy với {@code -Dpk.it.realLab=true} để LabProcessingService là bản THẬT:
 * <ol>
 *   <li>Cấu hình theo bảng đã chốt: 6 mã gói/xét nghiệm thật, 4 khoa (Khám bệnh, Nội, Khám tổng quát, Xét nghiệm), bác sĩ theo khoa.</li>
 *   <li>Xét nghiệm qua nghiệp vụ thật: nhận chỉ chỉ định → chuyển CHO_KET_QUA → nhập kết quả bằng đúng request màn xét nghiệm
 *       (PUT /api/lab-orders/complete) → hoàn thành bước.</li>
 *   <li>Hoàn tất phiếu bằng đúng request màn Khám bệnh: GET chi tiết → POST /complete với {symptoms, clinicalExamination, diagnosis,
 *       treatmentPlan, note (null), expectedVersion}.</li>
 *   <li>Ai nhận phiếu: bác sĩ khác khoa không nhận được; bác sĩ cùng khoa nhưng ngoài nhóm phân bổ nhận được.</li>
 *   <li>Gói không có bước KHAM (bản 2 của gói 3 kết thúc bằng KET_LUAN): ai kết luận được?</li>
 *   <li>Khoản phát sinh: bác sĩ thêm chỉ định qua luồng cũ, hiển thị EXTRA, thu riêng bằng pay-cash.</li>
 * </ol>
 * Quan sát (không phải kỳ vọng) được ghi vào {@code observations} và báo cáo {@code pk.gate.report}. Dữ liệu thử gắn nhãn lượt.
 */
@SpringBootTest(classes = PackageCloseoutHttpIT.HttpConfig.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.config.name=pk-http-gate-none", "spring.main.banner-mode=off",
                "spring.jackson.default-property-inclusion=always"})
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageCloseoutHttpIT {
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
            LabOrderController.class, LabResultController.class, MedicalController.class, InvoiceController.class})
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
    private final Map<String, Object> observations = new LinkedHashMap<>();
    private int checks;
    private int calls;
    private SixPackageItFixture.World w;
    private Integer extraLab;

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

    private Resp call(String method, String path, Integer user, String role, Object body) {
        try {
            calls++;
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Accept", "application/json");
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
            return new Resp(r.statusCode(), node, r.body());
        } catch (Exception e) {
            failures.add(method + " " + path + ": ngoại lệ HTTP " + e);
            return new Resp(-1, json.createObjectNode(), "");
        }
    }

    private void check(String label, boolean ok, String detail) {
        checks++;
        if (!ok) {
            failures.add(label + ": " + detail);
        }
    }

    private Resp expect(Resp r, int status, String code, String label) {
        check(label, r.status() == status && (code == null || code.equals(r.code())), "mong " + status + (code == null ? "" : " " + code)
                + ", nhận " + r.status() + (r.code() != null ? " " + r.code() : ""));
        return r;
    }

    private void observe(String key, Object value) {
        observations.put(key, value);
    }

    private void section(String name, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            failures.add(name + ": ngoại lệ " + t);
        }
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

    private String dbString(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    // ------------------------------------------------------------------------------------------------ kịch bản

    /**
     * Payload THẬT của form A (-Dpk.lab.payload=lab-complete-payload.json): giữ cấu trúc/giá trị, chỉ thay labOrderId và paramId theo id
     * dòng kết quả của ca chạy; kiểm lưu đúng, explanation, bước tự hoàn thành, phiếu hoàn tất. Thêm: định danh ghép khoản phát sinh với
     * dòng hóa đơn (lineId/serviceId), hai dịch vụ cùng giá 80.000 thêm theo hai thứ tự khác nhau ở hai phiếu.
     */
    @Test
    void formPayloadAndExtraIdentifiers() throws Exception {
        String path = System.getProperty("pk.lab.payload");
        assumeTrue(Boolean.getBoolean("pk.it.realLab") && path != null && !path.isBlank() && Files.exists(Path.of(path)),
                "cần -Dpk.it.realLab=true và -Dpk.lab.payload=<lab-complete-payload.json>");
        JsonNode payload = json.readTree(Files.readString(Path.of(path), StandardCharsets.UTF_8));
        LocalTime time = nextBucket();
        w = fixture.create(UUID.randomUUID().toString().substring(0, 6), true, payload.path("paramDetails").size());
        try {
            Integer la = fixture.addExtraLab(w, "EXA", 80000);
            Integer lb = fixture.addExtraLab(w, "EXB", 80000);
            fixture.allocateAllDay(w, today());
            section("payload form + định danh phát sinh", () -> formRun(time, payload, la, lb));
        } finally {
            writeReport();
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
        assertTrue(failures.isEmpty(), "Sai lệch (" + failures.size() + "/" + checks + "): " + String.join(" | ", failures));
    }

    private void formRun(LocalTime time, JsonNode payload, int la, int lb) {
        var p = w.packages.get(5);
        expect(call("POST", "/api/admin/package-slots", w.adminId, "ADMIN", Map.of("packageId", p.id(), "date", today().toString(),
                "time", time.toString(), "capacity", 3, "state", "OPEN")), 200, null, "mở suất");
        observe("payload.cau-truc", keys(payload) + " paramDetails=" + payload.path("paramDetails").size());
        List<List<Integer>> orders = List.of(List.of(la, lb), List.of(lb, la));
        for (int r = 0; r < 2; r++) {
            List<Integer> order = orders.get(r);
            String tag = "R" + (r + 1);
            Resp book = expect(call("POST", "/api/appointments", w.staffId, "LE_TAN", Map.of("patientId", w.patients.get(r), "healthPlanId", p.id(),
                    "date", today().toString(), "time", time.toString(), "symptoms", "IT form " + tag)), 200, null, "đặt " + tag);
            appointmentOf.put(p.id(), book.data().path("id").asInt(0));
            int recordId = receive(p);
            int labUser = w.labDoctorUsers.get(0);
            // bước CBC (gói 6) bằng đúng payload của form
            int cbcOrder = steps(recordId).get(1).path("labOrderId").asInt(0);
            formLab(tag + "-CBC", cbcOrder, labUser, payload, recordId, 1);
            // nhận phiếu + thêm hai dịch vụ cùng giá theo thứ tự của ca
            JsonNode kham = steps(recordId).get(2);
            int doctorUser = groupUser("TUAN", r);
            expect(call("POST", stepPath(recordId, kham, "start"), doctorUser, "BAC_SI",
                    Map.of("note", "IT", "expectedVersion", kham.path("version").asInt())), 200, null, "nhận phiếu " + tag);
            for (int service : order) {
                expect(call("POST", "/api/lab-orders", doctorUser, "BAC_SI", Map.of("recordId", recordId, "healthPlanId", service)), 200, null,
                        "thêm phát sinh " + service + " " + tag);
            }
            Resp view = call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null);
            List<JsonNode> lines = new ArrayList<>();
            for (JsonNode l : view.data().path("invoice").path("lines")) {
                if ("EXTRA".equals(l.path("kind").asText())) {
                    lines.add(l);
                }
            }
            JsonNode extras = view.data().path("extras");
            check("hai-phat-sinh " + tag, lines.size() == 2 && extras.size() == 2, "lines " + lines.size() + " extras " + extras.size());
            if (lines.size() == 2 && extras.size() == 2) {
                check("cung-gia " + tag, lines.get(0).path("fee").decimalValue().compareTo(lines.get(1).path("fee").decimalValue()) == 0
                        && lines.get(0).path("fee").decimalValue().compareTo(new BigDecimal("80000")) == 0, "fee " + lines.get(0).path("fee") + "/" + lines.get(1).path("fee"));
                for (int i = 0; i < 2; i++) {
                    check("extra-co-dinh-danh " + tag + "#" + i, extras.get(i).path("lineId").asInt(-1) > 0 && extras.get(i).path("serviceId").asInt(-1) > 0
                            && extras.get(i).path("lineId").asInt() == lines.get(i).path("lineId").asInt(-2)
                            && extras.get(i).path("serviceId").asInt() == lines.get(i).path("serviceId").asInt(-2), "extra " + extras.get(i) + " line " + lines.get(i));
                    check("thu-tu-theo-lan-them " + tag + "#" + i, extras.get(i).path("serviceId").asInt() == order.get(i), "serviceId " + extras.get(i).path("serviceId"));
                }
                check("lineId-khac-nhau " + tag, lines.get(0).path("lineId").asInt() != lines.get(1).path("lineId").asInt()
                        && lines.get(0).path("serviceId").asInt() != lines.get(1).path("serviceId").asInt(), "trùng định danh");
                int firstLine = lines.get(0).path("lineId").asInt();
                int secondLine = lines.get(1).path("lineId").asInt();
                int secondService = lines.get(1).path("serviceId").asInt();
                observe("dinh-danh." + tag, "extras[].{lineId,serviceId,kind,name,fee,paid} khớp invoice.lines[kind=EXTRA].{lineId,serviceId}; thứ tự = thứ tự thêm " + order);
                // thu dòng thứ hai trước: chỉ đúng dòng đó (theo serviceId) được thu
                Map<String, Object> pay = new LinkedHashMap<>();
                pay.put("medicalRecordId", recordId);
                pay.put("healthPlanIds", List.of(secondService));
                pay.put("totalAmount", 80000);
                expect(call("POST", "/api/invoices/pay-cash", w.staffId, "LE_TAN", pay), 200, null, "thu dòng thứ hai " + tag);
                Resp after = call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null);
                for (JsonNode l : after.data().path("invoice").path("lines")) {
                    if (l.path("lineId").asInt() == secondLine) {
                        check("dong-2-da-thu " + tag, l.path("paid").decimalValue().compareTo(new BigDecimal("80000")) == 0, "line " + l);
                    } else if (l.path("lineId").asInt() == firstLine) {
                        check("dong-1-chua-thu " + tag, l.path("paid").decimalValue().signum() == 0, "line " + l);
                    }
                }
                for (JsonNode e : after.data().path("extras")) {
                    boolean second = e.path("lineId").asInt() == secondLine;
                    check("extra-paid-theo-lineId " + tag + (second ? "#2" : "#1"),
                            second ? e.path("paid").decimalValue().compareTo(new BigDecimal("80000")) == 0 : e.path("paid").decimalValue().signum() == 0, "extra " + e);
                }
                Resp dup = call("POST", "/api/appointments/" + appointmentOf.get(p.id()) + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true));
                check("lineId-on-dinh-sau-tiep-nhan-lap " + tag, "EXISTING".equals(dup.data().path("outcome").asText())
                        && dup.data().path("extras").path(0).path("lineId").asInt() == lines.get(0).path("lineId").asInt()
                        && dup.data().path("extras").path(1).path("lineId").asInt() == secondLine, "extras " + dup.data().path("extras"));
                Map<String, Object> pay1 = new LinkedHashMap<>(pay);
                pay1.put("healthPlanIds", List.of(lines.get(0).path("serviceId").asInt()));
                expect(call("POST", "/api/invoices/pay-cash", w.staffId, "LE_TAN", pay1), 200, null, "thu dòng thứ nhất " + tag);
                Resp paid = call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null);
                check("het-con-phai-thu " + tag, paid.data().path("invoice").path("due").decimalValue().signum() == 0, "invoice " + paid.data().path("invoice"));
            }
            // xét nghiệm phát sinh cũng đi bằng payload của form
            for (int service : order) {
                int labOrder = (int) dbLong("SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? AND id_dich_vu = ?", recordId, service);
                formLab(tag + "-" + service, labOrder, labUser, payload, recordId, -1);
            }
            JsonNode now = steps(recordId).get(2);
            expect(call("POST", stepPath(recordId, now, "complete"), doctorUser, "BAC_SI",
                    Map.of("note", "IT", "expectedVersion", now.path("version").asInt())), 200, null, "hoàn thành bước khám " + tag);
            completeLikeExamScreen("FORM-" + tag, recordId, doctorUser);
        }
    }

    /** Nhập kết quả bằng payload của form: cấu trúc/giá trị giữ nguyên, chỉ thay labOrderId và paramId theo id dòng kết quả của ca. */
    private void formLab(String label, int labOrder, int performerUser, JsonNode payload, int recordId, int stepIndex) {
        expect(call("POST", "/api/lab-orders/" + labOrder + "/accept", performerUser, "BAC_SI", null), 200, null, "nhận chỉ định " + label);
        Resp params = call("GET", "/api/lab-orders/" + labOrder + "/params", performerUser, "BAC_SI", null);
        expect(call("PUT", "/api/lab-orders/status", performerUser, "BAC_SI", Map.of("id", labOrder, "status", "CHO_KET_QUA")), 200, null, "CHO_KET_QUA " + label);
        Resp order = expect(call("GET", "/api/lab-orders/" + labOrder, performerUser, "BAC_SI", null), 200, null, "GET chỉ định " + label);
        JsonNode rows = order.data().path("labResultResponse").path("paramResults");
        int n = payload.path("paramDetails").size();
        check("so-dong-ket-qua " + label, rows.size() == n, "rows " + rows.size() + " payload " + n);
        if (rows.size() != n) {
            return;
        }
        java.util.Set<Integer> rowIds = new java.util.HashSet<>();
        rows.forEach(r -> rowIds.add(r.path("id").asInt()));
        boolean disjoint = true;
        for (JsonNode pr : params.data()) {
            disjoint &= !rowIds.contains(pr.path("id").asInt());
        }
        check("id-chi-so-do-khac-id-dong " + label, disjoint, "trùng id giữa /params và paramResults");
        com.fasterxml.jackson.databind.node.ObjectNode body = payload.deepCopy();
        body.put("labOrderId", labOrder);
        for (int i = 0; i < n; i++) {
            ((com.fasterxml.jackson.databind.node.ObjectNode) body.path("paramDetails").get(i)).put("paramId", rows.get(i).path("id").asInt());
        }
        expect(call("PUT", "/api/lab-orders/complete", performerUser, "BAC_SI", body), 200, null, "PUT complete bằng payload form " + label);
        for (int i = 0; i < n; i++) {
            long id = rows.get(i).path("id").asLong();
            String value = dbString("SELECT gia_tri_thuc_te FROM chi_tiet_ket_qua WHERE id = ?", id);
            String rating = dbString("SELECT danh_gia_nguong FROM chi_tiet_ket_qua WHERE id = ?", id);
            check("gia-tri-luu-dung " + label + "#" + i, payload.path("paramDetails").get(i).path("value").asText().equals(value), "gia_tri " + value);
            check("danh-gia-dung " + label + "#" + i, "TRUNG_BINH".equals(rating), "danh_gia " + rating);
        }
        String rid = "SELECT %s FROM ket_qua_xet_nghiem WHERE id_chi_dinh = ?";
        check("explanation-luu-dung " + label, payload.path("explanation").asText().equals(dbString(rid.formatted("giai_thich"), labOrder)), "giai_thich");
        check("summary-luu-dung " + label, payload.path("summary").asText().equals(dbString(rid.formatted("ket_luan"), labOrder)), "ket_luan");
        check("resultDetails-luu-dung " + label, payload.path("resultDetails").asText().equals(dbString(rid.formatted("ket_qua_chi_tiet"), labOrder)), "ket_qua_chi_tiet");
        String note = dbString(rid.formatted("ghi_chu_ky_thuat"), labOrder);
        check("note-luu-dung " + label, payload.path("note").asText().equals(note == null ? "" : note), "ghi_chu " + note);
        Resp back = call("GET", "/api/lab-orders/" + labOrder, performerUser, "BAC_SI", null);
        check("explanation-doc-lai-qua-api " + label, payload.path("explanation").asText().equals(back.data().path("labResultResponse").path("explanation").asText()),
                "labResultResponse.explanation " + back.data().path("labResultResponse").path("explanation"));
        check("chi-dinh-HOAN_THANH " + label, "HOAN_THANH".equals(dbString("SELECT trang_thai FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", labOrder)), "trạng thái");
        if (stepIndex >= 0) {
            JsonNode step = steps(recordId).get(stepIndex);
            check("buoc-tu-HOAN_THANH " + label, "HOAN_THANH".equals(step.path("state").asText()), "state " + step.path("state"));
        }
    }

    @Test
    void closeoutOverRealHttp() throws Exception {
        assumeTrue(Boolean.getBoolean("pk.it.realLab"), "cần -Dpk.it.realLab=true để dùng LabProcessingService thật");
        LocalTime time = nextBucket();
        w = fixture.create(UUID.randomUUID().toString().substring(0, 6), true);
        try {
            extraLab = fixture.addExtraLab(w);
            fixture.allocateAllDay(w, today());
            run(time);
        } finally {
            writeReport();
            fixture.cleanup(w);
            assertEquals(0, fixture.remaining(w));
        }
        assertTrue(failures.isEmpty(), "Sai lệch (" + failures.size() + "/" + checks + "): " + String.join(" | ", failures));
    }

    private final Map<Integer, Integer> appointmentOf = new LinkedHashMap<>();
    private final Map<Integer, Integer> recordOf = new LinkedHashMap<>();

    private void run(LocalTime time) {
        int admin = w.adminId;
        int staff = w.staffId;
        var pkgs = w.packages;

        section("đối chiếu mã gói + cấu hình", () -> {
            Resp r = expect(call("GET", "/api/packages", w.patientUser, "BENH_NHAN", null), 200, null, "GET /api/packages");
            for (var p : pkgs) {
                String expected = SixPackageItFixture.CONFIG_CODES.get(p.key());
                check("ma-goi-db " + p.key(), expected.equals(dbString("SELECT ma_dich_vu FROM dich_vu_kham WHERE id_dich_vu = ?", p.id())), "mã trong DB khác " + expected);
                boolean listed = false;
                for (JsonNode e : r.data()) {
                    listed |= e.path("id").asInt(-1) == p.id();
                }
                check("goi-co-trong-api " + p.key(), listed, "GET /api/packages không có gói " + expected);
                observe("goi." + p.key() + ".maCauHinh", expected);
                observe("goi." + p.key() + ".buoc", p.spec().steps().stream().map(s -> s.type() + ":" + s.name()).toList());
            }
        });

        section("mở suất + đặt tại quầy hôm nay", () -> {
            for (var p : pkgs) {
                expect(call("POST", "/api/admin/package-slots", admin, "ADMIN", Map.of("packageId", p.id(), "date", today().toString(),
                        "time", time.toString(), "capacity", 3, "state", "OPEN")), 200, null, "tao-suat " + p.key());
            }
            for (int i = 0; i < pkgs.size(); i++) {
                var p = pkgs.get(i);
                Resp book = expect(call("POST", "/api/appointments", staff, "LE_TAN", Map.of("patientId", w.patients.get(i), "healthPlanId", p.id(),
                        "date", today().toString(), "time", time.toString(), "symptoms", "IT trieu chung ban dau")), 200, null, "đặt quầy " + p.key());
                appointmentOf.put(p.id(), book.data().path("id").asInt(0));
            }
        });

        for (var p : pkgs) {
            section("luồng thật " + p.key(), () -> flow(p));
        }
        section("điều chỉnh nguồn lực + nhận phiếu", () -> adjusted(time));
        section("khoản phát sinh", () -> extras(time));
        section("chặn gói không có bước KHAM", this::noKham);
    }

    private static List<String> keys(JsonNode n) {
        List<String> k = new ArrayList<>();
        n.fieldNames().forEachRemaining(k::add);
        return k;
    }

    private int groupUser(String group, int index) {
        return w.groupDoctorUsers.get(group).get(index);
    }

    private int groupDoctor(String group, int index) {
        return w.groupDoctors.get(group).get(index);
    }

    private JsonNode steps(int recordId) {
        return call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null).data().path("steps");
    }

    private String stepPath(int recordId, JsonNode step, String action) {
        return "/api/medical-record/" + recordId + "/steps/" + step.path("stepId").asInt() + "/" + action;
    }

    private int receive(SixPackageItFixture.Pkg p) {
        int appointment = appointmentOf.get(p.id());
        Resp rec = expect(call("POST", "/api/appointments/" + appointment + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)),
                200, null, "tiếp nhận " + p.key());
        int recordId = rec.data().path("recordId").asInt(0);
        check("recordId " + p.key(), recordId > 0, "data " + rec.data());
        recordOf.put(p.id(), recordId);
        return recordId;
    }

    /** Nghiệp vụ xét nghiệm THẬT cho một bước: nhận → CHO_KET_QUA → nhập kết quả bằng request màn xét nghiệm → hoàn thành bước. */
    private void realLab(String key, int recordId, int stepIndex, int performerUser) {
        JsonNode lab = steps(recordId).get(stepIndex);
        int labOrder = lab.path("labOrderId").asInt(0);
        String label = key + "#" + (stepIndex + 1);
        check("lab-co-chi-dinh " + label, labOrder > 0, "labOrderId " + lab.path("labOrderId"));
        expect(call("POST", "/api/lab-orders/" + labOrder + "/accept", performerUser, "BAC_SI", null), 200, null, "nhận chỉ định " + label);
        Resp params = expect(call("GET", "/api/lab-orders/" + labOrder + "/params", performerUser, "BAC_SI", null), 200, null, "GET params " + label);
        check("co-chi-so " + label, params.data().isArray() && params.data().size() == 1, "params " + params.data());
        int paramId = params.data().path(0).path("id").asInt(-1);
        expect(call("PUT", "/api/lab-orders/status", performerUser, "BAC_SI", Map.of("id", labOrder, "status", "CHO_KET_QUA")),
                200, null, "chuyển CHO_KET_QUA " + label);
        long details = dbLong("SELECT COUNT(*) FROM chi_tiet_ket_qua d JOIN ket_qua_xet_nghiem r ON r.id_ket_qua = d.id_ket_qua WHERE r.id_chi_dinh = ?", labOrder);
        check("co-dong-chi-so-sau-CHO_KET_QUA " + label, details == 1, "số dòng " + details);

        // nguồn id dòng kết quả cho form: GET /api/lab-orders/{id} -> labResultResponse.paramResults[].id ; GET /api/lab-results/{labResultId}/details -> [].id
        Resp order = expect(call("GET", "/api/lab-orders/" + labOrder, performerUser, "BAC_SI", null), 200, null, "GET chỉ định " + label);
        JsonNode lr = order.data().path("labResultResponse");
        int resultId = lr.path("id").asInt(-1);
        int rowId = lr.path("paramResults").path(0).path("id").asInt(-1);
        long dbRow = dbLong("SELECT d.id FROM chi_tiet_ket_qua d JOIN ket_qua_xet_nghiem r ON r.id_ket_qua = d.id_ket_qua WHERE r.id_chi_dinh = ?", labOrder);
        check("lab-order-tra-paramResults-id " + label, rowId > 0 && rowId == dbRow, "paramResults[0].id=" + rowId + " DB=" + dbRow);
        Resp details2 = expect(call("GET", "/api/lab-results/" + resultId + "/details", performerUser, "BAC_SI", null), 200, null, "GET chi tiết kết quả " + label);
        check("lab-results-details-id " + label, details2.data().path(0).path("id").asInt(-1) == dbRow, "details[0].id=" + details2.data().path(0).path("id"));
        observe("lab.nguon-id-dong-ket-qua", "GET /api/lab-orders/{id} -> data.labResultResponse.paramResults[].id ; GET /api/lab-results/{labResultResponse.id}/details -> data[].id (khóa: " + keys(details2.data().path(0)) + ")");
        observe("lab.id-chi-so-do-vs-id-dong-ket-qua." + label, "paramId(chỉ số đo)=" + paramId + " ; id dòng kết quả=" + rowId);

        Map<String, Object> screen = new LinkedHashMap<>();
        screen.put("labOrderId", labOrder);
        screen.put("resultDetails", "IT ket qua");
        screen.put("summary", "IT ket luan");
        screen.put("note", "IT ghi chu");
        screen.put("explanation", "IT giai thich");
        // 1) request cũ của form (paramId = id chỉ số đo từ GET /params): chỉ ghi nhận hành vi
        if (key.equals("GOI1") && stepIndex == 1) {
            screen.put("paramDetails", List.of(Map.of("paramId", paramId, "value", "5.0")));
            Resp old = call("PUT", "/api/lab-orders/complete", performerUser, "BAC_SI", screen);
            observe("lab.request-cu-form-paramId=id-chi-so-do", old.status() + "");
            check("request-cu-loi-500-khong-ghi-gi " + label, old.status() == 500
                    && "CHO_KET_QUA".equals(dbString("SELECT trang_thai FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", labOrder)), "nhận " + old.status());
        }
        // 2) request cuối: paramId = id dòng kết quả lấy từ response; khóa giải thích đúng tên backend (explanation)
        screen.put("paramDetails", List.of(Map.of("paramId", rowId, "value", "5.0")));
        expect(call("PUT", "/api/lab-orders/complete", performerUser, "BAC_SI", screen), 200, null, "hoàn thành chỉ định bằng id dòng kết quả " + label);
        String value = dbString("SELECT d.gia_tri_thuc_te FROM chi_tiet_ket_qua d JOIN ket_qua_xet_nghiem r ON r.id_ket_qua = d.id_ket_qua WHERE r.id_chi_dinh = ?", labOrder);
        String rating = dbString("SELECT d.danh_gia_nguong FROM chi_tiet_ket_qua d JOIN ket_qua_xet_nghiem r ON r.id_ket_qua = d.id_ket_qua WHERE r.id_chi_dinh = ?", labOrder);
        check("ket-qua-luu-gia-tri " + label, "5.0".equals(value), "gia_tri_thuc_te " + value);
        String explanation = dbString("SELECT giai_thich FROM ket_qua_xet_nghiem WHERE id_chi_dinh = ?", labOrder);
        String summary = dbString("SELECT ket_luan FROM ket_qua_xet_nghiem WHERE id_chi_dinh = ?", labOrder);
        check("giai-thich-luu-dung " + label, "IT giai thich".equals(explanation), "giai_thich " + explanation);
        check("ket-luan-luu-dung " + label, "IT ket luan".equals(summary), "ket_luan " + summary);
        check("ket-qua-danh-gia " + label, "TRUNG_BINH".equals(rating), "danh_gia_nguong " + rating);
        check("chi-dinh-HOAN_THANH " + label, "HOAN_THANH".equals(dbString("SELECT trang_thai FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", labOrder)), "trạng thái chỉ định");
        // nhập kết quả xong thì bước xét nghiệm TỰ HOÀN THÀNH (PackageStepGuard.labFinished); lệnh complete bước sau đó là thừa
        JsonNode now = steps(recordId).get(stepIndex);
        check("buoc-lab-tu-HOAN_THANH " + label, "HOAN_THANH".equals(now.path("state").asText()), "state " + now.path("state"));
        observe("lab.buoc-tu-hoan-thanh-khi-nhap-ket-qua", now.path("state").asText());
        Resp again = call("POST", stepPath(recordId, now, "complete"), performerUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", now.path("version").asInt()));
        check("complete-buoc-thua-bi-chan " + label, again.status() == 409 && "STEP_409_STATE".equals(again.code()), "nhận " + again.status() + " " + again.code());
    }

    private void flow(SixPackageItFixture.Pkg p) {
        String key = p.key();
        var specSteps = p.spec().steps();
        int recordId = receive(p);
        int khamIndex = specSteps.size() - 1;
        var kham = specSteps.get(khamIndex);
        String packageDept = SixPackageItFixture.ROOM_DEPT.get(p.spec().roomKey());
        int labUser = w.labDoctorUsers.get(0);

        for (int s = 1; s < khamIndex; s++) {
            boolean glucose = "GLUCOSE".equals(specSteps.get(s).labKey());
            // XN01 thuộc Khoa Khám bệnh (SELECT pk_local 10/11): BS Nam/Hương (nhóm NH) làm Glucose; BS khoa Xét nghiệm làm CBC/Creatinin
            int performer = glucose ? groupUser("NH", 0) : labUser;
            int wrong = groupUser("HUY", 0);
            if (p.key().equals("GOI1") || (!glucose && p.key().equals("GOI5"))) {
                int labOrder = steps(recordId).get(s).path("labOrderId").asInt(0);
                Resp denied = call("POST", "/api/lab-orders/" + labOrder + "/accept", wrong, "BAC_SI", null);
                check("nhan-chi-dinh-sai-khoa " + key + "#" + (s + 1), denied.status() == 403, "nhận " + denied.status() + " " + denied.code());
                observe("lab.sai-khoa." + specSteps.get(s).labKey(), denied.status() + " " + denied.code());
            }
            realLab(key, recordId, s, performer);
        }

        // ai nhận phiếu: bác sĩ khác khoa của phòng gói bị chặn
        JsonNode khamStep = steps(recordId).get(khamIndex);
        String wrongGroup = packageDept.equals("KB") ? "HUY" : "NH";
        Resp wrong = call("POST", stepPath(recordId, khamStep, "start"), groupUser(wrongGroup, 0), "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt()));
        check("khac-khoa-khong-nhan-phieu " + key, wrong.status() == 403 && "STEP_403_FORBIDDEN".equals(wrong.code()), "nhận " + wrong.status() + " " + wrong.code());
        check("phieu-chua-co-bac-si " + key, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si IS NULL", recordId) == 1, "phiếu đã có bác sĩ");

        // GOI1: bác sĩ cùng khoa Nội nhưng NGOÀI nhóm đã giữ cho khung (SON thay vì HUY) bị từ chối, phiếu vẫn trống
        boolean outside = key.equals("GOI1");
        if (outside) {
            long holds = fixture.holdsOfWorld(w);
            Resp denied = call("POST", stepPath(recordId, khamStep, "start"), groupUser("SON", 1), "BAC_SI",
                    Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt()));
            check("cung-khoa-ngoai-nhom-bi-tu-choi " + key, denied.status() == 403 && "STEP_403_FORBIDDEN".equals(denied.code()), "nhận " + denied.status() + " " + denied.code());
            check("tu-choi-khong-gan-bac-si " + key, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si IS NULL", recordId) == 1, "phiếu đã gán bác sĩ");
            check("tu-choi-khong-chay-buoc " + key, !"DANG_THUC_HIEN".equals(steps(recordId).get(khamIndex).path("state").asText()), "bước đã chạy");
            check("tu-choi-khong-doi-giu-cho " + key, fixture.holdsOfWorld(w) == holds, "giu_cho đổi");
            observe("nhan-phieu.cung-khoa-ngoai-nhom", denied.status() + " " + denied.code());
        }
        String claimGroup = kham.groupKey();
        int doctorUser = groupUser(claimGroup, outside ? 1 : 0);
        int doctorId = groupDoctor(claimGroup, outside ? 1 : 0);
        long holdsBefore = fixture.holdsOfWorld(w);
        Resp start = expect(call("POST", stepPath(recordId, khamStep, "start"), doctorUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt())), 200, null, "nhận phiếu + bắt đầu khám " + key);
        check("phieu-gan-dung-bac-si " + key, dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si = ?", recordId, doctorId) == 1,
                "bác sĩ của phiếu không phải người nhận");
        check("nhan-phieu-khong-doi-so-giu-cho " + key, fixture.holdsOfWorld(w) == holdsBefore, "giu_cho đổi sau khi nhận phiếu");
        check("nhan-phieu-khong-vuot-suc-chua " + key, fixture.overbookedCells(w) == 0, "có ô vượt sức chứa");
        observe("nhan-phieu." + key, "đúng nhóm giữ chỗ (" + claimGroup + ") → nhận được và hoàn tất");
        // bác sĩ khác (đã gán) không thao tác tiếp
        Resp other = call("GET", "/api/medical-record/" + recordId, groupUser(wrongGroup, 0), "BAC_SI", null);
        observe("doc-phieu-bac-si-khac." + key, other.status());

        khamStep = steps(recordId).get(khamIndex);
        expect(call("POST", stepPath(recordId, khamStep, "complete"), doctorUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt())), 200, null, "hoàn thành bước khám " + key);

        completeLikeExamScreen(key, recordId, doctorUser);
    }

    /** Đúng request màn Khám bệnh: GET chi tiết (nạp form, contentVersion) rồi POST /complete với 5 trường + expectedVersion; ô trống là null. */
    private void completeLikeExamScreen(String key, int recordId, int doctorUser) {
        Resp detail = expect(call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null), 200, null, "GET phiếu (màn Khám bệnh) " + key);
        String version = detail.data().path("contentVersion").asText("");
        check("co-contentVersion " + key, !version.isBlank(), "thiếu contentVersion");
        check("phieu-ten-truong " + key, detail.data().has("symptoms") && detail.data().has("clinicalExamination")
                && detail.data().has("diagnosis") && detail.data().has("treatmentPlan") && detail.data().has("note"), "khóa " + keys(detail.data()));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("symptoms", detail.data().path("symptoms").isNull() ? null : detail.data().path("symptoms").asText());
        body.put("clinicalExamination", "IT kham lam sang");
        body.put("diagnosis", "IT chan doan");
        body.put("treatmentPlan", "IT huong xu tri");
        body.put("note", null);
        body.put("expectedVersion", version);
        Resp done = expect(call("POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI", body), 200, null, "hoàn tất phiếu (request màn Khám bệnh) " + key);
        check("complete-DONE " + key, "DONE".equals(done.data().path("outcome").asText()) && "HOAN_THANH".equals(done.data().path("status").asText()),
                "data " + done.data());
        Resp again = expect(call("POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI", body), 200, null, "hoàn tất lặp " + key);
        check("complete-ALREADY " + key, "ALREADY".equals(again.data().path("outcome").asText()), "outcome " + again.data().path("outcome"));
        Resp steps = call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null);
        check("phieu-HOAN_THANH " + key, "HOAN_THANH".equals(steps.data().path("recordStatus").asText()), "recordStatus " + steps.data().path("recordStatus"));
        boolean all = true;
        for (JsonNode s : steps.data().path("steps")) {
            all &= "HOAN_THANH".equals(s.path("state").asText());
        }
        check("moi-buoc-HOAN_THANH " + key, all, "bước " + steps.data().path("steps"));
        check("chi-dinh-xong " + key, dbLong("SELECT COUNT(*) FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? AND trang_thai <> 'HOAN_THANH'", recordId) == 0, "còn chỉ định chưa xong");
    }

    private Map<String, Object> stepMap(int order, String type, String name, boolean required, Integer room, Integer staff, Integer lab,
                                        int offset, int duration, List<Integer> pre) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("order", order);
        m.put("type", type);
        m.put("name", name);
        m.put("required", required);
        m.put("roomResourceId", room);
        m.put("staffResourceId", staff);
        m.put("labServiceId", lab);
        m.put("offsetMinutes", offset);
        m.put("durationMinutes", duration);
        m.put("prerequisiteOrders", pre);
        return m;
    }

    private Resp version(int packageId, List<Map<String, Object>> steps) {
        return call("POST", "/api/admin/packages/" + packageId + "/versions", w.adminId, "ADMIN", Map.of("price", 270000, "steps", steps));
    }

    /** Chặn cấu hình không có bước Khám hợp lệ khi tạo phiên bản và khi bật bán. */
    private void noKham() {
        var g3 = w.packages.get(2);
        int quay = w.roomResources.get("QUAY");
        int xn01 = w.roomResources.get("XN01");
        int a01 = w.roomResources.get("A01");
        int r101 = w.roomResources.get("R101A");
        int glucose = w.labServices.get("GLUCOSE");
        int nh = w.groupResources.get("NH");
        Map<String, Object> tn = stepMap(1, "TIEP_NHAN", "Tiep nhan", true, quay, null, null, 0, 10, List.of());
        Map<String, Object> lab = stepMap(2, "XET_NGHIEM", "Glucose", true, xn01, null, glucose, 10, 10, List.of(1));
        long before = dbLong("SELECT COUNT(*) FROM phien_ban_goi WHERE id_dich_vu = ?", g3.id());
        String[] names = {"chi-KET_LUAN", "KHAM-thieu-nhom", "KHAM-khong-bat-buoc", "KHAM-nhom-khac-khoa-phong"};
        List<Resp> bad = List.of(
                version(g3.id(), List.of(tn, lab, stepMap(3, "KET_LUAN", "Ket luan", true, a01, nh, null, 30, 30, List.of(2)))),
                version(g3.id(), List.of(tn, lab, stepMap(3, "KHAM", "Kham", true, a01, null, null, 30, 30, List.of(2)))),
                version(g3.id(), List.of(tn, lab, stepMap(3, "KHAM", "Kham", false, a01, nh, null, 30, 30, List.of(2)))),
                version(g3.id(), List.of(tn, lab, stepMap(3, "KHAM", "Kham", true, r101, nh, null, 30, 30, List.of(2)))));
        for (int i = 0; i < bad.size(); i++) {
            expect(bad.get(i), 400, "ADM_400_EXAM_STEP_REQUIRED", "tạo phiên bản bị chặn: " + names[i]);
            observe("khong-kham.tao-ban." + names[i], bad.get(i).status() + " " + bad.get(i).code());
        }
        check("khong-ghi-phien-ban-khi-bi-chan", dbLong("SELECT COUNT(*) FROM phien_ban_goi WHERE id_dich_vu = ?", g3.id()) == before, "đã ghi phiên bản");
        expect(version(g3.id(), List.of(tn, lab, stepMap(3, "KHAM", "Kham", true, a01, nh, null, 30, 30, List.of(2)))), 200, null,
                "tạo phiên bản hợp lệ (KHAM + phòng + nhóm cùng khoa)");
        check("phien-ban-hop-le-duoc-ghi", dbLong("SELECT COUNT(*) FROM phien_ban_goi WHERE id_dich_vu = ?", g3.id()) == before + 1, "chưa ghi phiên bản");

        // bật bán: phiên bản hiện hành cũ không có KHAM (dựng bằng JDBC như dữ liệu có sẵn) không được bật
        var g6 = w.packages.get(5);
        expect(call("PUT", "/api/admin/packages/" + g6.id() + "/sales", w.adminId, "ADMIN", Map.of("salesOpen", false, "expectedVersion", salesVersion(g6.id()))),
                200, null, "tắt bán gói 6");
        expect(call("PUT", "/api/admin/packages/" + g6.id() + "/sales", w.adminId, "ADMIN", Map.of("salesOpen", true, "expectedVersion", salesVersion(g6.id()))),
                200, null, "bật bán lại gói có KHAM hợp lệ");
        expect(call("PUT", "/api/admin/packages/" + g6.id() + "/sales", w.adminId, "ADMIN", Map.of("salesOpen", false, "expectedVersion", salesVersion(g6.id()))),
                200, null, "tắt bán lần 2");
        fixture.addLegacyNoExamVersion(w, g6.id());
        Resp open = call("PUT", "/api/admin/packages/" + g6.id() + "/sales", w.adminId, "ADMIN", Map.of("salesOpen", true, "expectedVersion", salesVersion(g6.id())));
        expect(open, 400, "ADM_400_EXAM_STEP_REQUIRED", "bật bán gói thiếu KHAM bị chặn");
        observe("khong-kham.bat-ban", open.status() + " " + open.code());
        check("van-tat-ban", dbLong("SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu = ? AND dang_ban = 0", g6.id()) == 1, "gói đã bật bán");
    }

    private int salesVersion(int packageId) {
        return (int) dbLong("SELECT version_goi FROM dich_vu_kham WHERE id_dich_vu = ?", packageId);
    }

    /** Điều chỉnh nguồn lực: nhóm KHAM chuyển HUY -> SON trước tiếp nhận; chỉ bác sĩ nhóm mới (SON) nhận được, nhóm cũ (HUY) bị từ chối. */
    private void adjusted(LocalTime time) {
        var p = w.packages.get(3);
        LocalTime later = time.plusMinutes(90);
        expect(call("POST", "/api/admin/package-slots", w.adminId, "ADMIN", Map.of("packageId", p.id(), "date", today().toString(),
                "time", later.toString(), "capacity", 3, "state", "OPEN")), 200, null, "mở suất muộn cho ca điều chỉnh");
        Resp book = expect(call("POST", "/api/appointments", w.staffId, "LE_TAN", Map.of("patientId", w.patients.get(9), "healthPlanId", p.id(),
                "date", today().toString(), "time", later.toString(), "symptoms", "IT dieu chinh")), 200, null, "đặt gói 4 muộn");
        int appointment = book.data().path("id").asInt(0);
        int khamIndex = p.spec().steps().size() - 1;
        int khamStepId = p.stepIds().get(khamIndex);
        expect(call("POST", "/api/admin/appointments/" + appointment + "/resource-adjustment", w.adminId, "ADMIN",
                Map.of("stepId", khamStepId, "newResourceId", w.groupResources.get("SON"), "reason", "IT doi nhom")), 200, null, "điều chỉnh nhóm KHAM HUY->SON");
        check("giu-cho-theo-nhom-moi", dbLong("SELECT COUNT(*) FROM giu_cho WHERE id_dat_lich = ? AND id_buoc = ? AND id_nguon_luc = ?", appointment, khamStepId,
                w.groupResources.get("SON")) > 0, "dòng giữ chỗ chưa chuyển nhóm");
        Resp rec = expect(call("POST", "/api/appointments/" + appointment + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)), 200, null,
                "tiếp nhận ca điều chỉnh");
        int recordId = rec.data().path("recordId").asInt(0);
        var specSteps = p.spec().steps();
        for (int s = 1; s < khamIndex; s++) {
            realLab("GOI4-DIEUCHINH", recordId, s, "GLUCOSE".equals(specSteps.get(s).labKey()) ? groupUser("NH", 0) : w.labDoctorUsers.get(0));
        }
        JsonNode kham = steps(recordId).get(khamIndex);
        Map<String, Object> start = Map.of("note", "IT", "expectedVersion", kham.path("version").asInt());
        Resp old = call("POST", stepPath(recordId, kham, "start"), groupUser("HUY", 0), "BAC_SI", start);
        check("nhom-cu-bi-tu-choi-sau-dieu-chinh", old.status() == 403 && "STEP_403_FORBIDDEN".equals(old.code()), "nhận " + old.status() + " " + old.code());
        observe("nhan-phieu.sau-dieu-chinh.nhom-cu", old.status() + " " + old.code());
        check("tu-choi-khong-gan-bac-si-dieu-chinh", dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si IS NULL", recordId) == 1, "đã gán");
        expect(call("POST", stepPath(recordId, kham, "start"), groupUser("SON", 0), "BAC_SI", start), 200, null, "nhóm mới (SON) nhận phiếu sau điều chỉnh");
        check("phieu-gan-bac-si-nhom-moi", dbLong("SELECT COUNT(*) FROM phieu_kham_benh WHERE id_phieu_kham = ? AND id_bac_si = ?", recordId, groupDoctor("SON", 0)) == 1, "sai bác sĩ");
        JsonNode now = steps(recordId).get(khamIndex);
        expect(call("POST", stepPath(recordId, now, "complete"), groupUser("SON", 0), "BAC_SI",
                Map.of("note", "IT", "expectedVersion", now.path("version").asInt())), 200, null, "hoàn thành bước khám (nhóm mới)");
        completeLikeExamScreen("GOI4-DIEUCHINH", recordId, groupUser("SON", 0));
    }

    /** Khoản phát sinh: bác sĩ thêm chỉ định (luồng cũ) khi đang khám; hiển thị EXTRA, thu riêng bằng pay-cash; tiếp nhận lặp vẫn EXISTING. */
    private void extras(LocalTime time) {
        // gói 5 (nhóm SON, 2 bác sĩ) mới có 1 lịch giữ chỗ; đặt thêm bệnh nhân 7 vào cùng suất
        var p = w.packages.get(4);
        Resp book = expect(call("POST", "/api/appointments", w.staffId, "LE_TAN", Map.of("patientId", w.patients.get(7), "healthPlanId", p.id(),
                "date", today().toString(), "time", time.toString(), "symptoms", "IT phat sinh")), 200, null, "đặt gói 5 cho ca phát sinh");
        int appointment = book.data().path("id").asInt(0);
        Resp rec = expect(call("POST", "/api/appointments/" + appointment + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)), 200, null,
                "tiếp nhận ca phát sinh");
        int recordId = rec.data().path("recordId").asInt(0);
        var specSteps = p.spec().steps();
        int khamIndex = specSteps.size() - 1;
        int labUser = w.labDoctorUsers.get(0);
        for (int s = 1; s < khamIndex; s++) {
            realLab("GOI5-PHATSINH", recordId, s, labUser);
        }
        int doctorUser = groupUser("SON", 0);
        JsonNode khamStep = steps(recordId).get(khamIndex);
        expect(call("POST", stepPath(recordId, khamStep, "start"), doctorUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamStep.path("version").asInt())), 200, null, "bắt đầu khám (phát sinh)");

        // 1) bác sĩ thêm một xét nghiệm ngoài gói bằng luồng chỉ định hiện có
        BigDecimal price = new BigDecimal(dbLong("SELECT gia FROM dich_vu_kham WHERE id_dich_vu = ?", extraLab));
        expect(call("POST", "/api/lab-orders", doctorUser, "BAC_SI", Map.of("recordId", recordId, "healthPlanId", extraLab)), 200, null, "thêm chỉ định phát sinh");
        Resp view = call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null);
        JsonNode extras = view.data().path("extras");
        check("extras-1", extras.isArray() && extras.size() == 1 && "LAB".equals(extras.path(0).path("kind").asText()), "extras " + extras);
        check("so-buoc-khong-doi", view.data().path("steps").size() == specSteps.size(), "số bước " + view.data().path("steps").size());
        observe("phat-sinh.extras", extras.toString().replaceAll("\"name\":\"[^\"]*\"", "\"name\":\"…\""));
        Resp dup = expect(call("POST", "/api/appointments/" + appointment + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)), 200, null,
                "tiếp nhận lặp sau phát sinh");
        check("tn-lap-EXISTING-khong-INCONSISTENT", "EXISTING".equals(dup.data().path("outcome").asText()), "outcome " + dup.data().path("outcome") + " " + dup.code());
        BigDecimal due = dup.data().path("invoice").path("due").decimalValue();
        check("con-phai-thu-bang-gia-phat-sinh", due.compareTo(price) == 0, "due " + due + " mong " + price);

        // 2) thu riêng bằng pay-cash (route cũ): serviceId của dịch vụ phát sinh, không có lineId
        Map<String, Object> pay = new LinkedHashMap<>();
        pay.put("medicalRecordId", recordId);
        pay.put("healthPlanIds", List.of(extraLab));
        pay.put("totalAmount", price.intValue());
        expect(call("POST", "/api/invoices/pay-cash", w.staffId, "LE_TAN", pay), 200, null, "pay-cash khoản phát sinh");
        Resp paid = call("GET", "/api/medical-record/" + recordId + "/steps", w.staffId, "LE_TAN", null);
        check("da-thu-phat-sinh", paid.data().path("invoice").path("due").decimalValue().signum() == 0, "invoice " + paid.data().path("invoice"));
        Resp payAgain = call("POST", "/api/invoices/pay-cash", w.staffId, "LE_TAN", pay);
        check("thu-trung-bi-chan", payAgain.status() >= 400 && payAgain.status() < 500, "nhận " + payAgain.status() + " " + payAgain.code());
        observe("phat-sinh.thu-trung", payAgain.status() + " " + payAgain.code());

        // 3) chỉ định phát sinh phải xong mới hoàn tất phiếu
        JsonNode khamNow = steps(recordId).get(khamIndex);
        expect(call("POST", stepPath(recordId, khamNow, "complete"), doctorUser, "BAC_SI",
                Map.of("note", "IT", "expectedVersion", khamNow.path("version").asInt())), 200, null, "hoàn thành bước khám (phát sinh)");
        Resp detail = call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("symptoms", detail.data().path("symptoms").asText());
        body.put("clinicalExamination", "IT");
        body.put("diagnosis", "IT");
        body.put("treatmentPlan", "IT");
        body.put("note", null);
        body.put("expectedVersion", detail.data().path("contentVersion").asText());
        expect(call("POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI", body), 409, "MR_409_LABS_PENDING",
                "hoàn tất phiếu khi chỉ định phát sinh chưa xong");
        int extraOrder = (int) dbLong("SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? AND id_dich_vu = ?", recordId, extraLab);
        int extraDoctor = w.labDoctorUsers.get(0);
        expect(call("POST", "/api/lab-orders/" + extraOrder + "/accept", extraDoctor, "BAC_SI", null), 200, null, "nhận chỉ định phát sinh");
        expect(call("PUT", "/api/lab-orders/status", extraDoctor, "BAC_SI", Map.of("id", extraOrder, "status", "CHO_KET_QUA")), 200, null,
                "phát sinh CHO_KET_QUA");
        long detailId = dbLong("SELECT d.id FROM chi_tiet_ket_qua d JOIN ket_qua_xet_nghiem r ON r.id_ket_qua = d.id_ket_qua WHERE r.id_chi_dinh = ?", extraOrder);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("labOrderId", extraOrder);
        result.put("resultDetails", "IT");
        result.put("summary", "IT");
        result.put("note", "IT");
        result.put("paramDetails", List.of(Map.of("paramId", detailId, "value", "5.0")));
        expect(call("PUT", "/api/lab-orders/complete", extraDoctor, "BAC_SI", result), 200, null, "hoàn thành chỉ định phát sinh");
        Resp finalDetail = call("GET", "/api/medical-record/" + recordId, doctorUser, "BAC_SI", null);
        body.put("expectedVersion", finalDetail.data().path("contentVersion").asText());
        expect(call("POST", "/api/medical-record/" + recordId + "/complete", doctorUser, "BAC_SI", body), 200, null, "hoàn tất phiếu sau phát sinh");
        Resp last = expect(call("POST", "/api/appointments/" + appointment + "/reception", w.staffId, "LE_TAN", Map.of("paymentCollected", true)), 200, null,
                "tiếp nhận lặp sau hoàn tất");
        check("tn-lap-sau-hoan-tat-EXISTING", "EXISTING".equals(last.data().path("outcome").asText()), "outcome " + last.data().path("outcome"));

        // markNoShow: không có lệnh backend; thử đường duy nhất có trên route cũ để A thấy kết quả thật
        Resp noShow = call("PUT", "/api/appointments/confirm", w.staffId, "LE_TAN", Map.of("id", appointment, "status", "KHONG_DEN"));
        observe("markNoShow.PUT-confirm-KHONG_DEN-lich-da-tiep-nhan", noShow.status() + " " + noShow.code());
        check("markNoShow-khong-co-duong-ghi", noShow.status() >= 400 && noShow.status() < 500, "nhận " + noShow.status() + " " + noShow.code());
        Resp noShowRoute = call("POST", "/api/appointments/" + appointment + "/no-show", w.staffId, "LE_TAN", Map.of("reason", "IT"));
        observe("markNoShow.POST-no-show", noShowRoute.status() + " " + noShowRoute.code());
        // lịch chưa tiếp nhận (đặt mới, chưa đến): đường cũ cũng không đặt được KHONG_DEN
        LocalTime later = time.plusMinutes(60);
        expect(call("POST", "/api/admin/package-slots", w.adminId, "ADMIN", Map.of("packageId", w.packages.get(5).id(), "date", today().toString(),
                "time", later.toString(), "capacity", 3, "state", "OPEN")), 200, null, "mở suất muộn cho ca không đến");
        Resp fresh = call("POST", "/api/appointments", w.staffId, "LE_TAN", Map.of("patientId", w.patients.get(8), "healthPlanId", w.packages.get(5).id(),
                "date", today().toString(), "time", later.toString(), "symptoms", "IT khong den"));
        int freshId = fresh.data().path("id").asInt(0);
        if (freshId > 0) {
            Resp noShowFresh = call("PUT", "/api/appointments/confirm", w.staffId, "LE_TAN", Map.of("id", freshId, "status", "KHONG_DEN"));
            observe("markNoShow.PUT-confirm-KHONG_DEN-lich-chua-tiep-nhan", noShowFresh.status() + " " + noShowFresh.code());
            check("markNoShow-lich-chua-tiep-nhan-bi-khoa", noShowFresh.status() == 409, "nhận " + noShowFresh.status() + " " + noShowFresh.code());
            check("lich-van-DA_XAC_NHAN", "DA_XAC_NHAN".equals(dbString("SELECT trang_thai FROM dat_lich_kham WHERE id_dat_lich = ?", freshId)), "trạng thái đã đổi");
        } else {
            observe("markNoShow.dat-lich-chua-tiep-nhan", fresh.status() + " " + fresh.code());
        }
    }

    private void writeReport() {
        String path = System.getProperty("pk.gate.report");
        if (path == null || path.isBlank()) {
            return;
        }
        try {
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("calls", calls);
            report.put("checks", checks);
            report.put("failures", failures);
            report.put("observations", observations);
            Files.writeString(Path.of(path), json.writerWithDefaultPrettyPrinter().writeValueAsString(report), StandardCharsets.UTF_8);
        } catch (Exception e) {
            System.err.println("Không ghi được báo cáo: " + e);
        }
    }
}
