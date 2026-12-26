// P3 (review 13/11/2026): POST tiếp nhận bị từ chối xác định bởi hai mã của nhánh gói khám → KHÔNG bật toast chung (hộp thoại tự hiện lý do);
// mọi trường hợp khác (mã khác, route khác, GET) vẫn có toast như cũ.
import { AxiosError } from 'axios'
import { toast } from 'sonner'
import { afterAll, afterEach, describe, expect, it, vi } from 'vitest'
import apiClient, { isReceptionPost } from './api-client'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

const originalAdapter = apiClient.defaults.adapter
afterAll(() => {
  apiClient.defaults.adapter = originalAdapter
})
afterEach(() => vi.clearAllMocks())

function failWith(status: number, code: string, message = 'Lỗi giả lập') {
  apiClient.defaults.adapter = async (config) => {
    throw new AxiosError(`Request failed with status code ${status}`, undefined, config, undefined, {
      config, status, statusText: 'X', headers: {}, data: { data: code, message },
    })
  }
}

describe('toast chung của interceptor với POST tiếp nhận', () => {
  it('nhận đúng đường dẫn tiếp nhận', () => {
    expect(isReceptionPost('post', '/appointments/12/reception')).toBe(true)
    expect(isReceptionPost('get', '/appointments/12/reception')).toBe(false)
    expect(isReceptionPost('post', '/appointments/12/cancel')).toBe(false)
    expect(isReceptionPost('post', '/appointments/x/reception')).toBe(false)
  })

  for (const code of ['RCP_409_RESOURCE_UNAVAILABLE', 'RCP_409_PACKAGE_VERSION_MISSING']) {
    it(`${code}: không toast chung, lỗi vẫn được trả cho hộp thoại`, async () => {
      failWith(409, code)
      await expect(apiClient.post('/appointments/7/reception', { paymentCollected: true })).rejects.toMatchObject({ response: { status: 409 } })
      expect(toast.error).not.toHaveBeenCalled()
    })
  }

  it('mã 409 khác của POST tiếp nhận vẫn có toast', async () => {
    failWith(409, 'RCP_409_DATE', 'Chỉ tiếp nhận đúng ngày hẹn')
    await expect(apiClient.post('/appointments/7/reception', {})).rejects.toBeTruthy()
    expect(toast.error).toHaveBeenCalledWith('Chỉ tiếp nhận đúng ngày hẹn')
  })

  it('hai mã trên ở route khác (hoặc GET) vẫn có toast', async () => {
    failWith(409, 'RCP_409_RESOURCE_UNAVAILABLE', 'Nguồn lực không đáp ứng')
    await expect(apiClient.get('/appointments/7/reception')).rejects.toBeTruthy()
    await expect(apiClient.post('/appointments/7/cancel', {})).rejects.toBeTruthy()
    expect(toast.error).toHaveBeenCalledTimes(2)
  })
})
