// CHATBOT-HISTORY-FIX5: websocket-client (dashboard) — vòng đời, đăng ký theo mục đích, kết thúc phiên, không log nội dung/token.
/* eslint-disable @typescript-eslint/no-explicit-any -- test giả lập Client/SockJS của stompjs */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const created: any[] = []
vi.mock('@stomp/stompjs', () => ({
  Client: class {
    config: any
    active = false
    subs: any[] = []
    connectHeaders: any = {}
    subscribe = vi.fn((destination: string, handler: any) => {
      const sub = { destination, handler, unsubscribe: vi.fn() }
      this.subs.push(sub)
      return sub
    })
    publish = vi.fn()
    activate = vi.fn(() => { this.active = true })
    deactivate = vi.fn(() => { this.active = false })
    constructor(config: any) {
      this.config = config
      created.push(this)
    }
  },
}))
vi.mock('sockjs-client', () => ({ default: class { constructor(public url: string) { } } }))

const TOKEN = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIyIn0.chu-ky-gia-lap-dashboard'
let ws: any
let spies: any[]
const consoleText = () => spies.flatMap((s) => s.mock.calls).map((a: any[]) => a.map((x) => (typeof x === 'string' ? x : JSON.stringify(x))).join(' ')).join('\n')
const msg = (o: object) => ({ body: JSON.stringify(o), headers: { Authorization: `Bearer ${TOKEN}` } })
const ketNoi = async () => {
  const p = ws.connect()
  const c = created[created.length - 1]
  c.config.beforeConnect()
  c.config.onConnect({})
  await p
  return c
}

beforeEach(async () => {
  created.length = 0
  localStorage.setItem('auth_token', TOKEN)
  spies = (['log', 'warn', 'error', 'info', 'debug'] as const).map((m) => vi.spyOn(console, m).mockImplementation(() => { }))
  vi.resetModules()
  ws = (await import('./websocket-client')).wsClient
})
afterEach(() => localStorage.clear())

describe('websocket-client (dashboard)', () => {
  it('CONNECT mang token hiện tại; mỗi phòng một subscription; cùng mục đích một người nghe; hàm hủy cũ không gỡ đăng ký mới', async () => {
    const c = await ketNoi()
    const { getAuthToken } = await import('@/lib/auth-storage')
    expect(c.connectHeaders).toEqual({ Authorization: `Bearer ${getAuthToken()}` })
    const cu = vi.fn(); const moi = vi.fn(); const nen = vi.fn()
    const huyCu = ws.subscribeToChatConversation(1, cu, 'phong')
    ws.subscribeToChatConversation(1, nen, 'nen')
    ws.subscribeToChatConversation(1, moi, 'phong')
    expect(c.subscribe).toHaveBeenCalledTimes(1)
    huyCu()
    c.subs[0].handler(msg({ id: 5, conversationId: 1 }))
    expect(cu).not.toHaveBeenCalled()
    expect(moi).toHaveBeenCalledTimes(1)
    expect(nen).toHaveBeenCalledTimes(1)
  })

  it('đăng ký khi đang kết nối là đăng ký đang chờ; connect() đang chạy không tạo client thứ hai', async () => {
    const p1 = ws.connect()
    const huy = ws.subscribeToChatConversation(1, vi.fn())
    ws.subscribeToChatConversation(2, vi.fn())
    const p2 = ws.connect()
    expect(created.length).toBe(1)
    huy()
    created[0].config.onConnect({})
    await Promise.all([p1, p2])
    expect(created[0].subscribe.mock.calls.map((x: any[]) => x[0])).toEqual(['/topic/chat/2'])
  })

  it('rời phòng khi đang kết nối lại: phòng đã rời không được đăng ký lại; đăng ký nền giữ nguyên; không UNSUBSCRIBE trên kết nối chết', async () => {
    const c = await ketNoi()
    const huyPhong = ws.subscribeToChatConversation(1, vi.fn(), 'phong')
    ws.subscribeToChatConversation(1, vi.fn(), 'nen')
    const huyPhong2 = ws.subscribeToChatConversation(2, vi.fn(), 'phong')
    c.config.onWebSocketClose({})
    huyPhong()
    huyPhong2()
    expect(c.subs.every((s: any) => s.unsubscribe.mock.calls.length === 0)).toBe(true)
    c.config.onConnect({})
    expect(c.subscribe.mock.calls.slice(2).map((x: any[]) => x[0])).toEqual(['/topic/chat/1'])
    expect(ws.snapshot().channels).toEqual([{ topic: '/topic/chat/1', purposes: ['nen'], active: true }])
  })

  it('kết thúc phiên: đóng socket, dọn đăng ký đang hoạt động lẫn đang chờ, từ chối connect đang chờ, bỏ qua callback/khung muộn', async () => {
    const c = await ketNoi()
    const nhanA = vi.fn()
    const huyA = ws.subscribeToChatConversation(1, nhanA, 'nen')
    const subA = c.subs[0]
    c.config.onWebSocketClose({})
    ws.subscribeToNotifications(2, nhanA)                  // đăng ký đang chờ của A
    const choA = ws.connect()                               // connect đang chờ của A
    ws.endSession()
    await expect(choA).rejects.toThrow('SESSION_ENDED')
    expect(c.deactivate).toHaveBeenCalled()
    expect(ws.snapshot()).toMatchObject({ channels: [], waiters: 0, hasClient: false, connected: false })

    const pB = ws.connect()
    const cB = created[1]
    const nhanB = vi.fn()
    ws.subscribeToChatConversation(7, nhanB, 'nen')
    huyA()                                                  // no-op
    c.config.onConnect({})                                  // callback muộn của client A
    c.config.onStompError({ headers: { message: 'CHAT_401' } })
    subA.handler(msg({ id: 99, conversationId: 1 }))
    expect(nhanA).not.toHaveBeenCalled()
    expect(c.subscribe).toHaveBeenCalledTimes(1)
    cB.config.onConnect({})
    await pB
    expect(cB.subscribe.mock.calls.map((x: any[]) => x[0])).toEqual(['/topic/chat/7'])
    cB.subs[0].handler(msg({ id: 100, conversationId: 7 }))
    expect(nhanB).toHaveBeenCalledTimes(1)
  })

  it('lỗi STOMP chỉ chuyển mã đã lọc cho nơi gọi và log; không log nội dung tin, thông báo, URL hay token', async () => {
    const c = await ketNoi()
    ws.subscribeToChatConversation(1, vi.fn())
    c.subs[0].handler(msg({ id: 1, conversationId: 1, message: 'NOI-DUNG-BI-MAT', urls: ['http://anh/benh-an.png'] }))
    ws.subscribeToNotifications(2, vi.fn())
    c.subs[1].handler(msg({ id: 3, title: 'Bệnh nhân Nguyễn Văn A đặt lịch' }))
    ws.sendChatMessage({ conversationId: 1, senderId: 2, message: 'NOI-DUNG-GUI', sentTime: 't', urls: ['http://anh/x.png'] }, TOKEN)
    c.config.onWebSocketClose({})
    const cho = ws.connect()
    c.config.onStompError({ command: 'ERROR', headers: { message: `CHAT_403: Bearer ${TOKEN}` }, body: `Authorization: Bearer ${TOKEN}` })
    await expect(cho).rejects.toThrow(/^CHAT_403$/)
    const text = consoleText()
    for (const bi of [TOKEN, 'NOI-DUNG-BI-MAT', 'NOI-DUNG-GUI', 'benh-an.png', 'x.png', 'Nguyễn Văn A']) expect(text).not.toContain(bi)
    expect(text).not.toMatch(/Bearer\s|authorization/i)
    expect(text).toContain('STOMP error: CHAT_403')
  })
})
