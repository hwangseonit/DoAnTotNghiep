package com.dcm.demo.service.booking;

import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * Dữ liệu thử cho nghiệm thu HTTP 6 gói (D8-PKG), gắn nhãn {@code tag}, chỉ dọn theo ID của lượt, trên pk_booking_it.
 * <p>
 * Cấu hình 6 gói theo bản nháp {@code GOI_KHAM_ONLINE_CAU_HINH_NHAP.md} (giá/phòng/bước/đồ thị là DỮ LIỆU THỬ, chưa duyệt, không
 * phải nội dung nạp thật): bước 1 luôn là TIEP_NHAN; xét nghiệm độc lập nhau, chỉ sau tiếp nhận; khám sau mọi xét nghiệm. Xét
 * nghiệm chỉ gắn phòng (không gắn nhóm nhân lực); bước khám gắn phòng gói + nhóm nhân lực bác sĩ. Mọi nhóm có 2 bác sĩ được
 * phân bổ ở mọi khung trong ngày của các ngày được yêu cầu; sức chứa phòng 10 nên 6 gói cùng khung không tranh chấp.
 */
public class SixPackageItFixture {
    /** Mô tả một bước: loại, tên, khóa phòng, khóa nhóm nhân lực (hoặc null), khóa xét nghiệm (hoặc null), offset, thời lượng, tiên quyết. */
    record StepSpec(int order, String type, String name, String roomKey, String groupKey, String labKey, int offset, int duration,
                    List<Integer> prerequisites) {
    }

    record PackageSpec(String key, String name, int price, String roomKey, List<StepSpec> steps) {
    }

    public record Pkg(String key, int id, int versionId, BigDecimal price, String name, List<Integer> stepIds, PackageSpec spec) {
    }

    private static StepSpec tn(String room) {
        return new StepSpec(1, "TIEP_NHAN", "Tiep nhan", room, null, null, 0, 10, List.of());
    }

    private static StepSpec lab(int order, String name, String room, String labKey) {
        return new StepSpec(order, "XET_NGHIEM", name, room, null, labKey, 10, 10, List.of(1));
    }

    private static StepSpec kham(int order, String name, String room, String group, List<Integer> after) {
        return new StepSpec(order, "KHAM", name, room, group, null, 30, 30, after);
    }

    static final List<PackageSpec> SPECS = List.of(
            new PackageSpec("GOI1", "Kham suc khoe co ban", 450000, "R101A", List.of(tn("QUAY"),
                    lab(2, "Glucose", "XN01", "GLUCOSE"), lab(3, "CBC", "R204A", "CBC"),
                    kham(4, "Kham Noi", "R101A", "HUY", List.of(2, 3)))),
            new PackageSpec("GOI2", "Kham suc khoe tong quat", 550000, "R201B", List.of(tn("QUAY"),
                    lab(2, "Glucose", "XN01", "GLUCOSE"), lab(3, "CBC", "R204A", "CBC"), lab(4, "Creatinin", "R204B", "CREATININ"),
                    kham(5, "Kham tong quat", "R201B", "TUAN", List.of(2, 3, 4)))),
            new PackageSpec("GOI3", "Tu van dinh duong", 270000, "A01", List.of(tn("QUAY"),
                    lab(2, "Glucose", "XN01", "GLUCOSE"), kham(3, "Tu van dinh duong", "A01", "NH", List.of(2)))),
            new PackageSpec("GOI4", "Tam soat dai thao duong", 360000, "R102B", List.of(tn("QUAY"),
                    lab(2, "Glucose", "XN01", "GLUCOSE"), lab(3, "Creatinin", "R204B", "CREATININ"),
                    kham(4, "Kham Noi", "R102B", "HUY", List.of(2, 3)))),
            new PackageSpec("GOI5", "Theo doi than huyet hoc", 430000, "R103B", List.of(tn("QUAY"),
                    lab(2, "CBC", "R204A", "CBC"), lab(3, "Creatinin", "R204B", "CREATININ"),
                    kham(4, "Kham Noi", "R103B", "SON", List.of(2, 3)))),
            new PackageSpec("GOI6", "Kham suc khoe nhanh", 350000, "A02", List.of(tn("QUAY"),
                    lab(2, "CBC", "R204A", "CBC"), kham(3, "Kham tong quat", "A02", "TUAN", List.of(2)))));

    /** Mã gói trong bảng cấu hình nháp (gói 3: bảng ghi "đề xuất đổi KHAM_DINH_DUONG id 8, hoặc mã mới" nên mã này CHƯA chốt). */
    static final Map<String, String> CONFIG_CODES = Map.of("GOI1", "GOI_KSK_CB", "GOI2", "GOI_KSK_TQ", "GOI3", "KHAM_DINH_DUONG",
            "GOI4", "GOI_TIEU_DUONG", "GOI5", "GOI_THAN_HUYET_HOC", "GOI6", "GOI_KHAM_NHANH");
    static final Map<String, String> LAB_CODES = Map.of("GLUCOSE", "PKLT-MW-XN01", "CBC", "XN_MAU_TQ", "CREATININ", "XN_CREATININ");
    /** Khoa của phòng/nhóm theo bảng cấu hình + dữ liệu pk_local (SELECT pk_local 10/11: XN01 thuộc Khoa Khám bệnh; 204A khoa Xét nghiệm; 204B chưa tạo, giả định Xét nghiệm). */
    static final Map<String, String> ROOM_DEPT = Map.of("QUAY", "KB", "XN01", "KB", "R204A", "XN", "R204B", "XN", "R101A", "NOI",
            "R102B", "NOI", "R103B", "NOI", "R201B", "KTQ", "A01", "KB", "A02", "KTQ");
    static final Map<String, String> GROUP_DEPT = Map.of("NH", "KB", "TUAN", "KTQ", "HUY", "NOI", "SON", "NOI");
    static final List<String> DEPT_KEYS = List.of("KB", "NOI", "KTQ", "XN");

    static final List<String> ROOM_KEYS = List.of("QUAY", "XN01", "R204A", "R204B", "R101A", "R102B", "R103B", "R201B", "A01", "A02");
    static final List<String> LAB_KEYS = List.of("GLUCOSE", "CBC", "CREATININ");
    static final List<String> LAB_ROOMS = List.of("XN01", "R204A", "R204B");
    static final List<String> GROUPS = List.of("NH", "TUAN", "HUY", "SON");

    /** Trạng thái dữ liệu của một lượt; các danh sách dùng để dọn đúng ID. */
    public static final class World {
        public String tag;
        public Integer dept;
        /** true: 4 khoa (KB, NOI, KTQ, XN) và mã gói/xét nghiệm theo bảng cấu hình; false: một khoa, mã gắn nhãn lượt. */
        public boolean config;
        /** Chế độ DỮ LIỆU THỬ cho người dùng tự kiểm: tên tiếng Việt, tài khoản đăng nhập được (băm BCrypt này), không dọn khi xong. */
        public String trialHash;
        /** Số chỉ số đo của mỗi xét nghiệm (1 mặc định; 2 cho ca payload form: khoảng "3.9-6.4" và "60-110"). */
        public int paramsPerLab = 1;
        public final Map<String, Integer> depts = new LinkedHashMap<>();
        public final List<Integer> params = new ArrayList<>();
        public Integer degree;
        public Integer adminId;
        public Integer staffId;
        public Integer patientUser;
        public Integer strangerUser;
        public final List<Integer> patients = new ArrayList<>();
        public final Map<String, Integer> rooms = new LinkedHashMap<>();
        public final Map<String, Integer> roomResources = new LinkedHashMap<>();
        public final Map<String, Integer> groupResources = new LinkedHashMap<>();
        public final Map<String, List<Integer>> groupDoctors = new LinkedHashMap<>();
        public final Map<String, List<Integer>> groupDoctorUsers = new LinkedHashMap<>();
        public final List<Integer> labDoctors = new ArrayList<>();
        public final List<Integer> labDoctorUsers = new ArrayList<>();
        /** Bác sĩ phụ dựng riêng cho ca kiểm (cùng khoa nhưng ngoài nhóm...): dọn cùng lượt. */
        public final List<Integer> extraDoctors = new ArrayList<>();
        public final Map<String, Integer> labServices = new LinkedHashMap<>();
        public final List<Pkg> packages = new ArrayList<>();
        public final List<Integer> users = new ArrayList<>();

        List<Integer> allDoctors() {
            List<Integer> all = new ArrayList<>(labDoctors);
            groupDoctors.values().forEach(all::addAll);
            all.addAll(extraDoctors);
            return all;
        }

        List<Integer> packageIds() {
            return packages.stream().map(Pkg::id).toList();
        }

        List<Integer> allResources() {
            List<Integer> all = new ArrayList<>(roomResources.values());
            all.addAll(groupResources.values());
            return all;
        }
    }

    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate tx;
    private final NamedParameterJdbcTemplate jdbc;

    public SixPackageItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public World create(String tag) {
        return create(tag, false);
    }

    public World create(String tag, boolean config) {
        return create(tag, config, 1);
    }

    public World create(String tag, boolean config, int paramsPerLab) {
        return create(tag, config, paramsPerLab, null);
    }

    static final Map<String, String> TRIAL_PACKAGE_NAMES = Map.of("GOI1", "Khám sức khỏe cơ bản", "GOI2", "Khám sức khỏe tổng quát",
            "GOI3", "Tư vấn dinh dưỡng", "GOI4", "Tầm soát đái tháo đường", "GOI5", "Theo dõi thận – huyết học", "GOI6", "Khám sức khỏe nhanh");
    static final Map<String, List<String>> TRIAL_DOCTORS = Map.of("NH", List.of("Phạm Hoàng Nam", "Đinh Thị Mai Hương"),
            "TUAN", List.of("Võ Anh Tuấn", "Võ Anh Tuấn (2)"), "HUY", List.of("Nguyễn Sỹ Quang Huy", "Nguyễn Sỹ Quang Huy (2)"),
            "SON", List.of("Trần Văn Sơn", "Trần Văn Sơn (2)"), "XN", List.of("Nguyễn Bảo Khánh", "Nguyễn Bảo Khánh (2)"));
    static final List<Integer> TRIAL_CAPACITY = List.of(2, 2, 2, 2, 3, 3);

    private boolean trial(World w) {
        return w.trialHash != null;
    }

    public World create(String tag, boolean config, int paramsPerLab, String trialHash) {
        World w = new World();
        w.trialHash = trialHash;
        w.tag = tag;
        w.config = config;
        w.paramsPerLab = paramsPerLab;
        tx.executeWithoutResult(status -> build(w, false));
        return w;
    }

    World createLoaderBase(String tag) {
        World w = new World();
        w.tag = tag;
        w.config = true;
        tx.executeWithoutResult(status -> {
            if (count("SELECT COUNT(*) FROM phong_kham WHERE so_phong IN ('TN02','XN01','204A','101A','A01','A02')", p("unused", 0)) != 0
                    || count("SELECT COUNT(*) FROM dich_vu_kham WHERE ma_dich_vu IN ('PKLT-DV-01','PKLT-MW-XN01','XN_MAU_TQ',"
                    + "'GOI_KSK_CB','KHAM_DINH_DUONG','GOI_TU_VAN_DINH_DUONG','GOI_KHAM_NHANH')", p("unused", 0)) != 0
                    || count("SELECT COUNT(*) FROM nguon_luc WHERE ten LIKE 'D8-PKG nhóm bác sĩ%'", p("unused", 0)) != 0) {
                throw new IllegalStateException("Loader fixture collides with existing rows");
            }
            build(w, true);
        });
        return w;
    }

    /** mysql CLI executes the exact checked-in loader, including DELIMITER and transaction boundaries. */
    void loadClosed(World w) throws Exception {
        Path file = Path.of(System.getProperty("pk.loader.sql")).toAbsolutePath();
        byte[] sql = Files.readAllBytes(file);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sql));
        if (!digest.equals("3d770c13fa40e92bd7e5b2f5a16de64ecd70552333c14f324408e25953a1f7d4")) {
            throw new IllegalStateException("Unreviewed loader SHA");
        }
        String setup = "SET @d8_dept_kb=" + w.depts.get("KB") + ", @d8_dept_ktq=" + w.depts.get("KTQ")
                + ", @d8_dept_noi=" + w.depts.get("NOI") + ", @d8_dept_xn=" + w.depts.get("XN")
                + ", @d8_expect_id_g1=" + w.labServices.get("BASE_G1") + ", @d8_expect_id_nutrition="
                + w.labServices.get("LEGACY8") + ";\n";
        Process process = new ProcessBuilder("docker", "exec", "-i", "pk-local-mysql", "sh", "-c",
                "MYSQL_PWD=\"$MYSQL_ROOT_PASSWORD\" exec mysql -uroot -N -B --default-character-set=utf8mb4 -D pk_booking_it")
                .redirectErrorStream(true).start();
        try {
            try (var in = process.getOutputStream()) {
                in.write(setup.getBytes(StandardCharsets.UTF_8));
                in.write(sql);
            }
            if (!process.waitFor(40, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IllegalStateException("Loader did not finish successfully");
            }
            try (var output = process.getInputStream()) {
                String result = new String(output.readNBytes(4096), StandardCharsets.UTF_8);
                if (result.lines().noneMatch(line -> line.startsWith("D8_LOAD_RESULT\tDA NAP\t"))) {
                    throw new IllegalStateException("Loader did not report a fresh load");
                }
                System.out.println("[IT-loader] verified D8_LOAD_RESULT, sha256=" + digest);
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor();
            }
            captureLoaderRows(w);
        }
    }

    private void captureLoaderRows(World w) {
        for (String key : List.of("GOI1", "GOI3", "GOI6")) {
            String code = "GOI3".equals(key) ? "GOI_TU_VAN_DINH_DUONG" : CONFIG_CODES.get(key);
            PackageSpec spec = SPECS.stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow();
            w.packages.addAll(jdbc.query("SELECT id_dich_vu, id_phien_ban_hien_hanh, gia, ten_dich_vu FROM dich_vu_kham"
                            + " WHERE ma_dich_vu = :code AND id_phien_ban_hien_hanh IS NOT NULL", p("code", code),
                    (rs, i) -> new Pkg(key, rs.getInt(1), rs.getInt(2), rs.getBigDecimal(3), rs.getString(4), List.of(), spec)));
        }
        jdbc.query("SELECT id_phong,id_nguon_luc FROM nguon_luc WHERE id_phong IN (:rooms)",
                p("rooms", w.rooms.values()), (org.springframework.jdbc.core.RowCallbackHandler)
                        rs -> w.roomResources.put(String.valueOf(rs.getInt(1)), rs.getInt(2)));
        for (String group : List.of("NH", "TUAN", "HUY", "XN_KHANH")) {
            List<Integer> ids = jdbc.queryForList("SELECT id_nguon_luc FROM nguon_luc WHERE loai='NHAN_LUC' AND ten LIKE :n",
                    p("n", "D8-PKG nhóm bác sĩ " + group + " (%)"), Integer.class);
            if (!ids.isEmpty()) {
                w.groupResources.put(group, ids.get(0));
            }
        }
    }

    private Integer deptOf(World w, String key) {
        return w.config ? w.depts.get(key) : w.dept;
    }

    private void build(World w, boolean loader) {
        String tag = w.tag;
        w.dept = insert("INSERT INTO khoa_bac_si (ten_khoa, sdt, trang_thai) VALUES (:n, '0000000000', b'1')", p("n", "IT 6GOI khoa " + tag));
        w.depts.put("KB", w.dept);
        if (w.config) {
            for (String key : DEPT_KEYS.subList(1, DEPT_KEYS.size())) {
                w.depts.put(key, insert("INSERT INTO khoa_bac_si (ten_khoa, sdt, trang_thai) VALUES (:n, '0000000000', b'1')",
                        p("n", "IT 6GOI khoa " + key + " " + tag)));
            }
        }
        w.degree = insert("INSERT INTO loai_bang_cap (ten_bang_cap, phi_kham) VALUES (:n, 100000)", p("n", "IT-6GOI-" + tag));
        w.adminId = user("admin", tag, User.Role.ADMIN, w);
        w.staffId = user("letan", tag, User.Role.LE_TAN, w);
        w.patientUser = user("benhnhan", tag, User.Role.BENH_NHAN, w);
        w.strangerUser = user("nguoila", tag, User.Role.BENH_NHAN, w);
        for (int i = 0; i < 10; i++) {
            Patient patient = new Patient();
            patient.setCode(trial(w) ? "BNT-" + (i + 1) : "6G-" + tag + "-" + i);
            patient.setFullName(trial(w) ? "Bệnh nhân thử " + (i + 1) : "IT 6GOI benh nhan " + tag + "-" + i);
            if (trial(w) && i == 0) {
                patient.setPhone(TRIAL_PATIENT_PHONE); // trùng sdt tài khoản benhnhan để đăng nhập tìm được hồ sơ
            }
            entityManager.persist(patient);
            w.patients.add(patient.getId());
        }
        entityManager.flush();
        for (int i = 0; i < 6; i++) {
            jdbc.update("INSERT INTO lien_ket_benh_nhan (id_benh_nhan, id_nguoi_dung, vai_tro, da_xac_thuc) VALUES (:p, :u, :r, b'1')",
                    p("p", w.patients.get(i)).addValue("u", w.patientUser)
                            .addValue("r", trial(w) && i > 0 ? "NGUOI_THAN" : "BAN_THAN")); // chế độ thử: đúng MỘT hồ sơ BAN_THAN (đăng nhập), còn lại người thân
        }
        for (String key : loader ? List.of("QUAY", "XN01", "R204A", "R101A", "A01", "A02") : ROOM_KEYS) {
            String number = loader ? switch (key) { case "QUAY" -> "TN02"; case "R204A" -> "204A"; case "R101A" -> "101A"; default -> key; }
                    : "G" + tag + w.rooms.size();
            Integer room = insert("INSERT INTO phong_kham (ten_phong_kham, so_phong, id_khoa) VALUES (:n, :s, :d)",
                    p("n", "IT 6GOI phong " + key + " " + tag).addValue("s", number)
                            .addValue("d", w.config ? deptOf(w, ROOM_DEPT.get(key)) : w.dept));
            w.rooms.put(key, room);
            if (loader) {
                continue;
            }
            Integer resource = insert("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES ('PHONG', :r, NULL, :n, b'1')",
                    p("r", room).addValue("n", "IT 6GOI " + key + " " + tag));
            w.roomResources.put(key, resource);
            setRoomCapacityAllDay(resource, 10);
        }
        for (int i = 0; i < (loader ? 2 : LAB_KEYS.size()); i++) {
            String key = LAB_KEYS.get(i);
            w.labServices.put(key, insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, version_goi)"
                    + " VALUES (:c, :n, 'XET_NGHIEM', :g, b'1', :r, 0)", p("c", w.config ? LAB_CODES.get(key) : "IT6G-" + key + "-" + tag)
                    .addValue("g", loader ? (i == 0 ? 80000 : 150000) : 0)
                    .addValue("n", trial(w) ? "Xét nghiệm " + key : "IT 6GOI xet nghiem " + key + " " + tag).addValue("r", w.rooms.get(LAB_ROOMS.get(i)))));
            if (w.config) {
                // một chỉ số đo cho mỗi xét nghiệm để luồng nhập kết quả thật có dòng chỉ số (khoảng tham chiếu dạng "min-max")
                addParams(w, w.labServices.get(key), key);
            }
        }
        for (String group : loader ? List.of("NH", "TUAN", "HUY") : GROUPS) {
            if (!loader) {
                w.groupResources.put(group, insert("INSERT INTO nguon_luc (loai, id_phong, id_khoa, ten, hoat_dong) VALUES ('NHAN_LUC', NULL, :d, :n, b'1')",
                        p("d", deptOf(w, GROUP_DEPT.get(group))).addValue("n", "IT 6GOI nhom " + group + " " + tag)));
            }
            w.groupDoctors.put(group, new ArrayList<>());
            w.groupDoctorUsers.put(group, new ArrayList<>());
            for (int i = 0; i < (loader ? 1 : 2); i++) {
                int doctor = doctor(trial(w) ? TRIAL_DOCTORS.get(group).get(i) : "IT 6GOI bac si " + group + i + " " + tag, deptOf(w, GROUP_DEPT.get(group)), w);
                w.groupDoctors.get(group).add(doctor);
                w.groupDoctorUsers.get(group).add(linkUser(doctor, "bs" + group.toLowerCase() + i, w));
            }
        }
        for (int i = 0; i < 2; i++) {
            int doctor = doctor(trial(w) ? TRIAL_DOCTORS.get("XN").get(i) : "IT 6GOI bac si xet nghiem" + i + " " + tag, deptOf(w, "XN"), w);
            w.labDoctors.add(doctor);
            w.labDoctorUsers.add(linkUser(doctor, "bsxn" + i, w));
        }
        if (loader) {
            addLoaderService(w, "BASE_G1", "GOI_KSK_CB", "Gói khám sức khỏe cơ bản", 450000, "R101A");
            addLoaderService(w, "LEGACY8", "KHAM_DINH_DUONG", "Khám tư vấn dinh dưỡng", 200000, "A01");
            addLoaderService(w, "OLD_PACKAGE", "PKLT-DV-01", "Gói khám sức khỏe tổng quát", 150000, null);
            return;
        }
        for (PackageSpec spec : SPECS) {
            Integer id = insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, dang_ban, version_goi)"
                    + " VALUES (:c, :n, 'DICH_VU', :g, b'1', :r, b'1', 0)", p("c", w.config ? CONFIG_CODES.get(spec.key()) : "IT6G-" + spec.key() + "-" + tag)
                    .addValue("n", trial(w) ? TRIAL_PACKAGE_NAMES.get(spec.key()) : "IT 6GOI " + spec.name() + " " + tag).addValue("g", spec.price()).addValue("r", w.rooms.get(spec.roomKey())));
            Integer version = insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia) VALUES (:p, 1, :g)",
                    p("p", id).addValue("g", spec.price()));
            Map<Integer, Integer> stepIds = new LinkedHashMap<>();
            for (StepSpec s : spec.steps()) {
                stepIds.put(s.order(), insert("INSERT INTO buoc_goi (id_phien_ban, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong, id_nguon_luc_nhan_luc,"
                        + " id_dich_vu_xet_nghiem, offset_phut, thoi_luong_phut) VALUES (:v, :o, :t, :n, b'1', :r, :s, :l, :off, :dur)",
                        p("v", version).addValue("o", s.order()).addValue("t", s.type()).addValue("n", s.name())
                                .addValue("r", w.roomResources.get(s.roomKey())).addValue("s", groupKeyOf(s) == null ? null : w.groupResources.get(groupKeyOf(s)))
                                .addValue("l", s.labKey() == null ? null : w.labServices.get(s.labKey()))
                                .addValue("off", s.offset()).addValue("dur", s.duration())));
            }
            for (StepSpec s : spec.steps()) {
                for (int pre : s.prerequisites()) {
                    jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (:a, :b)",
                            p("a", stepIds.get(s.order())).addValue("b", stepIds.get(pre)));
                }
            }
            jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = :v WHERE id_dich_vu = :p", p("v", version).addValue("p", id));
            w.packages.add(new Pkg(spec.key(), id, version, BigDecimal.valueOf(spec.price()), trial(w) ? TRIAL_PACKAGE_NAMES.get(spec.key()) : "IT 6GOI " + spec.name() + " " + tag,
                    List.copyOf(stepIds.values()), spec));
        }
    }

    private void addLoaderService(World w, String key, String code, String name, int price, String roomKey) {
        int id = insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, version_goi)"
                        + " VALUES (:c, :n, 'DICH_VU', :g, b'1', :r, 0)",
                p("c", code).addValue("n", name).addValue("g", price).addValue("r", w.rooms.get(roomKey)));
        w.labServices.put(key, id);
    }

    /** Bác sĩ phụ thuộc khoa {@code deptKey} (KB/NOI/KTQ/XN), có tài khoản; không được phân bổ vào nhóm nào. Trả {doctorId, userId}. */
    public int[] extraDoctor(World w, String label, String deptKey) {
        int[] out = new int[2];
        tx.executeWithoutResult(s -> {
            int doctor = doctor("IT 6GOI bac si phu " + label + " " + w.tag, deptOf(w, deptKey), w);
            w.extraDoctors.add(doctor);
            out[0] = doctor;
            out[1] = linkUser(doctor, "bsphu" + label, w);
        });
        return out;
    }

    /** -Dpk.it.labGroupNH=true: bước Glucose gắn thêm nhóm nhân lực NH (cấu hình của bản chốt: Glucose do nhóm NH thực hiện). Mặc định như cũ (bước xét nghiệm không gắn nhóm). */
    private static String groupKeyOf(StepSpec s) {
        if (s.groupKey() != null) {
            return s.groupKey();
        }
        return Boolean.getBoolean("pk.it.labGroupNH") && "GLUCOSE".equals(s.labKey()) ? "NH" : null;
    }

    private int doctor(String name, Integer dept, World w) {
        return insert("INSERT INTO bac_si (ho_ten, id_khoa, id_bang_cap, trang_thai) VALUES (:n, :d, :g, b'1')",
                p("n", name).addValue("d", dept).addValue("g", w.degree));
    }

    private int linkUser(int doctor, String label, World w) {
        int userId = user(label, w.tag, User.Role.BAC_SI, w);
        jdbc.update("UPDATE bac_si SET id_nguoi_dung = :u WHERE id_bac_si = :d", p("u", userId).addValue("d", doctor));
        return userId;
    }

    private Integer user(String label, String tag, User.Role role, World w) {
        User user = new User();
        if (trial(w)) {
            user.setEmail(label + "@d8pkg-trial.test");
            user.setName("Tài khoản thử " + label);
            user.setPassword(w.trialHash);
            if (label.equals("benhnhan")) {
                user.setPhone(TRIAL_PATIENT_PHONE);
            } else if (label.equals("nguoila")) {
                user.setPhone("0900000002");
            }
        } else {
            user.setEmail("it-6g-" + label + "-" + tag + "@pk-booking-it.test");
            user.setName("IT 6GOI " + label + " " + tag);
        }
        user.setRole(role);
        user.setStatus(true);
        entityManager.persist(user);
        entityManager.flush();
        w.users.add(user.getId());
        return user.getId();
    }

    public void setRoomCapacityAllDay(Integer resource, int capacity) {
        jdbc.update("DELETE FROM suc_chua_nguon_luc WHERE id_nguon_luc = :r", p("r", resource));
        StringBuilder values = new StringBuilder();
        for (int m = 0; m < 24 * 60; m += 30) {
            values.append(values.length() == 0 ? "" : ", ").append("(:r, '").append(LocalTime.of(m / 60, m % 60)).append(":00', :c)");
        }
        jdbc.update("INSERT INTO suc_chua_nguon_luc (id_nguon_luc, khung, suc_chua) VALUES " + values,
                p("r", resource).addValue("c", capacity));
    }

    /** Phân bổ mọi bác sĩ của mọi nhóm vào nhóm của mình ở mọi khung 30' trong ngày. */
    public void allocateAllDay(World w, LocalDate date) {
        tx.executeWithoutResult(s -> {
            for (String group : GROUPS) {
                for (Integer doctor : w.groupDoctors.get(group)) {
                    StringBuilder values = new StringBuilder();
                    for (int m = 0; m < 24 * 60; m += 30) {
                        values.append(values.length() == 0 ? "" : ", ").append("(:doc, :d, '").append(LocalTime.of(m / 60, m % 60)).append(":00', :g)");
                    }
                    jdbc.update("INSERT INTO phan_bo_bac_si (id_bac_si, ngay, khung, id_nguon_luc) VALUES " + values,
                            p("doc", doctor).addValue("d", date).addValue("g", w.groupResources.get(group)));
                }
            }
        });
    }

    /** Dữ liệu cũ: phiên bản hiện hành KHÔNG có bước KHAM (TIEP_NHAN -> KET_LUAN), dựng bằng JDBC (admin API nay đã chặn). */
    public void addLegacyNoExamVersion(World w, int packageId) {
        tx.executeWithoutResult(s -> {
            Integer v = insert("INSERT INTO phien_ban_goi (id_dich_vu, so_phien_ban, gia) VALUES (:p, 99, 100000)", p("p", packageId));
            Integer s1 = insert("INSERT INTO buoc_goi (id_phien_ban, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong, offset_phut, thoi_luong_phut)"
                    + " VALUES (:v, 1, 'TIEP_NHAN', 'Tiep nhan', b'1', :r, 0, 10)", p("v", v).addValue("r", w.roomResources.get("QUAY")));
            Integer s2 = insert("INSERT INTO buoc_goi (id_phien_ban, thu_tu, loai, ten, bat_buoc, id_nguon_luc_phong, id_nguon_luc_nhan_luc, offset_phut,"
                    + " thoi_luong_phut) VALUES (:v, 2, 'KET_LUAN', 'Ket luan', b'1', :r, :g, 30, 30)",
                    p("v", v).addValue("r", w.roomResources.get("A01")).addValue("g", w.groupResources.get("NH")));
            jdbc.update("INSERT INTO buoc_goi_tien_quyet (id_buoc, id_buoc_tien_quyet) VALUES (:a, :b)", p("a", s2).addValue("b", s1));
            jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = :v WHERE id_dich_vu = :p", p("v", v).addValue("p", packageId));
        });
    }

    static final String TRIAL_PATIENT_PHONE = "0900000001";

    /** Mở suất thử cho một ngày: mỗi gói, giờ đến 07:00–22:30 mỗi 30' (rộng hơn bảng cấu hình để thử được mọi giờ trong ngày), sức chứa theo bảng cấu hình. */
    public void openTrialSlots(World w, LocalDate date) {
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < w.packages.size(); i++) {
                for (int m = 7 * 60; m <= 22 * 60 + 30; m += 30) {
                    jdbc.update("INSERT INTO suat_goi_kham (id_dich_vu, ngay, gio_den, suc_chua, trang_thai) VALUES (:p, :d, :t, :c, 'OPEN')",
                            p("p", w.packages.get(i).id()).addValue("d", date).addValue("t", LocalTime.of(m / 60, m % 60).toString() + ":00")
                                    .addValue("c", TRIAL_CAPACITY.get(i)));
                }
            }
        });
    }

    private static final List<String> RANGES = List.of("3.9-6.4", "60-110", "1-10");

    private void addParams(World w, Integer service, String label) {
        for (int i = 0; i < w.paramsPerLab; i++) {
            Integer param = insert("INSERT INTO chi_so_do (ten_chi_so, don_vi, khoang_tham_chieu, phuong_thuc) VALUES (:n, 'u', :r, 'IT')",
                    p("n", "IT 6GOI chi so " + label + i + " " + w.tag).addValue("r", RANGES.get(i)));
            w.params.add(param);
            jdbc.update("INSERT INTO chi_tiet_chi_so_dich_vu (id_dich_vu, id_chi_so) VALUES (:s, :p)", p("s", service).addValue("p", param));
        }
    }

    public Integer addExtraLab(World w) {
        return addExtraLab(w, "PHATSINH", 80000);
    }

    /** Thêm một xét nghiệm ngoài gói (phòng riêng thuộc khoa Xét nghiệm, có {@code paramsPerLab} chỉ số đo) để thử khoản phát sinh. */
    public Integer addExtraLab(World w, String key, int price) {
        Integer[] holder = new Integer[1];
        tx.executeWithoutResult(s -> {
            Integer room = insert("INSERT INTO phong_kham (ten_phong_kham, so_phong, id_khoa) VALUES (:n, :s, :d)",
                    p("n", "IT 6GOI phong " + key + " " + w.tag).addValue("s", "G" + w.tag + "X" + w.rooms.size()).addValue("d", deptOf(w, "XN")));
            w.rooms.put(key, room);
            holder[0] = insert("INSERT INTO dich_vu_kham (ma_dich_vu, ten_dich_vu, loai, gia, trang_thai, id_phong, version_goi)"
                    + " VALUES (:c, :n, 'XET_NGHIEM', :g, b'1', :r, 0)", p("c", "IT6G-" + key + "-" + w.tag).addValue("g", price)
                    .addValue("n", trial(w) ? "Xét nghiệm phát sinh " + key : "IT 6GOI xet nghiem " + key + " " + w.tag).addValue("r", room));
            w.labServices.put(key, holder[0]);
            addParams(w, holder[0], key);
        });
        return holder[0];
    }

    /** Đánh dấu chỉ định xét nghiệm đã hoàn thành bằng JDBC (LabProcessingService là mock trong context IT). */
    public void finishLab(int labOrderId) {
        tx.executeWithoutResult(s -> jdbc.update("UPDATE chi_dinh_xet_nghiem SET trang_thai = 'HOAN_THANH' WHERE id_chi_dinh = :id",
                p("id", labOrderId)));
    }

    public long count(String sql, MapSqlParameterSource params) {
        Long value = jdbc.queryForObject(sql, params, Long.class);
        return value == null ? 0 : value;
    }

    public long holdsOf(List<Integer> appointments) {
        if (appointments.isEmpty()) {
            return 0;
        }
        return count("SELECT COUNT(*) FROM giu_cho WHERE id_dat_lich IN (:a)", p("a", appointments));
    }

    public long holdsOfWorld(World w) {
        return count("SELECT COUNT(*) FROM giu_cho WHERE id_dat_lich IN (SELECT id_dat_lich FROM dat_lich_kham WHERE id_benh_nhan IN (:pt))",
                p("pt", w.patients));
    }

    /** Ô (nguồn lực, ngày, khung) có số giữ vượt sức chứa hiệu lực trong phạm vi lượt. */
    public long overbookedCells(World w) {
        return count("SELECT COUNT(*) FROM (SELECT g.id_nguon_luc, g.ngay, g.khung, COUNT(*) n FROM giu_cho g"
                + " WHERE g.id_nguon_luc IN (:rs) GROUP BY g.id_nguon_luc, g.ngay, g.khung) x JOIN nguon_luc r ON r.id_nguon_luc = x.id_nguon_luc"
                + " WHERE x.n > CASE WHEN r.loai = 'PHONG' THEN COALESCE((SELECT c.suc_chua FROM suc_chua_nguon_luc c"
                + " WHERE c.id_nguon_luc = r.id_nguon_luc AND c.khung = x.khung), 0)"
                + " ELSE (SELECT COUNT(*) FROM phan_bo_bac_si a WHERE a.id_nguon_luc = r.id_nguon_luc AND a.ngay = x.ngay AND a.khung = x.khung) END",
                p("rs", w.allResources()));
    }

    /** Xóa dữ liệu nghiệp vụ phát sinh của lượt (lịch, giữ chỗ, phiếu, hóa đơn, chỉ định, tiến trình, suất, phân bổ). */
    public void resetBusiness(World w) {
        tx.executeWithoutResult(s -> {
            MapSqlParameterSource ids = p("pk", sqlIds(w.packageIds())).addValue("pt", w.patients).addValue("docs", w.allDoctors());
            String records = "SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_benh_nhan IN (:pt)";
            jdbc.update("DELETE FROM tien_trinh_buoc WHERE id_phieu_kham IN (SELECT id_phieu_kham FROM (" + records + ") r)", ids);
            String labsOfRecords = "SELECT id_chi_dinh FROM chi_dinh_xet_nghiem WHERE id_phieu_kham IN (" + records + ")";
            String resultsOfRecords = "SELECT id_ket_qua FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN (" + labsOfRecords + ")";
            jdbc.update("DELETE FROM anh_xet_nghiem WHERE id_ket_qua IN (" + resultsOfRecords + ")", ids);
            jdbc.update("DELETE FROM chi_tiet_ket_qua WHERE id_ket_qua IN (" + resultsOfRecords + ")", ids);
            jdbc.update("DELETE FROM ket_qua_xet_nghiem WHERE id_chi_dinh IN (" + labsOfRecords + ")", ids);
            jdbc.update("DELETE FROM chi_dinh_xet_nghiem WHERE id_phieu_kham IN (SELECT id_phieu_kham FROM (" + records + ") r)", ids);
            jdbc.update("DELETE FROM chi_tiet_hoa_don WHERE id_hoa_don IN (SELECT id_hoa_don FROM (SELECT id_hoa_don FROM"
                    + " hoa_don_thanh_toan WHERE id_benh_nhan IN (:pt)) h)", ids);
            jdbc.update("DELETE FROM hoa_don_thanh_toan WHERE id_benh_nhan IN (:pt)", ids);
            jdbc.update("DELETE FROM phieu_kham_benh WHERE id_benh_nhan IN (:pt)", ids);
            jdbc.update("DELETE FROM dieu_chinh_nguon_luc WHERE id_dat_lich IN (SELECT id_dat_lich FROM (SELECT id_dat_lich FROM dat_lich_kham"
                    + " WHERE id_benh_nhan IN (:pt)) a)", ids);
            jdbc.update("DELETE FROM giu_cho WHERE id_dat_lich IN (SELECT id_dat_lich FROM (SELECT id_dat_lich FROM dat_lich_kham"
                    + " WHERE id_benh_nhan IN (:pt)) a)", ids);
            jdbc.update("DELETE FROM dat_lich_kham WHERE id_benh_nhan IN (:pt)", ids);
            jdbc.update("DELETE FROM suat_goi_kham WHERE id_dich_vu IN (:pk)", ids);
            jdbc.update("DELETE FROM phan_bo_bac_si WHERE id_bac_si IN (:docs)", ids);
            jdbc.update("DELETE FROM nghi_phep WHERE id_bac_si IN (:docs)", ids);
        });
    }

    /** Dọn toàn bộ dữ liệu của lượt theo thứ tự khóa ngoại; chỉ theo ID của lượt. */
    public void cleanup(World w) {
        resetBusiness(w);
        tx.executeWithoutResult(s -> {
            List<Integer> labs = List.copyOf(w.labServices.values());
            MapSqlParameterSource ids = p("pk", sqlIds(w.packageIds())).addValue("docs", w.allDoctors()).addValue("rs", sqlIds(w.allResources()))
                    .addValue("rooms", List.copyOf(w.rooms.values())).addValue("users", w.users).addValue("pt", w.patients)
                    .addValue("labs", labs).addValue("depts", List.copyOf(w.depts.values())).addValue("degree", w.degree)
                    .addValue("params", w.params.isEmpty() ? List.of(-1) : w.params);
            jdbc.update("DELETE FROM chi_tiet_chi_so_dich_vu WHERE id_dich_vu IN (:labs)", ids);
            jdbc.update("DELETE FROM chi_so_do WHERE id IN (:params)", ids);
            jdbc.update("UPDATE dich_vu_kham SET id_phien_ban_hien_hanh = NULL WHERE id_dich_vu IN (:pk)", ids);
            jdbc.update("DELETE FROM buoc_goi_tien_quyet WHERE id_buoc IN (SELECT id_buoc FROM (SELECT b.id_buoc FROM buoc_goi b"
                    + " JOIN phien_ban_goi v ON v.id_phien_ban = b.id_phien_ban WHERE v.id_dich_vu IN (:pk)) x)", ids);
            jdbc.update("DELETE FROM buoc_goi WHERE id_phien_ban IN (SELECT id_phien_ban FROM (SELECT id_phien_ban FROM phien_ban_goi"
                    + " WHERE id_dich_vu IN (:pk)) x)", ids);
            jdbc.update("DELETE FROM phien_ban_goi WHERE id_dich_vu IN (:pk)", ids);
            jdbc.update("DELETE FROM suc_chua_nguon_luc WHERE id_nguon_luc IN (:rs)", ids);
            jdbc.update("DELETE FROM nguon_luc WHERE id_nguon_luc IN (:rs)", ids);
            jdbc.update("DELETE FROM dich_vu_kham WHERE id_dich_vu IN (:pk) OR id_dich_vu IN (:labs)", ids);
            jdbc.update("DELETE FROM lien_ket_benh_nhan WHERE id_nguoi_dung IN (:users) OR id_benh_nhan IN (:pt)", ids);
            jdbc.update("DELETE FROM lich_lam_viec_bac_si WHERE id_bac_si IN (:docs)", ids);
            jdbc.update("DELETE FROM bac_si WHERE id_bac_si IN (:docs)", ids);
            jdbc.update("DELETE FROM phong_kham WHERE id_phong_kham IN (:rooms)", ids);
            jdbc.update("DELETE FROM loai_bang_cap WHERE id_bang_cap = :degree", ids);
            jdbc.update("DELETE FROM khoa_bac_si WHERE id_khoa IN (:depts)", ids);
            jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung IN (:users)", ids);
            jdbc.update("DELETE FROM benh_nhan WHERE id_benh_nhan IN (:pt)", ids);
        });
    }

    /** Số dòng còn sót của lượt (phải bằng 0 sau cleanup). */
    public long remaining(World w) {
        MapSqlParameterSource ids = p("pk", sqlIds(w.packageIds())).addValue("pt", w.patients).addValue("docs", w.allDoctors())
                .addValue("rs", sqlIds(w.allResources())).addValue("labs", List.copyOf(w.labServices.values())).addValue("users", w.users);
        return count("SELECT (SELECT COUNT(*) FROM dat_lich_kham WHERE id_benh_nhan IN (:pt))"
                + " + (SELECT COUNT(*) FROM phieu_kham_benh WHERE id_benh_nhan IN (:pt))"
                + " + (SELECT COUNT(*) FROM benh_nhan WHERE id_benh_nhan IN (:pt))"
                + " + (SELECT COUNT(*) FROM dich_vu_kham WHERE id_dich_vu IN (:pk) OR id_dich_vu IN (:labs))"
                + " + (SELECT COUNT(*) FROM nguon_luc WHERE id_nguon_luc IN (:rs))"
                + " + (SELECT COUNT(*) FROM bac_si WHERE id_bac_si IN (:docs))"
                + " + (SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung IN (:users))", ids);
    }

    private static List<Integer> sqlIds(List<Integer> ids) {
        return ids.isEmpty() ? List.of(-1) : ids; // không sinh IN () khi chưa nạp gói/nguồn lực
    }

    private Integer insert(String sql, MapSqlParameterSource params) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(sql, params, keys, new String[]{"GENERATED_KEY"});
        return keys.getKey().intValue();
    }

    private static MapSqlParameterSource p(String name, Object value) {
        return new MapSqlParameterSource(name, value);
    }
}
