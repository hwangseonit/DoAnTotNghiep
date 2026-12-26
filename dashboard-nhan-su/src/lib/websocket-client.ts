import { Client, type IMessage, type IFrame, type StompSubscription } from '@stomp/stompjs'
import SockJS from 'sockjs-client'
import type { Message } from '@/features/chats/types'
import type { Notification } from '@/features/notifications/types'
import { getAuthToken } from '@/lib/auth-storage'

const WS_BASE_URL = import.meta.env.VITE_WS_BASE_URL || 'http://localhost:8080/ws'

export interface PaymentSuccessEvent {
    event: 'PAYMENT_SUCCESS'
    message: string
    invoiceId: number
}

export type PaymentEventCallback = (event: PaymentSuccessEvent) => void
export type ChatMessageCallback = (message: Message) => void
export type NotificationCallback = (notification: Notification) => void
/** Mục đích đăng ký kênh chat: 'phong' = phòng đang mở trên trang Hộp thư, 'nen' = theo dõi tin mới/chưa đọc. */
export type ChatPurpose = 'phong' | 'nen' | 'nen-danh-sach'

/**
 * CHATBOT-HISTORY-FIX5: mã lỗi ĐÃ LỌC từ khung ERROR của STOMP (vd. CHAT_403) — không chuyển nguyên khung/header/body
 * (có thể chứa token) cho log hay nơi gọi.
 */
export function maLoiStomp(frame: Pick<IFrame, 'headers'> | null | undefined): string {
    const text = typeof frame?.headers?.['message'] === 'string' ? frame.headers['message'] : ''
    const m = text.match(/\b([A-Z][A-Z0-9]*_\d{3})\b/)
    return m ? m[1] : 'STOMP_ERROR'
}

interface Listener { id: number; handler: (message: IMessage) => void }
interface Channel { listeners: Map<string, Listener>; sub: StompSubscription | null }
interface Waiter { session: number; resolve: () => void; reject: (e: Error) => void }

/**
 * Một kết nối STOMP dùng chung cho dashboard.
 *
 * CHATBOT-HISTORY-FIX5 — vòng đời và cách ly phiên:
 * - Mỗi topic có ĐÚNG MỘT subscription STOMP; nơi dùng đăng ký người nghe theo MỤC ĐÍCH; cùng topic + mục đích chỉ giữ một người nghe
 *   (đăng ký mới thay đăng ký cũ; hàm hủy của đăng ký cũ không gỡ đăng ký mới).
 * - Đăng ký khi chưa kết nối / đang kết nối lại là đăng ký đang chờ (SUBSCRIBE gửi ở onConnect); hàm hủy xóa cả đăng ký đang chờ
 *   → phòng đã rời không bị đăng ký lại sau khi kết nối lại. Sau mỗi lần kết nối (lại), mọi topic còn người nghe được đăng ký lại.
 * - endSession(): đăng xuất/đổi tài khoản → đóng socket, xóa mọi đăng ký và lời hứa connect đang chờ (bị từ chối),
 *   callback/khung của client cũ bị bỏ qua, hàm hủy của phiên cũ thành no-op.
 * - Không log khung STOMP, nội dung tin, đối tượng thông báo hay token.
 */
class WebSocketClient {
    private client: Client | null = null
    private connected = false
    private session = 0
    private seq = 0
    private channels: Map<string, Channel> = new Map()
    private connectionListeners = new Set<() => void>()
    private waiters: Waiter[] = []

    /**
     * Kết nối (nếu chưa). Đang kết nối/kết nối lại → chờ chung, không tạo client thứ hai.
     * Lời hứa bị từ chối với Error(mã đã lọc) khi STOMP/WebSocket lỗi hoặc khi phiên kết thúc.
     */
    connect(): Promise<void> {
        if (this.client && this.connected) return Promise.resolve()
        const p = new Promise<void>((resolve, reject) => this.waiters.push({ session: this.session, resolve, reject }))
        if (this.client?.active) return p

        const client = new Client({
            webSocketFactory: () => new SockJS(WS_BASE_URL) as any,
            // KHÔNG log khung STOMP — khung CONNECT/SEND mang header Authorization (JWT).
            debug: () => {},
            reconnectDelay: 5000,
            heartbeatIncoming: 4000,
            heartbeatOutgoing: 4000,
            // token hiện tại ở mỗi lần CONNECT (kể cả kết nối lại)
            beforeConnect: () => {
                if (this.client !== client) return
                const token = getAuthToken()
                client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {}
            },
            onConnect: () => {
                if (this.client !== client) return
                this.connected = true
                const n = this.subscribeAll(client)
                console.log(`✅ [WebSocket] Connected successfully (${n} topic(s) subscribed)`)
                this.settleWaiters(null)
                this.connectionListeners.forEach((listener) => listener())
            },
            onStompError: (frame) => {
                if (this.client !== client) return
                const code = maLoiStomp(frame)
                console.error('❌ [WebSocket] STOMP error:', code)
                this.markDown()
                this.settleWaiters(new Error(code))
            },
            onWebSocketClose: () => {
                if (this.client !== client) return
                console.log('⚠️ [WebSocket] Connection closed')
                this.markDown()
            },
            onWebSocketError: () => {
                if (this.client !== client) return
                console.error('❌ [WebSocket] Error: WS_ERROR')
                this.markDown()
                this.settleWaiters(new Error('WS_ERROR'))
            },
        })
        this.client = client
        try {
            client.activate()
        } catch {
            console.error('❌ [WebSocket] Failed to create client')
            this.client = null
            this.settleWaiters(new Error('WS_ERROR'))
        }
        return p
    }

    private settleWaiters(error: Error | null) {
        const cho = this.waiters.splice(0)
        cho.forEach((w) => {
            if (w.session !== this.session) return
            if (error) w.reject(error)
            else w.resolve()
        })
    }

    matchesOrigin(origin: string): boolean {
        return URL.canParse(WS_BASE_URL, window.location.origin) &&
            new URL(WS_BASE_URL, window.location.origin).origin === origin
    }

    onConnected(listener: () => void): () => void {
        this.connectionListeners.add(listener)
        return () => { this.connectionListeners.delete(listener) }
    }

    private markDown() {
        this.connected = false
        this.channels.forEach((ch) => { ch.sub = null })
    }

    private subscribeAll(client: Client): number {
        let n = 0
        this.channels.forEach((ch, topic) => {
            ch.sub = null
            if (this.openChannel(client, topic, ch)) n += 1
        })
        return n
    }

    private openChannel(client: Client, topic: string, ch: Channel): boolean {
        try {
            ch.sub = client.subscribe(topic, (message: IMessage) => {
                // khung đến muộn của client cũ hoặc của topic đã hủy/thay → bỏ
                if (this.client !== client || this.channels.get(topic) !== ch) return
                ch.listeners.forEach((l) => {
                    try { l.handler(message) } catch (error) {
                        console.error('❌ [WebSocket] Listener error:', (error as Error)?.message || 'error')
                    }
                })
            })
            return true
        } catch (error) {
            console.error('❌ [WebSocket] Subscribe failed:', topic, (error as Error)?.message || 'error')
            ch.sub = null
            return false
        }
    }

    /** Đăng ký người nghe topic theo mục đích; trả về hàm hủy đúng đăng ký này trong phiên hiện tại. */
    listen(topic: string, purpose: string, handler: (message: IMessage) => void): () => void {
        const session = this.session
        const id = ++this.seq
        let ch = this.channels.get(topic)
        if (!ch) {
            ch = { listeners: new Map(), sub: null }
            this.channels.set(topic, ch)
        }
        ch.listeners.set(purpose, { id, handler })
        if (!ch.sub && this.client && this.connected) this.openChannel(this.client, topic, ch)
        return () => this.unlisten(topic, purpose, id, session)
    }

    private unlisten(topic: string, purpose: string, id: number, session: number) {
        if (session !== this.session) return
        const ch = this.channels.get(topic)
        if (!ch) return
        const l = ch.listeners.get(purpose)
        if (!l || l.id !== id) return
        ch.listeners.delete(purpose)
        if (ch.listeners.size > 0) return
        this.channels.delete(topic)
        if (ch.sub && this.connected) {
            try { ch.sub.unsubscribe() } catch { /* kết nối vừa mất */ }
        }
        ch.sub = null
    }

    /** Ảnh chụp trạng thái để kiểm (không chứa nội dung tin/token). */
    snapshot() {
        return {
            session: this.session,
            connected: this.connected,
            hasClient: !!this.client,
            channels: [...this.channels.entries()].map(([topic, ch]) => ({ topic, purposes: [...ch.listeners.keys()], active: !!ch.sub })),
            waiters: this.waiters.length,
        }
    }

    /**
     * Subscribe to payment events for a specific invoice
     */
    subscribeToInvoicePayment(invoiceId: number, callback: PaymentEventCallback): () => void {
        const topic = `/topic/invoice.${invoiceId}`
        return this.listen(topic, 'thanh-toan', (message: IMessage) => {
            try {
                const event = JSON.parse(message.body) as PaymentSuccessEvent
                if (event.event === 'PAYMENT_SUCCESS') {
                    callback(event)
                }
            } catch {
                console.error('❌ [WebSocket] Failed to parse payment message')
            }
        })
    }

    /**
     * Tin chat của phòng: /topic/chat/{conversationId}. Mỗi phòng một subscription STOMP, mỗi mục đích một người nghe.
     */
    subscribeToChatConversation(conversationId: number, callback: ChatMessageCallback, purpose: ChatPurpose = 'phong'): () => void {
        return this.listen(`/topic/chat/${conversationId}`, purpose, (message: IMessage) => {
            let chatMessage: Message
            try {
                chatMessage = JSON.parse(message.body) as Message
            } catch {
                console.error('❌ [WebSocket] Failed to parse chat message')
                return
            }
            callback(chatMessage)
        })
    }

    /**
     * Send a chat message via WebSocket. Destination: /app/chat.send
     */
    sendChatMessage(messageDTO: {
        conversationId: number
        senderId: number
        message: string
        sentTime: string
        urls: string[]
    }, token: string): void {
        if (!this.client || !this.connected) {
            console.warn('⚠️ [WebSocket] Not connected. Cannot send message.')
            throw new Error('WebSocket not connected')
        }
        this.client.publish({
            destination: '/app/chat.send',
            body: JSON.stringify(messageDTO),
            headers: { 'Authorization': `Bearer ${token}` },
        })
        console.log('🔵 [WebSocket] Chat message sent to conversation', messageDTO.conversationId)
    }

    /**
     * Thông báo theo người dùng: /topic/notifications/book.{userId}
     */
    subscribeToNotifications(userId: number, callback: NotificationCallback): () => void {
        const topic = `/topic/notifications/book.${userId}`
        return this.listen(topic, 'thong-bao', (message: IMessage) => {
            try {
                callback(JSON.parse(message.body) as Notification)
            } catch {
                console.error('❌ [WebSocket] Failed to parse notification')
            }
        })
    }

    /**
     * Kết thúc phiên: đóng socket, xóa mọi đăng ký (đang hoạt động lẫn đang chờ), từ chối lời hứa connect đang chờ.
     */
    endSession(): void {
        const cho = this.waiters.splice(0)
        this.session += 1
        const cu = this.client
        this.client = null
        this.connected = false
        this.channels.clear()
        this.connectionListeners.clear()
        cho.forEach((w) => w.reject(new Error('SESSION_ENDED')))
        if (cu) {
            try { void cu.deactivate() } catch { /* đã đóng */ }
            console.log('🔵 [WebSocket] Session ended')
        }
    }

    /** Giữ tên cũ cho nơi gọi hiện có (trang thanh toán QR): đóng socket và xóa mọi đăng ký. */
    disconnect(): void {
        this.endSession()
    }

    isConnected(): boolean {
        return this.connected
    }
}

// Singleton instance
export const wsClient = new WebSocketClient()
