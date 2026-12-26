// OTP-1: hợp đồng gọi API đăng nhập OTP của authService (mock tại ranh giới apiRequest; không gọi mạng).
import { beforeEach, describe, expect, it, vi } from 'vitest';
import apiRequest from './api';
import authService from './authService';

vi.mock('./api', () => ({ default: vi.fn(), apiRequest: vi.fn() }));

beforeEach(() => {
    vi.mocked(apiRequest).mockReset();
});

describe('authService OTP', () => {
    it('loginWithOTP gửi kèm challengeId của lần xin mã, không gửi token', async () => {
        vi.mocked(apiRequest).mockResolvedValue({ data: { accessToken: 'tok-moi', userResponse: { id: 1 } } });
        await authService.loginWithOTP('0900000004', '012345', 'c-1');
        expect(apiRequest).toHaveBeenCalledWith('/auth/login', 'POST',
            { username: '0900000004', password: '012345', type: 'OTP', challengeId: 'c-1' }, false);
        expect(localStorage.getItem('accessToken')).toBe('tok-moi');
    });

    it('sendLoginOTP trả nguyên response chứa challengeId/thời gian chờ để Login dùng', async () => {
        const response = { data: { challengeId: 'c-1', resendAfterSeconds: 60, expiresInSeconds: 300 } };
        vi.mocked(apiRequest).mockResolvedValue(response);
        await expect(authService.sendLoginOTP('0900000004')).resolves.toBe(response);
        expect(apiRequest).toHaveBeenCalledWith('/auth/send-otp', 'POST', { to: '0900000004' }, false);
    });

    // OTP-1-fix1: tách gửi xác minh khỏi commit phiên
    it('requestOtpLogin chỉ gửi, không ghi token/user; saveSession mới ghi phiên', async () => {
        localStorage.setItem('accessToken', 'tok-B');
        localStorage.setItem('user', JSON.stringify({ id: 'B' }));
        const response = { data: { accessToken: 'tok-A', userResponse: { id: 'A' } } };
        vi.mocked(apiRequest).mockResolvedValue(response);
        await expect(authService.requestOtpLogin('0900000004', '012345', 'c-1')).resolves.toBe(response);
        expect(apiRequest).toHaveBeenCalledWith('/auth/login', 'POST',
            { username: '0900000004', password: '012345', type: 'OTP', challengeId: 'c-1' }, false);
        expect(localStorage.getItem('accessToken')).toBe('tok-B');
        expect(JSON.parse(localStorage.getItem('user')).id).toBe('B');
        authService.saveSession(response);
        expect(localStorage.getItem('accessToken')).toBe('tok-A');
        expect(JSON.parse(localStorage.getItem('user')).id).toBe('A');
        authService.saveSession({ data: {} });           // response không có token: không ghi gì
        expect(localStorage.getItem('accessToken')).toBe('tok-A');
    });

    it('lỗi đăng nhập OTP không ghi token', async () => {
        localStorage.setItem('accessToken', 'tok-cu');
        vi.mocked(apiRequest).mockRejectedValue(Object.assign(new Error('Mã OTP không đúng'), { status: 400, code: 'OTP_400_INVALID' }));
        await expect(authService.loginWithOTP('0900000004', '000000', 'c-1')).rejects.toMatchObject({ code: 'OTP_400_INVALID' });
        expect(localStorage.getItem('accessToken')).toBe('tok-cu');
    });
});
