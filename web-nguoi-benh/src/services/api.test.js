import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, apiRequest } from './api';

const jsonResponse = (status, body) => new Response(JSON.stringify(body), {
    status, headers: { 'Content-Type': 'application/json' },
});

describe('apiRequest', () => {
    let fetchMock;
    let originalLocation;

    beforeEach(() => {
        fetchMock = vi.fn();
        vi.stubGlobal('fetch', fetchMock);
        originalLocation = window.location;
        Object.defineProperty(window, 'location', { configurable: true, value: { href: 'http://localhost/dat-lich' } });
        localStorage.setItem('accessToken', 'tok');
        localStorage.setItem('user', '{}');
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        vi.useRealTimers();
        Object.defineProperty(window, 'location', { configurable: true, value: originalLocation });
    });

    it('returns JSON success bodies unchanged (envelope or bare array)', async () => {
        fetchMock.mockResolvedValueOnce(jsonResponse(200, { data: [1], message: 'ok' }));
        await expect(apiRequest('/x')).resolves.toEqual({ data: [1], message: 'ok' });
        fetchMock.mockResolvedValueOnce(jsonResponse(200, [{ id: 1 }]));
        await expect(apiRequest('/doctors', 'GET', null, false)).resolves.toEqual([{ id: 1 }]);
        expect(fetchMock.mock.calls[0][1].headers.Authorization).toBe('Bearer tok');
        expect(fetchMock.mock.calls[1][1].headers.Authorization).toBeUndefined();
    });

    it('returns null for non-JSON success, as before', async () => {
        fetchMock.mockResolvedValueOnce(new Response('', { status: 200, headers: { 'Content-Type': 'text/plain' } }));
        await expect(apiRequest('/x', 'POST', {})).resolves.toBeNull();
    });

    it('keeps message and adds status/code/kind for JSON HTTP errors', async () => {
        fetchMock.mockResolvedValueOnce(jsonResponse(409, { data: 'APPT_409_DOCTOR', message: 'Bác sĩ đã có lịch hẹn' }));
        const error = await apiRequest('/appointments', 'POST', {}).catch((e) => e);
        expect(error).toBeInstanceOf(ApiError);
        expect(error).toBeInstanceOf(Error);
        expect(error).toMatchObject({ message: 'Bác sĩ đã có lịch hẹn', status: 409, code: 'APPT_409_DOCTOR', kind: 'http' });
    });

    // OTP-1: thời gian chờ từ header Retry-After (giây) của 429; không có/không hợp lệ → null
    it('exposes Retry-After seconds on HTTP errors and keeps the session', async () => {
        fetchMock.mockResolvedValueOnce(new Response(JSON.stringify({ data: 'OTP_429_COOLDOWN', message: 'Vui lòng chờ' }), {
            status: 429, headers: { 'Content-Type': 'application/json', 'Retry-After': '45' },
        }));
        const error = await apiRequest('/auth/send-otp', 'POST', { to: '0900000004' }, false).catch((e) => e);
        expect(error).toMatchObject({ status: 429, code: 'OTP_429_COOLDOWN', retryAfterSeconds: 45, kind: 'http', message: 'Vui lòng chờ' });
        expect(localStorage.getItem('accessToken')).toBe('tok');

        for (const value of [null, 'Wed, 21 Oct 2026 07:28:00 GMT', '-3', '0', 'abc']) {
            const headers = { 'Content-Type': 'application/json' };
            if (value !== null) headers['Retry-After'] = value;
            fetchMock.mockResolvedValueOnce(new Response(JSON.stringify({ data: 'X', message: 'm' }), { status: 429, headers }));
            const e = await apiRequest('/x').catch((err) => err);
            expect(e.retryAfterSeconds).toBeNull();
        }
        fetchMock.mockResolvedValueOnce(new Response('busy', { status: 503, headers: { 'Content-Type': 'text/plain', 'Retry-After': '7' } }));
        const textError = await apiRequest('/x').catch((e) => e);
        expect(textError).toMatchObject({ status: 503, retryAfterSeconds: 7, message: 'busy' });
    });

    it('OTP 400 errors are business errors: no logout or redirect', async () => {
        fetchMock.mockResolvedValueOnce(jsonResponse(400, { data: 'OTP_400_INVALID', message: 'Mã OTP không đúng' }));
        const error = await apiRequest('/auth/login', 'POST', {}, false).catch((e) => e);
        expect(error).toMatchObject({ status: 400, code: 'OTP_400_INVALID', retryAfterSeconds: null });
        expect(localStorage.getItem('accessToken')).toBe('tok');
        expect(window.location.href).toBe('http://localhost/dat-lich');
    });

    it('handles JSON errors whose body is not readable', async () => {
        fetchMock.mockResolvedValueOnce(new Response('{bad', { status: 500, headers: { 'Content-Type': 'application/json' } }));
        const error = await apiRequest('/x').catch((e) => e);
        expect(error).toMatchObject({ message: 'API request failed', status: 500, code: null, kind: 'http' });
    });

    it('keeps the text message for non-JSON HTTP errors and adds status', async () => {
        fetchMock.mockResolvedValueOnce(new Response('Bad Gateway', { status: 502, headers: { 'Content-Type': 'text/html' } }));
        const error = await apiRequest('/x').catch((e) => e);
        expect(error).toMatchObject({ message: 'Bad Gateway', status: 502, kind: 'http' });
    });

    it('marks fetch failures as network errors and keeps the original message', async () => {
        fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'));
        const error = await apiRequest('/appointments', 'POST', {}).catch((e) => e);
        expect(error).toMatchObject({ kind: 'network', status: null, message: 'Failed to fetch' });
    });

    it('marks an unreadable 2xx body as a decode error (result unknown), not an HTTP failure', async () => {
        fetchMock.mockResolvedValueOnce(new Response('{"data":', { status: 200, headers: { 'Content-Type': 'application/json' } }));
        const error = await apiRequest('/appointments', 'POST', {}).catch((e) => e);
        expect(error).toMatchObject({ kind: 'decode', status: 200 });
    });

    it('AUTH_401 keeps the session and does not redirect', async () => {
        vi.useFakeTimers();
        fetchMock.mockResolvedValueOnce(jsonResponse(401, { data: 'AUTH_401', message: 'Sai mật khẩu' }));
        const error = await apiRequest('/auth/login', 'POST', {}).catch((e) => e);
        expect(error).toMatchObject({ message: 'Sai mật khẩu', status: 401, code: 'AUTH_401', kind: 'http' });
        vi.runAllTimers();
        expect(localStorage.getItem('accessToken')).toBe('tok');
        expect(window.location.href).toBe('http://localhost/dat-lich');
    });

    it('other 401s clear the session and redirect to /login as before, with status/code', async () => {
        vi.useFakeTimers();
        fetchMock.mockResolvedValueOnce(jsonResponse(401, { data: 'AUTH_401_REQUIRED', message: 'Cần đăng nhập' }));
        const error = await apiRequest('/appointments', 'POST', {}).catch((e) => e);
        expect(error).toMatchObject({ message: 'Phiên đăng nhập đã hết hạn.', status: 401, code: 'AUTH_401_REQUIRED', kind: 'http' });
        expect(localStorage.getItem('accessToken')).toBeNull();
        expect(localStorage.getItem('user')).toBeNull();
        vi.runAllTimers();
        expect(window.location.href).toBe('/login');
    });

    it('non-JSON 401 also redirects', async () => {
        vi.useFakeTimers();
        fetchMock.mockResolvedValueOnce(new Response('', { status: 401 }));
        const error = await apiRequest('/x').catch((e) => e);
        expect(error).toMatchObject({ status: 401, code: null, kind: 'http' });
        vi.runAllTimers();
        expect(window.location.href).toBe('/login');
    });
});
