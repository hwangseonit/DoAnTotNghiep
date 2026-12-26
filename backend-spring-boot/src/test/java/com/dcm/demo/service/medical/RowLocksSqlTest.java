package com.dcm.demo.service.medical;

import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.Patient;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;
import org.hibernate.engine.spi.EffectiveEntityGraph;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.graph.GraphSemantic;
import org.hibernate.graph.spi.RootGraphImplementor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * MEDICAL-WORKFLOW-LOCK-FIX-1 — hình dạng SQL khóa do {@link RowLocks} PRODUCTION sinh ra, chạy trên Hibernate 6.6 THẬT với
 * MySQLDialect, nhưng JDBC là bản giả (không DB): mọi câu SQL gửi xuống được ghi lại, kết quả là một dòng giá trị giả hoặc
 * không dòng/lỗi theo kịch bản. Chứng minh ở mức SQL sinh ra: câu có {@code FOR UPDATE} chỉ chạm bảng mục tiêu (không join
 * quan hệ EAGER), dòng mục tiêu được khóa bằng câu một bảng TRƯỚC khi nạp/nâng khóa entity, dòng biến mất trả null thay vì
 * lỗi Hibernate, lỗi khác giữ nguyên. KHÔNG chứng minh ngữ nghĩa khóa/đọc hiện hành của InnoDB — phần đó thuộc MySQL IT.
 */
class RowLocksSqlTest {
    static final int ID = 7;
    static FakeJdbc jdbc;
    static LocalContainerEntityManagerFactoryBean factoryBean;
    static EntityManagerFactory emf;

    @BeforeAll
    static void boot() {
        jdbc = new FakeJdbc();
        factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(jdbc.dataSource());
        factoryBean.setPackagesToScan("com.dcm.demo.model");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        Map<String, Object> props = new HashMap<>();
        props.put("hibernate.dialect", "org.hibernate.dialect.MySQLDialect");
        props.put("jakarta.persistence.database-product-name", "MySQL");
        props.put("jakarta.persistence.database-major-version", "8");
        props.put("jakarta.persistence.database-minor-version", "4");
        props.put("hibernate.boot.allow_jdbc_metadata_access", "false");
        props.put("hibernate.hbm2ddl.auto", "none");
        props.put("hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy");
        props.put("hibernate.implicit_naming_strategy", "org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy");
        factoryBean.setJpaPropertyMap(props);
        factoryBean.afterPropertiesSet();
        emf = factoryBean.getObject();
    }

    @AfterAll
    static void close() {
        if (factoryBean != null) {
            factoryBean.destroy();
        }
    }

    @BeforeEach
    void reset() {
        jdbc.behavior = sql -> 1;
        jdbc.prepared.clear();
        jdbc.binds.clear();
    }

    // ===================================================================== LOCK-FIX-2: căn cứ quyền theo khoa

    /**
     * Căn cứ quyền đọc bằng khóa CHIA SẺ một bảng: bác sĩ theo id tăng dần (đầu vào không sắp xếp), rồi dịch vụ, rồi phòng lấy
     * từ dịch vụ vừa đọc khóa; không có câu FOR UPDATE, không join.
     */
    @Test
    void departmentBasisUsesSingleTableSharedLocksInTheCommonOrder() {
        inTransaction(em -> {
            RowLocks locks = new RowLocks(em);
            Map<Integer, RowLocks.DoctorBasis> doctors = locks.doctorBases(List.of(9, ID));
            RowLocks.ServiceBasis service = locks.serviceBasis(ID).orElseThrow();
            jdbc.prepared.forEach(s -> System.out.println("[ROWLOCKS-SQL] basis: " + s));

            assertThat(doctors).containsOnlyKeys(ID, 9);
            assertThat(doctors.get(ID)).isEqualTo(new RowLocks.DoctorBasis(ID, ID, true));
            assertThat(service).isEqualTo(new RowLocks.ServiceBasis(ID, false, ID, ID));
            assertThat(jdbc.prepared).hasSize(4).allSatisfy(s -> {
                String l = s.toLowerCase(Locale.ROOT);
                assertThat(l).endsWith("for share").doesNotContain("for update").doesNotContain(" join ");
                assertThat(tablesOf(s)).hasSize(1);
            });
            assertThat(jdbc.prepared.stream().map(s -> tablesOf(s).iterator().next()).toList())
                    .containsExactly("bac_si", "bac_si", "dich_vu_kham", "phong_kham");
            assertThat(jdbc.binds).as("bác sĩ khóa theo id tăng dần").containsSubsequence(
                    jdbc.prepared.get(0) + " <- " + ID, jdbc.prepared.get(1) + " <- 9");
        });
    }

    @Test
    void missingBasisRowsAreAbsentAndARoomlessServiceTakesNoRoomLock() {
        inTransaction(em -> {
            RowLocks locks = new RowLocks(em);
            jdbc.behavior = sql -> tablesOf(sql).contains("bac_si") || tablesOf(sql).contains("dich_vu_kham") ? 0 : 1;
            assertThat(locks.doctorBases(List.of(ID))).isEmpty();
            assertThat(locks.doctorBasis(ID)).isEmpty();
            assertThat(locks.serviceBasis(ID)).isEmpty();
            assertThat(jdbc.prepared).noneMatch(s -> tablesOf(s).contains("phong_kham"));
        });
    }

    @Test
    void serviceRoutingProjectionsTakeNoLock() {
        inTransaction(em -> {
            RowLocks locks = new RowLocks(em);
            assertThat(locks.serviceIdOfRecord(ID)).contains(ID);
            assertThat(locks.serviceIdOfLab(ID)).contains(ID);
            assertThat(locks.serviceIdOfRecord(null)).isEmpty();
            jdbc.prepared.forEach(s -> System.out.println("[ROWLOCKS-SQL] routing: " + s));
            assertThat(jdbc.prepared).hasSize(2).allSatisfy(s -> {
                String l = s.toLowerCase(Locale.ROOT);
                assertThat(l).doesNotContain("for update").doesNotContain("for share");
            });
        });
    }

    private void inTransaction(Consumer<EntityManager> body) {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            body.accept(em);
        } finally {
            if (em.getTransaction().isActive()) {
                em.getTransaction().rollback();
            }
            em.close();
        }
    }

    private static List<String> locking(List<String> sql) {
        return sql.stream().filter(s -> s.toLowerCase(Locale.ROOT).contains("for update")).toList();
    }

    private static final Pattern TABLE = Pattern.compile("\\b(?:from|join)\\s+([a-z_]+)", Pattern.CASE_INSENSITIVE);

    static Set<String> tablesOf(String sql) {
        Set<String> tables = new TreeSet<>();
        Matcher m = TABLE.matcher(sql);
        while (m.find()) {
            tables.add(m.group(1).toLowerCase(Locale.ROOT));
        }
        return tables;
    }

    /** method → (bảng mục tiêu, cột khóa) của các lời khóa một dòng. */
    static Map<String, String[]> targets() {
        Map<String, String[]> t = new LinkedHashMap<>();
        t.put("record", new String[]{"phieu_kham_benh", "id_phieu_kham"});
        t.put("lab", new String[]{"chi_dinh_xet_nghiem", "id_chi_dinh"});
        t.put("prescription", new String[]{"don_thuoc", "id_don_thuoc"});
        t.put("prescriptionDetail", new String[]{"chi_tiet_don_thuoc", "id_chi_tiet"});
        t.put("resultDetail", new String[]{"chi_tiet_ket_qua", "id"});
        t.put("invoice", new String[]{"hoa_don_thanh_toan", "id_hoa_don"});
        t.put("patient", new String[]{"benh_nhan", "id_benh_nhan"});
        t.put("doctor", new String[]{"bac_si", "id_bac_si"});
        t.put("healthPlan", new String[]{"dich_vu_kham", "id_dich_vu"});
        return t;
    }

    static Object call(RowLocks locks, String method) {
        return switch (method) {
            case "record" -> locks.record(ID);
            case "lab" -> locks.lab(ID);
            case "prescription" -> locks.prescription(ID);
            case "prescriptionDetail" -> locks.prescriptionDetail(ID);
            case "resultDetail" -> locks.resultDetail(ID);
            case "invoice" -> locks.invoice(ID);
            case "patient" -> locks.patient(ID);
            case "doctor" -> locks.doctor(ID);
            case "healthPlan" -> locks.healthPlan(ID);
            case "labsOfRecord" -> locks.labsOfRecord(ID);
            case "resultOfLab" -> locks.resultOfLab(ID);
            case "prescriptionOfRecord" -> locks.prescriptionOfRecord(ID);
            case "invoiceOfRecord" -> locks.invoiceOfRecord(ID);
            case "invoiceLines" -> locks.invoiceLines(ID);   // MW-LAB-DUPLICATE-1
            default -> throw new IllegalArgumentException(method);
        };
    }

    // ===================================================================== phạm vi khóa (K4)

    @Test
    void everySingleRowLockTouchesOnlyItsTargetTableAndLocksTheRowFirst() {
        Map<String, String> problems = new LinkedHashMap<>();
        targets().forEach((method, target) -> inTransaction(em -> {
            jdbc.prepared.clear();
            Object result = call(new RowLocks(em), method);
            jdbc.prepared.forEach(s -> System.out.println("[ROWLOCKS-SQL] " + method + ": " + s));
            List<String> lockingSql = locking(jdbc.prepared);
            List<String> bad = new ArrayList<>();
            if (result == null) {
                bad.add("không nạp được entity");
            }
            if (lockingSql.isEmpty()) {
                bad.add("không có câu khóa");
            } else {
                String first = lockingSql.get(0).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
                String expected = ("select " + target[1] + " from " + target[0] + " where " + target[1] + " = ? for update");
                if (!first.equals(expected)) {
                    bad.add("câu khóa đầu tiên không phải khóa đúng dòng mục tiêu: " + first);
                }
            }
            for (String s : lockingSql) {
                if (s.toLowerCase(Locale.ROOT).contains(" join ") || !tablesOf(s).equals(Set.of(target[0]))) {
                    bad.add("câu khóa chạm bảng khác " + tablesOf(s) + ": " + s);
                }
            }
            if (!bad.isEmpty()) {
                problems.put(method, String.join(" | ", bad));
            }
        }));
        assertThat(problems).as("lời khóa một dòng phải khóa đúng dòng mục tiêu bằng câu một bảng, không lan sang bảng join").isEmpty();
    }

    @Test
    void lockedSetsTouchOnlyTheirOwnTable() {
        Map<String, String> owner = Map.of("labsOfRecord", "chi_dinh_xet_nghiem", "resultOfLab", "ket_qua_xet_nghiem",
                "prescriptionOfRecord", "don_thuoc", "invoiceOfRecord", "hoa_don_thanh_toan",
                "invoiceLines", "chi_tiet_hoa_don");
        Map<String, String> problems = new LinkedHashMap<>();
        owner.forEach((method, table) -> inTransaction(em -> {
            jdbc.prepared.clear();
            call(new RowLocks(em), method);
            jdbc.prepared.forEach(s -> System.out.println("[ROWLOCKS-SQL] " + method + ": " + s));
            List<String> lockingSql = locking(jdbc.prepared);
            if (lockingSql.isEmpty()) {
                problems.put(method, "không có câu khóa");
            }
            for (String s : lockingSql) {
                if (s.toLowerCase(Locale.ROOT).contains(" join ") || !tablesOf(s).equals(Set.of(table))) {
                    problems.merge(method, "câu khóa chạm " + tablesOf(s) + ": " + s, (a, b) -> a + " | " + b);
                }
            }
        }));
        assertThat(problems).as("đọc khóa tập bản ghi con chỉ khóa bảng của chính nó").isEmpty();
    }

    @Test
    void cascadeRefreshOfInitializedChildCollectionsDoesNotLockChildRows() {
        Map<String, String> problems = new LinkedHashMap<>();
        // gói có chi tiết (chi_tiet_dich_vu → dịch vụ thành phần) và đơn có chi tiết (→ thuốc), collection đã khởi tạo trước khi khóa
        Map<String, Consumer<EntityManager>> preload = new LinkedHashMap<>();
        preload.put("healthPlan", em -> em.find(com.dcm.demo.model.HealthPlan.class, ID).getHealthPlanDetails().size());
        preload.put("prescription", em -> em.find(com.dcm.demo.model.Prescription.class, ID).getPrescriptionDetails().size());
        preload.forEach((method, load) -> inTransaction(em -> {
            load.accept(em);
            jdbc.prepared.clear();
            call(new RowLocks(em), method);
            jdbc.prepared.forEach(s -> System.out.println("[ROWLOCKS-SQL] cascade " + method + ": " + s));
            String table = targets().get(method)[0];
            for (String s : locking(jdbc.prepared)) {
                if (!tablesOf(s).equals(Set.of(table))) {
                    problems.merge(method, "câu khóa chạm " + tablesOf(s) + ": " + s, (a, b) -> a + " | " + b);
                }
            }
        }));
        assertThat(problems).as("refresh lan theo cascade không khóa dòng con/bảng khác").isEmpty();
    }

    @Test
    void targetTablesMatchTheEntityMapping() {
        RowLocks.TARGETS.forEach((type, target) -> {
            assertThat(type.getAnnotation(jakarta.persistence.Table.class).name()).as(type.getSimpleName()).isEqualTo(target.table());
            java.lang.reflect.Field id = java.util.Arrays.stream(type.getDeclaredFields())
                    .filter(f -> f.isAnnotationPresent(jakarta.persistence.Id.class)).findFirst().orElseThrow();
            assertThat(id.getAnnotation(jakarta.persistence.Column.class).name()).as(type.getSimpleName()).isEqualTo(target.idColumn());
        });
        assertThat(RowLocks.TARGETS).hasSize(targets().size());
    }

    // ===================================================================== dữ liệu hiện hành sau khóa

    @Test
    void preloadedRecordIsReloadedByALockingSelectOfItsOwnRowAfterTheRowLock() {
        inTransaction(em -> {
            MedicalRecord preloaded = em.find(MedicalRecord.class, ID); // nạp thường (có thể join EAGER, không khóa)
            assertThat(preloaded).isNotNull();
            jdbc.prepared.clear();

            MedicalRecord locked = new RowLocks(em).record(ID);

            assertThat(locked).as("cùng instance trong persistence context").isSameAs(preloaded);
            List<String> lockingSql = locking(jdbc.prepared);
            assertThat(lockingSql).as("khóa dòng rồi đọc khóa đủ cột của chính dòng đó để ghi đè trạng thái đã nạp").hasSizeGreaterThanOrEqualTo(2);
            assertThat(lockingSql.get(0).toLowerCase(Locale.ROOT)).startsWith("select id_phieu_kham from phieu_kham_benh");
            assertThat(lockingSql.subList(1, lockingSql.size()))
                    .anySatisfy(s -> assertThat(s.toLowerCase(Locale.ROOT)).contains("trang_thai").contains("id_bac_si"))
                    .allSatisfy(s -> assertThat(tablesOf(s)).containsExactly("phieu_kham_benh"));
        });
    }

    // ===================================================================== dòng biến mất (G2)

    @Test
    void managedEntityWhoseRowVanishedReturnsNullInsteadOfAHibernateStaleStateError() {
        inTransaction(em -> {
            Patient preloaded = em.find(Patient.class, ID);
            assertThat(preloaded).isNotNull();
            // từ đây, mọi câu đọc khóa của benh_nhan không còn dòng (bị xóa và commit trong lúc chờ khóa)
            jdbc.behavior = sql -> isLockingOn(sql, "benh_nhan") ? 0 : 1;

            Throwable thrown = catchThrowable(() -> assertThat(new RowLocks(em).patient(ID)).isNull());

            assertThat(thrown).as("dòng biến mất phải về null để caller trả lỗi nghiệp vụ hiện có (MR_404_PATIENT)").isNull();
            assertThat(locking(jdbc.prepared)).as("chỉ đúng một câu khóa dòng mục tiêu, không nâng khóa entity đang quản lý")
                    .singleElement().satisfies(s -> assertThat(tablesOf(s)).containsExactly("benh_nhan"));
        });
    }

    @Test
    void lockErrorsOtherThanAMissingRowAreNotTurnedIntoNull() {
        inTransaction(em -> {
            jdbc.behavior = sql -> isLockingOn(sql, "benh_nhan") ? new SQLException("lock wait timeout", "HY000", 1205) : 1;

            Throwable thrown = catchThrowable(() -> new RowLocks(em).patient(ID));

            assertThat(thrown).as("hết thời gian chờ khóa giữ nguyên là lỗi").isInstanceOf(PersistenceException.class);
        });
    }

    @Test
    void aRowSeenByTheRowLockButNotByTheEntityReloadIsAnErrorNotNull() {
        inTransaction(em -> {
            // câu khóa dòng (một cột) thấy dòng, câu nạp lại entity (đủ cột) không thấy: không được che thành null
            jdbc.behavior = sql -> isLockingOn(sql, "benh_nhan") && !sql.toLowerCase(Locale.ROOT).startsWith("select id_benh_nhan from") ? 0 : 1;

            Throwable thrown = catchThrowable(() -> new RowLocks(em).patient(ID));

            assertThat(thrown).isNotNull();
        });
    }

    @Test
    void callerEntityGraphIsRestoredAfterLocking() {
        inTransaction(em -> {
            EffectiveEntityGraph effective = em.unwrap(SessionImplementor.class).getLoadQueryInfluencers().getEffectiveEntityGraph();
            RootGraphImplementor<?> callerGraph = (RootGraphImplementor<?>) em.createEntityGraph(Patient.class);
            effective.applyGraph(callerGraph, GraphSemantic.LOAD);

            new RowLocks(em).record(ID);

            assertThat(effective.getGraph()).isSameAs(callerGraph);
            assertThat(effective.getSemantic()).isEqualTo(GraphSemantic.LOAD);
            effective.clear();
        });
    }

    static boolean isLockingOn(String sql, String table) {
        return sql.toLowerCase(Locale.ROOT).contains("for update") && tablesOf(sql).contains(table);
    }

    // ===================================================================== JDBC giả

    /** JDBC giả tối thiểu: ghi SQL, trả N dòng mà mọi cột số = {@link #ID}, chuỗi/ngày/số thập phân = NULL. */
    static final class FakeJdbc {
        final List<String> prepared = new CopyOnWriteArrayList<>();
        final List<String> binds = new CopyOnWriteArrayList<>();
        volatile Function<String, Object> behavior = sql -> 1;

        /** Số cột của câu SELECT native (để Hibernate trả Object[] đúng số cột); câu do Hibernate sinh không dùng metadata. */
        static int columnsOf(String sql) {
            Matcher m = Pattern.compile("(?is)^\\s*select\\s+(.*?)\\s+from\\s").matcher(sql);
            return m.find() ? m.group(1).split(",").length : 1;
        }

        DataSource dataSource() {
            return proxy(DataSource.class, (name, args) -> switch (name) {
                case "getConnection" -> connection();
                default -> null;
            });
        }

        private Connection connection() {
            boolean[] autoCommit = {true};
            Connection[] self = new Connection[1];
            self[0] = proxy(Connection.class, (name, args) -> switch (name) {
                case "prepareStatement" -> statement((String) args[0], self[0]);
                case "getAutoCommit" -> autoCommit[0];
                case "setAutoCommit" -> { autoCommit[0] = (Boolean) args[0]; yield null; }
                case "isValid" -> true;
                case "getTransactionIsolation" -> Connection.TRANSACTION_REPEATABLE_READ;
                case "getMetaData" -> proxy(DatabaseMetaData.class, (n, a) -> switch (n) {
                    case "getDatabaseProductName" -> "MySQL";
                    case "getDatabaseProductVersion" -> "8.4.11";
                    case "getDatabaseMajorVersion" -> 8;
                    case "getDatabaseMinorVersion" -> 4;
                    default -> null;
                });
                default -> null;
            });
            return self[0];
        }

        private PreparedStatement statement(String sql, Connection connection) {
            prepared.add(sql);
            return proxy(PreparedStatement.class, (name, args) -> switch (name) {
                case "setInt", "setObject", "setLong" -> { binds.add(sql + " <- " + args[1]); yield null; }
                case "executeQuery", "getResultSet" -> resultSet(sql);
                case "execute" -> true;
                case "executeUpdate" -> 1;
                case "getUpdateCount" -> -1;
                case "getConnection" -> connection;
                default -> null;
            });
        }

        private ResultSet resultSet(String sql) throws SQLException {
            Object outcome = behavior.apply(sql);
            if (outcome instanceof SQLException e) {
                throw e;
            }
            int rows = (Integer) outcome;
            int[] row = {0};
            boolean[] lastNull = {false};
            return proxy(ResultSet.class, (name, args) -> switch (name) {
                case "next" -> ++row[0] <= rows;
                case "getInt", "getLong", "getShort", "getByte" -> {
                    lastNull[0] = false;
                    yield switch (name) {
                        case "getLong" -> (long) ID;
                        case "getShort" -> (short) ID;
                        case "getByte" -> (byte) ID;
                        default -> ID;
                    };
                }
                case "getBoolean" -> { lastNull[0] = false; yield false; }
                case "getDouble", "getFloat" -> { lastNull[0] = false; yield name.equals("getDouble") ? 0d : 0f; }
                case "getObject" -> {
                    Object v = null;
                    if (args.length > 1 && args[1] instanceof Class<?> c) {
                        if (c == Integer.class) v = ID;
                        else if (c == Long.class) v = (long) ID;
                        else if (c == Boolean.class) v = false;
                    }
                    lastNull[0] = v == null;
                    yield v;
                }
                case "wasNull" -> lastNull[0];
                case "findColumn" -> 1;
                case "getMetaData" -> proxy(ResultSetMetaData.class, (n, a) -> switch (n) {
                    case "getColumnCount" -> columnsOf(sql);
                    case "getColumnType" -> Types.INTEGER;
                    case "getColumnLabel", "getColumnName" -> "c" + a[0];
                    case "getColumnTypeName" -> "INT";
                    case "getColumnClassName" -> "java.lang.Integer";
                    case "getPrecision" -> 10;
                    case "isNullable" -> ResultSetMetaData.columnNullable;
                    default -> null;
                });
                default -> { lastNull[0] = true; yield null; }
            });
        }

        @FunctionalInterface
        interface Handler {
            Object handle(String name, Object[] args) throws Throwable;
        }

        @SuppressWarnings("unchecked")
        static <T> T proxy(Class<T> type, Handler handler) {
            return (T) Proxy.newProxyInstance(RowLocksSqlTest.class.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
                Object[] args = a == null ? new Object[0] : a;
                switch (m.getName()) {
                    case "unwrap" -> throw new SQLException("unwrap không hỗ trợ");
                    case "isWrapperFor" -> { return false; }
                    case "toString" -> { return "Fake" + type.getSimpleName(); }
                    case "hashCode" -> { return System.identityHashCode(p); }
                    case "equals" -> { return p == args[0]; }
                    default -> { }
                }
                Object v = handler.handle(m.getName(), args);
                if (v == null && m.getReturnType().isPrimitive()) {
                    Class<?> r = m.getReturnType();
                    if (r == boolean.class) return false;
                    if (r == void.class) return null;
                    if (r == long.class) return 0L;
                    if (r == double.class) return 0d;
                    if (r == float.class) return 0f;
                    if (r == short.class) return (short) 0;
                    if (r == byte.class) return (byte) 0;
                    return 0;
                }
                return v;
            });
        }
    }
}
