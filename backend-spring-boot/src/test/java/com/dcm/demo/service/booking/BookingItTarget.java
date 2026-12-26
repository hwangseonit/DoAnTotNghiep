package com.dcm.demo.service.booking;

import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Hàng rào đích kết nối của IT đặt lịch. Chạy TRƯỚC khi tạo DataSource; mọi sai lệch dừng ngay, không mở kết nối.
 * <ul>
 *   <li>Chỉ chạy khi -Dpk.booking.it=true.</li>
 *   <li>URL phải trùng KHỚP CHÍNH XÁC chuỗi {@link #APPROVED_URL}: 127.0.0.1:13306, schema pk_booking_it, bộ tham số
 *       cố định. Không nhận nhiều host, schema khác, tham số thêm/bớt (vd. createDatabaseIfNotExist).</li>
 *   <li>User phải là pk_booking_it. Mật khẩu chỉ lấy từ biến môi trường {@value #PASSWORD_ENV} (không lấy từ
 *       file env local, không truyền qua dòng lệnh).</li>
 * </ul>
 * Thông báo lỗi chỉ nêu điều kiện vi phạm, không in giá trị.
 */
final class BookingItTarget {
    static final String ENABLE_PROPERTY = "pk.booking.it";
    static final String URL_PROPERTY = "pk.booking.it.jdbcUrl";
    static final String USER_PROPERTY = "pk.booking.it.user";
    static final String PASSWORD_ENV = "PK_BOOKING_IT_PASSWORD";

    static final String SCHEMA = "pk_booking_it";
    static final String USER = "pk_booking_it";
    static final String APPROVED_URL = "jdbc:mysql://127.0.0.1:13306/" + SCHEMA
            + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false"
            + "&allowPublicKeyRetrieval=true";
    static final String DRIVER = "com.mysql.cj.jdbc.Driver";

    private BookingItTarget() {
    }

    record Settings(String url, String user, String password) {
        @Override
        public String toString() {
            return "Settings[url=" + url + ", user=" + user + ", password=***]";
        }
    }

    static Settings resolve(UnaryOperator<String> systemProperties, UnaryOperator<String> environment) {
        if (!"true".equals(systemProperties.apply(ENABLE_PROPERTY))) {
            throw new IllegalStateException("IT đặt lịch chưa được bật (cần -D" + ENABLE_PROPERTY + "=true)");
        }
        List<String> violations = new ArrayList<>();
        String url = systemProperties.apply(URL_PROPERTY);
        if (url == null) {
            url = APPROVED_URL;
        }
        if (!APPROVED_URL.equals(url)) {
            violations.add("jdbcUrl phải đúng 127.0.0.1:13306/" + SCHEMA + " với bộ tham số cố định");
        }
        String user = systemProperties.apply(USER_PROPERTY);
        if (user == null) {
            user = USER;
        }
        if (!USER.equals(user)) {
            violations.add("user phải là " + USER);
        }
        String password = environment.apply(PASSWORD_ENV);
        if (password == null || password.isBlank()) {
            violations.add("thiếu biến môi trường " + PASSWORD_ENV);
        }
        if (!violations.isEmpty()) {
            throw new IllegalStateException("Cấu hình IT đặt lịch bị từ chối: " + String.join("; ", violations));
        }
        return new Settings(url, user, password);
    }

    /** Kiểm tra rồi mới gọi factory; factory không bao giờ được gọi khi cấu hình sai. */
    static DataSource dataSource(UnaryOperator<String> systemProperties, UnaryOperator<String> environment,
                                 Function<Settings, DataSource> factory) {
        return factory.apply(resolve(systemProperties, environment));
    }

    /** DriverManagerDataSource không mở kết nối khi khởi tạo; kết nối đầu tiên là lúc Hibernate khởi động. */
    static DataSource driverManager(Settings settings) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(settings.url(), settings.user(), settings.password());
        dataSource.setDriverClassName(DRIVER);
        return dataSource;
    }
}
