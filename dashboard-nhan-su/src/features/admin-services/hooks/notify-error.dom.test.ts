// SERVICE-ROOM-RULE 14/11/2026: lỗi HTTP có phản hồi (vd 409 SVC_409_ROOM_TAKEN) đã được interceptor api-client hiện toast kèm thông báo
// của máy chủ; hook không được bật thêm toast "Request failed with status code 409" (toast kép). Lỗi không có phản hồi vẫn toast.
import { AxiosError } from 'axios'
import { toast } from 'sonner'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { notifyError } from './use-services-crud'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))
afterEach(() => vi.clearAllMocks())

describe('notifyError của quản lý dịch vụ', () => {
  it('lỗi HTTP có phản hồi: không toast thêm (interceptor đã hiện thông báo máy chủ)', () => {
    const err = new AxiosError('Request failed with status code 409', undefined, undefined, undefined, {
      status: 409, statusText: 'Conflict', headers: {}, config: { headers: {} } as never,
      data: { data: 'SVC_409_ROOM_TAKEN', message: 'Phòng này đã gắn với một dịch vụ khác.' },
    })
    notifyError(err, 'Không thể tạo dịch vụ')
    expect(toast.error).not.toHaveBeenCalled()
  })

  it('lỗi không có phản hồi (mạng, dữ liệu sai dạng): vẫn toast', () => {
    notifyError(new Error('Không thể tạo dịch vụ'), 'Không thể tạo dịch vụ')
    expect(toast.error).toHaveBeenCalledWith('Không thể tạo dịch vụ')
  })

  it('lỗi axios không có phản hồi (mất mạng): vẫn toast', () => {
    notifyError(new AxiosError('Network Error'), 'Không thể tạo dịch vụ')
    expect(toast.error).toHaveBeenCalledWith('Network Error')
  })
})
