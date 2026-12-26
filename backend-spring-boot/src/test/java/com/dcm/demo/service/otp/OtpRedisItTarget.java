package com.dcm.demo.service.otp;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * OTP-Redis-IT-PREP: hàng rào đích của Redis IT (theo mẫu {@code BookingItTarget}). Chạy TRƯỚC khi tạo connection
 * factory; mọi sai lệch dừng ngay, không mở kết nối. Thông báo lỗi chỉ nêu điều kiện vi phạm, không in giá trị.
 * <ul>
 *   <li>Opt-in bắt buộc {@code -Dpk.otp.redis.it=true} (đúng chuỗi "true").</li>
 *   <li>Đích cố định 127.0.0.1:16379; property host/port nếu có phải trùng khớp chính xác.</li>
 *   <li>Logical DB: người chạy YÊU CẦU qua {@code -Dpk.otp.redis.it.db}; chỉ được nhận khi trùng {@link #APPROVED_DB}
 *       — hằng trong source, thay đổi qua sửa code + review. Người dùng duyệt DB 15 (OTP-Redis-IT-R, 26/10/2026).
 *       DB 0 (app local dùng, theo suy luận) luôn bị từ chối.</li>
 *   <li>Credential chỉ qua biến môi trường của tiến trình test ({@link #PASSWORD_ENV}, tùy chọn {@link #USERNAME_ENV});
 *       không qua -D, không đọc file. Lượt PREP không đọc credential.</li>
 *   <li>Sau khi kết nối, TRƯỚC lệnh ghi đầu tiên: {@link #verifyConnected} xác nhận PING, chế độ standalone, đúng DB
 *       của kết nối và namespace của lượt đang trống.</li>
 * </ul>
 */
final class OtpRedisItTarget {
    static final String ENABLE_PROPERTY = "pk.otp.redis.it";
    static final String WAIT_PROPERTY = "pk.otp.redis.it.wait";
    static final String HOST_PROPERTY = "pk.otp.redis.it.host";
    static final String PORT_PROPERTY = "pk.otp.redis.it.port";
    static final String DB_PROPERTY = "pk.otp.redis.it.db";
    static final String OWNERSHIP_ROOT_PROPERTY = "pk.otp.redis.it.ownershipRoot";
    static final String PASSWORD_ENV = "PK_OTP_REDIS_IT_PASSWORD";
    static final String USERNAME_ENV = "PK_OTP_REDIS_IT_USERNAME";

    static final String HOST = "127.0.0.1";
    static final int PORT = 16379;
    /** Logical DB đã được người dùng duyệt (26/10/2026, giữ sau lượt R). null → fail-closed. Không bao giờ là 0. */
    static final Integer APPROVED_DB = 15;

    private static final Pattern CANONICAL_DB = Pattern.compile("^(0|[1-9][0-9]{0,2})$");
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern RUN_ID = Pattern.compile("^[0-9a-f]{12}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private OtpRedisItTarget() {
    }

    record Settings(String host, int port, int db, String username, String password) {
        @Override
        public String toString() {
            return "Settings[host=" + host + ", port=" + port + ", db=" + db
                    + ", username=" + (username == null ? "<mặc định>" : "***") + ", password=***]";
        }
    }

    /** Dùng trong IT thật: phê duyệt chỉ đến từ {@link #APPROVED_DB}. */
    static Settings resolve(UnaryOperator<String> systemProperties, UnaryOperator<String> environment) {
        return resolve(systemProperties, environment, APPROVED_DB);
    }

    /** {@code approvedDb} là phê duyệt trong source; test offline truyền giá trị giả để kiểm nhánh hợp lệ. */
    static Settings resolve(UnaryOperator<String> systemProperties, UnaryOperator<String> environment, Integer approvedDb) {
        if (!"true".equals(systemProperties.apply(ENABLE_PROPERTY))) {
            throw new IllegalStateException("Redis IT OTP chưa được bật (cần -D" + ENABLE_PROPERTY + "=true)");
        }
        List<String> violations = new ArrayList<>();
        String host = systemProperties.apply(HOST_PROPERTY);
        if (host != null && !HOST.equals(host)) {
            violations.add("host phải đúng " + HOST);
        }
        String port = systemProperties.apply(PORT_PROPERTY);
        if (port != null && !String.valueOf(PORT).equals(port)) {
            violations.add("port phải đúng " + PORT);
        }
        Integer db = null;
        if (approvedDb == null) {
            violations.add("logical DB cho Redis IT chưa được duyệt (APPROVED_DB chưa cấu hình)");
        } else if (approvedDb <= 0) {
            violations.add("logical DB được duyệt không hợp lệ (không dùng DB 0)");
        } else {
            String requested = systemProperties.apply(DB_PROPERTY);
            if (requested == null || !CANONICAL_DB.matcher(requested).matches()) {
                violations.add("thiếu hoặc sai định dạng -D" + DB_PROPERTY);
            } else if (Integer.parseInt(requested) != approvedDb) {
                violations.add("logical DB yêu cầu khác DB đã duyệt");
            } else {
                db = approvedDb;
            }
        }
        String username = environment.apply(USERNAME_ENV);
        if (username != null && !USERNAME.matcher(username).matches()) {
            violations.add("biến môi trường " + USERNAME_ENV + " sai định dạng");
        }
        String password = environment.apply(PASSWORD_ENV);
        if (password == null || password.isBlank()) {
            violations.add("thiếu biến môi trường " + PASSWORD_ENV);
        }
        if (!violations.isEmpty()) {
            throw new IllegalStateException("Cấu hình Redis IT OTP bị từ chối: " + String.join("; ", violations));
        }
        return new Settings(HOST, PORT, db, username, password);
    }

    static String newRunId() {
        byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** Prefix của lượt; phải khớp {@link RedisOtpStore#IT_PREFIX}, khác namespace production/legacy. */
    static String prefixFor(String runId) {
        if (runId == null || !RUN_ID.matcher(runId).matches()) {
            throw new IllegalArgumentException("run ID không hợp lệ");
        }
        String prefix = "pk:otp:it:" + runId + ":v1:";
        if (!RedisOtpStore.IT_PREFIX.matcher(prefix).matches() || prefix.equals(RedisOtpStore.PREFIX)
                || prefix.startsWith(RedisOtpStore.PREFIX) || prefix.startsWith("otp:")) {
            throw new IllegalStateException("prefix IT trùng namespace production/legacy");
        }
        return prefix;
    }

    /** Lệnh CHỈ ĐỌC dùng để xác nhận đích sau khi kết nối, trước lệnh ghi đầu tiên. */
    interface Probe {
        String ping();

        /** Trường {@code redis_mode} của INFO server. */
        String redisMode();

        /** DB của chính kết nối (CLIENT INFO, trường db). */
        long connectionDb();

        /** Số key khớp pattern (SCAN MATCH), không đọc giá trị. */
        long countKeys(String matchPattern);
    }

    static void verifyConnected(Settings settings, String prefix, Probe probe) {
        if (!"PONG".equals(probe.ping())) {
            throw new IllegalStateException("Redis IT OTP: PING không trả PONG");
        }
        if (!"standalone".equals(probe.redisMode())) {
            throw new IllegalStateException("Redis IT OTP: chỉ chạy trên Redis standalone");
        }
        if (probe.connectionDb() != settings.db()) {
            throw new IllegalStateException("Redis IT OTP: kết nối không ở đúng logical DB đã duyệt");
        }
        if (probe.countKeys(prefix + "*") != 0) {
            throw new IllegalStateException("Redis IT OTP: namespace của lượt không trống");
        }
    }
}
