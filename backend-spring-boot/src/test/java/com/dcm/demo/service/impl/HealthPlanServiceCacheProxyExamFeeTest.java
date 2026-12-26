package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.HealthPlanMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.RoomRepository;
import com.dcm.demo.service.interfaces.HealthPlanService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static com.dcm.demo.service.impl.ExamFeeFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * findDetail() (endpoint /services/optional/{id}) gọi qua Spring cache proxy thật: context Spring tối thiểu với
 * {@code @EnableCaching} và cache trong bộ nhớ (ConcurrentMapCacheManager), repository mock. Không dựng Spring Boot,
 * không kết nối DB/Redis, không nạp cấu hình ứng dụng. Entry nạp sẵn vào cache giả lập dữ liệu tồn lưu từ bản trước.
 */
class HealthPlanServiceCacheProxyExamFeeTest {

    @Configuration
    @EnableCaching
    static class InMemoryCacheConfig {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager("healthPlans", "healthPlans2");
        }
    }

    private final ExaminationServiceRepository repository = mock(ExaminationServiceRepository.class);
    private final HealthPlanMapper mapper = mock(HealthPlanMapper.class);
    private AnnotationConfigApplicationContext context;
    private HealthPlanService service;
    private CacheManager cacheManager;

    private void start(HealthPlan... plans) {
        catalog(repository, plans); // chỉ dùng phần stub repository
        when(mapper.toResponse(any())).thenAnswer(inv -> response(inv.<HealthPlan>getArgument(0).getId(),
                inv.<HealthPlan>getArgument(0).getCode(), null));
        context = new AnnotationConfigApplicationContext();
        context.register(InMemoryCacheConfig.class);
        context.registerBean(ExaminationServiceRepository.class, () -> repository);
        context.registerBean(HealthPlanMapper.class, () -> mapper);
        context.registerBean(RoomRepository.class, () -> mock(RoomRepository.class));
        context.registerBean(ParamRepository.class, () -> mock(ParamRepository.class));
        context.registerBean(HealthPlanServiceImpl.class);
        context.refresh();
        service = context.getBean(HealthPlanService.class);
        cacheManager = context.getBean(CacheManager.class);
        assertThat(AopUtils.isAopProxy(service)).as("service phải đi qua Spring proxy").isTrue();
    }

    @AfterEach
    void close() {
        if (context != null) {
            context.close();
        }
    }

    private static HealthPlanResponse response(Integer id, String code, String roomName) {
        HealthPlanResponse response = new HealthPlanResponse();
        response.setId(id);
        response.setCode(code);
        response.setRoomName(roomName);
        return response;
    }

    private Cache optionalCache() {
        return cacheManager.getCache("healthPlans");
    }

    @Test
    void cachedKb001ResponseDoesNotBypassTheOptionalGuard() {
        start(ordinaryPackage(1), examFee(7));
        HealthPlanResponse stale = response(7, "KB001", "Phong cu - X01");
        optionalCache().put(7, stale);

        assertAppError(() -> service.findDetail(7), ErrorCode.EXAM_FEE_PLAN_RESERVED);

        verify(repository).findById(7);
        assertThat(optionalCache().get(7).get()).isSameAs(stale); // không xóa/ghi đè cache tồn lưu
    }

    @Test
    void cachedResponseOfAPackageContainingKb001StillFailsTheConfigCheck() {
        HealthPlan kb = examFee(7);
        start(ordinaryPackage(1, kb), kb);
        HealthPlanResponse stalePackage = response(1, "PKLT-DV-01", null);
        stalePackage.setSubPlans(List.of(response(7, "KB001", "Phong cu - X01")));
        optionalCache().put(1, stalePackage);

        assertAppError(() -> service.findDetail(1), ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        verify(repository).findById(1);
    }

    @Test
    void internalReadOfKb001StaysCachedAndAvailableWhileOptionalIsStillRejected() {
        start(ordinaryPackage(1), examFee(7));

        assertThat(service.findResponseById(7).getCode()).isEqualTo("KB001");
        assertThat(service.findResponseById(7).getCode()).isEqualTo("KB001");
        verify(repository, times(1)).findById(7); // lần 2 lấy từ cache healthPlans2 qua proxy
        assertThat(cacheManager.getCache("healthPlans2").get(7)).isNotNull();

        assertAppError(() -> service.findDetail(7), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertAppError(() -> service.findDetail(7), ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertThat(optionalCache().get(7)).isNull();
    }

    @Test
    void ordinaryServicesReturnCurrentDataEvenWhenAnOldEntryIsCached() {
        com.dcm.demo.model.Room room = room("Phong XN", "A09");
        HealthPlan lab = labTest(9, room);
        HealthPlan pkg = ordinaryPackage(1, lab);
        start(pkg, lab, examFee(7));
        optionalCache().put(9, response(9, "XN-9", "Phong cu - X01"));

        HealthPlanResponse single = service.findDetail(9);
        assertThat(single.getId()).isEqualTo(9);
        assertThat(single.getRoomName()).isEqualTo("Phong XN - A09");

        HealthPlanResponse packaged = service.findDetail(1);
        assertThat(packaged.getId()).isEqualTo(1);
        assertThat(packaged.getSubPlans()).singleElement()
                .satisfies(sub -> assertThat(sub.getRoomName()).isEqualTo("Phong XN - A09"));

        service.findDetail(9);
        verify(repository, times(2)).findById(9); // không còn phục vụ optional từ cache
        assertThat(optionalCache().get(1)).isNull();
    }
}
