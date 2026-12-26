package com.dcm.demo.service.booking;

import com.dcm.demo.controller.MedicalController;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.LabOrder.TestStatus;
import com.dcm.demo.model.MedicalRecord.RecordStatus;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.interfaces.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * MR-LIST-LABELS-1: kiểm MỘT LƯỢT trên MySQL cô lập (127.0.0.1:13306/pk_booking_it qua {@link BookingItTarget}) để truy vấn
 * {@code LabOrderRepository.findForResultSignal} chạy với Hibernate/MySQL thật, QUA API danh sách phiếu
 * ({@code MedicalController} thật + {@code MedicalRecordWorkflow} thật, MockMvc độc lập, không dựng toàn ứng dụng).
 * Dữ liệu thử tạo/xóa bằng {@link MedicalWorkflowItFixture} (cùng id lượt, dọn theo thứ tự FK, kiểm remaining = 0). Không pk_local.
 * Kết quả (status HTTP, giá trị cờ) ghi vào tệp theo -Dpk.mrlabels.report nếu có.
 */
@SpringJUnitConfig(MedicalWorkflowItConfig.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class MedicalListSignalMysqlIT {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MedicalWorkflowItFixture fixture;
    @Autowired private com.dcm.demo.service.medical.MedicalRecordWorkflow workflow;
    @Autowired private UserRepository userRepository;
    @Autowired private UserService userService;   // mock của MedicalWorkflowItConfig; stub getCurrentUser theo người đang thao tác
    @Autowired private PlatformTransactionManager transactionManager;

    private final List<String> report = new ArrayList<>();
    private boolean anyFail;

    @AfterEach
    void clearState() {
        SecurityContextHolder.clearContext();
        reset(userService);
    }

    private void actAs(Integer userId, User.Role role) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(String.valueOf(userId), null,
                "ROLE_" + role.name()));
        User current = new TransactionTemplate(transactionManager).execute(st -> {
            User u = userRepository.findById(userId).orElseThrow();
            Hibernate.initialize(u.getDoctor());
            if (u.getDoctor() != null) {
                Hibernate.initialize(u.getDoctor().getDepartment());
            }
            return u;
        });
        when(userService.getCurrentUser()).thenReturn(current);
    }

    private void check(String name, int httpStatus, String actual, String expected) {
        boolean ok = expected.equals(actual) && httpStatus == 200;
        anyFail |= !ok;
        report.add(String.join("\t", ok ? "PASS" : "FAIL", name, "http=" + httpStatus, "labResultReady=" + actual, "expected=" + expected));
    }

    private Map<String, JsonNode> rowsByCode(MockMvc mvc, String url, int[] httpStatus) throws Exception {
        MvcResult result = mvc.perform(get(url)).andReturn();
        httpStatus[0] = result.getResponse().getStatus();
        JsonNode content = JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("content");
        Map<String, JsonNode> byCode = new HashMap<>();
        for (JsonNode row : content) {
            byCode.put(row.path("code").asText(), row);
        }
        return byCode;
    }

    private static String flag(JsonNode row) {
        if (row == null) {
            return "KHONG_CO_DONG";
        }
        JsonNode f = row.get("labResultReady");
        return f == null || f.isNull() ? "null" : f.asText();
    }

    @Test
    void doctorListReturnsResultSignalThroughRealHibernateAndMySql() throws Throwable {
        MedicalWorkflowItFixture.Ids ids = fixture.create(UUID.randomUUID().toString().substring(0, 8));
        try {
            Integer doctor = ids.doctorA();
            Integer doctorUser = ids.userOf(doctor);
            Integer exam = ids.examFeeId();

            // R1: phiếu bác sĩ phụ trách có KB001 + một xét nghiệm đã có kết quả → true
            Integer r1 = fixture.record(ids, 0, doctor, RecordStatus.DANG_KHAM, ids.s10(), "R1", null);
            fixture.lab(r1, exam, TestStatus.HOAN_THANH, null, "KB001");
            fixture.result(fixture.lab(r1, ids.s10(), TestStatus.HOAN_THANH, doctor, "xn"));
            // R2: có kết quả nhưng còn một chỉ định chờ kết quả → false
            Integer r2 = fixture.record(ids, 0, doctor, RecordStatus.CHO_XET_NGHIEM, ids.s10(), "R2", null);
            fixture.result(fixture.lab(r2, ids.s10(), TestStatus.HOAN_THANH, doctor, "xn1"));
            fixture.lab(r2, ids.s40(), TestStatus.CHO_KET_QUA, doctor, "xn2");
            // R3: chỉ có chỉ định bị hủy (kèm KB001) → false
            Integer r3 = fixture.record(ids, 0, doctor, RecordStatus.DANG_KHAM, ids.s10(), "R3", null);
            fixture.lab(r3, exam, TestStatus.HOAN_THANH, null, "KB001");
            fixture.lab(r3, ids.s10(), TestStatus.HUY_BO, doctor, "huy");
            // R4: có kết quả + một chỉ định bị hủy → true
            Integer r4 = fixture.record(ids, 0, doctor, RecordStatus.DANG_KHAM, ids.s10(), "R4", null);
            fixture.result(fixture.lab(r4, ids.s10(), TestStatus.HOAN_THANH, doctor, "xn1"));
            fixture.lab(r4, ids.s40(), TestStatus.HUY_BO, doctor, "huy");
            // R5: chưa có chỉ định nào ngoài KB001 → false
            Integer r5 = fixture.record(ids, 0, doctor, RecordStatus.DANG_KHAM, ids.s10(), "R5", null);
            fixture.lab(r5, exam, TestStatus.HOAN_THANH, null, "KB001");
            // POOL: phiếu chung (chưa có bác sĩ, CHO_KHAM) của khoa, cố ý gắn xét nghiệm đã có kết quả
            Integer pool = fixture.record(ids, 1, null, RecordStatus.CHO_KHAM, ids.s10(), "POOL", null);
            fixture.result(fixture.lab(pool, ids.s10(), TestStatus.HOAN_THANH, null, "xn-pool"));

            MockMvc mvc = MockMvcBuilders.standaloneSetup(new MedicalController(workflow)).build();
            String tag = ids.tag();
            int[] http = new int[1];

            actAs(doctorUser, User.Role.BAC_SI);
            Map<String, JsonNode> mine = rowsByCode(mvc, "/api/medical-record/doctor?isAllDepartment=false&limit=50&keyword=" + tag, http);
            int mineStatus = http[0];
            String prefix = "IT-" + tag + "-";
            check("A1 tab cua toi R1 (co ket qua, KB001 bo qua)", mineStatus, flag(mine.get(prefix + "R1")), "true");
            check("A2 tab cua toi R2 (con chi dinh cho ket qua)", mineStatus, flag(mine.get(prefix + "R2")), "false");
            check("A3 tab cua toi R3 (chi co chi dinh huy)", mineStatus, flag(mine.get(prefix + "R3")), "false");
            check("A4 tab cua toi R4 (co ket qua + chi dinh huy)", mineStatus, flag(mine.get(prefix + "R4")), "true");
            check("A5 tab cua toi R5 (chi co KB001)", mineStatus, flag(mine.get(prefix + "R5")), "false");
            check("A6 tab cua toi khong chua phieu chung", mineStatus, mine.containsKey(prefix + "POOL") ? "CO_DONG" : "KHONG_CO_DONG", "KHONG_CO_DONG");

            Map<String, JsonNode> shared = rowsByCode(mvc, "/api/medical-record/doctor?isAllDepartment=true&limit=50&keyword=" + tag, http);
            int sharedStatus = http[0];
            check("B1 tab phieu chung co dong POOL va co khong tra true", sharedStatus,
                    shared.containsKey(prefix + "POOL") ? flag(shared.get(prefix + "POOL")) : "KHONG_CO_DONG", "null");
            boolean anyTrueShared = shared.values().stream().anyMatch(n -> "true".equals(flag(n)));
            check("B2 tab phieu chung khong co dong nao true", sharedStatus, anyTrueShared ? "true" : "khong", "khong");

            actAs(ids.staffUser(), User.Role.LE_TAN);
            Map<String, JsonNode> staff = rowsByCode(mvc, "/api/medical-record?limit=50&keyword=" + tag, http);
            int staffStatus = http[0];
            check("C1 danh sach le tan thay R1 va co null", staffStatus, staff.containsKey(prefix + "R1") ? flag(staff.get(prefix + "R1")) : "KHONG_CO_DONG", "null");
            boolean anyTrueStaff = staff.values().stream().anyMatch(n -> "true".equals(flag(n)));
            check("C2 danh sach le tan khong co dong nao true", staffStatus, anyTrueStaff ? "true" : "khong", "khong");
            check("C3 danh sach le tan thay du 6 phieu cua luot", staffStatus, String.valueOf(staff.size()), "6");
            // nhãn nguồn phiếu (phiếu dựng trực tiếp, không gắn lịch) hiển thị ở cả hai API
            check("D1 appointmentLinked=false (phieu truc tiep) o API bac si", mineStatus,
                    mine.get(prefix + "R1") == null ? "KHONG_CO_DONG" : mine.get(prefix + "R1").path("appointmentLinked").asText(), "false");
            check("D2 appointmentLinked=false (phieu truc tiep) o API le tan", staffStatus,
                    staff.get(prefix + "R1") == null ? "KHONG_CO_DONG" : staff.get(prefix + "R1").path("appointmentLinked").asText(), "false");
        } finally {
            Map<String, Integer> deleted = fixture.cleanup(ids);
            long remaining = fixture.remaining(ids);
            report.add(String.join("\t", remaining == 0 ? "PASS" : "FAIL", "Z don du lieu thu cua luot", "deleted=" + deleted, "remaining=" + remaining));
            anyFail |= remaining != 0;
            String out = System.getProperty("pk.mrlabels.report");
            if (out != null && !out.isBlank()) {
                Files.writeString(Path.of(out), String.join(System.lineSeparator(), report) + System.lineSeparator(), StandardCharsets.UTF_8);
            }
        }
        assertThat(anyFail).as("mot hoac nhieu kiem tra that bai: " + report).isFalse();
    }
}
