package com.dcm.demo.service.impl;

import com.dcm.demo.Utils.ConvertUtil;
import com.dcm.demo.dto.request.MedicalRequest;
import com.dcm.demo.dto.request.PaymentRequest;
import com.dcm.demo.dto.request.WebhookRequest;
import com.dcm.demo.dto.response.*;
import com.dcm.demo.enums.Event;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.MedicalMapper;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import com.dcm.demo.service.interfaces.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import com.dcm.demo.service.medical.LabResultSignal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class MedicalRecordServiceImpl implements MedicalRecordService {
    private final MedicalRecordRepository repository;
    private final DoctorService doctorService;
    private final PatientService patientService;
    private final UserService userService;
    private final RelationshipRepository relationshipRepository;
    private final HealthPlanService healthPlanService;
    private final MedicalMapper mapper;
    private final SimpMessagingTemplate messaging;
    private final InvoiceService invoiceService;
    private final InvoiceDetailRepository invoiceDetailRepository;
    private final LabOrderRepository labOrderRepository;
    private final AppointmentRepository appointmentRepository;
    /** Gói khám đặt như dịch vụ thường: thành phần theo phiên bản gói, phiếu chung của gói không có phòng cấp gói. Tùy chọn (null = chỉ luồng cũ). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dcm.demo.service.pkg.PackageComponents packageComponents;
    private BigDecimal defaultPrice = BigDecimal.valueOf(2000);


    @Override
    @Transactional
    public MedicalRecord create(MedicalRequest request) {
//      D8-R1: phieu tu lich hen chi tao qua POST /api/appointments/{id}/reception; tu choi truoc moi doc/ghi
        if (request.getAppointmentId() != null) {
            throw new AppException(ErrorCode.RECEPTION_REQUIRED);
        }
//      kiem tra muc phi noi bo va dich vu duoc chon truoc lan ghi dau tien
        HealthPlan examFee = healthPlanService.getExamFeePlan();
        HealthPlan selectedPlan = null;
        if (request.getHealthPlanId() != null && request.getHealthPlanId() > 0) {
            selectedPlan = healthPlanService.findById(request.getHealthPlanId());
            healthPlanService.assertSelectable(selectedPlan);
        }

        MedicalRecord medicalRecord = new MedicalRecord();

        Patient patient = new Patient();
        patient.setId(request.getPatientId());
        medicalRecord.setPatient(patient);

        medicalRecord.setCode("PK" + System.currentTimeMillis() / 1000);
        medicalRecord.setSymptoms(request.getSymptoms());
        medicalRecord.setClinicalExamination(request.getClinicalExamination());
        medicalRecord.setDiagnosis(request.getDiagnosis());
        medicalRecord.setTreatmentPlan(request.getTreatmentPlan());
        medicalRecord.setNote(request.getNote());

//      thu phi kham benh kham bac si rieng
        if (request.getDoctorId() != null) {
            Doctor doctor = doctorService.findById(request.getDoctorId());
            medicalRecord.setDoctor(doctor);
            medicalRecord.setFee(doctor.getDegree().getExaminationFee());
            medicalRecord.setHealthPlan(examFee);
        }

        if (selectedPlan != null) {
            medicalRecord.setHealthPlan(selectedPlan);
        }
        MedicalRecord saved = repository.save(medicalRecord);

//      thanh toan online
        if (request.getInvoiceId() != null) {
            Invoice invoice = invoiceService.findById(request.getInvoiceId());
            invoice.setMedicalRecord(saved);
            invoiceService.save(invoice);
        }
//      thanh toan tien mat
        else {
            invoiceService.createInvoiceForCash(saved);
        }


        return saved;
    }


    @Override
    public void update(MedicalRequest request) {
        MedicalRecord medicalRecord = repository.findById(request.getId()).orElseThrow(
                () -> new AppException(ErrorCode.RECORD_NOTFOUND)
        );
//
//        Doctor doctor = new Doctor();
//        doctor.setId(request.getDoctorId());
//        medicalRecord.setDoctor(doctor);
        medicalRecord.setSymptoms(request.getSymptoms());
        medicalRecord.setClinicalExamination(request.getClinicalExamination());
        medicalRecord.setDiagnosis(request.getDiagnosis());
        medicalRecord.setTreatmentPlan(request.getTreatmentPlan());
        medicalRecord.setNote(request.getNote());
        repository.save(medicalRecord);
    }

    @Override
    public void updateStatus(Integer id, MedicalRecord.RecordStatus status) {
        MedicalRecord record = repository.findById(id).orElseThrow(() -> new RuntimeException("Medical record not found"));
        if (record.getStatus().equals(MedicalRecord.RecordStatus.CHO_KHAM)) {
            User user = userService.getCurrentUser();
            Doctor doctor = user.getDoctor();
            record.setDoctor(doctor);
        }
        log.error("Update medical record id {} status from {} to {}", id, record.getStatus(), status);
        record.setStatus(status);
        repository.save(record);
    }

    @Override
    public List<MedicalResponse> getRelationMedicalRecord(String cccd) {
        User user = userService.getCurrentUser();
        Patient patient = patientService.findByCccd(cccd);
//        check relationship
        relationshipRepository.findByPatientIdAndUserId(patient.getId(), user.getId())
                .orElseThrow(() -> new RuntimeException("Not found relationship"));

        return repository.findByPatientIdOrderByDateDesc(patient.getId()).stream()
                .map(mapper::toResponse)
                .toList();
    }

    @Override
    public void updateTotal(MedicalRecord medicalRecord, BigDecimal total) {
        BigDecimal currentTotal = medicalRecord.getTotal();
        medicalRecord.setTotal(currentTotal.add(total));
        repository.save(medicalRecord);
    }

    @Override
    public List<MedicalResponse> me() {
        PatientResponse currentPatient = patientService.me();
        return repository.findByPatientIdOrderByDateDesc(currentPatient.getId()).stream()
                .map(this::buildResponse)
                .toList();
    }

    @Override
    public MedicalRecord findById(Integer id) {
        return repository.findById(id).orElseThrow(() -> new RuntimeException("Medical record not found"));
    }

    @Override
    public MedicalResponse getDetailById(Integer id) {
        return buildResponse(repository.findById(id).orElseThrow(() -> new RuntimeException("Medical record not found")));
    }

    @Override
    public List<MedicalResponse> findByPatientId(Integer patientId) {
        return repository.findByPatientId(patientId).stream()
                .map(this::buildResponse)
                .toList();
    }

    @Override
    public Page<MedicalResponse> findAll(String keyword, MedicalRecord.RecordStatus status, LocalDate date, Pageable pageable) {
        LocalDateTime from = null, to = null;
        if (date != null) {
            from = date.atStartOfDay();
            to = date.plusDays(1).atStartOfDay();
        }
        return repository.findAll(keyword, from, to, status, null, null, pageable)
                .map(it -> buildResponse(it.getPatient(), it));
    }

    @Override
    public Page<MedicalResponse> findAllByDoctor(String keyword, MedicalRecord.RecordStatus status, LocalDate date, boolean isAllDepartment, Pageable pageable) {
        LocalDateTime from = null, to = null;
        if (date != null) {
            from = date.atStartOfDay();
            to = date.plusDays(1).atStartOfDay();
        }

        User user = userService.getCurrentUser();
        Doctor doctor = user.getDoctor();
        if (doctor == null) {
            throw new AppException(ErrorCode.MR_FORBIDDEN);
        }
        Integer doctorId = null;
        Integer departmentId = null;
        if (!isAllDepartment) {
            doctorId = doctor.getId();
        } else {
            // MEDICAL-WORKFLOW-1: tab chung chỉ gồm phiếu chưa có bác sĩ còn CHO_KHAM (nhận bằng lệnh start)
            if (doctor.getDepartment() == null) {
                throw new AppException(ErrorCode.MR_FORBIDDEN);
            }
            departmentId = doctor.getDepartment().getId();
            status = MedicalRecord.RecordStatus.CHO_KHAM;
        }
        List<Integer> packageIds = departmentId == null || packageComponents == null ? List.of()
                : packageComponents.packagesOfExamDepartment(departmentId);
        if (!packageIds.isEmpty()) {
            // gói không có phòng cấp gói nhưng bước KHAM nằm ở khoa của bác sĩ cũng vào phiếu chung của khoa
            return repository.findAllWithPackages(keyword, from, to, status, doctorId, departmentId, packageIds, pageable)
                    .map(it -> buildResponse(it.getPatient(), it));
        }
        if (doctorId != null) {
            // MR-LIST-LABELS-1: danh sách "của tôi" (bác sĩ phụ trách): thêm tín hiệu "Đã có kết quả", một truy vấn cho cả trang
            Page<MedicalRecord> mine = repository.findAll(keyword, from, to, status, doctorId, departmentId, pageable);
            Map<Integer, Boolean> ready = resultSignalOf(mine.getContent());
            return mine.map(it -> {
                MedicalResponse response = buildResponse(it.getPatient(), it);
                response.setLabResultReady(ready.getOrDefault(it.getId(), false));
                return response;
            });
        }
        return repository.findAll(keyword, from, to, status, doctorId, departmentId, pageable)
                .map(it -> buildResponse(it.getPatient(), it));
    }

    /** MR-LIST-LABELS-1: tín hiệu "Đã có kết quả" của các phiếu trong trang (xem {@link LabResultSignal}). */
    private Map<Integer, Boolean> resultSignalOf(List<MedicalRecord> page) {
        List<Integer> ids = page.stream().map(MedicalRecord::getId).filter(java.util.Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return LabResultSignal.byRecord(labOrderRepository.findForResultSignal(ids));
    }

    @Override
    public void webhookPayosForCheckStatus(WebhookRequest request) {
        WebhookRequest.DataPayload data = request.getData();
        Invoice invoice = invoiceService.findByPayosOrder(data.getOrderCode());

//      truong hop thanh toan lan 2
        if (invoice == null) {
            handlePaymentV2(data);
            return;
        }
        handlePaymentV1(request, invoice);
        if (data.getDescription().contains("DLK")) {
            Integer id = Integer.parseInt(data.getDescription().substring(3));
            Appointment appointment = appointmentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("Appointment not found"));
            appointment.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
            appointmentRepository.save(appointment);
            log.error("Payment for DLK service received.");

//         push event
            messaging.convertAndSend(
                    "/topic/appointments." + appointment.getId(),
                    new PaymentEvent(Event.PAYMENT_SUCCESS, "Payment successful for appointment", appointment.getId())
            );
            return;
        }
        log.error("Payment for QR 1");
        messaging.convertAndSend(
                "/topic/invoice." + invoice.getId(),
                new PaymentEvent(Event.PAYMENT_SUCCESS, "Payment successful", invoice.getId())
        );

    }

    @Override
    public InvoiceResponse getInvoiceByMedicalRecordId(Integer medicalRecordId) {
        MedicalRecord record = findById(medicalRecordId);
        Invoice invoice = record.getInvoice();
        if (invoice == null) {
            throw new RuntimeException("Invoice not found");
        }
        // Access is checked on the record; never expose another invoice owner's identity.
        if (invoice.getMedicalRecord() == null || !java.util.Objects.equals(invoice.getMedicalRecord().getId(), record.getId())) {
            throw new AppException(ErrorCode.MR_INVOICE_LINKED);
        }
        Patient owner = invoice.getPatient();
        if (owner == null || owner.getId() == null || record.getPatient() == null || record.getPatient().getId() == null) {
            throw new AppException(ErrorCode.MR_INVOICE_UNRECONCILED);
        }
        if (!java.util.Objects.equals(owner.getId(), record.getPatient().getId())) {
            throw new AppException(ErrorCode.MR_INVOICE_PATIENT);
        }
        InvoiceResponse invoiceResponse = new InvoiceResponse();
        invoiceResponse.setPatientName(owner.getFullName());
        invoiceResponse.setCode(invoice.getCode());
        // MEDICAL-WORKFLOW-1: hóa đơn S = 0 của R1 có phương thức NULL; số tiền NULL giữ NULL (không đổi thành 0)
        invoiceResponse.setTotalAmount(invoice.getTotalAmount() == null ? null : invoice.getTotalAmount().intValue());
        invoiceResponse.setPaidAmount(invoice.getPaidAmount() == null ? null : invoice.getPaidAmount().intValue());
        invoiceResponse.setStatus(invoice.getStatus());
        invoiceResponse.setId(invoice.getId());
        invoiceResponse.setPaymentMethod(invoice.getPaymentMethod() == null ? null : invoice.getPaymentMethod().toString());
        invoiceResponse.setDate(invoice.getPaymentDate());
        return invoiceResponse;
    }

    private void handlePaymentV2(WebhookRequest.DataPayload data) {

        String desc = data.getDescription();
//      lay id phieu kham tu mo ta T70X11D12D13D14
        String recordIdStr = desc.substring(1, desc.indexOf("X"));
        Integer recordId = Integer.parseInt(recordIdStr);
        MedicalRecord record = findById(recordId);
        Invoice invoice = record.getInvoice();
//      lay danh sach dich vu kham tu mo ta
        String listServiceStr = desc.substring(desc.indexOf("X") + 1);
        String[] serviceIdsStr = listServiceStr.split("D");
        List<Integer> serviceIds = Arrays.stream(serviceIdsStr)
                .map(Integer::parseInt)
                .toList();

//      cap nhat trang thai chi tiet hoa don
        invoice.getInvoiceDetails().forEach(detail -> {
            if (serviceIds.contains(detail.getHealthPlan().getId())) {
                detail.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
                detail.setPaymentMethod(Invoice.PaymentMethod.CHUYEN_KHOAN);
                detail.setPaidAmount(detail.getFee());
            }
        });

        invoiceService.updatePaidAmount(invoice, BigDecimal.valueOf(data.getAmount()));
        messaging.convertAndSend(
                "/topic/invoice." + invoice.getId(),
                new PaymentEvent(Event.PAYMENT_SUCCESS, "Payment successful", invoice.getId())
        );
        log.error("Payment for QR 22222.");
    }

    private void handlePaymentV1(WebhookRequest request, Invoice invoice) {
        if (!request.isSuccess()) {
            log.error("not payment");
        }
        WebhookRequest.DataPayload data = request.getData();
        if (data.getCode().equals("00")) {
            List<InvoiceDetail> invoiceDetails = invoice.getInvoiceDetails();
            HealthPlan healthPlan = invoiceDetails.get(0).getHealthPlan();

//          goi kham
            if (healthPlan.getType().equals(HealthPlan.ServiceType.DICH_VU)) {
                InvoiceDetail invoiceDetail = invoice.getInvoiceDetails().get(0);
                invoiceDetail.setPaidAmount(BigDecimal.valueOf(data.getAmount()));
                invoiceDetail.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
                invoiceDetailRepository.save(invoiceDetail);
                invoiceService.updatePaidAmount(invoice, BigDecimal.valueOf(data.getAmount()));
                log.error("goi kham");
                return;
            }
//          dich vu lkhams
            if (!HealthPlan.isExamFee(healthPlan)) {
                InvoiceDetail invoiceDetail = invoice.getInvoiceDetails().stream()
                        .filter(it -> !HealthPlan.isExamFee(it.getHealthPlan()))
                        .findFirst()
                        .orElseThrow(() -> new RuntimeException("Invoice detail not found"));
                invoiceDetail.setPaidAmount(BigDecimal.valueOf(data.getAmount()));
                invoiceDetail.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
                invoiceDetailRepository.save(invoiceDetail);
                invoiceService.updatePaidAmount(invoice, BigDecimal.valueOf(data.getAmount()));
                log.error("goi xn / chuyen khoa");

                return;
            }
            // kham bac si
            InvoiceDetail invoiceDetail = invoice.getInvoiceDetails().get(0);
            invoiceDetail.setPaidAmount(BigDecimal.valueOf(data.getAmount()));
            invoiceDetail.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
            invoiceDetailRepository.save(invoiceDetail);
            invoiceService.updatePaidAmount(invoice, BigDecimal.valueOf(data.getAmount()));
            log.error("kham bac si");

        }

    }

    private MedicalResponse buildResponse(Patient patient, MedicalRecord record) {
        MedicalResponse response = mapper.toResponse(record);
        response.setPatientId(patient.getId());
        response.setPatientName(patient.getFullName());
        response.setPatientGender(patient.getGender());
        response.setPatientAddress(patient.getAddress());
        response.setPatientGender(patient.getGender());
        response.setPatientPhone(patient.getPhone());
        if (record.getDoctor() != null) {
            response.setDoctorName(record.getDoctor().getFullName());
            response.setDoctorId(record.getDoctor().getId());
        }
        response.setAppointmentLinked(record.getAppointment() != null);
        return response;
    }

    /** Id dịch vụ thành phần trực tiếp của gói (bỏ thành phần thiếu id/dịch vụ; giữ lặp để phát hiện cấu hình lặp). */
    private List<Integer> componentIdsOf(HealthPlan plan, MedicalRecord record) {
        if (packageComponents != null) {
            // lịch đã chốt phiên bản: đúng danh sách xét nghiệm của phiên bản đó (kể cả rỗng); phiếu thiếu versionId dùng cấu hình cũ
            java.util.Optional<List<Integer>> fromVersion = packageComponents.labServiceIds(plan, record);
            if (fromVersion != null && fromVersion.isPresent()) {
                return fromVersion.get();
            }
        }
        if (plan.getHealthPlanDetails() == null) {
            return List.of();
        }
        return plan.getHealthPlanDetails().stream()
                .filter(it -> it.getServiceDetail() != null && it.getServiceDetail().getId() != null)
                .map(it -> it.getServiceDetail().getId())
                .toList();
    }

    /** Chỉ định → dòng hiển thị (cùng các trường như singleLab/multipleLab; tên theo dịch vụ của chỉ định). */
    private InvoiceDetailResponse.LabDetail toLabDetail(LabOrder lab) {
        InvoiceDetailResponse.LabDetail labDetail = ConvertUtil.convert(lab);
        labDetail.setName(lab.getHealthPlan() == null ? null : lab.getHealthPlan().getName());
        return labDetail;
    }

    private MedicalResponse buildResponse(MedicalRecord record) {
        Patient patient = record.getPatient();

        MedicalResponse response = buildResponse(patient, record);

        // MW-LAB-DUPLICATE-1: nạp MỌI chỉ định của phiếu một lần (sắp theo id) rồi nhóm theo dịch vụ. Không còn truy vấn
        // Optional theo (phiếu, dịch vụ): dữ liệu cũ trùng hoặc thiếu không làm cả phiếu / cả /me trả 500.
        List<LabOrder> allLabs = new ArrayList<>(labOrderRepository.findByMedicalRecordId(record.getId()));
        allLabs.sort(Comparator.comparing(LabOrder::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        Map<Integer, List<LabOrder>> labsByService = new HashMap<>();
        for (LabOrder lab : allLabs) {
            if (lab.getHealthPlan() != null && lab.getHealthPlan().getId() != null) {
                labsByService.computeIfAbsent(lab.getHealthPlan().getId(), key -> new ArrayList<>()).add(lab);
            }
        }
        response.setLabOrders(allLabs.stream().map(this::toLabDetail).toList());

//      lay danh sach chi tiet hoa don

        Invoice invoice = record.getInvoice();
        if (invoice == null) {
            return response;
        }
        List<InvoiceDetail> invoiceDetails = invoice.getInvoiceDetails();
        // MW-LAB-DUPLICATE-1-fix1: số dòng phí CÓ THỂ nhận chỉ định của dịch vụ S = số dòng lẻ của S + số dòng gói có S là thành
        // phần (mỗi gói tính một lần cho mỗi thành phần phân biệt). Một chỉ định S chỉ ghép được khi đúng một dòng nhận nó; nếu
        // hóa đơn vừa có gói chứa S vừa có dòng lẻ S (hoặc hai gói cùng chứa S) thì chỉ định S khớp nhiều dòng → mơ hồ.
        Map<Integer, Long> linesByService = new HashMap<>();   // số dòng cùng dịch vụ (lẻ hoặc cùng gói)
        Map<Integer, Long> claimsByService = new HashMap<>();
        for (InvoiceDetail detail : invoiceDetails) {
            HealthPlan linePlan = detail.getHealthPlan();
            linesByService.merge(linePlan.getId(), 1L, Long::sum);
            if (linePlan.getType().equals(HealthPlan.ServiceType.DICH_VU)) {
                componentIdsOf(linePlan, record).stream().distinct().forEach(componentId -> claimsByService.merge(componentId, 1L, Long::sum));
            } else {
                claimsByService.merge(linePlan.getId(), 1L, Long::sum);
            }
        }

        List<InvoiceDetailResponse> details = new ArrayList<>();
//      tao ra lab detail
        for (InvoiceDetail detail : invoiceDetails) {
            InvoiceDetailResponse invoiceDetailResponse = ConvertUtil.convert(detail);
            HealthPlan healthPlan = detail.getHealthPlan();


//          dich vu le
            if (!healthPlan.getType().equals(HealthPlan.ServiceType.DICH_VU)) {
                List<LabOrder> sameService = labsByService.getOrDefault(healthPlan.getId(), List.of());
                invoiceDetailResponse.setTypeService("SINGLE");
                if (sameService.size() == 1 && claimsByService.get(healthPlan.getId()) == 1L) {
                    // đúng một chỉ định ↔ đúng một dòng phí (không dòng lẻ khác, không gói nào chứa dịch vụ này): giữ cách trả cũ
                    InvoiceDetailResponse.LabDetail labDetail = toLabDetail(sameService.get(0));
                    labDetail.setName(healthPlan.getName());
                    invoiceDetailResponse.setSingleLab(labDetail);
                } else {
                    // thiếu, trùng, nhiều dòng phí cùng dịch vụ hoặc gói khác cũng chứa dịch vụ: không chọn thay; danh sách ở labOrders
                    invoiceDetailResponse.setSingleLab(null);
                    invoiceDetailResponse.setLabLinkConflict(true);
                }
                details.add(invoiceDetailResponse);
                continue;
            }

//          goi kham
            List<Integer> healthPlanIds = componentIdsOf(healthPlan, record);
//          chi dinh cua phieu kham theo danh sach healthplanid (theo id tang dan)
            List<InvoiceDetailResponse.LabDetail> labDetails = allLabs.stream()
                    .filter(it -> it.getHealthPlan() != null && healthPlanIds.contains(it.getHealthPlan().getId()))
                    .map(it -> {
                        InvoiceDetailResponse.LabDetail labDetail = toLabDetail(it);
                        labDetail.setName(it.getHealthPlan().getName());
                        return labDetail;
                    })
                    .toList();
            invoiceDetailResponse.setMultipleLab(labDetails);
            invoiceDetailResponse.setTypeService("MULTIPLE");
            // gói: mơ hồ khi nhiều dòng cùng gói, thành phần lặp trong cấu hình gói, một thành phần có nhiều chỉ định, hoặc một
            // thành phần cũng được dòng khác nhận (dòng lẻ cùng dịch vụ / gói khác chứa nó).
            // Thiếu chỉ định của thành phần không bị đánh dấu (hiển thị ít hơn như trước, không gây lỗi).
            boolean ambiguousPackage = linesByService.get(healthPlan.getId()) > 1L
                    || healthPlanIds.stream().distinct().count() != healthPlanIds.size()
                    || healthPlanIds.stream().distinct().anyMatch(it -> labsByService.getOrDefault(it, List.of()).size() > 1)
                    || healthPlanIds.stream().distinct().anyMatch(it -> claimsByService.getOrDefault(it, 0L) > 1L);
            invoiceDetailResponse.setLabLinkConflict(ambiguousPackage);
            details.add(invoiceDetailResponse);
        }
//      neu dich vu la goi kham thi tao multi lab

        response.setInvoiceDetailsResponse(details);
        // MEDICAL-WORKFLOW-1: số tiền NULL giữ NULL thay vì NPE khi xem chi tiết phiếu
        response.setTotal(invoice.getTotalAmount() == null ? null : invoice.getTotalAmount().intValue());
        response.setPaid(invoice.getPaidAmount() == null ? null : invoice.getPaidAmount().intValue());
        return response;
    }
}
