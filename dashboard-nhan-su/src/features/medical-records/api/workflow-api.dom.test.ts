/**
 * MEDICAL-WORKFLOW-1: hợp đồng HTTP phía dashboard cho lệnh phiếu khám và nhận việc xét nghiệm. Mock tại api-client
 * (không mạng). Kiểm phương thức/đường dẫn/body; không còn gọi PUT /medical-record, PUT /status hay GET /processing.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest'

const h = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  del: vi.fn(),
}))

vi.mock('@/lib/api-client', () => ({ get: h.get, post: h.post, put: h.put, del: h.del }))

import {
  awaitLabs,
  completeExam,
  reassignDoctor,
  saveDraft,
  startExam,
  workflowErrorCode,
} from './medical-records'
import { acceptLabOrder } from '@/features/lab-orders/api/lab-orders'

const result = { id: 1000, status: 'DANG_KHAM', doctorId: 30, contentVersion: 'v1:a', outcome: 'DONE' }
const content = { symptoms: null, clinicalExamination: 'k', diagnosis: '', treatmentPlan: 'kh', note: null }

describe('API lệnh phiếu khám', () => {
  beforeEach(() => {
    for (const fn of Object.values(h)) fn.mockReset()
    h.post.mockResolvedValue({ data: { data: result } })
    h.put.mockResolvedValue({ data: { data: result } })
  })

  it('start / await-labs / complete / reassign dùng POST đúng đường dẫn', async () => {
    await startExam('1000')
    await awaitLabs('1000')
    await completeExam('1000', content, 'v1:a')
    await reassignDoctor('1000', 40, null)
    expect(h.post.mock.calls).toEqual([
      ['/medical-record/1000/start'],
      ['/medical-record/1000/await-labs'],
      ['/medical-record/1000/complete', { ...content, expectedVersion: 'v1:a' }],
      ['/medical-record/1000/reassign', { doctorId: 40, expectedDoctorId: null }],
    ])
    expect(h.get).not.toHaveBeenCalled()
  })

  it('lưu nháp dùng PUT /{id}/draft với đủ 5 trường và expectedVersion (kể cả null)', async () => {
    await saveDraft('1000', content, null)
    expect(h.put).toHaveBeenCalledWith('/medical-record/1000/draft', { ...content, expectedVersion: null })
    const body = h.put.mock.calls[0][1] as Record<string, unknown>
    expect(Object.keys(body).sort()).toEqual(
      ['clinicalExamination', 'diagnosis', 'expectedVersion', 'note', 'symptoms', 'treatmentPlan'].sort()
    )
  })

  it('phản hồi không đúng dạng bị từ chối thay vì coi là thành công', async () => {
    h.post.mockResolvedValue({ data: { data: 'MR_409_STALE' } })
    await expect(startExam('1000')).rejects.toThrow()
  })

  it('đọc mã lỗi nghiệp vụ từ response.data.data', () => {
    expect(workflowErrorCode({ response: { data: { data: 'MR_409_STALE', message: 'x' } } })).toBe('MR_409_STALE')
    expect(workflowErrorCode({ response: { data: { data: '' } } })).toBeNull()
    expect(workflowErrorCode(new Error('mang'))).toBeNull()
    expect(workflowErrorCode(null)).toBeNull()
  })
})

describe('API nhận việc xét nghiệm', () => {
  beforeEach(() => {
    for (const fn of Object.values(h)) fn.mockReset()
  })

  it('nhận việc là POST /lab-orders/{id}/accept, không gọi GET /processing', async () => {
    h.post.mockResolvedValue({
      data: { data: { id: 5, code: 'XN5', recordId: 1000, healthPlanId: 21, healthPlanName: 'XN', status: 'DANG_THUC_HIEN' } },
    })
    await acceptLabOrder(5).catch(() => undefined)
    expect(h.post).toHaveBeenCalledWith('/lab-orders/5/accept')
    expect(h.get).not.toHaveBeenCalled()
  })
})
