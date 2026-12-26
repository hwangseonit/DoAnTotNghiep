// Quản trị bật/tắt nhận đặt lịch trực tuyến từng dịch vụ khám và xét nghiệm lẻ (14/11/2026).
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'

const api = vi.hoisted(() => ({ fetchSpecialtyServices: vi.fn(), setSpecialtySales: vi.fn() }))
vi.mock('./api', () => api)
const toast = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn() }))
vi.mock('sonner', () => ({ toast }))

import { SpecialtyServicesManagement } from './index'

const ROWS = [
  { id: 8, code: 'KHAM_DINH_DUONG', name: 'Khám tư vấn dinh dưỡng', price: 200000, description: null, roomNumber: 'A01', roomName: 'A', departmentName: 'Khám bệnh', salesOpen: false, version: 0 },
]
const renderIt = () =>
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <SpecialtyServicesManagement />
    </QueryClientProvider>
  )

afterEach(() => vi.clearAllMocks())

describe('SpecialtyServicesManagement', () => {
  it('hiện cả dịch vụ khám và xét nghiệm, có cột Loại', async () => {
    api.fetchSpecialtyServices.mockResolvedValue([
      ...ROWS,
      { id: 5, code: 'XN_MAU_TQ', name: 'Xét nghiệm máu tổng quát (CBC)', type: 'XET_NGHIEM', price: 150000, description: null, roomNumber: '204A', roomName: 'B', departmentName: 'Xét nghiệm', salesOpen: true, version: 2 },
    ])
    renderIt()
    expect(await screen.findByText('Xét nghiệm máu tổng quát (CBC)')).toBeTruthy()
    expect(screen.getByRole('columnheader', { name: 'Loại' })).toBeTruthy()
    expect(screen.getByText('Khám')).toBeTruthy()
    expect(screen.getByText('Xét nghiệm')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Tắt nhận đặt lịch' })).toBeTruthy()
  })

  it('hiện dịch vụ đang đóng và mở nhận đặt lịch bằng đúng phiên bản', async () => {
    api.fetchSpecialtyServices.mockResolvedValue(ROWS)
    api.setSpecialtySales.mockResolvedValue({ ...ROWS[0], salesOpen: true, version: 1 })
    renderIt()
    expect(await screen.findByText('Khám tư vấn dinh dưỡng')).toBeTruthy()
    expect(screen.getByText('Tạm ngừng')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Mở nhận đặt lịch' }))
    await waitFor(() => expect(api.setSpecialtySales).toHaveBeenCalledWith(8, true, 0))
    await waitFor(() => expect(toast.success).toHaveBeenCalledWith(expect.stringContaining('Đã mở nhận đặt lịch')))
  })

  it('phiên bản cũ: báo lỗi dễ hiểu và tải lại danh sách', async () => {
    api.fetchSpecialtyServices.mockResolvedValue(ROWS)
    api.setSpecialtySales.mockRejectedValue({ response: { data: { data: 'ADM_409_STALE' } } })
    renderIt()
    fireEvent.click(await screen.findByRole('button', { name: 'Mở nhận đặt lịch' }))
    await waitFor(() => expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Dữ liệu đã thay đổi')))
    await waitFor(() => expect(api.fetchSpecialtyServices.mock.calls.length).toBeGreaterThan(1))
  })

  it('không có dịch vụ đủ điều kiện: nói rõ điều kiện', async () => {
    api.fetchSpecialtyServices.mockResolvedValue([])
    renderIt()
    expect(await screen.findByText(/Chưa có dịch vụ nào đủ điều kiện/)).toBeTruthy()
  })
})
