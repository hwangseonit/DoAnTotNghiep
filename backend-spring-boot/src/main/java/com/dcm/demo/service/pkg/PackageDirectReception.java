package com.dcm.demo.service.pkg;

import com.dcm.demo.dto.request.MedicalRequest;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** Walk-in package reception. Caller locks the service set, patient and optional paid invoice first. */
@Component
@RequiredArgsConstructor
public class PackageDirectReception {
    private final PackageStore store;
    private final MedicalRecordRepository records;
    private final ExaminationServiceRepository services;
    private final DoctorRepository doctors;
    private final InvoiceRepository invoices;
    private final InvoiceDetailRepository lines;
    private final LabOrderRepository labs;
    private final PackageStepEvents events;
    private final Clock clock;
    @Value("${pk.d8pkg.enabled:false}") private boolean enabled;
    @Value("${pk.d8pkg.simple-steps:false}") private boolean simpleSteps;

    private Optional<PackageStore.PackageRow> configured(Integer id, boolean locked) {
        if (!enabled || !simpleSteps || id == null) return Optional.empty();
        return (locked ? store.lockPackage(id, true) : store.findPackage(id))
                .filter(p -> p.currentVersionId() != null);
    }

    /** Used twice by the caller: route the entire service lock set, then verify after locking it. */
    public List<Integer> serviceIds(Integer id, boolean locked) {
        return configured(id, locked).map(p -> store.labServicesOfVersion(p.currentVersionId())).orElse(List.of());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<MedicalRecord> create(MedicalRequest request, Patient patient, User actor) {
        PackageStore.PackageRow pkg = configured(request.getHealthPlanId(), true).orElse(null);
        if (pkg == null) return Optional.empty();
        PackageStore.VersionRow version = store.findVersion(pkg.currentVersionId())
                .filter(v -> v.packageId().equals(pkg.id()))
                .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING));
        List<PackageStore.StepRow> steps = store.steps(version.id());
        if (ConclusionStep.ofSteps(steps).filter(PackageStore.StepRow::required).isEmpty()) {
            throw new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING);
        }
        BigDecimal amount = version.price();
        if (amount == null || amount.signum() < 0) throw new AppException(ErrorCode.RECEPTION_AMOUNT_INVALID);
        HealthPlan plan = services.findById(pkg.id()).orElseThrow(() -> new AppException(ErrorCode.MR_REQUEST_INVALID));
        if (!Boolean.TRUE.equals(pkg.status())) throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        // Preserve the existing direct-reception restrictions on internal examination fees.
        if (HealthPlan.isExamFee(plan)) throw new AppException(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        if (plan.getHealthPlanDetails() != null && plan.getHealthPlanDetails().stream()
                .anyMatch(d -> d != null && HealthPlan.isExamFee(d.getServiceDetail()))) {
            throw new AppException(ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        }
        Map<Integer, HealthPlan> labPlans = new HashMap<>();
        Map<Integer, String> rooms = new HashMap<>();
        for (PackageStore.StepRow step : steps) {
            rooms.put(step.id(), store.roomLabel(step.roomResourceId())
                    .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING)));
            if ("XET_NGHIEM".equals(step.type())) {
                labPlans.put(step.id(), services.findById(step.labServiceId())
                        .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING)));
            }
        }
        // Existing QR invoices are attached only when they already cover this exact package and amount.
        // No new charge is collected or recorded on an existing invoice.
        Invoice invoice = request.getInvoiceId() == null ? null : invoices.findById(request.getInvoiceId())
                .orElseThrow(() -> new AppException(ErrorCode.MR_REQUEST_INVALID));
        if (invoice != null && (invoice.getStatus() != Invoice.PaymentStatus.DA_THANH_TOAN
                || invoice.getTotalAmount() == null || invoice.getPaidAmount() == null
                || invoice.getTotalAmount().compareTo(amount) != 0 || invoice.getPaidAmount().compareTo(amount) != 0
                || invoice.getInvoiceDetails() == null || invoice.getInvoiceDetails().size() != 1
                || invoice.getInvoiceDetails().stream().anyMatch(l -> l.getHealthPlan() == null
                || !pkg.id().equals(l.getHealthPlan().getId()) || l.getStatus() != InvoiceDetail.Status.DA_THANH_TOAN
                || l.getFee() == null || l.getPaidAmount() == null
                || l.getFee().compareTo(amount) != 0 || l.getPaidAmount().compareTo(amount) != 0))) {
            throw new AppException(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED);
        }
        MedicalRecord record = new MedicalRecord();
        record.setCode("PKD" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        record.setPatient(patient);
        record.setHealthPlan(plan);
        record.setSymptoms(request.getSymptoms());
        record.setFee(amount);
        record.setTotal(amount);
        if (request.getDoctorId() != null) {
            Doctor doctor = doctors.findById(request.getDoctorId()).orElseThrow(() -> new AppException(ErrorCode.MR_DOCTOR_INVALID));
            Integer department = store.departmentOfRoomResource(ConclusionStep.ofSteps(steps).orElseThrow().roomResourceId()).orElse(null);
            if (doctor.getDepartment() == null || !Objects.equals(department, doctor.getDepartment().getId())) {
                throw new AppException(ErrorCode.MR_DOCTOR_INVALID);
            }
            record.setDoctor(doctor);
        }
        records.save(record);
        if (invoice == null) {
            boolean collect = amount.signum() > 0;
            invoice = new Invoice();
            invoice.setCode("HDD" + record.getId());
            invoice.setPatient(patient);
            invoice.setMedicalRecord(record);
            invoice.setTotalAmount(amount);
            invoice.setPaidAmount(amount);
            invoice.setStatus(Invoice.PaymentStatus.DA_THANH_TOAN);
            invoice.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
            invoice.setCashier(collect ? actor : null);
            invoices.save(invoice);
            InvoiceDetail line = new InvoiceDetail();
            line.setInvoice(invoice);
            line.setHealthPlan(plan);
            line.setDescription("Gói khám: " + plan.getName());
            line.setFee(amount);
            line.setPaidAmount(amount);
            line.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
            line.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
            lines.save(line);
            invoice.getInvoiceDetails().add(line);
        } else {
            invoice.setMedicalRecord(record);
            invoices.save(invoice);
        }
        record.setInvoice(invoice);
        Map<Integer, List<Integer>> prerequisites = store.prerequisites(version.id());
        LocalDateTime now = LocalDateTime.now(clock);
        for (PackageStore.StepRow step : steps) {
            LabOrder lab = null;
            if ("XET_NGHIEM".equals(step.type())) {
                lab = new LabOrder();
                lab.setCode("XND" + record.getId() + "-" + step.order());
                lab.setMedicalRecord(record);
                lab.setHealthPlan(labPlans.get(step.id()));
                lab.setPrice(BigDecimal.ZERO);
                lab.setRoom(rooms.get(step.id()));
                lab.setStatus(LabOrder.TestStatus.CHO_THUC_HIEN);
                labs.save(lab);
            }
            boolean reception = "TIEP_NHAN".equals(step.type());
            String pre = prerequisites.getOrDefault(step.id(), List.of()).stream().map(String::valueOf).collect(Collectors.joining(","));
            store.insertProgress(record.getId(), step, pre.isEmpty() ? null : pre, reception ? "HOAN_THANH" : "CHO",
                    reception ? actor.getId() : null, reception ? now : null, reception ? now : null, lab == null ? null : lab.getId());
        }
        events.stepsCreated(record.getId());
        return Optional.of(record);
    }
}
