/**
 * D8-R2-FE-fix1: trạng thái POST tiếp nhận theo appointment ID, độc lập với phiên hiển thị dialog.
 *
 * - `pending`: POST đã gửi, chưa có phản hồi.
 * - `uncertain`: POST kết thúc mà không biết đã ghi hay chưa (mất mạng, timeout, 5xx, khóa/xung đột).
 * Khi một lịch có mục trong registry, không được POST lại hay yêu cầu thu lại; chỉ GET kiểm tra.
 * Mục chỉ bị xóa khi biết chắc kết quả: POST trả thành công, server từ chối chắc chắn (không ghi gì), hoặc GET thấy
 * lịch đã RECEIVED.
 *
 * GIỚI HẠN: chỉ là bộ nhớ của trang (biến module JS). Tải lại toàn trang hoặc mở tab khác sẽ mất trạng thái này;
 * đây KHÔNG phải cơ chế lưu bền vững. Không lưu bệnh nhân/bác sĩ/giá; chỉ lưu ID lịch và trạng thái request.
 */

export type ReceptionPostTrack = 'pending' | 'uncertain'

export interface ReceptionRegistry {
  get: (appointmentId: number) => ReceptionPostTrack | undefined
  set: (appointmentId: number, track: ReceptionPostTrack) => void
  clear: (appointmentId: number) => void
  /** Báo khi mục của một lịch thay đổi; trả hàm hủy đăng ký. */
  subscribe: (listener: (appointmentId: number) => void) => () => void
}

export function createReceptionRegistry(): ReceptionRegistry {
  const tracks = new Map<number, ReceptionPostTrack>()
  const listeners = new Set<(appointmentId: number) => void>()
  const notify = (appointmentId: number) => {
    for (const listener of [...listeners]) listener(appointmentId)
  }
  return {
    get: (appointmentId) => tracks.get(appointmentId),
    set(appointmentId, track) {
      if (tracks.get(appointmentId) === track) return
      tracks.set(appointmentId, track)
      notify(appointmentId)
    },
    clear(appointmentId) {
      if (!tracks.delete(appointmentId)) return
      notify(appointmentId)
    },
    subscribe(listener) {
      listeners.add(listener)
      return () => {
        listeners.delete(listener)
      }
    },
  }
}

/**
 * Registry riêng cho từng tài khoản đăng nhập trong cùng trang, để trạng thái của người dùng này không lan sang người
 * dùng khác. Khóa là ID tài khoản (null = chưa đăng nhập).
 */
const registriesByUser = new Map<string, ReceptionRegistry>()

export function receptionRegistryFor(userId: number | string | null | undefined): ReceptionRegistry {
  const key = userId == null ? '' : String(userId)
  let registry = registriesByUser.get(key)
  if (!registry) {
    registry = createReceptionRegistry()
    registriesByUser.set(key, registry)
  }
  return registry
}
