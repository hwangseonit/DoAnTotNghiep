// CHATBOT-HISTORY-FIX4/FIX5: websocketService (web bệnh nhân)
//  - không log khung STOMP/token/nội dung tin; vẫn gửi token tới backend;
//  - đăng ký theo kênh + mục đích, một subscription STOMP mỗi kênh; đăng ký đang chờ khi chưa kết nối;
//  - rời phòng khi đang kết nối lại thì không đăng ký lại phòng đó; kết thúc phiên dọn sạch và bỏ qua callback muộn.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const created = [];
vi.mock('@stomp/stompjs', () => ({
    Client: class {
        constructor(config) {
            this.config = config;
            this.active = false;
            this.subs = [];
            this.subscribe = vi.fn((destination, handler, headers) => {
                const sub = { destination, handler, headers, unsubscribe: vi.fn() };
                this.subs.push(sub);
                return sub;
            });
            this.publish = vi.fn();
            this.activate = vi.fn(() => { this.active = true; });
            this.deactivate = vi.fn(() => { this.active = false; });
            created.push(this);
        }
    },
}));
vi.mock('sockjs-client', () => ({ default: class { constructor(url) { this.url = url; } } }));

const TOKEN = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIzIn0.chu-ky-gia-lap-cho-kiem-thu';
let svc;
let spies;

const consoleText = () => spies.flatMap((s) => s.mock.calls).map((args) => args.map((a) => {
    try { return typeof a === 'string' ? a : JSON.stringify(a, Object.getOwnPropertyNames(Object(a))); } catch { return String(a); }
}).join(' ')).join('\n');

beforeEach(async () => {
    created.length = 0;
    localStorage.setItem('accessToken', TOKEN);
    spies = ['log', 'warn', 'error', 'info', 'debug'].map((m) => vi.spyOn(console, m).mockImplementation(() => { }));
    vi.resetModules();
    svc = (await import('./websocketService.js')).default;
});
afterEach(() => { localStorage.clear(); vi.restoreAllMocks(); });

const connect = () => {
    svc.connect(() => { }, () => { });
    const client = created[created.length - 1];
    client.config.onConnect({ command: 'CONNECTED', headers: { version: '1.2' } });
    return client;
};
const destinations = (client, from = 0) => client.subscribe.mock.calls.slice(from).map((c) => c[0]);
const msg = (obj) => ({ body: JSON.stringify(obj), headers: { Authorization: `Bearer ${TOKEN}` } });

describe('websocketService (web bệnh nhân)', () => {
    it('vẫn gửi token tới backend khi kết nối, kết nối lại, đăng ký và gửi tin', () => {
        const client = connect();
        expect(client.config.connectHeaders.Authorization).toBe(`Bearer ${TOKEN}`);
        localStorage.setItem('accessToken', TOKEN + '-moi');
        client.config.beforeConnect();
        expect(client.connectHeaders.Authorization).toBe(`Bearer ${TOKEN}-moi`);
        svc.subscribeToChatConversation(1, () => { });
        expect(client.subscribe).toHaveBeenCalledWith('/topic/chat/1', expect.any(Function), { Authorization: `Bearer ${TOKEN}-moi` });
        svc.sendChatMessage({ conversationId: 1, senderId: 3, message: 'xin chào' });
        expect(client.publish).toHaveBeenCalledWith(expect.objectContaining({
            destination: '/app/chat.send', headers: { Authorization: `Bearer ${TOKEN}-moi` },
        }));
    });

    it('không log khung STOMP, token, nội dung tin, URL đính kèm; lỗi STOMP chỉ chuyển mã đã lọc', () => {
        const loi = vi.fn();
        svc.connect(() => { }, loi);
        const client = created[0];
        client.config.debug(`CONNECT\nAuthorization:Bearer ${TOKEN}\naccept-version:1.2\n\n`);
        client.config.onConnect({});
        const nhan = vi.fn();
        svc.subscribeToChatConversation(1, nhan);
        client.subs[0].handler(msg({ id: 9, conversationId: 1, senderId: 2, message: 'NOI-DUNG-BI-MAT', urls: ['http://anh/benh-an.png'] }));
        expect(nhan).toHaveBeenCalledWith(expect.objectContaining({ message: 'NOI-DUNG-BI-MAT' }));
        svc.subscribeToAppointmentPayment(5, () => { });
        client.subs[1].handler(msg({ event: 'SUCCESS', message: 'Bệnh nhân Nguyễn Văn A đã thanh toán' }));
        svc.sendChatMessage({ conversationId: 1, senderId: 3, message: 'NOI-DUNG-GUI', urls: ['http://anh/x.png'] });
        // mất kết nối, nơi gọi chờ kết nối lại, máy chủ trả lỗi STOMP có token giả trong header/body
        client.config.onWebSocketClose({});
        svc.connect(() => { }, loi);
        client.config.onStompError({ command: 'ERROR', headers: { message: `CHAT_403: Bearer ${TOKEN}`, Authorization: `Bearer ${TOKEN}` }, body: TOKEN });
        expect(loi).toHaveBeenCalledWith({ code: 'CHAT_403' });
        const text = consoleText();
        for (const bi of [TOKEN, 'NOI-DUNG-BI-MAT', 'NOI-DUNG-GUI', 'benh-an.png', 'x.png', 'Nguyễn Văn A']) expect(text).not.toContain(bi);
        expect(text).not.toMatch(/Bearer\s|authorization|eyJ[\w-]{8,}\./i);
        expect(text).toContain('STOMP Error: CHAT_403');
    });

    it('đăng ký khi chưa kết nối là đăng ký đang chờ: SUBSCRIBE gửi ở onConnect; hủy trước khi kết nối thì không gửi', () => {
        svc.connect();
        const client = created[0];
        const huy1 = svc.subscribeToChatConversation(1, () => { });
        svc.subscribeToChatConversation(2, () => { });
        expect(client.subscribe).not.toHaveBeenCalled();
        huy1();
        client.config.onConnect({});
        expect(destinations(client)).toEqual(['/topic/chat/2']);
    });

    it('mỗi phòng một subscription STOMP; cùng mục đích chỉ giữ một người nghe; hàm hủy cũ không gỡ đăng ký mới', () => {
        const client = connect();
        const cu = vi.fn(); const moi = vi.fn(); const nen = vi.fn();
        const huyCu = svc.subscribeToChatConversation(1, cu, 'phong');
        svc.subscribeToChatConversation(1, nen, 'nen');
        svc.subscribeToChatConversation(1, moi, 'phong');   // thay người nghe 'phong'
        expect(client.subscribe).toHaveBeenCalledTimes(1);
        huyCu();                                              // no-op: đã bị thay
        client.subs[0].handler(msg({ id: 1, conversationId: 1 }));
        expect(cu).not.toHaveBeenCalled();
        expect(moi).toHaveBeenCalledTimes(1);
        expect(nen).toHaveBeenCalledTimes(1);
        expect(svc.snapshot().channels).toEqual([{ destination: '/topic/chat/1', purposes: ['phong', 'nen'], active: true }]);
    });

    it('rời phòng khi đang kết nối lại: không đăng ký lại phòng đã rời, giữ đăng ký nền, không gọi unsubscribe trên kết nối chết', () => {
        const client = connect();
        const huyPhong1 = svc.subscribeToChatConversation(1, () => { }, 'phong');
        svc.subscribeToChatConversation(1, () => { }, 'nen');
        const huyPhong2 = svc.subscribeToChatConversation(2, () => { }, 'phong');
        expect(destinations(client)).toEqual(['/topic/chat/1', '/topic/chat/2']);
        client.config.onWebSocketClose({});                     // mất kết nối, stompjs đang chờ kết nối lại
        huyPhong1();
        huyPhong2();
        expect(client.subs.every((s) => s.unsubscribe.mock.calls.length === 0)).toBe(true);
        localStorage.setItem('accessToken', TOKEN + '-moi');
        client.config.onConnect({});                            // kết nối lại
        const sau = client.subscribe.mock.calls.slice(2);
        expect(sau.map((c) => c[0])).toEqual(['/topic/chat/1']);   // chỉ đăng ký nền của phòng 1
        expect(sau[0][2]).toEqual({ Authorization: `Bearer ${TOKEN}-moi` });
        expect(svc.snapshot().channels).toEqual([{ destination: '/topic/chat/1', purposes: ['nen'], active: true }]);
    });

    it('rời phòng khi đang kết nối: hủy kênh không còn người nghe gửi UNSUBSCRIBE', () => {
        const client = connect();
        const huy = svc.subscribeToChatConversation(3, () => { });
        huy();
        expect(client.subs[0].unsubscribe).toHaveBeenCalledTimes(1);
        expect(svc.snapshot().channels).toEqual([]);
    });

    it('đang kết nối thì connect() KHÔNG tạo client thứ hai; callback xếp hàng chạy khi onConnect', () => {
        const chay = vi.fn();
        svc.connect();
        svc.connect(chay);
        svc.connect(chay);
        expect(created.length).toBe(1);
        expect(chay).not.toHaveBeenCalled();
        created[0].config.onConnect({});
        expect(chay).toHaveBeenCalledTimes(2);
    });

    it('kết thúc phiên: đóng socket, xóa đăng ký đang hoạt động lẫn đang chờ, bỏ qua callback/khung/hàm hủy của phiên cũ', () => {
        const cuChoKetNoi = vi.fn();
        const client = connect();
        const nhanA = vi.fn();
        const huyA = svc.subscribeToChatConversation(1, nhanA, 'phong');
        svc.subscribeToChatConversation(1, nhanA, 'nen');
        const subA = client.subs[0];
        client.config.onWebSocketClose({});
        svc.subscribeToChatConversation(9, nhanA);           // đăng ký đang chờ của A
        svc.connect(cuChoKetNoi);                             // callback connect đang chờ của A
        svc.endSession();
        expect(client.deactivate).toHaveBeenCalledTimes(1);
        expect(svc.snapshot()).toMatchObject({ channels: [], waiters: 0, hasClient: false, connected: false });

        // phiên B
        localStorage.setItem('accessToken', TOKEN + '-B');
        const nhanB = vi.fn();
        svc.connect();
        const clientB = created[1];
        svc.subscribeToChatConversation(5, nhanB);
        huyA();                                               // hàm hủy của phiên A: no-op
        // callback muộn của client A
        client.config.onConnect({});
        client.config.onStompError({ headers: { message: 'CHAT_401' } });
        client.config.onDisconnect();
        subA.handler(msg({ id: 77, conversationId: 1, message: 'muộn' }));
        expect(nhanA).not.toHaveBeenCalled();
        expect(cuChoKetNoi).not.toHaveBeenCalled();
        expect(client.subscribe).toHaveBeenCalledTimes(1);   // không đăng ký thêm gì trên client A
        clientB.config.onConnect({});
        expect(clientB.config.connectHeaders.Authorization).toBe(`Bearer ${TOKEN}-B`);
        expect(destinations(clientB)).toEqual(['/topic/chat/5']);
        clientB.subs[0].handler(msg({ id: 78, conversationId: 5 }));
        expect(nhanB).toHaveBeenCalledTimes(1);
        expect(svc.snapshot().channels).toEqual([{ destination: '/topic/chat/5', purposes: ['phong'], active: true }]);
    });
});
