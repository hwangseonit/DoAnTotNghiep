package com.dcm.demo.service.interfaces;

import com.dcm.demo.dto.request.*;
import com.dcm.demo.dto.response.LoginResponse;
import com.dcm.demo.dto.response.OtpChallengeResponse;

public interface AuthService {
    LoginResponse login(LoginRequest request);
    LoginResponse loginDashboard(LoginRequest request);
    OtpChallengeResponse sendOtp(OtpRequest request);
    void sendRegisterOtp(OtpRequest request);
    boolean canRegister(VerifyOtpRequest request);
    LoginResponse register(RegisterRequest request);
    void resetPassword(ResetPasswordRequest request);
}

