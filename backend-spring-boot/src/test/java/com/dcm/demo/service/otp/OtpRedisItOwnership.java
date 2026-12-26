package com.dcm.demo.service.otp;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * OTP-Redis-IT-PREP: hồ sơ ownership BỀN của một lượt Redis IT, ghi TRƯỚC lệnh ghi Redis đầu tiên.
 * <ul>
 *   <li>Thư mục mới {@code <root>/otp-redis-it-<runId>/} (CreateNew, không ghi đè lượt cũ), file {@value #FILE}: run ID,
 *       đích, logical DB, prefix, mẫu key dự kiến, rồi từng dòng {@code claim <key>} được ghi đồng bộ (DSYNC) trước khi
 *       tạo key hoặc PERSIST. Ghi hồ sơ thất bại → không thực hiện lệnh ghi Redis tương ứng.</li>
 *   <li>Chỉ nhận key đúng prefix của lượt và đúng mẫu {@code LOGIN:{09xxxxxxxx}:ch|cnt|cd}; không nhận key tùy ý,
 *       key production {@code pk:otp:v1:*}, legacy {@code otp:*} hay namespace IT khác.</li>
 *   <li>KHÔNG lưu mã OTP, hash mã, giá trị key, mật khẩu hay token — chỉ tên key và trạng thái.</li>
 *   <li>Nếu JVM chết hoặc lượt bị abandoned, hồ sơ được giữ để recovery riêng (sau khi xác nhận writer đã dừng, đúng
 *       đích/DB/run ID). Key mất TTL có thể tồn tại vô thời hạn tới lúc đó.</li>
 * </ul>
 */
final class OtpRedisItOwnership {
    static final String FILE = "ownership.txt";
    static final String DIR_PREFIX = "otp-redis-it-";

    /** Nơi ghi bền từng dòng; ném lỗi nếu không ghi được. */
    interface Log {
        void append(String line) throws IOException;
    }

    private final String runId;
    private final String prefix;
    private final Pattern ownedKey;
    private final Log log;
    private final Path dir;
    private final Set<String> claimed = new LinkedHashSet<>();

    OtpRedisItOwnership(String runId, String prefix, Log log, Path dir) {
        if (!OtpRedisItTarget.prefixFor(runId).equals(prefix)) {
            throw new IllegalArgumentException("prefix không thuộc run ID");
        }
        this.runId = runId;
        this.prefix = prefix;
        this.ownedKey = Pattern.compile("^" + Pattern.quote(prefix) + "LOGIN:\\{09[0-9]{8}\\}:(ch|cnt|cd)$");
        this.log = log;
        this.dir = dir;
    }

    /** Tạo hồ sơ mới (CreateNew) dưới {@code root} và ghi phần đầu trước khi trả về. */
    static OtpRedisItOwnership create(Path root, String runId, String label, OtpRedisItTarget.Settings settings,
                                      String prefix) {
        if (root == null || !Files.isDirectory(root)) {
            throw new IllegalStateException("thư mục ownership (-D" + OtpRedisItTarget.OWNERSHIP_ROOT_PROPERTY
                    + ") không tồn tại");
        }
        try {
            Path dir = Files.createDirectory(root.resolve(DIR_PREFIX + runId));
            Path file = Files.createFile(dir.resolve(FILE));
            Log fileLog = line -> Files.write(file, (line + "\n").getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.APPEND, StandardOpenOption.DSYNC);
            OtpRedisItOwnership ownership = new OtpRedisItOwnership(runId, prefix, fileLog, dir);
            ownership.writeHeader(label, settings);
            return ownership;
        } catch (IOException e) {
            throw new UncheckedIOException("không tạo được hồ sơ ownership mới", e);
        }
    }

    synchronized void writeHeader(String label, OtpRedisItTarget.Settings settings) {
        append("# Redis IT OTP ownership - chi ten key va trang thai; khong chua ma OTP, hash, gia tri key, mat khau, token");
        append("run=" + runId);
        append("label=" + safe(label));
        append("target=" + settings.host() + ":" + settings.port());
        append("db=" + settings.db());
        append("prefix=" + prefix);
        append("keys=" + prefix + "LOGIN:{09xxxxxxxx}:(ch|cnt|cd)");
        append("created=" + Instant.now());
        append("state=OPENED");
    }

    String prefix() {
        return prefix;
    }

    String runId() {
        return runId;
    }

    Path dir() {
        return dir;
    }

    boolean inScope(String key) {
        return key != null && ownedKey.matcher(key).matches();
    }

    /** Ba key của một SĐT giả trong namespace của lượt. */
    List<String> phoneKeys(String phone) {
        String base = RedisOtpStore.keyBase(prefix, OtpPurpose.LOGIN, phone);
        List<String> keys = List.of(base + "ch", base + "cnt", base + "cd");
        keys.forEach(this::requireInScope);
        return keys;
    }

    /** Đăng ký bền key TRƯỚC khi tạo/PERSIST; lỗi ghi hồ sơ → ném, key không được coi là đã đăng ký. */
    synchronized void claim(String key) {
        requireInScope(key);
        if (claimed.contains(key)) {
            return;
        }
        append("claim " + key);
        claimed.add(key);
    }

    /** Đăng ký mọi key rồi mới chạy lệnh ghi; đăng ký lỗi → lệnh ghi không chạy. */
    <T> T write(List<String> keys, Supplier<T> redisWrite) {
        keys.forEach(this::claim);
        return redisWrite.get();
    }

    /** Cleanup/thao tác trên key chỉ khi key đã được lượt này đăng ký. */
    synchronized void requireOwned(String key) {
        requireInScope(key);
        if (!claimed.contains(key)) {
            throw new IllegalStateException("key chưa được lượt này đăng ký ownership");
        }
    }

    synchronized boolean isClaimed(String key) {
        return claimed.contains(key);
    }

    synchronized Set<String> claimedKeys() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(claimed));
    }

    synchronized void noteDeleted(String key) {
        requireOwned(key);
        append("deleted " + key);
    }

    /** Key còn sót lúc đóng lượt (đã đăng ký hoặc nằm trong namespace mà chưa đăng ký). Chỉ tên, không giá trị. */
    synchronized void noteLeftover(String key, String kind) {
        if (!inScope(key) && (key == null || !key.startsWith(prefix))) {
            throw new IllegalArgumentException("key ngoài namespace của lượt");
        }
        append("leftover " + safe(kind) + " " + key.replaceAll("[\\p{Cntrl}]", "_"));
    }

    synchronized void noteState(String state, String reason) {
        append("state=" + safe(state) + (reason == null ? "" : " reason=" + safe(reason)));
    }

    private void requireInScope(String key) {
        if (!inScope(key)) {
            throw new IllegalArgumentException("key ngoài phạm vi ownership của lượt");
        }
    }

    private void append(String line) {
        try {
            log.append(line);
        } catch (IOException e) {
            throw new UncheckedIOException("ghi hồ sơ ownership thất bại", e);
        }
    }

    /** Chỉ giữ ký tự an toàn, cắt độ dài: lý do/nhãn do code tự sinh, không chứa dữ liệu nhạy cảm. */
    static String safe(String text) {
        if (text == null) {
            return "";
        }
        String cleaned = text.replaceAll("[^\\p{L}\\p{N} _.:()/,=-]", "_");
        return cleaned.length() > 200 ? cleaned.substring(0, 200) : cleaned;
    }
}
