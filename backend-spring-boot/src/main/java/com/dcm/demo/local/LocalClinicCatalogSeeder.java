package com.dcm.demo.local;

import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import com.dcm.demo.local.LocalSeedRunner.SeedConflictException;
import com.dcm.demo.local.LocalSeedRunner.SeedStore;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * MW-CLINIC-CATALOG-1: gói danh mục tối thiểu để thao tác MỘT ca khám trọn luồng (đặt lịch chiều → tiếp nhận → khám → xét
 * nghiệm lẻ → thu tiền → bệnh nhân xem kết quả/hóa đơn) trên {@code pk_local}, với tên hiển thị tiếng Việt tự nhiên.
 *
 * <p>Độc lập với {@link LocalSeedRunner}: KHÔNG sửa, KHÔNG đọc lại, KHÔNG đổi tên bản ghi bộ seed gốc/booking/KB001/fixture
 * MEDICAL-WORKFLOW (kể cả các mục "PKLT"), không đụng phiếu, hóa đơn, chỉ định, kết quả hay khoản đã thu. Chỉ INSERT.
 *
 * <p>Nội dung (39 dòng, đối chiếu danh mục omaica.sql của dự án gốc): 2 khoa, 2 phòng ({@code 101A} khám Nội, {@code 204A}
 * Phòng Xét nghiệm), 2 bằng cấp, 5 tài khoản (1 lễ tân, 3 bác sĩ, 1 bệnh nhân), 3 bác sĩ, 12 lịch làm ca chiều 12:00–17:00
 * (BS Quân thứ Hai–thứ Bảy, BS Hà thứ Ba–Chủ nhật), 1 xét nghiệm lẻ CBC kèm 5 chỉ số và 5 liên kết, 1 bệnh nhân kèm liên kết
 * "BAN_THAN" đã xác thực. Không gói khám, không thuốc, không lịch hẹn/phiếu. Phòng {@code 204A} là phòng DUY NHẤT của khoa
 * Xét nghiệm: chứa chữ "A" (getRoomFromDepartment) và gắn đúng một dịch vụ (cột id_phong của dich_vu_kham là UNIQUE).
 *
 * <p>Cờ riêng {@value #FLAG} (mặc định tắt; bean chỉ đăng ký khi {@code true}). Mật khẩu: 5 biến {@code PK_LOCAL_CLINIC_*}
 * (64 hex, khác nhau). Một transaction REQUIRES_NEW; trạng thái: chưa có khóa nào → CREATED; đủ và khớp → SKIPPED; còn lại
 * (thiếu một phần, trùng, sai dữ liệu) → CONFLICT, rollback, không tự vá. Log không chứa mật khẩu/hash/số điện thoại.
 */
public class LocalClinicCatalogSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalClinicCatalogSeeder.class);

    public static final String FLAG = "pk.local.seed.clinic-catalog";
    static final String DDL_AUTO_KEY = "spring.jpa.hibernate.ddl-auto";

    // ---- khoa ----
    static final String DEPT_INTERNAL = "Khoa Nội tổng quát";
    static final String DEPT_INTERNAL_PHONE = "02873001001";
    static final String DEPT_INTERNAL_DESC = "Khám và điều trị các bệnh lý nội khoa như tiểu đường, tăng huyết áp, bệnh gan, bệnh thận, bệnh tiêu hóa";
    static final String DEPT_LAB = "Khoa Xét nghiệm";
    static final String DEPT_LAB_PHONE = "02873001002";
    static final String DEPT_LAB_DESC = "Thực hiện các xét nghiệm máu, sinh hóa, vi sinh, huyết học, miễn dịch, hormone";

    // ---- phòng: mỗi khoa đúng một phòng có chữ "A" (DepartmentServiceImpl.getRoomFromDepartment); 204A cũng gắn dịch vụ CBC ----
    static final String ROOM_INTERNAL_NO = "101A";
    static final String ROOM_INTERNAL_NAME = "Phòng khám Nội tổng quát";
    static final String ROOM_LAB_NO = "204A";
    static final String ROOM_LAB_NAME = "Phòng Xét nghiệm";

    // ---- bằng cấp (phí khám theo bằng cấp của bác sĩ) ----
    static final String DEGREE_CKII_CODE = "BSCKII";
    static final String DEGREE_CKII_NAME = "Bác sĩ Chuyên khoa II";
    static final BigDecimal DEGREE_CKII_FEE = new BigDecimal("300000");
    static final String DEGREE_THS_CODE = "ThS";
    static final String DEGREE_THS_NAME = "Thạc sĩ Y học";
    static final BigDecimal DEGREE_THS_FEE = new BigDecimal("240000");

    // ---- xét nghiệm lẻ ----
    static final String LAB_CODE = "XN_MAU_TQ";
    static final String LAB_NAME = "Xét nghiệm máu tổng quát (CBC)";
    static final String LAB_DESC = "Công thức máu gồm 5 chỉ số: hồng cầu (RBC), bạch cầu (WBC), tiểu cầu (PLT), huyết sắc tố (Hb), hematocrit (Hct)";
    static final BigDecimal LAB_PRICE = new BigDecimal("150000");

    /** Đơn vị, khoảng tham chiếu "thấp-cao" (completeLabOrder đọc để tính mức) và phương pháp theo danh mục dự án gốc. */
    record ParamDef(String name, String unit, String range, String method) {
    }

    static final List<ParamDef> PARAMS = List.of(
            new ParamDef("Hồng cầu (RBC)", "T/L", "3.6-5.4", "Đếm tế bào tự động"),
            new ParamDef("Bạch cầu (WBC)", "G/L", "4.0-10.0", "Đếm tế bào tự động"),
            new ParamDef("Tiểu cầu (PLT)", "G/L", "150-400", "Đếm tế bào tự động"),
            new ParamDef("Huyết sắc tố (Hb)", "g/L", "120-170", "Quang phổ hấp thụ"),
            new ParamDef("Hematocrit (Hct)", "%", "36-50", "Tính toán tự động"));

    // ---- lịch làm: ca chiều 12:00–17:00 (10 suất 30 phút: 12:00 … 16:30); ngày làm theo từng bác sĩ ----
    static final Schedule.Shift SHIFT = Schedule.Shift.CHIEU;
    static final LocalTime SHIFT_START = LocalTime.of(12, 0);
    static final LocalTime SHIFT_END = LocalTime.of(17, 0);

    // ---- bệnh nhân ----
    static final String PATIENT_CODE = "BN-0001";
    static final String PATIENT_NAME = "Nguyễn Văn Hải";
    static final String PATIENT_PHONE = "0900000121";
    static final String PATIENT_ADDRESS = "Phường Bến Nghé, Quận 1, Thành phố Hồ Chí Minh";
    static final LocalDate PATIENT_BIRTH = LocalDate.of(1990, 5, 14);
    static final String RELATION_SELF = "BAN_THAN";

    static final java.util.regex.Pattern PASSWORD_FORMAT = java.util.regex.Pattern.compile("^[0-9a-f]{64}$");

    /** Tài khoản của gói. Tên miền {@code .example} theo RFC 2606: không gửi được thư thật. */
    enum Account {
        LE_TAN_OANH("oanh.nguyen@phongkham.example", User.Role.LE_TAN, "PK_LOCAL_CLINIC_LE_TAN_PASSWORD",
                "Nguyễn Thị Kim Oanh", null),
        BAC_SI_QUAN("quan.tran@phongkham.example", User.Role.BAC_SI, "PK_LOCAL_CLINIC_BAC_SI_QUAN_PASSWORD",
                "Trần Minh Quân", "0900000111"),
        BAC_SI_HA("ha.le@phongkham.example", User.Role.BAC_SI, "PK_LOCAL_CLINIC_BAC_SI_HA_PASSWORD",
                "Lê Thị Thu Hà", "0900000112"),
        BAC_SI_TUNG("tung.bui@phongkham.example", User.Role.BAC_SI, "PK_LOCAL_CLINIC_BAC_SI_TUNG_PASSWORD",
                "Bùi Thanh Tùng", "0900000113"),
        BENH_NHAN_HAI("hai.nguyen@phongkham.example", User.Role.BENH_NHAN, "PK_LOCAL_CLINIC_BENH_NHAN_HAI_PASSWORD",
                PATIENT_NAME, PATIENT_PHONE);

        final String email;
        final User.Role role;
        final String passwordVariable;
        final String displayName;
        final String phone;

        Account(String email, User.Role role, String passwordVariable, String displayName, String phone) {
            this.email = email;
            this.role = role;
            this.passwordVariable = passwordVariable;
            this.displayName = displayName;
            this.phone = phone;
        }

        static List<String> emails() {
            return Arrays.stream(values()).map(a -> a.email).toList();
        }
    }

    /** Bác sĩ của gói: tài khoản, khoa, bằng cấp, chức danh, kinh nghiệm, giới tính, ngày sinh, có lịch chiều hay không. */
    enum DoctorDef {
        QUAN(Account.BAC_SI_QUAN, true, DegreeKey.CKII, "Bác sĩ Chuyên khoa II", 18, User.Gender.NAM, LocalDate.of(1978, 3, 9),
                EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY)),
        HA(Account.BAC_SI_HA, true, DegreeKey.THS, "Thạc sĩ, Bác sĩ", 9, User.Gender.NU, LocalDate.of(1987, 11, 22),
                EnumSet.range(DayOfWeek.TUESDAY, DayOfWeek.SUNDAY)),
        TUNG(Account.BAC_SI_TUNG, false, DegreeKey.THS, "Thạc sĩ, Bác sĩ", 11, User.Gender.NAM, LocalDate.of(1984, 7, 30),
                EnumSet.noneOf(DayOfWeek.class));

        final Account account;
        final boolean internal;
        final DegreeKey degree;
        final String position;
        final int exp;
        final User.Gender gender;
        final LocalDate birth;
        /** Ngày có ca chiều; rỗng = không có lịch. */
        final Set<DayOfWeek> afternoonDays;

        DoctorDef(Account account, boolean internal, DegreeKey degree, String position, int exp, User.Gender gender,
                  LocalDate birth, Set<DayOfWeek> afternoonDays) {
            this.account = account;
            this.internal = internal;
            this.degree = degree;
            this.position = position;
            this.exp = exp;
            this.gender = gender;
            this.birth = birth;
            this.afternoonDays = afternoonDays;
        }

        String fullName() {
            return account.displayName;
        }
    }

    enum DegreeKey { CKII, THS }

    enum Outcome { CREATED, SKIPPED }

    /** Kết quả sau commit: nhãn bảng/email giả và ID; không chứa mật khẩu hay dữ liệu cá nhân. */
    record Result(Outcome outcome, Map<String, Integer> ids) {
    }

    private final ConfigurableEnvironment environment;
    private final TransactionOperations transactions;
    private final SeedStore store;
    private final PasswordEncoder passwordEncoder;

    public LocalClinicCatalogSeeder(Environment environment, TransactionOperations transactions, SeedStore store,
                                    PasswordEncoder passwordEncoder) {
        if (!(environment instanceof ConfigurableEnvironment configurable)) {
            throw new LocalIsolationException("Environment không phải ConfigurableEnvironment; không thể kiểm tra cấu hình seed");
        }
        this.environment = configurable;
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.store = Objects.requireNonNull(store, "store");
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder");
    }

    @Override
    public void run(ApplicationArguments args) {
        execute();
    }

    Result execute() {
        Map<Account, String> passwords = checkPreconditions();
        Result result;
        try {
            result = transactions.execute(status -> seedInTransaction(passwords));
        } catch (SeedConflictException e) {
            log.error("[pk-local clinic-catalog] CONFLICT, đã rollback, không ghi gì: {}", e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            // Không nối message/cause: có thể chứa giá trị cột.
            log.error("[pk-local clinic-catalog] FAILED, transaction rollback ({})", e.getClass().getSimpleName());
            throw new LocalIsolationException("clinic-catalog thất bại; transaction đã rollback");
        } finally {
            passwords.clear();
        }
        if (result == null) {
            throw new LocalIsolationException("clinic-catalog không trả kết quả");
        }
        log.info("[pk-local clinic-catalog] {} (sau commit): {}", result.outcome(), result.ids());
        return result;
    }

    /** Mọi điều kiện chạy trước khi mở transaction hoặc chạm vào store/encoder. */
    Map<Account, String> checkPreconditions() {
        String[] active = environment.getActiveProfiles();
        if (active.length != 1 || !LocalConfigGuard.PROFILE.equals(active[0])) {
            throw new LocalIsolationException("clinic-catalog: active profiles phải đúng [local]");
        }
        LocalConfigGuard.validateEnvironment(environment);
        Arrays.fill(LocalDaeadFactory.decodeKey(environment), (byte) 0);
        if (!"true".equals(trimmed(FLAG))) {
            throw new LocalIsolationException("clinic-catalog: " + FLAG + " phải là true");
        }
        if (!"validate".equals(trimmed(DDL_AUTO_KEY))) {
            throw new LocalIsolationException("clinic-catalog: " + DDL_AUTO_KEY + " phải là validate");
        }
        if (!"false".equals(trimmed(LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY))) {
            throw new LocalIsolationException("clinic-catalog: " + LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY + " phải là false");
        }
        Map<Account, String> passwords = new EnumMap<>(Account.class);
        for (Account account : Account.values()) {
            String value = trimmed(account.passwordVariable);
            if (value == null || value.contains("${") || !PASSWORD_FORMAT.matcher(value).matches()) {
                passwords.clear();
                throw new LocalIsolationException("clinic-catalog: " + account.passwordVariable + " thiếu hoặc không hợp lệ");
            }
            passwords.put(account, value);
        }
        if (new HashSet<>(passwords.values()).size() != passwords.size()) {
            passwords.clear();
            throw new LocalIsolationException("clinic-catalog: các mật khẩu phải khác nhau");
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

    // ------------------------------------------------------------------ transaction

    private record Snapshot(List<Department> departments, List<Room> rooms, List<Degree> degrees, List<User> users,
                            List<Doctor> doctors, List<HealthPlan> labs, List<Param> params, List<Patient> patientsByCode,
                            List<Patient> patientsByPhone, List<User> usersByPatientPhone) {
        int total() {
            return departments.size() + rooms.size() + degrees.size() + users.size() + doctors.size() + labs.size()
                    + params.size() + patientsByCode.size() + patientsByPhone.size() + usersByPatientPhone.size();
        }
    }

    private Result seedInTransaction(Map<Account, String> passwords) {
        Snapshot s = snapshot();
        // Mỗi danh sách tra theo khóa duy nhất của gói; không dùng tìm theo tên "gần giống".
        if (s.total() == 0) {
            return create(passwords);
        }
        return verify(s, passwords);
    }

    private Snapshot snapshot() {
        List<Department> departments = new ArrayList<>();
        departments.addAll(store.findDepartmentsByName(DEPT_INTERNAL));
        departments.addAll(store.findDepartmentsByName(DEPT_LAB));
        List<Room> rooms = new ArrayList<>();
        for (String number : List.of(ROOM_INTERNAL_NO, ROOM_LAB_NO)) {
            rooms.addAll(store.findRoomsByNumber(number));
        }
        List<Degree> degrees = new ArrayList<>();
        degrees.addAll(store.findDegreesByCode(DEGREE_CKII_CODE));
        degrees.addAll(store.findDegreesByCode(DEGREE_THS_CODE));
        List<Doctor> doctors = new ArrayList<>();
        for (DoctorDef def : DoctorDef.values()) {
            doctors.addAll(store.findDoctorsByFullName(def.fullName()));
        }
        List<Param> params = new ArrayList<>();
        for (ParamDef def : PARAMS) {
            params.addAll(store.findParamsByName(def.name()));
        }
        return new Snapshot(departments, rooms, degrees, store.findUsersByEmails(Account.emails()), doctors,
                store.findHealthPlansByCode(LAB_CODE), params, store.findPatientsByCode(PATIENT_CODE),
                store.findPatientsByPhone(PATIENT_PHONE), store.findUsersByPhone(PATIENT_PHONE));
    }

    private Result create(Map<Account, String> passwords) {
        Department internal = department(DEPT_INTERNAL, DEPT_INTERNAL_PHONE, DEPT_INTERNAL_DESC);
        Department lab = department(DEPT_LAB, DEPT_LAB_PHONE, DEPT_LAB_DESC);
        Room internalRoom = room(ROOM_INTERNAL_NO, ROOM_INTERNAL_NAME, internal);
        Room labRoom = room(ROOM_LAB_NO, ROOM_LAB_NAME, lab);

        Map<DegreeKey, Degree> degrees = new EnumMap<>(DegreeKey.class);
        degrees.put(DegreeKey.CKII, degree(DEGREE_CKII_CODE, DEGREE_CKII_NAME, DEGREE_CKII_FEE));
        degrees.put(DegreeKey.THS, degree(DEGREE_THS_CODE, DEGREE_THS_NAME, DEGREE_THS_FEE));

        Map<Account, User> users = new EnumMap<>(Account.class);
        for (Account account : Account.values()) {
            User user = new User();
            user.setEmail(account.email);
            user.setName(account.displayName);
            user.setPassword(passwordEncoder.encode(passwords.get(account)));
            user.setRole(account.role);
            user.setStatus(true);
            if (account.phone != null && account.role == User.Role.BENH_NHAN) {
                user.setPhone(account.phone);
            }
            store.persist(user);
            users.put(account, user);
        }

        Map<DoctorDef, Doctor> doctors = new EnumMap<>(DoctorDef.class);
        for (DoctorDef def : DoctorDef.values()) {
            Doctor doctor = new Doctor();
            doctor.setUser(users.get(def.account));
            doctor.setFullName(def.fullName());
            doctor.setPosition(def.position);
            doctor.setExp(def.exp);
            doctor.setGender(def.gender);
            doctor.setBirth(def.birth);
            doctor.setPhone(def.account.phone);
            doctor.setStatus(true);
            doctor.setDepartment(def.internal ? internal : lab);
            doctor.setDegree(degrees.get(def.degree));
            store.persist(doctor);
            doctors.put(def, doctor);
        }

        Map<String, Integer> scheduleIds = new LinkedHashMap<>();
        for (DoctorDef def : DoctorDef.values()) {
            for (DayOfWeek day : def.afternoonDays) {
                Schedule schedule = new Schedule();
                schedule.setDoctor(doctors.get(def));
                schedule.setDepartmentId(internal.getId());
                schedule.setDay(day);
                schedule.setShift(SHIFT);
                schedule.setStartTime(SHIFT_START);
                schedule.setEndTime(SHIFT_END);
                store.persist(schedule);
                scheduleIds.put("lich_lam_viec_bac_si " + def.account.email + " " + day, schedule.getId());
            }
        }

        HealthPlan labService = new HealthPlan();
        labService.setCode(LAB_CODE);
        labService.setName(LAB_NAME);
        labService.setDescription(LAB_DESC);
        labService.setType(HealthPlan.ServiceType.XET_NGHIEM);
        labService.setPrice(LAB_PRICE);
        labService.setStatus(true);
        labService.setRoom(labRoom);
        store.persist(labService);

        Map<String, Integer> paramIds = new LinkedHashMap<>();
        for (ParamDef def : PARAMS) {
            Param param = new Param();
            param.setName(def.name());
            param.setUnit(def.unit());
            param.setRange(def.range());
            param.setMethod(def.method());
            store.persist(param);
            HealthPlanParam link = new HealthPlanParam();
            link.setHealthPlan(labService);
            link.setParam(param);
            labService.getHealthPlanParams().add(link);
            store.persist(link);
            paramIds.put("chi_so_do " + def.name(), param.getId());
        }

        // Plaintext: CryptoConverter mã hóa một lần khi flush. CCCD để trống (không tạo số định danh giả).
        Patient patient = new Patient();
        patient.setCode(PATIENT_CODE);
        patient.setFullName(PATIENT_NAME);
        patient.setPhone(PATIENT_PHONE);
        patient.setAddress(PATIENT_ADDRESS);
        patient.setBirth(PATIENT_BIRTH);
        patient.setGender(User.Gender.NAM);
        store.persist(patient);

        Relationship relationship = new Relationship();
        relationship.setUser(users.get(Account.BENH_NHAN_HAI));
        relationship.setPatient(patient);
        relationship.setRelational(RELATION_SELF);
        relationship.setVerified(true);
        patient.getRelationships().add(relationship);
        store.persist(relationship);

        store.flush();

        Map<String, Integer> ids = new LinkedHashMap<>();
        ids.put("khoa_bac_si " + DEPT_INTERNAL, internal.getId());
        ids.put("khoa_bac_si " + DEPT_LAB, lab.getId());
        ids.put("phong_kham " + ROOM_INTERNAL_NO, internalRoom.getRoomId());
        ids.put("phong_kham " + ROOM_LAB_NO, labRoom.getRoomId());
        ids.put("loai_bang_cap " + DEGREE_CKII_CODE, degrees.get(DegreeKey.CKII).getDegreeId());
        ids.put("loai_bang_cap " + DEGREE_THS_CODE, degrees.get(DegreeKey.THS).getDegreeId());
        for (Account account : Account.values()) {
            ids.put("nguoi_dung " + account.email, users.get(account).getId());
        }
        for (DoctorDef def : DoctorDef.values()) {
            ids.put("bac_si " + def.account.email, doctors.get(def).getId());
        }
        ids.putAll(scheduleIds);
        ids.put("dich_vu_kham " + LAB_CODE, labService.getId());
        ids.putAll(paramIds);
        ids.put("benh_nhan " + PATIENT_CODE, patient.getId());
        ids.put("lien_ket_benh_nhan " + PATIENT_CODE, relationship.getId());
        return new Result(Outcome.CREATED, ids);
    }

    private Department department(String name, String phone, String description) {
        Department department = new Department();
        department.setName(name);
        department.setPhone(phone);
        department.setDescription(description);
        department.setStatus(true);
        store.persist(department);
        return department;
    }

    private Room room(String number, String name, Department department) {
        Room room = new Room();
        room.setRoomNumber(number);
        room.setRoomName(name);
        room.setDepartment(department);
        store.persist(room);
        return room;
    }

    private Degree degree(String code, String name, BigDecimal fee) {
        Degree degree = new Degree();
        degree.setCode(code);
        degree.setDegreeName(name);
        degree.setExaminationFee(fee);
        store.persist(degree);
        return degree;
    }

    // ------------------------------------------------------------------ xác minh (SKIPPED hoặc CONFLICT)

    private Result verify(Snapshot s, Map<Account, String> passwords) {
        Department internal = verifyDepartment(s.departments(), DEPT_INTERNAL, DEPT_INTERNAL_PHONE, DEPT_INTERNAL_DESC);
        Department lab = verifyDepartment(s.departments(), DEPT_LAB, DEPT_LAB_PHONE, DEPT_LAB_DESC);
        Room internalRoom = verifyRoom(s.rooms(), ROOM_INTERNAL_NO, ROOM_INTERNAL_NAME, internal);
        Room labRoom = verifyRoom(s.rooms(), ROOM_LAB_NO, ROOM_LAB_NAME, lab);
        if (s.rooms().size() != 2 || s.departments().size() != 2) {
            throw conflict("số khoa/phòng của gói không đúng (khoa " + s.departments().size() + ", phòng " + s.rooms().size() + ")");
        }
        Degree ckii = verifyDegree(s.degrees(), DEGREE_CKII_CODE, DEGREE_CKII_NAME, DEGREE_CKII_FEE);
        Degree ths = verifyDegree(s.degrees(), DEGREE_THS_CODE, DEGREE_THS_NAME, DEGREE_THS_FEE);
        if (s.degrees().size() != 2) {
            throw conflict("số bằng cấp của gói không đúng: " + s.degrees().size());
        }

        if (s.users().size() != Account.values().length) {
            throw conflict("số tài khoản của gói là " + s.users().size() + ", cần đúng " + Account.values().length);
        }
        Map<Account, User> users = new EnumMap<>(Account.class);
        for (Account account : Account.values()) {
            List<User> matches = s.users().stream().filter(u -> account.email.equals(u.getEmail())).toList();
            if (matches.size() != 1) {
                throw conflict("thiếu hoặc trùng tài khoản " + account.email);
            }
            User user = matches.get(0);
            if (user.getRole() != account.role || !Boolean.TRUE.equals(user.getStatus())
                    || !account.displayName.equals(user.getName())) {
                throw conflict("tài khoản " + account.email + " sai role, tên hoặc không hoạt động");
            }
            String stored = user.getPassword();
            if (stored == null || !passwordEncoder.matches(passwords.get(account), stored)) {
                throw conflict("mật khẩu tài khoản " + account.email + " không khớp biến môi trường của gói");
            }
            users.put(account, user);
        }
        if (s.usersByPatientPhone().size() != 1
                || !sameId(s.usersByPatientPhone().get(0).getId(), users.get(Account.BENH_NHAN_HAI).getId())) {
            throw conflict("số điện thoại bệnh nhân của gói không thuộc duy nhất tài khoản " + Account.BENH_NHAN_HAI.email);
        }

        if (s.doctors().size() != DoctorDef.values().length) {
            throw conflict("số bác sĩ của gói là " + s.doctors().size() + ", cần đúng " + DoctorDef.values().length);
        }
        Map<String, Integer> ids = new LinkedHashMap<>();
        ids.put("khoa_bac_si " + DEPT_INTERNAL, internal.getId());
        ids.put("khoa_bac_si " + DEPT_LAB, lab.getId());
        ids.put("phong_kham " + ROOM_INTERNAL_NO, internalRoom.getRoomId());
        ids.put("phong_kham " + ROOM_LAB_NO, labRoom.getRoomId());
        ids.put("loai_bang_cap " + DEGREE_CKII_CODE, ckii.getDegreeId());
        ids.put("loai_bang_cap " + DEGREE_THS_CODE, ths.getDegreeId());
        for (Account account : Account.values()) {
            ids.put("nguoi_dung " + account.email, users.get(account).getId());
        }
        Map<DoctorDef, Doctor> doctors = new EnumMap<>(DoctorDef.class);
        for (DoctorDef def : DoctorDef.values()) {
            Doctor doctor = verifyDoctor(def, s.doctors(), users.get(def.account),
                    def.internal ? internal : lab, def.degree == DegreeKey.CKII ? ckii : ths);
            doctors.put(def, doctor);
            ids.put("bac_si " + def.account.email, doctor.getId());
            verifySchedules(def, doctor, internal, ids);
        }

        HealthPlan labService = verifyLab(s.labs(), labRoom);
        ids.put("dich_vu_kham " + LAB_CODE, labService.getId());
        verifyParams(s.params(), labService, ids);

        verifyPatient(s, users.get(Account.BENH_NHAN_HAI), ids);
        return new Result(Outcome.SKIPPED, ids);
    }

    private Department verifyDepartment(List<Department> all, String name, String phone, String description) {
        List<Department> matches = all.stream().filter(d -> name.equals(d.getName())).toList();
        if (matches.size() != 1) {
            throw conflict("cần đúng 1 khoa " + name + ", tìm thấy " + matches.size());
        }
        Department d = matches.get(0);
        if (!phone.equals(d.getPhone()) || !description.equals(d.getDescription()) || !Boolean.TRUE.equals(d.getStatus())) {
            throw conflict("khoa " + name + " sai dữ liệu");
        }
        return d;
    }

    private Room verifyRoom(List<Room> all, String number, String name, Department department) {
        List<Room> matches = all.stream().filter(r -> number.equals(r.getRoomNumber())).toList();
        if (matches.size() != 1) {
            throw conflict("cần đúng 1 phòng " + number + ", tìm thấy " + matches.size());
        }
        Room room = matches.get(0);
        if (!name.equals(room.getRoomName()) || room.getDepartment() == null
                || !sameId(room.getDepartment().getId(), department.getId())) {
            throw conflict("phòng " + number + " sai tên hoặc không thuộc đúng khoa");
        }
        return room;
    }

    private Degree verifyDegree(List<Degree> all, String code, String name, BigDecimal fee) {
        List<Degree> matches = all.stream().filter(d -> code.equals(d.getCode())).toList();
        if (matches.size() != 1) {
            throw conflict("cần đúng 1 bằng cấp " + code + ", tìm thấy " + matches.size());
        }
        Degree degree = matches.get(0);
        if (!name.equals(degree.getDegreeName()) || degree.getExaminationFee() == null
                || degree.getExaminationFee().compareTo(fee) != 0) {
            throw conflict("bằng cấp " + code + " sai tên hoặc phí khám");
        }
        return degree;
    }

    private Doctor verifyDoctor(DoctorDef def, List<Doctor> all, User user, Department department, Degree degree) {
        List<Doctor> matches = all.stream().filter(d -> def.fullName().equals(d.getFullName())).toList();
        if (matches.size() != 1) {
            throw conflict("cần đúng 1 bác sĩ " + def.account.email + ", tìm thấy " + matches.size());
        }
        Doctor doctor = matches.get(0);
        List<Doctor> ofUser = store.findDoctorsByUser(user);
        if (ofUser.size() != 1 || !sameId(ofUser.get(0).getId(), doctor.getId())
                || doctor.getDepartment() == null || !sameId(doctor.getDepartment().getId(), department.getId())
                || doctor.getDegree() == null || !sameId(doctor.getDegree().getDegreeId(), degree.getDegreeId())
                || !Boolean.TRUE.equals(doctor.getStatus()) || !def.position.equals(doctor.getPosition())) {
            throw conflict("bác sĩ " + def.account.email + " sai tài khoản, khoa, bằng cấp, chức danh hoặc trạng thái");
        }
        return doctor;
    }

    private void verifySchedules(DoctorDef def, Doctor doctor, Department internal, Map<String, Integer> ids) {
        List<Schedule> schedules = store.findSchedulesByDoctor(doctor);
        if (def.afternoonDays.isEmpty()) {
            if (!schedules.isEmpty()) {
                throw conflict("bác sĩ " + def.account.email + " không được có lịch làm trong gói");
            }
            return;
        }
        if (schedules.size() != def.afternoonDays.size()) {
            throw conflict("bác sĩ " + def.account.email + " cần đúng " + def.afternoonDays.size() + " lịch ca chiều, tìm thấy " + schedules.size());
        }
        Set<DayOfWeek> days = new HashSet<>();
        for (Schedule schedule : schedules) {
            if (schedule.getShift() != SHIFT || !SHIFT_START.equals(schedule.getStartTime())
                    || !SHIFT_END.equals(schedule.getEndTime()) || !sameId(schedule.getDepartmentId(), internal.getId())
                    || schedule.getDay() == null || !def.afternoonDays.contains(schedule.getDay()) || !days.add(schedule.getDay())) {
                throw conflict("lịch làm của bác sĩ " + def.account.email + " không khớp ca chiều của gói");
            }
        }
        // cùng khóa và thứ tự ngày như lượt tạo, để kết quả SKIPPED trùng CREATED
        for (DayOfWeek day : def.afternoonDays) {
            schedules.stream().filter(sc -> sc.getDay() == day).findFirst()
                    .ifPresent(sc -> ids.put("lich_lam_viec_bac_si " + def.account.email + " " + day, sc.getId()));
        }
    }

    private HealthPlan verifyLab(List<HealthPlan> all, Room room) {
        if (all.size() != 1) {
            throw conflict("cần đúng 1 dịch vụ " + LAB_CODE + ", tìm thấy " + all.size());
        }
        HealthPlan lab = all.get(0);
        if (!LAB_NAME.equals(lab.getName()) || lab.getType() != HealthPlan.ServiceType.XET_NGHIEM
                || lab.getPrice() == null || lab.getPrice().compareTo(LAB_PRICE) != 0
                || !Boolean.TRUE.equals(lab.getStatus()) || lab.getRoom() == null
                || !sameId(lab.getRoom().getRoomId(), room.getRoomId())) {
            throw conflict("dịch vụ " + LAB_CODE + " sai tên, loại, giá, trạng thái hoặc phòng");
        }
        return lab;
    }

    private void verifyParams(List<Param> all, HealthPlan lab, Map<String, Integer> ids) {
        if (all.size() != PARAMS.size()) {
            throw conflict("số chỉ số của gói là " + all.size() + ", cần đúng " + PARAMS.size());
        }
        List<HealthPlanParam> links = lab.getHealthPlanParams();
        if (links == null || links.size() != PARAMS.size()) {
            throw conflict("dịch vụ " + LAB_CODE + " phải gắn đúng " + PARAMS.size() + " chỉ số");
        }
        Set<Integer> linked = links.stream().filter(l -> l.getParam() != null).map(l -> l.getParam().getId())
                .collect(Collectors.toSet());
        for (ParamDef def : PARAMS) {
            List<Param> matches = all.stream().filter(p -> def.name().equals(p.getName())).toList();
            if (matches.size() != 1) {
                throw conflict("cần đúng 1 chỉ số " + def.name() + ", tìm thấy " + matches.size());
            }
            Param param = matches.get(0);
            if (!def.unit().equals(param.getUnit()) || !def.range().equals(param.getRange())
                    || !def.method().equals(param.getMethod()) || !linked.contains(param.getId())) {
                throw conflict("chỉ số " + def.name() + " sai dữ liệu hoặc chưa gắn vào " + LAB_CODE);
            }
            ids.put("chi_so_do " + def.name(), param.getId());
        }
    }

    private void verifyPatient(Snapshot s, User patientUser, Map<String, Integer> ids) {
        if (s.patientsByCode().size() != 1 || s.patientsByPhone().size() != 1
                || !sameId(s.patientsByCode().get(0).getId(), s.patientsByPhone().get(0).getId())) {
            throw conflict("cần đúng 1 bệnh nhân " + PATIENT_CODE + " cùng số điện thoại của gói");
        }
        Patient patient = s.patientsByCode().get(0);
        if (!PATIENT_NAME.equals(patient.getFullName()) || !PATIENT_ADDRESS.equals(patient.getAddress())
                || !PATIENT_BIRTH.equals(patient.getBirth()) || patient.getGender() != User.Gender.NAM) {
            throw conflict("bệnh nhân " + PATIENT_CODE + " sai dữ liệu");
        }
        List<Relationship> relationships = store.findRelationshipsByUserOrPatient(patientUser, patient);
        if (relationships.size() != 1) {
            throw conflict("tài khoản/bệnh nhân của gói phải có đúng 1 liên kết, tìm thấy " + relationships.size());
        }
        Relationship relationship = relationships.get(0);
        if (relationship.getUser() == null || !sameId(relationship.getUser().getId(), patientUser.getId())
                || relationship.getPatient() == null || !sameId(relationship.getPatient().getId(), patient.getId())
                || !RELATION_SELF.equals(relationship.getRelational()) || !Boolean.TRUE.equals(relationship.getVerified())) {
            throw conflict("liên kết bệnh nhân " + PATIENT_CODE + " sai chủ tài khoản, vai trò hoặc chưa xác thực");
        }
        ids.put("benh_nhan " + PATIENT_CODE, patient.getId());
        ids.put("lien_ket_benh_nhan " + PATIENT_CODE, relationship.getId());
    }

    private static boolean sameId(Integer a, Integer b) {
        return a != null && a.equals(b);
    }

    private static SeedConflictException conflict(String message) {
        return new SeedConflictException("clinic-catalog: " + message);
    }
}
