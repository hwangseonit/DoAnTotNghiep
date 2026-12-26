package com.dcm.demo.service.interfaces;

import com.dcm.demo.dto.request.HealthPlanRequest;
import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.dto.response.ParamResponse;
import com.dcm.demo.model.HealthPlan;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;

public interface HealthPlanService {
    List<HealthPlanResponse> getAllService(String keyword, HealthPlan.ServiceType type);
    Page<HealthPlanResponse> getAllService(String keyword, BigDecimal priceFrom, BigDecimal priceTo,HealthPlan.ServiceType type, Pageable pageable);
    HealthPlan findById(Integer id);

    /** Tra mục phí khám nội bộ theo mã KB001 và kiểm tra hợp đồng; thiếu/trùng/sai cấu hình → AppException. */
    HealthPlan getExamFeePlan();

    /** Chặn chọn trực tiếp KB001 và gói khám có thành phần KB001 ở các luồng do người dùng chọn dịch vụ. */
    void assertSelectable(HealthPlan healthPlan);
    List<HealthPlanResponse> displayClientHealthPlans(HealthPlan.ServiceType type);
    HealthPlanResponse findResponseById(Integer id);
    HealthPlanResponse findDetail(Integer id);
    List<ParamResponse> findParamsByServiceId(Integer serviceId);
    HealthPlanResponse create(HealthPlanRequest request);
    HealthPlanResponse update(HealthPlanRequest request);
    void delete(Integer id);
}
