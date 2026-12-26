package com.dcm.demo.service.account;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.service.booking.BookingActorResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * ACCOUNT-GUARD-1: người thao tác cho quản trị tài khoản và tự đổi mật khẩu.
 * <p>
 * Danh tính lấy từ xác thực hiện có (subject JWT = id người dùng) qua {@link BookingActorResolver#currentActor()};
 * vai trò và trạng thái đọc lại từ DB, không tin role trong token hay UI. Không dùng {@code requireActor()} của booking
 * (mã lỗi đặt lịch) và không đổi hành vi guard booking. /api/** đang permitAll nên request ẩn danh vẫn tới service;
 * 401/403 được quyết định tại đây, trước mọi thao tác ghi.
 */
@Component
@RequiredArgsConstructor
public class AccountGuard {
    private final BookingActorResolver actorResolver;

    /** 401 nếu chưa xác thực hoặc subject không trỏ tới người dùng; 403 nếu tài khoản bị khóa hoặc status NULL. */
    public User requireActiveUser() {
        User actor = actorResolver.currentActor().orElseThrow(() -> new AppException(ErrorCode.UNAUTHENTICATED));
        if (!Boolean.TRUE.equals(actor.getStatus())) {
            throw new AppException(ErrorCode.ACCOUNT_FORBIDDEN);
        }
        return actor;
    }

    /** Như {@link #requireActiveUser()}, thêm: vai trò lưu trong DB phải là ADMIN (403 nếu không). */
    public User requireActiveAdmin() {
        User actor = requireActiveUser();
        if (actor.getRole() != User.Role.ADMIN) {
            throw new AppException(ErrorCode.ACCOUNT_FORBIDDEN);
        }
        return actor;
    }

    /** Đường quản trị không áp lên chính tài khoản đang đăng nhập (tự xóa, tự đặt lại mật khẩu không cần mật khẩu cũ). */
    public static void requireOtherAccount(User actor, Integer targetId) {
        if (targetId != null && targetId.equals(actor.getId())) {
            throw new AppException(ErrorCode.ACCOUNT_SELF_FORBIDDEN);
        }
    }
}
