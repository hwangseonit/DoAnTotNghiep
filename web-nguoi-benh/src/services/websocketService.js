import { Client } from '@stomp/stompjs';
import SockJS from 'sockjs-client';

const WS_BASE_URL = import.meta.env.VITE_WS_BASE_URL || 'http://localhost:8080';

/**
 * CHATBOT-HISTORY-FIX5: mã lỗi ĐÃ LỌC từ khung ERROR của STOMP — chỉ mã dạng CHAT_403 / AUTH_401,
 * không bao giờ chuyển nguyên khung, header hay body (có thể chứa token) cho log hoặc callback.
 */
export const maLoiStomp = (frame) => {
    const text = frame && frame.headers && typeof frame.headers.message === 'string' ? frame.headers.message : '';
    const m = text.match(/\b([A-Z][A-Z0-9]*_\d{3})\b/);
    return m ? m[1] : 'STOMP_ERROR';
};

/**
 * Một kết nối STOMP dùng chung cho web bệnh nhân.
 *
 * CHATBOT-HISTORY-FIX5 — vòng đời và cách ly phiên:
 * - Mỗi kênh (destination) có ĐÚNG MỘT subscription STOMP; các nơi dùng đăng ký "người nghe" theo MỤC ĐÍCH
 *   (vd. 'nen' = cập nhật danh sách/thông báo tin mới, 'phong' = phòng đang mở). Cùng kênh + cùng mục đích chỉ giữ một người nghe.
 * - Đăng ký khi CHƯA kết nối / ĐANG kết nối lại là đăng ký đang chờ: được ghi nhận và chỉ gửi SUBSCRIBE khi onConnect.
 *   Hủy (hàm trả về) xóa luôn đăng ký đang chờ → kênh của phòng đã rời không bị đăng ký lại sau khi kết nối lại.
 * - Sau mỗi lần (tự) kết nối lại, mọi kênh còn người nghe được đăng ký lại (stompjs không tự khôi phục subscription).
 * - endSession(): kết thúc phiên (đăng xuất/đổi tài khoản) → đóng socket, xóa mọi đăng ký đang hoạt động lẫn đang chờ,
 *   bỏ hàng chờ connect; callback/khung đến muộn của client cũ bị bỏ qua (kiểm this.client !== client); hàm hủy của phiên cũ thành no-op.
 * - Không log khung STOMP, nội dung tin nhắn hay token.
 */
class WebSocketService {
    constructor() {
        this.client = null;
        this.connected = false;
        this.session = 0;            // tăng mỗi lần endSession()
        this.channels = new Map();   // destination -> { listeners: Map<mucDich, {id, handler}>, sub }
        this.waiters = [];           // { session, onConnected, onError } chờ onConnect của client hiện tại
        this.seq = 0;
        this.statusListeners = new Set(); // trạng thái kết nối cho giao diện (không mang dữ liệu phiên)
    }

    /** Theo dõi trạng thái kết nối (true/false). Trả về hàm hủy. */
    onStatus(fn) {
        this.statusListeners.add(fn);
        return () => this.statusListeners.delete(fn);
    }

    setConnected(value) {
        if (this.connected === value) return;
        this.connected = value;
        this.statusListeners.forEach((fn) => { try { fn(value); } catch { /* bỏ qua */ } });
    }

    authHeaders() {
        const token = localStorage.getItem('accessToken');
        return { Authorization: token ? `Bearer ${token}` : '' };
    }

    /**
     * Kết nối (nếu chưa). onConnected được gọi khi đã kết nối; nếu đang kết nối thì xếp hàng (không tạo client thứ hai).
     * onError chỉ nhận { code } đã lọc.
     */
    connect(onConnected, onError) {
        if (this.client && this.connected) {
            if (onConnected) onConnected();
            return;
        }
        if (onConnected || onError) this.waiters.push({ session: this.session, onConnected, onError });
        if (this.client && this.client.active) return;

        const token = localStorage.getItem('accessToken');
        const client = new Client({
            webSocketFactory: () => new SockJS(`${WS_BASE_URL}/ws`),
            connectHeaders: { Authorization: token ? `Bearer ${token}` : '' },
            // KHÔNG log khung STOMP — khung CONNECT/SUBSCRIBE/SEND mang header Authorization (JWT).
            debug: () => {},
            reconnectDelay: 5000,
            heartbeatIncoming: 4000,
            heartbeatOutgoing: 4000,
            // token hiện tại cho mỗi lần (tự) kết nối lại
            beforeConnect: () => {
                if (this.client !== client) return;
                const t = localStorage.getItem('accessToken');
                client.connectHeaders = { Authorization: t ? `Bearer ${t}` : '' };
            },
            onConnect: () => {
                if (this.client !== client) return;
                this.setConnected(true);
                const n = this.subscribeAll(client);
                console.log(`WebSocket Connected (${n} channel(s) subscribed)`);
                const cho = this.waiters.splice(0);
                cho.forEach((w) => { if (w.session === this.session && w.onConnected) w.onConnected(); });
            },
            onStompError: (frame) => {
                if (this.client !== client) return;
                const code = maLoiStomp(frame);
                console.error('STOMP Error:', code);
                this.setConnected(false);
                this.markChannelsDown();
                this.failWaiters({ code });
            },
            onWebSocketError: () => {
                if (this.client !== client) return;
                console.error('WebSocket Error: WS_ERROR');
                this.setConnected(false);
                this.markChannelsDown();
                this.failWaiters({ code: 'WS_ERROR' });
            },
            onWebSocketClose: () => {
                if (this.client !== client) return;
                this.setConnected(false);
                this.markChannelsDown();
            },
            onDisconnect: () => {
                if (this.client !== client) return;
                console.log('WebSocket Disconnected');
                this.setConnected(false);
                this.markChannelsDown();
            },
        });
        this.client = client;
        client.activate();
    }

    failWaiters(err) {
        const cho = this.waiters.splice(0);
        cho.forEach((w) => { if (w.session === this.session && w.onError) w.onError(err); });
    }

    markChannelsDown() {
        this.channels.forEach((ch) => { ch.sub = null; });
    }

    /** Gửi SUBSCRIBE cho mọi kênh còn người nghe (kết nối mới: subscription cũ đã chết). */
    subscribeAll(client) {
        let n = 0;
        this.channels.forEach((ch, destination) => {
            ch.sub = null;
            if (this.openChannel(client, destination, ch)) n += 1;
        });
        return n;
    }

    openChannel(client, destination, ch) {
        try {
            ch.sub = client.subscribe(destination, (message) => {
                // khung đến muộn: client cũ, hoặc kênh đã bị hủy/thay
                if (this.client !== client || this.channels.get(destination) !== ch) return;
                ch.listeners.forEach((l) => {
                    try { l.handler(message); } catch (error) { console.error('[WebSocket] Listener error:', (error && error.message) || 'error'); }
                });
            }, this.authHeaders());
            return true;
        } catch (error) {
            console.error('[WebSocket] Subscribe failed:', destination, (error && error.message) || 'error');
            ch.sub = null;
            return false;
        }
    }

    /**
     * Đăng ký người nghe cho kênh theo mục đích. Trả về hàm hủy (chỉ hủy đúng đăng ký này, chỉ trong phiên hiện tại).
     * Chưa kết nối → đăng ký đang chờ (SUBSCRIBE gửi khi onConnect).
     */
    listen(destination, purpose, handler) {
        const session = this.session;
        const id = ++this.seq;
        let ch = this.channels.get(destination);
        if (!ch) {
            ch = { listeners: new Map(), sub: null };
            this.channels.set(destination, ch);
        }
        ch.listeners.set(purpose, { id, handler });
        if (!ch.sub && this.client && this.connected) this.openChannel(this.client, destination, ch);
        return () => this.unlisten(destination, purpose, id, session);
    }

    unlisten(destination, purpose, id, session) {
        if (session !== this.session) return;           // phiên cũ đã bị dọn
        const ch = this.channels.get(destination);
        if (!ch) return;
        const l = ch.listeners.get(purpose);
        if (!l || (id !== undefined && l.id !== id)) return;   // đã bị đăng ký mới hơn thay thế
        ch.listeners.delete(purpose);
        if (ch.listeners.size > 0) return;               // còn mục đích khác (vd. thông báo tin mới) → giữ subscription
        this.channels.delete(destination);
        if (ch.sub && this.connected) {
            try { ch.sub.unsubscribe(); } catch { /* kết nối vừa mất: subscription đã chết theo */ }
        }
        ch.sub = null;
    }

    /** Ảnh chụp trạng thái để kiểm (không chứa nội dung tin/token). */
    snapshot() {
        return {
            session: this.session,
            connected: this.connected,
            hasClient: !!this.client,
            channels: [...this.channels.entries()].map(([destination, ch]) => ({ destination, purposes: [...ch.listeners.keys()], active: !!ch.sub })),
            waiters: this.waiters.length,
        };
    }

    /**
     * Thông báo thanh toán theo appointmentId: /topic/appointments.{appointmentId}
     */
    subscribeToAppointmentPayment(appointmentId, callback) {
        const destination = `/topic/appointments.${appointmentId}`;
        return this.listen(destination, 'thanh-toan', (message) => {
            try {
                const event = JSON.parse(message.body);
                console.log('[WebSocket] Payment event:', event && event.event);
                if (callback) callback(event);
            } catch {
                console.error('[WebSocket] Error parsing payment notification');
            }
        });
    }

    unsubscribeFromAppointment(appointmentId) {
        this.unlisten(`/topic/appointments.${appointmentId}`, 'thanh-toan', undefined, this.session);
    }

    /**
     * Tin chat của phòng: /topic/chat/{conversationId}. purpose: 'phong' (phòng đang mở) hoặc 'nen' (thông báo tin mới).
     * Gọi lại với cùng phòng + mục đích → thay callback (vẫn một subscription).
     */
    subscribeToChatConversation(conversationId, callback, purpose = 'phong') {
        return this.listen(`/topic/chat/${conversationId}`, purpose, (message) => {
            let chatMessage;
            try {
                chatMessage = JSON.parse(message.body);
            } catch {
                console.error('[WebSocket] Error parsing chat message');
                return;
            }
            if (callback) callback(chatMessage);
        });
    }

    unsubscribeFromChatConversation(conversationId, purpose = 'phong') {
        this.unlisten(`/topic/chat/${conversationId}`, purpose, undefined, this.session);
    }

    /**
     * Gửi tin chat qua /app/chat.send (token trong header như trước).
     */
    sendChatMessage(messageDTO) {
        if (!this.client || !this.connected) {
            console.error('WebSocket not connected. Cannot send message.');
            throw new Error('WebSocket not connected');
        }
        this.client.publish({
            destination: '/app/chat.send',
            body: JSON.stringify(messageDTO),
            headers: this.authHeaders(),
        });
        console.log('[WebSocket] Message sent to conversation', messageDTO && messageDTO.conversationId);
    }

    /**
     * Kết thúc phiên: đóng socket, xóa mọi đăng ký (đang hoạt động lẫn đang chờ) và hàng chờ connect.
     */
    endSession() {
        this.session += 1;
        const cu = this.client;
        this.client = null;
        this.setConnected(false);
        this.channels.clear();
        this.waiters = [];
        if (cu) {
            try { cu.deactivate(); } catch { /* đã đóng */ }
            console.log('WebSocket session ended');
        }
    }

    /** Giữ tên cũ cho nơi gọi hiện có. */
    disconnect() {
        this.endSession();
    }

    isConnected() {
        return this.connected;
    }
}

const websocketService = new WebSocketService();
export default websocketService;
