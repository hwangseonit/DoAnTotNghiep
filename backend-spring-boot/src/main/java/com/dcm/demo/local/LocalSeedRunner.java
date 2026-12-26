package com.dcm.demo.local;

import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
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
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Nạp bộ dữ liệu thử tối thiểu cho profile local: 1 loai_bang_cap, 1 khoa_bac_si, 4 nguoi_dung (bốn role),
 * 1 bac_si, 1 benh_nhan, 1 lien_ket_benh_nhan — tổng 9 bản ghi, toàn bộ là dữ liệu giả "PKLT".
 *
 * <p>Không mang annotation stereotype. Chỉ được đăng ký bởi {@link LocalProfileConfig} (profile {@code local})
 * khi {@value #SEED_FLAG}=true. Constructor chỉ lưu tham chiếu: không truy vấn, không băm mật khẩu.
 *
 * <p>Lifecycle: guard {@link LocalConfigGuard} chạy trong {@link LocalIsolationRegistryPostProcessor} (giai đoạn
 * BeanDefinitionRegistryPostProcessor); nếu guard thất bại, context không refresh và SpringApplication không gọi
 * ApplicationRunner. Ngoài ra {@link #run} tự chạy lại guard và các điều kiện riêng của seed ngay trước khi mở
 * transaction — không dựa vào cờ static nào.
 *
 * <p>Transaction: toàn bộ kiểm tra trạng thái và việc ghi nằm trong MỘT lời gọi {@link TransactionOperations#execute}
 * (cấu hình REQUIRES_NEW); lỗi ở bất kỳ bước nào → rollback toàn bộ. CREATED/SKIPPED chỉ được log sau khi
 * execute trả về, tức sau commit.
 *
 * <p>Trạng thái: chưa có đối tượng seed nào → CREATED; đủ bộ và khớp hoàn toàn (role, liên kết, mật khẩu qua
 * {@link PasswordEncoder#matches}) → SKIPPED; mọi trường hợp khác → CONFLICT (fail-closed, không tự vá).
 *
 * <p>Giai đoạn 2 — booking fixtures (1 phong_kham, 7 lich_lam_viec_bac_si, 1 dich_vu_kham): chỉ chạy trong cùng
 * transaction khi bộ gốc SKIPPED; có CREATED/SKIPPED/CONFLICT riêng. Lượt tạo bộ gốc (CREATED) không chạy giai đoạn 2
 * (NOT_RUN) — chạy lại seed để nạp booking. Không sửa bản ghi đã có của bộ gốc.
 *
 * <p>Giai đoạn 3 — mục phí nội bộ KB001 (1 dich_vu_kham): chỉ chạy trong cùng transaction khi booking SKIPPED;
 * lượt vừa tạo booking → NOT_RUN. Không sửa PKLT-DV-01 hay fixture cũ.
 *
 * <p>Giai đoạn 4 — fixture nghiệm thu MEDICAL-WORKFLOW (opt-in riêng {@value #MEDICAL_WORKFLOW_FLAG}=true, mặc định tắt):
 * khoa thứ hai, 3 phòng, 1 dịch vụ DICH_VU + 1 dịch vụ XET_NGHIEM có phòng thuộc khoa seed, 1 chỉ số đo gắn dịch vụ
 * xét nghiệm, 2 bác sĩ (cùng khoa seed / khoa thứ hai) và 1 tài khoản bệnh nhân không liên kết. Cờ tắt → không đọc
 * biến mật khẩu mới, không truy vấn gì của giai đoạn 4 (NOT_RUN). Cờ bật → chỉ chạy khi giai đoạn 1–3 đều SKIPPED trong
 * cùng transaction; nếu không → NOT_RUN. Không tạo lịch, phiếu, chỉ định, kết quả, đơn hay hóa đơn.
 *
 * <p>Mật khẩu chỉ đọc từ 4 biến môi trường PK_LOCAL_SEED_*; log không chứa mật khẩu, hash, khóa, ciphertext,
 * số điện thoại hay dump entity. Trường mã hóa của Patient được gán plaintext để CryptoConverter mã hóa một lần
 * khi flush; seeder không dùng DeterministicAead trực tiếp. Không thao tác Redis.
 */
public class LocalSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalSeedRunner.class);

    public static final String SEED_FLAG = "pk.local.seed";
    static final String DDL_AUTO_KEY = "spring.jpa.hibernate.ddl-auto";
    static final Pattern PASSWORD_FORMAT = Pattern.compile("^[0-9a-f]{64}$");

    static final String DEGREE_CODE = "PKLT-BC-01";
    static final String DEGREE_NAME = "PKLT Bang cap thu nghiem";
    static final BigDecimal DEGREE_FEE = new BigDecimal("100000");
    static final String DEPARTMENT_NAME = "PKLT Khoa thu nghiem";
    static final String DEPARTMENT_PHONE = "0900000000";
    static final String DEPARTMENT_DESCRIPTION = "Du lieu local test";
    static final String DOCTOR_NAME = "PKLT Bac si 01";
    static final String DOCTOR_POSITION = "PKLT";
    static final String PATIENT_CODE = "PKLT-BN-0001";
    static final String PATIENT_NAME = "PKLT Benh nhan 01";
    static final String PATIENT_PHONE = "0900000004";
    static final String PATIENT_ADDRESS = "PKLT dia chi gia lap";
    /** Giá trị ứng dụng dùng khi tạo bệnh nhân kèm tài khoản (PatientServiceImpl.createPatientAndAccount). */
    static final String RELATION_SELF = "BAN_THAN";

    // Giai đoạn 2 — booking fixtures (chỉ chạy khi bộ seed gốc đã SKIPPED, tức đã đủ và khớp).
    // so_phong phải chứa "A": DepartmentServiceImpl.getRoomFromDepartment ném lỗi nếu khoa không có phòng như vậy.
    static final String ROOM_NUMBER = "PKLT-A01";
    static final String ROOM_NAME = "Phòng khám Nội tổng quát (dữ liệu thử)";
    static final Schedule.Shift SCHEDULE_SHIFT = Schedule.Shift.SANG;
    static final LocalTime SCHEDULE_START = LocalTime.of(7, 0);
    static final LocalTime SCHEDULE_END = LocalTime.of(11, 30);
    static final String SERVICE_CODE = "PKLT-DV-01";
    static final String SERVICE_NAME = "Gói khám sức khỏe tổng quát (dữ liệu thử)";
    static final String SERVICE_DESCRIPTION = "Dữ liệu thử cho môi trường local, không phải dịch vụ thật";
    static final BigDecimal SERVICE_PRICE = new BigDecimal("150000");
    static final HealthPlan.ServiceType SERVICE_TYPE = HealthPlan.ServiceType.DICH_VU;

    // Giai đoạn 3 — mục phí nội bộ KB001 (chỉ chạy khi giai đoạn booking SKIPPED). Không gắn phòng, ẩn với client.
    static final String EXAM_FEE_NAME = "Phí khám bệnh";
    static final String EXAM_FEE_DESCRIPTION = "Mục phí nội bộ cho lượt khám theo bác sĩ; phí lấy theo bằng cấp (dữ liệu local)";
    static final HealthPlan.ServiceType EXAM_FEE_TYPE = HealthPlan.ServiceType.KHAC;

    // Giai đoạn 4 — fixture MEDICAL-WORKFLOW. so_phong tối đa 10 ký tự. Trong khoa seed chỉ PKLT-A01 chứa "A" để
    // getRoomFromDepartment vẫn chọn đúng phòng khám bác sĩ cũ; khoa thứ hai có PKLT-A02 cho nhánh khám bác sĩ.
    public static final String MEDICAL_WORKFLOW_FLAG = "pk.local.seed.medical-workflow";
    static final String MW_DEPARTMENT_NAME = "PKLT Khoa thu nghiem 2";
    static final String MW_DEPARTMENT_PHONE = "0900000009";
    static final String MW_DEPARTMENT_DESCRIPTION = "Du lieu local test (MEDICAL-WORKFLOW)";
    static final String MW_SERVICE_ROOM_NUMBER = "PKLT-P02";
    static final String MW_SERVICE_ROOM_NAME = "Phòng dịch vụ khoa thử nghiệm (dữ liệu thử)";
    static final String MW_LAB_ROOM_NUMBER = "PKLT-XN01";
    static final String MW_LAB_ROOM_NAME = "Phòng xét nghiệm khoa thử nghiệm (dữ liệu thử)";
    static final String MW_DOCTOR_ROOM_NUMBER = "PKLT-A02";
    static final String MW_DOCTOR_ROOM_NAME = "Phòng khám khoa thử nghiệm 2 (dữ liệu thử)";
    static final String MW_SERVICE_CODE = "PKLT-MW-DV01";
    static final String MW_SERVICE_NAME = "Dịch vụ khám theo khoa (dữ liệu thử)";
    static final BigDecimal MW_SERVICE_PRICE = new BigDecimal("120000");
    static final String MW_LAB_CODE = "PKLT-MW-XN01";
    static final String MW_LAB_NAME = "Xét nghiệm đường huyết (dữ liệu thử)";
    static final BigDecimal MW_LAB_PRICE = new BigDecimal("80000");
    static final String MW_SERVICE_DESCRIPTION = "Dữ liệu thử nghiệm thu MEDICAL-WORKFLOW, không phải dịch vụ thật";
    // completeLabOrder đọc khoảng tham chiếu dạng "thấp-cao" (số) để tính THAP/TRUNG_BINH/CAO.
    static final String MW_PARAM_NAME = "PKLT-MW Glucose (dữ liệu thử)";
    static final String MW_PARAM_UNIT = "mmol/L";
    static final String MW_PARAM_RANGE = "3.9-6.4";
    static final String MW_PARAM_METHOD = "PKLT";
    static final String MW_PATIENT_PHONE = "0900000005";

    /** Tài khoản của giai đoạn 4; bác sĩ dùng bằng cấp seed, mật khẩu đọc từ biến riêng (64 hex, khác mọi mật khẩu seed). */
    enum FixtureAccount {
        BAC_SI_2("bacsi2@pk-local.test", User.Role.BAC_SI, "PK_LOCAL_SEED_BAC_SI_2_PASSWORD", "PKLT Bac si 2", "PKLT Bac si 02"),
        BAC_SI_3("bacsi3@pk-local.test", User.Role.BAC_SI, "PK_LOCAL_SEED_BAC_SI_3_PASSWORD", "PKLT Bac si 3", "PKLT Bac si 03"),
        BENH_NHAN_2("benhnhan2@pk-local.test", User.Role.BENH_NHAN, "PK_LOCAL_SEED_BENH_NHAN_2_PASSWORD", "PKLT Benh nhan 2", null);

        final String email;
        final User.Role role;
        final String passwordVariable;
        final String displayName;
        /** Họ tên bản ghi bac_si; null với tài khoản bệnh nhân. */
        final String doctorName;

        FixtureAccount(String email, User.Role role, String passwordVariable, String displayName, String doctorName) {
            this.email = email;
            this.role = role;
            this.passwordVariable = passwordVariable;
            this.displayName = displayName;
            this.doctorName = doctorName;
        }

        static List<String> emails() {
            return Arrays.stream(values()).map(a -> a.email).toList();
        }
    }

    enum SeedAccount {
        ADMIN("admin@pk-local.test", User.Role.ADMIN, "PK_LOCAL_SEED_ADMIN_PASSWORD", "PKLT Admin"),
        LE_TAN("letan@pk-local.test", User.Role.LE_TAN, "PK_LOCAL_SEED_LE_TAN_PASSWORD", "PKLT Le tan"),
        BAC_SI("bacsi@pk-local.test", User.Role.BAC_SI, "PK_LOCAL_SEED_BAC_SI_PASSWORD", "PKLT Bac si"),
        BENH_NHAN("benhnhan@pk-local.test", User.Role.BENH_NHAN, "PK_LOCAL_SEED_BENH_NHAN_PASSWORD", "PKLT Benh nhan");

        final String email;
        final User.Role role;
        final String passwordVariable;
        final String displayName;

        SeedAccount(String email, User.Role role, String passwordVariable, String displayName) {
            this.email = email;
            this.role = role;
            this.passwordVariable = passwordVariable;
            this.displayName = displayName;
        }

        static List<String> emails() {
            return Arrays.stream(values()).map(a -> a.email).toList();
        }
    }

    /** NOT_RUN: giai đoạn không chạy vì giai đoạn trước vừa được tạo trong lượt này. */
    enum Outcome { CREATED, SKIPPED, NOT_RUN }

    /**
     * Kết quả sau commit: chỉ nhãn bảng/email giả và ID. outcome/ids là bộ seed gốc; booking* là giai đoạn 2;
     * examFee* là giai đoạn 3 (KB001); medicalWorkflow* là giai đoạn 4 (opt-in).
     */
    record SeedResult(Outcome outcome, Map<String, Integer> ids, Outcome bookingOutcome, Map<String, Integer> bookingIds,
                      Outcome examFeeOutcome, Map<String, Integer> examFeeIds,
                      Outcome medicalWorkflowOutcome, Map<String, Integer> medicalWorkflowIds) {
    }

    private record BookingResult(Outcome outcome, Map<String, Integer> ids) {
    }

    private static final BookingResult NOT_RUN = new BookingResult(Outcome.NOT_RUN, Map.of());

    private final ConfigurableEnvironment environment;
    private final TransactionOperations transactions;
    private final SeedStore store;
    private final PasswordEncoder passwordEncoder;

    public LocalSeedRunner(Environment environment, TransactionOperations transactions, SeedStore store,
                           PasswordEncoder passwordEncoder) {
        if (!(environment instanceof ConfigurableEnvironment configurable)) {
            throw new LocalIsolationException("Environment không phải ConfigurableEnvironment; không thể kiểm tra cấu hình seed");
        }
        this.environment = configurable;
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.store = Objects.requireNonNull(store, "store");
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder");
    }

    PasswordEncoder passwordEncoder() {
        return passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        execute();
    }

    SeedResult execute() {
        Map<SeedAccount, String> passwords = checkPreconditions();
        Map<FixtureAccount, String> fixturePasswords;
        try {
            fixturePasswords = checkMedicalWorkflowPreconditions(passwords);
        } catch (RuntimeException e) {
            passwords.clear();
            throw e;
        }
        SeedResult result;
        try {
            result = transactions.execute(status -> seedInTransaction(passwords, fixturePasswords));
        } catch (SeedConflictException e) {
            log.error("[pk-local seed] CONFLICT, đã rollback, không ghi gì: {}", e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            // Không nối message/cause: có thể chứa giá trị cột.
            log.error("[pk-local seed] FAILED, transaction rollback ({})", e.getClass().getSimpleName());
            throw new LocalIsolationException("seed thất bại; transaction đã rollback");
        } finally {
            passwords.clear();
            fixturePasswords.clear();
        }
        if (result == null) {
            throw new LocalIsolationException("seed không trả kết quả");
        }
        log.info("[pk-local seed] {} (sau commit): {}", result.outcome(), result.ids());
        log.info("[pk-local seed] booking {} (sau commit): {}", result.bookingOutcome(), result.bookingIds());
        log.info("[pk-local seed] exam-fee {} (sau commit): {}", result.examFeeOutcome(), result.examFeeIds());
        log.info("[pk-local seed] medical-workflow {} (sau commit): {}", result.medicalWorkflowOutcome(),
                result.medicalWorkflowIds());
        return result;
    }

    /**
     * Cờ giai đoạn 4: vắng/"false" → tắt (map rỗng, không đọc biến mật khẩu mới); "true" → bắt buộc đủ 3 mật khẩu
     * 64 hex, khác nhau và khác bốn mật khẩu seed; giá trị khác → từ chối. Chạy trước transaction, không chạm store/encoder.
     */
    Map<FixtureAccount, String> checkMedicalWorkflowPreconditions(Map<SeedAccount, String> seedPasswords) {
        Map<FixtureAccount, String> passwords = new EnumMap<>(FixtureAccount.class);
        String flag = trimmed(MEDICAL_WORKFLOW_FLAG);
        if (flag == null || "false".equals(flag)) {
            return passwords;
        }
        if (!"true".equals(flag)) {
            throw new LocalIsolationException("seed: " + MEDICAL_WORKFLOW_FLAG + " chỉ được là true hoặc false");
        }
        for (FixtureAccount account : FixtureAccount.values()) {
            String value = trimmed(account.passwordVariable);
            if (value == null || value.contains("${") || !PASSWORD_FORMAT.matcher(value).matches()) {
                passwords.clear();
                throw new LocalIsolationException("seed: " + account.passwordVariable + " thiếu hoặc không hợp lệ");
            }
            passwords.put(account, value);
        }
        Set<String> all = new HashSet<>(seedPasswords.values());
        all.addAll(passwords.values());
        if (all.size() != seedPasswords.size() + passwords.size()) {
            passwords.clear();
            throw new LocalIsolationException("seed: mật khẩu fixture MEDICAL-WORKFLOW phải khác nhau và khác mật khẩu seed");
        }
        return passwords;
    }

    /** Mọi điều kiện chạy trước khi mở transaction hoặc chạm vào store/encoder. */
    Map<SeedAccount, String> checkPreconditions() {
        String[] active = environment.getActiveProfiles();
        if (active.length != 1 || !LocalConfigGuard.PROFILE.equals(active[0])) {
            throw new LocalIsolationException("seed: active profiles phải đúng [local]");
        }
        LocalConfigGuard.validateEnvironment(environment);
        Arrays.fill(LocalDaeadFactory.decodeKey(environment), (byte) 0);
        if (!"true".equals(trimmed(SEED_FLAG))) {
            throw new LocalIsolationException("seed: " + SEED_FLAG + " phải là true");
        }
        if (!"validate".equals(trimmed(DDL_AUTO_KEY))) {
            throw new LocalIsolationException("seed: " + DDL_AUTO_KEY + " phải là validate");
        }
        if (!"false".equals(trimmed(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY))) {
            throw new LocalIsolationException("seed: " + LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY + " phải là false");
        }
        Map<SeedAccount, String> passwords = new EnumMap<>(SeedAccount.class);
        for (SeedAccount account : SeedAccount.values()) {
            String value = trimmed(account.passwordVariable);
            if (value == null || value.contains("${") || !PASSWORD_FORMAT.matcher(value).matches()) {
                passwords.clear();
                throw new LocalIsolationException("seed: " + account.passwordVariable + " thiếu hoặc không hợp lệ");
            }
            passwords.put(account, value);
        }
        if (new HashSet<>(passwords.values()).size() != passwords.size()) {
            passwords.clear();
            throw new LocalIsolationException("seed: bốn mật khẩu seed phải khác nhau");
        }
        return passwords;
    }

    private String trimmed(String key) {
        try {
            String value = environment.getProperty(key);
            return value == null ? null : value.trim();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private SeedResult seedInTransaction(Map<SeedAccount, String> passwords, Map<FixtureAccount, String> fixturePasswords) {
        Snapshot snapshot = snapshot();
        if (snapshot.isEmpty()) {
            return create(passwords);
        }
        // Bộ gốc phải đủ và khớp hoàn toàn (nếu không: CONFLICT, rollback) rồi mới xét giai đoạn booking.
        VerifiedSeed verified = verifyComplete(snapshot, passwords);
        BookingResult booking = seedBooking(verified.doctor(), verified.department());
        // Giai đoạn 3 chỉ xét khi booking đã đủ và khớp từ trước (SKIPPED); lượt vừa tạo booking → NOT_RUN.
        BookingResult examFee = booking.outcome() == Outcome.SKIPPED ? seedExamFee() : NOT_RUN;
        // Giai đoạn 4: chỉ khi được bật (map khác rỗng) và giai đoạn 1–3 đều SKIPPED trong lượt này.
        BookingResult medicalWorkflow = !fixturePasswords.isEmpty() && examFee.outcome() == Outcome.SKIPPED
                ? seedMedicalWorkflow(verified, fixturePasswords) : NOT_RUN;
        return new SeedResult(Outcome.SKIPPED, verified.ids(), booking.outcome(), booking.ids(),
                examFee.outcome(), examFee.ids(), medicalWorkflow.outcome(), medicalWorkflow.ids());
    }

    private record Snapshot(List<User> users, List<User> usersWithPatientPhone, List<Patient> patientsByCode,
                            List<Patient> patientsByPhone, List<Degree> degrees, List<Department> departments,
                            List<Doctor> doctorsByName) {
        boolean isEmpty() {
            return users.isEmpty() && usersWithPatientPhone.isEmpty() && patientsByCode.isEmpty()
                    && patientsByPhone.isEmpty() && degrees.isEmpty() && departments.isEmpty() && doctorsByName.isEmpty();
        }
    }

    private Snapshot snapshot() {
        return new Snapshot(
                store.findUsersByEmails(SeedAccount.emails()),
                store.findUsersByPhone(PATIENT_PHONE),
                store.findPatientsByCode(PATIENT_CODE),
                store.findPatientsByPhone(PATIENT_PHONE),
                store.findDegreesByCode(DEGREE_CODE),
                store.findDepartmentsByName(DEPARTMENT_NAME),
                store.findDoctorsByFullName(DOCTOR_NAME));
    }

    private SeedResult create(Map<SeedAccount, String> passwords) {
        Degree degree = new Degree();
        degree.setDegreeName(DEGREE_NAME);
        degree.setExaminationFee(DEGREE_FEE);
        degree.setCode(DEGREE_CODE);
        store.persist(degree);

        Department department = new Department();
        department.setName(DEPARTMENT_NAME);
        department.setPhone(DEPARTMENT_PHONE);
        department.setDescription(DEPARTMENT_DESCRIPTION);
        department.setStatus(true);
        store.persist(department);

        Map<SeedAccount, User> users = new EnumMap<>(SeedAccount.class);
        for (SeedAccount account : SeedAccount.values()) {
            User user = new User();
            user.setEmail(account.email);
            user.setName(account.displayName);
            user.setPassword(passwordEncoder.encode(passwords.get(account)));
            user.setRole(account.role);
            user.setStatus(true);
            if (account == SeedAccount.BENH_NHAN) {
                user.setPhone(PATIENT_PHONE);
            }
            store.persist(user);
            users.put(account, user);
        }

        Doctor doctor = new Doctor();
        doctor.setUser(users.get(SeedAccount.BAC_SI));
        doctor.setFullName(DOCTOR_NAME);
        doctor.setPosition(DOCTOR_POSITION);
        doctor.setExp(1);
        doctor.setStatus(true);
        doctor.setDepartment(department);
        doctor.setDegree(degree);
        store.persist(doctor);

        // Plaintext: CryptoConverter mã hóa một lần khi flush.
        Patient patient = new Patient();
        patient.setCode(PATIENT_CODE);
        patient.setFullName(PATIENT_NAME);
        patient.setPhone(PATIENT_PHONE);
        patient.setAddress(PATIENT_ADDRESS);
        store.persist(patient);

        Relationship relationship = new Relationship();
        relationship.setUser(users.get(SeedAccount.BENH_NHAN));
        relationship.setPatient(patient);
        relationship.setRelational(RELATION_SELF);
        relationship.setVerified(true);
        patient.getRelationships().add(relationship);
        store.persist(relationship);

        store.flush();
        return new SeedResult(Outcome.CREATED, ids(degree, department, users, doctor, patient, relationship),
                Outcome.NOT_RUN, Map.of(), Outcome.NOT_RUN, Map.of(), Outcome.NOT_RUN, Map.of());
    }

    private record VerifiedSeed(Map<String, Integer> ids, Doctor doctor, Department department) {
    }

    private VerifiedSeed verifyComplete(Snapshot s, Map<SeedAccount, String> passwords) {
        Map<SeedAccount, User> users = new EnumMap<>(SeedAccount.class);
        if (s.users().size() != SeedAccount.values().length) {
            throw conflict("số tài khoản seed là " + s.users().size() + ", cần đúng 4");
        }
        for (SeedAccount account : SeedAccount.values()) {
            List<User> matches = s.users().stream().filter(u -> account.email.equals(u.getEmail())).toList();
            if (matches.size() != 1) {
                throw conflict("thiếu hoặc trùng tài khoản " + account.email);
            }
            User user = matches.get(0);
            if (user.getRole() != account.role) {
                throw conflict("tài khoản " + account.email + " sai role");
            }
            if (!Boolean.TRUE.equals(user.getStatus())) {
                throw conflict("tài khoản " + account.email + " không ở trạng thái hoạt động");
            }
            String stored = user.getPassword();
            if (stored == null || !passwordEncoder.matches(passwords.get(account), stored)) {
                throw conflict("mật khẩu tài khoản " + account.email + " không khớp seed.local.env");
            }
            users.put(account, user);
        }
        User patientUser = users.get(SeedAccount.BENH_NHAN);
        User doctorUser = users.get(SeedAccount.BAC_SI);
        if (s.usersWithPatientPhone().size() != 1 || !sameId(s.usersWithPatientPhone().get(0).getId(), patientUser.getId())) {
            throw conflict("số điện thoại bệnh nhân seed không thuộc duy nhất tài khoản benhnhan@pk-local.test");
        }

        if (s.degrees().size() != 1) {
            throw conflict("cần đúng 1 loai_bang_cap seed, tìm thấy " + s.degrees().size());
        }
        Degree degree = s.degrees().get(0);
        if (!DEGREE_NAME.equals(degree.getDegreeName()) || degree.getExaminationFee() == null
                || degree.getExaminationFee().compareTo(DEGREE_FEE) != 0) {
            throw conflict("loai_bang_cap seed sai dữ liệu");
        }
        if (s.departments().size() != 1) {
            throw conflict("cần đúng 1 khoa_bac_si seed, tìm thấy " + s.departments().size());
        }
        Department department = s.departments().get(0);

        List<Doctor> doctorsOfUser = store.findDoctorsByUser(doctorUser);
        if (doctorsOfUser.size() != 1 || s.doctorsByName().size() != 1
                || !sameId(doctorsOfUser.get(0).getId(), s.doctorsByName().get(0).getId())) {
            throw conflict("bac_si seed thiếu, trùng hoặc không gắn đúng tài khoản bacsi@pk-local.test");
        }
        Doctor doctor = doctorsOfUser.get(0);
        if (doctor.getDepartment() == null || !sameId(doctor.getDepartment().getId(), department.getId())
                || doctor.getDegree() == null || !sameId(doctor.getDegree().getDegreeId(), degree.getDegreeId())) {
            throw conflict("bac_si seed không liên kết đúng khoa/bằng cấp seed");
        }

        if (s.patientsByCode().size() != 1 || s.patientsByPhone().size() != 1
                || !sameId(s.patientsByCode().get(0).getId(), s.patientsByPhone().get(0).getId())) {
            throw conflict("benh_nhan seed thiếu, trùng hoặc mã/số điện thoại không cùng một bản ghi");
        }
        Patient patient = s.patientsByCode().get(0);
        if (!PATIENT_NAME.equals(patient.getFullName())) {
            throw conflict("benh_nhan seed sai dữ liệu đã giải mã");
        }

        List<Relationship> relationships = store.findRelationshipsByUserOrPatient(patientUser, patient);
        if (relationships.size() != 1) {
            throw conflict("cần đúng 1 lien_ket_benh_nhan cho bộ seed, tìm thấy " + relationships.size());
        }
        Relationship relationship = relationships.get(0);
        if (relationship.getUser() == null || !sameId(relationship.getUser().getId(), patientUser.getId())
                || relationship.getPatient() == null || !sameId(relationship.getPatient().getId(), patient.getId())
                || !RELATION_SELF.equals(relationship.getRelational()) || !Boolean.TRUE.equals(relationship.getVerified())) {
            throw conflict("lien_ket_benh_nhan seed không liên kết đúng tài khoản và bệnh nhân");
        }
        return new VerifiedSeed(ids(degree, department, users, doctor, patient, relationship), doctor, department);
    }

    // ---------------------------------------------------------------- giai đoạn 2: booking fixtures

    /**
     * Phòng PKLT-A01 thuộc khoa seed, 7 lịch ca sáng (mỗi thứ 1 dòng) cho bác sĩ seed, gói PKLT-DV-01.
     * Bác sĩ/khoa là bản ghi đã được verifyComplete xác minh (theo khóa tự nhiên và liên kết), không tìm lại theo ID.
     * Chưa có gì → CREATED; đủ và khớp → SKIPPED; mọi trạng thái khác → CONFLICT (không tự vá, không sửa bản ghi có sẵn).
     */
    private BookingResult seedBooking(Doctor doctor, Department department) {
        List<Room> rooms = store.findRoomsByNumber(ROOM_NUMBER);
        List<Schedule> schedules = store.findSchedulesByDoctor(doctor);
        List<HealthPlan> services = store.findHealthPlansByCode(SERVICE_CODE);

        if (rooms.isEmpty() && schedules.isEmpty() && services.isEmpty()) {
            Room room = new Room();
            room.setRoomNumber(ROOM_NUMBER);
            room.setRoomName(ROOM_NAME);
            room.setDepartment(department);
            store.persist(room);

            Map<String, Integer> created = new LinkedHashMap<>();
            List<Schedule> newSchedules = new java.util.ArrayList<>();
            for (DayOfWeek day : DayOfWeek.values()) {
                Schedule schedule = new Schedule();
                schedule.setDoctor(doctor);
                schedule.setDepartmentId(department.getId());
                schedule.setDay(day);
                schedule.setShift(SCHEDULE_SHIFT);
                schedule.setStartTime(SCHEDULE_START);
                schedule.setEndTime(SCHEDULE_END);
                store.persist(schedule);
                newSchedules.add(schedule);
            }

            HealthPlan service = new HealthPlan();
            service.setCode(SERVICE_CODE);
            service.setName(SERVICE_NAME);
            service.setDescription(SERVICE_DESCRIPTION);
            service.setType(SERVICE_TYPE);
            service.setPrice(SERVICE_PRICE);
            service.setStatus(true);
            service.setRoom(null);
            store.persist(service);

            store.flush();
            created.put("phong_kham " + ROOM_NUMBER, room.getRoomId());
            for (Schedule schedule : newSchedules) {
                created.put("lich_lam_viec_bac_si " + schedule.getDay(), schedule.getId());
            }
            created.put("dich_vu_kham " + SERVICE_CODE, service.getId());
            return new BookingResult(Outcome.CREATED, created);
        }
        return verifyBooking(rooms, schedules, services, doctor, department);
    }

    private BookingResult verifyBooking(List<Room> rooms, List<Schedule> schedules, List<HealthPlan> services,
                                        Doctor doctor, Department department) {
        if (rooms.size() != 1) {
            throw conflict("booking: cần đúng 1 phòng " + ROOM_NUMBER + ", tìm thấy " + rooms.size());
        }
        Room room = rooms.get(0);
        if (!ROOM_NAME.equals(room.getRoomName()) || room.getDepartment() == null
                || !sameId(room.getDepartment().getId(), department.getId())) {
            throw conflict("booking: phòng " + ROOM_NUMBER + " sai tên hoặc không thuộc khoa seed");
        }

        if (schedules.size() != DayOfWeek.values().length) {
            throw conflict("booking: bác sĩ seed cần đúng 7 lịch làm việc, tìm thấy " + schedules.size());
        }
        Set<DayOfWeek> days = new HashSet<>();
        for (Schedule schedule : schedules) {
            if (schedule.getDoctor() == null || !sameId(schedule.getDoctor().getId(), doctor.getId())
                    || !sameId(schedule.getDepartmentId(), department.getId())
                    || schedule.getShift() != SCHEDULE_SHIFT
                    || !SCHEDULE_START.equals(schedule.getStartTime()) || !SCHEDULE_END.equals(schedule.getEndTime())
                    || schedule.getDay() == null || !days.add(schedule.getDay())) {
                throw conflict("booking: lịch làm việc của bác sĩ seed không khớp bộ fixtures (ca/giờ/khoa/thứ)");
            }
        }

        if (services.size() != 1) {
            throw conflict("booking: cần đúng 1 dịch vụ " + SERVICE_CODE + ", tìm thấy " + services.size());
        }
        HealthPlan service = services.get(0);
        if (!SERVICE_NAME.equals(service.getName()) || service.getType() != SERVICE_TYPE
                || service.getPrice() == null || service.getPrice().compareTo(SERVICE_PRICE) != 0
                || !Boolean.TRUE.equals(service.getStatus()) || service.getRoom() != null) {
            throw conflict("booking: dịch vụ " + SERVICE_CODE + " sai dữ liệu");
        }

        Map<String, Integer> ids = new LinkedHashMap<>();
        ids.put("phong_kham " + ROOM_NUMBER, room.getRoomId());
        schedules.stream()
                .sorted(java.util.Comparator.comparing(Schedule::getDay))
                .forEach(schedule -> ids.put("lich_lam_viec_bac_si " + schedule.getDay(), schedule.getId()));
        ids.put("dich_vu_kham " + SERVICE_CODE, service.getId());
        return new BookingResult(Outcome.SKIPPED, ids);
    }

    // ---------------------------------------------------------------- giai đoạn 3: mục phí nội bộ KB001

    /**
     * Một dich_vu_kham mã KB001: loại KHAC, giá 0, status=false, không phòng, không thành phần/chỉ số/gói chứa nó.
     * ID do AUTO_INCREMENT cấp; không đụng PKLT-DV-01 hay bản ghi nào khác. Chưa có → CREATED; đúng hợp đồng →
     * SKIPPED; khác → CONFLICT (không tự sửa).
     */
    private BookingResult seedExamFee() {
        List<HealthPlan> found = store.findHealthPlansByCode(HealthPlan.EXAM_FEE_CODE);
        if (found.isEmpty()) {
            HealthPlan examFee = new HealthPlan();
            examFee.setCode(HealthPlan.EXAM_FEE_CODE);
            examFee.setName(EXAM_FEE_NAME);
            examFee.setDescription(EXAM_FEE_DESCRIPTION);
            examFee.setType(EXAM_FEE_TYPE);
            examFee.setPrice(BigDecimal.ZERO);
            examFee.setStatus(false);
            examFee.setRoom(null);
            store.persist(examFee);
            store.flush();
            return new BookingResult(Outcome.CREATED, Map.of("dich_vu_kham " + HealthPlan.EXAM_FEE_CODE, examFee.getId()));
        }
        if (found.size() != 1) {
            throw conflict("exam-fee: cần đúng 1 dịch vụ " + HealthPlan.EXAM_FEE_CODE + ", tìm thấy " + found.size());
        }
        HealthPlan examFee = found.get(0);
        if (!HealthPlan.EXAM_FEE_CODE.equals(examFee.getCode()) || !EXAM_FEE_NAME.equals(examFee.getName())
                || !EXAM_FEE_DESCRIPTION.equals(examFee.getDescription()) || examFee.getType() != EXAM_FEE_TYPE
                || examFee.getPrice() == null || examFee.getPrice().signum() != 0
                || !Boolean.FALSE.equals(examFee.getStatus()) || examFee.getRoom() != null) {
            throw conflict("exam-fee: dịch vụ " + HealthPlan.EXAM_FEE_CODE + " sai dữ liệu");
        }
        if (!isEmpty(examFee.getHealthPlanDetails()) || !isEmpty(examFee.getBelongHealthPlan())
                || !isEmpty(examFee.getHealthPlanParams())) {
            throw conflict("exam-fee: dịch vụ " + HealthPlan.EXAM_FEE_CODE + " có thành phần, chỉ số hoặc thuộc gói khám");
        }
        return new BookingResult(Outcome.SKIPPED, Map.of("dich_vu_kham " + HealthPlan.EXAM_FEE_CODE, examFee.getId()));
    }

    private static boolean isEmpty(Collection<?> values) {
        return values == null || values.isEmpty();
    }

    // ---------------------------------------------------------------- giai đoạn 4: fixture MEDICAL-WORKFLOW (opt-in)

    private record MwSnapshot(List<Department> departments, List<Room> serviceRooms, List<Room> labRooms,
                              List<Room> doctorRooms, List<HealthPlan> services, List<HealthPlan> labs, List<Param> params,
                              List<User> users, List<User> usersWithPatientPhone, List<Doctor> doctors2,
                              List<Doctor> doctors3) {
        boolean isEmpty() {
            return departments.isEmpty() && serviceRooms.isEmpty() && labRooms.isEmpty() && doctorRooms.isEmpty()
                    && services.isEmpty() && labs.isEmpty() && params.isEmpty() && users.isEmpty()
                    && usersWithPatientPhone.isEmpty() && doctors2.isEmpty() && doctors3.isEmpty();
        }
    }

    /**
     * Bác sĩ/khoa/bằng cấp seed là bản ghi đã được verifyComplete xác minh. Chưa có gì → CREATED; đủ và khớp → SKIPPED;
     * mọi trạng thái khác (dở dang, sai dữ liệu, trùng) → CONFLICT, rollback; không sửa bản ghi có sẵn.
     */
    private BookingResult seedMedicalWorkflow(VerifiedSeed seed, Map<FixtureAccount, String> passwords) {
        MwSnapshot s = new MwSnapshot(
                store.findDepartmentsByName(MW_DEPARTMENT_NAME),
                store.findRoomsByNumber(MW_SERVICE_ROOM_NUMBER),
                store.findRoomsByNumber(MW_LAB_ROOM_NUMBER),
                store.findRoomsByNumber(MW_DOCTOR_ROOM_NUMBER),
                store.findHealthPlansByCode(MW_SERVICE_CODE),
                store.findHealthPlansByCode(MW_LAB_CODE),
                store.findParamsByName(MW_PARAM_NAME),
                store.findUsersByEmails(FixtureAccount.emails()),
                store.findUsersByPhone(MW_PATIENT_PHONE),
                store.findDoctorsByFullName(FixtureAccount.BAC_SI_2.doctorName),
                store.findDoctorsByFullName(FixtureAccount.BAC_SI_3.doctorName));
        Department seedDepartment = seed.department();
        Degree degree = seed.doctor().getDegree();
        if (s.isEmpty()) {
            return createMedicalWorkflow(seedDepartment, degree, passwords);
        }
        return verifyMedicalWorkflow(s, seedDepartment, degree, passwords);
    }

    private BookingResult createMedicalWorkflow(Department seedDepartment, Degree degree,
                                                Map<FixtureAccount, String> passwords) {
        Department second = new Department();
        second.setName(MW_DEPARTMENT_NAME);
        second.setPhone(MW_DEPARTMENT_PHONE);
        second.setDescription(MW_DEPARTMENT_DESCRIPTION);
        second.setStatus(true);
        store.persist(second);

        Room serviceRoom = room(MW_SERVICE_ROOM_NUMBER, MW_SERVICE_ROOM_NAME, seedDepartment);
        Room labRoom = room(MW_LAB_ROOM_NUMBER, MW_LAB_ROOM_NAME, seedDepartment);
        Room doctorRoom = room(MW_DOCTOR_ROOM_NUMBER, MW_DOCTOR_ROOM_NAME, second);

        HealthPlan service = service(MW_SERVICE_CODE, MW_SERVICE_NAME, HealthPlan.ServiceType.DICH_VU, MW_SERVICE_PRICE, serviceRoom);
        HealthPlan lab = service(MW_LAB_CODE, MW_LAB_NAME, HealthPlan.ServiceType.XET_NGHIEM, MW_LAB_PRICE, labRoom);

        Param param = new Param();
        param.setName(MW_PARAM_NAME);
        param.setUnit(MW_PARAM_UNIT);
        param.setRange(MW_PARAM_RANGE);
        param.setMethod(MW_PARAM_METHOD);
        store.persist(param);
        HealthPlanParam link = new HealthPlanParam();
        link.setHealthPlan(lab);
        link.setParam(param);
        lab.getHealthPlanParams().add(link);
        store.persist(link);

        Map<FixtureAccount, User> users = new EnumMap<>(FixtureAccount.class);
        for (FixtureAccount account : FixtureAccount.values()) {
            User user = new User();
            user.setEmail(account.email);
            user.setName(account.displayName);
            user.setPassword(passwordEncoder.encode(passwords.get(account)));
            user.setRole(account.role);
            user.setStatus(true);
            if (account == FixtureAccount.BENH_NHAN_2) {
                user.setPhone(MW_PATIENT_PHONE);
            }
            store.persist(user);
            users.put(account, user);
        }
        Doctor doctor2 = doctor(users.get(FixtureAccount.BAC_SI_2), FixtureAccount.BAC_SI_2.doctorName, seedDepartment, degree);
        Doctor doctor3 = doctor(users.get(FixtureAccount.BAC_SI_3), FixtureAccount.BAC_SI_3.doctorName, second, degree);

        store.flush();
        return new BookingResult(Outcome.CREATED, mwIds(second, serviceRoom, labRoom, doctorRoom, service, lab, param,
                link, users, doctor2, doctor3));
    }

    private Room room(String number, String name, Department department) {
        Room room = new Room();
        room.setRoomNumber(number);
        room.setRoomName(name);
        room.setDepartment(department);
        store.persist(room);
        return room;
    }

    private HealthPlan service(String code, String name, HealthPlan.ServiceType type, BigDecimal price, Room room) {
        HealthPlan service = new HealthPlan();
        service.setCode(code);
        service.setName(name);
        service.setDescription(MW_SERVICE_DESCRIPTION);
        service.setType(type);
        service.setPrice(price);
        service.setStatus(true);
        service.setRoom(room);
        store.persist(service);
        return service;
    }

    private Doctor doctor(User user, String name, Department department, Degree degree) {
        Doctor doctor = new Doctor();
        doctor.setUser(user);
        doctor.setFullName(name);
        doctor.setPosition(DOCTOR_POSITION);
        doctor.setExp(1);
        doctor.setStatus(true);
        doctor.setDepartment(department);
        doctor.setDegree(degree);
        store.persist(doctor);
        return doctor;
    }

    private BookingResult verifyMedicalWorkflow(MwSnapshot s, Department seedDepartment, Degree degree,
                                                Map<FixtureAccount, String> passwords) {
        if (s.departments().size() != 1) {
            throw conflict("medical-workflow: cần đúng 1 khoa " + MW_DEPARTMENT_NAME + ", tìm thấy " + s.departments().size());
        }
        Department second = s.departments().get(0);
        if (!MW_DEPARTMENT_PHONE.equals(second.getPhone()) || !MW_DEPARTMENT_DESCRIPTION.equals(second.getDescription())
                || !Boolean.TRUE.equals(second.getStatus()) || sameId(second.getId(), seedDepartment.getId())) {
            throw conflict("medical-workflow: khoa " + MW_DEPARTMENT_NAME + " sai dữ liệu");
        }
        Room serviceRoom = verifyRoom(s.serviceRooms(), MW_SERVICE_ROOM_NUMBER, MW_SERVICE_ROOM_NAME, seedDepartment);
        Room labRoom = verifyRoom(s.labRooms(), MW_LAB_ROOM_NUMBER, MW_LAB_ROOM_NAME, seedDepartment);
        Room doctorRoom = verifyRoom(s.doctorRooms(), MW_DOCTOR_ROOM_NUMBER, MW_DOCTOR_ROOM_NAME, second);

        HealthPlan service = verifyService(s.services(), MW_SERVICE_CODE, MW_SERVICE_NAME, HealthPlan.ServiceType.DICH_VU,
                MW_SERVICE_PRICE, serviceRoom);
        HealthPlan lab = verifyService(s.labs(), MW_LAB_CODE, MW_LAB_NAME, HealthPlan.ServiceType.XET_NGHIEM,
                MW_LAB_PRICE, labRoom);
        if (!isEmpty(service.getHealthPlanParams())) {
            throw conflict("medical-workflow: dịch vụ " + MW_SERVICE_CODE + " không được có chỉ số");
        }
        if (s.params().size() != 1) {
            throw conflict("medical-workflow: cần đúng 1 chỉ số " + MW_PARAM_NAME + ", tìm thấy " + s.params().size());
        }
        Param param = s.params().get(0);
        if (!MW_PARAM_UNIT.equals(param.getUnit()) || !MW_PARAM_RANGE.equals(param.getRange())
                || !MW_PARAM_METHOD.equals(param.getMethod())) {
            throw conflict("medical-workflow: chỉ số " + MW_PARAM_NAME + " sai dữ liệu");
        }
        List<HealthPlanParam> links = lab.getHealthPlanParams();
        if (links == null || links.size() != 1 || links.get(0).getParam() == null
                || !sameId(links.get(0).getParam().getId(), param.getId())) {
            throw conflict("medical-workflow: dịch vụ " + MW_LAB_CODE + " phải gắn đúng 1 chỉ số " + MW_PARAM_NAME);
        }

        if (s.users().size() != FixtureAccount.values().length) {
            throw conflict("medical-workflow: số tài khoản fixture là " + s.users().size() + ", cần đúng 3");
        }
        Map<FixtureAccount, User> users = new EnumMap<>(FixtureAccount.class);
        for (FixtureAccount account : FixtureAccount.values()) {
            List<User> matches = s.users().stream().filter(u -> account.email.equals(u.getEmail())).toList();
            if (matches.size() != 1) {
                throw conflict("medical-workflow: thiếu hoặc trùng tài khoản " + account.email);
            }
            User user = matches.get(0);
            if (user.getRole() != account.role || !Boolean.TRUE.equals(user.getStatus())) {
                throw conflict("medical-workflow: tài khoản " + account.email + " sai role hoặc không hoạt động");
            }
            String stored = user.getPassword();
            if (stored == null || !passwordEncoder.matches(passwords.get(account), stored)) {
                throw conflict("medical-workflow: mật khẩu tài khoản " + account.email + " không khớp seed.local.env");
            }
            users.put(account, user);
        }
        User patientUser = users.get(FixtureAccount.BENH_NHAN_2);
        if (s.usersWithPatientPhone().size() != 1 || !sameId(s.usersWithPatientPhone().get(0).getId(), patientUser.getId())) {
            throw conflict("medical-workflow: số điện thoại fixture không thuộc duy nhất tài khoản " + FixtureAccount.BENH_NHAN_2.email);
        }
        if (!store.findRelationshipsByUser(patientUser).isEmpty() || !store.findDoctorsByUser(patientUser).isEmpty()) {
            throw conflict("medical-workflow: tài khoản " + FixtureAccount.BENH_NHAN_2.email + " phải không có liên kết bệnh nhân/bác sĩ");
        }
        Doctor doctor2 = verifyDoctor(users.get(FixtureAccount.BAC_SI_2), s.doctors2(), seedDepartment, degree);
        Doctor doctor3 = verifyDoctor(users.get(FixtureAccount.BAC_SI_3), s.doctors3(), second, degree);
        return new BookingResult(Outcome.SKIPPED, mwIds(second, serviceRoom, labRoom, doctorRoom, service, lab, param,
                links.get(0), users, doctor2, doctor3));
    }

    private Room verifyRoom(List<Room> rooms, String number, String name, Department department) {
        if (rooms.size() != 1) {
            throw conflict("medical-workflow: cần đúng 1 phòng " + number + ", tìm thấy " + rooms.size());
        }
        Room room = rooms.get(0);
        if (!name.equals(room.getRoomName()) || room.getDepartment() == null
                || !sameId(room.getDepartment().getId(), department.getId())) {
            throw conflict("medical-workflow: phòng " + number + " sai tên hoặc không thuộc đúng khoa");
        }
        return room;
    }

    private HealthPlan verifyService(List<HealthPlan> services, String code, String name, HealthPlan.ServiceType type,
                                     BigDecimal price, Room room) {
        if (services.size() != 1) {
            throw conflict("medical-workflow: cần đúng 1 dịch vụ " + code + ", tìm thấy " + services.size());
        }
        HealthPlan service = services.get(0);
        if (!name.equals(service.getName()) || !MW_SERVICE_DESCRIPTION.equals(service.getDescription())
                || service.getType() != type || service.getPrice() == null || service.getPrice().compareTo(price) != 0
                || !Boolean.TRUE.equals(service.getStatus()) || service.getRoom() == null
                || !sameId(service.getRoom().getRoomId(), room.getRoomId())) {
            throw conflict("medical-workflow: dịch vụ " + code + " sai dữ liệu");
        }
        if (!isEmpty(service.getHealthPlanDetails()) || !isEmpty(service.getBelongHealthPlan())) {
            throw conflict("medical-workflow: dịch vụ " + code + " không được có thành phần hoặc thuộc gói khám");
        }
        return service;
    }

    private Doctor verifyDoctor(User user, List<Doctor> byName, Department department, Degree degree) {
        List<Doctor> byUser = store.findDoctorsByUser(user);
        if (byUser.size() != 1 || byName.size() != 1 || !sameId(byUser.get(0).getId(), byName.get(0).getId())) {
            throw conflict("medical-workflow: bac_si thiếu, trùng hoặc không gắn đúng tài khoản " + user.getEmail());
        }
        Doctor doctor = byUser.get(0);
        if (!Boolean.TRUE.equals(doctor.getStatus()) || doctor.getDepartment() == null
                || !sameId(doctor.getDepartment().getId(), department.getId()) || doctor.getDegree() == null
                || !sameId(doctor.getDegree().getDegreeId(), degree.getDegreeId())) {
            throw conflict("medical-workflow: bac_si của " + user.getEmail() + " sai trạng thái, khoa hoặc bằng cấp");
        }
        return doctor;
    }

    private static Map<String, Integer> mwIds(Department second, Room serviceRoom, Room labRoom, Room doctorRoom,
                                              HealthPlan service, HealthPlan lab, Param param, HealthPlanParam link,
                                              Map<FixtureAccount, User> users, Doctor doctor2, Doctor doctor3) {
        Map<String, Integer> ids = new LinkedHashMap<>();
        ids.put("khoa_bac_si " + MW_DEPARTMENT_NAME, second.getId());
        ids.put("phong_kham " + MW_SERVICE_ROOM_NUMBER, serviceRoom.getRoomId());
        ids.put("phong_kham " + MW_LAB_ROOM_NUMBER, labRoom.getRoomId());
        ids.put("phong_kham " + MW_DOCTOR_ROOM_NUMBER, doctorRoom.getRoomId());
        ids.put("dich_vu_kham " + MW_SERVICE_CODE, service.getId());
        ids.put("dich_vu_kham " + MW_LAB_CODE, lab.getId());
        ids.put("chi_so_do", param.getId());
        ids.put("chi_tiet_chi_so_dich_vu", link.getId());
        for (FixtureAccount account : FixtureAccount.values()) {
            ids.put("nguoi_dung " + account.email, users.get(account).getId());
        }
        ids.put("bac_si " + FixtureAccount.BAC_SI_2.email, doctor2.getId());
        ids.put("bac_si " + FixtureAccount.BAC_SI_3.email, doctor3.getId());
        return ids;
    }

    private static Map<String, Integer> ids(Degree degree, Department department, Map<SeedAccount, User> users,
                                            Doctor doctor, Patient patient, Relationship relationship) {
        Map<String, Integer> ids = new LinkedHashMap<>();
        ids.put("loai_bang_cap", degree.getDegreeId());
        ids.put("khoa_bac_si", department.getId());
        for (SeedAccount account : SeedAccount.values()) {
            ids.put("nguoi_dung " + account.email, users.get(account).getId());
        }
        ids.put("bac_si", doctor.getId());
        ids.put("benh_nhan", patient.getId());
        ids.put("lien_ket_benh_nhan", relationship.getId());
        return ids;
    }

    private static boolean sameId(Integer a, Integer b) {
        return a != null && a.equals(b);
    }

    private static SeedConflictException conflict(String message) {
        return new SeedConflictException(message);
    }

    /** Trạng thái dữ liệu không khớp bộ seed; không tự sửa. Thông báo chỉ chứa nhãn và email giả. */
    public static class SeedConflictException extends IllegalStateException {
        public SeedConflictException(String message) {
            super("[pk-local seed] " + message);
        }
    }

    /** Truy cập dữ liệu dùng cho seed; mọi lời gọi phải nằm trong transaction của {@link #execute}. */
    interface SeedStore {
        List<User> findUsersByEmails(Collection<String> emails);

        List<User> findUsersByPhone(String phone);

        List<Patient> findPatientsByCode(String code);

        List<Patient> findPatientsByPhone(String phone);

        List<Degree> findDegreesByCode(String code);

        List<Department> findDepartmentsByName(String name);

        List<Doctor> findDoctorsByFullName(String fullName);

        List<Doctor> findDoctorsByUser(User user);

        List<Relationship> findRelationshipsByUserOrPatient(User user, Patient patient);

        List<Room> findRoomsByNumber(String roomNumber);

        List<Schedule> findSchedulesByDoctor(Doctor doctor);

        List<HealthPlan> findHealthPlansByCode(String code);

        List<Param> findParamsByName(String name);

        List<Relationship> findRelationshipsByUser(User user);

        void persist(Object entity);

        void flush();
    }

    /** SeedStore dùng EntityManager gắn với transaction hiện hành; từ chối nếu không có transaction. */
    static final class JpaSeedStore implements SeedStore {
        private final EntityManagerFactory entityManagerFactory;

        JpaSeedStore(EntityManagerFactory entityManagerFactory) {
            this.entityManagerFactory = Objects.requireNonNull(entityManagerFactory, "entityManagerFactory");
        }

        private EntityManager em() {
            EntityManager em = EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);
            if (em == null) {
                throw new IllegalStateException("[pk-local seed] không có transaction JPA đang hoạt động");
            }
            return em;
        }

        @Override
        public List<User> findUsersByEmails(Collection<String> emails) {
            return em().createQuery("select u from User u where u.email in :emails", User.class)
                    .setParameter("emails", emails).getResultList();
        }

        @Override
        public List<User> findUsersByPhone(String phone) {
            return em().createQuery("select u from User u where u.phone = :phone", User.class)
                    .setParameter("phone", phone).getResultList();
        }

        @Override
        public List<Patient> findPatientsByCode(String code) {
            return em().createQuery("select p from Patient p where p.code = :code", Patient.class)
                    .setParameter("code", code).getResultList();
        }

        @Override
        public List<Patient> findPatientsByPhone(String phone) {
            // phone được CryptoConverter chuyển đổi khi bind tham số (so khớp ciphertext tất định).
            return em().createQuery("select p from Patient p where p.phone = :phone", Patient.class)
                    .setParameter("phone", phone).getResultList();
        }

        @Override
        public List<Degree> findDegreesByCode(String code) {
            return em().createQuery("select d from Degree d where d.code = :code", Degree.class)
                    .setParameter("code", code).getResultList();
        }

        @Override
        public List<Department> findDepartmentsByName(String name) {
            return em().createQuery("select d from Department d where d.name = :name", Department.class)
                    .setParameter("name", name).getResultList();
        }

        @Override
        public List<Doctor> findDoctorsByFullName(String fullName) {
            return em().createQuery("select d from Doctor d where d.fullName = :name", Doctor.class)
                    .setParameter("name", fullName).getResultList();
        }

        @Override
        public List<Doctor> findDoctorsByUser(User user) {
            return em().createQuery("select d from Doctor d where d.user = :user", Doctor.class)
                    .setParameter("user", user).getResultList();
        }

        @Override
        public List<Relationship> findRelationshipsByUserOrPatient(User user, Patient patient) {
            return em().createQuery("select r from Relationship r where r.user = :user or r.patient = :patient",
                            Relationship.class)
                    .setParameter("user", user).setParameter("patient", patient).getResultList();
        }

        @Override
        public List<Room> findRoomsByNumber(String roomNumber) {
            return em().createQuery("select r from Room r where r.roomNumber = :n", Room.class)
                    .setParameter("n", roomNumber).getResultList();
        }

        @Override
        public List<Schedule> findSchedulesByDoctor(Doctor doctor) {
            return em().createQuery("select s from Schedule s where s.doctor = :doctor", Schedule.class)
                    .setParameter("doctor", doctor).getResultList();
        }

        @Override
        public List<HealthPlan> findHealthPlansByCode(String code) {
            return em().createQuery("select h from HealthPlan h where h.code = :code", HealthPlan.class)
                    .setParameter("code", code).getResultList();
        }

        @Override
        public List<Param> findParamsByName(String name) {
            return em().createQuery("select p from Param p where p.name = :name", Param.class)
                    .setParameter("name", name).getResultList();
        }

        @Override
        public List<Relationship> findRelationshipsByUser(User user) {
            return em().createQuery("select r from Relationship r where r.user = :user", Relationship.class)
                    .setParameter("user", user).getResultList();
        }

        @Override
        public void persist(Object entity) {
            em().persist(entity);
        }

        @Override
        public void flush() {
            em().flush();
        }
    }

    /** Dùng trong test: tập tên biến mật khẩu (không chứa giá trị). */
    static Set<String> passwordVariables() {
        Set<String> names = new HashSet<>();
        for (SeedAccount account : SeedAccount.values()) {
            names.add(account.passwordVariable);
        }
        return names;
    }

    /** Dùng trong test: tập tên biến mật khẩu của giai đoạn 4 (không chứa giá trị). */
    static Set<String> medicalWorkflowPasswordVariables() {
        Set<String> names = new HashSet<>();
        for (FixtureAccount account : FixtureAccount.values()) {
            names.add(account.passwordVariable);
        }
        return names;
    }
}
