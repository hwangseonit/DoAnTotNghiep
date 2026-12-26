/**
 * D8-PKG-REVIEW3: hàng đợi xét nghiệm của bác sĩ. Chỉ định thuộc bước gói chỉ hiện nút "Thực hiện XN" khi API xét nghiệm
 * trả packageStep.canAccept=true; canAccept=false (chưa tới lượt, đã giao người khác, khác khoa) thì chỉ còn "Xem chi tiết".
 * Chỉ định ngoài gói (không có packageStep) giữ hành vi cũ.
 */
import { flexRender } from '@tanstack/react-table'
import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import type { LabOrder } from '../types'
import { getLabOrdersColumns } from './lab-orders-columns'

vi.mock('@/components/doctor-name', () => ({ DoctorName: () => null }))

const base: LabOrder = {
  id: 9, code: 'XN9', recordId: 3, healthPlanId: 1, healthPlanName: 'Glucose', room: 'P1', doctorPerformed: null, doctorPerformedId: null,
  doctorOrdered: null, status: 'CHO_THUC_HIEN', statusPayment: null, price: 0, orderDate: '2026-11-19', diagnosis: null,
  expectedResultDate: null, serviceParent: null, labResultResponse: null,
}
const step = (canAccept: boolean) => ({ recordId: 3, stepId: 7, order: 2, state: 'CHO', canAccept, canComplete: false })

function renderActions(lab: LabOrder) {
  const onView = vi.fn()
  const onProcess = vi.fn()
  const column = getLabOrdersColumns({ onViewDetail: onView, onProcessLabOrder: onProcess }).find((c) => c.id === 'actions')!
  const cell = (column as { cell: (ctx: unknown) => unknown }).cell({ row: { original: lab } })
  render(<div>{flexRender(() => cell as never, {})}</div>)
  return { onView, onProcess }
}

describe('hàng đợi xét nghiệm theo packageStep', () => {
  it('chỉ định ngoài gói: vẫn có nút nhận', () => {
    const { onProcess } = renderActions(base)
    fireEvent.click(screen.getByRole('button', { name: /Thực hiện XN/ }))
    expect(onProcess).toHaveBeenCalledWith(9)
  })

  it('bước gói canAccept=true: có nút nhận', () => {
    const { onProcess } = renderActions({ ...base, packageStep: step(true) })
    fireEvent.click(screen.getByRole('button', { name: /Thực hiện XN/ }))
    expect(onProcess).toHaveBeenCalledWith(9)
  })

  it('bước gói canAccept=false: không có nút nhận, chỉ xem chi tiết', () => {
    const { onProcess, onView } = renderActions({ ...base, packageStep: step(false) })
    expect(screen.queryByRole('button', { name: /Thực hiện XN/ })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: /Xem chi tiết/ }))
    expect(onView).toHaveBeenCalledWith(9)
    expect(onProcess).not.toHaveBeenCalled()
  })
})
