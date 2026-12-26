/* eslint-disable @typescript-eslint/no-explicit-any -- test giả lập Client/SockJS của stompjs */
// CHATBOT-HISTORY-FIX6: màn phiếu khám chỉ hủy đăng ký hóa đơn do chính nó tạo; không đóng socket chung, không đụng đăng ký chat nền.
// Dùng wsClient THẬT (chỉ giả @stomp/stompjs và sockjs).
import { act, renderHook } from '@testing-library/react'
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
    constructor(config: any) { this.config = config; created.push(this) }
  },
}))
vi.mock('sockjs-client', () => ({ default: class { constructor(public url: string) { } } }))

let ws: any
let useHook: any
beforeEach(async () => {
  created.length = 0
  vi.spyOn(console, 'log').mockImplementation(() => { })
  vi.spyOn(console, 'error').mockImplementation(() => { })
  vi.resetModules()
  ws = (await import('@/lib/websocket-client')).wsClient
  useHook = (await import('./use-invoice-payment-subscription')).useInvoicePaymentSubscription
})
afterEach(() => ws.endSession())

const ketNoi = async () => { const p = ws.connect(); created[created.length - 1].config.onConnect({}); await p; return created[created.length - 1] }
const msg = (o: object) => ({ body: JSON.stringify(o) })
const topics = (c: any) => c.subs.filter((s: any) => s.unsubscribe.mock.calls.length === 0).map((s: any) => s.destination)

describe('useInvoicePaymentSubscription', () => {
  it('rời màn: chỉ hủy đăng ký hóa đơn của màn; socket và đăng ký chat nền/thông báo vẫn còn, tin chat nền vẫn tới', async () => {
    const c = await ketNoi()
    const nen = vi.fn()
    ws.subscribeToChatConversation(1, nen, 'nen')
    ws.subscribeToNotifications(2, vi.fn())
    const { result, unmount } = renderHook(() => useHook())
    act(() => { result.current.subscribeInvoice(77, vi.fn()) })
    expect(topics(c)).toEqual(['/topic/chat/1', '/topic/notifications/book.2', '/topic/invoice.77'])
    unmount()
    expect(c.deactivate).not.toHaveBeenCalled()
    expect(ws.isConnected()).toBe(true)
    expect(c.subs.find((s: any) => s.destination === '/topic/invoice.77').unsubscribe).toHaveBeenCalledTimes(1)
    expect(topics(c)).toEqual(['/topic/chat/1', '/topic/notifications/book.2'])
    c.subs[0].handler(msg({ id: 5, conversationId: 1 }))
    expect(nen).toHaveBeenCalledTimes(1)
  })

  it('đóng QR (cancelInvoice) khi socket đang kết nối lại: hóa đơn không bị đăng ký lại, chat nền được đăng ký lại đúng một lần', async () => {
    const c = await ketNoi()
    const nen = vi.fn()
    ws.subscribeToChatConversation(1, nen, 'nen')
    const { result } = renderHook(() => useHook())
    act(() => { result.current.subscribeInvoice(77, vi.fn()) })
    c.config.onWebSocketClose({})                    // mất kết nối, đang chờ kết nối lại
    act(() => result.current.cancelInvoice())        // đóng QR
    expect(c.subs.every((s: any) => s.unsubscribe.mock.calls.length === 0)).toBe(true)   // không UNSUBSCRIBE trên kết nối chết
    c.config.onConnect({})                           // kết nối lại
    expect(c.subscribe.mock.calls.slice(2).map((x: any[]) => x[0])).toEqual(['/topic/chat/1'])
    c.subs[c.subs.length - 1].handler(msg({ id: 6, conversationId: 1 }))
    expect(nen).toHaveBeenCalledTimes(1)
    act(() => result.current.cancelInvoice())        // gọi lại: an toàn
  })

  it('rời màn khi socket đang kết nối lại: đăng ký hóa đơn đang chờ bị hủy, chat nền không mất', async () => {
    const c = await ketNoi()
    ws.subscribeToChatConversation(1, vi.fn(), 'nen')
    c.config.onWebSocketClose({})
    const { result, unmount } = renderHook(() => useHook())
    act(() => { result.current.subscribeInvoice(78, vi.fn()) })   // đăng ký khi đang kết nối lại → chờ
    expect(ws.snapshot().channels.map((x: any) => x.topic)).toContain('/topic/invoice.78')
    unmount()
    expect(ws.snapshot().channels.map((x: any) => x.topic)).toEqual(['/topic/chat/1'])
    c.config.onConnect({})
    expect(c.subscribe.mock.calls.slice(1).map((x: any[]) => x[0])).toEqual(['/topic/chat/1'])
  })

  it('yêu cầu tạo QR trả về muộn sau khi đã rời màn: không để lại đăng ký mồ côi', async () => {
    const c = await ketNoi()
    const { result, unmount } = renderHook(() => useHook())
    unmount()
    act(() => { result.current.subscribeInvoice(79, vi.fn()) })
    expect(c.subscribe).not.toHaveBeenCalled()
    expect(ws.snapshot().channels).toEqual([])
  })

  it('hai màn độc lập: màn này rời/đóng QR không gỡ đăng ký hóa đơn của màn kia; đăng ký mới của cùng màn thay đăng ký cũ', async () => {
    const c = await ketNoi()
    const a = renderHook(() => useHook())
    const b = renderHook(() => useHook())
    const cbB = vi.fn()
    act(() => { a.result.current.subscribeInvoice(1, vi.fn()); b.result.current.subscribeInvoice(2, cbB) })
    a.unmount()
    expect(topics(c)).toEqual(['/topic/invoice.2'])
    c.subs.find((s: any) => s.destination === '/topic/invoice.2').handler(msg({ event: 'PAYMENT_SUCCESS', invoiceId: 2, message: 'x' }))
    expect(cbB).toHaveBeenCalledTimes(1)
    act(() => { b.result.current.subscribeInvoice(3, vi.fn()) })       // QR mới trên cùng màn → bỏ hóa đơn 2
    expect(topics(c)).toEqual(['/topic/invoice.3'])
  })
})
