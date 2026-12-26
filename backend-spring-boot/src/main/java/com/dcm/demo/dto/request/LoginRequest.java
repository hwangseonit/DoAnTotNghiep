package com.dcm.demo.dto.request;

import lombok.Data;

@Data
public class LoginRequest {
    private String username;
    private String password;
    private String type; // OTP, PASSWORD
    // OTP-1: bắt buộc khi type = OTP (mã phiên trả về từ /api/auth/send-otp); bỏ qua khi đăng nhập mật khẩu
    private String challengeId;
}
