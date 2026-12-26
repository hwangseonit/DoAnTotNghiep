package com.dcm.demo.service.otp;

/**
 * OTP-1: hợp đồng OTP đăng nhập đã chốt. Giá trị cố định trong code (không đọc cấu hình) để không phụ thuộc file
 * cấu hình chưa duyệt.
 * <ul>
 *   <li>mã: chuỗi đúng {@value #CODE_LENGTH} chữ số (giữ số 0 đầu), sinh bằng SecureRandom;</li>
 *   <li>hạn dùng challenge {@value #TTL_SECONDS} giây; tối đa {@value #MAX_WRONG_ATTEMPTS} lần sai mỗi challenge;</li>
 *   <li>gửi lại sau {@value #RESEND_COOLDOWN_SECONDS} giây;</li>
 *   <li>tối đa {@value #MAX_ISSUES_PER_WINDOW} lần cấp mã trong cửa sổ CỐ ĐỊNH {@value #ISSUE_WINDOW_SECONDS} giây
 *       tính từ lần cấp đầu của cửa sổ (theo SĐT + mục đích). Không phải cửa sổ trượt: sát ranh giới, tối đa
 *       2 × {@value #MAX_ISSUES_PER_WINDOW} lần cấp có thể nằm trong một khoảng 60 phút bất kỳ (vẫn bị cooldown chặn).</li>
 * </ul>
 */
public final class OtpPolicy {
    public static final int CODE_LENGTH = 6;
    public static final int TTL_SECONDS = 300;
    public static final int MAX_WRONG_ATTEMPTS = 5;
    public static final int RESEND_COOLDOWN_SECONDS = 60;
    public static final int MAX_ISSUES_PER_WINDOW = 5;
    public static final int ISSUE_WINDOW_SECONDS = 3600;

    private OtpPolicy() {
    }
}
