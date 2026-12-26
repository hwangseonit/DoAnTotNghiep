/**
 * MEDICAL-WORKFLOW-1-fix1: trang chi tiết phiếu của lễ tân (MedicalRecordDetailPage thật) với tổng/đã thu NULL. Mock tại
 * ranh giới: hook tải phiếu, thu tiền, router, QR/WebSocket/thanh toán, API in và danh sách bác sĩ. Kiểm: không lỗi render,
 * hiển thị "Chưa xác định", không tạo số dư giả, khóa thao tác thu khi thiếu số liệu; giữ hiển thị/thu khi đủ số liệu.
 */
import type { ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole, type User } from '@/types/auth'
import { MedicalRecordDetailPage } from './medical-record-detail-page'

const h = vi.hoisted(() => ({ record: null as unknown }))

vi.mock('../hooks/use-medical-record-detail', () => ({
  useMedicalRecordDetail: () => ({ data: h.record, isLoading: false, error: null }),
  usePayCash: () => ({ mutate: vi.fn(), isPending: false }),
}))
vi.mock('../api/medical-records', () => ({ exportInvoiceHtml: vi.fn(), exportMedicalRecordHtml: vi.fn() }))
vi.mock('@/features/admin-doctors/api/doctors', () => ({ fetchAllDoctors: vi.fn() }))
vi.mock('@tanstack/react-router', () => ({ useNavigate: () => vi.fn() }))
vi.mock('@/components/qr-payment-modal', () => ({ QRPaymentModal: () => null }))
vi.mock('@/lib/websocket-client', () => ({ wsClient: { isConnected: () => false, disconnect: vi.fn() } }))
vi.mock('@/features/payments/api/payments', () => ({ createPaymentLink: vi.fn() }))
vi.mock('@/lib/qr-code-generator', () => ({ generatePaymentQRCode: vi.fn() }))

function show(total: number | null, paid: number | null) {
  h.record = {
    id: '901',
    code: 'PKL11',
    status: 'CHO_KHAM',
    patientName: 'Bệnh nhân Giả',
    patientPhone: null,
    patientGender: 'NAM',
    patientAddress: null,
    doctorName: 'Bác sĩ Giả',
    symptoms: null,
    date: '2026-10-27T08:00:00',
    total,
    paid,
    invoiceDetailsResponse: [],
    appointmentLinked: true,
  }
  act(() => {
    useAuthStore.setState({ user: { id: 2, email: 'u2@local.test', role: UserRole.LE_TAN } as User, isAuthenticated: true })
  })
  const wrap = (node: ReactNode) => <QueryClientProvider client={new QueryClient()}>{node}</QueryClientProvider>
  render(wrap(<MedicalRecordDetailPage id='901' />))
  const text = (id: string) => screen.queryByTestId(id)?.textContent ?? null
  return {
    total: text('finance-total'),
    paid: text('finance-paid'),
    remaining: text('finance-remaining'),
    reconcile: screen.queryByRole('status'),
    collect: screen.queryByRole('button', { name: /Xác nhận thanh toán/ }),
  }
}

describe('MedicalRecordDetailPage: số tiền NULL (fix1)', () => {
  it.each([
    ['tổng NULL', null, 50000, 'Chưa xác định', '50.000 đ'],
    ['đã thu NULL', 200000, null, '200.000 đ', 'Chưa xác định'],
    ['cả hai NULL', null, null, 'Chưa xác định', 'Chưa xác định'],
  ] as const)('%s: hiển thị chưa xác định, không số dư, không cho thu', (_name, total, paid, totalText, paidText) => {
    const r = show(total, paid)
    expect(r.total).toBe(totalText)
    expect(r.paid).toBe(paidText)
    expect(r.remaining).toBeNull()
    expect(r.reconcile?.textContent).toContain('cần đối soát')
    expect(r.collect).toBeNull()
  })

  it('phí 0 hợp lệ: 0 đ, không còn nợ, không mở thu tiền', () => {
    const r = show(0, 0)
    expect(r.total).toBe('0 đ')
    expect(r.paid).toBe('0 đ')
    expect(r.remaining).toBeNull()
    expect(r.reconcile).toBeNull()
    expect(r.collect).toBeNull()
  })

  it('thanh toán một phần hợp lệ: còn lại đúng số và vẫn thu được', () => {
    const r = show(200000, 50000)
    expect(r.remaining).toBe('150.000 đ')
    expect(r.reconcile).toBeNull()
    expect(r.collect).not.toBeNull()
  })
})
