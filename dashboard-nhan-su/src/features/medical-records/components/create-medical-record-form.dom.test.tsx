import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { saveAppointmentForMedicalRecord } from '@/lib/appointment-storage'
import { CreateMedicalRecordForm } from './create-medical-record-form'

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  subscribe: vi.fn<(id: number, callback: () => Promise<void>) => () => void>(),
}))

vi.mock('@/lib/api-client', () => ({ get: mocks.get, post: mocks.post }))
vi.mock('@/features/health-plans/api/services', () => ({
  fetchHealthPlans: async () => [{ id: 7, name: 'Fixture', price: 100000, type: 'DICH_VU' }],
}))
vi.mock('@/features/payments/api/payments', () => ({
  createPaymentLink: async () => ({ invoiceId: 22, orderCode: 123, qrCode: 'test' }),
}))
vi.mock('@/lib/websocket-client', () => ({
  wsClient: { connect: async () => {}, isConnected: () => false, subscribeToInvoicePayment: mocks.subscribe },
}))
vi.mock('@/lib/qr-code-generator', () => ({ generatePaymentQRCode: () => 'test' }))
vi.mock('@/components/qr-payment-modal', () => ({ QRPaymentModal: () => null }))

beforeEach(() => {
  localStorage.clear()
  mocks.get.mockReset()
  mocks.post.mockReset()
  mocks.subscribe.mockReset().mockReturnValue(vi.fn())
})

function renderForm({ paid = false, code = 'PK1794043911', detailFails = false } = {}) {
  saveAppointmentForMedicalRecord({
    appointmentId: null,
    patientId: 4,
    patientName: 'Fixture Patient',
    patientPhone: null,
    patientEmail: null,
    patientGender: null,
    patientBirth: null,
    patientAddress: null,
    doctorId: null,
    doctorName: null,
    departmentId: null,
    departmentName: null,
    healthPlanId: 7,
    healthPlanName: 'Fixture',
    symptoms: null,
    appointmentDate: null,
    appointmentTime: null,
    isPaidFromAppointment: paid,
  })
  mocks.post.mockResolvedValue({ data: { data: 13, message: 'successfully' } })
  mocks.get.mockImplementation((url: string) => {
    if (url === '/medical-record/13') {
      if (detailFails) return Promise.reject(new Error('detail unavailable'))
      return Promise.resolve({ data: { data: { id: 13, code } } })
    }
    // Stop at the export boundary. No iframe or browser printing in this test.
    if (url.startsWith('/html/')) return new Promise(() => {})
    throw new Error(`Unexpected GET: ${url}`)
  })
  const client = new QueryClient()
  render(<QueryClientProvider client={client}><CreateMedicalRecordForm /></QueryClientProvider>)
}

it.each(['cash', 'paid', 'qr'] as const)('shows the backend code and prints by ID after %s creation', async (branch) => {
  renderForm({ paid: branch === 'paid' })
  await screen.findAllByText('Fixture')
  if (branch === 'qr') {
    fireEvent.click(await screen.findByRole('radio', { name: /Chuy.n kho.n QR/ }))
  }
  fireEvent.click(await screen.findByRole('button', {
    name: branch === 'paid' ? 'Tạo phiếu khám' : 'Xác nhận thanh toán',
  }))

  if (branch === 'qr') {
    await waitFor(() => expect(mocks.subscribe).toHaveBeenCalledOnce())
    const [invoiceId, confirmPayment] = mocks.subscribe.mock.calls[0]
    expect(invoiceId).toBe(22)
    await act(async () => confirmPayment())
  }

  expect(await screen.findByText('Mã phiếu khám: PK1794043911', {}, { timeout: 3500 })).toBeTruthy()
  expect(screen.queryByText(/PKT13/)).toBeNull()
  expect(mocks.post).toHaveBeenCalledWith('/medical-record', expect.objectContaining({
    patientId: 4,
    healthPlanId: 7,
    ...(branch === 'qr' ? { invoiceId: 22 } : {}),
  }))
  expect(mocks.get).toHaveBeenCalledWith('/medical-record/13')

  fireEvent.click(screen.getByRole('button', { name: 'In hóa đơn' }))
  fireEvent.click(screen.getByRole('button', { name: 'In phiếu khám' }))
  expect(mocks.get).toHaveBeenCalledWith('/html/invoice/13')
  expect(mocks.get).toHaveBeenCalledWith('/html/medical-record/13')
  expect(mocks.post).toHaveBeenCalledOnce()
})

it('keeps the creation result and print ID if the code lookup fails', async () => {
  renderForm({ detailFails: true })
  fireEvent.click(await screen.findByRole('button', { name: 'Xác nhận thanh toán' }))
  expect(await screen.findByText(/Chưa lấy được mã phiếu/)).toBeTruthy()
  expect(screen.getByText('Tạo phiếu khám thành công!')).toBeTruthy()
  expect(screen.queryByText(/PKT13/)).toBeNull()
  fireEvent.click(screen.getByRole('button', { name: 'In phiếu khám' }))
  expect(mocks.get).toHaveBeenCalledWith('/html/medical-record/13')
  expect(mocks.post).toHaveBeenCalledOnce()
})
