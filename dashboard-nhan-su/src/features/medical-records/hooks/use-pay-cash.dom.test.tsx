/**
 * MW-CASH-PAYMENT-F2: usePayCash chạy thật với QueryClient thật; mock ở ranh giới API (payCash) và toast. Kiểm: khi server từ
 * chối (409), phiếu và danh sách được tải lại (invalidate) để không thu tiếp trên dữ liệu cũ; thành công vẫn tải lại như cũ.
 */
import type { ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { describe, expect, it, vi, beforeEach } from 'vitest'

const h = vi.hoisted(() => ({ payCash: vi.fn() }))
vi.mock('../api/medical-records', () => ({ payCash: h.payCash, fetchMedicalRecordDetail: vi.fn() }))
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }))

import { usePayCash } from './use-medical-record-detail'

const payload = { medicalRecordId: 901, healthPlanIds: [10], totalAmount: 50000 }

function setup() {
  const client = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
  const invalidate = vi.spyOn(client, 'invalidateQueries')
  const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
  const { result } = renderHook(() => usePayCash(), { wrapper })
  return { result, invalidate }
}

const keys = (spy: { mock: { calls: unknown[][] } }) => spy.mock.calls.map((c) => JSON.stringify((c[0] as { queryKey: unknown }).queryKey))

beforeEach(() => {
  h.payCash.mockReset()
})

describe('usePayCash (F2)', () => {
  it('server từ chối → tải lại phiếu và danh sách, không tự gửi lại', async () => {
    h.payCash.mockRejectedValue(new Error('Dòng phí đã được thu; vui lòng tải lại phiếu'))
    const { result, invalidate } = setup()
    act(() => result.current.mutate(payload))
    await waitFor(() => expect(result.current.isError).toBe(true))
    expect(keys(invalidate)).toEqual(expect.arrayContaining(['["medical-record","901"]', '["medical-records"]']))
    expect(h.payCash).toHaveBeenCalledTimes(1)
  })

  it('thành công vẫn tải lại như trước', async () => {
    h.payCash.mockResolvedValue({ message: 'Payment successful' })
    const { result, invalidate } = setup()
    act(() => result.current.mutate(payload))
    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(keys(invalidate)).toEqual(expect.arrayContaining(['["medical-record","901"]', '["medical-records"]']))
  })
})
