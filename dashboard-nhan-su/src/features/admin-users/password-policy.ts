import * as z from 'zod'

/**
 * ACCOUNT-GUARD-1: chính sách mật khẩu MỚI, khớp backend (`PasswordPolicy`): ≥ 15 ký tự (đếm theo ký tự Unicode),
 * ≤ 72 byte UTF-8 (giới hạn BCrypt), không trim. Chỉ dùng cho form tạo tài khoản và đặt lại mật khẩu; không áp cho
 * ô đăng nhập hay mật khẩu cũ.
 */
export const PASSWORD_MIN_LENGTH = 15
export const PASSWORD_MAX_BYTES = 72
export const PASSWORD_MIN_MESSAGE = `Mật khẩu mới phải có ít nhất ${PASSWORD_MIN_LENGTH} ký tự`
export const PASSWORD_MAX_MESSAGE = `Mật khẩu mới không được vượt quá ${PASSWORD_MAX_BYTES} byte`

export const newPasswordSchema = z
    .string()
    .refine((value) => Array.from(value).length >= PASSWORD_MIN_LENGTH, { message: PASSWORD_MIN_MESSAGE })
    .refine((value) => new TextEncoder().encode(value).length <= PASSWORD_MAX_BYTES, { message: PASSWORD_MAX_MESSAGE })
