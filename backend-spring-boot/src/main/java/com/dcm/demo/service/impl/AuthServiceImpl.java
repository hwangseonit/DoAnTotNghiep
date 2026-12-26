package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.*;
import com.dcm.demo.dto.response.DoctorResponse;
import com.dcm.demo.dto.response.LoginResponse;
import com.dcm.demo.dto.response.PatientResponse;
import com.dcm.demo.dto.response.UserResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.UserMapper;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.account.OwnerPhoneService;
import com.dcm.demo.service.account.PasswordPolicy;
import com.dcm.demo.service.otp.OtpChallengeService;
import com.dcm.demo.dto.response.OtpChallengeResponse;
import com.dcm.demo.service.interfaces.AuthService;
import com.dcm.demo.service.interfaces.JwtService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.java.Log;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {
    private final UserService userService;
    private final JwtService jwtService;
    private final PatientService patientService;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;
    private final SendMessage sendMessage;
    private final RedisTemplate<String, Object> redisTemplate;
    private final AccountGuard accountGuard;
    private final OtpChallengeService otpChallengeService;
    @Value("${ID_PHONE}")
    private String ip_phone;
    @Value("${API_KEY_PHONE}")
    private String phone_api_key;


    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LoginResponse login(LoginRequest request) {
        if ("OTP".equals(request.getType())) {
            return loginOtp(request);
        }
        return loginPassword(request);
    }

    /**
     * OTP-1: đăng nhập OTP. Bắt buộc challengeId đúng challenge hiện hành của SĐT (không có mã cố định, không fallback
     * thiếu challengeId). Mã đúng thì challenge bị tiêu thụ; sau đó mới kiểm tài khoản (status) và hồ sơ bệnh nhân.
     */
    private LoginResponse loginOtp(LoginRequest request) {
        String phone = request.getUsername();
        otpChallengeService.verifyLogin(phone, request.getChallengeId(), request.getPassword());
        User user = userService.findByPhone(phone).orElseThrow(() -> new AppException(ErrorCode.AUTH_FAILED));
        requireActiveAccount(user);
        Patient patient = requirePatientProfile(user);
        UserResponse userResponse = userMapper.toResponse(user);
        userResponse.setName(patient.getFullName());


        userResponse.setCreatedPassword(user.getPassword() != null && !user.getPassword().isEmpty());
        return new LoginResponse(
                jwtService.generate(user.getId(), user.getRole().name(), 6000),
                userResponse
        );
    }

    private LoginResponse loginPassword(LoginRequest request) {
        User user = userService.getUserByEmailOrPhone(request.getUsername());

        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new AppException(ErrorCode.AUTH_FAILED);

        }
        // OTP-1: kiểm trạng thái SAU khi xác thực đúng (sai mật khẩu không lộ trạng thái); thiếu hồ sơ → 403, không NPE
        requireActiveAccount(user);
        Patient patient = requirePatientProfile(user);
        UserResponse userResponse = userMapper.toResponse(user);
        userResponse.setName(patient.getFullName());
        return new LoginResponse(
                jwtService.generate(user.getId(), user.getRole().name(), 6000),
                userResponse
        );
    }

    @Override
    public LoginResponse loginDashboard(LoginRequest request) {
        User user = userService.findByEmail(request.getUsername());
        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new AppException(ErrorCode.AUTH_FAILED);
        }
        // OTP-1: kiểm trạng thái sau khi xác thực đúng mật khẩu
        requireActiveAccount(user);

        UserResponse userResponse = userMapper.toResponse(user);
        userResponse.setRole(user.getRole());
        Doctor doctor = user.getDoctor();
        if (doctor != null) {
            DoctorResponse doctorResponse = new DoctorResponse();
            doctorResponse.setId(doctor.getId());
            doctorResponse.setFullName(doctor.getFullName());
            userResponse.setDoctor(doctorResponse);
        }
        return new LoginResponse(
                jwtService.generate(user.getId(), user.getRole().name(), 600),
                userMapper.toResponse(user)
        );
    }

    /**
     * OTP-1: xin mã đăng nhập. Phản hồi cùng dạng cho SĐT đã đăng ký, chưa đăng ký hoặc tài khoản khóa (không lộ trạng
     * thái); chỉ tài khoản đang hoạt động mới được gửi mã. Xem {@link OtpChallengeService#issueLogin(String)}.
     */
    @Override
    public OtpChallengeResponse sendOtp(OtpRequest request) {
        return otpChallengeService.issueLogin(request.getTo());
    }

    /** status false hoặc NULL → 403; không tự sửa dữ liệu. */
    private static void requireActiveAccount(User user) {
        if (!Boolean.TRUE.equals(user.getStatus())) {
            throw new AppException(ErrorCode.AUTH_ACCOUNT_INACTIVE);
        }
    }

    /**
     * Ứng dụng bệnh nhân cần hồ sơ chính chủ; thiếu → 403, không tự tạo hay gán hồ sơ. CODEX-REVIEW-FIX: dùng quy tắc chung
     * {@link OwnerPhoneService#ownerPatient} (BAN_THAN hợp lệ; tài khoản cũ chỉ khi có liên kết đăng ký cũ tới đúng hồ sơ tìm
     * theo số; mâu thuẫn → 409) cho cả đăng nhập mật khẩu và OTP.
     */
    private Patient requirePatientProfile(User user) {
        Patient patient = OwnerPhoneService.ownerPatient(user, patientService::findByPhone);
        if (patient == null) {
            throw new AppException(ErrorCode.AUTH_PATIENT_PROFILE_MISSING);
        }
        return patient;
    }

    @Override
    public void sendRegisterOtp(OtpRequest request) {
        Optional<User> user = userService.findByPhone(request.getTo());
        if(user.isPresent()){
            throw new RuntimeException(" Số điện thoại đã được đăng ký");
        }
        // sendMessage.sendOtp(request);
    }

    @Override
    @Transactional
    public boolean canRegister(VerifyOtpRequest request) {
        // sendMessage.checkOtp(request.getPhone(), request.getOtp());
//        Patient patient = patientService.findByPhone(request.getPhone());

//      thong tin benh nhan da ton tai -> tao user -> dang nhap
//        if(patient != null){
//            UserRequest userRequest = new UserRequest();
//            userRequest.setPhone(request.getPhone());
//            userRequest.setRole(User.Role.BENH_NHAN);
//            User user = userService.createUserEntity(userRequest);
//            patient.getRelationships().add(patientService.buildRelationship(patient, user, "Bản thân"));
//            patientService.save(patient);
//            UserResponse userResponse = userMapper.toResponse(user);
//            userResponse.setName(patient.getFullName());
//            return new LoginResponse(
//                    jwtService.generate(user.getId(), user.getRole().name(), 600),
//                    userResponse
//            );
//        }
        return true;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoginResponse register(RegisterRequest request) {
        if(!request.getPassword().equals(request.getConfirmPassword())){
            throw new RuntimeException("Mật khẩu không khớp");
        }
        UserRequest userRequest = new UserRequest();
        userRequest.setPhone(request.getPhone());
        userRequest.setEmail(request.getEmail());
        userRequest.setPassword(passwordEncoder.encode(request.getPassword()));
        userRequest.setRole(User.Role.BENH_NHAN);
        User user = userService.createUserEntity(userRequest);

        PatientRequest patientRequest = new PatientRequest();
        patientRequest.setFullName(request.getName());
        patientRequest.setPhone(user.getPhone());
        patientRequest.setEmail(request.getEmail());
        patientRequest.setGender(request.getGender());
        patientRequest.setBirth(request.getBirth());
        PatientResponse patient = patientService.createPatient(patientRequest, user);

        UserResponse userResponse = userMapper.toResponse(user);
        userResponse.setName(patient.getFullName());
        return new LoginResponse(
                jwtService.generate(user.getId(), user.getRole().name(), 600),
                userResponse
        );
    }

    @Override
    /**
     * POST /api/auth/reset-password: TỰ đổi mật khẩu (ACCOUNT-GUARD-1). Chính chủ luôn lấy từ xác thực phía server;
     * {@code userId} trong body (web gửi, mobile không gửi) bị bỏ qua, không dùng để phân nhánh hay chọn tài khoản.
     * Tài khoản phải đang hoạt động, xác nhận khớp, mật khẩu mới theo {@link PasswordPolicy}, mật khẩu cũ đúng.
     * Đặt lại mật khẩu người khác chỉ qua đường quản trị POST /api/users/change-password. Không có nhánh bỏ qua mật khẩu cũ.
     */
    public void resetPassword(ResetPasswordRequest request) {
        User user = accountGuard.requireActiveUser();
        if (request.getPassword() == null || !request.getPassword().equals(request.getConfirmPassword())) {
            throw new AppException(ErrorCode.PASSWORD_CONFIRM_MISMATCH);
        }
        PasswordPolicy.requireValidNewPassword(request.getPassword());
        if (request.getOldPassword() == null || user.getPassword() == null
                || !passwordEncoder.matches(request.getOldPassword(), user.getPassword())) {
            throw new AppException(ErrorCode.PASSWORD_OLD_INVALID);
        }
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        userService.save(user);
    }
}


