// Lịch gói khám (có packageVersionId) tiếp nhận được bằng màn hiện có; dịch vụ khác vẫn chưa hỗ trợ.
import { createElement } from 'react'
import type { CellContext } from '@tanstack/react-table'
import { render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { getAppointmentsColumns, isServiceAppointment } from './appointments-columns'
import type { Appointment } from '../api/appointments'

vi.mock('@tanstack/react-router', () => ({
  Link: ({ to, search, children }: { to: string; search: { appointmentId: number }; children: React.ReactNode }) =>
    createElement('a', { href: `${to}?appointmentId=${search.appointmentId}` }, children),
}))

afterEach(() => vi.unstubAllEnvs())

const base = { id: 1, doctorResponse: null, healthPlanResponse: { id: 6, name: 'Gói', price: 1 } } as unknown as Appointment

describe('isServiceAppointment', () => {
  it('lịch dịch vụ thường (không phiên bản gói) vẫn chưa tiếp nhận được', () => {
    expect(isServiceAppointment(base)).toBe(true)
  })
  it('lịch gói khám có phiên bản đã chốt thì không bị chặn', () => {
    expect(isServiceAppointment({ ...base, packageVersionId: 12 } as Appointment)).toBe(false)
  })
  it('dịch vụ khám chuyên khoa (có trong danh mục) tiếp nhận được, dịch vụ khác vẫn chưa', () => {
    expect(isServiceAppointment(base, new Set([6]))).toBe(false)
    expect(isServiceAppointment(base, new Set([99]))).toBe(true)
    expect(isServiceAppointment(base, new Set())).toBe(true)
  })
  it('lịch bác sĩ không phải lịch dịch vụ', () => {
    expect(isServiceAppointment({ ...base, doctorResponse: { id: 2 }, healthPlanResponse: null } as unknown as Appointment)).toBe(false)
  })
})

describe('tiến trình từ danh sách lịch hẹn chung', () => {
  it.each([
    [true, true, 12, true],
    [false, true, 12, false],
    [true, false, 12, false],
    [true, true, null, false],
  ])('bật=%s, có quyền=%s, phiên bản gói=%s thì hiện link=%s', (enabled, canReceive, packageVersionId, visible) => {
    vi.stubEnv('VITE_D8PKG_ENABLED', String(enabled))
    const actionColumn = getAppointmentsColumns({ onOpenReception: vi.fn(), canReceive }).find((column) => column.id === 'actions')
    if (typeof actionColumn?.cell !== 'function') throw new Error('Thiếu ô Thao tác')
    const appointment: Appointment = { ...base, date: '2026-11-18', time: '08:00:00', status: 'HOAN_THANH', packageVersionId }
    const context = { row: { original: appointment } } as CellContext<Appointment, unknown>
    render(actionColumn.cell(context))

    const link = screen.queryByRole('link', { name: 'Xem tiến trình gói' })
    expect(link?.getAttribute('href') ?? null).toBe(visible ? '/d8pkg/progress?appointmentId=1' : null)
  })
})
