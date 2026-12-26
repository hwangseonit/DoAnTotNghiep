package com.dcm.demo.service.account;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;

import java.nio.charset.StandardCharsets;

/**
 * ACCOUNT-GUARD-1: chính sách mật khẩu MỚI khi tạo tài khoản quản trị, đặt lại hoặc tự đổi mật khẩu.
 * <ul>
 *   <li>tối thiểu {@value #MIN_LENGTH} ký tự (đếm theo code point, không trim, không cắt);</li>
 *   <li>tối đa {@value #MAX_BYTES} byte UTF-8: giới hạn đầu vào của BCrypt (PasswordEncoder đang dùng); vượt quá thì
 *       từ chối rõ ràng thay vì để encoder ném lỗi hoặc bị cắt ngầm.</li>
 * </ul>
 * Không áp cho mật khẩu đăng nhập hay mật khẩu cũ; không đụng mật khẩu đã lưu.
 */
public final class PasswordPolicy {
    public static final int MIN_LENGTH = 15;
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }

    public static void requireValidNewPassword(String password) {
        if (password == null || password.codePointCount(0, password.length()) < MIN_LENGTH) {
            throw new AppException(ErrorCode.PASSWORD_TOO_SHORT);
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new AppException(ErrorCode.PASSWORD_TOO_LONG);
        }
    }
}
