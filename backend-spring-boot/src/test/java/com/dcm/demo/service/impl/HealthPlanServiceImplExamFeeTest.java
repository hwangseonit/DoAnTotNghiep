package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.HealthPlanRequest;
import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.HealthPlanMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.RoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/** Resolver KB001, predicate nhận diện, lọc danh sách lựa chọn và bảo vệ mục nội bộ trong HealthPlanServiceImpl. */
class HealthPlanServiceImplExamFeeTest {

    private ExaminationServiceRepository repository;
    private HealthPlanMapper mapper;
    private HealthPlanServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(ExaminationServiceRepository.class);
        mapper = mock(HealthPlanMapper.class);
        when(mapper.toResponse(any())).thenAnswer(inv -> {
            HealthPlan plan = inv.getArgument(0);
            HealthPlanResponse response = new HealthPlanResponse();
            if (plan.getId() != null) { // bản ghi mới tạo trong test chưa có ID (save() mock không cấp)
                response.setId(plan.getId());
            }
            response.setCode(plan.getCode());
            return response;
        });
        service = new HealthPlanServiceImpl(repository, mapper, mock(RoomRepository.class), mock(ParamRepository.class));
    }

    private void rows(HealthPlan... plans) {
        catalogInto(plans);
    }

    private void catalogInto(HealthPlan... plans) {
        // Chỉ dùng phần stub repository của fixtures; service dùng mapper riêng của test này.
        ExamFeeFixtures.catalog(repository, plans);
    }

    // ---------------------------------------------------------------- resolver

    @Test
    void resolverFindsKb001ByCodeWhenItsIdIsNotOneAndIdOneIsAnOrdinaryPackage() {
        HealthPlan pkg = ordinaryPackage(1);
        HealthPlan kb = examFee(7);
        rows(pkg, kb);

        assertThat(service.getExamFeePlan()).isSameAs(kb);
        verify(repository).findAllByCode("KB001");
        verify(repository, never()).findById(anyInt());
    }

    @Test
    void resolverFindsKb001WhenItHappensToHaveIdOne() {
        HealthPlan kb = examFee(1);
        rows(kb, ordinaryPackage(2));

        assertThat(service.getExamFeePlan()).isSameAs(kb);
    }

    @Test
    void resolverAcceptsLowerCaseCodeReturnedByCaseInsensitiveCollation() {
        HealthPlan kb = examFee(7);
        kb.setCode("kb001");
        rows(ordinaryPackage(1), kb);

        assertThat(service.getExamFeePlan()).isSameAs(kb);
    }

    @Test
    void resolverReportsMissingKb001EvenWhenIdOneExists() {
        rows(ordinaryPackage(1), labTest(2, room("P", "A2")));

        assertAppError(() -> service.getExamFeePlan(), ErrorCode.EXAM_FEE_PLAN_MISSING);
    }

    @Test
    void resolverReportsDuplicatedKb001() {
        HealthPlan second = examFee(8);
        second.setCode("kb001");
        rows(examFee(7), second);

        assertAppError(() -> service.getExamFeePlan(), ErrorCode.EXAM_FEE_PLAN_DUPLICATED);
    }

    @TestFactory
    Stream<DynamicTest> resolverRejectsKb001ThatBreaksTheContract() {
        Map<String, Consumer<HealthPlan>> cases = new LinkedHashMap<>();
        cases.put("loại DICH_VU", p -> p.setType(HealthPlan.ServiceType.DICH_VU));
        cases.put("loại CHUYEN_KHOA", p -> p.setType(HealthPlan.ServiceType.CHUYEN_KHOA));
        cases.put("loại XET_NGHIEM", p -> p.setType(HealthPlan.ServiceType.XET_NGHIEM));
        cases.put("loại null", p -> p.setType(null));
        cases.put("giá khác 0", p -> p.setPrice(new java.math.BigDecimal("100000")));
        cases.put("giá null", p -> p.setPrice(null));
        cases.put("status=true", p -> p.setStatus(true));
        cases.put("status null", p -> p.setStatus(null));
        cases.put("có phòng", p -> p.setRoom(room("P", "A1")));
        cases.put("chưa có ID", p -> p.setId(null));
        return cases.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            setUp();
            HealthPlan kb = examFee(7);
            c.getValue().accept(kb);
            rows(ordinaryPackage(1), kb);
            assertAppError(() -> service.getExamFeePlan(), ErrorCode.EXAM_FEE_PLAN_INVALID);
        }));
    }

    @Test
    void resolverDoesNotCacheTheEntity() {
        rows(examFee(7));
        service.getExamFeePlan();
        service.getExamFeePlan();
        verify(repository, times(2)).findAllByCode("KB001");
    }

    // ---------------------------------------------------------------- predicate

    @Test
    void predicateIsByCodeOnlyNullSafeAndIgnoresIdAndStatus() {
        assertThat(HealthPlan.isExamFee(null)).isFalse();
        assertThat(HealthPlan.isExamFee(plan(1, null, HealthPlan.ServiceType.KHAC, "0", false, null))).isFalse();
        assertThat(HealthPlan.isExamFee(ordinaryPackage(1))).isFalse();
        assertThat(HealthPlan.isExamFee(examFee(1))).isTrue();
        assertThat(HealthPlan.isExamFee(examFee(42))).isTrue();
        HealthPlan active = examFee(7);
        active.setStatus(true);
        assertThat(HealthPlan.isExamFee(active)).isTrue();
        HealthPlan noStatus = examFee(7);
        noStatus.setStatus(null);
        assertThat(HealthPlan.isExamFee(noStatus)).isTrue();
        assertThat(HealthPlan.isExamFeeCode("kb001")).isTrue();
        assertThat(HealthPlan.isExamFeeCode("KB001 ")).isFalse();
        assertThat(HealthPlan.isExamFeeCode("KB0011")).isFalse();
        assertThat(HealthPlan.isExamFeeCode("")).isFalse();
        assertThat(HealthPlan.isExamFeeCode(null)).isFalse();
    }

    // ---------------------------------------------------------------- danh sách lựa chọn

    @Test
    @SuppressWarnings("unchecked")
    void selectionListsHideKb001ButKeepNullCodeAndIdOne() {
        HealthPlan nullCode = plan(3, null, HealthPlan.ServiceType.XET_NGHIEM, "1", true, null);
        HealthPlan kbActive = examFee(7);
        kbActive.setStatus(true); // kể cả khi status bị bật, danh sách vẫn ẩn KB001
        when(repository.findAll(any(Specification.class), any(Sort.class)))
                .thenReturn(List.of(ordinaryPackage(1), kbActive, nullCode));

        assertThat(service.getAllService(null, null)).extracting(HealthPlanResponse::getId).containsExactly(1, 3);
        assertThat(service.displayClientHealthPlans(null)).extracting(HealthPlanResponse::getId).containsExactly(1, 3);
    }

    @Test
    void adminPagedListPassesTheReservedCodeToTheNullSafeQuery() {
        when(repository.findAll(any(), any(), any(), any(), any(), any(Pageable.class))).thenReturn(Page.empty());

        service.getAllService(null, null, null, null, Pageable.unpaged());

        verify(repository).findAll(isNull(), isNull(), isNull(), isNull(), eq("KB001"), any(Pageable.class));
    }

    // ---------------------------------------------------------------- bảo vệ mục nội bộ

    @Test
    void assertSelectableBlocksKb001AndPackagesContainingIt() {
        HealthPlan kb = examFee(7);
        assertAppError(() -> service.assertSelectable(kb), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertAppError(() -> service.assertSelectable(ordinaryPackage(1, kb)), ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);

        service.assertSelectable(ordinaryPackage(1, labTest(9, room("P", "A9"))));
        service.assertSelectable(plan(3, null, HealthPlan.ServiceType.XET_NGHIEM, "1", true, null));
        service.assertSelectable(examFeeLookalikeAtIdOneWithOtherCode());
    }

    private static HealthPlan examFeeLookalikeAtIdOneWithOtherCode() {
        HealthPlan plan = plan(1, "KHAC-01", HealthPlan.ServiceType.KHAC, "0", false, null);
        plan.setName("Phí khám bệnh");
        return plan;
    }

    @Test
    void updateDeleteAndOverwriteOfKb001AreRejectedWithoutWriting() {
        rows(ordinaryPackage(1), examFee(7));

        HealthPlanRequest update = new HealthPlanRequest();
        update.setId(7);
        update.setName("Doi ten");
        assertAppError(() -> service.update(update), ErrorCode.EXAM_FEE_PLAN_RESERVED);

        assertAppError(() -> service.delete(7), ErrorCode.EXAM_FEE_PLAN_RESERVED);

        HealthPlanRequest overwrite = new HealthPlanRequest();
        overwrite.setId(7);
        overwrite.setName("Ghi de qua POST");
        when(mapper.toEntity(overwrite)).thenReturn(plan(7, null, HealthPlan.ServiceType.KHAC, "0", true, null));
        assertAppError(() -> service.create(overwrite), ErrorCode.EXAM_FEE_PLAN_RESERVED);

        verify(repository, never()).save(any());
        verify(repository, never()).deleteById(any());
    }

    /**
     * Phòng vệ: HealthPlanRequest hiện không có trường code và create() tự sinh mã "HP-…", nên request JSON thật không
     * tạo được KB001. Test chỉ dựng mapper trả entity KB001 để kiểm tra guard, không đại diện cho một request thật.
     */
    @Test
    void createWithReservedCodeIsRejected() {
        rows(ordinaryPackage(1));
        HealthPlanRequest request = new HealthPlanRequest();
        request.setName("Tao KB001");
        HealthPlan mapped = plan(null, "kb001", HealthPlan.ServiceType.KHAC, "0", false, null);
        when(mapper.toEntity(request)).thenReturn(mapped);

        assertAppError(() -> service.create(request), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        verify(repository, never()).save(any());
    }

    @Test
    void createPackageWithKb001ComponentIsRejected() {
        HealthPlan kb = examFee(7);
        HealthPlan lab = labTest(9, room("P", "A9"));
        rows(kb, lab);
        HealthPlanRequest request = new HealthPlanRequest();
        request.setName("Goi moi");
        request.setDetailIds(List.of(9, 7));
        when(mapper.toEntity(request)).thenReturn(plan(null, null, HealthPlan.ServiceType.DICH_VU, "1", true, null));
        when(repository.findAllById(List.of(9, 7))).thenReturn(List.of(lab, kb));

        assertAppError(() -> service.create(request), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        verify(repository, never()).save(any());
    }

    @Test
    void ordinaryServiceWithIdOneCanStillBeUpdatedAndDeleted() {
        HealthPlan lab = labTest(1, room("P", "A1"));
        rows(lab, examFee(7));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        HealthPlanRequest update = new HealthPlanRequest();
        update.setId(1);
        update.setName("Ten moi");
        update.setPrice(new java.math.BigDecimal("60000"));
        service.update(update);
        assertThat(lab.getName()).isEqualTo("Ten moi");

        service.delete(1);
        verify(repository).deleteById(1);
    }

    // ---------------------------------------------------------------- chi tiết optional (/services/optional/{id})

    @Test
    void optionalDetailRejectsKb001BeforeTheRoomBuilderWhateverItsId() {
        for (int id : new int[]{1, 7, 42}) {
            setUp();
            rows(ordinaryPackage(id == 1 ? 2 : 1), examFee(id));

            assertAppError(() -> service.findDetail(id), ErrorCode.EXAM_FEE_PLAN_RESERVED);
            verify(mapper, never()).toResponse(any());
        }
    }

    @Test
    void optionalDetailRejectsAPackageContainingKb001() {
        HealthPlan kb = examFee(7);
        rows(ordinaryPackage(1, kb), kb);

        assertAppError(() -> service.findDetail(1), ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        verify(mapper, never()).toResponse(any());
    }

    @Test
    void optionalDetailOfOrdinaryServicesKeepsTheExistingRoomBuilder() {
        HealthPlan lab = labTest(9, room("Phong XN", "A09"));
        HealthPlan pkg = ordinaryPackage(1, lab);
        rows(pkg, lab, examFee(7));

        HealthPlanResponse single = service.findDetail(9);
        assertThat(single.getId()).isEqualTo(9);
        assertThat(single.getRoomName()).isEqualTo("Phong XN - A09");

        HealthPlanResponse packaged = service.findDetail(1);
        assertThat(packaged.getId()).isEqualTo(1);
        assertThat(packaged.getSubPlans()).singleElement()
                .satisfies(sub -> assertThat(sub.getRoomName()).isEqualTo("Phong XN - A09"));
    }

    @Test
    void sharedFindByIdAndPlainReadOfKb001StayAvailableForInternalUse() {
        HealthPlan kb = examFee(7);
        rows(ordinaryPackage(1), kb);

        assertThat(service.findById(7)).isSameAs(kb);
        assertThat(service.findResponseById(7).getCode()).isEqualTo("KB001");
    }

    @Test
    void createOrdinaryPackageFromNormalComponentsStillWorks() {
        HealthPlan lab = labTest(9, room("P", "A9"));
        rows(lab, examFee(7));
        HealthPlanRequest request = new HealthPlanRequest();
        request.setName("Goi moi");
        request.setDetailIds(List.of(9));
        HealthPlan mapped = plan(null, null, HealthPlan.ServiceType.DICH_VU, "1", true, null);
        when(mapper.toEntity(request)).thenReturn(mapped);
        when(repository.findAllById(List.of(9))).thenReturn(List.of(lab));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.create(request);

        verify(repository).save(mapped);
        assertThat(mapped.getCode()).startsWith("HP-");
        assertThat(mapped.getHealthPlanDetails()).singleElement()
                .satisfies(d -> assertThat(d.getServiceDetail()).isSameAs(lab));
    }
}
