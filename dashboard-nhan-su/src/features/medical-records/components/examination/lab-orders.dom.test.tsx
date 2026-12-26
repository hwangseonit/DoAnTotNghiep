import { QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { AxiosError, type AxiosResponse } from 'axios'
import { toast } from 'sonner'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import apiClient from '@/lib/api-client'
import { queryClient } from '@/lib/query-client'
import type { MedicalRecordDetail } from '../../api/medical-records'
import { LabOrders } from './lab-orders'

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

const record: MedicalRecordDetail = {
  id: '10',
  code: 'PK10',
  patientId: 11,
  patientName: 'Fixture',
  patientPhone: null,
  patientAddress: null,
  patientGender: null,
  status: 'DANG_KHAM',
  date: '2026-11-07T08:00:00',
  doctorId: 12,
  appointmentLinked: false,
  healthPlanId: null,
  healthPlanName: null,
  contentVersion: null,
  symptoms: null,
  clinicalExamination: null,
  diagnosis: null,
  treatmentPlan: null,
  note: null,
  total: 0,
  paid: 0,
  invoiceDetailsResponse: [],
}

const duplicate = 'Phiếu khám đã có chỉ định cho dịch vụ này'
const originalAdapter = apiClient.defaults.adapter

beforeEach(() => {
  Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', { configurable: true, value: vi.fn() })
})

afterEach(() => {
  Reflect.deleteProperty(HTMLElement.prototype, 'scrollIntoView')
  queryClient.clear()
  apiClient.defaults.adapter = originalAdapter
  vi.clearAllMocks()
})

describe('adding a lab order', () => {
  it.each([
    { status: 409, code: 'LAB_409_DUPLICATE', message: duplicate, expected: duplicate },
    { status: 403, expected: 'Bạn không có quyền truy cập tài nguyên này.' },
    { status: 500, expected: 'Lỗi máy chủ: Vui lòng thử lại sau' },
    { status: 422, code: 'LAB_OTHER', message: 'Dịch vụ không hợp lệ', expected: 'Dịch vụ không hợp lệ' },
    { status: 409, expected: 'Không thể thêm chỉ định. Vui lòng thử lại.' },
    { status: null, expected: 'Lỗi kết nối mạng. Vui lòng kiểm tra kết nối Internet.' },
  ])('shows one toast for status $status ($expected)', async ({ status, code, message, expected }) => {
    const submit = vi.fn()
    let failure: AxiosError<{ data?: string; message?: string }> | undefined
    apiClient.defaults.adapter = async (config) => {
      const { method, url } = config
      if (method === 'get' && url === '/services') {
        return {
          config, status: 200, statusText: 'OK', headers: {},
          data: [{ id: 21, name: 'XN fixture', type: 'XET_NGHIEM', roomName: 'A' }],
        }
      }
      if (method !== 'post' || url !== '/lab-orders') throw new Error('Unexpected test request')
      submit(JSON.parse(config.data))
      const response: AxiosResponse<{ data?: string; message?: string }> | undefined = status === null ? undefined : {
        config, status, statusText: '', headers: {}, data: { data: code, message },
      }
      failure = new AxiosError(
        status === null ? 'Network Error' : `Request failed with status code ${status}`,
        undefined, config, {}, response
      )
      throw failure
    }

    render(<QueryClientProvider client={queryClient}><LabOrders medicalRecord={record} /></QueryClientProvider>)
    fireEvent.click(screen.getByRole('button', { name: 'Thêm chỉ định' }))
    fireEvent.keyDown(screen.getByRole('combobox'), { key: 'Enter' })
    fireEvent.click(await screen.findByRole('option', { name: 'XN fixture - A' }))
    fireEvent.click(screen.getByRole('button', { name: 'Thêm' }))

    await waitFor(() => expect(queryClient.getMutationCache().getAll()[0]?.state.status).toBe('error'))
    expect(submit.mock.calls).toEqual([[{ recordId: 10, healthPlanId: 21, diagnosis: null }]])
    expect(queryClient.getMutationCache().getAll()[0].state.error).toBe(failure)
    expect(failure?.response?.data?.data).toBe(code)
    expect(vi.mocked(toast.error).mock.calls).toEqual([[expected]])
    expect(toast.success).not.toHaveBeenCalled()
    expect(screen.getByRole('dialog')).toBeTruthy()
  })
})
