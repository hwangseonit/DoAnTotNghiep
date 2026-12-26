package com.dcm.demo.service.impl;

import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.LabOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Chặn tái xuất hiện cách nhận diện "Phí khám bệnh" bằng ID 1. Mẫu chỉ nhắm vào ngữ cảnh dịch vụ khám (healthPlan,
 * buildInvoiceDetail, JPQL h.id) — không cấm literal 1 nói chung, không cấm findById(1) cho dịch vụ thường
 * (ví dụ findById(request.getHealthPlanId()) vẫn hợp lệ). Bỏ qua dòng comment.
 * <p>
 * Chỉ đọc các file trong {@link #SCOPE} (allowlist phạm vi T1b); không duyệt thư mục. Đường dẫn được lọc trước khi
 * chuyển tới hàm đọc, file nhạy cảm ({@link #isDenied}) không bao giờ được đọc. Thông báo vi phạm chỉ gồm
 * file:dòng và loại vi phạm, không chứa nội dung source.
 */
class ExamFeeSentinelGuardTest {

    /** Allowlist: các lớp từng chứa hoặc thuộc phạm vi nhận diện phí khám, tương đối với gói com.dcm.demo. */
    static final List<String> SCOPE = List.of(
            "model/HealthPlan.java",
            "repository/ExaminationServiceRepository.java",
            "repository/LabOrderRepository.java",
            "service/interfaces/HealthPlanService.java",
            "service/impl/HealthPlanServiceImpl.java",
            "service/impl/InvoiceServiceImpl.java",
            "service/impl/MedicalRecordServiceImpl.java",
            "service/impl/LabOrderServiceImpl.java",
            "service/impl/AppointmentServiceImpl.java",
            "service/impl/ParamServiceImpl.java");

    static final Path SOURCE_ROOT = Path.of("src", "main", "java", "com", "dcm", "demo");

    /** Tên file không bao giờ được đọc, kể cả khi bị thêm nhầm vào allowlist. */
    static final Set<String> DENIED_NAMES = Set.of("payosservice.java", "cryptoconfig.java");

    static final Map<String, Pattern> FORBIDDEN = new LinkedHashMap<>();

    static {
        FORBIDDEN.put("so sánh ID dịch vụ với 1", Pattern.compile("(?i)healthPlan\\w*(\\(\\))?\\.getId\\(\\)\\s*(==|!=)\\s*1\\b"));
        FORBIDDEN.put("equals(1) trên ID dịch vụ", Pattern.compile("(?i)healthPlan\\w*(\\(\\))?\\.getId\\(\\)\\.equals\\(\\s*1\\s*\\)"));
        FORBIDDEN.put("healthPlanId so với 1", Pattern.compile("(?i)\\bhealthPlanId\\s*(==|!=)\\s*1\\b"));
        FORBIDDEN.put("tra phí khám bằng findById(1)", Pattern.compile("(?i)healthPlanService\\.findById\\(\\s*1\\s*\\)"));
        FORBIDDEN.put("dòng hóa đơn gán cứng ID 1", Pattern.compile("buildInvoiceDetail\\([^,()]+,\\s*1\\s*,"));
        FORBIDDEN.put("HealthPlan tạm mang ID 1", Pattern.compile("(?i)healthPlan\\w*\\.setId\\(\\s*1\\s*\\)"));
        FORBIDDEN.put("JPQL loại trừ h.id = 1", Pattern.compile("(?i)\\bh\\.id\\s*(!=|<>|=)\\s*1\\b"));
    }

    /** Các dòng gốc trước T1b — guard phải bắt được (chống guard rỗng). */
    static final List<String> ORIGINAL_SENTINELS = List.of(
            "if (healthPlan != null && healthPlan.getType().equals(HealthPlan.ServiceType.DICH_VU) && healthPlan.getId() != 1) {",
            "if (healthPlan != null && healthPlan.getId() != 1) {",
            "buildInvoiceDetail(invoice, 1, doctor.getDegree().getExaminationFee(), status, Invoice.PaymentMethod.CHUYEN_KHOAN, BigDecimal.ZERO);",
            "if (healthPlanId != null && healthPlanId != 1) {",
            "HealthPlan healthPlan = healthPlanService.findById(1);",
            "healthPlan.setId(1);",
            "if (healthPlan.getId() == 1) {",
            ".filter(it -> !it.getHealthPlan().getId().equals(1))",
            "AND (h.id != 1)");

    /** Các dòng hợp lệ không được bị bắt nhầm. */
    static final List<String> LEGITIMATE = List.of(
            "HealthPlan healthPlan = healthPlanService.findById(request.getHealthPlanId());",
            "if (healthPlanId == null || healthPlanId == 0) {",
            "if (request.getHealthPlanId() != null && request.getHealthPlanId() > 0) {",
            "CASE WHEN a.status = 'DA_XAC_NHAN' THEN 1 ELSE 0 END",
            "Integer id = Integer.parseInt(data.getDescription().substring(3));",
            "AND (h.code IS NULL OR UPPER(h.code) <> UPPER(:excludedCode))",
            "buildInvoiceDetail(invoice, examFee.getId(), fee, status, method, BigDecimal.ZERO);",
            "HealthPlan plan = healthPlanService.findById(11);");

    private static String violationOf(String line) {
        return FORBIDDEN.entrySet().stream()
                .filter(e -> e.getValue().matcher(line).find())
                .map(Map.Entry::getKey)
                .findFirst().orElse(null);
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    static boolean isDenied(Path file) {
        Path fileName = file.getFileName();
        if (fileName == null) {
            return true;
        }
        String name = fileName.toString().toLowerCase(Locale.ROOT);
        return DENIED_NAMES.contains(name)
                || name.startsWith(".env") || name.endsWith(".env")
                || name.endsWith(".yml") || name.endsWith(".yaml") || name.endsWith(".properties")
                || name.endsWith(".sql") || !name.endsWith(".java");
    }

    /** Lọc thuần theo đường dẫn — không đọc file. Chỉ giữ ứng viên thuộc allowlist và không bị cấm. */
    static List<Path> selectReadable(Path root, Collection<String> scope, Collection<Path> candidates) {
        return candidates.stream()
                .filter(p -> !isDenied(p))
                .filter(p -> p.normalize().startsWith(root.normalize()))
                .filter(p -> scope.contains(relative(root, p.normalize())))
                .toList();
    }

    /** Chỉ đường dẫn đã qua {@link #selectReadable} mới tới {@code reader}. Kết quả: "file:dòng [loại vi phạm]". */
    static List<String> scan(Path root, Collection<String> scope, Collection<Path> candidates,
                             Function<Path, List<String>> reader) {
        List<String> hits = new ArrayList<>();
        for (Path file : selectReadable(root, scope, candidates)) {
            List<String> lines = reader.apply(file);
            boolean inBlockComment = false;
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i).trim();
                if (inBlockComment) {
                    inBlockComment = !line.contains("*/");
                    continue;
                }
                if (line.startsWith("/*")) {
                    inBlockComment = !line.contains("*/");
                    continue;
                }
                if (line.startsWith("//") || line.startsWith("*")) {
                    continue;
                }
                String violation = violationOf(line);
                if (violation != null) {
                    hits.add(relative(root, file) + ":" + (i + 1) + " [" + violation + "]");
                }
            }
        }
        return hits;
    }

    private static List<String> readUtf8(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được " + file.getFileName(), e);
        }
    }

    @Test
    void patternsCatchEveryOriginalSentinelAndNoLegitimateLine() {
        assertThat(ORIGINAL_SENTINELS).allMatch(line -> violationOf(line) != null);
        assertThat(LEGITIMATE).allMatch(line -> violationOf(line) == null);
    }

    @Test
    void allowlistNeverNamesASensitiveFile() {
        assertThat(SCOPE).allMatch(rel -> !isDenied(Path.of(rel)));
        assertThat(SCOPE).noneMatch(rel -> rel.toLowerCase(Locale.ROOT).contains("payos")
                || rel.toLowerCase(Locale.ROOT).contains("crypto"));
    }

    @Test
    void filesOutsideTheAllowlistAreNeverPassedToTheReader() {
        // Đường dẫn và nội dung đều giả: thư mục gốc không tồn tại, reader không chạm đĩa.
        Path fakeRoot = Path.of("khong-ton-tai", "com", "dcm", "demo");
        Path invoice = fakeRoot.resolve("service/impl/InvoiceServiceImpl.java");
        Path payos = fakeRoot.resolve("service/impl/PayosService.java");
        Path crypto = fakeRoot.resolve("config/CryptoConfig.java");
        Path other = fakeRoot.resolve("service/impl/OtherServiceImpl.java");
        Path yaml = fakeRoot.resolve("application.yml");
        Path env = fakeRoot.resolve(".env");
        Path outside = Path.of("noi-khac", "service", "impl", "InvoiceServiceImpl.java");
        Path escaping = fakeRoot.resolve("../../../service/impl/InvoiceServiceImpl.java");

        List<Path> requested = new ArrayList<>();
        Function<Path, List<String>> fakeReader = path -> {
            requested.add(path);
            return List.of("// healthPlan.getId() == 1 trong comment thì bỏ qua",
                    "class Fake {",
                    "    void f() { if (healthPlan.getId() == 1) { } }",
                    "}");
        };

        List<String> hits = scan(fakeRoot, SCOPE,
                List.of(payos, crypto, other, yaml, env, outside, escaping, invoice), fakeReader);

        assertThat(requested).containsExactly(invoice);
        assertThat(hits).containsExactly("service/impl/InvoiceServiceImpl.java:3 [so sánh ID dịch vụ với 1]");
        assertThat(hits).allMatch(h -> !h.contains("healthPlan.getId()"));
    }

    @Test
    void deniedNamesStayUnreadEvenIfAddedToTheAllowlistByMistake() {
        Path fakeRoot = Path.of("khong-ton-tai");
        List<String> badScope = List.of("service/impl/PayosService.java", "config/CryptoConfig.java",
                "service/impl/payosservice.java", "application.yml");
        List<Path> candidates = badScope.stream().map(fakeRoot::resolve).toList();
        List<Path> requested = new ArrayList<>();

        List<String> hits = scan(fakeRoot, badScope, candidates, path -> {
            requested.add(path);
            return List.of("if (healthPlan.getId() == 1) {");
        });

        assertThat(requested).isEmpty();
        assertThat(hits).isEmpty();
    }

    @Test
    void scopedMainSourcesNoLongerIdentifyExamFeeByIdOne() {
        assertThat(SOURCE_ROOT).isDirectory();
        // Chỉ dựng đường dẫn từ allowlist; không liệt kê thư mục.
        List<Path> candidates = SCOPE.stream().map(SOURCE_ROOT::resolve).toList();
        assertThat(candidates).allMatch(Files::isRegularFile);
        assertThat(selectReadable(SOURCE_ROOT, SCOPE, candidates)).hasSameSizeAs(SCOPE);

        List<String> hits = scan(SOURCE_ROOT, SCOPE, candidates, ExamFeeSentinelGuardTest::readUtf8);

        assertThat(hits).isEmpty();
    }

    @Test
    void listQueriesExcludeExamFeeByNullSafeCodeFilterNotById() {
        for (Class<?> repository : List.of(LabOrderRepository.class, ExaminationServiceRepository.class)) {
            for (Method method : repository.getDeclaredMethods()) {
                Query query = method.getAnnotation(Query.class);
                if (query == null || !query.value().contains(":excludedCode")) {
                    continue;
                }
                assertThat(query.value())
                        .as(repository.getSimpleName() + "." + method.getName())
                        .containsPattern("\\w+\\.code IS NULL OR UPPER\\(\\w+\\.code\\) <> UPPER\\(:excludedCode\\)")
                        .doesNotContainPattern("\\bh\\.id\\s*(!=|<>)\\s*1\\b");
            }
        }
        long withFilter = Stream.of(LabOrderRepository.class, ExaminationServiceRepository.class)
                .flatMap(r -> Stream.of(r.getDeclaredMethods()))
                .map(m -> m.getAnnotation(Query.class))
                .filter(q -> q != null && q.value().contains(":excludedCode"))
                .count();
        // 4 truy vấn danh sách có lọc loại trừ: LabOrderRepository 3 + ExaminationServiceRepository 1; mỗi truy vấn đã được
        // kiểm mẫu lọc theo mã (null-safe, không theo ID) ở vòng lặp trên
        assertThat(withFilter).isEqualTo(4);
    }
}
