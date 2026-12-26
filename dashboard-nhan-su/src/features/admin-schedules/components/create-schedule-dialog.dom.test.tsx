import type { ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { AxiosError, AxiosHeaders } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
}))

vi.mock('@/lib/api-client', () => ({
    get: mocks.get,
    post: mocks.post,
    put: mocks.put,
}))
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

vi.mock('@tanstack/react-router', () => ({
    createFileRoute: () => (opts: unknown) => opts,
}))
vi.mock('@/components/layout/header', () => ({ Header: ({ children }: { children: ReactNode }) => <div>{children}</div> }))
vi.mock('@/components/layout/main', () => ({ Main: ({ children }: { children: ReactNode }) => <main>{children}</main> }))
vi.mock('@/components/search', () => ({ Search: () => null }))
vi.mock('@/components/theme-switch', () => ({ ThemeSwitch: () => null }))
vi.mock('@/components/chat-button', () => ({ ChatButton: () => null }))
vi.mock('@/components/config-drawer', () => ({ ConfigDrawer: () => null }))
vi.mock('@/components/profile-dropdown', () => ({ ProfileDropdown: () => null }))

// Đơn giản hóa Radix Select thành <select> để chọn trực tiếp trong jsdom; giữ nguyên toàn bộ logic form/dialog/React Query
vi.mock('@/components/ui/select', () => ({
    Select: ({ value, onValueChange, disabled, children }: {
        value?: string
        onValueChange?: (v: string) => void
        disabled?: boolean
        children: ReactNode
    }) => (
        <select
            disabled={disabled}
            value={value ?? ''}
            onChange={(e) => onValueChange?.(e.target.value)}
        >
            {children}
        </select>
    ),
    SelectTrigger: () => null,
    SelectValue: () => null,
    SelectContent: ({ children }: { children: ReactNode }) => <>{children}</>,
    SelectItem: ({ value, children }: { value: string; children: ReactNode }) => (
        <option value={value}>{children}</option>
    ),
}))

import { AdminDoctorSchedulesPage } from '@/routes/_authenticated/admin/doctor-schedules'
import { CreateScheduleDialog } from './create-schedule-dialog'
import type { DoctorBasic } from '../types'

const wrap = (ui: ReactNode) => (
    <QueryClientProvider
        client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
        {ui}
    </QueryClientProvider>
)

const DOCTORS = [
    { id: 1, fullName: 'Bác Sĩ Một', position: 'BS. Một', departmentId: 10, departmentName: 'Khoa Nội', available: true },
    { id: 2, fullName: 'Bác Sĩ Hai', position: 'ThS. Hai', departmentId: 10, departmentName: 'Khoa Nội', available: true },
]

function deferred<T>() {
    let resolve!: (value: T) => void
    let reject!: (reason?: unknown) => void
    const promise = new Promise<T>((res, rej) => {
        resolve = res
        reject = rej
    })
    return { promise, resolve, reject }
}

beforeEach(() => {
    mocks.get.mockReset()
    mocks.post.mockReset()
    mocks.put.mockReset()
})

describe('AdminDoctorSchedulesPage & CreateScheduleDialog', () => {
    it('nút Thêm ca gửi POST /schedules đúng bác sĩ đang chọn, thứ và giờ HH:mm, khóa nút khi gửi, rồi tải lại lịch của đúng bác sĩ', async () => {
        let scheduleFetchCountForDoctor2 = 0
        mocks.get.mockImplementation((url: string) => {
            if (url === '/schedules') return Promise.resolve({ data: { data: [] } })
            if (url === '/departments') {
                return Promise.resolve({ data: { data: [{ id: 10, name: 'Khoa Nội', code: 'NOI' }] } })
            }
            if (url === '/doctors') {
                return Promise.resolve({ data: { data: DOCTORS } })
            }
            if (url.startsWith('/schedules/leave/doctor/')) {
                return Promise.resolve({ data: { data: [] } })
            }
            if (url.startsWith('/schedules/available')) {
                if (url.includes('doctorId=2')) {
                    scheduleFetchCountForDoctor2 += 1
                    const refreshed = scheduleFetchCountForDoctor2 > 1
                    return Promise.resolve({
                        data: {
                            data: [
                                {
                                    date: '2026-11-18',
                                    dateName: 'WEDNESDAY',
                                    totalSlot: refreshed ? 1 : 0,
                                    doctors: refreshed
                                        ? [
                                              {
                                                  id: 2,
                                                  fullName: 'Bác Sĩ Hai',
                                                  position: 'ThS. Hai',
                                                  examinationFee: 200000,
                                                  available: true,
                                                  roomName: 'Phòng 202',
                                                  invalidTimes: [],
                                                  shift: 'CHIEU',
                                              },
                                          ]
                                        : [],
                                },
                            ],
                            message: 'ok',
                        },
                    })
                }
                return Promise.resolve({ data: { data: [], message: 'ok' } })
            }
            throw new Error(`Unexpected GET ${url}`)
        })

        render(wrap(<AdminDoctorSchedulesPage />))

        // Chọn Bác Sĩ Hai trong sidebar
        const doctorTwoItem = await screen.findByText('Bác Sĩ Hai')
        fireEvent.click(doctorTwoItem)

        await waitFor(() => expect(scheduleFetchCountForDoctor2).toBe(1))

        // Mở dialog Thêm ca
        fireEvent.click(screen.getByRole('button', { name: /Thêm ca/i }))
        expect(screen.getByRole('heading', { name: 'Thêm ca làm việc' })).toBeTruthy()
        expect(screen.getByText('ThS. Hai • Khoa Nội')).toBeTruthy()

        // Chọn thứ Tư (WEDNESDAY) và khung giờ 14:00 - 15:00
        const selects = screen.getAllByRole('combobox')
        const daySelect = selects.find((el) =>
            Array.from((el as HTMLSelectElement).options).some((o) => o.value === 'WEDNESDAY')
        )!
        const slotSelect = selects.find((el) =>
            Array.from((el as HTMLSelectElement).options).some((o) => o.value === '14:00-15:00')
        )!
        fireEvent.change(daySelect, { target: { value: 'WEDNESDAY' } })
        fireEvent.change(slotSelect, { target: { value: '14:00-15:00' } })

        const pendingPost = deferred<{ data: { data: unknown; message: string } }>()
        mocks.post.mockReturnValueOnce(pendingPost.promise)

        fireEvent.click(screen.getByRole('button', { name: 'Lưu ca' }))

        // Khóa nút khi đang gửi + gửi đúng payload HH:mm
        await waitFor(() => {
            expect((screen.getByRole('button', { name: /Đang lưu/i }) as HTMLButtonElement).disabled).toBe(true)
            expect((screen.getByRole('button', { name: 'Hủy' }) as HTMLButtonElement).disabled).toBe(true)
        })
        expect(mocks.post).toHaveBeenCalledTimes(1)
        expect(mocks.post).toHaveBeenCalledWith('/schedules', {
            doctorId: 2,
            day: 'WEDNESDAY',
            startTime: '14:00',
            endTime: '15:00',
        })

        // Hoàn tất POST → đóng dialog và tải lại lịch của đúng bác sĩ #2
        pendingPost.resolve({ data: { data: { id: 88 }, message: 'create schedule success' } })

        await waitFor(() => {
            expect(screen.queryByRole('heading', { name: 'Thêm ca làm việc' })).toBeNull()
            expect(scheduleFetchCountForDoctor2).toBe(2)
        })
        expect(await screen.findByText('Phòng: Phòng 202')).toBeTruthy()
    })

    it('khi API báo lỗi thì giữ nguyên dữ liệu form đã chọn và hiện thông báo lỗi rõ', async () => {
        const doctor: DoctorBasic = {
            id: 7,
            fullName: 'Bác Sĩ Bảy',
            position: 'BS. Bảy',
            departmentId: 1,
            departmentName: 'Khoa Ngoại',
            available: true,
        }
        const axiosErr = new AxiosError(
            'Request failed',
            '400',
            undefined,
            undefined,
            {
                status: 400,
                statusText: 'Bad Request',
                headers: new AxiosHeaders(),
                config: { headers: new AxiosHeaders() },
                data: { message: 'Khung giờ không hợp lệ (trùng ca)' },
            }
        )
        mocks.post.mockRejectedValueOnce(axiosErr)

        const onOpenChange = vi.fn()
        render(wrap(<CreateScheduleDialog open onOpenChange={onOpenChange} doctor={doctor} />))

        const selects = screen.getAllByRole('combobox')
        const daySelect = selects[0] as HTMLSelectElement
        const slotSelect = selects[1] as HTMLSelectElement
        fireEvent.change(daySelect, { target: { value: 'FRIDAY' } })
        fireEvent.change(slotSelect, { target: { value: '16:00-17:00' } })

        fireEvent.click(screen.getByRole('button', { name: 'Lưu ca' }))

        const alert = await screen.findByRole('alert')
        expect(alert.textContent).toBe('Khung giờ không hợp lệ (trùng ca)')
        expect(onOpenChange).not.toHaveBeenCalledWith(false)
        // Giữ nguyên thứ và giờ đã chọn sau khi lỗi
        expect(daySelect.value).toBe('FRIDAY')
        expect(slotSelect.value).toBe('16:00-17:00')

        // Gửi lại sau lỗi vẫn dùng đúng dữ liệu được giữ
        mocks.post.mockResolvedValueOnce({ data: { data: { id: 90 }, message: 'ok' } })
        fireEvent.click(screen.getByRole('button', { name: 'Lưu ca' }))
        await waitFor(() =>
            expect(mocks.post).toHaveBeenLastCalledWith('/schedules', {
                doctorId: 7,
                day: 'FRIDAY',
                startTime: '16:00',
                endTime: '17:00',
            })
        )
    })
})
