/**
 * MEDICAL-WORKFLOW-1: nút "Đổi bác sĩ" chỉ hiện đúng vai trò/trạng thái; phiếu từ lịch hẹn không đổi (D8). Không mở danh
 * sách bác sĩ khi chưa bấm. Mock API danh sách bác sĩ; server vẫn là hàng rào (MedicalWorkflowHttpTest).
 */
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import type { MedicalRecordStatus } from '../types'
import { ReassignDoctorDialog } from './reassign-doctor-dialog'

const h = vi.hoisted(() => ({ fetchAllDoctors: vi.fn() }))
vi.mock('@/features/admin-doctors/api/doctors', () => ({ fetchAllDoctors: h.fetchAllDoctors }))

function show(role: string | undefined, status: MedicalRecordStatus, appointmentLinked = false) {
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ReassignDoctorDialog
        recordId='1003'
        status={status}
        currentDoctorId={40}
        currentDoctorName='BS 40'
        appointmentLinked={appointmentLinked}
        role={role}
      />
    </QueryClientProvider>
  )
  return screen.queryByRole('button', { name: /Đổi bác sĩ/ }) !== null
}

describe('ReassignDoctorDialog', () => {
  it.each([
    ['LE_TAN', 'CHO_KHAM', false, true],
    ['LE_TAN', 'DANG_KHAM', false, false],
    ['ADMIN', 'DANG_KHAM', false, true],
    ['ADMIN', 'CHO_XET_NGHIEM', false, true],
    ['ADMIN', 'HOAN_THANH', false, false],
    ['ADMIN', 'HUY', false, false],
    ['LE_TAN', 'CHO_KHAM', true, false],
    ['ADMIN', 'DANG_KHAM', true, false],
    ['BAC_SI', 'CHO_KHAM', false, false],
    [undefined, 'CHO_KHAM', false, false],
  ] as const)('%s / %s / lịch hẹn=%s → hiện=%s', (role, status, linked, expected) => {
    expect(show(role, status, linked)).toBe(expected)
    expect(h.fetchAllDoctors).not.toHaveBeenCalled()
  })
})
