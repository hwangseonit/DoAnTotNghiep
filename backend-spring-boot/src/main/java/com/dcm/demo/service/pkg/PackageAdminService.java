package com.dcm.demo.service.pkg;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.BookingTransactions;
import com.dcm.demo.service.pkg.PackageStore.AllocationRow;
import com.dcm.demo.service.pkg.PackageStore.PackageRow;
import com.dcm.demo.service.pkg.PackageStore.ResourceRow;
import com.dcm.demo.service.pkg.PackageStore.SlotRow;
import com.dcm.demo.service.pkg.PackageStore.StepRow;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Lệnh quản trị gói D8-PKG (mục 5.4, 6, 14 — chỉ ADMIN đang hoạt động). Mỗi lệnh một giao dịch BookingTransactions
 * (READ_COMMITTED, 10 giây, lỗi khóa → APPT_409_LOCK). Thứ tự khóa theo mục 4: suất (hàng loạt id tăng dần); nguồn lực
 * EXCLUSIVE id tăng dần; gói EXCLUSIVE. Kiểm điều kiện sau khi đủ khóa, trước lần ghi đầu tiên; {@code expectedVersion}
 * lệch → ADM_409_STALE; lệnh lặp (mở suất đã mở, đóng suất đã đóng) trả kết quả hiện tại, không lỗi.
 */
@Service
@RequiredArgsConstructor
public class PackageAdminService {
    public static final String OPEN = "OPEN";
    public static final String CLOSED = "CLOSED";

    public record SlotView(Integer slotId, Integer packageId, LocalDate date, LocalTime time, int capacity, String state,
                           int version, long booked) {
    }

    public record ResourceView(Integer id, String type, Integer refId, String name, boolean active,
                               Map<String, Integer> capacityByBucket, int version) {
    }

    public record AllocationView(Integer doctorId, LocalDateTime bucketStart, Integer resourceId) {
    }

    public record SalesView(Integer packageId, boolean salesOpen, int version) {
    }

    public record VersionView(Integer packageId, Integer versionId, int number, BigDecimal price, List<Integer> stepIds) {
    }

    public record Impact(List<Map<String, Object>> affectedAppointments, List<Map<String, Object>> openProgress) {
    }

    /** Bước của phiên bản mới; tiên quyết tham chiếu theo {@code order} của bước khác trong cùng phiên bản. */
    public record StepInput(Integer order, String type, String name, Boolean required, Integer roomResourceId,
                            Integer staffResourceId, Integer labServiceId, Integer offsetMinutes, Integer durationMinutes,
                            List<Integer> prerequisiteOrders) {
    }

    private static final Set<String> STEP_TYPES = Set.of("TIEP_NHAN", "SINH_HIEU", "XET_NGHIEM", "KHAM", "KET_LUAN");

    private final BookingActorResolver actorResolver;
    private final PackageStore store;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final PackageCatalogQuery catalog;
    private final PackageViews views;
    private final com.dcm.demo.repository.PatientRepository patientRepository;
    private final com.dcm.demo.repository.AppointmentRepository appointmentRepository;

    // ------------------------------------------------------------------------------------------------ suất

    /** POST: mở/tạo suất. Đã có suất cùng (gói, ngày, giờ) → trả suất hiện tại (lệnh lặp), không đổi. */
    public SlotView createSlot(Integer packageId, LocalDate date, LocalTime time, Integer capacity, String state) {
        return run("admin-slot-create", () -> {
            requireAdmin();
            String target = state == null ? OPEN : state;
            requireSlotRequest(packageId, date, time, capacity, target);
            Optional<SlotRow> existing = store.lockSlot(packageId, date, time);
            if (existing.isPresent()) {
                return view(existing.get());
            }
            requireOpenable(packageId, date, time);
            try {
                Integer id = store.insertSlot(packageId, date, time, capacity, target);
                return view(store.findSlot(id).orElseThrow());
            } catch (DuplicateKeyException e) {
                // lệnh song song vừa tạo cùng suất: trả suất hiện tại
                return view(store.lockSlot(packageId, date, time).orElseThrow(() -> e));
            }
        });
    }

    /** PUT: đổi sức chứa/trạng thái suất với expectedVersion. Giảm dưới số đang giữ → ADM_409_CAPACITY_BELOW_HELD. */
    public SlotView updateSlot(Integer slotId, Integer capacity, String state, Integer expectedVersion) {
        return run("admin-slot-update", () -> {
            requireAdmin();
            if (slotId == null || (state != null && !OPEN.equals(state) && !CLOSED.equals(state))
                    || (capacity != null && capacity < 0) || expectedVersion == null) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            SlotRow slot = store.lockSlotById(slotId).orElseThrow(() -> new AppException(ErrorCode.ADM_REQUEST_INVALID));
            int newCapacity = capacity == null ? slot.capacity() : capacity;
            String newState = state == null ? slot.state() : state;
            if (newCapacity == slot.capacity() && newState.equals(slot.state())) {
                return view(slot); // lệnh lặp
            }
            if (slot.version() != expectedVersion) {
                throw new AppException(ErrorCode.ADM_STALE);
            }
            if (newCapacity < store.slotOccupancy(slot.id())) {
                throw new AppException(ErrorCode.ADM_CAPACITY_BELOW_HELD);
            }
            if (OPEN.equals(newState) && !OPEN.equals(slot.state())) {
                requireOpenable(slot.packageId(), slot.date(), slot.time());
            }
            store.updateSlot(slot.id(), newCapacity, newState);
            return view(store.findSlot(slot.id()).orElseThrow());
        });
    }

    /**
     * Mở (hoặc đóng, khi {@code state = CLOSED}) hàng loạt: khóa mọi suất đã có trong tập theo id tăng dần trước, rồi mới
     * tạo suất còn thiếu (chỉ khi mở). Mọi kiểm điều kiện xong trước lần ghi đầu tiên.
     */
    public List<SlotView> bulk(Integer packageId, LocalDate fromDate, LocalDate toDate, List<LocalTime> times,
                               Integer capacity, String state) {
        return run("admin-slot-bulk", () -> {
            requireAdmin();
            String target = state == null ? OPEN : state;
            if (packageId == null || fromDate == null || toDate == null || toDate.isBefore(fromDate)
                    || fromDate.plusDays(62).isBefore(toDate) || times == null || times.isEmpty()
                    || (!OPEN.equals(target) && !CLOSED.equals(target)) || (OPEN.equals(target) && (capacity == null || capacity < 0))) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            TreeSet<LocalTime> timeSet = new TreeSet<>();
            for (LocalTime t : times) {
                if (!PackageBuckets.isBucketStart(t)) {
                    throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
                }
                timeSet.add(t);
            }
            Map<Integer, SlotRow> locked = new TreeMap<>();
            for (Integer id : store.slotIdsOf(packageId, fromDate, toDate, timeSet)) {
                store.lockSlotById(id).ifPresent(s -> locked.put(s.id(), s));
            }
            Map<String, SlotRow> byKey = new HashMap<>();
            locked.values().forEach(s -> byKey.put(s.date() + "T" + s.time(), s));
            List<Runnable> writes = new ArrayList<>();
            for (LocalDate d = fromDate; !d.isAfter(toDate); d = d.plusDays(1)) {
                for (LocalTime t : timeSet) {
                    SlotRow slot = byKey.get(d + "T" + t);
                    if (slot == null) {
                        if (OPEN.equals(target)) {
                            requireOpenable(packageId, d, t);
                            final LocalDate day = d;
                            final LocalTime at = t;
                            writes.add(() -> {
                                try {
                                    store.insertSlot(packageId, day, at, capacity, OPEN);
                                } catch (DuplicateKeyException ignored) {
                                    // lệnh song song vừa tạo cùng suất; giữ suất của lệnh kia
                                }
                            });
                        }
                        continue;
                    }
                    int newCapacity = OPEN.equals(target) ? capacity : slot.capacity();
                    if (newCapacity == slot.capacity() && target.equals(slot.state())) {
                        continue;
                    }
                    if (newCapacity < store.slotOccupancy(slot.id())) {
                        throw new AppException(ErrorCode.ADM_CAPACITY_BELOW_HELD);
                    }
                    if (OPEN.equals(target) && !OPEN.equals(slot.state())) {
                        requireOpenable(packageId, slot.date(), slot.time());
                    }
                    writes.add(() -> store.updateSlot(slot.id(), newCapacity, target));
                }
            }
            writes.forEach(Runnable::run);
            List<SlotView> result = new ArrayList<>();
            for (LocalDate d = fromDate; !d.isAfter(toDate); d = d.plusDays(1)) {
                for (SlotRow s : store.slotsOf(packageId, d)) {
                    if (timeSet.contains(s.time())) {
                        result.add(view(s));
                    }
                }
            }
            return result;
        });
    }

    /** Suất mở được nếu gói là gói trực tuyến và mọi khung của mọi bước nằm trong giờ hoạt động của phòng (sức chứa > 0). */
    private void requireOpenable(Integer packageId, LocalDate date, LocalTime time) {
        PackageRow pkg = store.findPackage(packageId).filter(PackageRow::isOnlinePackage)
                .orElseThrow(() -> new AppException(ErrorCode.ADM_REQUEST_INVALID));
        List<StepRow> steps = store.steps(pkg.currentVersionId());
        PackagePlan plan = PackagePlan.of(steps, date, time)
                .orElseThrow(() -> new AppException(ErrorCode.ADM_SLOT_OUT_OF_HOURS));
        Map<Integer, Map<LocalTime, Integer>> roomHours = new HashMap<>();
        for (StepRow step : steps) {
            Map<LocalTime, Integer> hours = roomHours.computeIfAbsent(step.roomResourceId(), store::roomCapacities);
            for (LocalTime bucket : PackageBuckets.of(time, step.offsetMinutes(), step.durationMinutes()).orElseThrow()) {
                if (hours.getOrDefault(bucket, 0) <= 0) {
                    throw new AppException(ErrorCode.ADM_SLOT_OUT_OF_HOURS);
                }
            }
        }
        if (plan.holds().isEmpty()) {
            throw new AppException(ErrorCode.ADM_SLOT_OUT_OF_HOURS);
        }
    }

    private static void requireSlotRequest(Integer packageId, LocalDate date, LocalTime time, Integer capacity, String state) {
        if (packageId == null || date == null || !PackageBuckets.isBucketStart(time) || capacity == null || capacity < 0
                || (!OPEN.equals(state) && !CLOSED.equals(state))) {
            throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
        }
    }

    private SlotView view(SlotRow s) {
        return new SlotView(s.id(), s.packageId(), s.date(), s.time(), s.capacity(), s.state(), s.version(),
                store.slotOccupancy(s.id()));
    }

    // ------------------------------------------------------------------------------------------------ nguồn lực

    public ResourceView createResource(String type, Integer refId, String name, Boolean active,
                                       Map<LocalTime, Integer> capacityByBucket) {
        return run("admin-resource-create", () -> {
            requireAdmin();
            if (!"PHONG".equals(type) && !"NHAN_LUC".equals(type) || ("PHONG".equals(type) && refId == null)
                    || !validCapacities(capacityByBucket)) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            String label = name != null && !name.isBlank() ? name.trim() : type + "-" + refId;
            Integer id;
            try {
                id = store.insertResource(type, "PHONG".equals(type) ? refId : null, "NHAN_LUC".equals(type) ? refId : null,
                        label, active == null || active);
            } catch (org.springframework.dao.DataIntegrityViolationException e) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            if ("PHONG".equals(type) && capacityByBucket != null) {
                store.replaceRoomCapacities(id, capacityByBucket);
            }
            return resourceView(store.findResource(id).orElseThrow());
        });
    }

    /**
     * PUT nguồn lực (EXCLUSIVE). Rào mục 6: không tắt khi còn lịch DA_XAC_NHAN từ hôm nay giữ chỗ hoặc tiến trình
     * CHO/DANG_THUC_HIEN dùng nguồn lực (ADM_409_RESOURCE_HAS_BOOKINGS); không giảm sức chứa khung dưới số đang giữ
     * (ADM_409_CAPACITY_BELOW_HELD). Không có lựa chọn xử lý (a)/(b) ở bản này.
     */
    public ResourceView updateResource(Integer id, Boolean active, Map<LocalTime, Integer> capacityByBucket,
                                       Integer expectedVersion) {
        return run("admin-resource-update", () -> {
            requireAdmin();
            if (id == null || expectedVersion == null || !validCapacities(capacityByBucket)) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            ResourceRow resource = store.lockResources(List.of(id), true).get(id);
            if (resource == null) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            boolean newActive = active == null ? resource.active() : active;
            boolean capacityChange = resource.isRoom() && capacityByBucket != null
                    && !capacityByBucket.equals(store.roomCapacities(id));
            if (newActive == resource.active() && !capacityChange) {
                return resourceView(resource); // lệnh lặp
            }
            if (resource.version() != expectedVersion) {
                throw new AppException(ErrorCode.ADM_STALE);
            }
            LocalDate today = LocalDate.now(clock);
            if (resource.active() && !newActive && (!store.pendingAppointmentsHolding(id, today).isEmpty()
                    || !store.openProgressUsing(id).isEmpty())) {
                throw new AppException(ErrorCode.ADM_RESOURCE_HAS_BOOKINGS);
            }
            if (capacityChange) {
                for (Map.Entry<LocalTime, Long> held : store.maxHeldByBucketFrom(id, today).entrySet()) {
                    if (capacityByBucket.getOrDefault(held.getKey(), 0) < held.getValue()) {
                        throw new AppException(ErrorCode.ADM_CAPACITY_BELOW_HELD);
                    }
                }
                store.replaceRoomCapacities(id, capacityByBucket);
            }
            store.updateResource(id, newActive);
            return resourceView(store.findResource(id).orElseThrow());
        });
    }

    public Impact impact(Integer resourceId) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        return template.execute(status -> {
            requireAdmin();
            store.findResource(resourceId).orElseThrow(() -> new AppException(ErrorCode.ADM_REQUEST_INVALID));
            return new Impact(store.pendingAppointmentsHolding(resourceId, LocalDate.now(clock)),
                    store.openProgressUsing(resourceId));
        });
    }

    private static boolean validCapacities(Map<LocalTime, Integer> capacities) {
        return capacities == null || capacities.entrySet().stream()
                .allMatch(e -> PackageBuckets.isBucketStart(e.getKey()) && e.getValue() != null && e.getValue() >= 0);
    }

    private ResourceView resourceView(ResourceRow r) {
        Map<String, Integer> capacities = new LinkedHashMap<>();
        if (r.isRoom()) {
            store.roomCapacities(r.id()).forEach((k, v) -> capacities.put(k.toString(), v));
        }
        return new ResourceView(r.id(), r.type(), r.isRoom() ? r.roomId() : r.departmentId(), r.name(), r.active(),
                capacities, r.version());
    }

    // ------------------------------------------------------------------------------------------------ phân bổ bác sĩ

    /**
     * PUT phân bổ (bác sĩ, khung) → nhóm NHAN_LUC; {@code resourceId = null} gỡ phân bổ. Khóa EXCLUSIVE mọi nhóm liên quan
     * (cũ, mới) theo id tăng dần. Bác sĩ đã thuộc nhóm khác ở khung → ADM_409_ALLOCATION_CONFLICT (phải gỡ trước). Gỡ làm
     * sức chứa nhóm thấp hơn số đang giữ → ADM_409_CAPACITY_BELOW_HELD.
     */
    public AllocationView allocate(Integer doctorId, LocalDateTime bucketStart, Integer resourceId) {
        return run("admin-allocation", () -> {
            requireAdmin();
            if (doctorId == null || bucketStart == null || !PackageBuckets.isBucketStart(bucketStart.toLocalTime())) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            LocalDate date = bucketStart.toLocalDate();
            LocalTime bucket = bucketStart.toLocalTime();
            Optional<AllocationRow> current = store.findAllocation(doctorId, date, bucket);
            Set<Integer> involved = new TreeSet<>();
            current.ifPresent(a -> involved.add(a.resourceId()));
            if (resourceId != null) {
                involved.add(resourceId);
            }
            Map<Integer, ResourceRow> locked = store.lockResources(involved, true);
            current = store.lockAllocation(doctorId, date, bucket);
            if (current.isPresent() && !involved.contains(current.get().resourceId())) {
                throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY); // phân bổ đổi giữa lúc đọc và khóa
            }
            if (resourceId != null) {
                ResourceRow target = locked.get(resourceId);
                if (target == null || target.isRoom()) {
                    throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
                }
                if (!Boolean.TRUE.equals(store.doctorActive(doctorId).orElse(null))) {
                    throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
                }
                // DOCTOR-SCHEDULE-LEAVE: không phân bổ vào khung bác sĩ đang nghỉ hoặc tạm ngừng nhận lịch
                if (store.doctorBlockedAt(doctorId, date, bucket)) {   // khóa chia sẻ dòng bác sĩ ở đây
                    throw new AppException(ErrorCode.ADM_DOCTOR_UNAVAILABLE);
                }
                // DOCTOR-SCHEDULE-LEAVE FIX1: không phân bổ vào khung bác sĩ đã có lịch khám thường (chiều ngược lại:
                // DoctorSlotPolicy loại khung đã phân bổ khỏi giờ khám thường)
                if (store.doctorBookedAt(doctorId, date, bucket)) {
                    throw new AppException(ErrorCode.ADM_DOCTOR_BOOKED);
                }
                if (current.isPresent()) {
                    if (Objects.equals(current.get().resourceId(), resourceId)) {
                        return new AllocationView(doctorId, bucketStart, resourceId); // lệnh lặp
                    }
                    throw new AppException(ErrorCode.ADM_ALLOCATION_CONFLICT);
                }
                try {
                    store.insertAllocation(doctorId, date, bucket, resourceId);
                } catch (DuplicateKeyException e) {
                    throw new AppException(ErrorCode.ADM_ALLOCATION_CONFLICT);
                }
                return new AllocationView(doctorId, bucketStart, resourceId);
            }
            if (current.isEmpty()) {
                return new AllocationView(doctorId, bucketStart, null); // gỡ lặp
            }
            Integer from = current.get().resourceId();
            boolean counted = Boolean.TRUE.equals(store.doctorActive(doctorId).orElse(null));
            int after = store.effectiveAllocations(from, date, bucket) - (counted ? 1 : 0);
            if (store.held(from, date, bucket) > after) {
                throw new AppException(ErrorCode.ADM_CAPACITY_BELOW_HELD);
            }
            store.deleteAllocation(current.get().id());
            return new AllocationView(doctorId, bucketStart, null);
        });
    }

    // ------------------------------------------------------------------------------------------------ gói

    public PackageCatalogQuery.PackageDto setSales(Integer packageId, Boolean salesOpen, Integer expectedVersion) {
        return run("admin-package-sales", () -> {
            requireAdmin();
            if (packageId == null || salesOpen == null || expectedVersion == null) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            PackageRow pkg = store.lockPackage(packageId, true).filter(PackageRow::isOnlinePackage)
                    .orElseThrow(() -> new AppException(ErrorCode.ADM_REQUEST_INVALID));
            if (Objects.equals(pkg.salesOpen(), salesOpen)) {
                return catalog.build(packageId).orElseThrow();
            }
            if (pkg.version() != expectedVersion) {
                throw new AppException(ErrorCode.ADM_STALE);
            }
            if (salesOpen) {
                // không bật bán gói (phiên bản hiện hành) thiếu bước Khám bắt buộc hợp lệ
                requireExamStep(store.steps(pkg.currentVersionId()).stream()
                        .filter(s -> "KHAM".equals(s.type()))
                        .map(s -> new ExamStep(s.required(), s.roomResourceId(), s.staffResourceId())).toList());
                if (ConclusionStep.ofSteps(store.steps(pkg.currentVersionId())).filter(PackageStore.StepRow::required).isEmpty()) {
                    throw new AppException(ErrorCode.ADM_CONCLUSION_STEP_INVALID);
                }
            }
            store.setSalesOpen(packageId, salesOpen);
            return catalog.build(packageId).orElseThrow();
        });
    }

    /**
     * Thêm phiên bản (chỉ thêm, không sửa tại chỗ) và đặt làm hiện hành. Kiểm: bước hợp lệ, thứ tự duy nhất, tiên quyết
     * tham chiếu đúng và không chu trình (ADM_400_STEP_GRAPH_INVALID), offset ≥ lúc kết thúc mọi tiên quyết
     * (ADM_400_OFFSET_INVALID), nguồn lực tồn tại đúng loại, bước xét nghiệm có dịch vụ xét nghiệm.
     */
    public PackageCatalogQuery.PackageDto createVersion(Integer packageId, BigDecimal price, List<StepInput> steps) {
        return run("admin-package-version", () -> {
            User actor = requireAdmin();
            if (packageId == null || price == null || price.signum() < 0 || steps == null || steps.isEmpty()) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            PackageRow pkg = store.lockPackage(packageId, true)
                    .orElseThrow(() -> new AppException(ErrorCode.ADM_REQUEST_INVALID));
            if (!"DICH_VU".equals(pkg.type()) || com.dcm.demo.model.HealthPlan.isExamFeeCode(pkg.code())) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            // Dịch vụ CHƯA là gói (chưa có phiên bản) mà còn lịch đặt theo dịch vụ chưa xử lý: tạo phiên bản sẽ làm lịch đó mất đường
            // tiếp nhận/hủy (lịch không lưu phiên bản) → từ chối. Khóa EXCLUSIVE dòng dịch vụ ở trên tuần tự hóa với đặt lịch (cùng khóa dòng).
            if (pkg.currentVersionId() == null && store.pendingServiceAppointments(packageId) > 0) {
                throw new AppException(ErrorCode.ADM_SERVICE_HAS_PENDING_APPOINTMENTS);
            }
            Map<Integer, StepInput> byOrder = validateSteps(steps);
            requireExamStep(byOrder.values().stream().filter(s -> "KHAM".equals(s.type()))
                    .map(s -> new ExamStep(Boolean.TRUE.equals(s.required()), s.roomResourceId(), s.staffResourceId())).toList());
            // D8-PKG-STEP-ACCESS: phiên bản phải xác định được ĐÚNG MỘT bước kết luận
            if (ConclusionStep.of(new java.util.ArrayList<>(byOrder.values()), StepInput::type)
                    .filter(s -> Boolean.TRUE.equals(s.required())).isEmpty()) {
                throw new AppException(ErrorCode.ADM_CONCLUSION_STEP_INVALID);   // không xác định được, hoặc không bắt buộc
            }
            // D8-PKG-REVIEW3: phòng của bước xét nghiệm cùng khoa với phòng của dịch vụ xét nghiệm (hàng đợi và quyền thao tác khớp nhau)
            for (StepInput s : byOrder.values()) {
                if ("XET_NGHIEM".equals(s.type()) && s.labServiceId() != null) {
                    Integer stepDepartment = store.departmentOfRoomResource(s.roomResourceId()).orElse(null);
                    Integer serviceDepartment = store.departmentOfService(s.labServiceId()).orElse(null);
                    if (stepDepartment == null || !stepDepartment.equals(serviceDepartment)) {
                        throw new AppException(ErrorCode.ADM_LAB_ROOM_MISMATCH);
                    }
                }
            }
            int number = store.nextVersionNumber(packageId);
            Integer versionId = store.insertVersion(packageId, number, price, LocalDateTime.now(clock), actor.getId());
            Map<Integer, Integer> idByOrder = new LinkedHashMap<>();
            for (StepInput s : byOrder.values()) {
                Integer stepId = store.insertStep(versionId, new StepRow(null, versionId, s.order(), s.type(), s.name().trim(),
                        Boolean.TRUE.equals(s.required()), s.roomResourceId(), s.staffResourceId(), s.labServiceId(),
                        s.offsetMinutes(), s.durationMinutes()));
                idByOrder.put(s.order(), stepId);
            }
            for (StepInput s : byOrder.values()) {
                for (Integer pre : s.prerequisiteOrders() == null ? List.<Integer>of() : s.prerequisiteOrders()) {
                    store.insertPrerequisite(idByOrder.get(s.order()), idByOrder.get(pre));
                }
            }
            store.setCurrentVersion(packageId, versionId);
            if (pkg.currentVersionId() == null && Boolean.TRUE.equals(pkg.salesOpen())) {
                // phiên bản đầu tiên biến một dịch vụ (có thể đang mở đặt khám theo dịch vụ) thành gói: KHÔNG kế thừa trạng thái bán;
                // gói phải được admin bật bán riêng. Phiên bản sau của gói đang bán giữ nguyên trạng thái bán như cũ.
                store.setSalesOpen(packageId, false);
            }
            return catalog.build(packageId).orElseThrow();
        });
    }

    private record ExamStep(boolean required, Integer roomResourceId, Integer staffResourceId) {
    }

    /**
     * Phiên bản/gói bán được phải có ít nhất một bước KHAM bắt buộc: phòng là nguồn lực PHONG đang hoạt động, nhóm là NHAN_LUC
     * đang hoạt động cùng khoa với phòng và khoa còn bác sĩ hoạt động. Thiếu → 400 ADM_400_EXAM_STEP_REQUIRED (nếu không, phiếu
     * gói không có bác sĩ nhận và không ai hoàn tất được).
     */
    private void requireExamStep(List<ExamStep> exams) {
        if (exams.stream().noneMatch(this::validExamStep)) {
            throw new AppException(ErrorCode.ADM_EXAM_STEP_REQUIRED);
        }
    }

    private boolean validExamStep(ExamStep e) {
        if (!e.required() || e.roomResourceId() == null || e.staffResourceId() == null) {
            return false;
        }
        ResourceRow room = store.findResource(e.roomResourceId()).orElse(null);
        ResourceRow group = store.findResource(e.staffResourceId()).orElse(null);
        if (room == null || !room.isRoom() || !room.active() || group == null || group.isRoom() || !group.active()) {
            return false;
        }
        Integer roomDepartment = store.departmentOfRoomResource(room.id()).orElse(null);
        return roomDepartment != null && roomDepartment.equals(group.departmentId())
                && store.activeDoctorsInDepartment(roomDepartment) > 0;
    }

    private Map<Integer, StepInput> validateSteps(List<StepInput> steps) {
        Map<Integer, StepInput> byOrder = new TreeMap<>();
        for (StepInput s : steps) {
            if (s == null || s.order() == null || s.type() == null || !STEP_TYPES.contains(s.type()) || s.name() == null
                    || s.name().isBlank() || s.roomResourceId() == null || s.offsetMinutes() == null
                    || s.durationMinutes() == null || s.offsetMinutes() < 0 || s.durationMinutes() <= 0
                    || ("XET_NGHIEM".equals(s.type()) != (s.labServiceId() != null)) || byOrder.put(s.order(), s) != null) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            ResourceRow room = store.findResource(s.roomResourceId()).orElse(null);
            if (room == null || !room.isRoom()) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            if (s.staffResourceId() != null) {
                ResourceRow staff = store.findResource(s.staffResourceId()).orElse(null);
                if (staff == null || staff.isRoom()) {
                    throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
                }
            }
            if (s.labServiceId() != null && store.serviceActive(s.labServiceId()).isEmpty()) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
        }
        // tham chiếu tiên quyết và chu trình (DFS ba màu)
        for (StepInput s : byOrder.values()) {
            for (Integer pre : s.prerequisiteOrders() == null ? List.<Integer>of() : s.prerequisiteOrders()) {
                if (pre == null || !byOrder.containsKey(pre) || pre.equals(s.order())) {
                    throw new AppException(ErrorCode.ADM_STEP_GRAPH_INVALID);
                }
            }
        }
        Map<Integer, Integer> color = new HashMap<>();
        for (Integer order : byOrder.keySet()) {
            if (hasCycle(order, byOrder, color)) {
                throw new AppException(ErrorCode.ADM_STEP_GRAPH_INVALID);
            }
        }
        for (StepInput s : byOrder.values()) {
            for (Integer pre : s.prerequisiteOrders() == null ? List.<Integer>of() : s.prerequisiteOrders()) {
                StepInput p = byOrder.get(pre);
                if (s.offsetMinutes() < p.offsetMinutes() + p.durationMinutes()) {
                    throw new AppException(ErrorCode.ADM_OFFSET_INVALID);
                }
            }
        }
        return byOrder;
    }

    private static boolean hasCycle(Integer order, Map<Integer, StepInput> byOrder, Map<Integer, Integer> color) {
        Integer c = color.get(order);
        if (c != null) {
            return c == 1;
        }
        color.put(order, 1);
        for (Integer pre : byOrder.get(order).prerequisiteOrders() == null ? List.<Integer>of()
                : byOrder.get(order).prerequisiteOrders()) {
            if (hasCycle(pre, byOrder, color)) {
                return true;
            }
        }
        color.put(order, 2);
        return false;
    }

    // ------------------------------------------------------------------------------------------------ liệt kê (AD)

    public List<SlotView> listSlots(Integer packageId, LocalDate date) {
        return readAsAdmin(() -> {
            if (packageId == null || date == null) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            return store.slotsOf(packageId, date).stream().map(this::view).toList();
        });
    }

    public List<ResourceView> listResources() {
        return readAsAdmin(() -> store.allResourceIds().stream().map(id -> resourceView(store.findResource(id).orElseThrow())).toList());
    }

    private <T> T readAsAdmin(java.util.function.Supplier<T> work) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        return template.execute(status -> {
            requireAdmin();
            return work.get();
        });
    }

    // ------------------------------------------------------------------------------------------------ điều chỉnh nguồn lực

    /**
     * Điều chỉnh nguồn lực của một bước cho lịch gói đã đặt (mục 6 (a), M6; chỉ ADMIN). Nguồn lực mới cùng loại với nguồn lực
     * đang giữ của bước, đang hoạt động và còn chỗ ở MỌI khung của bước; chuyển dòng giữ chỗ sang nguồn lực mới và lưu bản
     * điều chỉnh (lý do, người duyệt, thời điểm) trong cùng giao dịch. Khóa: nguồn lực cũ ∪ mới (FOR UPDATE, id tăng dần) →
     * bệnh nhân → lịch. Lịch không còn DA_XAC_NHAN hoặc đã có phiếu → ADM_409_ADJUST_STATE.
     */
    public PackageViews.AppointmentDto adjustResource(Integer appointmentId, Integer stepId, Integer newResourceId, String reason) {
        return run("admin-resource-adjustment", () -> {
            User actor = requireAdmin();
            if (appointmentId == null || stepId == null || newResourceId == null || reason == null || reason.isBlank()) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            PackageStore.AppointmentRouting routing = store.appointmentRouting(appointmentId)
                    .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
            if (routing.versionId() == null) {
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            ResourceRow target = store.findResource(newResourceId).orElseThrow(() -> new AppException(ErrorCode.ADM_REQUEST_INVALID));
            Integer oldResourceId = null;
            for (PackageStore.HoldRow h : store.holdsOf(appointmentId)) {
                if (!h.stepId().equals(stepId)) {
                    continue;
                }
                ResourceRow held = store.findResource(h.resourceId()).orElse(null);
                if (held != null && held.type().equals(target.type())) {
                    oldResourceId = held.id();
                }
            }
            if (oldResourceId == null) {
                // Hủy lịch giải phóng giữ chỗ. Xác nhận trạng thái dưới khóa trước khi kết luận yêu cầu sai.
                lockAdjustableAppointment(appointmentId, routing.patientId());
                throw new AppException(ErrorCode.ADM_REQUEST_INVALID);
            }
            final Integer oldId = oldResourceId;
            Map<Integer, ResourceRow> locked = store.lockResources(List.of(oldId, newResourceId), true);
            var appointment = lockAdjustableAppointment(appointmentId, routing.patientId());
            List<PackageStore.HoldRow> current = store.holdsOf(appointmentId).stream()
                    .filter(h -> h.stepId().equals(stepId) && h.resourceId().equals(oldId))
                    .toList();
            if (current.isEmpty()) {
                throw new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY);
            }
            if (oldId.equals(newResourceId)) {
                return views.appointment(appointment);
            }
            ResourceRow lockedTarget = locked.get(newResourceId);
            if (lockedTarget == null || !lockedTarget.active()) {
                throw new AppException(ErrorCode.PACKAGE_RESOURCE_FULL);
            }
            Map<LocalTime, Integer> need = new HashMap<>();
            current.forEach(h -> need.merge(h.bucket(), 1, Integer::sum));
            for (Map.Entry<LocalTime, Integer> e : need.entrySet()) {
                if (store.held(newResourceId, appointment.getDate(), e.getKey()) + e.getValue()
                        > store.capacity(lockedTarget, appointment.getDate(), e.getKey())) {
                    throw new AppException(ErrorCode.PACKAGE_RESOURCE_FULL);
                }
            }
            store.replaceHoldResource(appointmentId, stepId, oldId, newResourceId);
            store.insertAdjustment(appointmentId, stepId, target.type(), oldId, newResourceId, reason.trim(), actor.getId(),
                    LocalDateTime.now(clock));
            return views.appointment(appointment);
        });
    }

    private com.dcm.demo.model.Appointment lockAdjustableAppointment(Integer appointmentId, Integer patientId) {
        patientRepository.lockById(patientId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_CHANGED_CONCURRENTLY));
        var appointment = appointmentRepository.lockById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.APPOINTMENT_NOT_FOUND));
        if (appointment.getStatus() != com.dcm.demo.model.Appointment.AppointmentStatus.DA_XAC_NHAN
                || store.hasRecordForAppointment(appointmentId)) {
            throw new AppException(ErrorCode.ADM_ADJUST_STATE);
        }
        return appointment;
    }

    // ------------------------------------------------------------------------------------------------ chung

    private User requireAdmin() {
        User actor = actorResolver.requireActor();
        if (actor.getRole() != User.Role.ADMIN) {
            throw new AppException(ErrorCode.ADM_FORBIDDEN);
        }
        return actor;
    }

    private <T> T run(String name, java.util.function.Supplier<T> work) {
        return BookingTransactions.run(transactionManager, name, work);
    }
}
