/**
 * MEDICAL-WORKFLOW-1: DOM test cho ExaminationForm thật. Mock tại ranh giới API (saveDraft/completeExam); giữ
 * workflowErrorCode thật. Kiểm: gửi đúng nội dung đang nhập + dấu vân tay đã tải, STALE giữ nguyên form, bản mới từ
 * server không ghi đè nội dung chưa lưu, chế độ chỉ đọc. Không chứng minh backend/trình duyệt thật.
 */
import type { ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { MedicalRecordDetail, WorkflowResult } from '../../api/medical-records'
import { ExaminationForm } from './examination-form'

const h = vi.hoisted(() => ({
  saveDraft: vi.fn(),
  completeExam: vi.fn(),
}))

vi.mock('../../api/medical-records', async (importOriginal) => {
  const real = await importOriginal<typeof import('../../api/medical-records')>()
  return { ...real, saveDraft: h.saveDraft, completeExam: h.completeExam }
})

function record(over: Partial<MedicalRecordDetail> = {}): MedicalRecordDetail {
  return {
    id: '1000',
    code: 'PK1000',
    symptoms: 'ho',
    clinicalExamination: 'kham cu',
    diagnosis: 'chan doan cu',
    treatmentPlan: 'ke hoach cu',
    note: null,
    patientId: 100,
    patientName: 'Benh nhan Gia',
    patientPhone: null,
    patientAddress: null,
    patientGender: null,
    date: '2026-10-27T08:00:00',
    status: 'DANG_KHAM',
    healthPlanId: null,
    healthPlanName: null,
    total: 0,
    paid: 0,
    invoiceDetailsResponse: [],
    doctorId: 30,
    appointmentLinked: false,
    contentVersion: 'v1:ban-da-tai',
    ...over,
  }
}

const ok = (over: Partial<WorkflowResult> = {}): WorkflowResult => ({
  id: 1000,
  status: 'DANG_KHAM',
  doctorId: 30,
  contentVersion: 'v1:ban-moi',
  outcome: 'DONE',
  ...over,
})

const staleError = () => Object.assign(new Error('409'), { response: { status: 409, data: { data: 'MR_409_STALE' } } })

function renderForm(node: ReactNode) {
  const client = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
  const view = render(<QueryClientProvider client={client}>{node}</QueryClientProvider>)
  return {
    ...view,
    rerenderWith: (next: ReactNode) => view.rerender(<QueryClientProvider client={client}>{next}</QueryClientProvider>),
  }
}

const textarea = (id: string) => document.getElementById(id) as HTMLTextAreaElement
const type = (id: string, value: string) => fireEvent.change(textarea(id), { target: { value } })

describe('ExaminationForm (MEDICAL-WORKFLOW-1)', () => {
  beforeEach(() => {
    h.saveDraft.mockReset()
    h.completeExam.mockReset()
  })

  it('hoàn tất gửi nội dung đang nhập (chưa lưu) kèm dấu vân tay đã tải, NULL không bị đổi thành chuỗi rỗng', async () => {
    h.completeExam.mockResolvedValue(ok({ status: 'HOAN_THANH' }))
    renderForm(<ExaminationForm medicalRecord={record()} />)

    type('diagnosis', 'chan doan dang nhap')
    fireEvent.click(screen.getByRole('button', { name: /Hoàn thành khám/ }))

    await waitFor(() => expect(h.completeExam).toHaveBeenCalledTimes(1))
    expect(h.completeExam).toHaveBeenCalledWith(
      '1000',
      {
        symptoms: 'ho',
        clinicalExamination: 'kham cu',
        diagnosis: 'chan doan dang nhap',
        treatmentPlan: 'ke hoach cu',
        note: null,
      },
      'v1:ban-da-tai'
    )
    expect(h.saveDraft).not.toHaveBeenCalled()
  })

  it('lưu nháp gửi đủ 5 trường; ô xóa trắng trên trường có giá trị gửi chuỗi rỗng', async () => {
    h.saveDraft.mockResolvedValue(ok())
    renderForm(<ExaminationForm medicalRecord={record()} />)

    type('treatmentPlan', '')
    type('note', 'ghi chu moi')
    fireEvent.click(screen.getByRole('button', { name: /Lưu nháp/ }))

    await waitFor(() => expect(h.saveDraft).toHaveBeenCalledTimes(1))
    expect(h.saveDraft).toHaveBeenCalledWith(
      '1000',
      { symptoms: 'ho', clinicalExamination: 'kham cu', diagnosis: 'chan doan cu', treatmentPlan: '', note: 'ghi chu moi' },
      'v1:ban-da-tai'
    )
  })

  it('STALE: giữ nguyên nội dung đang nhập, bản mới từ server không ghi đè; chỉ tải bản mới khi người dùng chọn', async () => {
    h.saveDraft.mockRejectedValue(staleError())
    const view = renderForm(<ExaminationForm medicalRecord={record()} />)

    type('diagnosis', 'noi dung chua luu')
    fireEvent.click(screen.getByRole('button', { name: /Lưu nháp/ }))

    expect((await screen.findByRole('alert')).textContent).toContain('Phiếu khám đã thay đổi')
    expect(textarea('diagnosis').value).toBe('noi dung chua luu')

    // refetch mang bản người khác vừa lưu: form vẫn giữ nội dung đang nhập
    const newer = record({ diagnosis: 'ban cua nguoi khac', contentVersion: 'v1:ban-khac' })
    view.rerenderWith(<ExaminationForm medicalRecord={newer} />)
    expect(textarea('diagnosis').value).toBe('noi dung chua luu')

    // lần lưu tiếp theo vẫn gửi dấu vân tay cũ → server tiếp tục từ chối, không âm thầm ghi đè
    h.saveDraft.mockClear()
    fireEvent.click(screen.getByRole('button', { name: /Lưu nháp/ }))
    await waitFor(() => expect(h.saveDraft).toHaveBeenCalledTimes(1))
    expect(h.saveDraft.mock.calls[0][2]).toBe('v1:ban-da-tai')

    fireEvent.click(screen.getByRole('button', { name: /Tải bản mới/ }))
    expect(textarea('diagnosis').value).toBe('ban cua nguoi khac')
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('không có nội dung chưa lưu thì đồng bộ bản mới từ server', () => {
    const view = renderForm(<ExaminationForm medicalRecord={record()} />)
    view.rerenderWith(<ExaminationForm medicalRecord={record({ diagnosis: 'cap nhat tu server', contentVersion: 'v1:x' })} />)
    expect(textarea('diagnosis').value).toBe('cap nhat tu server')
  })

  it('sau khi lưu thành công, refetch không bị coi là xung đột và dùng dấu vân tay mới', async () => {
    h.saveDraft.mockResolvedValue(ok({ contentVersion: 'v1:sau-luu' }))
    const view = renderForm(<ExaminationForm medicalRecord={record()} />)
    type('diagnosis', 'da luu')
    fireEvent.click(screen.getByRole('button', { name: /Lưu nháp/ }))
    await waitFor(() => expect(h.saveDraft).toHaveBeenCalledTimes(1))

    view.rerenderWith(<ExaminationForm medicalRecord={record({ diagnosis: 'da luu', contentVersion: 'v1:sau-luu' })} />)
    h.saveDraft.mockClear()
    type('note', 'tiep')
    fireEvent.click(screen.getByRole('button', { name: /Lưu nháp/ }))
    await waitFor(() => expect(h.saveDraft).toHaveBeenCalledTimes(1))
    expect(h.saveDraft.mock.calls[0][2]).toBe('v1:sau-luu')
  })

  it.each([
    ['người đọc không được phân công (không có contentVersion)', record({ contentVersion: null })],
    ['phiếu đã hoàn tất', record({ status: 'HOAN_THANH' })],
    ['phiếu chưa bắt đầu', record({ status: 'CHO_KHAM' })],
  ])('chỉ đọc khi %s', (_name, medicalRecord) => {
    renderForm(<ExaminationForm medicalRecord={medicalRecord} />)
    expect(textarea('diagnosis').disabled).toBe(true)
    expect(screen.queryByRole('button', { name: /Lưu nháp/ })).toBeNull()
    expect(screen.queryByRole('button', { name: /Hoàn thành khám/ })).toBeNull()
  })

  it('chặn hoàn tất phía FE khi thiếu trường bắt buộc hoặc còn chỉ định chưa xong (server vẫn kiểm lại)', () => {
    const pending = record({
      invoiceDetailsResponse: [
        {
          id: 1, healthPlanId: 21, healthPlanName: 'XN', healthPlanPrice: 0, paid: 0, description: '', status: 'CHUA_THANH_TOAN',
          multipleLab: null, typeService: 'SINGLE',
          singleLab: { id: 9, code: 'XN9', name: 'XN', doctorPerforming: null, room: 'P', createdAt: '', status: 'DANG_THUC_HIEN' },
        },
      ],
    })
    renderForm(<ExaminationForm medicalRecord={pending} />)
    expect((screen.getByRole('button', { name: /Hoàn thành khám/ }) as HTMLButtonElement).disabled).toBe(true)
    // thiếu trường bắt buộc (không có chỉ định treo)
    renderForm(<ExaminationForm medicalRecord={record({ id: '1001', treatmentPlan: '  ' })} />)
    const buttons = screen.getAllByRole('button', { name: /Hoàn thành khám/ }) as HTMLButtonElement[]
    expect(buttons[1].disabled).toBe(true)
  })
})
