package com.dcm.demo.service.booking;

import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.repository.AppointmentRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.dcm.demo.service.booking.DoctorSlotPolicy.Channel.PATIENT;
import static com.dcm.demo.service.booking.DoctorSlotPolicy.Channel.STAFF;
import static com.dcm.demo.service.booking.ServiceSlotPolicy.Rejection.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Quy tắc lịch tiếp nhận dịch vụ (không DB): lưới 16 khung, khoảng ngày, sức chứa, trùng bệnh nhân, điều kiện dịch vụ. */
class ServiceSlotPolicyTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 20, 9, 10); // thứ Ba
    static final LocalDate TODAY = NOW.toLocalDate();
    static final LocalDate TOMORROW = TODAY.plusDays(1);

    private final AppointmentRepository appointmentRepository = mock(AppointmentRepository.class);
    private final ServiceSlotPolicy policy = policy(5);

    private ServiceSlotPolicy policy(int capacity) {
        return new ServiceSlotPolicy(appointmentRepository, Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE), capacity);
    }

    private static LocalTime t(String value) {
        return LocalTime.parse(value);
    }

    private Optional<ServiceSlotPolicy.Rejection> eval(DoctorSlotPolicy.Channel channel, LocalDate date, String time,
                                                       Map<LocalTime, Long> counts, List<LocalTime> busy) {
        return policy.evaluate(channel, NOW, date, t(time), counts, busy);
    }

    // ---------------------------------------------------------------- lưới

    @Test
    void gridHasSixteenStartsFullyInsideServiceHours() {
        List<LocalTime> all = new ArrayList<>();
        ServiceSlotPolicy.SHIFTS.forEach(s -> all.addAll(s.starts()));

        assertThat(ServiceSlotPolicy.SHIFTS).extracting(ServiceSlotPolicy.ServiceShift::shift).containsExactly("SANG", "CHIEU");
        assertThat(ServiceSlotPolicy.SHIFTS.get(0).starts()).hasSize(9).first().isEqualTo(t("07:00"));
        assertThat(ServiceSlotPolicy.SHIFTS.get(0).starts()).last().isEqualTo(t("11:00"));
        assertThat(ServiceSlotPolicy.SHIFTS.get(1).starts()).hasSize(7).first().isEqualTo(t("13:00"));
        assertThat(ServiceSlotPolicy.SHIFTS.get(1).starts()).last().isEqualTo(t("16:00"));
        assertThat(all).hasSize(16).doesNotHaveDuplicates().doesNotContain(t("11:30"), t("16:30"), t("12:00"), t("12:30"));
        for (LocalTime start : all) {
            assertThat(start.getMinute() % 30).isZero();
        }
    }

    @Test
    void offGridTimesAreRejected() {
        for (String time : List.of("06:30", "11:30", "12:00", "12:30", "16:30", "17:00", "07:15", "23:30", "00:00")) {
            assertThat(eval(STAFF, TOMORROW, time, Map.of(), List.of())).as(time).contains(NOT_ON_SERVICE_GRID);
        }
        assertThat(policy.evaluate(STAFF, NOW, TOMORROW, LocalTime.of(7, 0, 30), Map.of(), List.of())).contains(NOT_ON_SERVICE_GRID);
        assertThat(policy.evaluate(STAFF, NOW, TOMORROW, LocalTime.of(7, 0, 0, 1), Map.of(), List.of())).contains(NOT_ON_SERVICE_GRID);
        for (String time : List.of("07:00", "11:00", "13:00", "16:00", "10:30", "14:30")) {
            assertThat(eval(STAFF, TOMORROW, time, Map.of(), List.of())).as(time).isEmpty();
        }
    }

    // ---------------------------------------------------------------- ngày (cùng quy tắc nhánh bác sĩ)

    @Test
    void patientWindowIsTomorrowToTodayPlusEight() {
        assertThat(eval(PATIENT, TODAY, "13:00", Map.of(), List.of())).contains(DATE_OUT_OF_RANGE);
        assertThat(eval(PATIENT, TOMORROW, "07:00", Map.of(), List.of())).isEmpty();
        assertThat(eval(PATIENT, TODAY.plusDays(8), "16:00", Map.of(), List.of())).isEmpty();
        assertThat(eval(PATIENT, TODAY.plusDays(9), "07:00", Map.of(), List.of())).contains(DATE_OUT_OF_RANGE);
        assertThat(eval(PATIENT, TODAY.minusDays(1), "07:00", Map.of(), List.of())).contains(DATE_OUT_OF_RANGE);
    }

    @Test
    void staffMayBookTodayOnlyInTheFuture() {
        assertThat(eval(STAFF, TODAY, "09:00", Map.of(), List.of())).contains(TIME_PASSED);
        assertThat(eval(STAFF, TODAY, "09:30", Map.of(), List.of())).isEmpty();
        assertThat(eval(STAFF, TODAY.minusDays(1), "16:00", Map.of(), List.of())).contains(DATE_OUT_OF_RANGE);
        assertThat(eval(STAFF, TODAY.plusDays(9), "07:00", Map.of(), List.of())).contains(DATE_OUT_OF_RANGE);
    }

    @Test
    void windowMatchesTheDoctorBranchRuleForEveryDateAndGridTime() {
        for (int add = -2; add <= 10; add++) {
            for (ServiceSlotPolicy.ServiceShift shift : ServiceSlotPolicy.SHIFTS) {
                for (LocalTime time : shift.starts()) {
                    for (DoctorSlotPolicy.Channel channel : DoctorSlotPolicy.Channel.values()) {
                        LocalDate date = TODAY.plusDays(add);
                        Optional<DoctorSlotPolicy.Rejection> doctor = DoctorSlotPolicy.windowRejection(channel, NOW, date, time);
                        Optional<ServiceSlotPolicy.Rejection> service = policy.evaluate(channel, NOW, date, time, Map.of(), List.of());
                        assertThat(service.map(Enum::name)).isEqualTo(doctor.map(Enum::name));
                    }
                }
            }
        }
    }

    @Test
    void clinicDayFollowsAsiaHoChiMinhNotUtc() {
        // 2026-10-20T17:30Z = 2026-10-21 00:30 giờ Việt Nam: "hôm nay" là 21/10
        ServiceSlotPolicy lateUtc = new ServiceSlotPolicy(appointmentRepository,
                Clock.fixed(Instant.parse("2026-10-20T17:30:00Z"), ZONE), 5);
        LocalDateTime now = lateUtc.now();

        assertThat(now).isEqualTo(LocalDateTime.of(2026, 10, 21, 0, 30));
        assertThat(lateUtc.evaluate(PATIENT, now, LocalDate.of(2026, 10, 21), t("07:00"), Map.of(), List.of()))
                .contains(DATE_OUT_OF_RANGE);
        assertThat(lateUtc.evaluate(PATIENT, now, LocalDate.of(2026, 10, 22), t("07:00"), Map.of(), List.of())).isEmpty();
        assertThat(lateUtc.evaluate(STAFF, now, LocalDate.of(2026, 10, 21), t("07:00"), Map.of(), List.of())).isEmpty();
    }

    // ---------------------------------------------------------------- sức chứa và trùng bệnh nhân

    @Test
    void capacityCountsRecordsPerServiceDateAndStart() {
        assertThat(eval(PATIENT, TOMORROW, "08:00", Map.of(t("08:00"), 4L), List.of())).isEmpty();
        assertThat(eval(PATIENT, TOMORROW, "08:00", Map.of(t("08:00"), 5L), List.of())).contains(SERVICE_FULL);
        assertThat(eval(PATIENT, TOMORROW, "08:00", Map.of(t("08:00"), 9L), List.of())).contains(SERVICE_FULL);
        assertThat(eval(PATIENT, TOMORROW, "08:30", Map.of(t("08:00"), 5L), List.of())).isEmpty();
    }

    @Test
    void capacityIsConfigurableAndValidated() {
        assertThat(policy(1).evaluate(PATIENT, NOW, TOMORROW, t("08:00"), Map.of(t("08:00"), 1L), List.of()))
                .contains(SERVICE_FULL);
        assertThat(policy(1).capacity()).isEqualTo(1);
        assertThat(policy(ServiceSlotPolicy.MAX_CAPACITY).capacity()).isEqualTo(ServiceSlotPolicy.MAX_CAPACITY);
        for (int bad : List.of(0, -1, ServiceSlotPolicy.MAX_CAPACITY + 1, Integer.MIN_VALUE)) {
            assertThatThrownBy(() -> policy(bad)).as(String.valueOf(bad)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void capacityDefaultsToFiveThroughThePropertyPlaceholder() throws NoSuchMethodException {
        var constructor = ServiceSlotPolicy.class.getConstructor(AppointmentRepository.class, Clock.class, int.class);
        Value value = constructor.getParameters()[2].getAnnotation(Value.class);

        assertThat(value.value()).isEqualTo("${pk.booking.service.capacity:5}");
        assertThat(ServiceSlotPolicy.DEFAULT_CAPACITY).isEqualTo(5);
    }

    @Test
    void patientOverlapUsesThirtyMinuteIntervalsAndAllowsAdjacentSlots() {
        assertThat(eval(PATIENT, TOMORROW, "08:00", Map.of(), List.of(t("08:00")))).contains(PATIENT_BUSY);
        assertThat(eval(PATIENT, TOMORROW, "08:00", Map.of(), List.of(t("08:15")))).contains(PATIENT_BUSY);
        assertThat(eval(PATIENT, TOMORROW, "08:00", Map.of(), List.of(t("07:45")))).contains(PATIENT_BUSY);
        assertThat(eval(PATIENT, TOMORROW, "07:30", Map.of(), List.of(t("08:00")))).isEmpty();
        assertThat(eval(PATIENT, TOMORROW, "08:30", Map.of(), List.of(t("08:00")))).isEmpty();
        // sức chứa được kiểm tra trước trùng bệnh nhân (thứ tự lỗi ổn định)
        assertThat(eval(PATIENT, TOMORROW, "08:00", Map.of(t("08:00"), 5L), List.of(t("08:00")))).contains(SERVICE_FULL);
    }

    @Test
    void availableStartsFilterTheGridWithEvaluateOnly() {
        ServiceSlotPolicy.ServiceShift morning = ServiceSlotPolicy.SHIFTS.get(0);
        List<LocalTime> staffToday = policy.availableStarts(morning, STAFF, NOW, TODAY, Map.of(t("10:00"), 5L));

        assertThat(staffToday).containsExactly(t("09:30"), t("10:30"), t("11:00"));
        assertThat(policy.availableStarts(morning, PATIENT, NOW, TODAY, Map.of())).isEmpty();
        assertThat(policy.availableStarts(morning, PATIENT, NOW, TOMORROW, Map.of())).hasSize(9);
    }

    // ---------------------------------------------------------------- dữ liệu chiếm chỗ

    @Test
    @SuppressWarnings("unchecked")
    void loadersUseOccupyingStatusesAndTreatNullAsOccupying() {
        when(appointmentRepository.countOccupyingByServiceAndDate(eq(1), eq(TOMORROW), any())).thenReturn(List.of(
                new Object[]{t("08:00"), 3L}, new Object[]{t("09:00"), 5L}));
        Appointment nullStatus = new Appointment();
        nullStatus.setTime(t("10:00"));
        nullStatus.setStatus(null); // entity mặc định DA_XAC_NHAN: phải gán NULL thật
        assertThat(nullStatus.getStatus()).isNull();
        Appointment cancelled = new Appointment();
        cancelled.setTime(t("11:00"));
        cancelled.setStatus(Appointment.AppointmentStatus.HUY);
        Appointment done = new Appointment();
        done.setTime(t("13:00"));
        done.setStatus(Appointment.AppointmentStatus.KHONG_DEN);
        when(appointmentRepository.findOccupyingByPatientAndDate(eq(3), eq(TOMORROW), any()))
                .thenReturn(List.of(nullStatus, cancelled, done));

        assertThat(policy.loadServiceCounts(1, TOMORROW)).containsOnly(Map.entry(t("08:00"), 3L), Map.entry(t("09:00"), 5L));
        assertThat(policy.loadPatientBusy(3, TOMORROW)).containsExactly(t("10:00"), t("13:00"));

        ArgumentCaptor<Collection<Appointment.AppointmentStatus>> statuses = ArgumentCaptor.forClass(Collection.class);
        verify(appointmentRepository).countOccupyingByServiceAndDate(eq(1), eq(TOMORROW), statuses.capture());
        assertThat(statuses.getValue()).containsExactlyInAnyOrder(Appointment.AppointmentStatus.DA_XAC_NHAN,
                Appointment.AppointmentStatus.HOAN_THANH, Appointment.AppointmentStatus.KHONG_DEN);
    }

    /**
     * Kiểm tra tĩnh nội dung JPQL (không chạy SQL): mọi truy vấn chiếm chỗ nhận NULL là chiếm chỗ và nhận tập trạng
     * thái/sức chứa từ tham số. Hành vi SQL thật trên MySQL chưa được kiểm chứng ở lượt này.
     */
    @Test
    void occupancyQueriesTreatNullStatusAsOccupyingAndTakeCapacityAsParameter() {
        for (String name : List.of("findOccupyingByDoctorAndDate", "findOccupyingByPatientAndDate",
                "countOccupyingByServiceAndDate", "findInvalidHealthPlan")) {
            Method method = Arrays.stream(AppointmentRepository.class.getMethods())
                    .filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
            String jpql = method.getAnnotation(Query.class).value().replaceAll("\\s+", " ");
            assertThat(jpql).as(name).contains("a.status IN :statuses OR a.status IS NULL");
        }
        Method invalid = Arrays.stream(AppointmentRepository.class.getMethods())
                .filter(m -> m.getName().equals("findInvalidHealthPlan")).findFirst().orElseThrow();
        String jpql = invalid.getAnnotation(Query.class).value().replaceAll("\\s+", " ");
        assertThat(jpql).contains("HAVING COUNT(a.id) >= :capacity").doesNotContain(">= 5");
    }

    // ---------------------------------------------------------------- điều kiện dịch vụ

    private static HealthPlan plan(Integer id, String code, HealthPlan.ServiceType type, String price, Boolean status) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setCode(code);
        plan.setName("Dich vu " + id);
        plan.setType(type);
        plan.setPrice(price == null ? null : new BigDecimal(price));
        plan.setStatus(status);
        return plan;
    }

    private static HealthPlan withComponents(HealthPlan pkg, HealthPlan... components) {
        for (HealthPlan component : components) {
            pkg.getHealthPlanDetails().add(new healthPlanDetail(null, pkg, component));
        }
        return pkg;
    }

    @Test
    void serviceRulesInStableOrder() {
        HealthPlan kb001 = plan(7, "KB001", HealthPlan.ServiceType.KHAC, "0", false);
        HealthPlan pkg = plan(1, "PKLT-DV-01", HealthPlan.ServiceType.DICH_VU, "150000", true);
        HealthPlan lab = plan(2, "XN-2", HealthPlan.ServiceType.XET_NGHIEM, "50000", true);

        assertThat(ServiceSlotPolicy.serviceRejection(pkg)).isEmpty(); // gói không phòng, không thành phần vẫn đặt được
        assertThat(ServiceSlotPolicy.serviceRejection(lab)).isEmpty();
        assertThat(ServiceSlotPolicy.serviceRejection(plan(9, "Z", HealthPlan.ServiceType.DICH_VU, "0", true))).isEmpty();
        assertThat(ServiceSlotPolicy.serviceRejection(null)).contains(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        assertThat(ServiceSlotPolicy.serviceRejection(kb001)).contains(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertThat(ServiceSlotPolicy.serviceRejection(plan(8, "kb001", HealthPlan.ServiceType.KHAC, "0", false)))
                .contains(ErrorCode.EXAM_FEE_PLAN_RESERVED);
        assertThat(ServiceSlotPolicy.serviceRejection(withComponents(plan(3, "P3", HealthPlan.ServiceType.DICH_VU, "1", true), kb001)))
                .contains(ErrorCode.HEALTH_PLAN_PACKAGE_INVALID);
        for (Boolean status : Arrays.asList(false, null)) {
            assertThat(ServiceSlotPolicy.serviceRejection(plan(4, "P4", HealthPlan.ServiceType.DICH_VU, "1", status)))
                    .as("status " + status).contains(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
        for (HealthPlan.ServiceType type : Arrays.asList(HealthPlan.ServiceType.KHAC, HealthPlan.ServiceType.CHUYEN_KHOA,
                HealthPlan.ServiceType.CHUAN_DOAN_HINH_ANH, null)) {
            assertThat(ServiceSlotPolicy.serviceRejection(plan(5, "P5", type, "1", true)))
                    .as("type " + type).contains(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        }
    }

    @Test
    void packageWithAnInactiveOrUnknownComponentIsRejectedAsAWhole() {
        HealthPlan activeLab = plan(2, "XN-2", HealthPlan.ServiceType.XET_NGHIEM, "50000", true);
        HealthPlan inactiveLab = plan(3, "XN-3", HealthPlan.ServiceType.XET_NGHIEM, "50000", false);
        HealthPlan nullLab = plan(4, "XN-4", HealthPlan.ServiceType.XET_NGHIEM, "50000", null);
        HealthPlan pkgDetailWithoutComponent = plan(13, "P13", HealthPlan.ServiceType.DICH_VU, "1", true);
        pkgDetailWithoutComponent.getHealthPlanDetails().add(new healthPlanDetail(null, pkgDetailWithoutComponent, null));

        assertThat(ServiceSlotPolicy.serviceRejection(withComponents(plan(10, "P10", HealthPlan.ServiceType.DICH_VU, "1", true), activeLab)))
                .isEmpty();
        assertThat(ServiceSlotPolicy.serviceRejection(withComponents(plan(11, "P11", HealthPlan.ServiceType.DICH_VU, "1", true), activeLab, inactiveLab)))
                .contains(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        assertThat(ServiceSlotPolicy.serviceRejection(withComponents(plan(12, "P12", HealthPlan.ServiceType.DICH_VU, "1", true), nullLab)))
                .contains(ErrorCode.APPOINTMENT_SERVICE_INVALID);
        assertThat(ServiceSlotPolicy.serviceRejection(pkgDetailWithoutComponent)).contains(ErrorCode.APPOINTMENT_SERVICE_INVALID);
    }

    @Test
    void priceZeroIsValidNegativeOrNullIsAConfigurationError() {
        assertThat(ServiceSlotPolicy.serviceRejection(plan(1, "A", HealthPlan.ServiceType.DICH_VU, "0", true))).isEmpty();
        assertThat(ServiceSlotPolicy.serviceRejection(plan(1, "A", HealthPlan.ServiceType.DICH_VU, "-1", true)))
                .contains(ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        assertThat(ServiceSlotPolicy.serviceRejection(plan(1, "A", HealthPlan.ServiceType.XET_NGHIEM, null, true)))
                .contains(ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID);
        assertThat(ErrorCode.APPOINTMENT_SERVICE_PRICE_INVALID.getHttpStatus().value()).isEqualTo(500);
    }
}
