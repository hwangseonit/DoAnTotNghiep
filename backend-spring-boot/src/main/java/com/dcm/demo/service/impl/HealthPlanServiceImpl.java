package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.HealthPlanRequest;
import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.dto.response.ParamResponse;
import com.dcm.demo.dto.response.SlotResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.helpers.FilterHelper;
import com.dcm.demo.mapper.HealthPlanMapper;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.RoomRepository;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.ScheduleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.redis.connection.SortParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class HealthPlanServiceImpl implements HealthPlanService {
    private final ExaminationServiceRepository repository;
    private final HealthPlanMapper mapper;
    private final RoomRepository roomRepository;
    private final ParamRepository paramRepository;
    @Override
    @Transactional
    @Cacheable(
            value = "healthPlans",
            key = "'all'",
            condition = "(#keyword == null or #keyword.isBlank()) and #type == null"
    )
    public List<HealthPlanResponse> getAllService(String keyword, HealthPlan.ServiceType type) {
        log.info("Get all Health Plans db");
        Specification<HealthPlan> spec = FilterHelper.contain(keyword, List.of("name"));
        if(type != null){
            spec = spec.and(FilterHelper.equal("type", type));
        }
        return repository.findAll(spec, Sort.by("code")).stream()
                .filter(it -> !HealthPlan.isExamFee(it))
                .map(it -> {
                    HealthPlanResponse response = mapper.toResponse(it);
                    if(it.getRoom() != null){
                     response.setRoomNumber(it.getRoom().getRoomNumber());
                    response.setRoomName(it.getRoom().getRoomName());
                    }
                
                    return response;
                })
                .toList();
    }

    @Override
    public Page<HealthPlanResponse> getAllService(String keyword, BigDecimal priceFrom, BigDecimal priceTo, HealthPlan.ServiceType type, Pageable pageable) {
        return repository.findAll(keyword, priceFrom, priceTo, type, HealthPlan.EXAM_FEE_CODE, pageable)
                .map(it -> {
                    HealthPlanResponse response = mapper.toResponse(it);
                    if(it.getRoom() != null){
                        response.setRoomNumber(it.getRoom().getRoomNumber());
                        response.setRoomName(it.getRoom().getRoomName());
                    }
                    return response;
                });
    }

    @Override
    public HealthPlan findById(Integer id) {
        return repository.findById(id).orElseThrow(() -> new RuntimeException("Health plan not found"));
    }

    @Override
    public HealthPlan getExamFeePlan() {
        List<HealthPlan> found = repository.findAllByCode(HealthPlan.EXAM_FEE_CODE).stream()
                .filter(HealthPlan::isExamFee)
                .toList();
        if (found.isEmpty()) {
            throw new AppException(ErrorCode.EXAM_FEE_PLAN_MISSING);
        }
        if (found.size() > 1) {
            throw new AppException(ErrorCode.EXAM_FEE_PLAN_DUPLICATED);
        }
        HealthPlan examFee = found.get(0);
        if (examFee.getId() == null
                || examFee.getType() != HealthPlan.ServiceType.KHAC
                || examFee.getPrice() == null || examFee.getPrice().signum() != 0
                || !Boolean.FALSE.equals(examFee.getStatus())
                || examFee.getRoom() != null) {
            throw new AppException(ErrorCode.EXAM_FEE_PLAN_INVALID);
        }
        return examFee;
    }

    @Override
    public void assertSelectable(HealthPlan healthPlan) {
        if (HealthPlan.isExamFee(healthPlan)) {
            throw new AppException(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        }
        if (healthPlan != null && containsExamFee(healthPlan.getHealthPlanDetails())) {
            throw new AppException(ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        }
    }

    private static boolean containsExamFee(List<healthPlanDetail> details) {
        return details != null && details.stream()
                .anyMatch(detail -> detail != null && HealthPlan.isExamFee(detail.getServiceDetail()));
    }

    private void rejectExamFee(Integer id) {
        if (id != null && repository.findById(id).filter(HealthPlan::isExamFee).isPresent()) {
            throw new AppException(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        }
    }

    @Override
    public List<HealthPlanResponse> displayClientHealthPlans(HealthPlan.ServiceType type) {
        Specification<HealthPlan> spec = FilterHelper.equal("status", true);
        if(type != null){
            spec = spec.and(FilterHelper.equal("type", type));
        }
        return repository.findAll(spec, Sort.by("code")).stream()
                .filter(it -> !HealthPlan.isExamFee(it))
                .map(it -> {;
                    HealthPlanResponse response = mapper.toResponse(it);
                    if(it.getRoom() != null){
                        response.setRoomNumber(it.getRoom().getRoomNumber());
                        response.setRoomName(it.getRoom().getRoomName());
                    }
                 
                    return response;
                })
                .toList();
    }

    @Override
    @Cacheable(value = "healthPlans2", key = "#id")
    public HealthPlanResponse findResponseById(Integer id) {
        log.info("Get Health Plan by id from db: {}", id);
        HealthPlan healthplan = findById(id);
        return mapper.toResponse(healthplan);
    }

    @Override
//  Khong cache: entry healthPlans[id] co san se bo qua guard ben duoi
    public HealthPlanResponse findDetail(Integer id) {
        HealthPlan healthPlan = findById(id);
//      Chi tiet de chon dich vu: chan KB001 (va goi chua KB001) truoc buildResponse, vi KB001 khong co phong
        assertSelectable(healthPlan);
        return buildResponse(healthPlan);
    }

    @Override
    public List<ParamResponse> findParamsByServiceId(Integer serviceId) {
        HealthPlan healthPlan = findById(serviceId);
        if(healthPlan.getHealthPlanParams() != null && !healthPlan.getHealthPlanParams().isEmpty()) {
            return healthPlan.getHealthPlanParams().stream()
                    .map(it -> {
                        Param param = it.getParam();
                        ParamResponse response = new ParamResponse();
                        response.setId(param.getId());
                        response.setName(param.getName());
                        response.setUnit(param.getUnit());
                        response.setRange(param.getRange());
                        return response;
                    })
                    .toList();
        }
        return null;
    }

    HealthPlanResponse buildResponse(HealthPlan healthPlan){
        HealthPlanResponse healthPlanResponse = mapper.toResponse(healthPlan);
        if(healthPlan.getType().equals(HealthPlan.ServiceType.DICH_VU)){
            List<HealthPlanResponse> subPlans = new ArrayList<>();
            List<healthPlanDetail> details = healthPlan.getHealthPlanDetails();
            for(healthPlanDetail detail : details){
                HealthPlan subPlan = detail.getServiceDetail();
                HealthPlanResponse subPlanResponse = mapper.toResponse(subPlan);
                Room room = subPlan.getRoom();
                subPlanResponse.setRoomName(room.getRoomName() + " - " + room.getRoomNumber());
                subPlans.add(subPlanResponse);
            }
            healthPlanResponse.setSubPlans(subPlans);
            // SERVICE-KSK: phòng của chính gói (nơi tiếp nhận/khám của gói, định tuyến phiếu theo khoa) cho trang chi tiết;
            // gói chưa gắn phòng (dữ liệu cũ) giữ nguyên không có phòng
            Room packageRoom = healthPlan.getRoom();
            if (packageRoom != null) {
                healthPlanResponse.setRoomNumber(packageRoom.getRoomNumber());
                healthPlanResponse.setRoomName(packageRoom.getRoomName() + " - " + packageRoom.getRoomNumber());
            }
        }else{
            // Dịch vụ chưa gắn phòng (xét nghiệm/khác tạo không chọn phòng): không có tên phòng thay vì NullPointerException (HTTP 500)
            Room room = healthPlan.getRoom();
            if (room != null) {
                healthPlanResponse.setRoomName(room.getRoomName() + " - " + room.getRoomNumber());
            }
        }
        return healthPlanResponse;
    }
    @Override
    @Transactional(rollbackFor =  Exception.class)
    @CacheEvict(value = "healthPlans", key = "'all'")
    @CachePut(value = "healthPlans", key = "#result.id")
    public HealthPlanResponse create(HealthPlanRequest request) {
        HealthPlan healthPlan = mapper.toEntity(request);
//      KB001 la muc phi noi bo: khong tao bang ma nay, khong ghi de qua POST kem id
        if (HealthPlan.isExamFee(healthPlan)) {
            throw new AppException(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        }
        rejectExamFee(request.getId());
        healthPlan.setCode("HP-" + System.currentTimeMillis());
        if(request.getRoomId() != null){
            healthPlan.setRoom(roomForService(request.getRoomId(), null));
        }
        if(request.getDetailIds() != null && !request.getDetailIds().isEmpty()){
            List<HealthPlan> components = repository.findAllById(request.getDetailIds());
            if (components.stream().anyMatch(HealthPlan::isExamFee)) {
                throw new AppException(ErrorCode.EXAM_FEE_PLAN_RESERVED);
            }
            List<healthPlanDetail> details = components.stream()
                    .map(it -> {
                        healthPlanDetail detail = new healthPlanDetail();
                        detail.setServiceDetail(it);
                        detail.setService(healthPlan);
                        return detail;
                    })
                    .toList();
            healthPlan.setHealthPlanDetails(details);
        }
        if(request.getParamIds() != null && !request.getParamIds().isEmpty()){
            List<HealthPlanParam> params = paramRepository.findAllById(request.getParamIds()).stream()
                    .map(it -> {
                        HealthPlanParam param = new HealthPlanParam();
                        param.setParam(it);
                        param.setHealthPlan(healthPlan);
                        return param;
                    }).toList();
            healthPlan.setHealthPlanParams(params);
        }
        return this.buildResponse(repository.save(healthPlan));
    }

    @Override
    @Transactional(rollbackFor =  Exception.class)
    @CacheEvict(value = "healthPlans", key = "'all'")
    @CachePut(value = "healthPlans", key = "#result.id")
    public HealthPlanResponse update(HealthPlanRequest request) {
        HealthPlan healthPlan = findById(request.getId());
        if (HealthPlan.isExamFee(healthPlan)) {
            throw new AppException(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        }
        healthPlan.setName(request.getName());
        healthPlan.setPrice(request.getPrice());
        healthPlan.setDescription(request.getDescription());

        if(request.getRoomId() != null){
            healthPlan.setRoom(roomForService(request.getRoomId(), healthPlan.getId()));
        }
        return this.buildResponse(repository.save(healthPlan));
    }

    /**
     * Quy tắc đã chốt 14/11/2026: mỗi phòng chỉ gắn MỘT dịch vụ (cột dich_vu_kham.id_phong có UNIQUE). Phòng không tồn tại →
     * SVC_400_ROOM; phòng đang gắn dịch vụ khác (không tính chính dịch vụ đang sửa) → SVC_409_ROOM_TAKEN, thay vì lỗi ràng buộc DB (HTTP 500).
     * Ràng buộc UNIQUE của DB vẫn là chốt cuối khi hai yêu cầu cùng chọn một phòng trống đồng thời.
     */
    Room roomForService(Integer roomId, Integer selfId) {
        Room room = roomRepository.findById(roomId).orElseThrow(() -> new AppException(ErrorCode.SERVICE_ROOM_NOT_FOUND));
        boolean takenByOther = repository.findAllByRoom_RoomId(roomId).stream()
                .anyMatch(other -> !java.util.Objects.equals(other.getId(), selfId));
        if (takenByOther) {
            throw new AppException(ErrorCode.SERVICE_ROOM_TAKEN);
        }
        return room;
    }

    @Override
    public void delete(Integer id) {
        rejectExamFee(id);
        repository.deleteById(id);
    }
}
