package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.ChangePasswordRequest;
import com.dcm.demo.dto.request.EmailRequest;
import com.dcm.demo.dto.request.ResetPassword;
import com.dcm.demo.dto.request.UserRequest;
import com.dcm.demo.dto.response.UserResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.UserMapper;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.account.OwnerPhoneService;
import com.dcm.demo.service.account.PasswordPolicy;
import com.dcm.demo.service.interfaces.EmailService;
import com.dcm.demo.service.interfaces.NotificationService;
import com.dcm.demo.service.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {
    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AccountGuard accountGuard;
    private final OwnerPhoneService ownerPhones;

    @Override
    public List<User> findAll() {
        return userRepository.findByRole(User.Role.BENH_NHAN);
    }

    @Override
    public Page<UserResponse> findAll(Pageable pageable, String keyword, User.Role role) {
        System.out.println("ok2");
        return userRepository.findAll(pageable, keyword, role)
                .map(this::toResponse);
    }

    private UserResponse toResponse(User user) {
        UserResponse userResponse = new UserResponse();
        userResponse.setId(user.getId());
        userResponse.setName(user.getName());
        userResponse.setEmail(user.getEmail());
        userResponse.setPhone(user.getPhone());
        userResponse.setRole(user.getRole());
        userResponse.setStatus(user.getStatus());
        return userResponse;
    }

    @Override
    public User getUserByEmailOrPhone(String emailOrPhone) {
        System.out.println("a");
        Optional<User> user = OwnerPhoneService.isValid(emailOrPhone)
                ? findByPhone(emailOrPhone) : userRepository.findByEmail(emailOrPhone);
        return user.orElse(null);
    }

    @Override
    public Optional<User> findByPhone(String phone) {
        if (!OwnerPhoneService.isValid(phone)) return Optional.empty();
        List<User> matches = userRepository.findAllByPhoneIn(OwnerPhoneService.aliases(phone));
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    @Override
    public User getById(Integer id) {
        return userRepository.findById(id).orElse(null);
    }

    @Override
    public User findByEmail(String email) {
        return userRepository.findByEmail(email).orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
    }

    @Override
    public UserResponse findById(Integer id) {
        return userMapper.toResponse(
                userRepository.findById(id)
                        .orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND)));
    }

    /**
     * POST /api/users (ACCOUNT-GUARD-1): chỉ ADMIN đang hoạt động; role bắt buộc; mật khẩu theo {@link PasswordPolicy},
     * băm bằng PasswordEncoder đúng một lần trước khi lưu (không tin chuỗi client gửi). Bỏ id trong request để không
     * ghi đè tài khoản có sẵn. Đường nội bộ đăng ký/tạo theo SĐT/tạo bác sĩ không đi qua method này.
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UserResponse createUser(UserRequest user) {
        accountGuard.requireActiveAdmin();
        requireRole(user.getRole());
        PasswordPolicy.requireValidNewPassword(user.getPassword());
        User userEntity = userMapper.toEntity(user);
        userEntity.setId(null);
        prepareNewPhone(userEntity);
        userEntity.setPassword(passwordEncoder.encode(user.getPassword()));
        return userMapper.toResponse(userRepository.save(userEntity));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public User createAccountByPhone(String phone) {
        ownerPhones.serializeWrites();
        User existUser = findByPhone(phone).orElse(null);
        if (existUser != null) {
            return existUser;
        }
        User user = new User();
        user.setPhone(ownerPhones.availablePhone(phone, null));
        user.setRole(User.Role.BENH_NHAN);
        return userRepository.save(user);
    }

    @Override
    public User createAccountByCCCD(String cccd) {
        return null;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public User createUserEntity(UserRequest user) {
        User userEntity = userMapper.toEntity(user);
        prepareNewPhone(userEntity);
        return userRepository.save(userEntity);
    }

    private void prepareNewPhone(User user) {
        String phone = user.getPhone();
        if (phone == null || phone.isBlank()) {
            user.setPhone(null);
        } else {
            ownerPhones.serializeWrites();
            user.setPhone(ownerPhones.availablePhone(phone, null));
        }
    }

    /**
     * PUT /api/users (ACCOUNT-GUARD-1): chỉ ADMIN đang hoạt động; role bắt buộc, không ghi NULL. ADMIN được sửa ADMIN khác;
     * tự sửa name/email giữ nguyên role vẫn được, tự đổi role bị từ chối trước khi ghi.
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UserResponse updateUser(UserRequest request) {
        User actor = accountGuard.requireActiveAdmin();
        requireAccountId(request.getId());
        requireRole(request.getRole());
        ownerPhones.serializeWrites();
        User user = userRepository.findById(request.getId())
                .orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        if (user.getId().equals(actor.getId()) && user.getRole() != request.getRole()) {
            throw new AppException(ErrorCode.ACCOUNT_SELF_FORBIDDEN);
        }
        String phone = request.getPhone();
        boolean storedPatient = user.getRole() == User.Role.BENH_NHAN;
        boolean requestedPatient = request.getRole() == User.Role.BENH_NHAN;
        boolean phoneProvided = phone != null && !phone.isBlank();
        // Keep the protection in force across successive admin requests.
        if (storedPatient && !requestedPatient) {
            throw new AppException(ErrorCode.ACCOUNT_PATIENT_ROLE_LOCKED);
        }
        boolean phoneChanged = phoneProvided
                && !Objects.equals(OwnerPhoneService.canonical(phone), OwnerPhoneService.canonical(user.getPhone()));
        if (phoneChanged && storedPatient) {
            ownerPhones.changeForAccount(user, phone);
        } else if (phoneProvided && !storedPatient) {
            if (requestedPatient && phoneChanged) {
                throw new AppException(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
            }
            user.setPhone(ownerPhones.availablePhone(phone, user.getId()));
        }
        user.setEmail(request.getEmail());
        user.setName(request.getName());
        user.setRole(request.getRole());
        return userMapper.toResponse(userRepository.save(user));
    }

    /**
     * POST /api/users/change-password (ACCOUNT-GUARD-1): ADMIN đang hoạt động đặt lại mật khẩu tài khoản KHÁC, không cần
     * mật khẩu cũ của người đó. Tự đổi mật khẩu phải qua /api/auth/reset-password. Xác nhận mật khẩu chỉ kiểm khi được gửi
     * (caller dashboard hiện chỉ gửi {id, newPassword}).
     */
    @Override
    public void changePassword(ChangePasswordRequest request) {
        User actor = accountGuard.requireActiveAdmin();
        requireAccountId(request.getId());
        AccountGuard.requireOtherAccount(actor, request.getId());
        PasswordPolicy.requireValidNewPassword(request.getNewPassword());
        if (request.getConfirmNewPassword() != null && !request.getConfirmNewPassword().equals(request.getNewPassword())) {
            throw new AppException(ErrorCode.PASSWORD_CONFIRM_MISMATCH);
        }
        User user = userRepository.findById(request.getId())
                .orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
    }

    private static void requireRole(User.Role role) {
        if (role == null) {
            throw new AppException(ErrorCode.ACCOUNT_ROLE_INVALID);
        }
    }

    private static void requireAccountId(Integer id) {
        if (id == null) {
            throw new AppException(ErrorCode.ACCOUNT_REQUEST_INVALID);
        }
    }

    @Override
    public void resetPassword(ResetPassword request) {

    }

    /** DELETE /api/users/{id} (ACCOUNT-GUARD-1): chỉ ADMIN đang hoạt động, không tự xóa; giữ nguyên giới hạn liên kết. */
    @Override
    public void deleteUser(Integer id) {
        User actor = accountGuard.requireActiveAdmin();
        requireAccountId(id);
        AccountGuard.requireOtherAccount(actor, id);
        User user = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        if(user.getRelationships() != null && !user.getRelationships().isEmpty()){
            throw new RuntimeException( "Cannot delete user with existing relationships");
        }
        userRepository.deleteById(id);
    }

    @Override
    public User save(User user) {
        return userRepository.save(user);
    }

    @Override
    public User getCurrentUser() {
        log.info("🔍 Getting current user from SecurityContext...");

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null) {
            log.error("❌ Authentication is NULL in SecurityContext!");
            throw new AppException(ErrorCode.RECORD_NOTFOUND);
        }

        log.info("✅ Authentication found: {} (Type: {})",
                authentication.getName(),
                authentication.getClass().getSimpleName());

        int id = Integer.parseInt(authentication.getName());
        User user = userRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.RECORD_NOTFOUND));

        log.info("✅ User found: {} (ID: {})", user.getName(), user.getId());
        return user;
    }


}
