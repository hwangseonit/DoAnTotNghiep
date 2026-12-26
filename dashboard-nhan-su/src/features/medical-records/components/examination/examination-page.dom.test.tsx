/**
 * MEDICAL-WORKFLOW-1: DOM test cho ExaminationPage thật. Mock tại ranh giới: API phiếu (đọc chi tiết, startExam), API bệnh
 * nhân, router, toast và các tab con (chỉ ghi lại prop readOnly). Tabs được làm phẳng để thấy mọi tab cùng lúc.
 * Kiểm: mở trang không ghi; "Bắt đầu khám" là thao tác tường minh; trang chỉ xem của bác sĩ không cho ghi/không có lịch sử;
 * quyền ghi tab con theo contentVersion + trạng thái.
 */
import type { ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { MedicalRecordDetail } from '../../api/medical-records'
import { ExaminationPage } from './examination-page'

const h = vi.hoisted(() => ({
  detail: vi.fn(),
  start: vi.fn(),
}))

vi.mock('../../api/medical-records', () => ({
  fetchMedicalRecordDetail: h.detail,
  startExam: h.start,
}))
vi.mock('@/features/patients/api/patients', () => ({ fetchPatient: () => Promise.resolve(null) }))
vi.mock('@tanstack/react-router', () => ({
  Link: ({ children, to }: { children: ReactNode; to: string }) => <a href={to}>{children}</a>,
  useNavigate: () => vi.fn(),
}))
vi.mock('@/hooks/use-toast', () => ({ useToast: () => ({ toast: vi.fn() }) }))
vi.mock('@/components/ui/tabs', () => ({
  Tabs: ({ children }: { children: ReactNode }) => <div>{children}</div>,
  TabsList: ({ children }: { children: ReactNode }) => <div>{children}</div>,
  TabsTrigger: ({ children }: { children: ReactNode }) => <span>{children}</span>,
  TabsContent: ({ children }: { children: ReactNode }) => <div>{children}</div>,
}))
vi.mock('./patient-info', () => ({ PatientInfo: () => null }))
vi.mock('./examination-form', () => ({
  ExaminationForm: (p: { readOnly?: boolean }) => <div data-testid='form' data-readonly={String(!!p.readOnly)} />,
}))
vi.mock('./lab-orders', () => ({
  LabOrders: (p: { readOnly?: boolean }) => <div data-testid='lab-orders' data-readonly={String(!!p.readOnly)} />,
}))
vi.mock('./prescription', () => ({
  PrescriptionTab: (p: { readOnly?: boolean }) => <div data-testid='prescription' data-readonly={String(!!p.readOnly)} />,
}))
vi.mock('./medical-history', () => ({ MedicalHistory: () => <div data-testid='history' /> }))

function record(over: Partial<MedicalRecordDetail> = {}): MedicalRecordDetail {
  return {
    id: '1000',
    code: 'PK1000',
    symptoms: null,
    clinicalExamination: null,
    diagnosis: null,
    treatmentPlan: null,
    note: null,
    patientId: 100,
    patientName: 'Benh nhan Gia',
    patientPhone: null,
    patientAddress: null,
    patientGender: null,
    date: '2026-10-27T08:00:00',
    status: 'CHO_KHAM',
    healthPlanId: null,
    healthPlanName: null,
    total: 0,
    paid: 0,
    invoiceDetailsResponse: [],
    doctorId: 30,
    appointmentLinked: false,
    contentVersion: 'v1:x',
    ...over,
  }
}

function renderPage(node: ReactNode) {
  return render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })}>
      {node}
    </QueryClientProvider>
  )
}

const readOnlyOf = (testId: string) => screen.getByTestId(testId).getAttribute('data-readonly')

describe('ExaminationPage (MEDICAL-WORKFLOW-1)', () => {
  beforeEach(() => {
    h.detail.mockReset()
    h.start.mockReset()
  })

  it('mở phiếu CHO_KHAM không tự ghi; chỉ bấm "Bắt đầu khám" mới gọi lệnh start', async () => {
    h.detail.mockResolvedValue(record())
    h.start.mockResolvedValue({ id: 1000, status: 'DANG_KHAM', doctorId: 30, contentVersion: 'v1:y', outcome: 'DONE' })
    renderPage(<ExaminationPage id='1000' />)

    const button = await screen.findByRole('button', { name: /Bắt đầu khám/ })
    expect(h.start).not.toHaveBeenCalled()
    expect(readOnlyOf('lab-orders')).toBe('true')

    fireEvent.click(button)
    await waitFor(() => expect(h.start).toHaveBeenCalledTimes(1))
    expect(h.start).toHaveBeenCalledWith('1000')
    await waitFor(() => expect(h.detail).toHaveBeenCalledTimes(2))       // tải lại sau khi bắt đầu
  })

  it('bác sĩ phân công phiếu đang khám: chỉ định/đơn thuốc ghi được, có tab lịch sử', async () => {
    h.detail.mockResolvedValue(record({ status: 'DANG_KHAM' }))
    renderPage(<ExaminationPage id='1000' />)
    await screen.findByTestId('lab-orders')
    expect(readOnlyOf('lab-orders')).toBe('false')
    expect(readOnlyOf('prescription')).toBe('false')
    expect(readOnlyOf('form')).toBe('false')
    expect(screen.queryByTestId('history')).not.toBeNull()
    expect(screen.queryByRole('button', { name: /Bắt đầu khám/ })).toBeNull()
  })

  it('người xem không có contentVersion (không được phân công) không ghi được tab con', async () => {
    h.detail.mockResolvedValue(record({ status: 'DANG_KHAM', contentVersion: null }))
    renderPage(<ExaminationPage id='1000' />)
    await screen.findByTestId('lab-orders')
    expect(readOnlyOf('lab-orders')).toBe('true')
    expect(readOnlyOf('prescription')).toBe('true')
  })

  it('trang chỉ xem của bác sĩ: không bắt đầu, không ghi, không có lịch sử', async () => {
    h.detail.mockResolvedValue(record())
    renderPage(<ExaminationPage id='1000' viewOnly />)
    await screen.findByTestId('lab-orders')
    expect(screen.queryByRole('button', { name: /Bắt đầu khám/ })).toBeNull()
    expect(readOnlyOf('form')).toBe('true')
    expect(readOnlyOf('lab-orders')).toBe('true')
    expect(readOnlyOf('prescription')).toBe('true')
    expect(screen.queryByTestId('history')).toBeNull()
    expect(h.start).not.toHaveBeenCalled()
  })

  it('xem lịch sử (fromRecordId) là chỉ đọc', async () => {
    h.detail.mockResolvedValue(record({ status: 'DANG_KHAM' }))
    renderPage(<ExaminationPage id='999' fromRecordId='1000' />)
    await screen.findByTestId('lab-orders')
    expect(readOnlyOf('form')).toBe('true')
    expect(readOnlyOf('lab-orders')).toBe('true')
    expect(h.start).not.toHaveBeenCalled()
  })

it('mở từ tiến trình gói khám (returnTo): nút quay lại về /d8pkg/progress; không có returnTo thì về danh sách phiếu như cũ; vẫn ghi được, không là chế độ lịch sử', async () => {
    h.detail.mockResolvedValue(record({ status: 'DANG_KHAM' }))
    const first = renderPage(<ExaminationPage id='1000' returnTo='d8pkg-progress' />)
    const back = await screen.findByRole('button', { name: 'Quay lại tiến trình gói khám' })
    expect(back.closest('a')?.getAttribute('href')).toBe('/d8pkg/progress')
    expect(readOnlyOf('lab-orders')).toBe('false')
    first.unmount()
    renderPage(<ExaminationPage id='1000' />)
    await screen.findByTestId('lab-orders')
    expect(screen.queryByRole('button', { name: 'Quay lại tiến trình gói khám' })).toBeNull()
    expect(document.querySelector('a[href="/doctor-medical-records"]')).toBeTruthy()
  })
})
