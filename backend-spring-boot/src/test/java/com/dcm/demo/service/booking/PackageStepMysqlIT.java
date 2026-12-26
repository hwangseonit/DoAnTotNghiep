package com.dcm.demo.service.booking;

import com.dcm.demo.config.SecurityConfig;
import com.dcm.demo.controller.AppointmentController;
import com.dcm.demo.controller.AppointmentReceptionController;
import com.dcm.demo.controller.LabOrderController;
import com.dcm.demo.controller.InvoiceController;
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

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(PackageStepMysqlIT.WebConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class PackageStepMysqlIT extends PackageItSupport {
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
            AppointmentReceptionController.class, LabOrderController.class, MedicalController.class, InvoiceController.class})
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

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        world = fixture.create(UUID.randomUUID().toString().substring(0, 6));
    }

    @AfterEach
    void clean() {
        if (world != null) {
            fixture.cleanup(world);
            assertEquals(0, fixture.remaining(world));
        }
    }

    private String token(int id, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject(String.valueOf(id)).claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(120))).build();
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

    private int bookToday(int patient, int pkg, LocalTime time) {
        fixture.openSlot(pkg, today(), time, 5);
        fixture.allocate(world, today(), time.plusMinutes(30), 3);
        return bookOk(world, patient, pkg, today(), time);
    }

    private ReceptionResponse received(int appointment) {
        Result result = receive(world.staffId(), appointment, true);
        assertEquals(OK, result.code());
        return (ReceptionResponse) result.value();
    }

    private ReceptionResponse.StepView step(ReceptionResponse record, int order) {
        return record.getSteps().stream().filter(s -> s.getOrder() == order).findFirst().orElseThrow();
    }

    private String stepUrl(ReceptionResponse record, ReceptionResponse.StepView step, String action) {
        return "/api/medical-record/" + record.getRecordId() + "/steps/" + step.getStepId() + "/" + action;
    }

    private ResultActions command(ReceptionResponse record, ReceptionResponse.StepView step, String action,
                                  int user, String role, int version) throws Exception {
        return call(body(post(stepUrl(record, step, action)), Map.of("note", "IT", "expectedVersion", version)), user, role);
    }

    @Test
    void s1_blocksBothHttpRoutesThenAllowsIndependentLabsToBeInProgress() throws Exception {
        var record = received(bookToday(world.patient(0), world.p3(), nextTodayBucket()));
        var first = step(record, 2);
        var second = step(record, 3);
        var vital = step(record, 4);
        int doctor = world.doctorUsers().get(0);
        command(record, second, "start", doctor, "BAC_SI", second.getVersion())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("STEP_409_ORDER"));
        call(post("/api/lab-orders/{id}/accept", second.getLabOrderId()), doctor, "BAC_SI")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("STEP_409_ORDER"));
        assertEquals("CHO_THUC_HIEN", labStatus(second.getLabOrderId()));
        call(post("/api/lab-orders/{id}/accept", first.getLabOrderId()), doctor, "BAC_SI").andExpect(status().isOk());
        command(record, vital, "skip", world.staffId(), "LE_TAN", vital.getVersion()).andExpect(status().isOk());
        call(post("/api/lab-orders/{id}/accept", second.getLabOrderId()), world.doctorUsers().get(1), "BAC_SI")
                .andExpect(status().isOk());
        assertEquals("DANG_THUC_HIEN", labStatus(first.getLabOrderId()));
        assertEquals("DANG_THUC_HIEN", labStatus(second.getLabOrderId()));
        assertEquals(2, store.progressOf(record.getRecordId()).stream().filter(p -> p.type().equals("XET_NGHIEM")
                && p.state().equals("DANG_THUC_HIEN")).count());
    }

    private String labStatus(int id) {
        return jdbc.queryForObject("SELECT trang_thai FROM chi_dinh_xet_nghiem WHERE id_chi_dinh = ?", String.class, id);
    }

    @Test
    void s2_rejectsSkipDeleteIncompleteRecordAndCyclicGraph() throws Exception {
        var record = received(bookToday(world.patient(0), world.p1(), nextTodayBucket()));
        var lab = step(record, 2);
        int doctor = world.doctorUsers().get(0);
        command(record, lab, "skip", world.staffId(), "LE_TAN", lab.getVersion())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("STEP_409_SKIP_REQUIRED"));
        jdbc.update("UPDATE phieu_kham_benh SET id_bac_si = ?, trang_thai = 'DANG_KHAM' WHERE id_phieu_kham = ?",
                world.groupDoctors().get(0), record.getRecordId());
        call(delete("/api/lab-orders/{id}", lab.getLabOrderId()), doctor, "BAC_SI")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("LAB_409_PACKAGE"));
        call(body(post("/api/medical-record/{id}/complete", record.getRecordId()), completeBody()), doctor, "BAC_SI")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("MR_409_USE_ACTION"));
        assertEquals("CHO_THUC_HIEN", labStatus(lab.getLabOrderId()));
        assertEquals("DANG_KHAM", jdbc.queryForObject("SELECT trang_thai FROM phieu_kham_benh WHERE id_phieu_kham = ?",
                String.class, record.getRecordId()));

        var a = Map.of("order", 1, "type", "TIEP_NHAN", "name", "A", "required", true, "roomResourceId", world.resA(),
                "offsetMinutes", 0, "durationMinutes", 10, "prerequisiteOrders", java.util.List.of(2));
        var b = Map.of("order", 2, "type", "SINH_HIEU", "name", "B", "required", true, "roomResourceId", world.resA(),
                "offsetMinutes", 10, "durationMinutes", 10, "prerequisiteOrders", java.util.List.of(1));
        call(body(post("/api/admin/packages/{id}/versions", world.p1()), Map.of("price", 300000, "steps", java.util.List.of(a,b))),
                world.adminId(), "ADMIN").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("ADM_400_STEP_GRAPH_INVALID"));
    }

    @Test
    void s3_rejectsStaleStepAndSlotWithoutWriting() throws Exception {
        var record = received(bookToday(world.patient(0), world.p3(), nextTodayBucket()));
        var vital = step(record, 4);
        var before = store.progressOf(record.getRecordId());
        command(record, vital, "start", world.staffId(), "LE_TAN", vital.getVersion() + 1)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("STEP_409_STALE"));
        assertEquals(before, store.progressOf(record.getRecordId()));
        int slot = fixture.openSlot(world.p1(), tomorrow(), LocalTime.of(8, 0), 5);
        call(body(put("/api/admin/package-slots"), Map.of("slotId", slot, "capacity", 6, "state", "OPEN",
                "expectedVersion", 99)), world.adminId(), "ADMIN")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("ADM_409_STALE"));
        assertEquals(5, jdbc.queryForObject("SELECT suc_chua FROM suat_goi_kham WHERE id_suat = ?", Integer.class, slot));
    }

    @Test
    void adjustmentPreservesOldHoldsOnFailureAndMovesThemOnlyOnSuccess() throws Exception {
        LocalTime time = nextTodayBucket();
        int appointment = bookToday(world.patient(0), world.p1(), time);
        var old = store.holdsOf(appointment);
        int step = old.stream().filter(h -> h.resourceId().equals(world.resB())).findFirst().orElseThrow().stepId();
        fixture.setRoomCapacityAllDay(world.resC(), 0);
        var change = Map.of("stepId", step, "newResourceId", world.resC(), "reason", "IT adjustment");
        call(body(post("/api/admin/appointments/{id}/resource-adjustment", appointment), change), world.adminId(), "ADMIN")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("APPT_409_PACKAGE_RESOURCE_FULL"));
        assertEquals(old, store.holdsOf(appointment));
        assertEquals(0, adjustments(appointment));
        fixture.setRoomCapacityAllDay(world.resC(), 5);
        call(body(post("/api/admin/appointments/{id}/resource-adjustment", appointment), change), world.adminId(), "ADMIN")
                .andExpect(status().isOk());
        assertEquals(old.size(), store.holdsOf(appointment).size());
        assertTrue(store.holdsOf(appointment).stream().filter(h -> h.stepId().equals(step))
                .allMatch(h -> h.resourceId().equals(world.resC())));
        assertEquals(1, adjustments(appointment));

        int cancelled = bookOk(world, world.patient(1), world.p1(), today(), time);
        assertEquals(OK, cancel(world.adminId(), "ADMIN", cancelled, "IT cancellation").code());
        assertTrue(store.holdsOf(cancelled).isEmpty());
        call(body(post("/api/admin/appointments/{id}/resource-adjustment", cancelled), change), world.adminId(), "ADMIN")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("ADM_409_ADJUST_STATE"));
        assertEquals(0, adjustments(cancelled));
        var record = received(appointment);
        assertNotNull(record.getRecordId());
        assertEquals(world.resC(), store.progressOf(record.getRecordId()).stream()
                .filter(p -> p.stepId().equals(step)).findFirst().orElseThrow().roomResourceId());
        call(body(post("/api/admin/appointments/{id}/resource-adjustment", appointment), change), world.adminId(), "ADMIN")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value("ADM_409_ADJUST_STATE"));
        assertEquals(1, adjustments(appointment));
    }

    private long adjustments(int appointment) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dieu_chinh_nguon_luc WHERE id_dat_lich = ?", Long.class, appointment);
    }

    private Map<String, String> completeBody() {
        return Map.of("symptoms", "IT", "clinicalExamination", "IT", "diagnosis", "IT",
                "treatmentPlan", "IT", "note", "", "expectedVersion", "IT");
    }

    @Test
    void q1_signedJwtMatrixForReadReceptionProgressStepsAndAdmin() throws Exception {
        var time = nextTodayBucket();
        int appointment = bookToday(world.patient(0), world.p3(), time);
        var own = received(appointment);
        var foreign = received(bookOk(world, world.patient(1), world.p3(), today(), time));
        var users = Map.of("BENH_NHAN", world.patientUser(), "LE_TAN", world.staffId(), "BAC_SI", world.doctorUsers().get(0),
                "ADMIN", world.adminId());
        for (var actor : users.entrySet()) {
            String role = actor.getKey();
            int user = actor.getValue();
            call(get("/api/packages"), user, role).andExpect(status().isOk());
            call(get("/api/appointments/package-slots").param("packageId", String.valueOf(world.p3()))
                    .param("date", today().toString()), user, role).andExpect(status().isOk());
            call(get("/api/medical-record/{id}/steps", own.getRecordId()), user, role).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.recordId").value(own.getRecordId()));
            call(get("/api/appointments/packages"), user, role)
                    .andExpect(status().is(role.equals("BAC_SI") ? 403 : 200));
            call(get("/api/package-records"), user, role)
                    .andExpect(status().is(role.equals("BENH_NHAN") ? 403 : 200));
            call(get("/api/appointments/{id}/reception", appointment), user, role)
                    .andExpect(status().is(role.equals("LE_TAN") || role.equals("ADMIN") ? 200 : 403));
            call(body(post("/api/appointments/{id}/reception", appointment), Map.of("paymentCollected", true)), user, role)
                    .andExpect(status().is(role.equals("LE_TAN") || role.equals("ADMIN") ? 200 : 403));
            call(get("/api/admin/resources"), user, role).andExpect(status().is(role.equals("ADMIN") ? 200 : 403));
            call(get("/api/admin/package-slots").param("packageId", String.valueOf(world.p3()))
                    .param("date", today().toString()), user, role).andExpect(status().is(role.equals("ADMIN") ? 200 : 403));
            if (!role.equals("BAC_SI")) {
                call(body(post("/api/medical-record/{id}/complete", own.getRecordId()), completeBody()), user, role)
                        .andExpect(status().isForbidden());
            }
        }
        call(get("/api/medical-record/{id}/steps", foreign.getRecordId()), world.patientUser(), "BENH_NHAN")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("STEP_403_FORBIDDEN"));
        jdbc.update("INSERT INTO lien_ket_benh_nhan (id_benh_nhan, id_nguoi_dung, vai_tro, da_xac_thuc)"
                + " VALUES (?, ?, 'BAN_THAN', b'0')", world.patient(1), world.patientUser());
        call(get("/api/medical-record/{id}/steps", foreign.getRecordId()), world.patientUser(), "BENH_NHAN")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("STEP_403_FORBIDDEN"));
        var vital = step(own, 4);
        command(own, vital, "start", world.patientUser(), "BENH_NHAN", vital.getVersion())
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("STEP_403_FORBIDDEN"));
        command(own, vital, "start", world.staffId(), "LE_TAN", vital.getVersion()).andExpect(status().isOk());
        command(own, vital, "complete", world.adminId(), "ADMIN", vital.getVersion() + 1).andExpect(status().isOk());
        jdbc.update("UPDATE phieu_kham_benh SET id_bac_si = ? WHERE id_phieu_kham = ?",
                world.groupDoctors().get(1), foreign.getRecordId());
        call(get("/api/medical-record/{id}/steps", foreign.getRecordId()), world.doctorUsers().get(0), "BAC_SI")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("STEP_403_FORBIDDEN"));
        call(get("/api/medical-record/{id}/steps", foreign.getRecordId()), world.doctorUsers().get(1), "BAC_SI")
                .andExpect(status().isOk());
        verifyCashRole(appointment, own, world.staffId(), "LE_TAN");
        verifyCashRole(foreign.getAppointmentId(), foreign, world.adminId(), "ADMIN");
    }

    private void verifyCashRole(int appointment, ReceptionResponse record, int staff, String role) throws Exception {
        int invoice = record.getInvoice().getId();
        jdbc.update("INSERT INTO chi_tiet_hoa_don (id_hoa_don, id_dich_vu, phi_dich_vu, so_tien_thanh_toan, trang_thai, mo_ta)"
                + " VALUES (?, ?, 80000, 0, 'CHUA_THANH_TOAN', 'IT')", invoice, world.labServiceId());
        jdbc.update("UPDATE hoa_don_thanh_toan SET tong_tien = tong_tien + 80000, trang_thai = 'THANH_TOAN_MOT_PHAN'"
                + " WHERE id_hoa_don = ?", invoice);
        var request = Map.of("medicalRecordId", record.getRecordId(), "healthPlanIds", java.util.List.of(world.labServiceId()),
                "totalAmount", 80000);
        call(body(post("/api/invoices/pay-cash"), request), world.patientUser(), "BENH_NHAN").andExpect(status().isForbidden());
        call(body(post("/api/invoices/pay-cash"), request), world.doctorUsers().get(0), "BAC_SI").andExpect(status().isForbidden());
        call(body(post("/api/invoices/pay-cash"), request), staff, role).andExpect(status().isOk());
        assertEquals(0, new java.math.BigDecimal("380000").compareTo(fixture.paidOf(appointment)));
    }

    @Test
    void q1_signedJwtBookingCancellationAndAdminWrites() throws Exception {
        LocalTime time = LocalTime.of(8, 0);
        int slot = fixture.openSlot(world.p1(), tomorrow(), time, 5);
        fixture.allocate(world, tomorrow(), time.plusMinutes(30), 3);
        var users = Map.of("BENH_NHAN", world.patientUser(), "LE_TAN", world.staffId(), "BAC_SI", world.doctorUsers().get(0),
                "ADMIN", world.adminId());
        int index = 0;
        for (String role : java.util.List.of("BENH_NHAN", "LE_TAN", "BAC_SI", "ADMIN")) {
            int user = users.get(role);
            var booking = Map.of("patientId", world.patient(index++), "healthPlanId", world.p1(),
                    "date", tomorrow().toString(), "time", time.toString(), "symptoms", "IT");
            var response = call(body(post("/api/appointments"), booking), user, role);
            if (role.equals("BAC_SI")) {
                response.andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));
            } else {
                int appointment = json.readTree(response.andExpect(status().isOk()).andReturn().getResponse()
                        .getContentAsString()).path("data").path("id").asInt();
                assertTrue(appointment > 0);
                call(body(post("/api/appointments/{id}/cancel", appointment), Map.of("reason", "IT")), user, role)
                        .andExpect(status().isOk()).andExpect(jsonPath("$.data.outcome").value("CANCELLED"));
            }
            call(body(put("/api/admin/package-slots"), Map.of("slotId", slot, "capacity", 5, "state", "OPEN",
                    "expectedVersion", 0)), user, role).andExpect(status().is(role.equals("ADMIN") ? 200 : 403));
        }
        var forbidden = Map.of("patientId", world.patient(1), "healthPlanId", world.p1(),
                "date", tomorrow().toString(), "time", time.toString(), "symptoms", "IT");
        call(body(post("/api/appointments"), forbidden), world.patientUser(), "BENH_NHAN")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value("APPT_403"));
    }
}
