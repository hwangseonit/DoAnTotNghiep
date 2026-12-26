// CHATBOT-HISTORY-FIX5: mọi đường kết thúc phiên của web bệnh nhân đi qua một luồng dùng chung.
import { beforeEach, expect, it, vi } from 'vitest';

const m = vi.hoisted(() => ({ endSession: vi.fn() }));
vi.mock('./websocketService', () => ({ default: { endSession: m.endSession } }));

import authService from './authService';
import apiRequest from './api';
import { onSessionEnd, currentGeneration } from './sessionLifecycle';

beforeEach(() => {
    m.endSession.mockReset();
    localStorage.setItem('accessToken', 'token-A');
    localStorage.setItem('user', JSON.stringify({ id: 3 }));
});

it('authService.logout (nút Header và trang hồ sơ qua AuthContext.logout): xóa token, đóng socket, báo nơi giữ dữ liệu phiên', () => {
    const nghe = vi.fn();
    const huy = onSessionEnd(nghe);
    const g = currentGeneration();
    authService.logout();
    huy();
    expect(localStorage.getItem('accessToken')).toBeNull();
    expect(localStorage.getItem('user')).toBeNull();
    expect(m.endSession).toHaveBeenCalledTimes(1);
    expect(nghe).toHaveBeenCalledWith(g + 1);
});

it('phiên hết hạn (401 không phải lỗi đăng nhập): cùng luồng — xóa token, đóng socket, báo dọn dữ liệu', async () => {
    vi.useFakeTimers();
    const nghe = vi.fn();
    const huy = onSessionEnd(nghe);
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ data: 'AUTH_403' }), { status: 401, headers: { 'content-type': 'application/json' } })));
    await expect(apiRequest('/conversations')).rejects.toMatchObject({ status: 401 });
    huy();
    vi.unstubAllGlobals();
    vi.useRealTimers();
    expect(localStorage.getItem('accessToken')).toBeNull();
    expect(m.endSession).toHaveBeenCalledTimes(1);
    expect(nghe).toHaveBeenCalledTimes(1);
});

it('401 của yêu cầu không mang token, hoặc về muộn của phiên cũ sau khi đổi phiên → không đăng xuất phiên hiện tại', async () => {
    const { endClientSession } = await import('./sessionLifecycle');
    const tra401 = () => new Response(JSON.stringify({ data: 'X' }), { status: 401, headers: { 'content-type': 'application/json' } });
    // (1) không token
    localStorage.removeItem('accessToken');
    vi.stubGlobal('fetch', vi.fn(async () => tra401()));
    await expect(apiRequest('/conversations')).rejects.toMatchObject({ status: 401 });
    expect(m.endSession).not.toHaveBeenCalled();
    // (2) yêu cầu của phiên A về muộn sau khi B đăng nhập
    localStorage.setItem('accessToken', 'token-A');
    let tra;
    vi.stubGlobal('fetch', vi.fn(() => new Promise((r) => { tra = r; })));
    const p = apiRequest('/conversations/1/messages');
    await vi.waitFor(() => expect(tra).toBeTypeOf('function'));
    endClientSession();                       // A kết thúc, B đăng nhập
    m.endSession.mockReset();
    localStorage.setItem('accessToken', 'token-B');
    tra(tra401());
    await expect(p).rejects.toMatchObject({ status: 401 });
    vi.unstubAllGlobals();
    expect(localStorage.getItem('accessToken')).toBe('token-B');
    expect(m.endSession).not.toHaveBeenCalled();
});
