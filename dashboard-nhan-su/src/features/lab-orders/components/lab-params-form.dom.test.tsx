/**
 * Form hoàn thành xét nghiệm: request phải mang đúng id DÒNG KẾT QUẢ (paramResults[].id của phiếu) cho từng chỉ số
 * và đúng khóa `explanation` (backend ParamRequest). Nhận xét của B (DOI-CHIEU-CLOSEOUT): khóa cũ `explaination` bị backend bỏ qua.
 */
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { writeFileSync } from 'node:fs'
import { EOL } from 'node:os'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { LabResult, ParamResult } from '../types'
import { LabParamsForm } from './lab-params-form'

const h = vi.hoisted(() => ({ complete: vi.fn() }))
vi.mock('../api/lab-orders', () => ({ completeLabOrder: h.complete }))
vi.mock('./lab-result-image-upload-dialog', () => ({
  LabResultImageUploadDialog: () => null,
  getImageUrlsFromStorage: () => [],
  clearImageUrlsFromStorage: () => {},
}))
vi.mock('@/hooks/use-toast', () => ({ useToast: () => ({ toast: vi.fn() }) }))

// Id dòng kết quả (18, 25) khác nhau và khác id chỉ số đo (8, 9) để lộ lỗi nếu gửi nhầm loại id.
const rows: ParamResult[] = [
  { id: 18, name: 'Glucose', value: null, unit: 'mmol/L', range: '3.9-6.4', rangeStatus: 'CHUA_XAC_DINH' },
  { id: 25, name: 'Creatinin', value: null, unit: 'umol/L', range: '60-110', rangeStatus: 'CHUA_XAC_DINH' },
]
const labResult = (over: Partial<LabResult> = {}): LabResult =>
  ({ id: 7, date: '2026-11-10', status: 'DANG_XU_LY', resultDetails: null, summary: null, note: null, explanation: null, paramResults: rows, ...over }) as LabResult

function renderForm(result: LabResult) {
  return render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })}>
      <LabParamsForm labOrderId={44} paramResults={rows} labResult={result} />
    </QueryClientProvider>,
  )
}
const type = (label: RegExp | string, value: string) => fireEvent.change(screen.getByPlaceholderText(label), { target: { value } })

beforeEach(() => {
  h.complete.mockReset()
  h.complete.mockResolvedValue({ message: 'ok' })
})

async function submit() {
  fireEvent.click(screen.getByRole('button', { name: /Hoàn thành xét nghiệm/ }))
  fireEvent.click(await screen.findByRole('button', { name: /Xác nhận hoàn thành/ }))
  await waitFor(() => expect(h.complete).toHaveBeenCalledTimes(1))
  return h.complete.mock.calls[0][0] as Record<string, unknown>
}

describe('LabParamsForm: request hoàn thành xét nghiệm', () => {
  it('gửi paramId = id dòng kết quả của từng chỉ số (hai id khác nhau, đúng thứ tự) và giữ phần giải thích ở khóa explanation', async () => {
    renderForm(labResult())
    type('Nhập kết quả xét nghiệm chi tiết...', 'Glucose 5.0, Creatinin 80')
    type('Nhập kết luận...', 'Bình thường')
    type('Nhập giải thích cho bệnh nhân...', 'Chỉ số trong giới hạn, không cần can thiệp')
    type(/Nhập giá trị \(mmol\/L\)/, '5.0')
    type(/Nhập giá trị \(umol\/L\)/, '80')
    const req = await submit()
    expect(req.paramDetails).toEqual([
      { paramId: 18, value: '5.0' },
      { paramId: 25, value: '80' },
    ])
    expect(req.explanation).toBe('Chỉ số trong giới hạn, không cần can thiệp')
    // Chỉ khi người chạy đặt D8_LAB_PAYLOAD_OUT: ghi đúng body form đã tạo để gửi B kiểm lại qua HTTP (không có dữ liệu nhạy cảm).
    if (process.env.D8_LAB_PAYLOAD_OUT) writeFileSync(process.env.D8_LAB_PAYLOAD_OUT, JSON.stringify(req, null, 2) + EOL, 'utf8')
    expect('explaination' in req).toBe(false) // khóa sai chính tả cũ bị backend bỏ qua lặng lẽ
    expect(req).toMatchObject({ labOrderId: 44, resultDetails: 'Glucose 5.0, Creatinin 80', summary: 'Bình thường' })
  })

  it('giải thích đã có sẵn trên phiếu được giữ nguyên khi không sửa; id dòng khác vẫn được gửi đúng', async () => {
    renderForm(labResult({ explanation: 'Giải thích đã lưu', resultDetails: 'Đã nhập', summary: 'Ổn' }))
    type(/Nhập giá trị \(mmol\/L\)/, '6.1')
    type(/Nhập giá trị \(umol\/L\)/, '95')
    const req = await submit()
    expect(req.explanation).toBe('Giải thích đã lưu')
    expect((req.paramDetails as { paramId: number }[]).map((p) => p.paramId)).toEqual([18, 25])
  })

  it('thiếu giá trị một chỉ số thì không gửi request', async () => {
    renderForm(labResult({ resultDetails: 'x', summary: 'y' }))
    type(/Nhập giá trị \(mmol\/L\)/, '5.0')
    fireEvent.click(screen.getByRole('button', { name: /Hoàn thành xét nghiệm/ }))
    await screen.findByText('Vui lòng nhập giá trị')
    expect(h.complete).not.toHaveBeenCalled()
  })
})
