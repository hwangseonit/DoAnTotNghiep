// D8-PKG-STEP-ACCESS: giao diện bước dùng QUYỀN THEO TỪNG BƯỚC do server trả (permissions), không tự suy từ vai trò.
import { render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { StepList } from './components/step-list'
import type { ReceptionResult, StepPermissions, StepProgressDto } from './lib'

const none: StepPermissions = { canStart: false, canAcceptLab: false, canComplete: false, canSkip: false, canConclude: false, reason: null }

function step(order: number, type: StepProgressDto['type'], state: StepProgressDto['state'], extra: Partial<StepProgressDto> = {}): StepProgressDto {
  return {
    stepId: 100 + order, order, type, name: `Bước ${order}`, required: true, state, startedAt: null, finishedAt: null,
    performedBy: null, performedById: null, labOrderId: null, room: `Phòng ${order}`, skipReason: null, canStart: state === 'CHO',
    blockedBy: [], version: 0, ...extra,
  }
}

function record(steps: StepProgressDto[]): ReceptionResult {
  return {
    outcome: 'EXISTING', appointmentId: 1, recordId: 7, recordCode: 'PKL1', recordStatus: 'DANG_KHAM',
    invoice: { id: 1, code: 'HDL1', total: 300000, paid: 300000, due: 0, status: 'DA_THANH_TOAN', lines: [] } as ReceptionResult['invoice'],
    steps, extras: [], conclusionStepId: 104,
  }
}

const render1 = (steps: StepProgressDto[], role: 'BAC_SI' | 'LE_TAN' = 'BAC_SI') =>
  render(<StepList record={record(steps)} role={role} error={null} onStep={vi.fn()} conclusionStepId={104} />)

describe('StepList theo quyền từng bước của server', () => {
  it('bác sĩ khoa khác: không có nút, hiện lý do sai khoa/phòng/đã giao', () => {
    render1([
      step(2, 'SINH_HIEU', 'CHO', { permissions: { ...none, reason: 'STEP_403_FORBIDDEN' } }),
    ])
    expect(screen.queryByRole('button', { name: 'Bắt đầu' })).toBeNull()
    expect(screen.getByTestId('d8-step-denied').textContent).toContain('khác khoa/phòng')
  })

  it('bác sĩ cùng khoa: nút Bắt đầu theo canStart; Hoàn thành chỉ khi canComplete', () => {
    render1([
      step(2, 'SINH_HIEU', 'CHO', { permissions: { ...none, canStart: true } }),
      step(3, 'SINH_HIEU', 'DANG_THUC_HIEN', { permissions: { ...none, canComplete: false } }),
      step(5, 'SINH_HIEU', 'DANG_THUC_HIEN', { permissions: { ...none, canComplete: true } }),
    ])
    const items = screen.getAllByRole('listitem')
    expect(within(items[0]).getByRole('button', { name: 'Bắt đầu' })).toBeTruthy()
    expect(within(items[1]).queryByRole('button', { name: 'Hoàn thành' })).toBeNull()
    expect(within(items[2]).getByRole('button', { name: 'Hoàn thành' })).toBeTruthy()
  })

  it('chờ tiên quyết: không hiện thông báo sai quyền (lý do STEP_409_ORDER)', () => {
    render1([step(3, 'SINH_HIEU', 'CHO', { canStart: false, blockedBy: [102], permissions: { ...none, reason: 'STEP_409_ORDER' } }), step(2, 'TIEP_NHAN', 'HOAN_THANH')])
    expect(screen.queryByTestId('d8-step-denied')).toBeNull()
  })

  it('bước kết luận duy nhất (conclusion) không có nút Hoàn thành riêng — chỉ lệnh kết luận', () => {
    render1([step(4, 'KHAM', 'DANG_THUC_HIEN', { conclusion: true, permissions: { ...none, canConclude: true } })])
    expect(screen.queryByRole('button', { name: 'Hoàn thành' })).toBeNull()
  })

  it('không có permissions (mock/backend cũ): giữ ma trận vai trò — lễ tân không thao tác bước xét nghiệm', () => {
    render1([step(2, 'XET_NGHIEM', 'CHO')], 'LE_TAN')
    expect(screen.queryByRole('button', { name: 'Bắt đầu' })).toBeNull()
    expect(screen.getByText(/Vai trò hiện tại không thao tác bước này/)).toBeTruthy()
  })
})
