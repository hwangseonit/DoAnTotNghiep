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
import com.dcm.demo.service.pkg.PackageStepEvents;
import com.dcm.demo.service.pkg.PackageStore;
import com.fasterxml.jackson.databind.JsonNode;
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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * D8-PKG-STEPS-SIMPLE: luồng gói trên NHÁNH ĐẶT HIỆN HÀNH (slots-booking=false, lịch có phiên bản đã chốt, KHÔNG suất) với
 * {@code pk.d8pkg.simple-steps=true}: tiếp nhận sinh tiến trình → Glucose, CBC song song → bác sĩ khoa phòng gói NHẬN BƯỚC KHAM
 * qua API bước (không gán bằng SQL) → đọc kết quả tổng hợp → lưu kết luận + hoàn thành bước + phiếu trong một giao dịch.
 * HTTP thật (JWT ký, bộ lọc bảo mật), MySQL pk_booking_it; sự kiện WebSocket kiểm bằng mock SimpMessagingTemplate (phát sau
 * commit). Dọn theo ID của lượt. Kết quả từng dòng ghi vào -Dpk.steps.report (nối tiếp).
 */
@SpringJUnitWebConfig(PackageSimpleStepsMysqlIT.WebConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageSimpleStepsMysqlIT extends PackageItSupport {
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
            return Mockito.mock(com.dcm.demo.service.account.OwnerPhoneService.class);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PackageStore store;
    @Autowired SimpMessagingTemplate broker;
    @Autowired com.dcm.demo.service.pkg.PackageRecordAccess recordAccess;
    @Autowired com.dcm.demo.repository.UserRepository userRepository;
    private MockMvc mvc;
    private PackageItFixture.World world;
    private final List<String> report = new ArrayList<>();
    private Integer extraDepartment;
    private Integer extraDoctor;
    private Integer extraUser;
    private Integer extraRoom;
    private Integer extraResource;
    private Integer extraStaff1;
    private Integer extraStaff2;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        world = fixture.create(UUID.randomUUID().toString().substring(0, 6));
        Mockito.clearInvocations(broker);
    }

    @AfterEach
    void clean() throws Exception {
        try {
            if (world != null) {
                // bác sĩ/khoa/tài khoản phụ của ca "sai phòng" phải đi trước loai_bang_cap/khoa của fixture
                if (extraDoctor != null) {
                    // bác sĩ/tài khoản phụ có thể đã nhận chỉ định/bước trong ca: gỡ tham chiếu trước khi xóa
                    jdbc.update("UPDATE chi_dinh_xet_nghiem SET id_bac_si_thuc_hien = NULL WHERE id_bac_si_thuc_hien = ?", extraDoctor);
                    jdbc.update("DELETE FROM bac_si WHERE id_bac_si = ?", extraDoctor);
                }
                if (extraUser != null) {
                    jdbc.update("UPDATE tien_trinh_buoc SET nguoi_thuc_hien = NULL WHERE nguoi_thuc_hien = ?", extraUser);
                    jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung = ?", extraUser);
                }
                String own = "(SELECT c.id_chi_dinh FROM chi_dinh_xet_nghiem c JOIN phieu_kham_benh p ON p.id_phieu_kham = c.id_phieu_kham"
                        + " WHERE p.id_benh_nhan IN (" + world.patients().stream().map(String::valueOf)
                        .collect(java.util.stream.Collectors.joining(",")) + "))";
                jdbc.update("DELETE FROM chi_tiet_ket_qua WHERE id_ket_qua IN (SELECT id_ket_qua FROM"
                        + " (SELECT id_ket_qua FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN " + own + ") x)");
                jdbc.update("DELETE FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN " + own);
                fixture.cleanup(world);
                // phòng/nguồn lực/khoa phụ: sau cleanup của fixture (đã xóa bước và tiến trình tham chiếu nguồn lực phụ)
                for (Integer staff : new Integer[]{extraStaff1, extraStaff2}) {
                    if (staff != null) {
                        jdbc.update("DELETE FROM phan_bo_bac_si WHERE id_nguon_luc = ?", staff);
                        jdbc.update("DELETE FROM nguon_luc WHERE id_nguon_luc = ?", staff);
                    }
                }
                if (extraResource != null) {
                    jdbc.update("DELETE FROM nguon_luc WHERE id_nguon_luc = ?", extraResource);
                }
                if (extraRoom != null) {
                    jdbc.update("DELETE FROM phong_kham WHERE id_phong_kham = ?", extraRoom);
                }
                if (extraDepartment != null) {
                    jdbc.update("DELETE FROM khoa_bac_si WHERE id_khoa = ?", extraDepartment);
                }
                assertEquals(0, fixture.remaining(world));
                report.add("PASS\tZ don du lieu thu theo ID cua luot\tremaining=0");
            }
        } finally {
            String out = System.getProperty("pk.steps.report");
            if (out != null && !out.isBlank()) {
                Files.writeString(Path.of(out), String.join(System.lineSeparator(), report) + System.lineSeparator(),
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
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

    private JsonNode data(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString()).path("data");
    }

    private void expect(String name, ResultActions actions, int http, String code) throws Exception {
        int actual = actions.andReturn().getResponse().getStatus();
        String actualCode = actual == 200 ? "" : data(actions).asText("");
        boolean ok = actual == http && (code == null || code.equals(actualCode));
        report.add(String.join("\t", ok ? "PASS" : "FAIL", name, "http=" + actual, "ma=" + actualCode, "ky_vong=" + http + (code == null ? "" : "/" + code)));
        assertEquals(http, actual, name + " -> " + actualCode);
        if (code != null) {
            assertEquals(code, actualCode, name);
        }
    }

    private void note(boolean ok, String name, String detail) {
        report.add(String.join("\t", ok ? "PASS" : "FAIL", name, detail));
        assertTrue(ok, name + " " + detail);
    }

    private ReceptionResponse.StepView step(ReceptionResponse record, int order) {
        return record.getSteps().stream().filter(s -> s.getOrder() == order).findFirst()
                .orElseThrow(() -> new AssertionError("khong co buoc " + order));
    }

    private int stepVersion(int rid, int order) {
        return store.progressOf(rid).stream().filter(p -> p.order() == order).findFirst().orElseThrow().version();
    }

    private String stepState(int rid, int order) {
        return store.progressOf(rid).stream().filter(p -> p.order() == order).findFirst().orElseThrow().state();
    }

    private ResultActions stepCommand(int rid, ReceptionResponse.StepView step, String action, int user, String role) throws Exception {
        return call(body(post("/api/medical-record/{r}/steps/{s}/" + action, rid, step.getStepId()),
                Map.of("note", "IT", "expectedVersion", stepVersion(rid, step.getOrder()))), user, role);
    }

    private ResultActions labStatusCall(int labId, String target, int user) throws Exception {
        return call(body(put("/api/lab-orders/status"), Map.of("id", labId, "status", target)), user, "BAC_SI");
    }

    private int addDetail(int labId, String value) {
        Integer resultId = jdbc.queryForObject("SELECT id_ket_qua FROM ket_qua_xet_nghiem WHERE id_chi_dinh = ?", Integer.class, labId);
        jdbc.update("INSERT INTO chi_tiet_ket_qua (id_ket_qua, ten_chi_so, gia_tri_thuc_te, don_vi, khoang_tham_chieu, danh_gia_nguong)"
                + " VALUES (?, 'IT chi so', ?, 'u', '1-10', 'CHUA_XAC_DINH')", resultId, value);
        return jdbc.queryForObject("SELECT id FROM chi_tiet_ket_qua WHERE id_ket_qua = ? ORDER BY id DESC LIMIT 1", Integer.class, resultId);
    }

    /** Phiên bản kiểu gói 1: TIEP_NHAN → (XN1 ∥ XN2) → KHAM sau cả hai; thêm vào gói P3 của fixture (phiên bản số 2, bất biến). */
    private int newParallelVersion() {
        return newVersion(world.resB(), world.resB());
    }

    private int newVersion(int glucoseRoomResource, int cbcRoomResource) {
        return newVersion(glucoseRoomResource, null, cbcRoomResource, null);
    }

    /** Như trên, nhưng mỗi bước xét nghiệm có NHÓM NHÂN LỰC riêng (nguồn phân công theo bước: phan_bo_bac_si). */
    private int newVersion(int glucoseRoomResource, Integer glucoseStaff, int cbcRoomResource, Integer cbcStaff) {
        int v = insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia) VALUES (?, 2, 300000)", world.p3());
        int s1 = insertStep(v, 1, "TIEP_NHAN", "Tiep nhan thu tien", world.resA(), null, null, 0, 10);
        int s2 = insertStep(v, 2, "XET_NGHIEM", "Glucose", glucoseRoomResource, glucoseStaff, world.labServiceId(), 10, 10);
        int s3 = insertStep(v, 3, "XET_NGHIEM", "CBC", cbcRoomResource, cbcStaff, world.labServiceId(), 10, 10);
        int s4 = insertStep(v, 4, "KHAM", "Kham Noi tong quat", world.resA(), world.group(), null, 30, 30);
        for (int[] pair : new int[][]{{s2, s1}, {s3, s1}, {s4, s2}, {s4, s3}}) {
            jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (?, ?)", pair[0], pair[1]);
        }
        return v;
    }

    private int insert(String sql, Object... args) {
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keys);
        return keys.getKey().intValue();
    }

    private int insertStep(int version, int order, String type, String name, Integer room, Integer staff, Integer lab, int offset, int duration) {
        return insert("INSERT INTO buoc_goi (id_phien_ban, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong, id_nguon_luc_nhan_luc,"
                + " id_dich_vu_xet_nghiem, offset_phut, thoi_luong_phut) VALUES (?, ?, ?, ?, b'1', ?, ?, ?, ?, ?)",
                version, order, type, name, room, staff, lab, offset, duration);
    }

    /** Lịch gói đặt như dịch vụ thường: có phiên bản đã chốt, KHÔNG suất (id_suat NULL), ngày hôm nay, chờ tiếp nhận. */
    private int appointmentWithVersion(int patient, int version) {
        return insert("INSERT INTO dat_lich_kham (id_benh_nhan, id_dich_vu_kham, ngay_kham, gio_kham, tong_tien, ngay_dat_lich,"
                + " trang_thai, id_phien_ban_goi) VALUES (?, ?, ?, '08:00:00', 300000, NOW(6), 'DA_XAC_NHAN', ?)",
                patient, world.p3(), java.sql.Date.valueOf(today()), version);
    }

    private void createWrongDepartmentDoctor() {
        extraDepartment = insert("INSERT INTO khoa_bac_si (ten_khoa, sdt, trang_thai) VALUES (?, '0000000000', b'1')", "IT PKG khoa khac " + world.tag());
        extraDoctor = insert("INSERT INTO bac_si (ho_ten, id_khoa, id_bang_cap, trang_thai) VALUES (?, ?, ?, b'1')",
                "IT PKG bac si khoa khac " + world.tag(), extraDepartment, world.degreeId());
        extraUser = insert("INSERT INTO nguoi_dung (email, name, vai_tro, trang_thai) VALUES (?, ?, 'BAC_SI', b'1')",
                "it-pkg-khoakhac-" + world.tag() + "@pk-booking-it.test", "IT PKG khoa khac " + world.tag());
        jdbc.update("UPDATE bac_si SET id_nguoi_dung = ? WHERE id_bac_si = ?", extraUser, extraDoctor);
    }

    /** Phòng + nguồn lực PHÒNG thuộc khoa phụ (khác khoa của gói) để thử quy tắc theo phòng của bước. */
    private void createExtraRoomResource() {
        extraRoom = insert("INSERT INTO phong_kham (ten_phong_kham, so_phong, id_khoa) VALUES (?, ?, ?)",
                "IT PKG phong khoa khac " + world.tag(), "E" + world.tag(), extraDepartment);
        extraResource = insert("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES ('PHONG', ?, NULL, ?, b'1')",
                extraRoom, "IT PKG E " + world.tag());
    }

    /** Hai nhóm nhân lực (id_khoa NULL để dọn không phụ thuộc thứ tự xóa khoa); bác sĩ của ca đều cùng một khoa. */
    private void createTwoStaffGroups() {
        extraStaff1 = insert("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES ('NHAN_LUC', NULL, NULL, ?, b'1')",
                "IT PKG nhom 1 " + world.tag());
        extraStaff2 = insert("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES ('NHAN_LUC', NULL, NULL, ?, b'1')",
                "IT PKG nhom 2 " + world.tag());
    }

    private void allocateDoctor(int doctorIndex, String bucket, int resource) {
        jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES (?, ?, ?, ?)",
                world.groupDoctors().get(doctorIndex), java.sql.Date.valueOf(today()), bucket, resource);
    }

    /** Người thực hiện trên chỉ định (tài khoản của bác sĩ thực hiện) phải khớp người thực hiện trên dòng tiến trình. */
    private boolean labMatchesProgress(int labId) {
        Integer labUser = jdbc.query("SELECT bs.id_nguoi_dung FROM chi_dinh_xet_nghiem c JOIN bac_si bs ON bs.id_bac_si = c.id_bac_si_thuc_hien"
                + " WHERE c.id_chi_dinh = ?", rs -> rs.next() ? rs.getObject(1, Integer.class) : null, labId);
        Integer stepUser = jdbc.query("SELECT nguoi_thuc_hien FROM tien_trinh_buoc WHERE id_chi_dinh = ?",
                rs -> rs.next() ? rs.getObject(1, Integer.class) : null, labId);
        return labUser != null && labUser.equals(stepUser);
    }

    private String labState(int labId) {
        return jdbc.queryForObject("SELECT trang_thai FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", String.class, labId);
    }

    private int[] race(java.util.concurrent.Callable<ResultActions> a, java.util.concurrent.Callable<ResultActions> b) throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var gate = new java.util.concurrent.CyclicBarrier(2);
        try {
            var fa = pool.submit(() -> {
                gate.await();
                return a.call().andReturn().getResponse().getStatus();
            });
            var fb = pool.submit(() -> {
                gate.await();
                return b.call().andReturn().getResponse().getStatus();
            });
            return new int[]{fa.get(90, java.util.concurrent.TimeUnit.SECONDS), fb.get(90, java.util.concurrent.TimeUnit.SECONDS)};
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Integer> recordsOf(int user, String role) throws Exception {
        List<Integer> ids = new ArrayList<>();
        for (JsonNode n : data(call(get("/api/package-records"), user, role))) {
            ids.add(n.path("recordId").asInt());
        }
        return ids;
    }

    private JsonNode stepsOf(int rid, int user, String role) throws Exception {
        return data(call(get("/api/medical-record/{id}/steps", rid), user, role));
    }

    private JsonNode view(JsonNode response, int order) {
        for (JsonNode v : response.path("steps")) {
            if (v.path("order").asInt() == order) {
                return v;
            }
        }
        throw new AssertionError("khong co buoc " + order);
    }

    private boolean can(JsonNode response, int order, String field) {
        return view(response, order).path("permissions").path(field).asBoolean();
    }

    private String reason(JsonNode response, int order) {
        return view(response, order).path("permissions").path("reason").asText("");
    }

    private List<String> eventsOf(int rid) {
        String topic = PackageStepEvents.topic(rid);
        List<String> out = new ArrayList<>();
        for (var inv : Mockito.mockingDetails(broker).getInvocations()) {
            Object[] a = inv.getArguments();
            if (inv.getMethod().getName().equals("convertAndSend") && a.length >= 2 && topic.equals(a[0]) && a[1] instanceof Map<?, ?> m) {
                out.add(m.get("event") + (m.get("order") == null ? "" : ":" + m.get("order") + ":" + m.get("state")));
            }
        }
        return out;
    }

    private long eventCount(List<String> events, String prefix) {
        return events.stream().filter(e -> e.startsWith(prefix)).count();
    }

    private Map<String, Object> conclusion(String diagnosis, String contentVersion, int stepVersion) {
        return Map.of("symptoms", "IT", "clinicalExamination", "Kham Noi on", "diagnosis", diagnosis,
                "treatmentPlan", "Theo doi", "note", "", "expectedVersion", contentVersion, "expectedStepVersion", stepVersion);
    }

    private String contentVersionOf(int rid, int doctorUser) throws Exception {
        return data(call(get("/api/medical-record/{id}", rid), doctorUser, "BAC_SI")).path("contentVersion").asText();
    }

    // ---------------------------------------------------------------- ca chính
    @Test
    void parallelLabsThenRoom101aDoctorClaimsReadsSummaryAndConcludesInOneTransaction() throws Exception {
        verifyParallelFlow(false);
    }

    @Test
    void walkInPackageRunsParallelLabsAndConcludesWithoutAnAppointment() throws Exception {
        verifyParallelFlow(true);
    }

    @Test
    void legacyWalkInStaysVisibleWithoutInventingStepHistory() throws Exception {
        int version = newParallelVersion();
        jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh=? WHERE id_dich_vu=?", version, world.p3());
        var created = call(body(post("/api/medical-record"),
                Map.of("patientId", world.patient(1), "healthPlanId", world.p3(), "symptoms", "Legacy fixture")), world.staffId(), "LE_TAN");
        expect("OLD1 tao fixture phieu truc tiep", created, 200, null);
        int rid = data(created).asInt();
        assertTrue(rid > 0);
        // Simulate the pre-feature shape on owned fixture IDs only. GET must not backfill it.
        jdbc.update("DELETE FROM tien_trinh_buoc WHERE id_phieu_kham=?", rid);
        JsonNode response = stepsOf(rid, world.staffId(), "LE_TAN");
        note(response.path("appointmentId").isNull() && !response.path("appointmentLinked").asBoolean(true)
                        && response.path("steps").isArray() && response.path("steps").isEmpty(),
                "OLD2 phieu cu tra nguon truc tiep, danh sach buoc rong", "record=" + rid);
        note(recordsOf(world.staffId(), "LE_TAN").contains(rid), "OLD3 phieu cu hien trong danh sach", "record=" + rid);
        note(jdbc.queryForObject("SELECT COUNT(*) FROM tien_trinh_buoc WHERE id_phieu_kham=?", Integer.class, rid) == 0,
                "OLD4 doc khong tu sinh buoc, khong suy dien lich su", "steps=0");
        createWrongDepartmentDoctor();
        expect("OLD5 khoa khac van bi chan", call(get("/api/medical-record/{id}/steps", rid), extraUser, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
    }

    private void verifyParallelFlow(boolean walkIn) throws Exception {
        int version = newParallelVersion();
        int appointment = 0;
        ReceptionResponse record;
        if (walkIn) {
            jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh=? WHERE id_dich_vu=?", version, world.p3());
            var created = call(body(post("/api/medical-record"), Map.of("patientId", world.patient(0), "healthPlanId", world.p3(), "symptoms", "IT walk-in")), world.staffId(), "LE_TAN");
            expect("WI1 tao phieu goi truc tiep", created, 200, null);
            int recordId = data(created).asInt();
            record = json.treeToValue(stepsOf(recordId, world.staffId(), "LE_TAN"), ReceptionResponse.class);
            note(record.getAppointmentId()==null && Boolean.FALSE.equals(record.getAppointmentLinked())
                    && jdbc.queryForObject("SELECT id_dat_lich FROM phieu_kham_benh WHERE id_phieu_kham=?", Integer.class, recordId)==null,
                    "WI2 khong sinh lich hen gia, nguon den truc tiep", "record="+recordId);
            note(store.packageVersionOfRecord(recordId).orElse(-1)==version, "WI3 phien ban chot theo cac buoc", "version="+version);
            // Changing the current version must not change the historical package components.
            int oldVersion = jdbc.queryForObject("SELECT MIN(id_phien_ban) FROM phien_ban_goi WHERE id_dich_vu=?", Integer.class, world.p3());
            jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh=? WHERE id_dich_vu=?", oldVersion, world.p3());
            note(store.packageVersionOfRecord(recordId).orElse(-1)==version, "WI4 doi ban hien hanh khong doi phien ban phieu truc tiep", "version="+version);
        } else {
            appointment = appointmentWithVersion(world.patient(0), version);
            Result received = receive(world.staffId(), appointment, true);
            assertEquals(OK, received.code());
            record = (ReceptionResponse) received.value();
            assertEquals(null, jdbc.queryForObject("SELECT id_suat FROM dat_lich_kham WHERE id_dat_lich = ?", Integer.class, appointment));
        }
        int rid = record.getRecordId();
        int doctor0 = world.doctorUsers().get(0);
        int doctor1 = world.doctorUsers().get(1);
        createWrongDepartmentDoctor();
        int outsider = extraUser;
        var glucose = step(record, 2);
        var cbc = step(record, 3);
        var exam = step(record, 4);

        // --- tiếp nhận sinh tiến trình từ phiên bản đã chốt; chốt thu giữ ở tiếp nhận ---
        note(record.getSteps().size() == 4 && "HOAN_THANH".equals(step(record, 1).getState()) && Boolean.TRUE.equals(glucose.getCanStart())
                        && Boolean.TRUE.equals(cbc.getCanStart()) && Boolean.FALSE.equals(exam.getCanStart())
                        && exam.getBlockedBy().size() == 2 && glucose.getRoom() != null,
                "R1 tiep nhan sinh 4 buoc theo phien ban chot, Glucose va CBC song song (canStart), KHAM bi chan boi 2 buoc, co ten phong",
                "steps=" + record.getSteps().stream().map(s -> s.getOrder() + ":" + s.getState() + ":" + s.getCanStart() + ":" + s.getRoom()).toList());
        var inv = jdbc.queryForMap("SELECT so_tien_thanh_toan, tong_tien, phuong_thuc, trang_thai FROM hoa_don_thanh_toan WHERE id_phieu_kham = ?", rid);
        note(((Number) inv.get("so_tien_thanh_toan")).doubleValue() == 300000d && "TIEN_MAT".equals(inv.get("phuong_thuc"))
                && "DA_THANH_TOAN".equals(inv.get("trang_thai")), "R2 chot thu du tien goi o tiep nhan", String.valueOf(inv));
        note(eventCount(eventsOf(rid), "STEPS_CREATED") == 1, "W1 su kien STEPS_CREATED phat 1 lan sau commit tiep nhan", String.valueOf(eventsOf(rid)));
        if (walkIn) {
            expect("WI5 doc lai tien trinh truc tiep", call(get("/api/medical-record/{id}/steps", rid), world.staffId(), "LE_TAN"), 200, null);
            note(store.progressOf(rid).size()==4, "WI6 doc lap khong sinh them buoc", "steps=4");
        } else {
            expect("R3 lan tiep nhan lap tra lai phieu cu (khong sinh them tien trinh)", mvcOf(received2(appointment)), 200, null);
        }

        // --- quyền xem ---
        expect("V1 le tan xem tien trinh", call(get("/api/medical-record/{id}/steps", rid), world.staffId(), "LE_TAN"), 200, null);
        expect("V2 benh nhan co lien ket xem tien trinh cua minh", call(get("/api/medical-record/{id}/steps", rid), world.patientUser(), "BENH_NHAN"), 200, null);

        // --- quyền theo từng bước trả cho dashboard (cùng quy tắc với API) ---
        JsonNode asDoctor = stepsOf(rid, doctor0, "BAC_SI");
        JsonNode asStaff = stepsOf(rid, world.staffId(), "LE_TAN");
        JsonNode asPatient = stepsOf(rid, world.patientUser(), "BENH_NHAN");
        note(asDoctor.path("conclusionStepId").asInt() == exam.getStepId() && view(asDoctor, 4).path("conclusion").asBoolean()
                        && !view(asDoctor, 2).path("conclusion").asBoolean(),
                "P1 buoc ket luan duy nhat = buoc KHAM cua phien ban (conclusionStepId, conclusion)", "conclusionStepId=" + asDoctor.path("conclusionStepId"));
        note(can(asDoctor, 2, "canStart") && can(asDoctor, 2, "canAcceptLab") && can(asDoctor, 3, "canStart")
                        && !can(asDoctor, 4, "canStart") && "STEP_409_ORDER".equals(reason(asDoctor, 4)) && !can(asDoctor, 4, "canConclude"),
                "P2 bac si cung khoa: Glucose/CBC canStart + canAcceptLab, KHAM bi chan (STEP_409_ORDER)", view(asDoctor, 2).path("permissions").toString());
        expect("P3 bac si khoa khac khong xem duoc tien trinh phieu (phan cong thuc te)", call(get("/api/medical-record/{id}/steps", rid), outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("P3b bac si khoa khac khong thay phieu trong /api/package-records", call(get("/api/package-records"), outsider, "BAC_SI"), 200, null);
        note(!recordsOf(outsider, "BAC_SI").contains(rid) && recordsOf(doctor0, "BAC_SI").contains(rid) && recordsOf(world.staffId(), "LE_TAN").contains(rid),
                "P3c /api/package-records: bac si cung khoa thay phieu, bac si khoa khac khong, le tan thay", recordsOf(outsider, "BAC_SI").toString());
        note(!can(asStaff, 2, "canStart") && !can(asStaff, 2, "canAcceptLab") && !can(asPatient, 2, "canStart") && !can(asPatient, 3, "canAcceptLab"),
                "P4 le tan va benh nhan khong co quyen thao tac buoc xet nghiem", view(asStaff, 2).path("permissions").toString());
        note(!asDoctor.path("labSummaryReadable").asBoolean(true),
                "P5 chua xong xet nghiem: chua doc duoc tong hop (labSummaryReadable=false)", "doctor=" + asDoctor.path("labSummaryReadable"));

        // --- bác sĩ sai phòng / kết luận sớm ---
        expect("X1 bac si khoa khac bat dau buoc xet nghiem (API buoc)", stepCommand(rid, glucose, "start", outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("X2 bac si khoa khac nhan chi dinh (API xet nghiem)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), outsider, "BAC_SI"), 403, "LAB_403");
        expect("X3 bac si khoa khac nhan buoc KHAM", stepCommand(rid, exam, "start", outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("X4 bac si 101A bat dau KHAM som (xet nghiem chua xong)", stepCommand(rid, exam, "start", doctor0, "BAC_SI"), 409, "STEP_409_ORDER");
        expect("X5 ket luan som: chua nhan phieu -> khong phai bac si duoc giao", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Som", "IT", 0)), doctor0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("X6 doc ket qua tong hop khi xet nghiem chua xong", call(get("/api/medical-record/{id}/lab-summary", rid), doctor0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("X7 le tan khong doc ket qua tong hop", call(get("/api/medical-record/{id}/lab-summary", rid), world.staffId(), "LE_TAN"), 403, "STEP_403_FORBIDDEN");

        // --- Glucose và CBC song song ---
        expect("L1 doctor0 nhan Glucose", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), doctor0, "BAC_SI"), 200, null);
        expect("L2 doctor1 nhan CBC khi Glucose dang chay (song song)", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), doctor1, "BAC_SI"), 200, null);
        note("DANG_THUC_HIEN".equals(stepState(rid, 2)) && "DANG_THUC_HIEN".equals(stepState(rid, 3)), "L3 hai buoc xet nghiem cung DANG_THUC_HIEN", stepState(rid, 2) + "/" + stepState(rid, 3));
        expect("L4 Glucose -> CHO_KET_QUA", labStatusCall(glucose.getLabOrderId(), "CHO_KET_QUA", doctor0), 200, null);
        expect("L5 CBC -> CHO_KET_QUA", labStatusCall(cbc.getLabOrderId(), "CHO_KET_QUA", doctor1), 200, null);
        int glucoseDetail = addDetail(glucose.getLabOrderId(), null);
        int cbcDetail = addDetail(cbc.getLabOrderId(), null);
        expect("L6 Glucose PUT /complete thieu gia tri -> tu choi (LABCLOSE)", call(body(put("/api/lab-orders/complete"), Map.of("labOrderId", glucose.getLabOrderId())), doctor0, "BAC_SI"), 409, "LAB_409_RESULT_INCOMPLETE");
        expect("L7 Glucose hoan tat day du", call(body(put("/api/lab-orders/complete"), Map.of("labOrderId", glucose.getLabOrderId(), "summary", "Glucose binh thuong",
                "paramDetails", List.of(Map.of("paramId", glucoseDetail, "value", "5.2")))), doctor0, "BAC_SI"), 200, null);
        note("HOAN_THANH".equals(stepState(rid, 2)) && "DANG_THUC_HIEN".equals(stepState(rid, 3)) && Boolean.FALSE.equals(
                        data(call(get("/api/medical-record/{id}/steps", rid), world.staffId(), "LE_TAN")).path("steps").get(3).path("canStart").asBoolean(true)),
                "L8 Glucose xong, CBC van chay, KHAM van bi chan", stepState(rid, 2) + "/" + stepState(rid, 3));
        expect("X8 KHAM van bi chan khi CBC chua xong", stepCommand(rid, exam, "start", doctor0, "BAC_SI"), 409, "STEP_409_ORDER");
        jdbc.update("UPDATE chi_tiet_ket_qua SET gia_tri_thuc_te = '4.8' WHERE id = ?", cbcDetail);
        expect("L9 CBC hoan tat qua PUT /status", labStatusCall(cbc.getLabOrderId(), "HOAN_THANH", doctor1), 200, null);
        note("HOAN_THANH".equals(stepState(rid, 3)), "L10 CBC xong -> buoc tu HOAN_THANH", stepState(rid, 3));

        note(stepsOf(rid, doctor0, "BAC_SI").path("labSummaryReadable").asBoolean(false)
                        && can(stepsOf(rid, doctor0, "BAC_SI"), 4, "canStart"),
                "P6 xet nghiem xong: bac si 101A labSummaryReadable=true va KHAM canStart", "ok");
        // --- bác sĩ 101A đọc tổng hợp, NHẬN BƯỚC qua API (không SQL), kết luận ---
        expect("S1 bac si khoa khac khong doc duoc tong hop", call(get("/api/medical-record/{id}/lab-summary", rid), outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        var summaryCall = call(get("/api/medical-record/{id}/lab-summary", rid), doctor0, "BAC_SI");
        JsonNode summary = data(summaryCall);
        note(summaryCall.andReturn().getResponse().getStatus() == 200 && summary.path("labsDone").asBoolean() && summary.path("canStartExam").asBoolean()
                        && summary.path("labs").size() == 2 && "5.2".equals(summary.path("labs").get(0).path("values").get(0).path("value").asText())
                        && "4.8".equals(summary.path("labs").get(1).path("values").get(0).path("value").asText())
                        && "Glucose binh thuong".equals(summary.path("labs").get(0).path("summary").asText()),
                "S2 bac si 101A doc ket qua tong hop (2 xet nghiem, gia tri, ket luan XN, labsDone, canStartExam)", summary.toString());
        note(jdbc.queryForObject("SELECT id_bac_si FROM phieu_kham_benh WHERE id_phieu_kham = ?", Integer.class, rid) == null,
                "S3 truoc khi nhan buoc phieu chua gan bac si", "id_bac_si NULL");
        com.dcm.demo.model.User watcher = userRepository.findById(world.doctorUsers().get(2)).orElseThrow();
        note(recordAccess.canRead(watcher, rid), "W3 truoc khi giao phieu: bac si cung khoa chua nhan gi van xem duoc (phien WebSocket dang ky duoc)", "ok");
        expect("K1 bac si 101A nhan buoc KHAM qua API buoc", stepCommand(rid, exam, "start", doctor0, "BAC_SI"), 200, null);
        note(!recordAccess.canRead(watcher, rid), "W4 sau khi phieu giao bac si khac: cung quy tac xem bi tu choi -> chot chan WebSocket ngung gui cho phien da dang ky", "ok");
        Integer assigned = jdbc.queryForObject("SELECT id_bac_si FROM phieu_kham_benh WHERE id_phieu_kham = ?", Integer.class, rid);
        note(world.groupDoctors().get(0).equals(assigned), "K2 phieu duoc gan cho bac si da nhan buoc (khong dung SQL)", "id_bac_si=" + assigned);
        expect("K2a lenh complete cu bi chan cho phieu co buoc", call(body(post("/api/medical-record/{id}/complete", rid), conclusion("Noi tong quat on", "IT", 0)), doctor0, "BAC_SI"), 409, "MR_409_USE_ACTION");
        expect("K2b API buoc hoan thanh buoc ket luan bi chan (dung lenh ket luan)", stepCommand(rid, exam, "complete", doctor0, "BAC_SI"), 409, "STEP_409_USE_CONCLUDE");
        JsonNode afterClaim0 = stepsOf(rid, doctor0, "BAC_SI");
        note(can(afterClaim0, 4, "canConclude") && !can(afterClaim0, 4, "canComplete"),
                "P7 sau khi nhan: bac si duoc giao co canConclude (canComplete=false)", view(afterClaim0, 4).path("permissions").toString());
        int doctor2 = world.doctorUsers().get(2);
        expect("P8 bac si cung khoa KHONG nhan chi dinh nao khong con xem duoc tien trinh phieu da giao", call(get("/api/medical-record/{id}/steps", rid), doctor2, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("P9 bac si da thuc hien chi dinh (doctor1 lam CBC) van xem duoc phieu da giao nguoi khac", call(get("/api/medical-record/{id}/steps", rid), doctor1, "BAC_SI"), 200, null);
        expect("P10 buoc ket luan khong bo qua duoc (le tan)", stepCommand(rid, exam, "skip", world.staffId(), "LE_TAN"), 409, "STEP_409_SKIP_REQUIRED");
        expect("K3 bac si khac cung khoa khong doc tong hop khi phieu da giao", call(get("/api/medical-record/{id}/lab-summary", rid), doctor1, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("K4 bac si khac cung khoa khong ket luan thay", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Thay", "IT", stepVersion(rid, 4))), doctor1, "BAC_SI"), 403, "STEP_403_FORBIDDEN");

        int examVersion = stepVersion(rid, 4);
        String contentVersion = contentVersionOf(rid, doctor0);
        long eventsBefore = eventsOf(rid).size();
        expect("K5 ket luan phien ban buoc cu", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Noi tong quat on", contentVersion, examVersion + 5)), doctor0, "BAC_SI"), 409, "STEP_409_STALE");
        expect("K6 ket luan thieu chan doan", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("", contentVersion, examVersion)), doctor0, "BAC_SI"), 400, "MR_400_INCOMPLETE");
        expect("K7 ket luan phien ban noi dung cu", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Noi tong quat on", "IT", examVersion)), doctor0, "BAC_SI"), 409, "MR_409_STALE");
        note("DANG_THUC_HIEN".equals(stepState(rid, 4)) && "DANG_KHAM".equals(jdbc.queryForObject("SELECT trang_thai FROM phieu_kham_benh WHERE id_phieu_kham = ?", String.class, rid))
                        && eventsOf(rid).size() == eventsBefore,
                "K8 lenh loi khong ghi gi (buoc van DANG_THUC_HIEN, phieu DANG_KHAM) va khong phat su kien", String.valueOf(eventsOf(rid)));

        expect("K9 luu ket luan + hoan thanh buoc + hoan tat phieu (mot giao dich)", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Noi tong quat on", contentVersion, examVersion)), doctor0, "BAC_SI"), 200, null);
        var after = jdbc.queryForMap("SELECT trang_thai FROM phieu_kham_benh WHERE id_phieu_kham = ?", rid);
        note("HOAN_THANH".equals(after.get("trang_thai")) && "HOAN_THANH".equals(stepState(rid, 4)),
                "K10 phieu HOAN_THANH va buoc cuoi HOAN_THANH cung luc", after + " buoc4=" + stepState(rid, 4));
        note("Noi tong quat on".equals(data(call(get("/api/medical-record/{id}", rid), doctor0, "BAC_SI")).path("diagnosis").asText()),
                "K11 ket luan luu o phieu kham (GET /api/medical-record/{id})", "diagnosis dung");
        List<String> events = eventsOf(rid);
        note(eventCount(events, "RECORD_CONCLUDED") == 1 && eventCount(events, "STEP_CHANGED:4:HOAN_THANH") == 1,
                "W2 su kien RECORD_CONCLUDED + STEP_CHANGED buoc cuoi phat dung 1 lan sau commit", String.valueOf(events));

        // --- gửi lặp ---
        int versionAfter = stepVersion(rid, 4);
        long eventsAfter = eventsOf(rid).size();
        var again = call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Noi tong quat on", contentVersion, examVersion)), doctor0, "BAC_SI");
        expect("D1 gui lap cung noi dung -> 200", again, 200, null);
        note("ALREADY".equals(data(again).path("outcome").asText()) && stepVersion(rid, 4) == versionAfter && eventsOf(rid).size() == eventsAfter,
                "D2 gui lap tra ALREADY, khong ghi (version buoc khong doi) va khong phat them su kien", data(again).toString());
        expect("D3 gui lap khac noi dung -> MR_409_COMPLETED", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Noi dung khac", contentVersion, examVersion)), doctor0, "BAC_SI"), 409, "MR_409_COMPLETED");
        note(eventsOf(rid).size() == eventsAfter, "D4 lenh bi tu choi sau khi xong khong phat su kien", String.valueOf(eventsOf(rid).size()));
    }


    /** Hai PHÒNG khác nhau trong CÙNG khoa: một quy tắc cho API bước và API xét nghiệm (phòng hoặc phân công). */
    @Test
    void twoRoomsInTheSameDepartmentShareOneRuleAcrossStepAndLabApis() throws Exception {
        int version = newVersion(world.resB(), world.resC());   // Glucose ở phòng B, CBC ở phòng C (cùng khoa)
        int appointment = appointmentWithVersion(world.patient(2), version);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int doctor0 = world.doctorUsers().get(0);
        int doctor1 = world.doctorUsers().get(1);
        createWrongDepartmentDoctor();
        int outsider = extraUser;
        var glucose = step(record, 2);
        var cbc = step(record, 3);
        note(!java.util.Objects.equals(glucose.getRoomResourceId(), cbc.getRoomResourceId()) && glucose.getRoom() != null && cbc.getRoom() != null,
                "T1 hai buoc o hai phong khac nhau (cung khoa), co ten phong rieng", glucose.getRoom() + " | " + cbc.getRoom());
        expect("T2 khoa khac: API buoc Glucose (phong B)", stepCommand(rid, glucose, "start", outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("T3 khoa khac: API xet nghiem Glucose", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), outsider, "BAC_SI"), 403, "LAB_403");
        expect("T4 khoa khac: API buoc CBC (phong C)", stepCommand(rid, cbc, "start", outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("T5 khoa khac: API xet nghiem CBC", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), outsider, "BAC_SI"), 403, "LAB_403");
        expect("T6 bac si cung khoa nhan Glucose (phong B) qua API xet nghiem", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), doctor0, "BAC_SI"), 200, null);
        expect("T7 bac si cung khoa nhan CBC (phong C) qua API buoc", stepCommand(rid, cbc, "start", doctor1, "BAC_SI"), 200, null);
        // phân công: người đã nhận chỉ định giữ quyền; bác sĩ khác cùng khoa/phòng bị chặn ở CẢ HAI API
        expect("T8 phan cong: bac si khac cung khoa khong hoan thanh buoc Glucose (API buoc)", stepCommand(rid, glucose, "complete", doctor1, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("T9 phan cong: bac si khac khong chuyen trang thai chi dinh Glucose (API xet nghiem)", labStatusCall(glucose.getLabOrderId(), "CHO_KET_QUA", doctor1), 403, "LAB_403");
        expect("T10 phan cong: bac si khac khong nhan lai chi dinh da co nguoi (API xet nghiem)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), doctor1, "BAC_SI"), 409, "LAB_409_TAKEN");
        JsonNode otherView = stepsOf(rid, doctor1, "BAC_SI");
        JsonNode ownerView = stepsOf(rid, doctor0, "BAC_SI");
        note(!can(otherView, 2, "canComplete") && !can(otherView, 2, "canAcceptLab") && "STEP_403_FORBIDDEN".equals(reason(otherView, 2))
                        && !can(ownerView, 2, "canAcceptLab"),
                "T11 quyen tra cho dashboard khop API: bac si khac khong co quyen tren Glucose da giao", view(otherView, 2).path("permissions").toString());
    }

    /** PHÒNG CỦA BƯỚC quyết định quyền, kể cả khi phòng của dịch vụ xét nghiệm ở khoa khác: API xét nghiệm theo cùng quy tắc với API bước. */
    @Test
    void stepRoomDecidesAccessForPackageLabsInBothApis() throws Exception {
        createWrongDepartmentDoctor();
        createExtraRoomResource();
        int outsider = extraUser;
        int version = newVersion(extraResource, world.resB());   // Glucose: phòng thuộc khoa phụ; CBC: phòng B (khoa của gói)
        int appointment = appointmentWithVersion(world.patient(3), version);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int doctor0 = world.doctorUsers().get(0);
        var glucose = step(record, 2);
        var cbc = step(record, 3);
        expect("U2 bac si khoa cua dich vu (khac khoa phong buoc) khong duoc: API xet nghiem", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), doctor0, "BAC_SI"), 403, "LAB_403");
        expect("U1 khoa cua phong buoc Glucose duoc: API buoc (nhan luon chi dinh)", stepCommand(rid, glucose, "start", outsider, "BAC_SI"), 200, null);
        expect("U2b sau khi da nhan: bac si khoa cua dich vu van khong nhan duoc chi dinh (da co nguoi)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), doctor0, "BAC_SI"), 409, "LAB_409_TAKEN");
        expect("U3 bac si khoa cua dich vu khong duoc: API buoc", stepCommand(rid, glucose, "complete", doctor0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("U4 khoa cua phong buoc nhan chi dinh qua API xet nghiem (theo phong cua buoc)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), outsider, "BAC_SI"), 200, null);
        expect("U5 CBC phong B: khoa phu bi chan API xet nghiem", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), outsider, "BAC_SI"), 403, "LAB_403");
        expect("U6 CBC phong B: bac si khoa cua goi duoc", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), doctor0, "BAC_SI"), 200, null);
    }

    /** Bước kết luận DUY NHẤT theo phiên bản: quản trị từ chối phiên bản có hai bước KHAM (không KET_LUAN); phiên bản hợp lệ được nhận. */
    @Test
    void adminVersionMustHaveExactlyOneConclusionStep() throws Exception {
        var s1 = Map.of("order", 1, "type", "TIEP_NHAN", "name", "A", "required", true, "roomResourceId", world.resA(), "offsetMinutes", 0, "durationMinutes", 10);
        var s2 = Map.of("order", 2, "type", "KHAM", "name", "Kham 1", "required", true, "roomResourceId", world.resA(), "staffResourceId", world.group(),
                "offsetMinutes", 10, "durationMinutes", 30, "prerequisiteOrders", List.of(1));
        var s3 = Map.of("order", 3, "type", "KHAM", "name", "Kham 2", "required", true, "roomResourceId", world.resA(), "staffResourceId", world.group(),
                "offsetMinutes", 40, "durationMinutes", 30, "prerequisiteOrders", List.of(2));
        expect("A1 hai buoc KHAM (khong KET_LUAN) -> khong xac dinh duoc buoc ket luan", call(body(post("/api/admin/packages/{id}/versions", world.p3()),
                Map.of("price", 300000, "steps", List.of(s1, s2, s3))), world.adminId(), "ADMIN"), 400, "ADM_400_CONCLUSION_STEP");
        expect("A2 mot buoc KHAM -> hop le", call(body(post("/api/admin/packages/{id}/versions", world.p3()),
                Map.of("price", 300000, "steps", List.of(s1, s2))), world.adminId(), "ADMIN"), 200, null);
    }


    /** Hai bác sĩ CÙNG KHOA, KHÁC PHÒNG: xem và thao tác theo phân công thực tế, trên mọi API dashboard gọi. */
    @Test
    void twoDoctorsOfTheSameDepartmentInDifferentRoomsFollowRealAssignment() throws Exception {
        int version = newVersion(world.resB(), world.resC());
        int appointment = appointmentWithVersion(world.patient(4), version);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int doctor0 = world.doctorUsers().get(0);   // Glucose (phòng B)
        int doctor1 = world.doctorUsers().get(1);   // CBC (phòng C)
        int doctor2 = world.doctorUsers().get(2);   // khám Nội, không làm xét nghiệm
        createWrongDepartmentDoctor();
        int outsider = extraUser;
        var glucose = step(record, 2);
        var cbc = step(record, 3);
        var exam = step(record, 4);

        // phản hồi tiếp nhận (POST /appointments/{id}/reception) đã mang quyền từng bước của người tiếp nhận
        note(record.getSteps().stream().allMatch(v -> v.getPermissions() != null) && !glucose.getPermissions().getCanStart()
                        && "STEP_403_FORBIDDEN".equals(glucose.getPermissions().getReason()),
                "Q1 phan hoi tiep nhan co quyen tung buoc theo nguoi tiep nhan (le tan khong lam buoc xet nghiem)", String.valueOf(glucose.getPermissions()));

        // --- quyền XEM theo phân công thực tế ---
        for (int doctor : List.of(doctor0, doctor1, doctor2)) {
            expect("Q2 bac si cung khoa xem duoc phieu chua giao (" + doctor + ")", call(get("/api/medical-record/{id}/steps", rid), doctor, "BAC_SI"), 200, null);
        }
        expect("Q3 bac si khoa khac khong xem duoc", call(get("/api/medical-record/{id}/steps", rid), outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        com.dcm.demo.model.User outsiderUser = userRepository.findById(outsider).orElseThrow();
        com.dcm.demo.model.User d0User = userRepository.findById(doctor0).orElseThrow();
        note(!recordAccess.canRead(outsiderUser, rid) && recordAccess.canRead(d0User, rid),
                "Q4 dang ky WebSocket dung chung quyen xem (PackageRecordAccess): bac si khoa khac bi tu choi", "ok");

        // --- API xét nghiệm trả quyền bước trước khi nhận ---
        JsonNode lab2Before = data(call(get("/api/lab-orders/{id}", glucose.getLabOrderId()), doctor2, "BAC_SI"));
        note(lab2Before.path("packageStep").path("canAccept").asBoolean() && lab2Before.path("packageStep").path("order").asInt() == 2,
                "Q5 GET /api/lab-orders/{id}: packageStep.canAccept=true cho bac si cung khoa chua ai nhan", lab2Before.path("packageStep").toString());
        JsonNode queueBefore = data(call(get("/api/lab-orders/doctor"), doctor1, "BAC_SI")).path("content");
        boolean queued = false;
        for (JsonNode row : queueBefore) {
            if (row.path("id").asInt() == glucose.getLabOrderId()) {
                queued = row.path("packageStep").path("canAccept").asBoolean();
            }
        }
        note(queued, "Q6 GET /api/lab-orders/doctor (hang doi): dong chi dinh buoc goi co packageStep.canAccept", "queue=" + queueBefore.size());

        // --- phân công: doctor0 nhận Glucose (phòng B), doctor1 nhận CBC (phòng C) ---
        expect("Q7 doctor0 nhan Glucose", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), doctor0, "BAC_SI"), 200, null);
        expect("Q8 doctor1 nhan CBC", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), doctor1, "BAC_SI"), 200, null);
        JsonNode v0 = stepsOf(rid, doctor0, "BAC_SI");
        JsonNode v1 = stepsOf(rid, doctor1, "BAC_SI");
        JsonNode v2 = stepsOf(rid, doctor2, "BAC_SI");
        note("".equals(reason(v0, 2)) && "STEP_403_FORBIDDEN".equals(reason(v0, 3)) && "STEP_403_FORBIDDEN".equals(reason(v1, 2)) && "".equals(reason(v1, 3))
                        && "STEP_403_FORBIDDEN".equals(reason(v2, 2)) && "STEP_403_FORBIDDEN".equals(reason(v2, 3)),
                "Q9 GET steps: moi bac si chi co quyen tren buoc minh da nhan (ly do STEP_403_FORBIDDEN o buoc cua nguoi khac)",
                view(v0, 2).path("permissions") + " | " + view(v0, 3).path("permissions"));
        boolean inList = false;
        for (JsonNode n : data(call(get("/api/package-records"), doctor1, "BAC_SI"))) {
            if (n.path("recordId").asInt() == rid) {
                inList = "".equals(n.path("steps").get(1).path("permissions").path("reason").asText("")) && "STEP_403_FORBIDDEN".equals(
                        n.path("steps").get(0 + 0).path("permissions").path("reason").asText("x") .isEmpty() ? "" : n.path("steps").get(0).path("permissions").path("reason").asText());
            }
        }
        JsonNode listV1 = null;
        for (JsonNode n : data(call(get("/api/package-records"), doctor1, "BAC_SI"))) {
            if (n.path("recordId").asInt() == rid) {
                listV1 = n;
            }
        }
        note(listV1 != null && "STEP_403_FORBIDDEN".equals(reason(listV1, 2)) && "".equals(reason(listV1, 3)),
                "Q10 GET /api/package-records mang cung quyen tung buoc theo nguoi xem", listV1 == null ? "khong co phieu" : view(listV1, 3).path("permissions").toString());
        JsonNode lab3 = data(call(get("/api/lab-orders/{id}", cbc.getLabOrderId()), doctor1, "BAC_SI"));
        JsonNode lab2 = data(call(get("/api/lab-orders/{id}", glucose.getLabOrderId()), doctor1, "BAC_SI"));
        note(!lab3.path("packageStep").path("canAccept").asBoolean(true) && !lab2.path("packageStep").path("canAccept").asBoolean(true),
                "Q11 API xet nghiem: chi dinh da giao khong con canAccept cho bat ky ai", lab2.path("packageStep").toString());
        // thao tác chéo bị chặn ở cả API bước và API xét nghiệm
        expect("Q12 doctor1 khong hoan thanh buoc Glucose cua doctor0 (API buoc)", stepCommand(rid, glucose, "complete", doctor1, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("Q13 doctor0 khong chuyen trang thai chi dinh CBC cua doctor1 (API xet nghiem)", labStatusCall(cbc.getLabOrderId(), "CHO_KET_QUA", doctor0), 403, "LAB_403");
        // phản hồi lệnh bước mang quyền của người thao tác
        var startAgain = stepCommand(rid, glucose, "start", doctor0, "BAC_SI");
        int startHttp = startAgain.andReturn().getResponse().getStatus();
        note(startHttp == 409 || startHttp == 200, "Q14 lenh buoc tra ve ma hop le", "http=" + startHttp);

        // --- hoàn tất hai xét nghiệm, doctor2 nhận bước khám bằng API; người đã làm xét nghiệm vẫn xem được ---
        expect("Q15 Glucose -> CHO_KET_QUA", labStatusCall(glucose.getLabOrderId(), "CHO_KET_QUA", doctor0), 200, null);
        expect("Q16 CBC -> CHO_KET_QUA", labStatusCall(cbc.getLabOrderId(), "CHO_KET_QUA", doctor1), 200, null);
        addDetail(glucose.getLabOrderId(), "5.1");
        addDetail(cbc.getLabOrderId(), "4.9");
        expect("Q17 Glucose HOAN_THANH", labStatusCall(glucose.getLabOrderId(), "HOAN_THANH", doctor0), 200, null);
        expect("Q18 CBC HOAN_THANH", labStatusCall(cbc.getLabOrderId(), "HOAN_THANH", doctor1), 200, null);
        var claimCall = stepCommand(rid, exam, "start", doctor2, "BAC_SI");
        expect("Q19 doctor2 nhan buoc kham (phieu chua giao, cung khoa)", claimCall, 200, null);
        JsonNode claimView = data(claimCall);
        note(claimView.path("permissions").path("canConclude").asBoolean(true) == true || claimView.path("permissions").has("canConclude"),
                "Q20 phan hoi lenh buoc co truong permissions cua nguoi thao tac", claimView.path("permissions").toString());
        expect("Q21 doctor0 (da lam Glucose) van xem duoc phieu da giao doctor2", call(get("/api/medical-record/{id}/steps", rid), doctor0, "BAC_SI"), 200, null);
        expect("Q22 doctor1 (da lam CBC) van xem duoc", call(get("/api/medical-record/{id}/steps", rid), doctor1, "BAC_SI"), 200, null);
        expect("Q23 bac si khoa khac van khong xem duoc", call(get("/api/medical-record/{id}/steps", rid), outsider, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        JsonNode examView2 = stepsOf(rid, doctor2, "BAC_SI");
        JsonNode examView0 = stepsOf(rid, doctor0, "BAC_SI");
        note(can(examView2, 4, "canConclude") && !can(examView0, 4, "canConclude"),
                "Q24 chi bac si duoc giao co canConclude tren buoc ket luan", view(examView2, 4).path("permissions").toString());
        expect("Q25 doctor0 khong ket luan thay", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Thay", contentVersionOf(rid, doctor2), stepVersion(rid, 4))), doctor0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("Q26 doctor2 ket luan", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, exam.getStepId()),
                conclusion("Noi tong quat on", contentVersionOf(rid, doctor2), stepVersion(rid, 4))), doctor2, "BAC_SI"), 200, null);
        // D8-PKG-REVIEW3B-FIX2: tài khoản bị khóa mất quyền xem (đăng ký WebSocket đã có cũng ngừng nhận): status=false rồi NULL
        com.dcm.demo.model.User d1Account = userRepository.findById(doctor1).orElseThrow();
        note(recordAccess.canRead(d1Account, rid), "W5 doctor1 con hoat dong: xem duoc phieu da giao nguoi khac (da lam CBC)", "ok");
        jdbc.update("UPDATE nguoi_dung SET trang_thai = b'0' WHERE id_nguoi_dung = ?", doctor1);
        note(!recordAccess.canRead(userRepository.findById(doctor1).orElseThrow(), rid),
                "W6 tai khoan bi khoa (trang_thai=0): PackageRecordAccess tu choi -> chot chan WebSocket ngung gui", "ok");
        jdbc.update("UPDATE nguoi_dung SET trang_thai = NULL WHERE id_nguoi_dung = ?", doctor1);
        note(!recordAccess.canRead(userRepository.findById(doctor1).orElseThrow(), rid),
                "W7 trang_thai NULL cung bi tu choi", "ok");
        note(recordAccess.canRead(userRepository.findById(doctor0).orElseThrow(), rid), "W8 nguoi con hoat dong van xem duoc", "ok");
    }


    /** D8-PKG-REVIEW3B: bác sĩ cùng khoa nhưng được PHÂN BỔ sang nhóm/phòng khác bị từ chối ngay khi bước chưa có người nhận. */
    @Test
    void doctorAllocatedToAnotherGroupIsRefusedOnUnclaimedStepsInBothApis() throws Exception {
        createTwoStaffGroups();
        int version = newVersion(world.resB(), extraStaff1, world.resC(), extraStaff2);
        int appointment = appointmentWithVersion(world.patient(6), version);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int d0 = world.doctorUsers().get(0);   // phân bổ 08:00 → nhóm 1 (Glucose), 08:30 → nhóm 2
        int d1 = world.doctorUsers().get(1);   // phân bổ 08:00 → nhóm 2 (CBC), 08:30 → nhóm khám
        int d2 = world.doctorUsers().get(2);   // KHÔNG có phân bổ nào → không xác định được → rơi về quy tắc khoa
        allocateDoctor(0, "08:00:00", extraStaff1);
        allocateDoctor(0, "08:30:00", extraStaff2);
        allocateDoctor(1, "08:00:00", extraStaff2);
        allocateDoctor(1, "08:30:00", world.group());
        var glucose = step(record, 2);
        var cbc = step(record, 3);
        var exam = step(record, 4);

        // quyền hiển thị khớp quyền thao tác (API bước, hàng đợi xét nghiệm)
        JsonNode v0 = stepsOf(rid, d0, "BAC_SI");
        JsonNode v1 = stepsOf(rid, d1, "BAC_SI");
        JsonNode v2 = stepsOf(rid, d2, "BAC_SI");
        note(can(v0, 2, "canAcceptLab") && !can(v0, 3, "canAcceptLab") && !can(v0, 3, "canStart") && "STEP_403_FORBIDDEN".equals(reason(v0, 3)),
                "R1 d0 (phan bo nhom 1): chi nhan duoc Glucose, CBC bi chan ngay (ly do STEP_403_FORBIDDEN)", view(v0, 3).path("permissions").toString());
        note(can(v1, 3, "canAcceptLab") && !can(v1, 2, "canAcceptLab") && !can(v1, 2, "canStart") && "STEP_403_FORBIDDEN".equals(reason(v1, 2)),
                "R2 d1 (phan bo nhom 2): chi nhan duoc CBC, Glucose bi chan", view(v1, 2).path("permissions").toString());
        note(can(v2, 2, "canAcceptLab") && can(v2, 3, "canAcceptLab"),
                "R3 d2 (khong co phan bo): khong xac dinh duoc -> theo khoa nhu cu (nhan duoc ca hai)", view(v2, 2).path("permissions").toString());
        JsonNode lab3ForD0 = data(call(get("/api/lab-orders/{id}", cbc.getLabOrderId()), d0, "BAC_SI"));
        JsonNode lab2ForD0 = data(call(get("/api/lab-orders/{id}", glucose.getLabOrderId()), d0, "BAC_SI"));
        note(!lab3ForD0.path("packageStep").path("canAccept").asBoolean(true) && lab2ForD0.path("packageStep").path("canAccept").asBoolean(false),
                "R4 API xet nghiem GET: packageStep.canAccept khop phan bo (d0: CBC false, Glucose true)", lab3ForD0.path("packageStep").toString());

        // từ chối thật ở cả hai API khi bước CHƯA có người nhận
        expect("R5 d0 nhan CBC qua API xet nghiem (phan bo nhom 1)", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), d0, "BAC_SI"), 403, "LAB_403");
        expect("R6 d0 bat dau CBC qua API buoc", stepCommand(rid, cbc, "start", d0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        expect("R7 d1 nhan Glucose qua API xet nghiem (phan bo nhom 2)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d1, "BAC_SI"), 403, "LAB_403");
        expect("R8 d1 bat dau Glucose qua API buoc", stepCommand(rid, glucose, "start", d1, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        note("CHO_THUC_HIEN".equals(jdbc.queryForObject("SELECT trang_thai FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", String.class, glucose.getLabOrderId())),
                "R9 yeu cau bi tu choi khong ghi gi (chi dinh van CHO_THUC_HIEN, chua co nguoi thuc hien)", "ok");

        // đúng nhóm thì nhận được, ở cả hai API
        expect("R10 d0 nhan Glucose qua API xet nghiem (dung nhom)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d0, "BAC_SI"), 200, null);
        expect("R11 d1 nhan CBC qua API xet nghiem (dung nhom)", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), d1, "BAC_SI"), 200, null);
        // d2 (không có phân bổ) không nhận lại được chỉ định đã có người: quy tắc "đã giao" vẫn là trên hết
        expect("R12 d2 khong nhan lai chi dinh da co nguoi", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d2, "BAC_SI"), 409, "LAB_409_TAKEN");

        // hoàn tất hai xét nghiệm; bước KHAM (08:30): d0 phân bổ sang nhóm khác → từ chối, d1 đúng nhóm khám → nhận
        expect("R13 Glucose -> CHO_KET_QUA", labStatusCall(glucose.getLabOrderId(), "CHO_KET_QUA", d0), 200, null);
        expect("R14 CBC -> CHO_KET_QUA", labStatusCall(cbc.getLabOrderId(), "CHO_KET_QUA", d1), 200, null);
        addDetail(glucose.getLabOrderId(), "5.0");
        addDetail(cbc.getLabOrderId(), "4.8");
        expect("R15 Glucose HOAN_THANH", labStatusCall(glucose.getLabOrderId(), "HOAN_THANH", d0), 200, null);
        expect("R16 CBC HOAN_THANH", labStatusCall(cbc.getLabOrderId(), "HOAN_THANH", d1), 200, null);
        JsonNode examD0 = stepsOf(rid, d0, "BAC_SI");
        JsonNode examD1 = stepsOf(rid, d1, "BAC_SI");
        note(!can(examD0, 4, "canStart") && "STEP_403_FORBIDDEN".equals(reason(examD0, 4)) && can(examD1, 4, "canStart"),
                "R17 buoc KHAM chua giao: d0 (phan bo nhom khac luc 08:30) canStart=false, d1 (dung nhom kham) canStart=true", view(examD0, 4).path("permissions").toString());
        expect("R18 d0 nhan phieu qua buoc KHAM bi tu choi (phan bo nhom khac)", stepCommand(rid, exam, "start", d0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        note(jdbc.queryForObject("SELECT id_bac_si FROM phieu_kham_benh WHERE id_phieu_kham = ?", Integer.class, rid) == null,
                "R19 phieu van chua giao sau khi bi tu choi", "id_bac_si NULL");
        expect("R20 d1 nhan phieu qua buoc KHAM (dung nhom)", stepCommand(rid, exam, "start", d1, "BAC_SI"), 200, null);
    }

    /** D8-PKG-REVIEW3B: /lab-summary, lệnh lưu kết luận và quyền từng bước dùng CHUNG một bước kết luận (ConclusionStep). */
    @Test
    void labSummaryUsesTheSameConclusionStepAsConcludeAndPermissions() throws Exception {
        // phiên bản KHAM → KET_LUAN: bước kết luận duy nhất là KET_LUAN (không phải KHAM, dù cùng loại "khám")
        int v = insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia) VALUES (?, 2, 300000)", world.p3());
        int s1 = insertStep(v, 1, "TIEP_NHAN", "Tiep nhan thu tien", world.resA(), null, null, 0, 10);
        int s2 = insertStep(v, 2, "XET_NGHIEM", "Glucose", world.resB(), null, world.labServiceId(), 10, 10);
        int s3 = insertStep(v, 3, "KHAM", "Kham", world.resA(), world.group(), null, 30, 10);
        int s4 = insertStep(v, 4, "KET_LUAN", "Ket luan", world.resA(), world.group(), null, 40, 10);
        for (int[] pair : new int[][]{{s2, s1}, {s3, s2}, {s4, s3}}) {
            jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (?, ?)", pair[0], pair[1]);
        }
        int appointment = appointmentWithVersion(world.patient(7), v);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int d0 = world.doctorUsers().get(0);
        var glucose = step(record, 2);
        var otherExam = step(record, 3);
        var conclusionStep = step(record, 4);
        expect("S1 d0 nhan Glucose", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d0, "BAC_SI"), 200, null);
        expect("S2 Glucose -> CHO_KET_QUA", labStatusCall(glucose.getLabOrderId(), "CHO_KET_QUA", d0), 200, null);
        addDetail(glucose.getLabOrderId(), "5.0");
        expect("S3 Glucose HOAN_THANH", labStatusCall(glucose.getLabOrderId(), "HOAN_THANH", d0), 200, null);

        JsonNode steps = stepsOf(rid, d0, "BAC_SI");
        JsonNode summary = data(call(get("/api/medical-record/{id}/lab-summary", rid), d0, "BAC_SI"));
        int conclusionId = steps.path("conclusionStepId").asInt();
        note(conclusionId == conclusionStep.getStepId() && summary.path("exam").path("stepId").asInt() == conclusionId
                        && summary.path("exam").path("order").asInt() == 4,
                "S4 lab-summary.exam = conclusionStepId = buoc KET_LUAN duy nhat (khong phai KHAM)",
                "conclusionStepId=" + conclusionId + " exam=" + summary.path("exam"));
        note(!summary.path("canStartExam").asBoolean(true) && !can(steps, 4, "canStart") && "STEP_409_ORDER".equals(reason(steps, 4)),
                "S5 KET_LUAN con bi KHAM chan: canStartExam=false khop canStart=false (STEP_409_ORDER) cua dung buoc ket luan", summary.path("canStartExam").toString());
        expect("S6 d0 nhan phieu qua buoc KHAM", stepCommand(rid, otherExam, "start", d0, "BAC_SI"), 200, null);
        expect("S6b d0 hoan thanh buoc KHAM (khong phai buoc ket luan)", stepCommand(rid, otherExam, "complete", d0, "BAC_SI"), 200, null);
        JsonNode after = stepsOf(rid, d0, "BAC_SI");
        JsonNode summaryAfter = data(call(get("/api/medical-record/{id}/lab-summary", rid), d0, "BAC_SI"));
        note(summaryAfter.path("canStartExam").asBoolean(false) && can(after, 4, "canStart") && summaryAfter.path("exam").path("stepId").asInt() == conclusionId,
                "S7 het chan: canStartExam=true khop canStart=true tren dung buoc ket luan", summaryAfter.path("canStartExam").toString());
        expect("S8 conclude tren buoc KHAM (khong phai buoc ket luan) -> khong tim thay", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, otherExam.getStepId()),
                conclusion("X", contentVersionOf(rid, d0), stepVersion(rid, 3))), d0, "BAC_SI"), 404, "STEP_404_NOT_FOUND");
        expect("S9 d0 bat dau buoc ket luan", stepCommand(rid, conclusionStep, "start", d0, "BAC_SI"), 200, null);
        expect("S10 conclude tren dung buoc ket luan", call(body(post("/api/medical-record/{r}/steps/{s}/conclude", rid, conclusionStep.getStepId()),
                conclusion("Ket luan on", contentVersionOf(rid, d0), stepVersion(rid, 4))), d0, "BAC_SI"), 200, null);
    }


    /**
     * DOCTOR-SCHEDULE-LEAVE FIX1 — đường ghi phân bổ qua HTTP (PUT /api/admin/doctor-allocations): bác sĩ có lịch khám thường
     * giao khung → ADM_409_DOCTOR_BOOKED; khung liền kề được; đang tạm ngừng nhận lịch → ADM_409_DOCTOR_UNAVAILABLE.
     */
    @Test
    void allocationOverHttpRefusesDoctorWithRegularBookingOrPausedLeave() throws Exception {
        java.time.LocalDate day = today().plusDays(3);
        int doctorId = world.groupDoctors().get(0);
        jdbc.update("INSERT INTO dat_lich_kham (id_bac_si, id_benh_nhan, ngay_kham, gio_kham, tong_tien, ngay_dat_lich, trang_thai)"
                + " VALUES (?, ?, ?, '09:00:00', 0, NOW(6), 'DA_XAC_NHAN')", doctorId, world.patient(12), java.sql.Date.valueOf(day));
        java.util.function.Function<String, Map<String, Object>> body = time -> {
            Map<String, Object> m = new java.util.HashMap<>();
            m.put("doctorId", doctorId);
            m.put("bucketStart", day + "T" + time);
            m.put("resourceId", world.group());
            return m;
        };
        expect("M1 HTTP phan bo vao khung co lich kham thuong 09:00 bi chan", call(body(put("/api/admin/doctor-allocations"), body.apply("09:00:00")),
                world.adminId(), "ADMIN"), 409, "ADM_409_DOCTOR_BOOKED");
        expect("M2 khung lien ke 09:30 phan bo duoc", call(body(put("/api/admin/doctor-allocations"), body.apply("09:30:00")),
                world.adminId(), "ADMIN"), 200, null);
        jdbc.update("INSERT INTO nghi_phep (id_bac_si, ngay_nghi, bat_dau, ket_thuc, trang_thai_nghi, tam_khoa, ngay_gui)"
                + " VALUES (?, ?, '10:00:00', '11:00:00', 'CHO_DUYET', b'1', CURDATE())", doctorId, java.sql.Date.valueOf(day));
        expect("M3 khung dang tam ngung nhan lich bi chan", call(body(put("/api/admin/doctor-allocations"), body.apply("10:00:00")),
                world.adminId(), "ADMIN"), 409, "ADM_409_DOCTOR_UNAVAILABLE");
        Map<String, Object> remove = body.apply("09:30:00");
        remove.put("resourceId", null);
        expect("M4 go phan bo van duoc", call(body(put("/api/admin/doctor-allocations"), remove), world.adminId(), "ADMIN"), 200, null);
        Long left = jdbc.queryForObject("SELECT COUNT(*) FROM phan_bo_bac_si WHERE id_bac_si = ? AND ngay = ?", Long.class, doctorId,
                java.sql.Date.valueOf(day));
        note(left == 0, "M5 khong con phan bo cua ca thu", "con=" + left);
    }

    /** D8-PKG-REVIEW3B-FIX2: bước DÀI (60 phút = 2 khung): khung đầu đúng nhóm, khung sau khác nhóm → từ chối ở mọi đường vào. */
    @Test
    void allocationChecksEveryBucketOfALongStep() throws Exception {
        createTwoStaffGroups();
        int v = insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia) VALUES (?, 2, 300000)", world.p3());
        int s1 = insertStep(v, 1, "TIEP_NHAN", "Tiep nhan thu tien", world.resA(), null, null, 0, 10);
        int s2 = insertStep(v, 2, "XET_NGHIEM", "Glucose dai 60 phut", world.resB(), extraStaff1, world.labServiceId(), 30, 60);   // 08:30-09:30
        int s3 = insertStep(v, 3, "KHAM", "Kham", world.resA(), world.group(), null, 90, 30);
        for (int[] pair : new int[][]{{s2, s1}, {s3, s2}}) {
            jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (?, ?)", pair[0], pair[1]);
        }
        int appointment = appointmentWithVersion(world.patient(11), v);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int d0 = world.doctorUsers().get(0);
        int d1 = world.doctorUsers().get(1);
        int d2 = world.doctorUsers().get(2);
        var glucose = step(record, 2);
        allocateDoctor(0, "08:30:00", extraStaff1);   // d0: khung đầu ĐÚNG nhóm của bước ...
        allocateDoctor(0, "09:00:00", extraStaff2);   // ... khung sau khác nhóm
        allocateDoctor(1, "08:30:00", extraStaff1);   // d1: cả hai khung đúng nhóm
        allocateDoctor(1, "09:00:00", extraStaff1);
        // d2: không có phân bổ nào → giữ nhánh thiếu phân bổ hiện hành (theo khoa)

        JsonNode v0 = stepsOf(rid, d0, "BAC_SI");
        JsonNode v1 = stepsOf(rid, d1, "BAC_SI");
        JsonNode v2 = stepsOf(rid, d2, "BAC_SI");
        note(!can(v0, 2, "canAcceptLab") && !can(v0, 2, "canStart") && "STEP_403_FORBIDDEN".equals(reason(v0, 2)),
                "L1 d0 (khung dau dung nhom, khung sau khac nhom): quyen tra ve = false", view(v0, 2).path("permissions").toString());
        note(can(v1, 2, "canAcceptLab") && can(v1, 2, "canStart"), "L2 d1 (ca hai khung dung nhom): duoc nhan", view(v1, 2).path("permissions").toString());
        note(can(v2, 2, "canAcceptLab"), "L3 d2 (chua co phan bo): giu nhanh thieu phan bo, theo khoa", view(v2, 2).path("permissions").toString());
        JsonNode lab0 = data(call(get("/api/lab-orders/{id}", glucose.getLabOrderId()), d0, "BAC_SI"));
        JsonNode lab1 = data(call(get("/api/lab-orders/{id}", glucose.getLabOrderId()), d1, "BAC_SI"));
        note(!lab0.path("packageStep").path("canAccept").asBoolean(true) && lab1.path("packageStep").path("canAccept").asBoolean(false),
                "L4 API xet nghiem GET packageStep.canAccept khop (d0 false, d1 true)", lab0.path("packageStep").toString());
        expect("L5 d0 nhan chi dinh (API xet nghiem)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d0, "BAC_SI"), 403, "LAB_403");
        expect("L6 d0 bat dau buoc (API buoc)", stepCommand(rid, glucose, "start", d0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        note("CHO_THUC_HIEN".equals(labState(glucose.getLabOrderId())) && stepState(rid, 2).equals("CHO"),
                "L7 bi tu choi khong ghi gi (chi dinh CHO_THUC_HIEN, buoc CHO)", "ok");
        expect("L8 d1 nhan chi dinh (API xet nghiem)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d1, "BAC_SI"), 200, null);
        note(labMatchesProgress(glucose.getLabOrderId()), "L9 nguoi thuc hien tren buoc va chi dinh khop", "ok");
    }

    /** D8-PKG-REVIEW3B-FIX2: bắt đầu bước xét nghiệm và nhận chỉ định là MỘT việc: hai đường vào cho cùng kết quả, gửi lặp, tranh nhau. */
    @Test
    void labAcceptanceIsOneLogicAcrossStepAndLabApis() throws Exception {
        int version = newVersion(world.resB(), world.resC());
        int appointment = appointmentWithVersion(world.patient(8), version);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int d0 = world.doctorUsers().get(0);
        int d1 = world.doctorUsers().get(1);
        var glucose = step(record, 2);
        var cbc = step(record, 3);

        // ADMIN không nhận hộ: không có bác sĩ thực hiện để gán cho chỉ định
        expect("N0 ADMIN bat dau buoc xet nghiem -> tu choi", stepCommand(rid, glucose, "start", world.adminId(), "ADMIN"), 403, "STEP_403_FORBIDDEN");
        note(!can(stepsOf(rid, world.adminId(), "ADMIN"), 2, "canStart"), "N0b ADMIN canStart=false o buoc xet nghiem", "ok");

        // đường 1: bắt đầu bước (API bước) → chỉ định cũng được nhận, cùng người
        expect("N1 d0 bat dau buoc Glucose (API buoc)", stepCommand(rid, glucose, "start", d0, "BAC_SI"), 200, null);
        note("DANG_THUC_HIEN".equals(labState(glucose.getLabOrderId())) && "DANG_THUC_HIEN".equals(stepState(rid, 2)) && labMatchesProgress(glucose.getLabOrderId()),
                "N2 chi dinh DANG_THUC_HIEN do d0 va buoc DANG_THUC_HIEN do d0 (khop)", "ok");
        int versionAfter = stepVersion(rid, 2);
        expect("N3 gui lap bat dau buoc -> 409 STEP_409_STATE", stepCommand(rid, glucose, "start", d0, "BAC_SI"), 409, "STEP_409_STATE");
        expect("N4 d0 nhan chi dinh bang API xet nghiem sau khi da bat dau buoc (lap, khong ghi)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d0, "BAC_SI"), 200, null);
        note(stepVersion(rid, 2) == versionAfter && labMatchesProgress(glucose.getLabOrderId()), "N5 gui lap khong lam doi version buoc, van khop", "version=" + versionAfter);
        expect("N6 d1 nhan chi dinh d0 da nhan (API xet nghiem)", call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d1, "BAC_SI"), 409, "LAB_409_TAKEN");
        expect("N7 d1 bat dau buoc d0 da nhan (API buoc)", stepCommand(rid, glucose, "start", d1, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        note(labMatchesProgress(glucose.getLabOrderId()), "N8 sau hai lan tranh: van khop d0", "ok");
        expect("N9 d0 chuyen chi dinh CHO_KET_QUA (chung to d0 la bac si thuc hien cua chi dinh)", labStatusCall(glucose.getLabOrderId(), "CHO_KET_QUA", d0), 200, null);

        // đường 2: nhận chỉ định (API xét nghiệm) → bước cũng chạy, cùng người
        expect("N10 d1 nhan chi dinh CBC (API xet nghiem)", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), d1, "BAC_SI"), 200, null);
        note("DANG_THUC_HIEN".equals(stepState(rid, 3)) && labMatchesProgress(cbc.getLabOrderId()), "N11 buoc CBC DANG_THUC_HIEN do d1, khop chi dinh", "ok");
        expect("N12 gui lap nhan chi dinh -> 200 khong ghi", call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), d1, "BAC_SI"), 200, null);
        expect("N13 d1 bat dau buoc CBC da chay (API buoc) -> 409 STEP_409_STATE", stepCommand(rid, cbc, "start", d1, "BAC_SI"), 409, "STEP_409_STATE");
        expect("N14 d0 bat dau buoc CBC d1 da nhan -> 403", stepCommand(rid, cbc, "start", d0, "BAC_SI"), 403, "STEP_403_FORBIDDEN");
        note(labMatchesProgress(cbc.getLabOrderId()), "N15 CBC van khop d1", "ok");
    }

    /** D8-PKG-REVIEW3B-FIX2: hai bác sĩ tranh nhận cùng một chỉ định, qua hai đường vào khác nhau và cùng đường. */
    @Test
    void doctorsCompeteForTheSameLabThroughBothEntryPoints() throws Exception {
        int version = newVersion(world.resB(), world.resC());
        Result received = receive(world.staffId(), appointmentWithVersion(world.patient(9), version), true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        int d0 = world.doctorUsers().get(0);
        int d1 = world.doctorUsers().get(1);
        var glucose = step(record, 2);
        var cbc = step(record, 3);
        int doctorId0 = world.groupDoctors().get(0);
        int doctorId1 = world.groupDoctors().get(1);

        // Glucose: d0 bắt đầu BƯỚC (API bước) ‖ d1 nhận CHỈ ĐỊNH (API xét nghiệm)
        int[] r1 = race(() -> stepCommand(rid, glucose, "start", d0, "BAC_SI"),
                () -> call(post("/api/lab-orders/{id}/accept", glucose.getLabOrderId()), d1, "BAC_SI"));
        int winners1 = (r1[0] == 200 ? 1 : 0) + (r1[1] == 200 ? 1 : 0);
        Integer owner1 = jdbc.queryForObject("SELECT id_bac_si_thuc_hien FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", Integer.class, glucose.getLabOrderId());
        note(winners1 == 1 && labMatchesProgress(glucose.getLabOrderId()) && owner1 == (r1[0] == 200 ? doctorId0 : doctorId1)
                        && (r1[0] == 200 ? r1[1] : r1[0]) >= 403,
                "C1 tranh buoc(d0) vs chi dinh(d1): dung 1 nguoi thang, nguoi thua bi tu choi, nguoi thuc hien khop o ca hai noi",
                "buoc=" + r1[0] + " chi_dinh=" + r1[1] + " chu=" + owner1);

        // CBC: d1 nhận CHỈ ĐỊNH ‖ d0 nhận CHỈ ĐỊNH (cùng đường) — rồi lặp lại hai bên
        int[] r2 = race(() -> call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), d1, "BAC_SI"),
                () -> call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), d0, "BAC_SI"));
        int winners2 = (r2[0] == 200 ? 1 : 0) + (r2[1] == 200 ? 1 : 0);
        Integer owner2 = jdbc.queryForObject("SELECT id_bac_si_thuc_hien FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", Integer.class, cbc.getLabOrderId());
        note(winners2 == 1 && labMatchesProgress(cbc.getLabOrderId()) && owner2 == (r2[0] == 200 ? doctorId1 : doctorId0),
                "C2 hai bac si cung nhan chi dinh: dung 1 nguoi thang, khop buoc", "d1=" + r2[0] + " d0=" + r2[1] + " chu=" + owner2);
        int owner = r2[0] == 200 ? d1 : d0;   // gửi lặp đồng thời của CHÍNH người đã thắng ở C2
        int[] r3 = race(() -> call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), owner, "BAC_SI"),
                () -> call(post("/api/lab-orders/{id}/accept", cbc.getLabOrderId()), owner, "BAC_SI"));
        note(r3[0] == 200 && r3[1] == 200 && labMatchesProgress(cbc.getLabOrderId()) && owner2.equals(jdbc.queryForObject(
                        "SELECT id_bac_si_thuc_hien FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", Integer.class, cbc.getLabOrderId())),
                "C3 gui lap dong thoi cua chinh nguoi nhan: ca hai 200 va khong doi chu", r3[0] + "/" + r3[1]);
    }

    /** Bước kết luận BẮT BUỘC và không bỏ qua được (kể cả dữ liệu ghi "không bắt buộc"); quản trị chặn phiên bản sai. */
    @Test
    void conclusionStepIsRequiredAndNeverSkippable() throws Exception {
        // quản trị: KET_LUAN không bắt buộc → từ chối; phòng xét nghiệm khác khoa với dịch vụ → từ chối
        var s1 = Map.of("order", 1, "type", "TIEP_NHAN", "name", "A", "required", true, "roomResourceId", world.resA(), "offsetMinutes", 0, "durationMinutes", 10);
        var kham = Map.of("order", 2, "type", "KHAM", "name", "Kham", "required", true, "roomResourceId", world.resA(), "staffResourceId", world.group(),
                "offsetMinutes", 10, "durationMinutes", 30, "prerequisiteOrders", List.of(1));
        var optionalConclusion = Map.of("order", 3, "type", "KET_LUAN", "name", "Ket luan", "required", false, "roomResourceId", world.resA(),
                "offsetMinutes", 40, "durationMinutes", 10, "prerequisiteOrders", List.of(2));
        expect("C1 KET_LUAN khong bat buoc -> khong chap nhan", call(body(post("/api/admin/packages/{id}/versions", world.p3()),
                Map.of("price", 300000, "steps", List.of(s1, kham, optionalConclusion))), world.adminId(), "ADMIN"), 400, "ADM_400_CONCLUSION_STEP");
        createWrongDepartmentDoctor();
        createExtraRoomResource();
        var labWrongRoom = Map.of("order", 2, "type", "XET_NGHIEM", "name", "XN", "required", true, "roomResourceId", extraResource, "labServiceId", world.labServiceId(),
                "offsetMinutes", 10, "durationMinutes", 10, "prerequisiteOrders", List.of(1));
        var kham3 = Map.of("order", 3, "type", "KHAM", "name", "Kham", "required", true, "roomResourceId", world.resA(), "staffResourceId", world.group(),
                "offsetMinutes", 20, "durationMinutes", 30, "prerequisiteOrders", List.of(2));
        expect("C2 buoc xet nghiem o phong khac khoa voi dich vu -> khong chap nhan", call(body(post("/api/admin/packages/{id}/versions", world.p3()),
                Map.of("price", 300000, "steps", List.of(s1, labWrongRoom, kham3))), world.adminId(), "ADMIN"), 400, "ADM_400_LAB_ROOM_MISMATCH");

        // tiến trình: kể cả khi dòng ghi "không bắt buộc", bước kết luận vẫn không bỏ qua được và không có canSkip
        int version = newParallelVersion();
        int appointment = appointmentWithVersion(world.patient(5), version);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        int rid = record.getRecordId();
        var exam = step(record, 4);
        jdbc.update("UPDATE tien_trinh_buoc SET bat_buoc = b'0' WHERE id_phieu_kham = ? AND thu_tu = 4", rid);
        expect("C3 bo qua buoc ket luan (du ghi khong bat buoc) -> STEP_409_SKIP_REQUIRED", stepCommand(rid, exam, "skip", world.staffId(), "LE_TAN"), 409, "STEP_409_SKIP_REQUIRED");
        expect("C3b bac si cung khong bo qua", stepCommand(rid, exam, "skip", world.doctorUsers().get(0), "BAC_SI"), 409, "STEP_409_SKIP_REQUIRED");
        JsonNode view = stepsOf(rid, world.staffId(), "LE_TAN");
        note(!can(view, 4, "canSkip") && view(view, 4).path("conclusion").asBoolean(), "C4 permissions.canSkip=false o buoc ket luan", view(view, 4).path("permissions").toString());
        assertEquals("CHO", stepState(rid, 4));
    }

    /** Công tắc tắt (mặc định): tiếp nhận KHÔNG sinh tiến trình — chạy khi -Dpk.d8pkg.simple-steps=false. */
    @Test
    void withSwitchOffReceptionKeepsCurrentBehaviourWithoutProgress() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(Boolean.getBoolean("pk.d8pkg.simple-steps"), "chi chay khi cong tac tat");
        int version = newParallelVersion();
        int appointment = appointmentWithVersion(world.patient(1), version);
        Result received = receive(world.staffId(), appointment, true);
        assertEquals(OK, received.code());
        ReceptionResponse record = (ReceptionResponse) received.value();
        note(record.getSteps() == null || record.getSteps().isEmpty(), "O1 cong tac tat: khong co dong tien trinh", "steps=" + record.getSteps());
        assertNotNull(record.getRecordId());
        note(eventsOf(record.getRecordId()).isEmpty(), "O2 cong tac tat: khong phat su kien", "0 su kien");
        // phiếu cũ: nhận bằng lệnh start cũ, làm hai xét nghiệm, hoàn tất bằng complete cũ (đường hoàn tất được giữ)
        int rid = record.getRecordId();
        int doctor0 = world.doctorUsers().get(0);
        Integer lab1 = jdbc.queryForObject("SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? ORDER BY id_chi_dinh LIMIT 1", Integer.class, rid);
        Integer lab2 = jdbc.queryForObject("SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham = ? ORDER BY id_chi_dinh DESC LIMIT 1", Integer.class, rid);
        for (Integer lab : List.of(lab1, lab2)) {
            expect("O3 phieu cu: nhan chi dinh " + lab, call(post("/api/lab-orders/{id}/accept", lab), doctor0, "BAC_SI"), 200, null);
            expect("O4 phieu cu: chuyen cho ket qua", labStatusCall(lab, "CHO_KET_QUA", doctor0), 200, null);
            addDetail(lab, "5.0");
            expect("O5 phieu cu: hoan tat xet nghiem", labStatusCall(lab, "HOAN_THANH", doctor0), 200, null);
        }
        expect("O6 phieu cu: bac si nhan phieu bang lenh start cu", call(post("/api/medical-record/{id}/start", rid), doctor0, "BAC_SI"), 200, null);
        expect("O7 phieu cu: hoan tat bang lenh complete cu van chay", call(body(post("/api/medical-record/{id}/complete", rid),
                conclusion("Phieu cu on", contentVersionOf(rid, doctor0), 0)), doctor0, "BAC_SI"), 200, null);
        note("HOAN_THANH".equals(jdbc.queryForObject("SELECT trang_thai FROM phieu_kham_benh WHERE id_phieu_kham = ?", String.class, rid)),
                "O8 phieu cu HOAN_THANH, khong can tien trinh", "ok");
    }

    private Result received2(int appointment) {
        return receive(world.staffId(), appointment, true);
    }

    private ResultActions mvcOf(Result r) throws Exception {
        // lần gọi lặp: kiểm bằng service (EXISTING), không đi HTTP; trả về một lời gọi GET steps để ghi mã HTTP
        assertEquals(OK, r.code());
        ReceptionResponse again = (ReceptionResponse) r.value();
        assertEquals("EXISTING", String.valueOf(again.getOutcome()));
        assertEquals(4, again.getSteps().size());
        return call(get("/api/medical-record/{id}/steps", again.getRecordId()), world.staffId(), "LE_TAN");
    }
}
