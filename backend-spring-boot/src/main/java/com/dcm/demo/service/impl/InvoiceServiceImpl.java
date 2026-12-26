package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.FilterRequest;
import com.dcm.demo.dto.request.InvoiceRequest;
import com.dcm.demo.dto.response.InvoiceResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.InvoiceMapper;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.HealthPlanService;
import com.dcm.demo.service.interfaces.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class InvoiceServiceImpl implements InvoiceService {
    private final InvoiceRepository repository;
    private final InvoiceDetailRepository invoiceDetailRepository;
    private final DoctorService doctorService;
    private final HealthPlanService healthPlanService;
    private final InvoiceMapper mapper;
    private final RedisTemplate<String, Object> redisTemplate;

    @Override
    public Page<InvoiceResponse> findAll(String keyword, Invoice.PaymentStatus status, Invoice.PaymentMethod method, LocalDate fromDate, LocalDate toDate, Pageable pageable){

        return repository.findAll(pageable, keyword,
                status,
                method,
                LocalDateTime.of(fromDate, LocalTime.MIN),
                LocalDateTime.of(toDate, toDate.equals(fromDate) ? LocalTime.MAX : LocalTime.MIN))
                .map(this::toResponse);
    }

    private InvoiceResponse toResponse(Invoice invoice) {
        InvoiceResponse response = mapper.toResponse(invoice);

        Patient p = invoice.getPatient();
        response.setPatientName(p != null ? p.getFullName() : "-");

        return response;
    }
    @Override
    public Invoice findById(Integer id) {
        return repository.findById(id).orElseThrow(() -> new RuntimeException("Invoice not found with id: " + id));
    }

    @Override
    public InvoiceResponse createInvoiceForQR(InvoiceRequest request) {
        Invoice invoice = mapper.toEntity(request);
        invoice.setCode("HD" + System.currentTimeMillis() / 1000);
        invoice.setPayosOrder(request.getOrderCode());
        repository.save(invoice);

        InvoiceDetail.Status status = InvoiceDetail.Status.CHUA_THANH_TOAN;
        if (request.getHealthPlanIds() != null && !request.getHealthPlanIds().isEmpty()) {
            HealthPlan healthPlan = healthPlanService.findById(request.getHealthPlanIds().get(0));
//      benh nhan chon goi kham (goi kham bao gom phi kham benh)
            if (healthPlan != null && healthPlan.getType().equals(HealthPlan.ServiceType.DICH_VU) && !HealthPlan.isExamFee(healthPlan)) {
                buildInvoiceDetail(invoice, healthPlan.getId(), healthPlan.getPrice(), status, Invoice.PaymentMethod.CHUYEN_KHOAN, BigDecimal.ZERO);
                updateTotal(invoice, healthPlan.getPrice());
                return buildPayosResponse(invoice.getId(), healthPlan.getPrice().intValue(), invoice.getCode());
            }
//      dich vu kham
            if (healthPlan != null && !HealthPlan.isExamFee(healthPlan)) {
                buildInvoiceDetail(invoice, healthPlan.getId(), healthPlan.getPrice(), status, Invoice.PaymentMethod.CHUYEN_KHOAN, BigDecimal.ZERO);
//                buildInvoiceDetail(invoice, 1, BigDecimal.valueOf(defaultPrice), status, Invoice.PaymentMethod.CHUYEN_KHOAN, BigDecimal.ZERO);
                updateTotal(invoice, healthPlan.getPrice());
                return buildPayosResponse(invoice.getId(), healthPlan.getPrice().intValue(), invoice.getCode());
            }
        }

//      kham bac si
        HealthPlan examFee = healthPlanService.getExamFeePlan();
        Doctor doctor = doctorService.findById(request.getDoctorId());
        buildInvoiceDetail(invoice, examFee.getId(), doctor.getDegree().getExaminationFee(), status, Invoice.PaymentMethod.CHUYEN_KHOAN, BigDecimal.ZERO);
        updateTotal(invoice, doctor.getDegree().getExaminationFee());

        return buildPayosResponse(invoice.getId(), doctor.getDegree().getExaminationFee().intValue(), invoice.getCode());
    }

    private InvoiceResponse buildPayosResponse(Integer id, Integer examFee, String code) {
        InvoiceResponse response = new InvoiceResponse();
        response.setId(id);
        response.setExamFee(examFee);
        response.setCode(code);
        return response;
    }

    @Override
    public void createInvoiceForCash(MedicalRecord record) {
//      tao hoa don
        Invoice invoice = buildInvoice(record);
        repository.save(invoice);

        InvoiceDetail.Status status = InvoiceDetail.Status.DA_THANH_TOAN;
        HealthPlan healthPlan = record.getHealthPlan();

        if (healthPlan != null && !HealthPlan.isExamFee(healthPlan)) {
            buildInvoiceDetail(invoice, healthPlan.getId(), healthPlan.getPrice(), status, Invoice.PaymentMethod.TIEN_MAT, healthPlan.getPrice());

//          cap nhat tong tien va da thanh toan
            updateTotal(invoice, healthPlan.getPrice());
            updatePaidAmount(invoice, healthPlan.getPrice());
            return;
        }

//      kham rieng bac si
        HealthPlan examFee = healthPlanService.getExamFeePlan();
        Doctor doctor = record.getDoctor();
        buildInvoiceDetail(invoice, examFee.getId(), doctor.getDegree().getExaminationFee(), InvoiceDetail.Status.DA_THANH_TOAN, Invoice.PaymentMethod.TIEN_MAT, doctor.getDegree().getExaminationFee());
        updateTotal(invoice, doctor.getDegree().getExaminationFee());
        updatePaidAmount(invoice, doctor.getDegree().getExaminationFee());
    }

    static Invoice buildInvoice(MedicalRecord record) {
        Invoice invoice = new Invoice();
        invoice.setMedicalRecord(record);
//      hoa don thuoc ve benh nhan cua chinh phieu kham (id_benh_nhan NOT NULL)
        invoice.setPatient(record.getPatient());
        invoice.setCode("HD" + System.currentTimeMillis() / 1000);
        invoice.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
        return invoice;
    }


    @Override
    public void updateTotal(Invoice invoice, BigDecimal amount) {
        invoice.setTotalAmount(invoice.getTotalAmount().add(amount));
        invoice.setStatus(invoice.getTotalAmount().equals(invoice.getPaidAmount()) ? Invoice.PaymentStatus.DA_THANH_TOAN : Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
        repository.save(invoice);
    }

    @Override
    public void updatePaidAmount(Invoice invoice, BigDecimal amount) {
        invoice.setPaidAmount(invoice.getPaidAmount().add(amount));
        invoice.setStatus(invoice.getTotalAmount().equals(invoice.getPaidAmount()) ? Invoice.PaymentStatus.DA_THANH_TOAN : Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
        repository.save(invoice);
    }

    /**
     * MW-CASH-PAYMENT-F2. Quy tắc đối soát (mọi kiểm tra chạy trước lần ghi đầu tiên; từ chối thì không đổi gì):
     * <ol>
     *   <li>hóa đơn có đủ tổng/đã thu; mọi dòng thuộc đúng hóa đơn, có dịch vụ, phí và đã thu hợp lệ; Σ phí các dòng = tổng
     *       hóa đơn và Σ đã thu các dòng = đã thu hóa đơn → nếu không: {@code PAY_409_UNRECONCILED};</li>
     *   <li>mỗi dịch vụ yêu cầu khớp đúng MỘT dòng của hóa đơn (theo id dịch vụ của dòng; dòng gói được thu bằng id gói):
     *       không có → {@code PAY_409_STALE}; nhiều dòng (dữ liệu trùng cũ, kể cả khi chỉ một dòng chưa thu) →
     *       {@code PAY_409_AMBIGUOUS}, không chọn một dòng theo id;</li>
     *   <li>dòng đã thu xong → {@code PAY_409_ALREADY_PAID} (gửi lặp/hai yêu cầu đồng thời);</li>
     *   <li>số thu = Σ(phí − đã thu) của các dòng khớp (dòng thu một phần chỉ thu phần còn lại) và phải BẰNG số client gửi
     *       → nếu không: {@code PAY_409_AMOUNT}; đã thu sau khi cộng không vượt tổng.</li>
     * </ol>
     * Ghi: mỗi dòng khớp → đã thu = phí, {@code DA_THANH_TOAN}, {@code TIEN_MAT}; hóa đơn cộng đúng số thu một lần, trạng thái
     * so sánh theo giá trị (compareTo). Không đổi phương thức/người thu cấp hóa đơn (giữ hành vi cũ).
     */
    @Override
    public void payCash(Invoice invoice, List<InvoiceDetail> lines, List<Integer> serviceIds, BigDecimal requestedAmount) {
        if (invoice == null || invoice.getId() == null || lines == null) {
            throw new AppException(ErrorCode.PAY_UNRECONCILED);
        }
        if (serviceIds == null || serviceIds.isEmpty() || serviceIds.stream().anyMatch(java.util.Objects::isNull) || requestedAmount == null
                || requestedAmount.signum() < 0) {
            throw new AppException(ErrorCode.PAY_INVALID);
        }
        BigDecimal total = invoice.getTotalAmount();
        BigDecimal paid = invoice.getPaidAmount();
        if (total == null || paid == null) {
            throw new AppException(ErrorCode.PAY_UNRECONCILED);
        }
        BigDecimal feeSum = BigDecimal.ZERO;
        BigDecimal linePaidSum = BigDecimal.ZERO;
        for (InvoiceDetail line : lines) {
            if (line.getInvoice() == null || !invoice.getId().equals(line.getInvoice().getId())
                    || line.getHealthPlan() == null || line.getHealthPlan().getId() == null || !consistent(line)) {
                throw new AppException(ErrorCode.PAY_UNRECONCILED);
            }
            feeSum = feeSum.add(line.getFee());
            linePaidSum = linePaidSum.add(line.getPaidAmount());
        }
        // F2-fix1: tổng đã thu của các dòng phải bằng đã thu cấp hóa đơn (so theo giá trị) — lệch thì không thu, dù lần thu mới không vượt tổng
        if (feeSum.compareTo(total) != 0 || linePaidSum.compareTo(paid) != 0) {
            throw new AppException(ErrorCode.PAY_UNRECONCILED);
        }

        List<Integer> distinct = serviceIds.stream().distinct().toList();
        java.util.Map<Integer, List<InvoiceDetail>> byService = lines.stream()
                .collect(java.util.stream.Collectors.groupingBy(line -> line.getHealthPlan().getId()));
        List<InvoiceDetail> targets = new java.util.ArrayList<>();
        for (Integer serviceId : distinct) {
            List<InvoiceDetail> matches = byService.getOrDefault(serviceId, List.of());
            if (matches.isEmpty()) {
                throw new AppException(ErrorCode.PAY_STALE);
            }
            if (matches.size() > 1) {
                throw new AppException(ErrorCode.PAY_AMBIGUOUS);
            }
            targets.add(matches.get(0));
        }
        if (distinct.size() != serviceIds.size()) {
            // id dịch vụ lặp trong yêu cầu nhưng hóa đơn chỉ có một dòng cho dịch vụ đó: không biết client định thu mấy dòng
            throw new AppException(ErrorCode.PAY_INVALID);
        }
        BigDecimal due = BigDecimal.ZERO;
        for (InvoiceDetail line : targets) {
            if (line.getStatus() == InvoiceDetail.Status.DA_THANH_TOAN) {
                throw new AppException(ErrorCode.PAY_ALREADY_PAID);
            }
            due = due.add(line.getFee().subtract(line.getPaidAmount()));
        }
        if (due.compareTo(requestedAmount) != 0) {
            throw new AppException(ErrorCode.PAY_AMOUNT_MISMATCH);
        }
        BigDecimal newPaid = paid.add(due);
        if (newPaid.compareTo(total) > 0) {
            throw new AppException(ErrorCode.PAY_UNRECONCILED);
        }

        for (InvoiceDetail line : targets) {
            line.setPaidAmount(line.getFee());
            line.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
            line.setPaymentMethod(Invoice.PaymentMethod.TIEN_MAT);
            invoiceDetailRepository.save(line);
        }
        invoice.setPaidAmount(newPaid);
        invoice.setStatus(newPaid.compareTo(total) == 0 ? Invoice.PaymentStatus.DA_THANH_TOAN : Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN);
        repository.save(invoice);
    }

    /** Dòng có phí/đã thu và trạng thái khớp số: chưa thu = 0; thu một phần ∈ (0, phí); đã thu = phí. */
    private static boolean consistent(InvoiceDetail line) {
        BigDecimal fee = line.getFee();
        BigDecimal paid = line.getPaidAmount();
        if (fee == null || paid == null || line.getStatus() == null || fee.signum() < 0 || paid.signum() < 0
                || paid.compareTo(fee) > 0) {
            return false;
        }
        return switch (line.getStatus()) {
            case CHUA_THANH_TOAN -> paid.signum() == 0;
            case THANH_TOAN_MOT_PHAN -> paid.signum() > 0 && paid.compareTo(fee) < 0;
            case DA_THANH_TOAN -> paid.compareTo(fee) == 0;
        };
    }

    @Override
    public boolean checkStatusPayment(Integer invoiceId) {
        Invoice invoice = repository.findById(invoiceId).orElseThrow(() -> new RuntimeException("Invoice not found"));
        if (invoice.getStatus() == Invoice.PaymentStatus.DA_THANH_TOAN) {
            return true;
        }
        if (invoice.getStatus() == Invoice.PaymentStatus.THANH_TOAN_MOT_PHAN
                && redisTemplate.opsForValue().get("PAYMENT_" + invoiceId) == null) {
            return true;
        }
        return false;
    }

    @Override
    public List<Integer> getServicesUnPay(Integer recordId) {
        return invoiceDetailRepository.findServicesUnpay(recordId);
    }

    @Override
    public void save(Invoice invoice) {
        repository.save(invoice);
    }

    @Override
    public void removeInvoiceDetail(Invoice invoice, InvoiceDetail line) {
        // bỏ khỏi collection TRƯỚC (cascade ALL sẽ persist lại phần tử còn trong collection), rồi xóa đúng dòng đó
        if (invoice.getInvoiceDetails() != null) {
            invoice.getInvoiceDetails().removeIf(it -> it == line || (line.getId() != null && line.getId().equals(it.getId())));
        }
        invoiceDetailRepository.delete(line);
    }

    @Override
    public void buildInvoiceDetail(Invoice invoice, Integer healthPlanId, BigDecimal feeService, InvoiceDetail.Status status, Invoice.PaymentMethod paymentMethod, BigDecimal paymentAmount) {
        InvoiceDetail detail = new InvoiceDetail();
        detail.setInvoice(invoice);
        detail.setPaymentMethod(paymentMethod);
        detail.setStatus(status);
        detail.setPaidAmount(paymentAmount);
        HealthPlan healthPlan = healthPlanId != null ? healthPlanService.findById(healthPlanId) : null;
        if (healthPlan != null && !HealthPlan.isExamFee(healthPlan)) {
            detail.setHealthPlan(healthPlan);
            detail.setDescription(healthPlan.getName());
            detail.setFee(healthPlan.getPrice());
        } else {
//          phi kham bac si: dong hoa don tro toi KB001 (da kiem tra hop dong), phi theo bang cap
            healthPlan = healthPlanService.getExamFeePlan();
            detail.setHealthPlan(healthPlan);
            detail.setFee(feeService);
            detail.setDescription("Phí khám bệnh");
        }
        invoiceDetailRepository.save(detail);
    }


    @Override
    public Invoice findByPayosOrder(Long orderCode) {
        return repository.findByPayosOrder(orderCode).orElse(null);
    }

    @Override
    public Invoice findByCode(String code) {
        return repository.findByCode(code)
                .orElseThrow(() -> new RuntimeException("Invoice not found with code: " + code));
    }
}
