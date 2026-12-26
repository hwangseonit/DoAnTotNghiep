package com.dcm.demo.local;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import com.dcm.demo.local.LocalSeedRunner.Outcome;
import com.dcm.demo.local.LocalSeedRunner.SeedConflictException;
import com.dcm.demo.local.LocalSeedRunner.SeedResult;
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
import com.google.crypto.tink.DeterministicAead;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Kiểm thử cô lập cho {@link LocalSeedRunner}: store và transaction manager giả trong bộ nhớ, BCrypt thật (cost 4),
 * mật khẩu/khóa sinh ngẫu nhiên trong bộ nhớ. Không có DataSource, EntityManager, MySQL hay Redis thật.
 *
 * <p>GIỚI HẠN: rollback/commit ở đây là của transaction manager giả; chưa kiểm chứng rollback MySQL, truy vấn JPQL
 * của JpaSeedStore, hay việc lưu/đọc ciphertext thật qua CryptoConverter.
 */
class LocalSeedRunnerTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final List<String> events = new ArrayList<>();
    private AppenderBase<ILoggingEvent> appender;

    @BeforeEach
    void attachLogCapture() {
        appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                events.add("LOG " + event.getLevel() + " " + event.getFormattedMessage());
            }
        };
        appender.start();
        ((Logger) LoggerFactory.getLogger(LocalSeedRunner.class)).addAppender(appender);
    }

    @AfterEach
    void detachLogCapture() {
        ((Logger) LoggerFactory.getLogger(LocalSeedRunner.class)).detachAppender(appender);
        appender.stop();
    }

    // ---------------------------------------------------------------- fixture

    static String randomHex() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    static Map<String, String> randomPasswords() {
        Map<String, String> passwords = new LinkedHashMap<>();
        for (LocalSeedRunner.SeedAccount account : LocalSeedRunner.SeedAccount.values()) {
            passwords.put(account.passwordVariable, randomHex());
        }
        return passwords;
    }

    /** Một lượt chạy: cấu hình, store, transaction manager và encoder riêng; log ghi vào {@link #events}. */
    final class Fixture {
        final Map<String, String> passwords = randomPasswords();
        final Map<String, Object> properties = LocalBeanReplacementTest.goodProperties();
        final FakeStore store;
        final FakeTxManager tx;
        final CountingEncoder encoder = new CountingEncoder();
        String[] profiles = {LocalConfigGuard.PROFILE};

        Fixture() {
            this(new FakeStore());
        }

        Fixture(FakeStore store) {
            this.store = store;
            this.tx = new FakeTxManager(store, events);
            properties.put("spring.jpa.hibernate.ddl-auto", "validate");
            properties.put(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "false");
            properties.put(LocalSeedRunner.SEED_FLAG, "true");
            properties.putAll(passwords);
        }

        LocalSeedRunner runner() {
            StandardEnvironment environment = new StandardEnvironment();
            // Chỉ dùng thuộc tính của test, không lấy biến môi trường/thuộc tính hệ thống của máy.
            environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            environment.getPropertySources().addFirst(new MapPropertySource("seedTestProperties", properties));
            environment.setActiveProfiles(profiles);
            TransactionTemplate transactions = new TransactionTemplate(tx);
            transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return new LocalSeedRunner(environment, transactions, store, encoder);
        }

        String password(LocalSeedRunner.SeedAccount account) {
            return passwords.get(account.passwordVariable);
        }

        /** Mật khẩu giả của giai đoạn 4; chỉ đưa vào cấu hình khi gọi {@link #enableMedicalWorkflow()}. */
        final Map<String, String> mwPasswords = randomMedicalWorkflowPasswords();

        Fixture enableMedicalWorkflow() {
            properties.put(LocalSeedRunner.MEDICAL_WORKFLOW_FLAG, "true");
            properties.putAll(mwPasswords);
            return this;
        }

        String password(LocalSeedRunner.FixtureAccount account) {
            return mwPasswords.get(account.passwordVariable);
        }
    }

    static Map<String, String> randomMedicalWorkflowPasswords() {
        Map<String, String> passwords = new LinkedHashMap<>();
        for (LocalSeedRunner.FixtureAccount account : LocalSeedRunner.FixtureAccount.values()) {
            passwords.put(account.passwordVariable, randomHex());
        }
        return passwords;
    }

    /** Store giả: ghi vào vùng pending trong transaction, commit/rollback do FakeTxManager điều khiển. */
    static final class FakeStore implements LocalSeedRunner.SeedStore {
        final List<Object> committed = new ArrayList<>();
        final List<Object> pending = new ArrayList<>();
        int calls;
        int persists;
        int bookingQueries;
        boolean failOnFlush;
        /** Ném lỗi khi persist thực thể kiểu này (giả lập lỗi giữa các bước ghi). */
        Class<?> failOnPersist;
        /** Khóa tra cứu của giai đoạn 4 đã được hỏi (tên khoa/phòng/mã dịch vụ/chỉ số/email/SĐT/họ tên bác sĩ). */
        final List<String> medicalWorkflowLookups = new ArrayList<>();
        private boolean inTransaction;
        private int nextId = 1;

        void begin() {
            inTransaction = true;
        }

        void commit() {
            committed.addAll(pending);
            pending.clear();
            inTransaction = false;
        }

        void rollback() {
            pending.clear();
            inTransaction = false;
        }

        private void requireTransaction() {
            if (!inTransaction) {
                throw new IllegalStateException("store dùng ngoài transaction");
            }
        }

        private <T> Stream<T> visible(Class<T> type) {
            requireTransaction();
            calls++;
            return Stream.concat(committed.stream(), pending.stream()).filter(type::isInstance).map(type::cast);
        }

        <T> List<T> rows(Class<T> type) {
            return committed.stream().filter(type::isInstance).map(type::cast).toList();
        }

        /** Thêm bản ghi "đã có sẵn trong DB" cho test trạng thái dở dang/xung đột. */
        void preload(Object entity) {
            assignId(entity);
            committed.add(entity);
        }

        private static final List<String> MW_KEYS = List.of(LocalSeedRunner.MW_DEPARTMENT_NAME,
                LocalSeedRunner.MW_SERVICE_ROOM_NUMBER, LocalSeedRunner.MW_LAB_ROOM_NUMBER,
                LocalSeedRunner.MW_DOCTOR_ROOM_NUMBER, LocalSeedRunner.MW_SERVICE_CODE, LocalSeedRunner.MW_LAB_CODE,
                LocalSeedRunner.MW_PARAM_NAME, LocalSeedRunner.MW_PATIENT_PHONE,
                LocalSeedRunner.FixtureAccount.BAC_SI_2.doctorName, LocalSeedRunner.FixtureAccount.BAC_SI_3.doctorName);

        private void noteLookup(Object key) {
            if (key instanceof Collection<?> c) {
                c.forEach(this::noteLookup);
            } else if (MW_KEYS.contains(key) || LocalSeedRunner.FixtureAccount.emails().contains(key)) {
                medicalWorkflowLookups.add(String.valueOf(key));
            }
        }

        @Override
        public List<User> findUsersByEmails(Collection<String> emails) {
            noteLookup(emails);
            return visible(User.class).filter(u -> emails.contains(u.getEmail())).toList();
        }

        @Override
        public List<User> findUsersByPhone(String phone) {
            noteLookup(phone);
            return visible(User.class).filter(u -> Objects.equals(phone, u.getPhone())).toList();
        }

        @Override
        public List<Patient> findPatientsByCode(String code) {
            return visible(Patient.class).filter(p -> Objects.equals(code, p.getCode())).toList();
        }

        @Override
        public List<Patient> findPatientsByPhone(String phone) {
            return visible(Patient.class).filter(p -> Objects.equals(phone, p.getPhone())).toList();
        }

        @Override
        public List<Degree> findDegreesByCode(String code) {
            return visible(Degree.class).filter(d -> Objects.equals(code, d.getCode())).toList();
        }

        @Override
        public List<Department> findDepartmentsByName(String name) {
            noteLookup(name);
            return visible(Department.class).filter(d -> Objects.equals(name, d.getName())).toList();
        }

        @Override
        public List<Doctor> findDoctorsByFullName(String fullName) {
            noteLookup(fullName);
            return visible(Doctor.class).filter(d -> Objects.equals(fullName, d.getFullName())).toList();
        }

        @Override
        public List<Doctor> findDoctorsByUser(User user) {
            return visible(Doctor.class)
                    .filter(d -> d.getUser() != null && Objects.equals(d.getUser().getId(), user.getId())).toList();
        }

        @Override
        public List<Relationship> findRelationshipsByUserOrPatient(User user, Patient patient) {
            return visible(Relationship.class).filter(r ->
                    (r.getUser() != null && Objects.equals(r.getUser().getId(), user.getId()))
                            || (r.getPatient() != null && Objects.equals(r.getPatient().getId(), patient.getId()))).toList();
        }

        @Override
        public List<Room> findRoomsByNumber(String roomNumber) {
            bookingQueries++;
            noteLookup(roomNumber);
            return visible(Room.class).filter(r -> Objects.equals(roomNumber, r.getRoomNumber())).toList();
        }

        @Override
        public List<Schedule> findSchedulesByDoctor(Doctor doctor) {
            bookingQueries++;
            return visible(Schedule.class)
                    .filter(s -> s.getDoctor() != null && Objects.equals(s.getDoctor().getId(), doctor.getId())).toList();
        }

        @Override
        public List<HealthPlan> findHealthPlansByCode(String code) {
            bookingQueries++;
            noteLookup(code);
            return visible(HealthPlan.class).filter(h -> Objects.equals(code, h.getCode())).toList();
        }

        @Override
        public List<Param> findParamsByName(String name) {
            noteLookup(name);
            return visible(Param.class).filter(p -> Objects.equals(name, p.getName())).toList();
        }

        @Override
        public List<Relationship> findRelationshipsByUser(User user) {
            return visible(Relationship.class)
                    .filter(r -> r.getUser() != null && Objects.equals(r.getUser().getId(), user.getId())).toList();
        }

        @Override
        public void persist(Object entity) {
            requireTransaction();
            calls++;
            if (failOnPersist != null && failOnPersist.isInstance(entity)) {
                throw new IllegalStateException("lỗi persist giả lập");
            }
            persists++;
            assignId(entity);
            pending.add(entity);
        }

        @Override
        public void flush() {
            requireTransaction();
            calls++;
            if (failOnFlush) {
                throw new IllegalStateException("lỗi flush giả lập (constraint)");
            }
        }

        private void assignId(Object entity) {
            int id = nextId++;
            if (entity instanceof User u) {
                u.setId(id);
            } else if (entity instanceof Patient p) {
                p.setId(id);
            } else if (entity instanceof Degree d) {
                d.setDegreeId(id);
            } else if (entity instanceof Department d) {
                d.setId(id);
            } else if (entity instanceof Doctor d) {
                d.setId(id);
            } else if (entity instanceof Relationship r) {
                r.setId(id);
            } else if (entity instanceof Room r) {
                r.setRoomId(id);
            } else if (entity instanceof Schedule s) {
                s.setId(id);
            } else if (entity instanceof HealthPlan h) {
                h.setId(id);
            } else if (entity instanceof Param p) {
                p.setId(id);
            } else if (entity instanceof HealthPlanParam hp) {
                hp.setId(id);
            } else {
                throw new IllegalArgumentException("entity ngoài phạm vi seed: " + entity.getClass().getSimpleName());
            }
        }
    }

    /** Transaction manager giả: ghi BEGIN/COMMIT/ROLLBACK vào cùng danh sách sự kiện với log. */
    static final class FakeTxManager extends AbstractPlatformTransactionManager {
        private final FakeStore store;
        private final List<String> events;
        int begins;
        int commits;
        int rollbacks;

        FakeTxManager(FakeStore store, List<String> events) {
            this.store = store;
            this.events = events;
        }

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            begins++;
            store.begin();
            events.add("TX BEGIN");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commits++;
            store.commit();
            events.add("TX COMMIT");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbacks++;
            store.rollback();
            events.add("TX ROLLBACK");
        }
    }

    static final class CountingEncoder implements PasswordEncoder {
        final BCryptPasswordEncoder delegate = new BCryptPasswordEncoder(4);
        int encodes;
        int matches;

        @Override
        public String encode(CharSequence rawPassword) {
            encodes++;
            return delegate.encode(rawPassword);
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            matches++;
            return delegate.matches(rawPassword, encodedPassword);
        }
    }

    private static User user(FakeStore store, String email) {
        return store.rows(User.class).stream().filter(u -> email.equals(u.getEmail())).findFirst().orElseThrow();
    }

    private List<String> logs() {
        return events.stream().filter(e -> e.startsWith("LOG ")).toList();
    }

    // ---------------------------------------------------------------- đăng ký bean

    private static ApplicationContextRunner contextRunner(Map<String, Object> properties, EntityManagerFactory emf,
                                                          PlatformTransactionManager txm) {
        return LocalBeanReplacementTest.runner(properties, LocalBeanReplacementTest::registerRealLikeDefinitions)
                .withBean("passwordEncoder", PasswordEncoder.class, () -> new BCryptPasswordEncoder(4))
                .withBean("encoder", PasswordEncoder.class, () -> new BCryptPasswordEncoder(4))
                .withBean("transactionManager", PlatformTransactionManager.class, () -> txm)
                // EntityManagerFactory là AutoCloseable: tắt destroy-method suy luận để đóng context không gọi close() trên mock.
                .withBean("entityManagerFactory", EntityManagerFactory.class, () -> emf, bd -> bd.setDestroyMethodName(""));
    }

    @Test
    void seederIsNotRegisteredWhenFlagMissingOrFalse() {
        for (String flag : new String[]{null, "false"}) {
            Map<String, Object> properties = LocalBeanReplacementTest.goodProperties();
            if (flag != null) {
                properties.put(LocalSeedRunner.SEED_FLAG, flag);
            }
            EntityManagerFactory emf = mock(EntityManagerFactory.class);
            PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
            contextRunner(properties, emf, txm).run(ctx -> {
                assertThat(ctx).hasNotFailed();
                assertThat(ctx.getBeansOfType(LocalSeedRunner.class)).isEmpty();
                assertThat(ctx.getBeansOfType(ApplicationRunner.class)).isEmpty();
            });
            verifyNoInteractions(emf, txm);
        }
    }

    @Test
    void seederIsRegisteredOnceWithLoginPasswordEncoderAndDoesNoWorkAtCreation() {
        Map<String, Object> properties = LocalBeanReplacementTest.goodProperties();
        properties.put(LocalSeedRunner.SEED_FLAG, "true");
        EntityManagerFactory emf = mock(EntityManagerFactory.class);
        PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
        // ApplicationContextRunner không gọi ApplicationRunner: chỉ kiểm tra đăng ký và việc tạo bean.
        contextRunner(properties, emf, txm).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBeansOfType(LocalSeedRunner.class)).hasSize(1);
            assertThat(ctx.getBeansOfType(ApplicationRunner.class)).hasSize(1);
            LocalSeedRunner runner = ctx.getBean(LocalSeedRunner.class);
            assertThat(runner.passwordEncoder()).isSameAs(ctx.getBean("passwordEncoder"));
            assertThat(runner.passwordEncoder()).isNotSameAs(ctx.getBean("encoder"));
        });
        verifyNoInteractions(emf, txm);
    }

    // ---------------------------------------------------------------- điều kiện chặn trước khi ghi

    @TestFactory
    Stream<DynamicTest> preconditionFailuresStopBeforeAnyStoreOrEncoderUse() {
        Map<String, Consumer<Fixture>> cases = new LinkedHashMap<>();
        cases.put("profile dev", f -> f.profiles = new String[]{"dev"});
        cases.put("profile local + dev", f -> f.profiles = new String[]{"local", "dev"});
        cases.put("guard: datasource ngoài 127.0.0.1", f -> f.properties.put("spring.datasource.url", "jdbc:mysql://10.0.0.5:3306/pk_local"));
        cases.put("guard: ddl-auto update", f -> f.properties.put("spring.jpa.hibernate.ddl-auto", "update"));
        cases.put("ddl-auto none", f -> f.properties.put("spring.jpa.hibernate.ddl-auto", "none"));
        cases.put("ddl-auto create + allow=true", f -> {
            f.properties.put("spring.jpa.hibernate.ddl-auto", "create");
            f.properties.put(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "true");
        });
        cases.put("validate + allow-schema-create=true", f -> f.properties.put(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "true"));
        cases.put("allow-schema-create thiếu", f -> f.properties.remove(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY));
        cases.put("cờ seed thiếu", f -> f.properties.remove(LocalSeedRunner.SEED_FLAG));
        cases.put("cờ seed false", f -> f.properties.put(LocalSeedRunner.SEED_FLAG, "false"));
        cases.put("khóa DAEAD local thiếu", f -> f.properties.remove(LocalDaeadFactory.KEY_PROPERTY));
        return cases.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = new Fixture();
            c.getValue().accept(f);
            assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(LocalIsolationException.class);
            assertThat(f.store.calls).isZero();
            assertThat(f.tx.begins).isZero();
            assertThat(f.encoder.encodes).isZero();
            assertThat(f.encoder.matches).isZero();
            assertThat(f.store.committed).isEmpty();
        }));
    }

    @TestFactory
    Stream<DynamicTest> invalidSeedPasswordsStopBeforeWriteWithoutLeakingValues() {
        String admin = LocalSeedRunner.SeedAccount.ADMIN.passwordVariable;
        String doctor = LocalSeedRunner.SeedAccount.BAC_SI.passwordVariable;
        Map<String, Consumer<Fixture>> cases = new LinkedHashMap<>();
        cases.put("thiếu", f -> f.properties.remove(admin));
        cases.put("rỗng", f -> f.properties.put(admin, "   "));
        cases.put("placeholder chưa phân giải", f -> f.properties.put(admin, "${PK_LOCAL_SEED_UNRESOLVED}"));
        cases.put("quá ngắn", f -> f.properties.put(admin, "abc123"));
        cases.put("hex chữ hoa", f -> f.properties.put(admin, randomHex().toUpperCase()));
        cases.put("trùng mật khẩu", f -> f.properties.put(doctor, f.properties.get(admin)));
        return cases.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = new Fixture();
            c.getValue().accept(f);
            Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> f.runner().execute());
            assertThat(thrown).isInstanceOf(LocalIsolationException.class);
            for (Object value : f.properties.values()) {
                if (value instanceof String s && s.matches("^[0-9a-fA-F]{64}$")) {
                    assertThat(thrown.getMessage()).doesNotContain(s);
                }
            }
            for (String value : f.passwords.values()) {
                assertThat(thrown.getMessage()).doesNotContain(value);
            }
            assertThat(f.store.calls).isZero();
            assertThat(f.tx.begins).isZero();
            assertThat(f.encoder.encodes).isZero();
        }));
    }

    // ---------------------------------------------------------------- CREATED

    @Test
    void emptyStateCreatesExactlyNineLinkedRecordsAndReportsAfterCommit() {
        Fixture f = new Fixture();
        SeedResult result = f.runner().execute();

        assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(result.bookingOutcome()).isEqualTo(Outcome.NOT_RUN);
        assertThat(result.bookingIds()).isEmpty();
        assertThat(result.examFeeOutcome()).isEqualTo(Outcome.NOT_RUN);
        assertThat(result.examFeeIds()).isEmpty();
        assertThat(f.store.bookingQueries).isZero();
        assertThat(f.store.committed).hasSize(9);
        assertThat(f.store.persists).isEqualTo(9);
        assertThat(f.store.rows(Degree.class)).hasSize(1);
        assertThat(f.store.rows(Department.class)).hasSize(1);
        assertThat(f.store.rows(User.class)).hasSize(4);
        assertThat(f.store.rows(Doctor.class)).hasSize(1);
        assertThat(f.store.rows(Patient.class)).hasSize(1);
        assertThat(f.store.rows(Relationship.class)).hasSize(1);

        for (LocalSeedRunner.SeedAccount account : LocalSeedRunner.SeedAccount.values()) {
            User u = user(f.store, account.email);
            assertThat(u.getRole()).isEqualTo(account.role);
            assertThat(u.getStatus()).isTrue();
        }
        assertThat(f.store.rows(User.class)).extracting(User::getRole)
                .containsExactlyInAnyOrder(User.Role.ADMIN, User.Role.LE_TAN, User.Role.BAC_SI, User.Role.BENH_NHAN);

        Degree degree = f.store.rows(Degree.class).get(0);
        Department department = f.store.rows(Department.class).get(0);
        assertThat(degree.getDegreeName()).isNotBlank();
        assertThat(degree.getExaminationFee()).isPositive();
        assertThat(department.getName()).isNotBlank();
        assertThat(department.getPhone()).isNotBlank().hasSizeLessThanOrEqualTo(15);

        Doctor doctor = f.store.rows(Doctor.class).get(0);
        assertThat(doctor.getUser()).isSameAs(user(f.store, LocalSeedRunner.SeedAccount.BAC_SI.email));
        assertThat(doctor.getDepartment()).isSameAs(department);
        assertThat(doctor.getDegree()).isSameAs(degree);
        assertThat(doctor.getFullName()).isNotBlank();

        User patientUser = user(f.store, LocalSeedRunner.SeedAccount.BENH_NHAN.email);
        Patient patient = f.store.rows(Patient.class).get(0);
        assertThat(patientUser.getPhone()).isEqualTo(patient.getPhone());
        for (LocalSeedRunner.SeedAccount staff : List.of(LocalSeedRunner.SeedAccount.ADMIN,
                LocalSeedRunner.SeedAccount.LE_TAN, LocalSeedRunner.SeedAccount.BAC_SI)) {
            assertThat(user(f.store, staff.email).getPhone()).isNull();
        }

        Relationship relationship = f.store.rows(Relationship.class).get(0);
        assertThat(relationship.getUser()).isSameAs(patientUser);
        assertThat(relationship.getPatient()).isSameAs(patient);
        assertThat(relationship.getRelational()).isEqualTo("BAN_THAN");
        assertThat(relationship.getVerified()).isTrue();

        assertThat(f.tx.begins).isEqualTo(1);
        assertThat(f.tx.commits).isEqualTo(1);
        assertThat(f.tx.rollbacks).isZero();
        int commitAt = events.indexOf("TX COMMIT");
        int createdAt = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).contains("CREATED")) {
                createdAt = i;
            }
        }
        assertThat(commitAt).isGreaterThanOrEqualTo(0);
        assertThat(createdAt).isGreaterThan(commitAt);
    }

    @Test
    void passwordsAreHashedWithTheInjectedEncoderNeverStoredPlain() {
        Fixture f = new Fixture();
        f.runner().execute();

        assertThat(f.encoder.encodes).isEqualTo(4);
        for (LocalSeedRunner.SeedAccount account : LocalSeedRunner.SeedAccount.values()) {
            String raw = f.password(account);
            String stored = user(f.store, account.email).getPassword();
            assertThat(stored).isNotEqualTo(raw).startsWith("$2");
            assertThat(f.encoder.delegate.matches(raw, stored)).isTrue();
        }
    }

    @Test
    void patientGetsShortPlaintextForTheConverterAndRunnerHasNoCryptoDependency() {
        Fixture f = new Fixture();
        f.runner().execute();

        Patient patient = f.store.rows(Patient.class).get(0);
        assertThat(patient.getFullName()).isEqualTo(LocalSeedRunner.PATIENT_NAME);
        assertThat(patient.getPhone()).isEqualTo(LocalSeedRunner.PATIENT_PHONE);
        assertThat(patient.getAddress()).isEqualTo(LocalSeedRunner.PATIENT_ADDRESS);
        assertThat(patient.getCccd()).isNull();
        for (String encrypted : new String[]{patient.getFullName(), patient.getPhone(), patient.getAddress()}) {
            assertThat(encrypted.getBytes(StandardCharsets.UTF_8).length).isLessThan(50);
        }

        for (Field field : LocalSeedRunner.class.getDeclaredFields()) {
            assertThat(DeterministicAead.class.isAssignableFrom(field.getType())).isFalse();
        }
        for (Constructor<?> constructor : LocalSeedRunner.class.getDeclaredConstructors()) {
            for (Class<?> parameter : constructor.getParameterTypes()) {
                assertThat(DeterministicAead.class.isAssignableFrom(parameter)).isFalse();
            }
        }
    }

    // ---------------------------------------------------------------- SKIPPED

    @Test
    void completeStateIsSkippedWithoutWrites() {
        // Lượt 1: bộ gốc; lượt 2: booking CREATED; lượt 3: exam-fee KB001 CREATED (T1b);
        // lượt 4: cả ba SKIPPED, không ghi gì.
        Fixture first = new Fixture();
        first.runner().execute();
        first.runner().execute();
        first.runner().execute();
        int persists = first.store.persists;
        List<Object> before = List.copyOf(first.store.committed);
        int matchesBefore = first.encoder.matches;
        events.clear();

        SeedResult third = first.runner().execute();

        assertThat(third.outcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(third.bookingOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(third.bookingIds()).hasSize(9);
        assertThat(third.examFeeOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(third.examFeeIds()).hasSize(1);
        assertThat(first.store.persists).isEqualTo(persists);
        assertThat(first.store.committed).containsExactlyElementsOf(before);
        assertThat(first.encoder.matches - matchesBefore).isEqualTo(4);
        assertThat(first.encoder.encodes).isEqualTo(4);
        assertThat(logs()).anyMatch(l -> l.contains("SKIPPED")).noneMatch(l -> l.contains("CREATED"));
    }

    // ---------------------------------------------------------------- giai đoạn 2: booking fixtures

    @Test
    void secondRunCreatesBookingFixturesLinkedToSeedDoctorAndDepartmentAfterCommit() {
        Fixture f = new Fixture();
        f.runner().execute();
        List<Object> seedRows = List.copyOf(f.store.committed);
        int encodes = f.encoder.encodes;
        events.clear();

        SeedResult second = f.runner().execute();

        assertThat(second.outcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(second.bookingOutcome()).isEqualTo(Outcome.CREATED);
        assertThat(second.bookingIds()).hasSize(9);
        assertThat(second.examFeeOutcome()).isEqualTo(Outcome.NOT_RUN);
        assertThat(f.store.committed).hasSize(18).startsWith(seedRows.toArray());
        assertThat(f.encoder.encodes).isEqualTo(encodes);

        Doctor doctor = f.store.rows(Doctor.class).get(0);
        Department department = f.store.rows(Department.class).get(0);
        assertThat(f.store.rows(Room.class)).singleElement().satisfies(room -> {
            assertThat(room.getRoomNumber()).isEqualTo("PKLT-A01").contains("A").hasSizeLessThanOrEqualTo(10);
            assertThat(room.getRoomName()).isEqualTo("Phòng khám Nội tổng quát (dữ liệu thử)");
            assertThat(room.getDepartment()).isSameAs(department);
        });
        List<Schedule> schedules = f.store.rows(Schedule.class);
        assertThat(schedules).hasSize(7);
        assertThat(schedules).extracting(Schedule::getDay).containsExactlyInAnyOrder(DayOfWeek.values());
        assertThat(schedules).allSatisfy(s -> {
            assertThat(s.getDoctor()).isSameAs(doctor);
            assertThat(s.getDepartmentId()).isEqualTo(department.getId());
            assertThat(s.getShift()).isEqualTo(Schedule.Shift.SANG);
            assertThat(s.getStartTime()).isEqualTo(LocalTime.of(7, 0));
            assertThat(s.getEndTime()).isEqualTo(LocalTime.of(11, 30));
        });
        assertThat(f.store.rows(HealthPlan.class)).singleElement().satisfies(h -> {
            assertThat(h.getCode()).isEqualTo("PKLT-DV-01");
            assertThat(h.getName()).isEqualTo("Gói khám sức khỏe tổng quát (dữ liệu thử)");
            assertThat(h.getType()).isEqualTo(HealthPlan.ServiceType.DICH_VU);
            assertThat(h.getPrice()).isEqualByComparingTo(new BigDecimal("150000"));
            assertThat(h.getStatus()).isTrue();
            assertThat(h.getRoom()).isNull();
        });

        int commitAt = events.indexOf("TX COMMIT");
        int bookingLogAt = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).contains("booking CREATED")) {
                bookingLogAt = i;
            }
        }
        assertThat(commitAt).isGreaterThanOrEqualTo(0);
        assertThat(bookingLogAt).isGreaterThan(commitAt);
    }

    @Test
    void conflictInOriginalSeedNeverReachesBookingStage() {
        Fixture f = new Fixture();
        f.runner().execute();
        user(f.store, LocalSeedRunner.SeedAccount.LE_TAN.email).setRole(User.Role.BAC_SI);
        int queries = f.store.bookingQueries;

        assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(SeedConflictException.class);

        assertThat(f.store.bookingQueries).isEqualTo(queries);
        assertThat(f.store.rows(Room.class)).isEmpty();
        assertThat(f.store.rows(Schedule.class)).isEmpty();
        assertThat(f.store.rows(HealthPlan.class)).isEmpty();
    }

    @TestFactory
    Stream<DynamicTest> partialOrConflictingBookingStateFailsClosedWithoutRepair() {
        Map<String, Consumer<Fixture>> afterBooking = new LinkedHashMap<>();
        afterBooking.put("phòng thuộc khoa khác", f -> {
            Department other = new Department();
            other.setName("Khoa khac");
            other.setPhone("0");
            f.store.preload(other);
            f.store.rows(Room.class).get(0).setDepartment(other);
        });
        afterBooking.put("phòng sai tên", f -> f.store.rows(Room.class).get(0).setRoomName("Ten khac"));
        afterBooking.put("thêm lịch thứ 8 cho bác sĩ seed", f -> {
            Schedule extra = new Schedule();
            extra.setDoctor(f.store.rows(Doctor.class).get(0));
            extra.setDay(DayOfWeek.MONDAY);
            extra.setShift(Schedule.Shift.CHIEU);
            extra.setStartTime(LocalTime.of(13, 0));
            extra.setEndTime(LocalTime.of(17, 0));
            f.store.preload(extra);
        });
        afterBooking.put("lịch sai giờ kết thúc", f -> f.store.rows(Schedule.class).get(0).setEndTime(LocalTime.of(12, 0)));
        afterBooking.put("lịch trùng thứ", f -> {
            List<Schedule> s = f.store.rows(Schedule.class);
            s.get(1).setDay(s.get(0).getDay());
        });
        afterBooking.put("dịch vụ sai giá", f -> f.store.rows(HealthPlan.class).get(0).setPrice(new BigDecimal("1")));
        afterBooking.put("dịch vụ ngừng hoạt động", f -> f.store.rows(HealthPlan.class).get(0).setStatus(false));
        afterBooking.put("dịch vụ trùng mã", f -> {
            HealthPlan dup = new HealthPlan();
            dup.setCode(LocalSeedRunner.SERVICE_CODE);
            dup.setName("Trung ma");
            f.store.preload(dup);
        });

        Stream<DynamicTest> mutated = afterBooking.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = new Fixture();
            f.runner().execute();
            f.runner().execute();
            c.getValue().accept(f);
            assertFailsClosed(f);
        }));

        Map<String, Consumer<Fixture>> partial = new LinkedHashMap<>();
        partial.put("chỉ có phòng PKLT-A01", f -> {
            Room room = new Room();
            room.setRoomNumber(LocalSeedRunner.ROOM_NUMBER);
            room.setRoomName(LocalSeedRunner.ROOM_NAME);
            room.setDepartment(f.store.rows(Department.class).get(0));
            f.store.preload(room);
        });
        partial.put("chỉ có 1 lịch của bác sĩ seed", f -> {
            Schedule s = new Schedule();
            s.setDoctor(f.store.rows(Doctor.class).get(0));
            s.setDepartmentId(f.store.rows(Department.class).get(0).getId());
            s.setDay(DayOfWeek.MONDAY);
            s.setShift(Schedule.Shift.SANG);
            s.setStartTime(LocalTime.of(7, 0));
            s.setEndTime(LocalTime.of(11, 30));
            f.store.preload(s);
        });
        partial.put("chỉ có dịch vụ PKLT-DV-01", f -> {
            HealthPlan h = new HealthPlan();
            h.setCode(LocalSeedRunner.SERVICE_CODE);
            h.setName(LocalSeedRunner.SERVICE_NAME);
            h.setType(HealthPlan.ServiceType.DICH_VU);
            h.setPrice(new BigDecimal("150000"));
            h.setStatus(true);
            f.store.preload(h);
        });
        Stream<DynamicTest> partials = partial.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = new Fixture();
            f.runner().execute();
            c.getValue().accept(f);
            assertFailsClosed(f);
        }));
        return Stream.concat(mutated, partials);
    }

    @Test
    void bookingFlushFailureRollsBackWholeTransactionAndNeverReportsCreated() {
        Fixture f = new Fixture();
        f.runner().execute();
        List<Object> before = List.copyOf(f.store.committed);
        int commits = f.tx.commits;
        f.store.failOnFlush = true;
        events.clear();

        assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(LocalIsolationException.class);

        assertThat(f.tx.commits).isEqualTo(commits);
        assertThat(f.store.committed).containsExactlyElementsOf(before);
        assertThat(f.store.pending).isEmpty();
        assertThat(f.store.rows(Room.class)).isEmpty();
        assertThat(logs()).anyMatch(l -> l.contains("FAILED")).noneMatch(l -> l.contains("CREATED"));
    }

    // ---------------------------------------------------------------- giai đoạn 3: mục phí nội bộ KB001

    private static HealthPlan planByCode(FakeStore store, String code) {
        return store.rows(HealthPlan.class).stream().filter(h -> code.equals(h.getCode())).findFirst().orElseThrow();
    }

    @Test
    void thirdRunCreatesExamFeeOnlyAndLeavesPkltDv01Untouched() {
        Fixture f = new Fixture();
        f.runner().execute();
        f.runner().execute();
        List<Object> before = List.copyOf(f.store.committed);
        HealthPlan dv01 = planByCode(f.store, LocalSeedRunner.SERVICE_CODE);
        Integer dv01Id = dv01.getId();
        events.clear();

        SeedResult third = f.runner().execute();

        assertThat(third.outcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(third.bookingOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(third.examFeeOutcome()).isEqualTo(Outcome.CREATED);
        assertThat(f.store.committed).hasSize(before.size() + 1).startsWith(before.toArray());

        HealthPlan examFee = planByCode(f.store, "KB001");
        assertThat(third.examFeeIds()).containsExactly(Map.entry("dich_vu_kham KB001", examFee.getId()));
        assertThat(examFee.getId()).isNotNull().isNotEqualTo(dv01Id);
        assertThat(examFee.getName()).isEqualTo("Phí khám bệnh");
        assertThat(examFee.getType()).isEqualTo(HealthPlan.ServiceType.KHAC);
        assertThat(examFee.getPrice()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(examFee.getStatus()).isFalse();
        assertThat(examFee.getRoom()).isNull();
        assertThat(HealthPlan.isExamFee(examFee)).isTrue();

        // PKLT-DV-01: cùng đối tượng, cùng ID, dữ liệu không đổi; không phải phí khám.
        assertThat(planByCode(f.store, LocalSeedRunner.SERVICE_CODE)).isSameAs(dv01);
        assertThat(dv01.getId()).isEqualTo(dv01Id);
        assertThat(dv01.getType()).isEqualTo(HealthPlan.ServiceType.DICH_VU);
        assertThat(dv01.getPrice()).isEqualByComparingTo(new BigDecimal("150000"));
        assertThat(dv01.getStatus()).isTrue();
        assertThat(HealthPlan.isExamFee(dv01)).isFalse();

        int commitAt = events.indexOf("TX COMMIT");
        int createdAt = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).contains("exam-fee CREATED")) {
                createdAt = i;
            }
        }
        assertThat(commitAt).isGreaterThanOrEqualTo(0);
        assertThat(createdAt).isGreaterThan(commitAt);
    }

    @Test
    void bookingConflictNeverReachesExamFeeStage() {
        Fixture f = new Fixture();
        f.runner().execute();
        f.runner().execute();
        f.store.rows(Room.class).get(0).setRoomName("Ten khac");

        assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(SeedConflictException.class);

        assertThat(f.store.rows(HealthPlan.class)).noneMatch(HealthPlan::isExamFee);
    }

    @Test
    void examFeeFlushFailureRollsBackAndNeverReportsCreated() {
        Fixture f = new Fixture();
        f.runner().execute();
        f.runner().execute();
        List<Object> before = List.copyOf(f.store.committed);
        f.store.failOnFlush = true;
        events.clear();

        assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(LocalIsolationException.class);

        assertThat(f.store.committed).containsExactlyElementsOf(before);
        assertThat(f.store.pending).isEmpty();
        assertThat(f.store.rows(HealthPlan.class)).noneMatch(HealthPlan::isExamFee);
        assertThat(logs()).anyMatch(l -> l.contains("FAILED")).noneMatch(l -> l.contains("CREATED"));
    }

    @TestFactory
    Stream<DynamicTest> conflictingExamFeeStateFailsClosedWithoutRepair() {
        Map<String, Consumer<Fixture>> afterExamFee = new LinkedHashMap<>();
        afterExamFee.put("KB001 sai loại (DICH_VU)", f -> planByCode(f.store, "KB001").setType(HealthPlan.ServiceType.DICH_VU));
        afterExamFee.put("KB001 sai loại (CHUYEN_KHOA)", f -> planByCode(f.store, "KB001").setType(HealthPlan.ServiceType.CHUYEN_KHOA));
        afterExamFee.put("KB001 giá khác 0", f -> planByCode(f.store, "KB001").setPrice(new BigDecimal("100000")));
        afterExamFee.put("KB001 giá null", f -> planByCode(f.store, "KB001").setPrice(null));
        afterExamFee.put("KB001 status=true", f -> planByCode(f.store, "KB001").setStatus(true));
        afterExamFee.put("KB001 gắn phòng", f -> planByCode(f.store, "KB001").setRoom(f.store.rows(Room.class).get(0)));
        afterExamFee.put("KB001 sai tên", f -> planByCode(f.store, "KB001").setName("Ten khac"));
        afterExamFee.put("KB001 sai mô tả", f -> planByCode(f.store, "KB001").setDescription("Mo ta khac"));
        afterExamFee.put("KB001 có chỉ số", f -> {
            com.dcm.demo.model.HealthPlanParam param = new com.dcm.demo.model.HealthPlanParam();
            planByCode(f.store, "KB001").getHealthPlanParams().add(param);
        });
        afterExamFee.put("KB001 là thành phần của gói", f -> {
            com.dcm.demo.model.healthPlanDetail detail = new com.dcm.demo.model.healthPlanDetail();
            detail.setService(planByCode(f.store, LocalSeedRunner.SERVICE_CODE));
            detail.setServiceDetail(planByCode(f.store, "KB001"));
            planByCode(f.store, "KB001").getBelongHealthPlan().add(detail);
        });
        afterExamFee.put("KB001 trùng mã", f -> {
            HealthPlan dup = new HealthPlan();
            dup.setCode("KB001");
            dup.setName("Phí khám bệnh");
            f.store.preload(dup);
        });

        Stream<DynamicTest> mutated = afterExamFee.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = new Fixture();
            f.runner().execute();
            f.runner().execute();
            f.runner().execute();
            c.getValue().accept(f);
            assertFailsClosed(f);
        }));

        Stream<DynamicTest> preexisting = Stream.of(DynamicTest.dynamicTest("KB001 có sẵn nhưng sai loại trước lượt 3", () -> {
            Fixture f = new Fixture();
            f.runner().execute();
            f.runner().execute();
            HealthPlan wrong = new HealthPlan();
            wrong.setCode("KB001");
            wrong.setName("Phí khám bệnh");
            wrong.setType(HealthPlan.ServiceType.CHUYEN_KHOA);
            wrong.setPrice(BigDecimal.ZERO);
            wrong.setStatus(false);
            f.store.preload(wrong);
            assertFailsClosed(f);
        }));
        return Stream.concat(mutated, preexisting);
    }

    // ---------------------------------------------------------------- CONFLICT

    @TestFactory
    Stream<DynamicTest> partialOrConflictingStateFailsClosedWithoutRepair() {
        Map<String, Consumer<Fixture>> afterSeed = new LinkedHashMap<>();
        afterSeed.put("sai role", f -> user(f.store, LocalSeedRunner.SeedAccount.LE_TAN.email).setRole(User.Role.BAC_SI));
        afterSeed.put("tài khoản bị vô hiệu", f -> user(f.store, LocalSeedRunner.SeedAccount.ADMIN.email).setStatus(false));
        afterSeed.put("mật khẩu không khớp seed.local.env", f ->
                f.properties.put(LocalSeedRunner.SeedAccount.ADMIN.passwordVariable, randomHex()));
        afterSeed.put("liên kết trỏ tới user khác", f -> {
            User other = new User();
            other.setEmail("other@example.invalid");
            other.setRole(User.Role.BENH_NHAN);
            f.store.preload(other);
            f.store.rows(Relationship.class).get(0).setUser(other);
        });
        afterSeed.put("liên kết thừa", f -> {
            Relationship extra = new Relationship();
            extra.setUser(user(f.store, LocalSeedRunner.SeedAccount.BENH_NHAN.email));
            extra.setPatient(f.store.rows(Patient.class).get(0));
            extra.setRelational("NGUOI_THAN");
            f.store.preload(extra);
        });
        afterSeed.put("user khác trùng số điện thoại bệnh nhân", f -> {
            User other = new User();
            other.setEmail("dup@example.invalid");
            other.setRole(User.Role.BENH_NHAN);
            other.setPhone(LocalSeedRunner.PATIENT_PHONE);
            f.store.preload(other);
        });
        afterSeed.put("bác sĩ sai khoa", f -> {
            Department other = new Department();
            other.setName("Khoa khac");
            other.setPhone("0");
            f.store.preload(other);
            f.store.rows(Doctor.class).get(0).setDepartment(other);
        });
        afterSeed.put("dữ liệu bệnh nhân sai", f -> f.store.rows(Patient.class).get(0).setFullName("Ten khac"));

        Stream<DynamicTest> mutated = afterSeed.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = new Fixture();
            f.runner().execute();
            c.getValue().accept(f);
            assertFailsClosed(f);
        }));

        Map<String, Consumer<FakeStore>> partial = new LinkedHashMap<>();
        partial.put("chỉ có loai_bang_cap", s -> {
            Degree degree = new Degree();
            degree.setCode(LocalSeedRunner.DEGREE_CODE);
            degree.setDegreeName(LocalSeedRunner.DEGREE_NAME);
            s.preload(degree);
        });
        partial.put("chỉ có tài khoản admin", s -> {
            User admin = new User();
            admin.setEmail(LocalSeedRunner.SeedAccount.ADMIN.email);
            admin.setRole(User.Role.ADMIN);
            s.preload(admin);
        });
        partial.put("chỉ có bệnh nhân trùng mã", s -> {
            Patient patient = new Patient();
            patient.setCode(LocalSeedRunner.PATIENT_CODE);
            s.preload(patient);
        });
        Stream<DynamicTest> partials = partial.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            FakeStore store = new FakeStore();
            c.getValue().accept(store);
            assertFailsClosed(new Fixture(store));
        }));
        return Stream.concat(mutated, partials);
    }

    private void assertFailsClosed(Fixture f) {
        List<Object> before = List.copyOf(f.store.committed);
        int persists = f.store.persists;
        int rollbacks = f.tx.rollbacks;
        int encodes = f.encoder.encodes;
        events.clear();

        assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(SeedConflictException.class);

        assertThat(f.store.persists).isEqualTo(persists);
        assertThat(f.store.committed).containsExactlyElementsOf(before);
        assertThat(f.store.pending).isEmpty();
        assertThat(f.tx.rollbacks).isEqualTo(rollbacks + 1);
        assertThat(f.encoder.encodes).isEqualTo(encodes);
        assertThat(logs()).anyMatch(l -> l.contains("CONFLICT"))
                .noneMatch(l -> l.contains("CREATED") || l.contains("SKIPPED"));
    }

    // ---------------------------------------------------------------- rollback

    @Test
    void flushFailureRollsBackEverythingAndNeverReportsCreated() {
        Fixture f = new Fixture();
        f.store.failOnFlush = true;

        assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(LocalIsolationException.class)
                .hasMessageNotContaining("constraint");

        assertThat(f.tx.commits).isZero();
        assertThat(f.tx.rollbacks).isEqualTo(1);
        assertThat(f.store.committed).isEmpty();
        assertThat(f.store.pending).isEmpty();
        assertThat(logs()).anyMatch(l -> l.contains("FAILED")).noneMatch(l -> l.contains("CREATED"));
    }

    @Test
    void logsNeverContainPasswordsHashesOrPatientContactData() {
        Fixture f = new Fixture();
        f.runner().execute();
        f.runner().execute();

        String all = String.join("\n", logs());
        assertThat(all).contains("CREATED").contains("SKIPPED");
        for (String raw : f.passwords.values()) {
            assertThat(all).doesNotContain(raw);
        }
        for (User u : f.store.rows(User.class)) {
            assertThat(all).doesNotContain(u.getPassword());
        }
        assertThat(all).doesNotContain("$2").doesNotContain(LocalSeedRunner.PATIENT_PHONE)
                .doesNotContain(LocalSeedRunner.PATIENT_ADDRESS);
    }

    @Test
    void jpaStoreRefusesToWorkOutsideATransaction() {
        LocalSeedRunner.JpaSeedStore store = new LocalSeedRunner.JpaSeedStore(mock(EntityManagerFactory.class));
        assertThatThrownBy(() -> store.findUsersByEmails(List.of("admin@pk-local.test")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.persist(new User())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(store::flush).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void passwordVariablesAreExactlyTheFourSeedVariables() {
        assertThat(LocalSeedRunner.passwordVariables()).containsExactlyInAnyOrder(
                "PK_LOCAL_SEED_ADMIN_PASSWORD", "PK_LOCAL_SEED_LE_TAN_PASSWORD",
                "PK_LOCAL_SEED_BAC_SI_PASSWORD", "PK_LOCAL_SEED_BENH_NHAN_PASSWORD");
    }

    // ---------------------------------------------------------------- giai đoạn 4: fixture MEDICAL-WORKFLOW (opt-in)

    /** Ba lượt đầu: bộ gốc, booking, KB001 (đều CREATED lần lượt) — giai đoạn 1–3 sẵn sàng SKIPPED ở lượt sau. */
    private static Fixture threeStagesDone(Fixture f) {
        f.runner().execute();
        f.runner().execute();
        f.runner().execute();
        return f;
    }

    private static <T> List<T> newRows(FakeStore store, List<Object> before, Class<T> type) {
        return store.committed.stream().filter(o -> before.stream().noneMatch(b -> b == o)).filter(type::isInstance).map(type::cast).toList();
    }

    private static Department seedDepartment(FakeStore store) {
        return store.rows(Department.class).stream()
                .filter(d -> LocalSeedRunner.DEPARTMENT_NAME.equals(d.getName())).findFirst().orElseThrow();
    }

    private static Department secondDepartment(FakeStore store) {
        return store.rows(Department.class).stream()
                .filter(d -> LocalSeedRunner.MW_DEPARTMENT_NAME.equals(d.getName())).findFirst().orElseThrow();
    }

    private static Room roomByNumber(FakeStore store, String number) {
        return store.rows(Room.class).stream().filter(r -> number.equals(r.getRoomNumber())).findFirst().orElseThrow();
    }

    private static Doctor doctorByName(FakeStore store, String name) {
        return store.rows(Doctor.class).stream().filter(d -> name.equals(d.getFullName())).findFirst().orElseThrow();
    }

    @Test
    void medicalWorkflowStageIsOffByDefaultAndOldRunsNeverTouchIt() {
        for (String flag : new String[]{null, "false"}) {
            Fixture f = new Fixture();
            if (flag != null) {
                f.properties.put(LocalSeedRunner.MEDICAL_WORKFLOW_FLAG, flag);
            }
            // Biến mật khẩu mới vắng mặt: khi cờ tắt không được đòi hỏi.
            threeStagesDone(f);
            List<Object> before = List.copyOf(f.store.committed);
            SeedResult fourth = f.runner().execute();

            assertThat(fourth.outcome()).isEqualTo(Outcome.SKIPPED);
            assertThat(fourth.bookingOutcome()).isEqualTo(Outcome.SKIPPED);
            assertThat(fourth.examFeeOutcome()).isEqualTo(Outcome.SKIPPED);
            assertThat(fourth.medicalWorkflowOutcome()).isEqualTo(Outcome.NOT_RUN);
            assertThat(fourth.medicalWorkflowIds()).isEmpty();
            assertThat(f.store.medicalWorkflowLookups).isEmpty();
            assertThat(f.store.committed).containsExactlyElementsOf(before);
            assertThat(f.store.rows(Param.class)).isEmpty();
            assertThat(f.store.rows(Department.class)).hasSize(1);
            assertThat(f.encoder.encodes).isEqualTo(4);
        }
    }

    @Test
    void medicalWorkflowFlagAloneDoesNotRegisterTheSeeder() {
        Map<String, Object> properties = LocalBeanReplacementTest.goodProperties();
        properties.put(LocalSeedRunner.MEDICAL_WORKFLOW_FLAG, "true");
        EntityManagerFactory emf = mock(EntityManagerFactory.class);
        PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
        contextRunner(properties, emf, txm).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBeansOfType(LocalSeedRunner.class)).isEmpty();
        });
        verifyNoInteractions(emf, txm);
    }

    @TestFactory
    Stream<DynamicTest> medicalWorkflowPreconditionFailuresStopBeforeAnyStoreOrEncoderUse() {
        String bs2 = LocalSeedRunner.FixtureAccount.BAC_SI_2.passwordVariable;
        String bn2 = LocalSeedRunner.FixtureAccount.BENH_NHAN_2.passwordVariable;
        Map<String, Consumer<Fixture>> cases = new LinkedHashMap<>();
        cases.put("cờ giá trị lạ (yes)", f -> f.properties.put(LocalSeedRunner.MEDICAL_WORKFLOW_FLAG, "yes"));
        cases.put("cờ chữ hoa (TRUE)", f -> f.properties.put(LocalSeedRunner.MEDICAL_WORKFLOW_FLAG, "TRUE"));
        cases.put("thiếu mật khẩu bác sĩ 2", f -> f.properties.remove(bs2));
        cases.put("mật khẩu placeholder", f -> f.properties.put(bs2, "${PK_LOCAL_SEED_UNRESOLVED}"));
        cases.put("mật khẩu quá ngắn", f -> f.properties.put(bn2, "abc123"));
        cases.put("trùng nhau trong giai đoạn 4", f -> f.properties.put(bn2, f.properties.get(bs2)));
        cases.put("trùng mật khẩu seed gốc", f -> f.properties.put(bs2,
                f.properties.get(LocalSeedRunner.SeedAccount.ADMIN.passwordVariable)));
        return cases.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = new Fixture().enableMedicalWorkflow();
            c.getValue().accept(f);
            Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> f.runner().execute());
            assertThat(thrown).isInstanceOf(LocalIsolationException.class);
            for (String value : f.mwPasswords.values()) {
                assertThat(thrown.getMessage()).doesNotContain(value);
            }
            for (String value : f.passwords.values()) {
                assertThat(thrown.getMessage()).doesNotContain(value);
            }
            assertThat(f.store.calls).isZero();
            assertThat(f.tx.begins).isZero();
            assertThat(f.encoder.encodes).isZero();
            assertThat(f.encoder.matches).isZero();
        }));
    }

    @Test
    void medicalWorkflowRunsOnlyAfterStagesOneToThreeAreAllSkipped() {
        Fixture f = new Fixture().enableMedicalWorkflow();

        SeedResult first = f.runner().execute();
        SeedResult second = f.runner().execute();
        SeedResult third = f.runner().execute();

        assertThat(first.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(second.bookingOutcome()).isEqualTo(Outcome.CREATED);
        assertThat(third.examFeeOutcome()).isEqualTo(Outcome.CREATED);
        assertThat(List.of(first, second, third)).allSatisfy(r -> {
            assertThat(r.medicalWorkflowOutcome()).isEqualTo(Outcome.NOT_RUN);
            assertThat(r.medicalWorkflowIds()).isEmpty();
        });
        assertThat(f.store.medicalWorkflowLookups).isEmpty();
        assertThat(f.store.rows(Param.class)).isEmpty();

        SeedResult fourth = f.runner().execute();
        assertThat(fourth.examFeeOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(fourth.medicalWorkflowOutcome()).isEqualTo(Outcome.CREATED);
    }

    @Test
    void medicalWorkflowCreatesTheMinimalFixtureLinkedToTheSeedAndLeavesExistingRowsUntouched() {
        Fixture f = threeStagesDone(new Fixture()).enableMedicalWorkflow();
        List<Object> before = List.copyOf(f.store.committed);
        Department seedDepartment = seedDepartment(f.store);
        Doctor seedDoctor = doctorByName(f.store, LocalSeedRunner.DOCTOR_NAME);
        int encodes = f.encoder.encodes;
        events.clear();

        SeedResult result = f.runner().execute();

        assertThat(result.outcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(result.bookingOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(result.examFeeOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(result.medicalWorkflowOutcome()).isEqualTo(Outcome.CREATED);
        assertThat(result.medicalWorkflowIds()).hasSize(13).doesNotContainValue(null);
        assertThat(f.store.committed).hasSize(before.size() + 13).startsWith(before.toArray());
        assertThat(f.encoder.encodes - encodes).isEqualTo(3);

        // Chỉ các loại dữ liệu nền: không lịch/phiếu/chỉ định/kết quả/đơn/hóa đơn/bệnh nhân/liên kết mới.
        assertThat(newRows(f.store, before, Object.class)).allSatisfy(o -> assertThat(o).isInstanceOfAny(
                Department.class, Room.class, HealthPlan.class, Param.class, HealthPlanParam.class, User.class, Doctor.class));
        assertThat(newRows(f.store, before, Department.class)).hasSize(1);
        assertThat(newRows(f.store, before, Room.class)).hasSize(3);
        assertThat(newRows(f.store, before, HealthPlan.class)).hasSize(2);
        assertThat(newRows(f.store, before, Param.class)).hasSize(1);
        assertThat(newRows(f.store, before, HealthPlanParam.class)).hasSize(1);
        assertThat(newRows(f.store, before, User.class)).hasSize(3);
        assertThat(newRows(f.store, before, Doctor.class)).hasSize(2);

        Department second = secondDepartment(f.store);
        assertThat(second.getStatus()).isTrue();
        assertThat(second.getId()).isNotEqualTo(seedDepartment.getId());
        assertThat(second.getPhone()).hasSizeLessThanOrEqualTo(15);

        Room serviceRoom = roomByNumber(f.store, LocalSeedRunner.MW_SERVICE_ROOM_NUMBER);
        Room labRoom = roomByNumber(f.store, LocalSeedRunner.MW_LAB_ROOM_NUMBER);
        Room doctorRoom = roomByNumber(f.store, LocalSeedRunner.MW_DOCTOR_ROOM_NUMBER);
        assertThat(serviceRoom.getDepartment()).isSameAs(seedDepartment);
        assertThat(labRoom.getDepartment()).isSameAs(seedDepartment);
        assertThat(doctorRoom.getDepartment()).isSameAs(second);
        assertThat(f.store.rows(Room.class)).allSatisfy(r -> assertThat(r.getRoomNumber()).hasSizeLessThanOrEqualTo(10));
        // getRoomFromDepartment chọn phòng đầu tiên có "A": khoa seed vẫn chỉ có PKLT-A01, khoa 2 có PKLT-A02.
        assertThat(f.store.rows(Room.class)).filteredOn(r -> r.getDepartment() == seedDepartment)
                .filteredOn(r -> r.getRoomNumber().contains("A")).extracting(Room::getRoomNumber)
                .containsExactly(LocalSeedRunner.ROOM_NUMBER);
        assertThat(f.store.rows(Room.class)).filteredOn(r -> r.getDepartment() == second)
                .filteredOn(r -> r.getRoomNumber().contains("A")).extracting(Room::getRoomNumber)
                .containsExactly(LocalSeedRunner.MW_DOCTOR_ROOM_NUMBER);

        HealthPlan service = planByCode(f.store, LocalSeedRunner.MW_SERVICE_CODE);
        HealthPlan lab = planByCode(f.store, LocalSeedRunner.MW_LAB_CODE);
        assertThat(service.getType()).isEqualTo(HealthPlan.ServiceType.DICH_VU);
        assertThat(lab.getType()).isEqualTo(HealthPlan.ServiceType.XET_NGHIEM);
        for (HealthPlan h : List.of(service, lab)) {
            assertThat(h.getStatus()).isTrue();
            assertThat(h.getPrice()).isPositive();
            assertThat(HealthPlan.isExamFee(h)).isFalse();
            assertThat(h.getHealthPlanDetails()).isEmpty();
        }
        assertThat(service.getRoom()).isSameAs(serviceRoom);
        assertThat(lab.getRoom()).isSameAs(labRoom);
        assertThat(service.getHealthPlanParams()).isEmpty();

        Param param = f.store.rows(Param.class).get(0);
        assertThat(param.getName()).isEqualTo(LocalSeedRunner.MW_PARAM_NAME);
        assertThat(param.getUnit()).isNotBlank();
        // Khoảng tham chiếu phải đọc được theo cách getRangeStatus tách "thấp-cao".
        String[] bounds = param.getRange().split("-");
        assertThat(bounds).hasSize(2);
        assertThat(Double.parseDouble(bounds[0].trim())).isLessThan(Double.parseDouble(bounds[1].trim()));
        HealthPlanParam link = f.store.rows(HealthPlanParam.class).get(0);
        assertThat(link.getHealthPlan()).isSameAs(lab);
        assertThat(link.getParam()).isSameAs(param);
        assertThat(lab.getHealthPlanParams()).containsExactly(link);

        for (LocalSeedRunner.FixtureAccount account : LocalSeedRunner.FixtureAccount.values()) {
            User u = user(f.store, account.email);
            assertThat(u.getRole()).isEqualTo(account.role);
            assertThat(u.getStatus()).isTrue();
            assertThat(u.getPassword()).isNotEqualTo(f.password(account)).startsWith("$2");
            assertThat(f.encoder.delegate.matches(f.password(account), u.getPassword())).isTrue();
        }
        User patient2 = user(f.store, LocalSeedRunner.FixtureAccount.BENH_NHAN_2.email);
        assertThat(patient2.getPhone()).isEqualTo(LocalSeedRunner.MW_PATIENT_PHONE).isNotEqualTo(LocalSeedRunner.PATIENT_PHONE);
        assertThat(f.store.rows(Relationship.class)).noneMatch(r -> r.getUser() == patient2);
        assertThat(user(f.store, LocalSeedRunner.FixtureAccount.BAC_SI_2.email).getPhone()).isNull();

        Doctor doctor2 = doctorByName(f.store, LocalSeedRunner.FixtureAccount.BAC_SI_2.doctorName);
        Doctor doctor3 = doctorByName(f.store, LocalSeedRunner.FixtureAccount.BAC_SI_3.doctorName);
        assertThat(doctor2.getUser()).isSameAs(user(f.store, LocalSeedRunner.FixtureAccount.BAC_SI_2.email));
        assertThat(doctor3.getUser()).isSameAs(user(f.store, LocalSeedRunner.FixtureAccount.BAC_SI_3.email));
        assertThat(doctor2.getDepartment()).isSameAs(seedDepartment);
        assertThat(doctor3.getDepartment()).isSameAs(second);
        for (Doctor d : List.of(doctor2, doctor3)) {
            assertThat(d.getStatus()).isTrue();
            assertThat(d.getDegree()).isSameAs(seedDoctor.getDegree());
        }

        int commitAt = events.indexOf("TX COMMIT");
        int createdAt = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).contains("medical-workflow CREATED")) {
                createdAt = i;
            }
        }
        assertThat(commitAt).isGreaterThanOrEqualTo(0);
        assertThat(createdAt).isGreaterThan(commitAt);
    }

    @Test
    void medicalWorkflowRerunIsSkippedWithoutWrites() {
        Fixture f = threeStagesDone(new Fixture()).enableMedicalWorkflow();
        SeedResult created = f.runner().execute();
        List<Object> before = List.copyOf(f.store.committed);
        int persists = f.store.persists;
        int encodes = f.encoder.encodes;
        int matches = f.encoder.matches;
        events.clear();

        SeedResult again = f.runner().execute();

        assertThat(again.medicalWorkflowOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(again.medicalWorkflowIds()).isEqualTo(created.medicalWorkflowIds());
        assertThat(f.store.persists).isEqualTo(persists);
        assertThat(f.store.committed).containsExactlyElementsOf(before);
        assertThat(f.encoder.encodes).isEqualTo(encodes);
        assertThat(f.encoder.matches - matches).isEqualTo(7);
        assertThat(logs()).anyMatch(l -> l.contains("medical-workflow SKIPPED")).noneMatch(l -> l.contains("CREATED"));
    }

    @Test
    void conflictInEarlierStagesNeverReachesMedicalWorkflowStage() {
        Fixture f = threeStagesDone(new Fixture()).enableMedicalWorkflow();
        f.store.rows(Room.class).get(0).setRoomName("Ten khac");

        assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(SeedConflictException.class);

        assertThat(f.store.medicalWorkflowLookups).isEmpty();
        assertThat(f.store.rows(Param.class)).isEmpty();
        assertThat(f.store.rows(Department.class)).hasSize(1);
    }

    @TestFactory
    Stream<DynamicTest> partialOrConflictingMedicalWorkflowStateFailsClosedWithoutRepair() {
        Map<String, Consumer<Fixture>> afterCreate = new LinkedHashMap<>();
        afterCreate.put("phòng xét nghiệm chuyển sang khoa 2", f ->
                roomByNumber(f.store, LocalSeedRunner.MW_LAB_ROOM_NUMBER).setDepartment(secondDepartment(f.store)));
        afterCreate.put("dịch vụ xét nghiệm sai giá", f ->
                planByCode(f.store, LocalSeedRunner.MW_LAB_CODE).setPrice(new BigDecimal("1")));
        afterCreate.put("dịch vụ khám ngừng hoạt động", f ->
                planByCode(f.store, LocalSeedRunner.MW_SERVICE_CODE).setStatus(false));
        afterCreate.put("dịch vụ xét nghiệm mất chỉ số", f ->
                planByCode(f.store, LocalSeedRunner.MW_LAB_CODE).getHealthPlanParams().clear());
        afterCreate.put("chỉ số sai khoảng tham chiếu", f -> f.store.rows(Param.class).get(0).setRange("1-2"));
        afterCreate.put("chỉ số trùng tên", f -> {
            Param dup = new Param();
            dup.setName(LocalSeedRunner.MW_PARAM_NAME);
            f.store.preload(dup);
        });
        afterCreate.put("mật khẩu bác sĩ 2 không khớp", f ->
                f.properties.put(LocalSeedRunner.FixtureAccount.BAC_SI_2.passwordVariable, randomHex()));
        afterCreate.put("bác sĩ 2 sang khoa 2", f -> doctorByName(f.store,
                LocalSeedRunner.FixtureAccount.BAC_SI_2.doctorName).setDepartment(secondDepartment(f.store)));
        afterCreate.put("bác sĩ 3 không hoạt động", f -> doctorByName(f.store,
                LocalSeedRunner.FixtureAccount.BAC_SI_3.doctorName).setStatus(false));
        afterCreate.put("khoa 2 không hoạt động", f -> secondDepartment(f.store).setStatus(false));
        afterCreate.put("bệnh nhân 2 bị khóa", f ->
                user(f.store, LocalSeedRunner.FixtureAccount.BENH_NHAN_2.email).setStatus(false));
        afterCreate.put("bệnh nhân 2 có liên kết", f -> {
            Relationship r = new Relationship();
            r.setUser(user(f.store, LocalSeedRunner.FixtureAccount.BENH_NHAN_2.email));
            r.setPatient(f.store.rows(Patient.class).get(0));
            f.store.preload(r);
        });
        afterCreate.put("tài khoản khác trùng SĐT bệnh nhân 2", f -> {
            User other = new User();
            other.setEmail("dup2@example.invalid");
            other.setRole(User.Role.BENH_NHAN);
            other.setPhone(LocalSeedRunner.MW_PATIENT_PHONE);
            f.store.preload(other);
        });

        Stream<DynamicTest> mutated = afterCreate.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = threeStagesDone(new Fixture()).enableMedicalWorkflow();
            f.runner().execute();
            c.getValue().accept(f);
            assertFailsClosed(f);
        }));

        Map<String, Consumer<Fixture>> partial = new LinkedHashMap<>();
        partial.put("chỉ có khoa 2", f -> {
            Department d = new Department();
            d.setName(LocalSeedRunner.MW_DEPARTMENT_NAME);
            d.setPhone(LocalSeedRunner.MW_DEPARTMENT_PHONE);
            f.store.preload(d);
        });
        partial.put("chỉ có phòng PKLT-XN01", f -> {
            Room r = new Room();
            r.setRoomNumber(LocalSeedRunner.MW_LAB_ROOM_NUMBER);
            r.setRoomName(LocalSeedRunner.MW_LAB_ROOM_NAME);
            r.setDepartment(seedDepartment(f.store));
            f.store.preload(r);
        });
        partial.put("chỉ có tài khoản bacsi2", f -> {
            User u = new User();
            u.setEmail(LocalSeedRunner.FixtureAccount.BAC_SI_2.email);
            u.setRole(User.Role.BAC_SI);
            f.store.preload(u);
        });
        partial.put("chỉ có tài khoản khác dùng SĐT bệnh nhân 2", f -> {
            User u = new User();
            u.setEmail("other@example.invalid");
            u.setRole(User.Role.BENH_NHAN);
            u.setPhone(LocalSeedRunner.MW_PATIENT_PHONE);
            f.store.preload(u);
        });
        partial.put("chỉ có chỉ số trùng tên", f -> {
            Param p = new Param();
            p.setName(LocalSeedRunner.MW_PARAM_NAME);
            f.store.preload(p);
        });
        Stream<DynamicTest> partials = partial.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = threeStagesDone(new Fixture()).enableMedicalWorkflow();
            c.getValue().accept(f);
            assertFailsClosed(f);
        }));
        return Stream.concat(mutated, partials);
    }

    @TestFactory
    Stream<DynamicTest> medicalWorkflowFailureMidwayRollsBackAndNeverReportsCreated() {
        Map<String, Consumer<FakeStore>> failures = new LinkedHashMap<>();
        failures.put("flush lỗi (constraint)", s -> s.failOnFlush = true);
        failures.put("persist bác sĩ lỗi sau khi đã ghi khoa/phòng/dịch vụ/tài khoản", s -> s.failOnPersist = Doctor.class);
        failures.put("persist liên kết chỉ số lỗi", s -> s.failOnPersist = HealthPlanParam.class);
        return failures.entrySet().stream().map(c -> DynamicTest.dynamicTest(c.getKey(), () -> {
            Fixture f = threeStagesDone(new Fixture()).enableMedicalWorkflow();
            List<Object> before = List.copyOf(f.store.committed);
            int commits = f.tx.commits;
            c.getValue().accept(f.store);
            events.clear();

            assertThatThrownBy(() -> f.runner().execute()).isInstanceOf(LocalIsolationException.class)
                    .hasMessageNotContaining("giả lập");

            assertThat(f.tx.commits).isEqualTo(commits);
            assertThat(f.store.committed).containsExactlyElementsOf(before);
            assertThat(f.store.pending).isEmpty();
            assertThat(f.store.rows(Param.class)).isEmpty();
            assertThat(f.store.rows(Department.class)).hasSize(1);
            assertThat(logs()).anyMatch(l -> l.contains("FAILED"))
                    .noneMatch(l -> l.contains("CREATED") || l.contains("SKIPPED"));
        }));
    }

    @Test
    void medicalWorkflowLogsNeverContainPasswordsOrHashes() {
        Fixture f = threeStagesDone(new Fixture()).enableMedicalWorkflow();
        f.runner().execute();
        f.runner().execute();

        String all = String.join("\n", logs());
        assertThat(all).contains("medical-workflow CREATED").contains("medical-workflow SKIPPED");
        for (String raw : f.mwPasswords.values()) {
            assertThat(all).doesNotContain(raw);
        }
        assertThat(all).doesNotContain("$2").doesNotContain(LocalSeedRunner.MW_PATIENT_PHONE);
    }

    @Test
    void medicalWorkflowPasswordVariablesAreExactlyThreeAndDistinctFromSeedVariables() {
        assertThat(LocalSeedRunner.medicalWorkflowPasswordVariables()).containsExactlyInAnyOrder(
                "PK_LOCAL_SEED_BAC_SI_2_PASSWORD", "PK_LOCAL_SEED_BAC_SI_3_PASSWORD", "PK_LOCAL_SEED_BENH_NHAN_2_PASSWORD");
        assertThat(LocalSeedRunner.medicalWorkflowPasswordVariables()).doesNotContainAnyElementsOf(
                LocalSeedRunner.passwordVariables());
    }
}
