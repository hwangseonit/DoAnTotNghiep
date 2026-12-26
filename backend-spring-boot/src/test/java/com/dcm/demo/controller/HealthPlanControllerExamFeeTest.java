package com.dcm.demo.controller;

import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.exception.GlobalExceptionHandler;
import com.dcm.demo.mapper.HealthPlanMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.RoomRepository;
import com.dcm.demo.service.impl.HealthPlanServiceImpl;
import com.dcm.demo.service.interfaces.ParamService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đường HTTP GET /api/services/optional/{id} qua controller + GlobalExceptionHandler thật, với HealthPlanServiceImpl
 * thật trên repository mock (MockMvc standalone, không dựng Spring context, không cache proxy, không security filter).
 */
class HealthPlanControllerExamFeeTest {

    private final ExaminationServiceRepository repository = mock(ExaminationServiceRepository.class);
    private final HealthPlanMapper mapper = mock(HealthPlanMapper.class);

    private MockMvc mvc(HealthPlan... plans) {
        List<HealthPlan> rows = List.of(plans);
        when(repository.findById(any())).thenAnswer(inv -> rows.stream()
                .filter(p -> Objects.equals(p.getId(), inv.getArgument(0))).findFirst()
                .map(Optional::of).orElse(Optional.empty()));
        when(mapper.toResponse(any())).thenAnswer(inv -> {
            HealthPlan plan = inv.getArgument(0);
            HealthPlanResponse response = new HealthPlanResponse();
            response.setId(plan.getId());
            response.setCode(plan.getCode());
            return response;
        });
        HealthPlanServiceImpl service = new HealthPlanServiceImpl(repository, mapper, mock(RoomRepository.class),
                mock(ParamRepository.class));
        return MockMvcBuilders.standaloneSetup(new HealthPlanController(service, mock(ParamService.class), mock(com.dcm.demo.service.pkg.PackageCatalogQuery.class), new com.fasterxml.jackson.databind.ObjectMapper()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static HealthPlan plan(int id, String code, HealthPlan.ServiceType type, String price, boolean status, Room room) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setCode(code);
        plan.setName("Dich vu " + code);
        plan.setType(type);
        plan.setPrice(new BigDecimal(price));
        plan.setStatus(status);
        plan.setRoom(room);
        return plan;
    }

    private static HealthPlan examFee(int id) {
        return plan(id, "KB001", HealthPlan.ServiceType.KHAC, "0", false, null);
    }

    private static Room room(String name, String number) {
        Room room = new Room();
        room.setRoomName(name);
        room.setRoomNumber(number);
        return room;
    }

    @Test
    void optionalDetailOfKb001Returns400ReservedInsteadOfNpe() throws Exception {
        MockMvc mvc = mvc(plan(1, "PKLT-DV-01", HealthPlan.ServiceType.DICH_VU, "150000", true, null), examFee(7));

        mvc.perform(get("/api/services/optional/7"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("EXAM_FEE_400"));
        verify(mapper, never()).toResponse(any());
    }

    @Test
    void optionalDetailOfKb001AtIdOneIsAlsoRejected() throws Exception {
        MockMvc mvc = mvc(examFee(1));

        mvc.perform(get("/api/services/optional/1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").value("EXAM_FEE_400"));
    }

    @Test
    void optionalDetailOfOrdinaryServicesStillReturns200WithRoomNames() throws Exception {
        HealthPlan lab = plan(9, "XN-9", HealthPlan.ServiceType.XET_NGHIEM, "50000", true, room("Phong XN", "A09"));
        HealthPlan pkg = plan(1, "PKLT-DV-01", HealthPlan.ServiceType.DICH_VU, "150000", true, null);
        pkg.getHealthPlanDetails().add(new healthPlanDetail(null, pkg, lab));
        MockMvc mvc = mvc(pkg, lab, examFee(7));

        mvc.perform(get("/api/services/optional/9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(9))
                .andExpect(jsonPath("$.data.roomName").value("Phong XN - A09"));
        mvc.perform(get("/api/services/optional/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.subPlans[0].roomName").value("Phong XN - A09"));
    }

    @Test
    void plainReadOfKb001ByIdIsKeptForInternalAndHistoricalUse() throws Exception {
        MockMvc mvc = mvc(examFee(7));

        mvc.perform(get("/api/services/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("KB001"));
    }
}
