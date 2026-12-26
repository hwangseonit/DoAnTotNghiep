import { useCallback, useEffect, useRef } from 'react'
import { wsClient, type PaymentEventCallback } from '@/lib/websocket-client'

/**
 * CHATBOT-HISTORY-FIX6: đăng ký sự kiện thanh toán hóa đơn của MỘT màn phiếu khám.
 *
 * Trước đây màn tạo/chi tiết phiếu khám gọi `wsClient.disconnect()` khi rời màn hoặc đóng QR → đóng socket CHUNG và xóa mọi đăng ký,
 * kể cả đăng ký chat nền của lễ tân và thông báo (do layout đăng ký). Hook này chỉ giữ và hủy đúng đăng ký hóa đơn do màn đó tạo:
 * - `subscribe(invoiceId, cb)`: đăng ký (đang chờ nếu socket đang kết nối lại), hủy đăng ký hóa đơn trước đó của màn này; sau khi màn đã
 *   rời (unmount) thì không đăng ký nữa (yêu cầu tạo QR trả về muộn không để lại đăng ký mồ côi).
 * - `cancel()`: hủy đăng ký hóa đơn của màn này (đóng QR); an toàn khi gọi nhiều lần.
 * - tự `cancel()` khi rời màn.
 * Hàm hủy trả về từ `subscribe` chỉ gỡ đúng đăng ký đó; không đụng socket hay đăng ký của nơi khác.
 */
export function useInvoicePaymentSubscription() {
  const unsubscribeRef = useRef<(() => void) | null>(null)
  const aliveRef = useRef(true)

  const cancel = useCallback(() => {
    const unsubscribe = unsubscribeRef.current
    unsubscribeRef.current = null
    unsubscribe?.()
  }, [])

  useEffect(() => {
    aliveRef.current = true
    return () => {
      aliveRef.current = false
      cancel()
    }
  }, [cancel])

  const subscribe = useCallback(
    (invoiceId: number, callback: PaymentEventCallback): (() => void) => {
      cancel()
      if (!aliveRef.current) return () => {}
      const unsubscribe = wsClient.subscribeToInvoicePayment(invoiceId, callback)
      unsubscribeRef.current = unsubscribe
      return () => {
        if (unsubscribeRef.current === unsubscribe) unsubscribeRef.current = null
        unsubscribe()
      }
    },
    [cancel]
  )

  return { subscribeInvoice: subscribe, cancelInvoice: cancel }
}
