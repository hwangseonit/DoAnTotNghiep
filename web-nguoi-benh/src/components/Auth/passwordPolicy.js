// ACCOUNT-GUARD-1: chính sách mật khẩu MỚI khớp backend (PasswordPolicy): ≥ 15 ký tự (đếm theo ký tự Unicode),
// ≤ 72 byte UTF-8 (giới hạn BCrypt), không trim. Chỉ dùng khi tự đổi mật khẩu; không áp cho ô đăng nhập hay mật khẩu cũ.
export const PASSWORD_MIN_LENGTH = 15;
export const PASSWORD_MAX_BYTES = 72;
export const PASSWORD_MIN_MESSAGE = `Mật khẩu mới phải có ít nhất ${PASSWORD_MIN_LENGTH} ký tự`;
export const PASSWORD_MAX_MESSAGE = `Mật khẩu mới không được vượt quá ${PASSWORD_MAX_BYTES} byte`;

/** Trả thông báo lỗi nếu mật khẩu mới không đạt chính sách, ngược lại trả null. */
export function newPasswordError(password) {
    if (Array.from(password ?? '').length < PASSWORD_MIN_LENGTH) {
        return PASSWORD_MIN_MESSAGE;
    }
    if (new TextEncoder().encode(password).length > PASSWORD_MAX_BYTES) {
        return PASSWORD_MAX_MESSAGE;
    }
    return null;
}
