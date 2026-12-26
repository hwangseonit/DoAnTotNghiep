package com.dcm.demo.service.pkg;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.BookingPatientAccess;
import com.dcm.demo.service.booking.DoctorSlotPolicy;
import com.dcm.demo.service.pkg.PackageStore.PackageRow;
import com.dcm.demo.service.pkg.PackageStore.ResourceRow;
import com.dcm.demo.service.pkg.PackageStore.SlotRow;
import com.dcm.demo.service.pkg.PackageStore.StepRow;
import com.dcm.demo.service.pkg.PackageStore.VersionRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Đặt lịch gói (hợp đồng D8-PKG mục 5, 7). Chạy trong transaction đặt lịch của AppointmentServiceImpl
 * (BookingTransactions: REQUIRES_NEW, READ_COMMITTED, 10 giây); tự nó không mở transaction.
 * <p>
 * Thứ tự khóa: gói (FOR SHARE) → nguồn lực của MỌI bước (id tăng dần, FOR UPDATE, khóa hết trước) → suất (FOR UPDATE) →
 * bệnh nhân → (ghi lịch). Mọi kiểm điều kiện chạy SAU khi đủ khóa, đọc trực tiếp từ DB; vi phạm bất kỳ → từ chối trước
 * lần ghi đầu tiên. Lịch, phiên bản đã chốt, giá chốt S và các dòng giữ chỗ được ghi trong cùng giao dịch.
 */
@Component
@RequiredArgsConstructor
public class PackageAppointmentBooking {
    private final BookingActorResolver actorResolver;
    private final BookingPatientAccess patientAccess;
    private final PackageStore store;
    private final ExaminationServiceRepository serviceRepository;
    private final PatientRepository patientRepository;
    private final AppointmentRepository appointmentRepository;
    private final Clock clock;
    /** Cờ D8-PKG (mặc định TẮT): tắt thì không chạm bảng/cột V2, backend chạy được trên schema chưa áp migration. */
    @org.springframework.beans.factory.annotation.Value("${pk.d8pkg.enabled:false}")
    private boolean d8pkgEnabled;

    public boolean enabled() {
        return d8pkgEnabled;
    }

    /** Thông tin gói của lịch (đọc tươi); rỗng khi D8-PKG tắt hoặc lịch không phải gói. */
    public Optional<PackageStore.AppointmentPackageInfo> info(Integer appointmentId) {
        if (!d8pkgEnabled || appointmentId == null) {
            return Optional.empty();
        }
        return store.packageInfoOfAppointment(appointmentId).filter(i -> i.versionId() != null);
    }

    /**
     * Luồng suất D8 riêng (mở suất theo ngày/giờ, giữ chỗ phòng/nhóm bác sĩ). MẶC ĐỊNH TẮT: gói đặt như dịch vụ thường qua
     * {@link com.dcm.demo.service.booking.ServiceAppointmentBooking} (giờ khả dụng, chống trùng giờ của bệnh nhân và sức chứa theo
     * dịch vụ do backend quyết định). Chỉ bật cho test/đối chiếu luồng cũ.
     */
    @org.springframework.beans.factory.annotation.Value("${pk.d8pkg.slots-booking:false}")
    private boolean slotsBooking;

    /** Gói đặt theo luồng suất D8 (cờ {@code pk.d8pkg.slots-booking}); mặc định false → gói đi nhánh dịch vụ chung. */
    public boolean isOnlinePackage(Integer serviceId) {
        return slotsBooking && packageInfoRow(serviceId).map(PackageRow::isOnlinePackage).orElse(false);
    }

    /**
     * Nhánh dịch vụ chung: nếu dịch vụ là gói có phiên bản hiện hành thì kiểm điều kiện bán (DICH_VU, hoạt động, đang bán) và trả
     * phiên bản đã chốt (giá chốt S); không phải gói → rỗng. Caller (ServiceAppointmentBooking/ServiceAvailabilityQuery) đã khóa
     * dịch vụ nên đọc DB ở đây là đọc hiện hành dưới khóa. Đóng bán → APPT_409_PACKAGE_NOT_ON_SALE.
     */
    public Optional<VersionRow> onSaleVersion(Integer serviceId) {
        Optional<PackageRow> pkg = packageInfoRow(serviceId);
        if (pkg.isEmpty()) {
            return Optional.empty();
        }
        packageRejection(pkg.get()).ifPresent(code -> {
            throw new AppException(code);
        });
        VersionRow version = store.findVersion(pkg.get().currentVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID));
        if (version.price() == null || version.price().signum() < 0) {
            throw new AppException(ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        }
        return Optional.of(version);
    }

    /** Ghi phiên bản đã chốt cho lịch gói đặt như dịch vụ thường (không suất). */
    public void recordSimpleBooking(Integer appointmentId, Integer versionId) {
        store.setAppointmentPackage(appointmentId, null, versionId);
    }

    /** Gói có phiên bản hiện hành (đọc nhanh, không khóa); độc lập với cờ luồng suất. */
    public Optional<PackageRow> packageInfoRow(Integer serviceId) {
        if (!d8pkgEnabled || serviceId == null || serviceId <= 0) {
            return Optional.empty();
        }
        return store.findPackage(serviceId).filter(PackageRow::isOnlinePackage);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Appointment book(AppointmentRequest request) {
        User actor = actorResolver.requireActor();
        if (request.getPatientId() == null || request.getDate() == null || request.getTime() == null
                || request.getPatientId() <= 0 || request.getHealthPlanId() == null || request.getHealthPlanId() <= 0) {
            throw new AppException(ErrorCode.APPOINTMENT_REQUEST_INVALID);
        }
        patientAccess.authorize(actor, request.getPatientId());
        DoctorSlotPolicy.Channel channel = BookingActorResolver.channelOf(actor);
        LocalDate date = request.getDate();
        LocalTime time = request.getTime();
        LocalDateTime now = LocalDateTime.now(clock);
        windowRejection(channel, now, date, time).ifPresent(code -> {
            throw new AppException(code);
        });

        // 1) gói (SHARE): tắt bán/đổi phiên bản (EXCLUSIVE) không chen giữa lúc kiểm và lúc ghi
        PackageRow pkg = store.lockPackage(request.getHealthPlanId(), false)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID));
        packageRejection(pkg).ifPresent(code -> {
            throw new AppException(code);
        });
        VersionRow version = store.findVersion(pkg.currentVersionId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID));
        if (version.price() == null || version.price().signum() < 0) {
            throw new AppException(ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        }
        List<StepRow> steps = store.steps(version.id());
        if (steps.isEmpty()) {
            throw new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
        PackagePlan plan = PackagePlan.of(steps, date, time)
                .orElseThrow(() -> new AppException(ErrorCode.PACKAGE_RESOURCE_FULL));

        // 2) nguồn lực của mọi bước, id tăng dần, khóa hết trước khi kiểm
        Map<Integer, ResourceRow> resources = store.lockResources(plan.resourceIds(), true);
        // 3) suất
        SlotRow slot = store.lockSlot(pkg.id(), date, time)
                .orElseThrow(() -> new AppException(ErrorCode.PACKAGE_SLOT_CLOSED));
        // 4) bệnh nhân
        Patient patient = patientRepository.lockById(request.getPatientId())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_PATIENT_INVALID));

        // Kiểm dưới khóa (đọc trực tiếp DB)
        if (!slot.isOpen()) {
            throw new AppException(ErrorCode.PACKAGE_SLOT_CLOSED);
        }
        if (store.slotOccupancy(slot.id()) >= slot.capacity()) {
            throw new AppException(ErrorCode.PACKAGE_FULL);
        }
        for (StepRow step : steps) {
            if (step.labServiceId() != null && !Boolean.TRUE.equals(store.serviceActive(step.labServiceId()).orElse(null))) {
                throw new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID);
            }
        }
        for (Map.Entry<PackagePlan.Cell, Integer> need : plan.demand().entrySet()) {
            ResourceRow resource = resources.get(need.getKey().resourceId());
            if (resource == null || !resource.active()) {
                throw new AppException(ErrorCode.PACKAGE_RESOURCE_FULL);
            }
            long held = store.held(resource.id(), date, need.getKey().bucket());
            int capacity = store.capacity(resource, date, need.getKey().bucket());
            if (held + need.getValue() > capacity) {
                throw new AppException(ErrorCode.PACKAGE_RESOURCE_FULL);
            }
        }
        List<LocalTime> busy = DoctorSlotPolicy.occupiedTimes(
                appointmentRepository.findOccupyingByPatientAndDate(patient.getId(), date, DoctorSlotPolicy.OCCUPYING));
        if (DoctorSlotPolicy.overlapsSlot(time, busy)) {
            throw new AppException(ErrorCode.APPOINTMENT_PATIENT_BUSY);
        }

        // Ghi: lịch (giá/phiên bản/suất do server quyết định) → giữ chỗ, cùng giao dịch
        HealthPlan planEntity = serviceRepository.findById(pkg.id())
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_SERVICE_INVALID));
        Appointment appointment = new Appointment();
        appointment.setHealthPlan(planEntity);
        appointment.setDoctor(null);
        appointment.setPatient(patient);
        appointment.setDate(date);
        appointment.setTime(time);
        appointment.setSymptoms(request.getSymptoms());
        appointment.setStatus(Appointment.AppointmentStatus.DA_XAC_NHAN);
        appointment.setTotalAmount(version.price());
        appointment.setBookingDate(now);
        appointment.setEmail(actor.getEmail());
        appointmentRepository.saveAndFlush(appointment);
        store.setAppointmentPackage(appointment.getId(), slot.id(), version.id());
        for (PackageStore.HoldRow hold : plan.holds()) {
            store.insertHold(new PackageStore.HoldRow(appointment.getId(), hold.stepId(), hold.resourceId(), date, hold.bucket()));
        }
        return appointment;
    }

    static Optional<ErrorCode> windowRejection(DoctorSlotPolicy.Channel channel, LocalDateTime now, LocalDate date,
                                               LocalTime time) {
        if (!PackageBuckets.isBucketStart(time)) {
            return Optional.of(ErrorCode.PACKAGE_SLOT_CLOSED);
        }
        return DoctorSlotPolicy.windowRejection(channel, now, date, time).map(r -> r == DoctorSlotPolicy.Rejection.DATE_OUT_OF_RANGE
                ? ErrorCode.APPOINTMENT_DATE_OUT_OF_RANGE : ErrorCode.APPOINTMENT_TIME_PASSED);
    }

    /** Điều kiện gói (mục 7): DICH_VU, hoạt động, không phải KB001, có phiên bản hiện hành, đang bán. */
    static Optional<ErrorCode> packageRejection(PackageRow pkg) {
        if (HealthPlan.isExamFeeCode(pkg.code())) {
            return Optional.of(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        }
        if (!"DICH_VU".equals(pkg.type()) || !Boolean.TRUE.equals(pkg.status()) || !pkg.isOnlinePackage()) {
            return Optional.of(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
        if (!Boolean.TRUE.equals(pkg.salesOpen())) {
            return Optional.of(ErrorCode.PACKAGE_NOT_ON_SALE);
        }
        return Optional.empty();
    }
}
