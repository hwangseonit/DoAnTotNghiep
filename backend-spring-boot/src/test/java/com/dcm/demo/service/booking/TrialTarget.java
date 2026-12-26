package com.dcm.demo.service.booking;

import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.util.function.UnaryOperator;

/**
 * Hàng rào đích của lệnh nạp DỮ LIỆU THỬ cho người dùng tự kiểm (D8-PKG trial). Riêng, không nới {@link BookingItTarget}:
 * chỉ nhận ĐÚNG chuỗi kết nối tới 127.0.0.1:13306/pk_d8pkg_trial, user pk_d8pkg_trial_app, mật khẩu từ biến môi trường
 * {@value #PASSWORD_ENV}; cần -Dpk.d8pkg.trial.seed=true. Sai bất kỳ điều kiện nào thì dừng trước khi mở kết nối, thông báo
 * không in giá trị. Không bao giờ trỏ được tới pk_local hoặc pk_booking_it.
 */
final class TrialTarget {
    static final String ENABLE_PROPERTY = "pk.d8pkg.trial.seed";
    static final String PASSWORD_ENV = "PK_D8PKG_TRIAL_PASSWORD";
    static final String SCHEMA = "pk_d8pkg_trial";
    static final String USER = "pk_d8pkg_trial_app";
    static final String URL = "jdbc:mysql://127.0.0.1:13306/" + SCHEMA
            + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true";

    private TrialTarget() {
    }

    static DataSource dataSource(UnaryOperator<String> systemProperties, UnaryOperator<String> environment) {
        if (!"true".equals(systemProperties.apply(ENABLE_PROPERTY))) {
            throw new IllegalStateException("Nạp dữ liệu thử chưa được bật (cần -D" + ENABLE_PROPERTY + "=true)");
        }
        String password = environment.apply(PASSWORD_ENV);
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("Thiếu biến môi trường " + PASSWORD_ENV);
        }
        DriverManagerDataSource dataSource = new DriverManagerDataSource(URL, USER, password);
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        return dataSource;
    }
}
