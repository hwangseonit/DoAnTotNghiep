// CHATBOT-HISTORY-FIX5: đường lỗi STOMP qua CALLBACK THẬT — dùng @stomp/stompjs thật (không giả lập Client),
// socket giả trả khung ERROR có token giả trong header message và body. Kiểm: callback lỗi của nơi gọi chỉ nhận { code } đã lọc,
// console không có token/khung.
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

const TOKEN = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI5OTkifQ.token-gia-trong-du-lieu-loi';
const sockets = [];

vi.mock('sockjs-client', () => ({
    default: class FakeSockJS {
        constructor(url) {
            this.url = url;
            this.readyState = 0;
            this.sent = [];
            sockets.push(this);
            setTimeout(() => { this.readyState = 1; this.onopen && this.onopen({}); }, 0);
        }
        send(data) {
            this.sent.push(String(data));
            if (String(data).startsWith('CONNECT')) {
                // máy chủ từ chối: khung ERROR chứa token giả trong header message và body
                const frame = `ERROR\nmessage:CHAT_401: Cần đăng nhập Authorization: Bearer ${TOKEN}\ncontent-type:text/plain\n\nchi tiết Bearer ${TOKEN}\0`;
                setTimeout(() => this.onmessage && this.onmessage({ data: frame }), 0);
            }
        }
        close() {
            if (this.readyState === 3) return;
            this.readyState = 3;
            setTimeout(() => this.onclose && this.onclose({ code: 1000, reason: '', wasClean: true }), 0);
        }
    },
}));

let svc;
let spies;
beforeEach(async () => {
    sockets.length = 0;
    localStorage.setItem('accessToken', TOKEN);
    spies = ['log', 'warn', 'error', 'info', 'debug'].map((m) => vi.spyOn(console, m).mockImplementation(() => { }));
    vi.resetModules();
    svc = (await import('./websocketService.js')).default;
});
afterEach(() => { svc.endSession(); localStorage.clear(); vi.restoreAllMocks(); });

it('khung ERROR thật (qua stompjs) có token giả → callback chỉ nhận mã CHAT_401, console không có token/khung', async () => {
    const loi = vi.fn();
    const ok = vi.fn();
    svc.connect(ok, loi);
    await vi.waitFor(() => expect(loi).toHaveBeenCalled(), { timeout: 3000 });
    expect(sockets[0].sent[0]).toMatch(/^CONNECT\n/);                     // stompjs thật đã gửi CONNECT
    expect(sockets[0].sent[0]).toContain(`Authorization:Bearer ${TOKEN}`); // token vẫn gửi tới backend
    expect(ok).not.toHaveBeenCalled();
    expect(loi).toHaveBeenCalledTimes(1);
    expect(loi.mock.calls[0]).toEqual([{ code: 'CHAT_401' }]);
    expect(JSON.stringify(loi.mock.calls)).not.toContain(TOKEN);
    const text = spies.flatMap((s) => s.mock.calls).map((a) => a.map((x) => (typeof x === 'string' ? x : JSON.stringify(x))).join(' ')).join('\n');
    expect(text).not.toContain(TOKEN);
    expect(text).not.toMatch(/Bearer\s|authorization|ERROR\n|CONNECT\n/i);
    expect(text).toContain('STOMP Error: CHAT_401');
});
