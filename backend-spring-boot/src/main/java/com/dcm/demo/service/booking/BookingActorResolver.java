package com.dcm.demo.service.booking;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Người thao tác khi đặt lịch, lấy từ xác thực hiện có (subject JWT = id người dùng), không lấy từ body.
 * /api/** đang permitAll nên request ẩn danh vẫn tới service; việc phân biệt 401/403 làm tại đây.
 */
@Component
@RequiredArgsConstructor
public class BookingActorResolver {
    private final UserRepository userRepository;

    /** Rỗng khi chưa xác thực hoặc subject không trỏ tới người dùng. */
    public Optional<User> currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        Integer id;
        try {
            id = Integer.valueOf(authentication.getName());
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        return userRepository.findById(id);
    }

    /** 401 nếu chưa xác thực; 403 nếu tài khoản không ở trạng thái hoạt động (false hoặc NULL). */
    public User requireActor() {
        User actor = currentActor().orElseThrow(() -> new AppException(ErrorCode.UNAUTHENTICATED));
        if (!Boolean.TRUE.equals(actor.getStatus())) {
            throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
        }
        return actor;
    }

    /** Kênh đặt: Lễ tân/Admin được đặt thay (kể cả hôm nay); còn lại theo quy tắc bệnh nhân. */
    public static DoctorSlotPolicy.Channel channelOf(User actor) {
        if (actor != null && (actor.getRole() == User.Role.LE_TAN || actor.getRole() == User.Role.ADMIN)) {
            return DoctorSlotPolicy.Channel.STAFF;
        }
        return DoctorSlotPolicy.Channel.PATIENT;
    }
}
