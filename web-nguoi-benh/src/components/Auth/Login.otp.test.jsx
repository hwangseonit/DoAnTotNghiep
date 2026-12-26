// OTP-1: DOM test đăng nhập OTP (Login + AuthProvider + router thật; mock tại ranh giới authService và toast).
// OTP-1-fix1: AuthContext gọi requestOtpLogin + saveSession; đường commit phiên thật được kiểm ở Login.session.test.jsx.
// Không gọi mạng/backend; không chứng minh trình duyệt thật hay Redis.
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { toast } from 'sonner';
import authService from '../../services/authService';
import { AuthProvider } from '../../contexts/AuthContext';
import Login from './Login';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() } }));
vi.mock('../../services/authService', () => ({
    default: {
        sendLoginOTP: vi.fn(),
        requestOtpLogin: vi.fn(),
        saveSession: vi.fn(),
        loginWithPassword: vi.fn(),
        getCurrentUser: vi.fn(() => null),
        logout: vi.fn(),
    },
}));

const PHONE = '0900000004';

function deferred() {
    let resolve;
    let reject;
    const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
    return { promise, resolve, reject };
}

const challengeResponse = (challengeId, resendAfterSeconds = 60, expiresInSeconds = 300) =>
    ({ data: { challengeId, resendAfterSeconds, expiresInSeconds }, message: 'Send OTP successful' });

function renderLogin() {
    return render(
        <MemoryRouter>
            <AuthProvider>
                <Login />
            </AuthProvider>
        </MemoryRouter>
    );
}

const click = (name) => fireEvent.click(screen.getByRole('button', { name }));
const typePhone = (value) => fireEvent.change(document.querySelector('#phone-otp'), { target: { name: 'phone', value } });
const typeOtp = (value) => fireEvent.change(document.querySelector('#otp'), { target: { name: 'otp', value } });

async function openOtpAndSend(phone = PHONE) {
    click('Đăng nhập bằng OTP');
    typePhone(phone);
    await act(async () => {
        click('Gửi mã OTP');
    });
}

beforeEach(() => {
    vi.mocked(authService.sendLoginOTP).mockReset();
    vi.mocked(authService.requestOtpLogin).mockReset();
    vi.mocked(authService.loginWithPassword).mockReset();
    vi.mocked(toast.error).mockReset();
    vi.mocked(toast.success).mockReset();
});

describe('Login: đăng nhập OTP theo challenge', () => {
    it('gửi đúng challengeId của lần xin mã; cooldown lấy từ server và tách khỏi hạn dùng mã', async () => {
        vi.mocked(authService.sendLoginOTP).mockResolvedValue(challengeResponse('c-1', 60, 300));
        vi.mocked(authService.requestOtpLogin).mockResolvedValue({ data: { accessToken: 't', userResponse: { id: 1 } } });
        renderLogin();
        await openOtpAndSend();

        expect(authService.sendLoginOTP).toHaveBeenCalledWith(PHONE);
        expect(screen.getByRole('button', { name: 'Gửi lại sau 1:00' })).toBeTruthy();   // 60 giây, không phải 5:00
        expect(screen.getByText(/hiệu lực 5 phút/)).toBeTruthy();
        typeOtp('012345');
        await act(async () => {
            click('Xác nhận');
        });
        expect(authService.requestOtpLogin).toHaveBeenCalledWith(PHONE, '012345', 'c-1');
    });

    it('mã không đúng 6 chữ số bị chặn trước khi gọi API', async () => {
        vi.mocked(authService.sendLoginOTP).mockResolvedValue(challengeResponse('c-1'));
        renderLogin();
        await openOtpAndSend();
        for (const bad of ['12345', '12a456', '٠١٢٣٤٥']) {
            typeOtp(bad);
            await act(async () => {
                click('Xác nhận');
            });
        }
        expect(toast.error).toHaveBeenCalledWith('Mã OTP gồm đúng 6 chữ số.');
        expect(authService.requestOtpLogin).not.toHaveBeenCalled();
    });

    it('response xin mã cũ đến muộn không ghi đè challenge/SĐT mới', async () => {
        const late = deferred();
        vi.mocked(authService.sendLoginOTP)
            .mockResolvedValueOnce(challengeResponse('c-1', 0))      // không cooldown để gửi lại ngay
            .mockReturnValueOnce(late.promise)                       // gửi lại → chờ (A)
            .mockResolvedValueOnce(challengeResponse('c-3', 60));    // sau khi đổi SĐT (B)
        vi.mocked(authService.requestOtpLogin).mockResolvedValue({ data: { accessToken: 't', userResponse: { id: 1 } } });
        renderLogin();
        await openOtpAndSend();
        await act(async () => {
            click('Gửi lại mã OTP');
        });
        click('Đổi số điện thoại');                                 // rời ngữ cảnh: vô hiệu response A đang chờ
        typePhone('0900000008');
        await act(async () => {
            click('Gửi mã OTP');
        });
        await act(async () => {
            late.resolve(challengeResponse('c-2', 60));             // A về muộn
        });
        expect(screen.getByText(/0900000008/)).toBeTruthy();
        typeOtp('654321');
        await act(async () => {
            click('Xác nhận');
        });
        expect(authService.requestOtpLogin).toHaveBeenCalledTimes(1);
        expect(authService.requestOtpLogin).toHaveBeenCalledWith('0900000008', '654321', 'c-3');
    });

    it('429 dùng thời gian chờ Retry-After của server và không tự gửi lại', async () => {
        vi.mocked(authService.sendLoginOTP).mockRejectedValue(
            Object.assign(new Error('Vui lòng chờ trước khi xin mã OTP mới'), { status: 429, code: 'OTP_429_COOLDOWN', retryAfterSeconds: 42 }));
        renderLogin();
        await openOtpAndSend();
        expect(screen.getByRole('button', { name: 'Đợi 0:42' })).toBeTruthy();
        expect(document.querySelector('#otp')).toBeNull();          // vẫn ở bước nhập SĐT
        expect(authService.sendLoginOTP).toHaveBeenCalledTimes(1);
        expect(toast.error).toHaveBeenCalledWith('Vui lòng chờ trước khi xin mã OTP mới');
    });

    it('OTP sai: giữ phiên đăng nhập hiện có và challenge, không tự xin mã mới', async () => {
        localStorage.setItem('accessToken', 'tok-cu');
        vi.mocked(authService.sendLoginOTP).mockResolvedValue(challengeResponse('c-1'));
        vi.mocked(authService.requestOtpLogin)
            .mockRejectedValueOnce(Object.assign(new Error('Mã OTP không đúng'), { status: 400, code: 'OTP_400_INVALID' }))
            .mockResolvedValueOnce({ data: { accessToken: 't', userResponse: { id: 1 } } });
        renderLogin();
        await openOtpAndSend();
        typeOtp('000000');
        await act(async () => {
            click('Xác nhận');
        });
        expect(toast.error).toHaveBeenCalledWith('Mã OTP không đúng');
        expect(localStorage.getItem('accessToken')).toBe('tok-cu');
        expect(document.querySelector('#otp')).toBeTruthy();        // vẫn ở bước nhập mã
        typeOtp('111111');
        await act(async () => {
            click('Xác nhận');
        });
        expect(authService.requestOtpLogin).toHaveBeenLastCalledWith(PHONE, '111111', 'c-1');
        expect(authService.sendLoginOTP).toHaveBeenCalledTimes(1);
    });

    it('challenge hết hạn/bị khóa: khóa nút xác nhận, yêu cầu gửi lại, không tự gửi', async () => {
        vi.mocked(authService.sendLoginOTP).mockResolvedValue(challengeResponse('c-1'));
        vi.mocked(authService.requestOtpLogin).mockRejectedValue(
            Object.assign(new Error('Mã OTP đã hết hạn'), { status: 400, code: 'OTP_400_EXPIRED' }));
        renderLogin();
        await openOtpAndSend();
        typeOtp('123456');
        await act(async () => {
            click('Xác nhận');
        });
        expect(screen.getByText('Mã OTP không còn hiệu lực. Vui lòng gửi lại mã OTP.')).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Xác nhận' }).disabled).toBe(true);
        expect(authService.sendLoginOTP).toHaveBeenCalledTimes(1);
    });

    it('response xin mã về sau khi rời trang bị bỏ', async () => {
        const late = deferred();
        vi.mocked(authService.sendLoginOTP).mockReturnValue(late.promise);
        const ui = renderLogin();
        await openOtpAndSend();
        ui.unmount();
        await act(async () => {
            late.resolve(challengeResponse('c-1'));
        });
        expect(toast.success).not.toHaveBeenCalled();
    });

    it('nhánh đăng nhập mật khẩu giữ nguyên', async () => {
        vi.mocked(authService.loginWithPassword).mockResolvedValue({ data: { accessToken: 't', userResponse: { id: 1 } } });
        renderLogin();
        fireEvent.change(document.querySelector('#phone'), { target: { name: 'phone', value: PHONE } });
        fireEvent.change(document.querySelector('#password'), { target: { name: 'password', value: 'abc123' } });
        await act(async () => {
            click('Đăng nhập');
        });
        await waitFor(() => expect(authService.loginWithPassword).toHaveBeenCalledWith(PHONE, 'abc123'));
        expect(authService.requestOtpLogin).not.toHaveBeenCalled();
    });
});
