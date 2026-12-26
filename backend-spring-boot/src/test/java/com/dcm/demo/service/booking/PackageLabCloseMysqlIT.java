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
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.service.pkg.PackageStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * D8-PKG-LABCLOSE: ca mục tiêu cho luồng gói "xét nghiệm 1 (Glucose) → xét nghiệm 2 (CBC) → khám + kết luận" qua HTTP thật
 * (JWT ký, bộ lọc bảo mật, controller + workflow thật, MySQL pk_booking_it). Gói P3 của fixture: TIEP_NHAN → XN1, XN2 (độc
 * lập nhau; XN2 chờ SINH_HIEU không bắt buộc) → KHAM (sau XN1 và XN2). Cả API bước lẫn API xét nghiệm được thử vượt bước.
 * Mỗi dòng kết quả ghi vào tệp -Dpk.labclose.report nếu có.
 */
@SpringJUnitWebConfig(PackageLabCloseMysqlIT.WebConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageLabCloseMysqlIT extends PackageItSupport {
    private static final byte[] SECRET = new SecureRandom().generateSeed(32);

    @DynamicPropertySource
    static void jwt(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(SECRET));
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({PackageWorkflowItConfig.class, SecurityConfig.class, GlobalExceptionHandler.class,
            PackageQueryController.class, PackageAdminController.class, AppointmentController.class,
            AppointmentReceptionController.class, LabOrderController.class, LabResultController.class,
            MedicalController.class, InvoiceController.class})
    static class WebConfig {
        @Bean ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean com.dcm.demo.service.account.OwnerPhoneService ownerPhones() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.account.OwnerPhoneService.class);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PackageStore store;
    private MockMvc mvc;
    private PackageItFixture.World world;
    private final List<String> report = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        world = fixture.create(UUID.randomUUID().toString().substring(0, 6));
    }

    @AfterEach
    void clean() throws Exception {
        try {
            if (world != null) {
                // fixture.cleanup của gói không biết phiếu kết quả (mock lab): xóa chỉ số + phiếu kết quả của các phiếu thuộc lượt trước
                String own = "(SELECT c.id_chi_dinh FROM chi_dinh_xet_nghiem c JOIN phieu_kham_benh p ON p.id_phieu_kham = c.id_phieu_kham"
                        + " WHERE p.id_benh_nhan IN (" + world.patients().stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")) + "))";
                jdbc.update("DELETE FROM chi_tiet_ket_qua WHERE id_ket_qua IN (SELECT id_ket_qua FROM (SELECT id_ket_qua FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN " + own + ") x)");
                jdbc.update("DELETE FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN " + own);
                fixture.cleanup(world);
                assertEquals(0, fixture.remaining(world));
                report.add("PASS\tZ don du lieu thu cua luot\tremaining=0");
            }
        } finally {
            String out = System.getProperty("pk.labclose.report");
            if (out != null && !out.isBlank()) {
                Files.writeString(Path.of(out), String.join(System.lineSeparator(), report) + System.lineSeparator(),
                        java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            }
        }
    }

    // ---------------------------------------------------------------- tiện ích
    private String token(int id, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(String.valueOf(id)).claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET));
        return jwt.serialize();
    }

    private ResultActions call(MockHttpServletRequestBuilder request, int id, String role) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token(id, role)));
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object data) throws Exception {
        return request.contentType("application/json").content(json.writeValueAsBytes(data));
    }

    private int httpStatus(ResultActions actions) {
        return actions.andReturn().getResponse().getStatus();
    }

    private String errorCode(ResultActions actions) throws Exception {
        var node = json.readTree(actions.andReturn().getResponse().getContentAsString());
        return node.path("data").isTextual() ? node.path("data").asText() : "";
    }

    /** Ghi một dòng kiểm: so mã HTTP và (nếu có) mã lỗi nghiệp vụ. */
    private void expect(String name, ResultActions actions, int http, String code) throws Exception {
        int actual = httpStatus(actions);
        String actualCode = actual == 200 ? "" : errorCode(actions);
        boolean ok = actual == http && (code == null || code.equals(actualCode));
        report.add(String.join("\t", ok ? "PASS" : "FAIL", name, "http=" + actual, "ma=" + actualCode, "ky_vong=" + http + (code == null ? "" : "/" + code)));
        assertEquals(http, actual, name + " -> " + actualCode);
        if (code != null) {
            assertEquals(code, actualCode, name);
        }
    }

    private ReceptionResponse.StepView step(ReceptionResponse record, int order) {
        return record.getSteps().stream().filter(s -> s.getOrder() == order).findFirst()
                .orElseThrow(() -> new AssertionError("khong co buoc " + order + "; steps=" + (record.getSteps() == null ? null : record.getSteps().stream().map(x -> x.getOrder() + ":" + x.getType()).toList()) + " outcome=" + record.getOutcome() + " state=" + record.getState()));
    }

    private int stepVersion(int recordId, int order) {
        return store.progressOf(recordId).stream().filter(p -> p.order() == order).findFirst().orElseThrow().version();
    }

    private String stepState(int recordId, int order) {
        return store.progressOf(recordId).stream().filter(p -> p.order() == order).findFirst().orElseThrow().state();
    }

    private String stepUrl(ReceptionResponse record, ReceptionResponse.StepView step, String action) {
        return "/api/medical-record/" + record.getRecordId() + "/steps/" + step.getStepId() + "/" + action;
    }

    private ResultActions command(ReceptionResponse record, ReceptionResponse.StepView step, String action, int user, String role) throws Exception {
        return call(body(post(stepUrl(record, step, action)), Map.of("note", "IT", "expectedVersion", stepVersion(record.getRecordId(), step.getOrder()))), user, role);
    }

    private String labStatus(int id) {
        return jdbc.queryForObject("SELECT trang_thai FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", String.class, id);
    }

    private ResultActions labStatusCall(int labId, String target, int user) throws Exception {
        return call(body(put("/api/lab-orders/status"), Map.of("id", labId, "status", target)), user, "BAC_SI");
    }

    /** Chỉ số kết quả của chỉ định (dịch vụ xét nghiệm của fixture không cấu hình chỉ số nên thêm một chỉ số trống như dịch vụ thật). */
    private int addBlankDetail(int labId) {
        List<Integer> found = jdbc.queryForList("SELECT id_ket_qua FROM ket_qua_xet_nghiem WHERE id_chi_dinh = ?", Integer.class, labId);
        if (found.isEmpty()) {
            throw new AssertionError("khong co phieu ket qua cho chi dinh " + labId + "; trang thai=" + labStatus(labId) + "; tong ket qua=" + jdbc.queryForObject("SELECT COUNT(*) FROM ket_qua_xet_nghiem", Integer.class));
        }
        Integer resultId = found.get(0);
        jdbc.update("INSERT INTO chi_tiet_ket_qua (id_ket_qua, ten_chi_so, don_vi, khoang_tham_chieu, danh_gia_nguong)"
                + " VALUES (?, 'IT chi so', 'u', '1-10', 'CHUA_XAC_DINH')", resultId);
        return jdbc.queryForObject("SELECT id FROM chi_tiet_ket_qua WHERE id_ket_qua = ? ORDER BY id DESC LIMIT 1", Integer.class, resultId);
    }

    /** Đặt cho NGÀY MAI (suất mở sẵn) rồi dời ngày khám về hôm nay để tiếp nhận được vào mọi giờ chạy test (tiếp nhận chỉ kiểm ngày). */
    private int bookToTodayForReception(int patient, java.time.LocalTime time) {
        int appointment = bookOk(world, patient, world.p3(), tomorrow(), time);
        jdbc.update("UPDATE suat_goi_kham s JOIN dat_lich_kham a ON a.id_suat = s.id_suat SET s.ngay = ? WHERE a.id_dat_lich = ?", today(), appointment);
        jdbc.update("UPDATE giu_cho SET ngay = ? WHERE id_dat_lich = ?", today(), appointment);
        jdbc.update("UPDATE dat_lich_kham SET ngay_kham = ? WHERE id_dat_lich = ?", today(), appointment);
        fixture.allocate(world, today(), time.plusMinutes(30), 3);
        return appointment;
    }

    private ReceptionResponse received(int appointment) {
        Result result = receive(world.staffId(), appointment, true);
        assertEquals(OK, result.code());
        return (ReceptionResponse) result.value();
    }

    private Map<String, String> content(String diagnosis) {
        return content(diagnosis, "IT");
    }

    private Map<String, String> content(String diagnosis, String version) {
        return Map.of("symptoms", "IT", "clinicalExamination", "IT", "diagnosis", diagnosis,
                "treatmentPlan", "IT", "note", "", "expectedVersion", version);
    }

    private String contentVersionOf(int recordId, int doctorUser) throws Exception {
        var node = json.readTree(call(get("/api/medical-record/{id}", recordId), doctorUser, "BAC_SI").andReturn().getResponse().getContentAsString());
        return node.path("data").path("contentVersion").asText();
    }

    // ---------------------------------------------------------------- ca chính
    @Test
    void glucoseCbcConclusionFlowThroughStepAndLabApisWithoutDetours() throws Exception {
        var time = java.time.LocalTime.of(8, 0);
        fixture.openSlot(world.p3(), tomorrow(), time, 5);
        fixture.allocate(world, tomorrow(), time.plusMinutes(30), 3);
        int appointment = bookToTodayForReception(world.patient(0), time);
        ReceptionResponse record = received(appointment);
        int rid = record.getRecordId();
        report.add("INFO	diag	" + jdbc.queryForMap("SELECT id_suat, id_phien_ban_goi, ngay_kham FROM dat_lich_kham WHERE id_dat_lich = ?", appointment) + " tien_trinh=" + jdbc.queryForObject("SELECT COUNT(*) FROM tien_trinh_buoc WHERE id_phieu_kham = ?", Integer.class, rid));
        var xn1 = step(record, 2);
        var xn2 = step(record, 3);
        var vital = step(record, 4);
        var exam = step(record, 5);
        int doctor1 = world.doctorUsers().get(0);
        int doctor2 = world.doctorUsers().get(1);

        // --- chốt đã thu: một dòng gói = S, đã thu, tiền mặt, có người thu (tiếp nhận), chỉ định giá 0 ---
        var inv = jdbc.queryForMap("SELECT so_tien_thanh_toan, tong_tien, phuong_thuc, trang_thai, nguoi_thu_tien FROM hoa_don_thanh_toan WHERE id_phieu_kham = ?", rid);
        boolean paid = ((Number) inv.get("so_tien_thanh_toan")).doubleValue() == ((Number) inv.get("tong_tien")).doubleValue()
                && "TIEN_MAT".equals(inv.get("phuong_thuc")) && "DA_THANH_TOAN".equals(inv.get("trang_thai")) && inv.get("nguoi_thu_tien") != null;
        report.add(String.join("\t", paid ? "PASS" : "FAIL", "P1 chot da thu o tiep nhan (hoa don DA_THANH_TOAN, tien mat, co nguoi thu)", String.valueOf(inv)));
        assertTrue(paid);

        // --- đi vòng qua API xét nghiệm / API bước khi chưa tới lượt ---
        expect("B1 ket qua tao khi chi dinh chua nhan boi bac si thuc hien (POST /lab-results)", call(body(post("/api/lab-results"), Map.of("labOrderId", xn1.getLabOrderId())), doctor1, "BAC_SI"), 403, "LAB_403");
        expect("B2 HOAN_THANH khi chua nhan (PUT /lab-orders/status)", labStatusCall(xn1.getLabOrderId(), "HOAN_THANH", doctor1), 403, "LAB_403");
        expect("B3 API buoc: hoan thanh buoc xet nghiem chua bat dau", command(record, xn1, "complete", doctor1, "BAC_SI"), 409, "STEP_409_STATE");
        expect("B4 le tan khong bat dau buoc xet nghiem", command(record, xn1, "start", world.staffId(), "LE_TAN"), 403, "STEP_403_FORBIDDEN");
        expect("B5 XN2 bi chan boi SINH_HIEU: nhan qua API xet nghiem", call(post("/api/lab-orders/{id}/accept", xn2.getLabOrderId()), doctor2, "BAC_SI"), 409, "STEP_409_ORDER");
        expect("B6 XN2 chua nhan: PUT /lab-orders/status bi chan o nguoi thuc hien", labStatusCall(xn2.getLabOrderId(), "CHO_KET_QUA", doctor2), 403, "LAB_403");
        expect("B7 KHAM chua toi luot (XN1, XN2 chua xong) qua API buoc", command(record, exam, "start", doctor1, "BAC_SI"), 409, null);
        expect("B8 endpoint khoi dau phieu cu bi chan cho phieu goi", call(post("/api/medical-record/{id}/start", rid), doctor1, "BAC_SI"), 409, "MR_409_USE_ACTION");
        expect("B9 hoan tat phieu khi chua duoc phan cong (bac si khong phai nguoi phu trach)", call(body(post("/api/medical-record/{id}/complete", rid), content("IT")), doctor1, "BAC_SI"), 403, "MR_403");

        // --- XN1 (Glucose): đường hoàn tất ① PUT /lab-orders/status ---
        expect("L1 nhan XN1", call(post("/api/lab-orders/{id}/accept", xn1.getLabOrderId()), doctor1, "BAC_SI"), 200, null);
        assertEquals("DANG_THUC_HIEN", stepState(rid, 2));
        expect("L2 XN1 -> CHO_KET_QUA (tao phieu ket qua)", labStatusCall(xn1.getLabOrderId(), "CHO_KET_QUA", doctor1), 200, null);
        int detail1 = addBlankDetail(xn1.getLabOrderId());
        expect("L3 XN1 HOAN_THANH khi chi so con trong -> bi tu choi", labStatusCall(xn1.getLabOrderId(), "HOAN_THANH", doctor1), 409, "LAB_409_RESULT_INCOMPLETE");
        assertEquals("CHO_KET_QUA", labStatus(xn1.getLabOrderId()));
        assertEquals("DANG_THUC_HIEN", stepState(rid, 2));
        expect("L4 XN1 PUT /complete khong co paramDetails -> bi tu choi (khong 500)", call(body(put("/api/lab-orders/complete"), Map.of("labOrderId", xn1.getLabOrderId())), doctor1, "BAC_SI"), 409, "LAB_409_RESULT_INCOMPLETE");
        expect("L5 XN1 PUT /complete gia tri trong -> bi tu choi", call(body(put("/api/lab-orders/complete"), Map.of("labOrderId", xn1.getLabOrderId(), "paramDetails", List.of(Map.of("paramId", detail1, "value", "  ")))), doctor1, "BAC_SI"), 409, "LAB_409_RESULT_INCOMPLETE");
        assertEquals("CHO_KET_QUA", labStatus(xn1.getLabOrderId()));
        expect("L6 XN1 PUT /complete day du", call(body(put("/api/lab-orders/complete"), Map.of("labOrderId", xn1.getLabOrderId(), "summary", "Glucose binh thuong", "paramDetails", List.of(Map.of("paramId", detail1, "value", "5.2")))), doctor1, "BAC_SI"), 200, null);
        assertEquals("HOAN_THANH", labStatus(xn1.getLabOrderId()));
        assertEquals("HOAN_THANH", stepState(rid, 2));
        report.add("PASS\tL7 buoc 2 tu HOAN_THANH khi xet nghiem xong (khong can goi API buoc)\tstate=" + stepState(rid, 2));

        // --- SINH_HIEU bỏ qua (không bắt buộc) rồi XN2 (CBC): đường hoàn tất ② PUT /lab-orders/status có giá trị ---
        expect("S1 le tan bo qua SINH_HIEU kem ly do", command(record, vital, "skip", world.staffId(), "LE_TAN"), 200, null);
        expect("L8 nhan XN2", call(post("/api/lab-orders/{id}/accept", xn2.getLabOrderId()), doctor2, "BAC_SI"), 200, null);
        expect("L9 XN2 -> CHO_KET_QUA", labStatusCall(xn2.getLabOrderId(), "CHO_KET_QUA", doctor2), 200, null);
        int detail2 = addBlankDetail(xn2.getLabOrderId());
        jdbc.update("UPDATE chi_tiet_ket_qua SET gia_tri_thuc_te = '4.8' WHERE id = ?", detail2);
        expect("L10 XN2 HOAN_THANH qua PUT /status khi da du gia tri", labStatusCall(xn2.getLabOrderId(), "HOAN_THANH", doctor2), 200, null);
        assertEquals("HOAN_THANH", stepState(rid, 3));
        expect("L11 API buoc: hoan thanh buoc da tu HOAN_THANH -> trang thai khong hop le", command(record, xn2, "complete", doctor2, "BAC_SI"), 409, "STEP_409_STATE");

        // --- khám Nội + kết luận: nơi lưu = phiếu khám (chẩn đoán, kế hoạch...), hoàn tất qua /complete ---
        jdbc.update("UPDATE phieu_kham_benh SET id_bac_si = ?, trang_thai = 'DANG_KHAM' WHERE id_phieu_kham = ?", world.groupDoctors().get(0), rid);
        expect("K1 bat dau buoc KHAM sau khi XN1, XN2 xong", command(record, exam, "start", doctor1, "BAC_SI"), 200, null);
        expect("K2 lenh complete cu bi chan cho phieu co buoc (D8-PKG-STEP-ACCESS)", call(body(post("/api/medical-record/{id}/complete", rid), content("Noi tong quat on")), doctor1, "BAC_SI"), 409, "MR_409_USE_ACTION");
        expect("K3 API buoc: hoan thanh buoc ket luan bi chan, phai dung lenh ket luan", command(record, exam, "complete", doctor1, "BAC_SI"), 409, "STEP_409_USE_CONCLUDE");
        expect("K4 ket luan thieu chan doan", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()), Map.of("symptoms", "IT", "clinicalExamination", "IT", "diagnosis", "", "treatmentPlan", "IT", "note", "", "expectedVersion", contentVersionOf(rid, doctor1), "expectedStepVersion", stepVersion(rid, 5))), doctor1, "BAC_SI"), 400, "MR_400_INCOMPLETE");
        expect("K5 luu ket luan + hoan thanh buoc + hoan tat phieu (lenh ket luan)", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()), Map.of("symptoms", "IT", "clinicalExamination", "IT", "diagnosis", "Noi tong quat on", "treatmentPlan", "IT", "note", "", "expectedVersion", contentVersionOf(rid, doctor1), "expectedStepVersion", stepVersion(rid, 5))), doctor1, "BAC_SI"), 200, null);
        var rec = jdbc.queryForMap("SELECT trang_thai FROM phieu_kham_benh WHERE id_phieu_kham = ?", rid);
        assertEquals("HOAN_THANH", rec.get("trang_thai"));
        call(get("/api/medical-record/{id}", rid), doctor1, "BAC_SI").andExpect(status().isOk()).andExpect(jsonPath("$.data.diagnosis").value("Noi tong quat on"));
        report.add("PASS\tK6 ket luan luu o phieu kham (GET /api/medical-record/{id}: diagnosis dung)\t");
    }

    /** Hai lệnh đồng thời trên cùng phiếu: PUT /lab-orders/status HOAN_THANH (API xét nghiệm) và POST .../steps/{id}/complete (API bước). */
    @Test
    void labApiAndStepApiRunConcurrentlyOnTheSameRecordWithoutDeadlockOrInconsistency() throws Exception {
        var time = java.time.LocalTime.of(8, 0);
        fixture.openSlot(world.p3(), tomorrow(), time, 5);
        fixture.allocate(world, tomorrow(), time.plusMinutes(30), 3);
        int appointment = bookToTodayForReception(world.patient(1), time);
        ReceptionResponse record = received(appointment);
        int rid = record.getRecordId();
        var xn1 = step(record, 2);
        int doctor1 = world.doctorUsers().get(0);
        call(post("/api/lab-orders/{id}/accept", xn1.getLabOrderId()), doctor1, "BAC_SI").andExpect(status().isOk());
        labStatusCall(xn1.getLabOrderId(), "CHO_KET_QUA", doctor1).andExpect(status().isOk());
        int detail = addBlankDetail(xn1.getLabOrderId());
        jdbc.update("UPDATE chi_tiet_ket_qua SET gia_tri_thuc_te = '5.0' WHERE id = ?", detail);
        int version = stepVersion(rid, 2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Integer> lab = pool.submit(() -> { go.await(); return httpStatus(labStatusCall(xn1.getLabOrderId(), "HOAN_THANH", doctor1)); });
            Future<Integer> stp = pool.submit(() -> { go.await(); return httpStatus(call(body(post(stepUrl(record, xn1, "complete")), Map.of("note", "IT", "expectedVersion", version)), doctor1, "BAC_SI")); });
            go.countDown();
            int labHttp = lab.get(60, TimeUnit.SECONDS);
            int stepHttp = stp.get(60, TimeUnit.SECONDS);
            boolean ok = labHttp == 200 && (stepHttp == 200 || stepHttp == 409);
            report.add(String.join("\t", ok ? "PASS" : "FAIL", "C1 dong thoi lab-API HOAN_THANH va step-API complete cung phieu", "lab=" + labHttp, "buoc=" + stepHttp));
            assertTrue(ok, "lab=" + labHttp + " buoc=" + stepHttp);
        } finally {
            pool.shutdownNow();
        }
        assertEquals("HOAN_THANH", labStatus(xn1.getLabOrderId()));
        assertEquals("HOAN_THANH", stepState(rid, 2));
        long done = store.progressOf(rid).stream().filter(p -> p.order() == 2 && p.state().equals("HOAN_THANH")).count();
        report.add(String.join("\t", done == 1 ? "PASS" : "FAIL", "C2 sau dong thoi: dung 1 dong tien trinh buoc 2 = HOAN_THANH, chi dinh HOAN_THANH, khong deadlock", "done=" + done));
        assertEquals(1, done);
    }
}
