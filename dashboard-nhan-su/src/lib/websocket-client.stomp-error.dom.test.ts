// CHATBOT-HISTORY-FIX5: đường lỗi STOMP qua CALLBACK THẬT — @stomp/stompjs thật, socket giả trả khung ERROR có token giả
// trong header message và body. Nơi gọi connect() chỉ nhận Error(mã đã lọc); console không có token/khung.
/* eslint-disable @typescript-eslint/no-explicit-any -- test giả lập Client/SockJS của stompjs */
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

const TOKEN = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI5OTkifQ.token-gia-trong-du-lieu-loi'
const sockets: any[] = []

vi.mock('sockjs-client', () => ({
  default: class FakeSockJS {
    readyState = 0
    sent: string[] = []
    onopen: any; onmessage: any; onclose: any; onerror: any
    constructor(public url: string) {
      sockets.push(this)
      setTimeout(() => { this.readyState = 1; this.onopen?.({}) }, 0)
    }
    send(data: string) {
      this.sent.push(String(data))
      if (String(data).startsWith('CONNECT')) {
        const frame = `ERROR\nmessage:CHAT_401: Cần đăng nhập Authorization: Bearer ${TOKEN}\ncontent-type:text/plain\n\nchi tiết Bearer ${TOKEN}\0`
        setTimeout(() => this.onmessage?.({ data: frame }), 0)
      }
    }
    close() {
      if (this.readyState === 3) return
      this.readyState = 3
      setTimeout(() => this.onclose?.({ code: 1000, reason: '', wasClean: true }), 0)
    }
  },
}))

let ws: any
let spies: any[]
beforeEach(async () => {
  sockets.length = 0
  localStorage.setItem('auth_token', TOKEN)
  spies = (['log', 'warn', 'error', 'info', 'debug'] as const).map((m) => vi.spyOn(console, m).mockImplementation(() => { }))
  vi.resetModules()
  ws = (await import('./websocket-client')).wsClient
})
afterEach(() => { ws.endSession(); localStorage.clear() })

it('khung ERROR thật có token giả → connect() bị từ chối với đúng mã CHAT_401; console sạch', async () => {
  const { setAuthToken } = await import('@/lib/auth-storage')
  setAuthToken(TOKEN)
  const err = await ws.connect().then(() => null, (e: Error) => e)
  expect(err).toBeInstanceOf(Error)
  expect(err.message).toBe('CHAT_401')
  expect(sockets[0].sent[0]).toMatch(/^CONNECT\n/)
  expect(sockets[0].sent[0]).toContain(`Authorization:Bearer ${TOKEN}`)   // token vẫn gửi tới backend
  const text = spies.flatMap((s) => s.mock.calls).map((a: any[]) => a.map((x) => (typeof x === 'string' ? x : JSON.stringify(x))).join(' ')).join('\n')
  expect(text).not.toContain(TOKEN)
  expect(text).not.toMatch(/Bearer\s|authorization|ERROR\n|CONNECT\n/i)
  expect(text).toContain('STOMP error: CHAT_401')
})
