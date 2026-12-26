// OTP-1-fix1: DOM test đường commit phiên đăng nhập OTP với authService + AuthContext THẬT; chỉ mock tại ranh giới
// apiRequest (không gọi mạng) và toast. Kiểm localStorage và người dùng hiện tại của AuthContext.
// Không chứng minh trình duyệt thật hay backend thật.
import { act, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { toast } from 'sonner';
import apiRequest from '../../services/api';
import { AuthProvider, useAuth } from '../../contexts/AuthContext';
import Login from './Login';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() } }));
vi.mock('../../services/api', () => ({ default: vi.fn(), apiRequest: vi.fn() }));

const PHONE = '0900000004';

function deferred() {
    let resolve;
    let reject;
    const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
    return { promise, resolve, reject };
}

const loginOk = (id) => ({ data: { accessToken: `tok-${id}`, userResponse: { id, name: `User ${id}` } }, message: 'Login successful' });
const challenge = (id) => ({ data: { challengeId: id, resendAfterSeconds: 0, expiresInSeconds: 300 }, message: 'Send OTP successful' });

/** Hiển thị người dùng hiện tại của AuthContext. */
function UserProbe() {
    const { user } = useAuth();
    return <div data-testid="current-user">{user ? String(user.id) : 'none'}</div>;
}

function renderApp() {
    return render(
        <MemoryRouter initialEntries={['/login']}>
            <AuthProvider>
                <UserProbe />
                <Routes>
                    <Route path="/login" element={<Login />} />
                    <Route path="/" element={<div>TRANG CHU</div>} />
                </Routes>
            </AuthProvider>
        </MemoryRouter>
    );
}

/** apiRequest giả theo endpoint: send-otp trả challenge theo thứ tự; login trả theo hàng đợi (Promise hoặc giá trị). */
function routeApi({ challenges = [], logins = [] }) {
    vi.mocked(apiRequest).mockImplementation((endpoint, method, body) => {
        if (endpoint === '/auth/send-otp') return Promise.resolve(challenges.shift());
        if (endpoint === '/auth/login') {
            const next = logins.shift();
            return next instanceof Promise ? next : Promise.resolve(next);
        }
        return Promise.reject(new Error(`endpoint lạ ${endpoint} ${method} ${JSON.stringify(body)}`));
    });
}

const click = (name) => fireEvent.click(screen.getByRole('button', { name }));
const currentUser = () => screen.getByTestId('current-user').textContent;
const type = (selector, name, value) => fireEvent.change(document.querySelector(selector), { target: { name, value } });

async function sendOtp(phone = PHONE) {
    type('#phone-otp', 'phone', phone);
    await act(async () => {
        click('Gửi mã OTP');
    });
}

async function submitOtp(code) {
    type('#otp', 'otp', code);
    await act(async () => {
        click('Xác nhận');
    });
}

const wait = (ms) => act(() => new Promise((r) => setTimeout(r, ms)));

beforeEach(() => {
    vi.mocked(apiRequest).mockReset();
    vi.mocked(toast.success).mockReset();
});

describe('Login OTP: response xác minh cũ không được commit phiên', () => {
    it('xác minh A → chuyển sang đăng nhập mật khẩu → A trả thành công muộn: không ghi token/user, không điều hướng', async () => {
        const lateA = deferred();
        routeApi({ challenges: [challenge('c-1')], logins: [lateA.promise] });
        renderApp();
        click('Đăng nhập bằng OTP');
        await sendOtp();
        await submitOtp('012345');
        click('Đăng nhập bằng mật khẩu');
        await act(async () => {
            lateA.resolve(loginOk('A'));
        });
        await wait(900);
        expect(localStorage.getItem('accessToken')).toBeNull();
        expect(localStorage.getItem('user')).toBeNull();
        expect(currentUser()).toBe('none');
        expect(screen.queryByText('TRANG CHU')).toBeNull();
        expect(toast.success).not.toHaveBeenCalledWith('Đăng nhập thành công!');
    });

    it('B đã đăng nhập bằng mật khẩu → response OTP A cũ đến muộn không ghi đè phiên B', async () => {
        const lateA = deferred();
        routeApi({ challenges: [challenge('c-1')], logins: [lateA.promise, loginOk('B')] });
        renderApp();
        click('Đăng nhập bằng OTP');
        await sendOtp();
        await submitOtp('012345');
        click('Đăng nhập bằng mật khẩu');
        type('#phone', 'phone', '0900000008');
        type('#password', 'password', 'abc123');
        await act(async () => {
            click('Đăng nhập');
        });
        expect(localStorage.getItem('accessToken')).toBe('tok-B');
        await act(async () => {
            lateA.resolve(loginOk('A'));
        });
        expect(localStorage.getItem('accessToken')).toBe('tok-B');
        expect(JSON.parse(localStorage.getItem('user')).id).toBe('B');
        expect(currentUser()).toBe('B');
    });

    it('A → đổi số → A lại (cùng SĐT): response của lần A cũ không được commit, lần mới commit đúng', async () => {
        const lateA1 = deferred();
        routeApi({ challenges: [challenge('c-1'), challenge('c-2')], logins: [lateA1.promise, loginOk('A2')] });
        renderApp();
        click('Đăng nhập bằng OTP');
        await sendOtp(PHONE);
        await submitOtp('012345');
        click('Đổi số điện thoại');
        await sendOtp(PHONE);                     // cùng số, phiên mới
        await submitOtp('654321');
        expect(localStorage.getItem('accessToken')).toBe('tok-A2');
        await act(async () => {
            lateA1.resolve(loginOk('A1'));
        });
        expect(localStorage.getItem('accessToken')).toBe('tok-A2');
        expect(currentUser()).toBe('A2');
        const loginBodies = vi.mocked(apiRequest).mock.calls.filter(([e]) => e === '/auth/login').map(([, , b]) => b.challengeId);
        expect(loginBodies).toEqual(['c-1', 'c-2']);
    });

    it('unmount trang đăng nhập trước khi response về: không ghi token/user', async () => {
        const late = deferred();
        routeApi({ challenges: [challenge('c-1')], logins: [late.promise] });
        const ui = renderApp();
        click('Đăng nhập bằng OTP');
        await sendOtp();
        await submitOtp('012345');
        ui.unmount();
        await act(async () => {
            late.resolve(loginOk('A'));
        });
        expect(localStorage.getItem('accessToken')).toBeNull();
        expect(localStorage.getItem('user')).toBeNull();
    });

    it('timer điều hướng cũ bị hủy khi đổi ngữ cảnh trước khi hết 800 ms', async () => {
        routeApi({ challenges: [challenge('c-1')], logins: [loginOk('A')] });
        renderApp();
        click('Đăng nhập bằng OTP');
        await sendOtp();
        await submitOtp('012345');
        expect(currentUser()).toBe('A');           // đã commit hợp lệ
        click('Đăng nhập bằng mật khẩu');          // rời ngữ cảnh trước khi điều hướng
        await wait(1000);
        expect(screen.queryByText('TRANG CHU')).toBeNull();
    });

    it('đăng nhập OTP hợp lệ commit đúng một lần rồi điều hướng', async () => {
        const setItem = vi.spyOn(Storage.prototype, 'setItem');
        routeApi({ challenges: [challenge('c-1')], logins: [loginOk('A')] });
        renderApp();
        click('Đăng nhập bằng OTP');
        await sendOtp();
        await submitOtp('012345');
        expect(localStorage.getItem('accessToken')).toBe('tok-A');
        expect(currentUser()).toBe('A');
        expect(setItem.mock.calls.filter(([k]) => k === 'accessToken')).toHaveLength(1);
        expect(toast.success).toHaveBeenCalledWith('Đăng nhập thành công!');
        await wait(900);
        expect(screen.getByText('TRANG CHU')).toBeTruthy();
        setItem.mockRestore();
    });

    it('đăng nhập mật khẩu hợp lệ vẫn commit phiên như trước', async () => {
        routeApi({ logins: [loginOk('P')] });
        renderApp();
        type('#phone', 'phone', PHONE);
        type('#password', 'password', 'abc123');
        await act(async () => {
            click('Đăng nhập');
        });
        expect(localStorage.getItem('accessToken')).toBe('tok-P');
        expect(currentUser()).toBe('P');
    });
});
