package com.dcm.demo.service.pkg;

import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AffectedResourceException;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Invoice;
import com.dcm.demo.model.InvoiceDetail;
import com.dcm.demo.model.LabOrder;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.InvoiceDetailRepository;
import com.dcm.demo.repository.InvoiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import com.dcm.demo.repository.MedicalRecordRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.booking.AppointmentReceptionCommand;
import com.dcm.demo.service.pkg.PackageStore.HoldRow;
import com.dcm.demo.service.pkg.PackageStore.ProgressRow;
import com.dcm.demo.service.pkg.PackageStore.ResourceRow;
import com.dcm.demo.service.pkg.PackageStore.StepRow;
import com.dcm.demo.service.pkg.PackageStore.VersionRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Tiếp nhận một lần nhánh gói (hợp đồng D8-PKG mục 9). Chạy trong ranh giới BookingTransactions do
 * AppointmentReceptionService mở (MANDATORY); quyền LE_TAN/ADMIN đã kiểm ở AppointmentReceptionCommand.
 * <p>
 * Thứ tự khóa: nguồn lực của các bước (FOR SHARE, id tăng dần) → bệnh nhân → lịch → (ghi phiếu → hóa đơn → dòng phí).
 * Lệnh admin trên nguồn lực lấy FOR UPDATE nên luôn tuần tự với tiếp nhận (mục 9.4). Mọi điều kiện 9.1 được kiểm trước
 * lần ghi đầu tiên; sau đó ghi đủ bộ phiếu PKL{id}, hóa đơn HDL{id} (một dòng gói = S), chỉ định cho mỗi bước xét nghiệm
 * (giá 0), một dòng tiến trình cho mỗi bước (TIEP_NHAN tự HOAN_THANH), lịch HOAN_THANH — hoặc không ghi gì.
 * Gọi lặp trả EXISTING, không ghi, không áp lại quy tắc ngày/giá/phiên bản/nguồn lực/xác nhận thu.
 */
@Component
@RequiredArgsConstructor
public class PackageReceptionCommand {
    static final String RECORD_CODE_PREFIX = "PKL";
    static final String INVOICE_CODE_PREFIX = "HDL";
    static final String LAB_CODE_PREFIX = "XNL";
    static final String STEP_RECEPTION = "TIEP_NHAN";
    static final String STEP_LAB = "XET_NGHIEM";

    private final PackageStore store;
    private final AppointmentRepository appointmentRepository;
    private final PatientRepository patientRepository;
    private final MedicalRecordRepository medicalRecordRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceDetailRepository invoiceDetailRepository;
    private final LabOrderRepository labOrderRepository;
    private final ExaminationServiceRepository serviceRepository;
    private final Clock clock;
    /** Cờ D8-PKG (mặc định TẮT): tắt thì lịch nào cũng không bị coi là lịch gói (không chạm cột/bảng V2). */
    @org.springframework.beans.factory.annotation.Value("${pk.d8pkg.enabled:false}")
    private boolean d8pkgEnabled;
    /**
     * D8-PKG-STEPS-SIMPLE (mặc định TẮT): tiếp nhận lịch gói đặt như dịch vụ thường cũng sinh dòng tiến trình bước từ phiên bản
     * đã chốt (không giữ chỗ nguồn lực). Tắt thì hành vi hiện hành (chỉ phiếu, hóa đơn, chỉ định).
     */
    @org.springframework.beans.factory.annotation.Value("${pk.d8pkg.simple-steps:false}")
    private boolean simpleSteps;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PackageStepEvents events;

    /** Lịch gói theo luồng SUẤT D8 (có phiên bản đã chốt VÀ suất). Lịch gói đặt như dịch vụ thường (không suất) đi {@link #receiveSimple}. */
    public boolean isPackageAppointment(Integer appointmentId) {
        return d8pkgEnabled && appointmentId != null && store.packageInfoOfAppointment(appointmentId)
                .filter(i -> i.versionId() != null && i.slotId() != null).isPresent();
    }

    /** Lịch gói đặt như dịch vụ thường: có phiên bản đã chốt, KHÔNG suất, không giữ chỗ. */
    public boolean isSimplePackageAppointment(Integer appointmentId) {
        return d8pkgEnabled && appointmentId != null && store.packageInfoOfAppointment(appointmentId)
                .filter(i -> i.versionId() != null && i.slotId() == null).isPresent();
    }

    /**
     * Tiếp nhận lịch gói đặt như dịch vụ thường: MỘT phiếu PKL{id}, MỘT hóa đơn HDL{id} với một dòng gói = giá đã chốt, và chỉ định
     * (giá 0) cho từng xét nghiệm thành phần của phiên bản đã chốt. Không giữ chỗ nguồn lực, không dòng tiến trình bước: phiếu đi
     * tiếp theo luồng khám thường (bác sĩ cùng khoa nhận phiếu, chuyển chỉ định đến bộ phận phụ trách). Gọi lặp trả EXISTING, không ghi.
     * Thứ tự khóa: gói (FOR SHARE) → bệnh nhân → lịch, cùng chiều với đặt lịch (dịch vụ → bệnh nhân).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse receiveSimple(User actor, Integer appointmentId, Integer patientId, Integer serviceId,
                                           ReceptionRequest request) {
        store.lockPackage(serviceId, false)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        patientRepository.lockById(patientId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        Appointment appointment = appointmentRepository.lockById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        PackageStore.AppointmentPackageInfo info = store.packageInfoOfAppointment(appointmentId).orElse(null);
        if (info == null || info.versionId() == null || info.slotId() != null || appointment.getDoctor() != null
                || appointment.getHealthPlan() == null || !Objects.equals(appointment.getHealthPlan().getId(), serviceId)
                || appointment.getPatient() == null || !Objects.equals(appointment.getPatient().getId(), patientId)) {
            throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        }
        Integer versionId = info.versionId();

        MedicalRecord existing = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        ReceptionResponse.State state = state(appointment, existing, List.of(), false);
        switch (state) {
            case RECEIVED -> {
                return response(appointment, existing, state, ReceptionResponse.Outcome.EXISTING);
            }
            case INCONSISTENT -> throw new AppException(ErrorCode.RECEPTION_INCONSISTENT);
            case UNRECONCILED -> throw new AppException(ErrorCode.RECEPTION_UNRECONCILED);
            case NOT_APPLICABLE -> throw new AppException(ErrorCode.RECEPTION_STATUS_INVALID);
            case NOT_RECEIVED -> {
                // tiếp tục tiếp nhận lần đầu
            }
        }

        // mọi điều kiện kiểm TRƯỚC lần ghi đầu tiên
        if (!LocalDate.now(clock).equals(appointment.getDate())) {
            throw new AppException(ErrorCode.RECEPTION_NOT_TODAY);
        }
        VersionRow version = store.findVersion(versionId)
                .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING));
        if (!Objects.equals(version.packageId(), serviceId)) {
            throw new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING);
        }
        BigDecimal amount = appointment.getTotalAmount();
        if (amount == null || amount.signum() < 0) {
            throw new AppException(ErrorCode.RECEPTION_AMOUNT_INVALID);
        }
        boolean collect = amount.signum() > 0;
        if (collect && (request == null || !Boolean.TRUE.equals(request.getPaymentCollected()))) {
            throw new AppException(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED);
        }
        HealthPlan packagePlan = appointment.getHealthPlan();
        List<StepRow> allSteps = store.steps(versionId);
        List<StepRow> labSteps = allSteps.stream().filter(s -> STEP_LAB.equals(s.type())).toList();
        boolean withSteps = simpleSteps && !allSteps.isEmpty();
        if (withSteps) {
            // D8-PKG-STEP-ACCESS: phiên bản phải xác định được đúng một bước kết luận
            if (ConclusionStep.ofSteps(allSteps).filter(PackageStore.StepRow::required).isEmpty()) {
                throw new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING);
            }
            // D8-PKG-STEPS-SIMPLE: mọi phòng của các bước phải còn tồn tại TRƯỚC lần ghi đầu tiên
            for (StepRow step : allSteps) {
                store.roomLabel(step.roomResourceId()).orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING));
            }
        }
        Map<Integer, HealthPlan> labServices = new HashMap<>();
        Map<Integer, String> labRooms = new HashMap<>();
        for (StepRow step : labSteps) {
            labServices.put(step.id(), serviceRepository.findById(step.labServiceId())
                    .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING)));
            labRooms.put(step.id(), store.roomLabel(step.roomResourceId())
                    .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING)));
        }

        MedicalRecord record = new MedicalRecord();
        record.setCode(RECORD_CODE_PREFIX + appointment.getId());
        record.setPatient(appointment.getPatient());
        record.setDoctor(null);
        record.setHealthPlan(packagePlan);
        record.setAppointment(appointment);
        record.setSymptoms(request != null && request.getSymptoms() != null && !request.getSymptoms().isBlank()
                ? request.getSymptoms() : appointment.getSymptoms());
        record.setFee(amount);
        record.setTotal(amount);
        medicalRecordRepository.save(record);

        Invoice invoice = new Invoice();
        invoice.setMedicalRecord(record);
        invoice.setPatient(appointment.getPatient());
        invoice.setCode(INVOICE_CODE_PREFIX + appointment.getId());
        invoice.setTotalAmount(amount);
        invoice.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        invoice.setStatus(Invoice.PaymentStatus.DA_THANH_TOAN);
        invoice.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        invoice.setCashier(collect ? actor : null);
        invoiceRepository.save(invoice);

        InvoiceDetail line = new InvoiceDetail();
        line.setInvoice(invoice);
        line.setHealthPlan(packagePlan);
        line.setDescription("Gói khám: " + packagePlan.getName());
        line.setFee(amount);
        line.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        line.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        line.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        invoice.getInvoiceDetails().add(line);
        invoiceDetailRepository.save(line);
        record.setInvoice(invoice);

        Map<Integer, LabOrder> stepLabs = new HashMap<>();
        for (StepRow step : labSteps) {
            LabOrder lab = new LabOrder();
            lab.setMedicalRecord(record);
            lab.setCode(LAB_CODE_PREFIX + appointment.getId() + "-" + step.order());
            lab.setHealthPlan(labServices.get(step.id()));
            lab.setPrice(BigDecimal.ZERO);
            lab.setRoom(labRooms.get(step.id()));
            lab.setStatus(LabOrder.TestStatus.CHO_THUC_HIEN);
            labOrderRepository.save(lab);
            stepLabs.put(step.id(), lab);
        }
        if (withSteps) {
            // D8-PKG-STEPS-SIMPLE: một dòng tiến trình cho mỗi bước của phiên bản đã chốt (TIEP_NHAN tự HOAN_THANH), cùng giao dịch
            Map<Integer, List<Integer>> prerequisites = store.prerequisites(versionId);
            LocalDateTime now = LocalDateTime.now(clock);
            for (StepRow step : allSteps) {
                boolean reception = STEP_RECEPTION.equals(step.type());
                LabOrder lab = stepLabs.get(step.id());
                String pre = prerequisites.getOrDefault(step.id(), List.of()).stream().map(String::valueOf)
                        .collect(Collectors.joining(","));
                store.insertProgress(record.getId(), step, pre.isEmpty() ? null : pre, reception ? "HOAN_THANH" : "CHO",
                        reception ? actor.getId() : null, reception ? now : null, reception ? now : null,
                        lab == null ? null : lab.getId());
            }
            if (events != null) {
                events.stepsCreated(record.getId());
            }
        }

        appointment.setStatus(Appointment.AppointmentStatus.HOAN_THANH);
        appointmentRepository.save(appointment);
        return response(appointment, record, ReceptionResponse.State.RECEIVED, ReceptionResponse.Outcome.CREATED);
    }

    /** Đường đọc khôi phục cho lịch gói đặt như dịch vụ thường (không khóa, không ghi). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse findSimple(Integer appointmentId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        MedicalRecord record = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        return response(appointment, record, state(appointment, record, List.of(), false), null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse receive(User actor, Integer appointmentId, Integer patientId, Integer serviceId,
                                     ReceptionRequest request) {
        // Định tuyến (đọc thường) → tập nguồn lực cần khóa: giữ chỗ của lịch ∪ nguồn lực các bước của phiên bản đã chốt
        Integer versionId = store.packageVersionOfAppointment(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        List<StepRow> routingSteps = store.steps(versionId);
        Set<Integer> resourceIds = new TreeSet<>();
        store.holdsOf(appointmentId).forEach(h -> resourceIds.add(h.resourceId()));
        routingSteps.forEach(s -> {
            resourceIds.add(s.roomResourceId());
            if (s.staffResourceId() != null) {
                resourceIds.add(s.staffResourceId());
            }
        });

        Map<Integer, ResourceRow> resources = store.lockResources(resourceIds, false);
        patientRepository.lockById(patientId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        Appointment appointment = appointmentRepository.lockById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (appointment.getDoctor() != null || appointment.getHealthPlan() == null
                || !Objects.equals(appointment.getHealthPlan().getId(), serviceId) || appointment.getPatient() == null
                || !Objects.equals(appointment.getPatient().getId(), patientId)
                || !Objects.equals(store.packageVersionOfAppointment(appointmentId).orElse(null), versionId)) {
            throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
        }

        // Đọc lại dưới khóa lịch: lần tiếp nhận trước (nếu có) đã commit
        MedicalRecord existing = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        List<StepRow> steps = store.findVersion(versionId).isPresent() ? store.steps(versionId) : List.of();
        ReceptionResponse.State state = state(appointment, existing, steps);
        switch (state) {
            case RECEIVED -> {
                return response(appointment, existing, state, ReceptionResponse.Outcome.EXISTING);
            }
            case INCONSISTENT -> throw new AppException(ErrorCode.RECEPTION_INCONSISTENT);
            case UNRECONCILED -> throw new AppException(ErrorCode.RECEPTION_UNRECONCILED);
            case NOT_APPLICABLE -> throw new AppException(ErrorCode.RECEPTION_STATUS_INVALID);
            case NOT_RECEIVED -> {
                // tiếp tục tiếp nhận lần đầu
            }
        }

        // ---- 9.1: mọi điều kiện kiểm TRƯỚC lần ghi đầu tiên
        LocalDate today = LocalDate.now(clock);
        if (!today.equals(appointment.getDate())) {
            throw new AppException(ErrorCode.RECEPTION_NOT_TODAY);
        }
        VersionRow version = store.findVersion(versionId)
                .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING));
        if (steps.isEmpty() || !Objects.equals(version.packageId(), serviceId) || ConclusionStep.ofSteps(steps).filter(PackageStore.StepRow::required).isEmpty()) {
            throw new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING);
        }
        BigDecimal amount = appointment.getTotalAmount();
        if (amount == null || amount.signum() < 0) {
            throw new AppException(ErrorCode.RECEPTION_AMOUNT_INVALID);
        }
        List<HoldRow> holds = store.holdsOf(appointmentId);
        if (holds.isEmpty()) {
            // lịch chờ tiếp nhận mà mất giữ chỗ = dữ liệu bị đổi ngoài lệnh; không tự giữ lại
            throw new AppException(ErrorCode.RECEPTION_INCONSISTENT);
        }
        List<AffectedResourceException.Affected> affected = unavailable(steps, holds, resources, appointment.getDate());
        if (!affected.isEmpty()) {
            throw new AffectedResourceException(ErrorCode.RECEPTION_RESOURCE_UNAVAILABLE, affected);
        }
        boolean collect = amount.signum() > 0;
        if (collect && (request == null || !Boolean.TRUE.equals(request.getPaymentCollected()))) {
            throw new AppException(ErrorCode.RECEPTION_PAYMENT_NOT_CONFIRMED);
        }
        HealthPlan packagePlan = appointment.getHealthPlan();
        Map<Integer, HealthPlan> labServices = new HashMap<>();
        Map<Integer, String> labRooms = new HashMap<>();
        for (StepRow step : steps) {
            if (STEP_LAB.equals(step.type())) {
                labServices.put(step.id(), serviceRepository.findById(step.labServiceId())
                        .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING)));
                labRooms.put(step.id(), store.roomLabel(effective(appointment.getId(), step).roomResourceId())
                        .orElseThrow(() -> new AppException(ErrorCode.RECEPTION_PACKAGE_VERSION_MISSING)));
            }
        }
        Map<Integer, List<Integer>> prerequisites = store.prerequisites(versionId);

        // ---- 9.2: ghi đủ bộ trong cùng giao dịch
        LocalDateTime now = LocalDateTime.now(clock);
        MedicalRecord record = new MedicalRecord();
        record.setCode(RECORD_CODE_PREFIX + appointment.getId());
        record.setPatient(appointment.getPatient());
        record.setDoctor(null);
        record.setHealthPlan(packagePlan);
        record.setAppointment(appointment);
        record.setSymptoms(request != null && request.getSymptoms() != null && !request.getSymptoms().isBlank()
                ? request.getSymptoms() : appointment.getSymptoms());
        record.setFee(amount);
        record.setTotal(amount);
        medicalRecordRepository.save(record);

        Invoice invoice = new Invoice();
        invoice.setMedicalRecord(record);
        invoice.setPatient(appointment.getPatient());
        invoice.setCode(INVOICE_CODE_PREFIX + appointment.getId());
        invoice.setTotalAmount(amount);
        invoice.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        invoice.setStatus(Invoice.PaymentStatus.DA_THANH_TOAN);
        invoice.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        invoice.setCashier(collect ? actor : null);
        invoiceRepository.save(invoice);

        InvoiceDetail line = new InvoiceDetail();
        line.setInvoice(invoice);
        line.setHealthPlan(packagePlan);
        line.setDescription("Gói khám: " + packagePlan.getName());
        line.setFee(amount);
        line.setPaidAmount(collect ? amount : BigDecimal.ZERO);
        line.setPaymentMethod(collect ? Invoice.PaymentMethod.TIEN_MAT : null);
        line.setStatus(InvoiceDetail.Status.DA_THANH_TOAN);
        invoice.getInvoiceDetails().add(line);
        invoiceDetailRepository.save(line);
        record.setInvoice(invoice);

        Map<Integer, LabOrder> stepLabs = new HashMap<>();
        for (StepRow step : steps) {
            if (!STEP_LAB.equals(step.type())) {
                continue;
            }
            LabOrder lab = new LabOrder();
            lab.setMedicalRecord(record);
            lab.setCode(LAB_CODE_PREFIX + appointment.getId() + "-" + step.order());
            lab.setHealthPlan(labServices.get(step.id()));
            lab.setPrice(BigDecimal.ZERO);
            lab.setRoom(labRooms.get(step.id()));
            lab.setStatus(LabOrder.TestStatus.CHO_THUC_HIEN);
            labOrderRepository.save(lab);
            stepLabs.put(step.id(), lab);
        }
        // phiếu, hóa đơn, dòng phí, chỉ định dùng khóa IDENTITY nên đã được INSERT ngay khi save: khóa ngoại của tiến trình
        // hợp lệ mà không cần flush tường minh (flush lần hai làm Hibernate so ảnh chụp collection, kéo hashCode vòng của
        // Lombok MedicalRecord <-> Invoice). Chỉ flush lúc commit như nhánh bác sĩ.
        for (StepRow step : steps) {
            boolean reception = STEP_RECEPTION.equals(step.type());
            LabOrder lab = stepLabs.get(step.id());
            String pre = prerequisites.getOrDefault(step.id(), List.of()).stream().map(String::valueOf)
                    .collect(Collectors.joining(","));
            store.insertProgress(record.getId(), effective(appointment.getId(), step), pre.isEmpty() ? null : pre, reception ? "HOAN_THANH" : "CHO",
                    reception ? actor.getId() : null, reception ? now : null, reception ? now : null,
                    lab == null ? null : lab.getId());
        }
        if (events != null) {
            events.stepsCreated(record.getId());
        }

        appointment.setStatus(Appointment.AppointmentStatus.HOAN_THANH);
        appointmentRepository.save(appointment);
        return response(appointment, record, ReceptionResponse.State.RECEIVED, ReceptionResponse.Outcome.CREATED);
    }

    /** Bước với nguồn lực hiệu lực sau điều chỉnh của admin (mục 6 (a)); không điều chỉnh thì giữ nguyên. */
    StepRow effective(Integer appointmentId, StepRow step) {
        Integer room = store.adjustedResource(appointmentId, step.id(), "PHONG").orElse(step.roomResourceId());
        Integer staff = step.staffResourceId() == null ? null
                : store.adjustedResource(appointmentId, step.id(), "NHAN_LUC").orElse(step.staffResourceId());
        return new StepRow(step.id(), step.versionId(), step.order(), step.type(), step.name(), step.required(), room, staff,
                step.labServiceId(), step.offsetMinutes(), step.durationMinutes());
    }

    /** Đường đọc khôi phục (ADMIN/LE_TAN, quyền đã kiểm): không khóa, không ghi. */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReceptionResponse find(Integer appointmentId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        MedicalRecord record = medicalRecordRepository.findByAppointmentIdWithInvoice(appointmentId).orElse(null);
        Integer packageVersion = store.packageVersionOfAppointment(appointmentId).orElse(null);
        List<StepRow> steps = packageVersion == null || store.findVersion(packageVersion).isEmpty() ? List.of() : store.steps(packageVersion);
        return response(appointment, record, state(appointment, record, steps), null);
    }

    // ------------------------------------------------------------------------------------------------ khả dụng

    /** Ô giữ chỗ không còn đáp ứng: nguồn lực mất/tắt, hoặc số giữ (gồm lịch này) vượt sức chứa hiệu lực hiện tại. */
    List<AffectedResourceException.Affected> unavailable(List<StepRow> steps, List<HoldRow> holds,
                                                         Map<Integer, ResourceRow> resources, LocalDate date) {
        Map<Integer, StepRow> byId = steps.stream().collect(Collectors.toMap(StepRow::id, s -> s, (a, b) -> a, LinkedHashMap::new));
        Set<String> seen = new LinkedHashSet<>();
        List<AffectedResourceException.Affected> affected = new ArrayList<>();
        for (HoldRow hold : holds) {
            ResourceRow resource = resources.get(hold.resourceId());
            String reason = null;
            if (resource == null) {
                reason = "MISSING";
            } else if (!resource.active()) {
                reason = "INACTIVE";
            } else if (store.held(resource.id(), date, hold.bucket()) > store.capacity(resource, date, hold.bucket())) {
                reason = "CAPACITY";
            }
            if (reason != null && seen.add(hold.stepId() + ":" + hold.resourceId())) {
                StepRow step = byId.get(hold.stepId());
                affected.add(new AffectedResourceException.Affected(hold.stepId(), step == null ? null : step.name(),
                        hold.resourceId(), resource == null ? null : resource.name(), reason));
            }
        }
        return affected;
    }

    // ------------------------------------------------------------------------------------------------ trạng thái

    ReceptionResponse.State state(Appointment appointment, MedicalRecord record, List<StepRow> steps) {
        return state(appointment, record, steps, true);
    }

    /** {@code withProgress=false}: lịch gói đặt như dịch vụ thường (không có dòng tiến trình bước để đối soát). */
    ReceptionResponse.State state(Appointment appointment, MedicalRecord record, List<StepRow> steps, boolean withProgress) {
        Appointment.AppointmentStatus status = appointment.getStatus();
        if (record != null) {
            return status == Appointment.AppointmentStatus.HOAN_THANH && consistent(appointment, record, steps, withProgress)
                    ? ReceptionResponse.State.RECEIVED : ReceptionResponse.State.INCONSISTENT;
        }
        if (status == Appointment.AppointmentStatus.DA_XAC_NHAN) {
            return ReceptionResponse.State.NOT_RECEIVED;
        }
        if (status == Appointment.AppointmentStatus.HOAN_THANH) {
            return ReceptionResponse.State.UNRECONCILED;
        }
        return ReceptionResponse.State.NOT_APPLICABLE;
    }

    /**
     * Bất biến "khoản gói ban đầu" (mục 9.3): liên kết phiếu–lịch–hóa đơn–bệnh nhân đúng; phí phiếu = S; đúng MỘT dòng phí
     * gói = S, đã thu S (S = 0: đã thu 0, không phương thức); số dòng tiến trình = số bước của phiên bản đã chốt, đúng tập
     * bước; mỗi bước xét nghiệm gắn đúng một chỉ định của phiếu cùng dịch vụ; tổng ≥ S, đã thu ≥ khoản gói và ≤ tổng.
     * Dịch vụ phát sinh (dòng phí/chỉ định khác) không làm mâu thuẫn.
     */
    boolean consistent(Appointment appointment, MedicalRecord record, List<StepRow> steps) {
        return consistent(appointment, record, steps, true);
    }

    boolean consistent(Appointment appointment, MedicalRecord record, List<StepRow> steps, boolean withProgress) {
        Invoice invoice = record.getInvoice();
        Integer patientId = appointment.getPatient() == null ? null : appointment.getPatient().getId();
        Integer packageId = appointment.getHealthPlan() == null ? null : appointment.getHealthPlan().getId();
        if (invoice == null || patientId == null || packageId == null || (withProgress && steps.isEmpty())) {
            return false;
        }
        if (record.getAppointment() == null || !Objects.equals(record.getAppointment().getId(), appointment.getId())
                || (invoice.getMedicalRecord() != null && !Objects.equals(invoice.getMedicalRecord().getId(), record.getId()))
                || record.getPatient() == null || !Objects.equals(record.getPatient().getId(), patientId)
                || invoice.getPatient() == null || !Objects.equals(invoice.getPatient().getId(), patientId)) {
            return false;
        }
        BigDecimal amount = appointment.getTotalAmount();
        if (amount == null || amount.signum() < 0 || !same(record.getFee(), amount)) {
            return false;
        }
        List<InvoiceDetail> packageLines = packageLines(invoice, packageId);
        if (packageLines.size() != 1) {
            return false;
        }
        InvoiceDetail line = packageLines.get(0);
        if (!same(line.getFee(), amount) || line.getStatus() != InvoiceDetail.Status.DA_THANH_TOAN) {
            return false;
        }
        boolean collected = amount.signum() > 0;
        if (collected ? !same(line.getPaidAmount(), amount) || line.getPaymentMethod() == null || invoice.getCashier() == null
                : !same(line.getPaidAmount(), BigDecimal.ZERO) || line.getPaymentMethod() != null) {
            return false;
        }
        BigDecimal total = invoice.getTotalAmount();
        BigDecimal paid = invoice.getPaidAmount();
        if (total == null || paid == null || total.compareTo(amount) < 0 || paid.compareTo(line.getPaidAmount()) < 0
                || paid.compareTo(total) > 0) {
            return false;
        }
        if (!withProgress) {
            return true;
        }
        List<ProgressRow> progress = store.progressOf(record.getId());
        Set<Integer> stepIds = steps.stream().map(StepRow::id).collect(Collectors.toSet());
        Set<Integer> progressSteps = progress.stream().map(ProgressRow::stepId).collect(Collectors.toSet());
        if (progress.size() != steps.size() || !progressSteps.equals(stepIds)) {
            return false;
        }
        Map<Integer, Integer> labServices = store.labOrderServices(record.getId());
        Set<Integer> usedLabs = new HashSet<>();
        for (StepRow step : steps) {
            ProgressRow row = progress.stream().filter(p -> Objects.equals(p.stepId(), step.id())).findFirst().orElse(null);
            if (row == null) {
                return false;
            }
            if (STEP_LAB.equals(step.type())) {
                if (row.labOrderId() == null || !labServices.containsKey(row.labOrderId())
                        || !Objects.equals(labServices.get(row.labOrderId()), step.labServiceId()) || !usedLabs.add(row.labOrderId())) {
                    return false;
                }
            } else if (row.labOrderId() != null) {
                return false;
            }
        }
        return true;
    }

    private static List<InvoiceDetail> packageLines(Invoice invoice, Integer packageId) {
        return invoice.getInvoiceDetails() == null ? List.of() : invoice.getInvoiceDetails().stream()
                .filter(d -> d != null && d.getHealthPlan() != null && Objects.equals(d.getHealthPlan().getId(), packageId))
                .toList();
    }

    private static boolean same(BigDecimal value, BigDecimal expected) {
        return value != null && value.compareTo(expected) == 0;
    }

    // ------------------------------------------------------------------------------------------------ phản hồi

    ReceptionResponse response(Appointment appointment, MedicalRecord record, ReceptionResponse.State state,
                               ReceptionResponse.Outcome outcome) {
        ReceptionResponse response;
        if (appointment != null) {
            response = AppointmentReceptionCommand.response(appointment, record, state, outcome);
        } else {
            response = new ReceptionResponse();
            response.setState(state);
            response.setOutcome(outcome);
            response.setRecordId(record.getId());
            response.setRecordCode(record.getCode());
            response.setRecordStatus(record.getStatus());
            response.setMedicalRecordId(record.getId());
            response.setMedicalRecordCode(record.getCode());
            response.setMedicalRecordStatus(record.getStatus());
            response.setPatientId(record.getPatient().getId());
            response.setAppointmentDate(record.getDate() == null ? null : record.getDate().toLocalDate());
            response.setServiceId(record.getHealthPlan() == null ? null : record.getHealthPlan().getId());
        }
        response.setAppointmentLinked(appointment != null);
        if (record == null) {
            return response;
        }
        Integer packageId = record.getHealthPlan() == null ? null : record.getHealthPlan().getId();
        Invoice invoice = record.getInvoice();
        if (invoice != null) {
            ReceptionResponse.InvoiceView view = new ReceptionResponse.InvoiceView();
            view.setId(invoice.getId());
            view.setCode(invoice.getCode());
            view.setTotal(invoice.getTotalAmount());
            view.setPaid(invoice.getPaidAmount());
            view.setDue(invoice.getTotalAmount() == null || invoice.getPaidAmount() == null ? null
                    : invoice.getTotalAmount().subtract(invoice.getPaidAmount()));
            view.setStatus(invoice.getStatus());
            boolean packageLineSeen = false;
            for (InvoiceDetail detail : invoice.getInvoiceDetails() == null ? List.<InvoiceDetail>of() : invoice.getInvoiceDetails()) {
                ReceptionResponse.InvoiceLineView lineView = new ReceptionResponse.InvoiceLineView();
                boolean isPackage = !packageLineSeen && detail.getHealthPlan() != null
                        && Objects.equals(detail.getHealthPlan().getId(), packageId);
                packageLineSeen |= isPackage;
                lineView.setKind(isPackage ? "PACKAGE" : "EXTRA");
                lineView.setLineId(detail.getId());
                lineView.setServiceId(detail.getHealthPlan() == null ? null : detail.getHealthPlan().getId());
                lineView.setDescription(detail.getDescription() != null ? detail.getDescription()
                        : detail.getHealthPlan() == null ? null : detail.getHealthPlan().getName());
                lineView.setFee(detail.getFee());
                lineView.setPaid(detail.getPaidAmount());
                lineView.setStatus(detail.getStatus());
                view.getLines().add(lineView);
                if (!isPackage) {
                    ReceptionResponse.ExtraView extra = new ReceptionResponse.ExtraView();
                    HealthPlan service = detail.getHealthPlan();
                    extra.setLineId(detail.getId());
                    extra.setServiceId(service == null ? null : service.getId());
                    extra.setKind(service != null && service.getType() == HealthPlan.ServiceType.XET_NGHIEM ? "LAB" : "SERVICE");
                    extra.setName(lineView.getDescription());
                    extra.setFee(detail.getFee());
                    extra.setPaid(detail.getPaidAmount());
                    response.getExtras().add(extra);
                }
            }
            response.setInvoice(view);
        }
        List<ReceptionResponse.StepView> stepViews = stepViews(store.progressOf(record.getId()));
        stepViews.forEach(v -> v.setRoom(v.getRoomResourceId() == null ? null : store.roomLabel(v.getRoomResourceId()).orElse(null)));
        response.setSteps(stepViews);
        return response;
    }

    /** Called after PackageRecordAccess: legacy walk-ins stay visible with an empty step list; reads never reconstruct history. */
    public ReceptionResponse findDirect(Integer recordId) {
        MedicalRecord record = medicalRecordRepository.findById(recordId)
                .filter(r -> r.getAppointment() == null && r.getHealthPlan() != null)
                .orElseThrow(() -> new AppException(ErrorCode.STEP_NOT_FOUND));
        return response(null, record, ReceptionResponse.State.RECEIVED, null);
    }

    static List<ReceptionResponse.StepView> stepViews(List<ProgressRow> progress) {
        Map<Integer, String> stateByStep = new HashMap<>();
        progress.forEach(p -> stateByStep.put(p.stepId(), p.state()));
        List<ReceptionResponse.StepView> views = new ArrayList<>();
        for (ProgressRow p : progress) {
            ReceptionResponse.StepView view = new ReceptionResponse.StepView();
            view.setStepId(p.stepId());
            view.setOrder(p.order());
            view.setType(p.type());
            view.setName(p.name());
            view.setRequired(p.required());
            view.setState(p.state());
            view.setStartedAt(p.startedAt());
            view.setFinishedAt(p.finishedAt());
            view.setPerformedBy(p.performedByName());
            view.setPerformedById(p.performedBy());
            view.setLabOrderId(p.labOrderId());
            view.setRoomResourceId(p.roomResourceId());
            view.setSkipReason(p.skipReason());
            view.setVersion(p.version());
            List<Integer> blockedBy = new ArrayList<>();
            if (p.prerequisites() != null && !p.prerequisites().isBlank()) {
                Arrays.stream(p.prerequisites().split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Integer::valueOf)
                        .filter(id -> !"HOAN_THANH".equals(stateByStep.get(id)) && !"BO_QUA".equals(stateByStep.get(id)))
                        .forEach(blockedBy::add);
            }
            view.setBlockedBy(blockedBy);
            view.setCanStart("CHO".equals(p.state()) && blockedBy.isEmpty());
            views.add(view);
        }
        return views;
    }
}
