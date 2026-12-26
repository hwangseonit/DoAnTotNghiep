package com.dcm.demo.local;

import com.dcm.demo.local.LocalClinicCatalogSeeder.Account;
import com.dcm.demo.local.LocalClinicCatalogSeeder.Outcome;
import com.dcm.demo.local.LocalClinicCatalogSeeder.Result;
import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import com.dcm.demo.local.LocalSeedRunner.SeedConflictException;
import com.dcm.demo.local.LocalSeedRunnerTest.CountingEncoder;
import com.dcm.demo.local.LocalSeedRunnerTest.FakeStore;
import com.dcm.demo.local.LocalSeedRunnerTest.FakeTxManager;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.HealthPlanParam;
import com.dcm.demo.model.Param;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Relationship;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.model.User;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MW-CLINIC-CATALOG-1 (gói 39 dòng, đối chiếu omaica.sql): {@link LocalClinicCatalogSeeder} chạy thật với store/transaction giả (không DB, không Spring context).
 * Kiểm: nội dung gói (39 dòng), tên hiển thị tự nhiên, quy tắc phòng/lịch/phí, idempotent, fail-closed khi dữ liệu lệch,
 * rollback, không đụng bản ghi PKLT có sẵn, điều kiện tiên quyết. KHÔNG chứng minh JpaSeedStore/MySQL/CryptoConverter.
 */
class LocalClinicCatalogSeederTest {

    private final List<String> events = new ArrayList<>();

    private static String hex(int seed) {
        byte[] bytes = new byte[32];
        java.util.Arrays.fill(bytes, (byte) seed);
        return HexFormat.of().formatHex(bytes);
    }

    private final class Fixture {
        final Map<String, Object> properties = LocalBeanReplacementTest.goodProperties();
        final FakeStore store = new FakeStore();
        final FakeTxManager tx = new FakeTxManager(store, events);
        final CountingEncoder encoder = new CountingEncoder();
        String[] profiles = {LocalConfigGuard.PROFILE};

        Fixture() {
            properties.put("spring.jpa.hibernate.ddl-auto", "validate");
            properties.put(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "false");
            properties.put(LocalClinicCatalogSeeder.FLAG, "true");
            int i = 1;
            for (Account account : Account.values()) {
                properties.put(account.passwordVariable, hex(i++));
            }
        }

        LocalClinicCatalogSeeder seeder() {
            StandardEnvironment environment = new StandardEnvironment();
            environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            environment.getPropertySources().addFirst(new MapPropertySource("clinicTestProperties", properties));
            environment.setActiveProfiles(profiles);
            TransactionTemplate transactions = new TransactionTemplate(tx);
            transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return new LocalClinicCatalogSeeder(environment, transactions, store, encoder);
        }

        Result run() {
            return seeder().execute();
        }
    }

    private static <T> T one(FakeStore store, Class<T> type, java.util.function.Predicate<T> filter) {
        return store.rows(type).stream().filter(filter).findFirst().orElseThrow();
    }

    // ---------------------------------------------------------------- nội dung

    @Test
    void createsTheMinimalCatalogWithTheExactRowCounts() {
        Fixture f = new Fixture();
        Result result = f.run();

        assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
        FakeStore s = f.store;
        assertThat(s.rows(Department.class)).hasSize(2);
        assertThat(s.rows(Room.class)).hasSize(2);
        assertThat(s.rows(Degree.class)).hasSize(2);
        assertThat(s.rows(User.class)).hasSize(5);
        assertThat(s.rows(Doctor.class)).hasSize(3);
        assertThat(s.rows(Schedule.class)).hasSize(12);
        assertThat(s.rows(HealthPlan.class)).hasSize(1);
        assertThat(s.rows(Param.class)).hasSize(5);
        assertThat(s.rows(HealthPlanParam.class)).hasSize(5);
        assertThat(s.rows(Patient.class)).hasSize(1);
        assertThat(s.rows(Relationship.class)).hasSize(1);
        assertThat(s.persists).as("39 dòng, không hơn").isEqualTo(39);
        assertThat(result.ids()).hasSize(2 + 2 + 2 + 5 + 3 + 12 + 1 + 5 + 1 + 1);
        assertThat(f.tx.commits).isEqualTo(1);
        assertThat(f.tx.rollbacks).isZero();
    }
    @Test
    void displayNamesAreNaturalVietnameseWithoutTestMarkers() {
        Fixture f = new Fixture();
        f.run();
        List<String> shown = new ArrayList<>();
        f.store.rows(Department.class).forEach(d -> shown.addAll(List.of(d.getName(), d.getDescription())));
        f.store.rows(Room.class).forEach(r -> shown.addAll(List.of(r.getRoomName(), r.getRoomNumber())));
        f.store.rows(Degree.class).forEach(d -> shown.addAll(List.of(d.getDegreeName(), d.getCode())));
        f.store.rows(User.class).forEach(u -> shown.addAll(List.of(u.getName(), u.getEmail())));
        f.store.rows(Doctor.class).forEach(d -> shown.addAll(List.of(d.getFullName(), d.getPosition())));
        f.store.rows(HealthPlan.class).forEach(p -> shown.addAll(List.of(p.getName(), p.getDescription(), p.getCode())));
        f.store.rows(Param.class).forEach(p -> shown.addAll(List.of(p.getName(), p.getMethod())));
        f.store.rows(Patient.class).forEach(p -> shown.addAll(List.of(p.getFullName(), p.getAddress(), p.getCode())));
        assertThat(shown).isNotEmpty().allSatisfy(text -> assertThat(text.toLowerCase())
                .doesNotContain("pklt", "dữ liệu thử", "du lieu thu", "mô phỏng", "mo phong", "gói mẫu", "mẫu", "local test"));
        // họ tên có dấu tiếng Việt đầy đủ
        assertThat(f.store.rows(Doctor.class)).extracting(Doctor::getFullName)
                .containsExactlyInAnyOrder("Trần Minh Quân", "Lê Thị Thu Hà", "Bùi Thanh Tùng");
        assertThat(f.store.rows(Patient.class)).extracting(Patient::getFullName).containsExactly("Nguyễn Văn Hải");
        assertThat(one(f.store, User.class, u -> u.getRole() == User.Role.LE_TAN).getName()).isEqualTo("Nguyễn Thị Kim Oanh");
        // tài khoản dùng tên miền dành riêng .example (không gửi được thư thật)
        assertThat(f.store.rows(User.class)).extracting(User::getEmail).allMatch(e -> e.endsWith("@phongkham.example"));
    }

    @Test
    void afternoonScheduleMatchesTheRulesOfTheDoctorSlotPolicy() {
        Fixture f = new Fixture();
        f.run();
        Department internal = one(f.store, Department.class, d -> "Khoa Nội tổng quát".equals(d.getName()));
        List<Schedule> schedules = f.store.rows(Schedule.class);
        assertThat(schedules).hasSize(12).allSatisfy(s -> {
            assertThat(s.getShift()).isEqualTo(Schedule.Shift.CHIEU);
            assertThat(s.getStartTime()).isEqualTo(LocalTime.of(12, 0));
            assertThat(s.getEndTime()).isEqualTo(LocalTime.of(17, 0));
            assertThat(s.getDepartmentId()).isEqualTo(internal.getId());
        });
        Map<String, Set<DayOfWeek>> days = schedules.stream().collect(Collectors.groupingBy(
                s -> s.getDoctor().getFullName(), Collectors.mapping(Schedule::getDay, Collectors.toSet())));
        assertThat(days.keySet()).containsExactlyInAnyOrder("Trần Minh Quân", "Lê Thị Thu Hà");   // Tùng (xét nghiệm) không có lịch
        assertThat(days.get("Trần Minh Quân")).containsExactlyInAnyOrder(DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY);
        assertThat(days.get("Lê Thị Thu Hà")).containsExactlyInAnyOrder(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
        // mỗi ngày trong tuần có ít nhất một bác sĩ khám: thứ Hai (Quân) … Chủ nhật (Hà)
        assertThat(schedules.stream().map(Schedule::getDay).collect(Collectors.toSet())).hasSize(7);
        // 12:00–17:00 → 10 suất 30 phút: 12:00 … 16:30 (không có 17:00)
        long slots = java.time.Duration.between(LocalTime.of(12, 0), LocalTime.of(17, 0)).toMinutes() / 30;
        assertThat(slots).isEqualTo(10);
    }
    @Test
    void labRoom204AFitsBothTheDepartmentRoomLookupAndTheServiceRoomAssignment() {
        Fixture f = new Fixture();
        f.run();
        // 1. tìm phòng theo khoa (getRoomFromDepartment): mỗi khoa đúng một phòng chứa chữ "A" hoa
        for (Department d : f.store.rows(Department.class)) {
            List<Room> inDepartment = f.store.rows(Room.class).stream().filter(r -> r.getDepartment() == d).toList();
            assertThat(inDepartment).as(d.getName()).hasSize(1);
            assertThat(inDepartment.stream().filter(r -> r.getRoomNumber().contains("A")).count()).as(d.getName()).isEqualTo(1);
        }
        Room labRoom = one(f.store, Room.class, r -> "204A".equals(r.getRoomNumber()));
        assertThat(labRoom.getRoomName()).isEqualTo("Phòng Xét nghiệm");
        assertThat(labRoom.getDepartment().getName()).isEqualTo("Khoa Xét nghiệm");
        assertThat(f.store.rows(Room.class)).extracting(Room::getRoomNumber).containsExactlyInAnyOrder("101A", "204A");
        // 2. gán phòng cho dịch vụ: id_phong của dich_vu_kham là UNIQUE → mỗi phòng tối đa một dịch vụ
        List<HealthPlan> services = f.store.rows(HealthPlan.class);
        assertThat(services).hasSize(1);
        HealthPlan lab = services.get(0);
        assertThat(lab.getRoom()).isSameAs(labRoom);
        assertThat(services.stream().map(HealthPlan::getRoom).distinct().count()).isEqualTo(services.size());
        assertThat(lab.getCode()).isEqualTo("XN_MAU_TQ");
        assertThat(lab.getName()).isEqualTo("Xét nghiệm máu tổng quát (CBC)");
        assertThat(lab.getType()).isEqualTo(HealthPlan.ServiceType.XET_NGHIEM);
        assertThat(lab.getPrice()).isEqualByComparingTo("150000");
        assertThat(lab.getStatus()).isTrue();
        // 3. định tuyến thực hiện: dịch vụ → phòng → khoa Xét nghiệm = khoa của bác sĩ thực hiện; bác sĩ khám ở khoa Nội
        Doctor performer = one(f.store, Doctor.class, d -> "Bùi Thanh Tùng".equals(d.getFullName()));
        assertThat(performer.getDepartment()).isSameAs(lab.getRoom().getDepartment());
        Doctor examiner = one(f.store, Doctor.class, d -> "Trần Minh Quân".equals(d.getFullName()));
        assertThat(examiner.getDepartment().getName()).isEqualTo("Khoa Nội tổng quát");
        assertThat(examiner.getDepartment()).isNotSameAs(performer.getDepartment());
        // 4. bằng cấp và phí khám
        assertThat(f.store.rows(Degree.class)).extracting(Degree::getCode).containsExactlyInAnyOrder("BSCKII", "ThS");
        assertThat(examiner.getDegree().getCode()).isEqualTo("BSCKII");
        assertThat(examiner.getDegree().getExaminationFee()).isEqualByComparingTo("300000");
        Doctor ha = one(f.store, Doctor.class, d -> "Lê Thị Thu Hà".equals(d.getFullName()));
        assertThat(ha.getDegree().getCode()).isEqualTo("ThS");
        assertThat(ha.getDegree().getExaminationFee()).isEqualByComparingTo("240000");
        // 5. mô tả khoa theo danh mục đã đối chiếu
        assertThat(examiner.getDepartment().getDescription()).startsWith("Khám và điều trị các bệnh lý nội khoa như tiểu đường");
        assertThat(performer.getDepartment().getDescription()).startsWith("Thực hiện các xét nghiệm máu, sinh hóa");
    }
    @Test
    void labHasExactlyTheFiveReconciledParamsWithUnitsRangesAndMethods() {
        Fixture f = new Fixture();
        f.run();
        HealthPlan lab = f.store.rows(HealthPlan.class).get(0);
        assertThat(lab.getHealthPlanParams()).hasSize(5);
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("Hồng cầu (RBC)", List.of("T/L", "3.6-5.4", "Đếm tế bào tự động"));
        expected.put("Bạch cầu (WBC)", List.of("G/L", "4.0-10.0", "Đếm tế bào tự động"));
        expected.put("Tiểu cầu (PLT)", List.of("G/L", "150-400", "Đếm tế bào tự động"));
        expected.put("Huyết sắc tố (Hb)", List.of("g/L", "120-170", "Quang phổ hấp thụ"));
        expected.put("Hematocrit (Hct)", List.of("%", "36-50", "Tính toán tự động"));
        assertThat(f.store.rows(Param.class)).extracting(Param::getName).containsExactlyInAnyOrderElementsOf(expected.keySet());
        for (Param p : f.store.rows(Param.class)) {
            assertThat(List.of(p.getUnit(), p.getRange(), p.getMethod())).as(p.getName()).isEqualTo(expected.get(p.getName()));
            assertThat(p.getRange()).matches("^[0-9]+(\\.[0-9]+)?-[0-9]+(\\.[0-9]+)?$");
            String[] bounds = p.getRange().split("-");
            assertThat(new BigDecimal(bounds[0])).isLessThan(new BigDecimal(bounds[1]));
        }
        // mô tả dịch vụ chỉ nêu đúng 5 chỉ số này
        assertThat(lab.getDescription()).contains("RBC", "WBC", "PLT", "Hb", "Hct").doesNotContain("MCV", "MCH", "MCHC");
    }
    @Test
    void accountsHaveRolesHashedPasswordsAndAVerifiedSelfLinkForThePatient() {
        Fixture f = new Fixture();
        f.run();
        assertThat(f.store.rows(User.class)).extracting(User::getRole).containsExactlyInAnyOrder(
                User.Role.LE_TAN, User.Role.BAC_SI, User.Role.BAC_SI, User.Role.BAC_SI, User.Role.BENH_NHAN);
        assertThat(f.store.rows(User.class)).allSatisfy(u -> {
            assertThat(u.getStatus()).isTrue();
            assertThat(u.getPassword()).doesNotMatch("^[0-9a-f]{64}$");           // đã băm, không phải plaintext
        });
        for (Account account : Account.values()) {
            User u = one(f.store, User.class, x -> account.email.equals(x.getEmail()));
            assertThat(f.encoder.delegate.matches(hex(account.ordinal() + 1), u.getPassword())).isTrue();
        }
        Relationship link = f.store.rows(Relationship.class).get(0);
        assertThat(link.getRelational()).isEqualTo("BAN_THAN");
        assertThat(link.getVerified()).isTrue();
        assertThat(link.getUser().getEmail()).isEqualTo(Account.BENH_NHAN_HAI.email);
        assertThat(link.getPatient().getFullName()).isEqualTo("Nguyễn Văn Hải");
        assertThat(f.store.rows(Patient.class).get(0).getCccd()).as("không tạo CCCD giả").isNull();
        // chỉ tài khoản bệnh nhân mang số điện thoại bệnh nhân
        assertThat(f.store.rows(User.class).stream().filter(u -> u.getPhone() != null)).hasSize(1);
    }

    // ---------------------------------------------------------------- idempotent / fail-closed

    @Test
    void secondRunIsSkippedWithTheSameIdsAndWritesNothing() {
        Fixture f = new Fixture();
        Result first = f.run();
        int persists = f.store.persists;
        Result second = f.run();
        assertThat(second.outcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(second.ids()).isEqualTo(first.ids());
        assertThat(f.store.persists).isEqualTo(persists);
        assertThat(f.tx.commits).isEqualTo(2);
    }

    @TestFactory
    List<DynamicTest> alteredOrPartialDataIsAConflictAndNothingIsWritten() {
        Map<String, Consumer<FakeStore>> damage = new LinkedHashMap<>();
        damage.put("đổi phí bằng cấp", s -> s.rows(Degree.class).get(0).setExaminationFee(new BigDecimal("1")));
        damage.put("đổi tên phòng", s -> s.rows(Room.class).get(0).setRoomName("Phòng khác"));
        damage.put("đổi tên phòng xét nghiệm", s -> s.rows(Room.class).get(1).setRoomName("Phòng khám khoa xét nghiệm"));
        damage.put("dịch vụ CBC chuyển sang phòng 101A", s -> s.rows(HealthPlan.class).get(0).setRoom(s.rows(Room.class).get(0)));
        damage.put("đổi phương pháp chỉ số", s -> s.rows(Param.class).get(0).setMethod("Khác"));
        damage.put("lịch của BS Hà lệch ngày", s -> s.rows(Schedule.class).stream().filter(x -> x.getDay() == DayOfWeek.SUNDAY).findFirst().orElseThrow().setDay(DayOfWeek.MONDAY));
        damage.put("đổi mã bằng cấp", s -> s.rows(Degree.class).get(0).setCode("BS-CKII"));
        damage.put("đổi giá xét nghiệm", s -> s.rows(HealthPlan.class).get(0).setPrice(new BigDecimal("1")));
        damage.put("tắt dịch vụ", s -> s.rows(HealthPlan.class).get(0).setStatus(false));
        damage.put("đổi khoảng chỉ số", s -> s.rows(Param.class).get(0).setRange("1-2"));
        damage.put("bỏ liên kết đã xác thực", s -> s.rows(Relationship.class).get(0).setVerified(false));
        damage.put("đổi giờ lịch", s -> s.rows(Schedule.class).get(0).setStartTime(LocalTime.of(14, 0)));
        damage.put("thiếu một lịch", s -> s.committed.remove(s.rows(Schedule.class).get(0)));
        damage.put("thiếu một bác sĩ", s -> s.committed.remove(s.rows(Doctor.class).get(0)));
        damage.put("bác sĩ ngừng hoạt động", s -> s.rows(Doctor.class).get(0).setStatus(false));
        damage.put("tài khoản ngừng hoạt động", s -> s.rows(User.class).get(0).setStatus(false));
        damage.put("đổi địa chỉ bệnh nhân", s -> s.rows(Patient.class).get(0).setAddress("Địa chỉ khác"));
        damage.put("thêm bác sĩ xét nghiệm có lịch", s -> {
            Schedule extra = new Schedule();
            Doctor performer = s.rows(Doctor.class).stream().filter(d -> "Bùi Thanh Tùng".equals(d.getFullName())).findFirst().orElseThrow();
            extra.setDoctor(performer);
            s.preload(extra);
        });
        List<DynamicTest> tests = new ArrayList<>();
        damage.forEach((name, change) -> tests.add(DynamicTest.dynamicTest(name, () -> {
            Fixture f = new Fixture();
            f.run();
            change.accept(f.store);
            int persists = f.store.persists;
            assertThatThrownBy(f::run).isInstanceOf(SeedConflictException.class);
            assertThat(f.store.persists).as("không ghi thêm").isEqualTo(persists);
            assertThat(f.tx.rollbacks).isEqualTo(1);
        })));
        return tests;
    }

    @Test
    void aSingleExistingKeyOfThePackageMakesItAConflictInsteadOfAPartialInsert() {
        for (Consumer<FakeStore> preload : List.<Consumer<FakeStore>>of(
                s -> { Department d = new Department(); d.setName("Khoa Xét nghiệm"); s.preload(d); },
                s -> { Room r = new Room(); r.setRoomNumber("204A"); s.preload(r); },
                s -> { HealthPlan h = new HealthPlan(); h.setCode("XN_MAU_TQ"); s.preload(h); },
                s -> { Patient p = new Patient(); p.setCode("BN-0001"); s.preload(p); },
                s -> { User u = new User(); u.setEmail(Account.LE_TAN_OANH.email); s.preload(u); })) {
            Fixture f = new Fixture();
            preload.accept(f.store);
            int persistsBefore = f.store.persists;
            assertThatThrownBy(f::run).isInstanceOf(SeedConflictException.class);
            assertThat(f.store.persists).isEqualTo(persistsBefore);
            assertThat(f.tx.commits).isZero();
            assertThat(f.tx.rollbacks).isEqualTo(1);
        }
    }

    @Test
    void aFailureInTheMiddleRollsEverythingBackWithoutLeakingPasswords() {
        Fixture f = new Fixture();
        f.store.failOnPersist = Schedule.class;
        assertThatThrownBy(f::run).isInstanceOf(LocalIsolationException.class)
                .hasMessageNotContaining(hex(1)).hasMessageNotContaining("quan.tran");
        assertThat(f.store.rows(Object.class)).isEmpty();
        assertThat(f.tx.commits).isZero();
        assertThat(f.tx.rollbacks).isEqualTo(1);
    }

    @Test
    void existingAcceptanceRowsAreLeftUntouchedAndNotRenamed() {
        Fixture f = new Fixture();
        Department seedDept = new Department();
        seedDept.setName("PKLT Khoa thu nghiem");
        seedDept.setPhone("0900000000");
        Doctor seedDoctor = new Doctor();
        seedDoctor.setFullName("PKLT Bac si 01");
        seedDoctor.setPosition("PKLT");
        Patient seedPatient = new Patient();
        seedPatient.setCode("PKLT-BN-0001");
        seedPatient.setFullName("PKLT Benh nhan 01");
        seedPatient.setPhone("0900000004");
        f.store.preload(seedDept);
        f.store.preload(seedDoctor);
        f.store.preload(seedPatient);

        assertThat(f.run().outcome()).isEqualTo(Outcome.CREATED);

        assertThat(seedDept.getName()).isEqualTo("PKLT Khoa thu nghiem");
        assertThat(seedDoctor.getFullName()).isEqualTo("PKLT Bac si 01");
        assertThat(seedPatient.getFullName()).isEqualTo("PKLT Benh nhan 01");
        assertThat(f.store.rows(Department.class)).hasSize(3);
        assertThat(f.store.rows(Doctor.class)).hasSize(4);
        assertThat(f.store.rows(Patient.class)).hasSize(2);
        assertThat(f.store.persists).as("chỉ INSERT 39 dòng của gói").isEqualTo(39);
    }

    // ---------------------------------------------------------------- điều kiện tiên quyết

    @Test
    void preconditionsRejectBeforeTheTransactionOpens() {
        List<Consumer<Fixture>> bad = List.of(
                f -> f.properties.put(LocalClinicCatalogSeeder.FLAG, "false"),
                f -> f.properties.remove(LocalClinicCatalogSeeder.FLAG),
                f -> f.profiles = new String[]{"prod"},
                f -> f.properties.put("spring.jpa.hibernate.ddl-auto", "update"),
                f -> f.properties.put(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "true"),
                f -> f.properties.remove(Account.BAC_SI_QUAN.passwordVariable),
                f -> f.properties.put(Account.BAC_SI_HA.passwordVariable, "khong-phai-hex"),
                f -> f.properties.put(Account.BAC_SI_TUNG.passwordVariable, f.properties.get(Account.LE_TAN_OANH.passwordVariable)));
        for (Consumer<Fixture> change : bad) {
            Fixture f = new Fixture();
            change.accept(f);
            assertThatThrownBy(f::run).isInstanceOf(LocalIsolationException.class);
            assertThat(f.tx.begins).as("không mở transaction").isZero();
            assertThat(f.store.calls).as("không chạm store").isZero();
            assertThat(f.encoder.encodes).isZero();
        }
    }

    @Test
    void beanIsRegisteredOnlyWhenTheExplicitFlagIsTrue() throws Exception {
        Method bean = LocalProfileConfig.class.getMethod("localClinicCatalogSeeder",
                org.springframework.core.env.Environment.class, org.springframework.transaction.PlatformTransactionManager.class,
                jakarta.persistence.EntityManagerFactory.class, org.springframework.security.crypto.password.PasswordEncoder.class);
        ConditionalOnProperty condition = bean.getAnnotation(ConditionalOnProperty.class);
        assertThat(condition.name()).containsExactly(LocalClinicCatalogSeeder.FLAG);
        assertThat(condition.havingValue()).isEqualTo("true");
        assertThat(condition.matchIfMissing()).isFalse();
        assertThat(LocalClinicCatalogSeeder.class.getAnnotations()).as("không có stereotype tự đăng ký").isEmpty();
    }
}
