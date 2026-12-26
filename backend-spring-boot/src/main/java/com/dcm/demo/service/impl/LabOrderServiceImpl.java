package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.LabOrderRequest;
import com.dcm.demo.dto.response.LabOrderResponse;
import com.dcm.demo.dto.response.LabResultResponse;
import com.dcm.demo.dto.response.ParamResponse;
import com.dcm.demo.dto.response.ResultDetailResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.LabOrderMapper;
import com.dcm.demo.mapper.LabResultMapper;
import com.dcm.demo.mapper.ParamMapper;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.service.interfaces.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class LabOrderServiceImpl implements LabOrderService {
    private final LabOrderRepository repository;
    private final UserService userService;
    private final HealthPlanService healthPlanService;
    private final MedicalRecordService medicalRecordService;
    private final DoctorService doctorService;
    private final LabOrderMapper mapper;
    private final LabResultMapper labResultMapper;
    private final InvoiceService invoiceService;
    private final DepartmentService departmentService;
    private final ParamMapper paramMapper;
    private final ImageLabRepository imageLabRepository;
    /** Thành phần gói theo phiên bản (D8-PKG đơn giản); tùy chọn, null = chỉ cấu hình gói cũ. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.pkg.PackageComponents packageComponents;

    @Override
    public List<LabOrderResponse> getAll() {
        return repository.findAll()
                .stream()
                .map(this::buildResponse)
                .toList();
    }

    @Override
    public List<ParamResponse> getParamsByLabOrderId(Integer labOrderId) {
        LabOrder labOrder = repository.findById(labOrderId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy phiếu chỉ định"));
        HealthPlan healthPlan = labOrder.getHealthPlan();
        List<HealthPlanParam> params = healthPlan.getHealthPlanParams();
        return params.stream()
                .map(planParam -> paramMapper.toResponse(planParam.getParam()))
                .toList();
    }

    @Override
    public List<LabOrderResponse> getByDoctorPerforming(String keyword, LocalDate date, LabOrder.TestStatus status) {
        User user = userService.getCurrentUser();
        Integer doctorId = user.getDoctor() != null ? user.getDoctor().getId() : 0;

        LocalDateTime from = null, to = null;
        if (date != null) {
            from = date.atStartOfDay();
            to = date.plusDays(1).atStartOfDay();
        }

        return repository.findAll(doctorId, keyword, from, to, status, HealthPlan.EXAM_FEE_CODE)
                .stream()
                .map(this::buildResponse)
                .toList(
                );
    }

    @Override
    @Transactional
    public Page<LabOrderResponse> getByDoctorPerforming(String keyword, LocalDate date, LabOrder.TestStatus status, Pageable pageable) {
        User user = userService.getCurrentUser();
        Doctor doctor = user.getDoctor();
        Department department = doctor.getDepartment();

        LocalDateTime from = null, to = null;
        if (date != null) {
            from = date.atStartOfDay();
            to = date.plusDays(1).atStartOfDay();
        }

        return repository.findAllWithPagination(department.getId(), keyword, from, to, status, HealthPlan.EXAM_FEE_CODE, pageable)
                .map(this::buildResponse);
    }

    @Override
    public List<LabOrder> findByIds(List<Integer> ids) {
        return repository.findAllById(ids);
    }

    @Override
    public LabOrderResponse findByRecordCode(String code) {
        return repository.findByMedicalRecordCode(code)
                .map(mapper::toResponse)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy phiếu chỉ định"));
    }


    public LabOrderResponse buildResponse(LabOrder labOrder) {
        HealthPlan healthPlan = labOrder.getHealthPlan();
        LabResultResponse labOrderResult = getLabResultResponse(labOrder);
        return LabOrderResponse.builder()
                .id(labOrder.getId())
                .code(labOrder.getCode())
                .recordId(labOrder.getMedicalRecord().getId())
                .healthPlanId(healthPlan.getId())
                .healthPlanName(healthPlan.getName())
                .price(labOrder.getPrice())
                .doctorOrdered(labOrder.getOrderingDoctor() != null ? labOrder.getOrderingDoctor().getPosition() : null)
                .doctorPerformed(labOrder.getPerformingDoctor() != null ? labOrder.getPerformingDoctor().getPosition() : null)
                .doctorPerformedId(labOrder.getPerformingDoctor() != null ? labOrder.getPerformingDoctor().getId() : null)
                .room(labOrder.getRoom())
                .status(labOrder.getStatus())
                .diagnosis(labOrder.getDiagnosis())
                .orderDate(labOrder.getOrderDate())
                .expectedResultDate(labOrder.getExpectedResultDate())
                .labResultResponse(labOrderResult)
                .build();
    }

    private LabResultResponse getLabResultResponse(LabOrder labOrder) {
        if (labOrder.getLabResult() == null) {
            return null;
        }

        LabResult labResult = labOrder.getLabResult();
        List<ResultDetailResponse> resultDetailResponse = labResult.getLabResultDetails().stream()
                .map(it -> {
                    ResultDetailResponse response = new ResultDetailResponse();
                    response.setId(it.getId());
                    response.setName(it.getName());
                    response.setUnit(it.getUnit());
                    response.setRange(it.getRange());
                    response.setValue(it.getValue());
                    response.setRangeStatus(it.getRangeStatus());
                    return response;
                })
                .toList();
        LabResultResponse labResultResponse = labResultMapper.toResponse(labResult);
        labResultResponse.setParamResults(resultDetailResponse);
        List<String> urls = imageLabRepository.findByLabResultId(labResult.getId()).stream()
                .map(ImageLab::getUrl)
                .toList();
        labResultResponse.setUrls(urls);
        return labResultResponse;
    }
    @Override
    public LabOrder findById(Integer id) {
        return repository.findById(id).orElseThrow(() -> new RuntimeException("Không tìm thấy phiếu chỉ định2"));
    }

    @Override
    public LabOrderResponse findResponseById(Integer id) {
        return buildResponse(repository.findById(id).orElseThrow(() -> new RuntimeException("Không tìm thấy phiếu chỉ định3")));
    }

    @Override
    public LabOrderResponse fetchAndMarkProcessingLabOrder(Integer id) {
        LabOrder labOrder = repository.findById(id).orElseThrow(() -> new RuntimeException("Không tìm thấy phiếu chỉ định"));

//      lay user hien tai muon truy cap
        User user = userService.getCurrentUser();

        if (labOrder.getStatus().equals(LabOrder.TestStatus.DANG_THUC_HIEN)
                && !Objects.equals(labOrder.getPerformingDoctor().getId(), user.getDoctor().getId())) {
            throw new RuntimeException("Phiếu chỉ định đang được thực hiện bởi bac si " + labOrder.getPerformingDoctor().getFullName());
        }
        if (labOrder.getStatus().equals(LabOrder.TestStatus.CHO_THUC_HIEN)) {
            labOrder.setStatus(LabOrder.TestStatus.DANG_THUC_HIEN);
            labOrder.setPerformingDoctor(user.getDoctor());
            labOrder.setOrderDate(LocalDateTime.now());
            labOrder.setExpectedResultDate(LocalDateTime.now().plusHours(1));
            repository.save(labOrder);
            return buildResponse(labOrder);
        }
        return buildResponse(labOrder);
    }

    @Override
    public void createLabOrderFromHealthPlan(MedicalRecord medicalRecord, Integer healthPlanId) {
        log.info("Create lab order from health plan id: {}", healthPlanId);
//      kham cu the bac si
        HealthPlan healthPlan = healthPlanService.getExamFeePlan();
        if (healthPlanId == null || healthPlanId == 0) {
            buildEntity(medicalRecord, medicalRecord.getDoctor(), healthPlan, null, medicalRecord.getFee(), null);
            return;
        }

        HealthPlan healthPlanPrimary = healthPlanService.findById(healthPlanId);
//      KB001 / goi chua KB001 khong duoc chon truc tiep; kiem tra phong truoc lan ghi dau tien
        healthPlanService.assertSelectable(healthPlanPrimary);
        if (!healthPlanPrimary.getType().equals(HealthPlan.ServiceType.DICH_VU)) {
            requireRoom(healthPlanPrimary);
        } else if (healthPlanPrimary.getHealthPlanDetails() != null) {
            healthPlanPrimary.getHealthPlanDetails().forEach(detail -> requireRoom(detail.getServiceDetail()));
        }
//      kham chi dinh / chuyen khoa (khong can chon bac si)
        if (!healthPlanPrimary.getType().equals(HealthPlan.ServiceType.DICH_VU)) {
            if (!healthPlanPrimary.getType().equals(HealthPlan.ServiceType.CHUYEN_KHOA)) {
                buildEntity(medicalRecord, null, healthPlan, null, BigDecimal.ZERO, null);
            }
            log.info("Create cdxn: {}", healthPlanId);
            buildEntity(medicalRecord, null, healthPlanPrimary, null, healthPlanPrimary.getPrice(), null);
            return;
        }

//      goi kham
        List<healthPlanDetail> healthPlanDetails = healthPlanPrimary.getHealthPlanDetails();
        if (healthPlanDetails != null && !healthPlanDetails.isEmpty()) {
            healthPlanDetails.forEach(detail -> {
                buildEntity(medicalRecord, null, detail.getServiceDetail(), detail.getService(), BigDecimal.ZERO, null);
            });
        }

    }

    @Override
    @Transactional
    public void delete(LabOrder labOrder, List<LabOrder> labsOfRecord, Invoice invoice, List<InvoiceDetail> invoiceLines) {
        // MW-LAB-DUPLICATE-1-fix1: MỌI quyết định dựa trên bản ghi caller vừa đọc khóa (chỉ định đích, mọi chỉ định của phiếu,
        // hóa đơn, mọi dòng phí) — không đọc lại bằng truy vấn thường (snapshot) hay collection của hóa đơn.
        HealthPlan service = labOrder == null ? null : labOrder.getHealthPlan();
        if (labOrder == null || labOrder.getId() == null || invoice == null || service == null || service.getId() == null
                || labsOfRecord == null || invoiceLines == null) {
            throw new AppException(ErrorCode.LAB_UNRECONCILED);
        }
        List<InvoiceDetail> lines = invoiceLines;
        for (InvoiceDetail it : lines) {
            if (it == null || (it.getInvoice() != null && !Objects.equals(it.getInvoice().getId(), invoice.getId()))) {
                throw new AppException(ErrorCode.LAB_UNRECONCILED);   // dòng không thuộc hóa đơn đã khóa
            }
        }

        // MEDICAL-WORKFLOW-1: so id dịch vụ thành phần với dịch vụ của chỉ định (không so với id phiếu). MW-LAB-DUPLICATE-1:
        // xét MỌI dòng gói của hóa đơn (trước đây chỉ dòng gói cuối cùng).
        for (InvoiceDetail line : lines) {
            HealthPlan linePlan = line.getHealthPlan();
            // Lịch đã chốt phiên bản gói: CHỈ xét danh sách xét nghiệm của đúng phiên bản đó (kể cả rỗng), không xét cấu hình cũ.
            java.util.Optional<List<Integer>> locked = linePlan == null || packageComponents == null ? java.util.Optional.empty()
                    : packageComponents.labServiceIds(linePlan, labOrder.getMedicalRecord());
            if (locked.isPresent()) {
                if (locked.get().contains(service.getId())) {
                    throw new AppException(ErrorCode.LAB_PACKAGE_ITEM);
                }
                continue;
            }
            // Phiếu thiếu versionId: cấu hình thành phần cũ
            if (linePlan != null && linePlan.getType() == HealthPlan.ServiceType.DICH_VU && linePlan.getHealthPlanDetails() != null) {
                for (healthPlanDetail component : linePlan.getHealthPlanDetails()) {
                    if (component.getServiceDetail() != null && Objects.equals(component.getServiceDetail().getId(), service.getId())) {
                        throw new AppException(ErrorCode.LAB_PACKAGE_ITEM);
                    }
                }
            }
        }

        // MW-LAB-DUPLICATE-1: chỉ xóa khi xác định được ĐÚNG MỘT dòng phí của chính chỉ định này. Dòng phí không có cột trỏ
        // tới chỉ định (chỉ nối qua cặp hóa đơn–dịch vụ), nên trùng/thiếu/nhiều dòng là mơ hồ: từ chối, không chọn thay.
        // Mọi kiểm tra chạy TRƯỚC lần ghi đầu tiên nên từ chối không đổi dữ liệu.
        List<LabOrder> sameService = labsOfRecord.stream()
                .filter(it -> it.getHealthPlan() != null && Objects.equals(it.getHealthPlan().getId(), service.getId()))
                .toList();
        List<InvoiceDetail> sameLines = lines.stream()
                .filter(it -> it.getHealthPlan() != null && Objects.equals(it.getHealthPlan().getId(), service.getId()))
                .toList();
        if (sameService.size() != 1 || !Objects.equals(sameService.get(0).getId(), labOrder.getId()) || sameLines.size() != 1) {
            throw new AppException(ErrorCode.LAB_UNRECONCILED);
        }
        InvoiceDetail line = sameLines.get(0);
        if (line.getStatus() == InvoiceDetail.Status.DA_THANH_TOAN || line.getStatus() == InvoiceDetail.Status.THANH_TOAN_MOT_PHAN
                || (line.getPaidAmount() != null && line.getPaidAmount().signum() > 0)) {
            throw new AppException(ErrorCode.LAB_PAID);
        }
        BigDecimal fee = line.getFee();
        BigDecimal total = invoice.getTotalAmount();
        BigDecimal paid = invoice.getPaidAmount();
        if (line.getStatus() != InvoiceDetail.Status.CHUA_THANH_TOAN || line.getPaidAmount() == null || fee == null
                || labOrder.getPrice() == null || fee.compareTo(labOrder.getPrice()) != 0
                || total == null || paid == null || total.subtract(fee).compareTo(paid) < 0) {
            throw new AppException(ErrorCode.LAB_UNRECONCILED);
        }
        BigDecimal sumOfLines = BigDecimal.ZERO;
        for (InvoiceDetail it : lines) {
            if (it.getFee() == null) {
                throw new AppException(ErrorCode.LAB_UNRECONCILED);
            }
            sumOfLines = sumOfLines.add(it.getFee());
        }
        if (sumOfLines.compareTo(total) != 0) {
            throw new AppException(ErrorCode.LAB_UNRECONCILED);   // tổng hóa đơn không bằng tổng các dòng: không bảo toàn tiền được
        }

        invoiceService.removeInvoiceDetail(invoice, line);   // đúng dòng phí đã đối soát (bản ghi đã khóa), không xóa theo dịch vụ
        repository.deleteById(labOrder.getId());
        invoiceService.updateTotal(invoice, fee.negate());
    }

    @Override
    public void save(LabOrder labOrder) {
        repository.save(labOrder);
    }

    @Override
    @Transactional
    public void createLabOrder(LabOrderRequest request) {
        MedicalRecord medicalRecord = medicalRecordService.findById(request.getRecordId());
        HealthPlan healthPlan = healthPlanService.findById(request.getHealthPlanId());
        healthPlanService.assertSelectable(healthPlan);

        if (request.getPerformingDoctorId() != null) {
            Doctor doctor = doctorService.findById(request.getPerformingDoctorId());
            buildEntity(medicalRecord, doctor, healthPlan, null, healthPlan.getPrice(), request.getDiagnosis());
        } else {
            buildEntity(medicalRecord, null, healthPlan, null, healthPlan.getPrice(), request.getDiagnosis());
        }

        Invoice invoice = medicalRecord.getInvoice();
        invoiceService.buildInvoiceDetail(
                invoice,
                healthPlan.getId(),
                healthPlan.getPrice(),
                InvoiceDetail.Status.CHUA_THANH_TOAN,
                Invoice.PaymentMethod.TIEN_MAT,
                BigDecimal.ZERO
        );
        invoiceService.updateTotal(invoice, healthPlan.getPrice());
    }

    @Override
    public void updateLabOrder(LabOrderRequest request) {
        LabOrder labOrder = findById(request.getId());
        if (request.getPerformingDoctorId() != null) {
            Doctor doctor = new Doctor();
            doctor.setId(request.getPerformingDoctorId());
            labOrder.setPerformingDoctor(doctor);
        }

        repository.save(labOrder);
    }

    @Override
    public void updateStatus(Integer id, LabOrder.TestStatus status) {
        LabOrder labOrder = findById(id);
        labOrder.setStatus(status);
        repository.save(labOrder);
    }

    private void buildEntity(MedicalRecord medicalRecord, Doctor doctor, HealthPlan healthPlan, HealthPlan parent, BigDecimal price, String diagnosis) {
        LabOrder labOrder = new LabOrder();
        labOrder.setMedicalRecord(medicalRecord);
        labOrder.setCode("XN" + System.currentTimeMillis());
        labOrder.setHealthPlan(healthPlan);
        labOrder.setOrderingDoctor(medicalRecord.getDoctor());
        labOrder.setPerformingDoctor(doctor);
        labOrder.setPrice(price);
        labOrder.setDiagnosis(diagnosis);
//        labOrder.setHealthPlanParent(parent);
        if (doctor != null) {
            Department department = doctor.getDepartment();
            labOrder.setRoom(departmentService.getRoomFromDepartment(department));
        } else if (HealthPlan.isExamFee(healthPlan)) {
//          dong phi noi bo khong co bac si: khong gan phong
            labOrder.setRoom(null);
        } else {
            Room room = requireRoom(healthPlan);
            labOrder.setRoom(room.getRoomName() + " - " + room.getRoomNumber());
        }
        if (HealthPlan.isExamFee(healthPlan)) {
            labOrder.setStatus(LabOrder.TestStatus.HOAN_THANH);
            labOrder.setOrderDate(LocalDateTime.now().minusHours(1));
            labOrder.setExpectedResultDate(LocalDateTime.now());
        }
        repository.save(labOrder);
    }

    /** Chỉ định không có bác sĩ thực hiện dùng phòng của chính dịch vụ; thiếu phòng là lỗi cấu hình, không fallback. */
    private static Room requireRoom(HealthPlan healthPlan) {
        Room room = healthPlan.getRoom();
        if (room == null) {
            throw new AppException(ErrorCode.HEALTH_PLAN_ROOM_MISSING);
        }
        return room;
    }
}
