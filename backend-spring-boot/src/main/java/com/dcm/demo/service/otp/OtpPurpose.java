package com.dcm.demo.service.otp;

/**
 * OTP-1: mục đích của challenge, do server quyết định (không nhận từ client). Mỗi mục đích có namespace Redis riêng.
 * Chỉ có LOGIN; REGISTER và xác thực người thân vẫn dùng cơ chế legacy ({@code SendMessage.checkOtp}, key
 * {@code otp:<sđt>}), chưa được OTP-1 bảo vệ.
 */
public enum OtpPurpose {
    LOGIN
}
