/**
 * D8-R2-FE-fix2/fix3/fix4: DOM test cho thao tác in trên trang phiếu (MedicalRecordDetailPage thật + PrintDocumentsCard thật,
 * iframe thật của jsdom). Mock tại ranh giới: API xuất HTML, lệnh print() của khung, hook tải phiếu và các module
 * thanh toán/QR/WebSocket không liên quan. Không chứng minh hộp thoại in của trình duyệt thật.
 */
import { StrictMode, type ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole, type User } from '@/types/auth'
import type { HiddenFramePrintOptions } from '../print/print-documents'
import { MedicalRecordDetailPage } from './medical-record-detail-page'
import { PrintDocumentsCard } from './print-documents-card'

const h = vi.hoisted(() => {
  type Pending = { kind: 'invoice' | 'medical-record'; id: number; resolve: (html: string) => void; reject: (e: unknown) => void }
  return {
    pending: [] as Pending[],
    print: vi.fn<(w: Window) => void>(),
    record: null as unknown,
  }
})

vi.mock('../api/medical-records', () => {
  const fetcher = (kind: 'invoice' | 'medical-record') => (id: number) =>
    new Promise<string>((resolve, reject) => h.pending.push({ kind, id, resolve, reject }))
  return { exportInvoiceHtml: vi.fn(fetcher('invoice')), exportMedicalRecordHtml: vi.fn(fetcher('medical-record')) }
})

vi.mock('../print/print-documents', async (importOriginal) => {
  const real = await importOriginal<typeof import('../print/print-documents')>()
  return {
    ...real,
    // iframe thật; chỉ thay lệnh print() của trình duyệt (jsdom không có hộp thoại in)
    printHtmlViaHiddenFrame: (html: string, doc: Document, opts?: HiddenFramePrintOptions) =>
      real.printHtmlViaHiddenFrame(html, doc, { ...opts, print: h.print }),
  }
})

vi.mock('../hooks/use-medical-record-detail', () => ({
  useMedicalRecordDetail: () => ({ data: h.record, isLoading: false, error: null }),
  usePayCash: () => ({ mutate: vi.fn(), isPending: false }),
}))
vi.mock('@tanstack/react-router', () => ({ useNavigate: () => vi.fn() }))
vi.mock('@/components/qr-payment-modal', () => ({ QRPaymentModal: () => null }))
vi.mock('@/lib/websocket-client', () => ({ wsClient: { isConnected: () => false, disconnect: vi.fn() } }))
vi.mock('@/features/payments/api/payments', () => ({ createPaymentLink: vi.fn() }))
vi.mock('@/lib/qr-code-generator', () => ({ generatePaymentQRCode: vi.fn() }))

function login(id: number, role: UserRole) {
  act(() => {
    useAuthStore.setState({ user: { id, email: `u${id}@local.test`, role } as User, isAuthenticated: true })
  })
}

function record(over: Record<string, unknown> = {}) {
  return {
    id: '901',
    code: 'PKL11',
    status: 'CHO_KHAM',
    patientName: 'Bệnh nhân Giả',
    patientPhone: null,
    patientGender: 'NAM',
    patientAddress: null,
    doctorName: 'Bác sĩ Giả',
    symptoms: null,
    date: '2026-10-24T08:00:00',
    total: 200000,
    paid: 200000,
    invoiceDetailsResponse: [],
    ...over,
  }
}

function withQuery(node: ReactNode) {
  return <QueryClientProvider client={new QueryClient()}>{node}</QueryClientProvider>
}

const frames = () => document.querySelectorAll('iframe[data-print-frame]')
const invoiceButton = () => screen.getByRole('button', { name: /In hóa đơn/ })
const recordButton = () => screen.getByRole('button', { name: /In phiếu khám/ })

async function respond(index: number, html = '<html><body>PKL901</body></html>') {
  await act(async () => {
    h.pending[index].resolve(html)
  })
}

beforeEach(() => {
  h.pending.length = 0
  h.print.mockReset()
  h.record = record()
})

describe('Trang phiếu: thao tác in (DOM)', () => {
  it('phiếu đã thu đủ (LE_TAN): có nút in phiếu/hóa đơn, không cần thanh toán lại; in đúng API/ID', async () => {
    login(2001, UserRole.LE_TAN)
    const ui = render(withQuery(<MedicalRecordDetailPage id='901' />))
    expect(screen.getByText('In giấy tờ')).toBeTruthy()
    expect(screen.queryByText('Thanh toán')).toBeNull() // không có thẻ thanh toán khi đã thu đủ
    fireEvent.click(invoiceButton())
    expect(h.pending).toHaveLength(1)
    expect(h.pending[0]).toMatchObject({ kind: 'invoice', id: 901 })
    await respond(0)
    expect(h.print).toHaveBeenCalledTimes(1)
    const frameWindow = h.print.mock.calls[0][0]
    expect(frameWindow.document.body.textContent).toContain('PKL901')
    expect(frames()).toHaveLength(1)
    ui.unmount()
    expect(frames()).toHaveLength(0) // component kết thúc → gỡ khung
  })

  it('phiếu giá 0 (LE_TAN): vẫn có nút in; in phiếu khám gọi API phiếu với đúng ID', async () => {
    login(2002, UserRole.LE_TAN)
    h.record = record({ total: 0, paid: 0 })
    render(withQuery(<MedicalRecordDetailPage id='901' />))
    fireEvent.click(recordButton())
    expect(h.pending[0]).toMatchObject({ kind: 'medical-record', id: 901 })
    await respond(0)
    expect(h.print).toHaveBeenCalledTimes(1)
  })

  it('vai trò bác sĩ: không hiện thao tác in trên trang phiếu của lễ tân', () => {
    login(2003, UserRole.BAC_SI)
    render(withQuery(<MedicalRecordDetailPage id='901' />))
    expect(screen.queryByText('In giấy tờ')).toBeNull()
    expect(screen.queryByRole('button', { name: /In phiếu khám/ })).toBeNull()
  })
})

describe('PrintDocumentsCard: vòng đời in (DOM)', () => {
  it('in thành công: khung được gỡ sau thời gian chờ', async () => {
    login(2010, UserRole.LE_TAN)
    render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(invoiceButton())
    await respond(0)
    expect(frames()).toHaveLength(1)
    await waitFor(() => expect(frames()).toHaveLength(0), { timeout: 2500 })
  })

  it('response đến muộn sau unmount: không tạo khung, không in', async () => {
    login(2011, UserRole.LE_TAN)
    const ui = render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(invoiceButton())
    ui.unmount()
    await respond(0)
    expect(h.print).not.toHaveBeenCalled()
    expect(frames()).toHaveLength(0)
  })

  it('đổi phiếu trong lúc tải: bỏ bản in phiếu cũ; phiếu mới in đúng ID mới', async () => {
    login(2012, UserRole.LE_TAN)
    const ui = render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(invoiceButton())
    ui.rerender(<PrintDocumentsCard medicalRecordId='902' />)
    await respond(0)
    expect(h.print).not.toHaveBeenCalled()
    expect(frames()).toHaveLength(0)
    fireEvent.click(invoiceButton())
    expect(h.pending[1]).toMatchObject({ kind: 'invoice', id: 902 })
    await respond(1, '<html><body>PKL902</body></html>')
    expect(h.print).toHaveBeenCalledTimes(1)
    expect(h.print.mock.calls[0][0].document.body.textContent).toContain('PKL902')
  })

  it('đổi tài khoản trong lúc tải: bỏ bản in của tài khoản trước', async () => {
    login(2013, UserRole.LE_TAN)
    render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(invoiceButton())
    login(2014, UserRole.LE_TAN)
    await respond(0)
    expect(h.print).not.toHaveBeenCalled()
    expect(frames()).toHaveLength(0)
  })

  // D8-R2-FE-fix3: ca kết hợp — ngữ cảnh bị thay (đổi phiếu/tài khoản) rồi unmount khi bản in của ngữ cảnh mới đang tải
  it('mở phiếu A → đổi sang B → bấm in B → unmount khi đang tải → response B về: không in, không sót khung', async () => {
    login(2020, UserRole.LE_TAN)
    const ui = render(<PrintDocumentsCard medicalRecordId='901' />)
    ui.rerender(<PrintDocumentsCard medicalRecordId='902' />)
    fireEvent.click(invoiceButton())
    expect(h.pending[0]).toMatchObject({ kind: 'invoice', id: 902 })
    ui.unmount()
    await respond(0, '<html><body>PKL902</body></html>')
    expect(h.print).not.toHaveBeenCalled()
    expect(frames()).toHaveLength(0)
  })

  it('StrictMode: đổi phiếu A → B, bấm in B, unmount khi đang tải → không in, không sót khung', async () => {
    login(2021, UserRole.LE_TAN)
    const ui = render(
      <StrictMode>
        <PrintDocumentsCard medicalRecordId='901' />
      </StrictMode>
    )
    ui.rerender(
      <StrictMode>
        <PrintDocumentsCard medicalRecordId='902' />
      </StrictMode>
    )
    fireEvent.click(recordButton())
    expect(h.pending[0]).toMatchObject({ kind: 'medical-record', id: 902 })
    ui.unmount()
    await respond(0, '<html><body>PKL902</body></html>')
    expect(h.print).not.toHaveBeenCalled()
    expect(frames()).toHaveLength(0)
  })

  it('StrictMode: in bình thường vẫn chạy (kiểm ngữ cảnh không chặn nhầm sau mount kép)', async () => {
    login(2022, UserRole.LE_TAN)
    render(
      <StrictMode>
        <PrintDocumentsCard medicalRecordId='901' />
      </StrictMode>
    )
    fireEvent.click(invoiceButton())
    expect(h.pending[0]).toMatchObject({ kind: 'invoice', id: 901 })
    await respond(0)
    expect(h.print).toHaveBeenCalledTimes(1)
    expect(frames()).toHaveLength(1)
  })

  it('đăng nhập A → đổi sang tài khoản B → B bấm in → unmount khi đang tải → response về: không in, không sót khung', async () => {
    login(2023, UserRole.LE_TAN)
    const ui = render(<PrintDocumentsCard medicalRecordId='901' />)
    login(2024, UserRole.LE_TAN)
    fireEvent.click(invoiceButton())
    expect(h.pending[0]).toMatchObject({ kind: 'invoice', id: 901 })
    ui.unmount()
    await respond(0)
    expect(h.print).not.toHaveBeenCalled()
    expect(frames()).toHaveLength(0)
  })

  it('response cũ (phiếu A) không cập nhật ngữ cảnh mới: không mở khóa, không báo lỗi trên phiếu B', async () => {
    login(2025, UserRole.LE_TAN)
    const ui = render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(invoiceButton())
    ui.rerender(<PrintDocumentsCard medicalRecordId='902' />)
    // ngữ cảnh mới không bị khóa bởi thao tác của phiếu cũ
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(false)
    fireEvent.click(invoiceButton())
    expect(h.pending[1]).toMatchObject({ kind: 'invoice', id: 902 })
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(true)
    // response lỗi của phiếu A về muộn: không hiện lỗi, không mở khóa phiếu B đang tải
    await act(async () => {
      h.pending[0].reject(new Error('network'))
    })
    expect(screen.queryByText(/Không tải được bản in/)).toBeNull()
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(true)
    await respond(1, '<html><body>PKL902</body></html>')
    expect(h.print).toHaveBeenCalledTimes(1)
    expect(h.print.mock.calls[0][0].document.body.textContent).toContain('PKL902')
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(false)
  })

  // D8-R2-FE-fix4: quay lại cùng phiếu (A → B → A) là phiên mới; thao tác A cũ không được hợp lệ trở lại
  it('in A → sang B → quay A → in mới → response A cũ về: không in bản cũ, không mất trạng thái thao tác mới; bản mới in bình thường', async () => {
    login(2030, UserRole.LE_TAN)
    const ui = render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(invoiceButton())
    ui.rerender(<PrintDocumentsCard medicalRecordId='902' />)
    ui.rerender(<PrintDocumentsCard medicalRecordId='901' />)
    // phiên A mới không bị khóa bởi thao tác A cũ
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(false)
    fireEvent.click(invoiceButton())
    expect(h.pending[1]).toMatchObject({ kind: 'invoice', id: 901 })
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(true)
    // response A cũ về: không in, thao tác mới vẫn đang chạy
    await respond(0, '<html><body>PKL901-CU</body></html>')
    expect(h.print).not.toHaveBeenCalled()
    expect(frames()).toHaveLength(0)
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(true)
    // response của thao tác A mới in bình thường
    await respond(1, '<html><body>PKL901-MOI</body></html>')
    expect(h.print).toHaveBeenCalledTimes(1)
    expect(h.print.mock.calls[0][0].document.body.textContent).toContain('PKL901-MOI')
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(false)
  })

  it('lỗi của thao tác A cũ trả muộn không hiện trên phiên A mới (A → B → A)', async () => {
    login(2031, UserRole.LE_TAN)
    const ui = render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(recordButton())
    ui.rerender(<PrintDocumentsCard medicalRecordId='902' />)
    ui.rerender(<PrintDocumentsCard medicalRecordId='901' />)
    await act(async () => {
      h.pending[0].reject(new Error('network'))
    })
    expect(screen.queryByText(/Không tải được bản in/)).toBeNull()
    expect(frames()).toHaveLength(0)
    expect((recordButton() as HTMLButtonElement).disabled).toBe(false)
  })

  it('print() ném lỗi (bị chặn): gỡ khung ngay, báo lỗi rõ', async () => {
    login(2015, UserRole.LE_TAN)
    h.print.mockImplementation(() => {
      throw new Error('blocked')
    })
    render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(invoiceButton())
    await respond(0)
    expect(frames()).toHaveLength(0)
    expect(screen.getByText(/không mở được khung in hóa đơn/)).toBeTruthy()
    expect((invoiceButton() as HTMLButtonElement).disabled).toBe(false)
  })

  it('tải bản in lỗi: không tạo khung, báo lỗi tải', async () => {
    login(2016, UserRole.LE_TAN)
    render(<PrintDocumentsCard medicalRecordId='901' />)
    fireEvent.click(recordButton())
    await act(async () => {
      h.pending[0].reject(new Error('network'))
    })
    expect(frames()).toHaveLength(0)
    expect(h.print).not.toHaveBeenCalled()
    expect(screen.getByText(/Không tải được bản in phiếu khám/)).toBeTruthy()
  })
})
