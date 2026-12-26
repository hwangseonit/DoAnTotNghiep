import type { ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { AxiosError, AxiosHeaders } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn(), put: vi.fn(), del: vi.fn() }))
vi.mock('@/lib/api-client', () => api)
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))
// jsdom không tải ảnh để kích hoạt AvatarImage của Radix. Kiểm đường truyền src tới component ảnh.
vi.mock('@/features/schedules/components/schedule-doctor-avatar', () => ({
    ScheduleDoctorAvatar: ({ src }: { src?: string }) => <img src={src} alt='Ảnh bác sĩ' />,
}))

import { LeaveActions, type LeaveActionsProps } from './leave-actions'
import { AdminLeavesManagement } from './admin-leaves-management'
import { ScheduleChangeDialog, type WeeklyScheduleView } from './schedule-change-dialog'
import { ScheduleCalendar } from './schedule-calendar'
import { WeeklyScheduleManagement } from './weekly-schedule-management'
import { LeavesList } from '@/features/schedules/components/leaves-list'
import { inspectLeave, approveLeave, rejectLeave, suspendLeave, inspectSchedule, changeSchedule } from '../api/schedule-workflow'
import { useLeavesByDoctor } from '../hooks/use-schedules'
import { useScheduleWorkflow, useWeeklySchedules } from '../hooks/use-schedule-workflow'
import type { LeaveRequest } from '@/features/schedules/types'

const leave: LeaveRequest = {
    id: 41, doctorId: 5, doctorName: 'Bác sĩ thử',
    date: '2026-11-26', startTime: '12:00:00', endTime: '18:00:00',
    submitDate: '2026-11-21', reason: 'Hội thảo',
    leaveStatus: 'CHO_DUYET', userApprover: null, suspended: false,
}
const empty = { blocking: false, appointmentCount: 0, allocationCount: 0, items: [] }
const blocked = {
    blocking: true, appointmentCount: 1, allocationCount: 1,
    items: [
        { type: 'APPOINTMENT', id: 1203, date: '2026-11-26', startTime: '14:00:00', endTime: '14:30:00', serviceName: 'Khám Nội', patientCode: 'BN-THU', patientName: 'Người thử', patientPhone: null, resourceName: null, handler: 'LE_TAN' },
        { type: 'PACKAGE_ALLOCATION', id: 9811, date: '2026-11-26', startTime: '15:00:00', endTime: '15:30:00', serviceName: null, resourceName: 'Nhóm Nội', handler: 'ADMIN' },
    ],
}
const response = (data: unknown) => ({ data: { data } })
function serverError(message: string, impact?: unknown) {
    return new AxiosError(message, 'ERR_BAD_REQUEST', undefined, undefined, {
        data: { data: 'LEAVE_409_IMPACT', message, impact }, status: 409, statusText: 'Conflict', headers: new AxiosHeaders(),
        config: { headers: new AxiosHeaders() },
    })
}
function deferred() {
    let resolve!: (value: unknown) => void
    let reject!: (cause: unknown) => void
    const promise = new Promise((yes, no) => { resolve = yes; reject = no })
    return { promise, resolve, reject }
}
function wrap(children: ReactNode) {
    return <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })}>{children}</QueryClientProvider>
}
function actions(overrides: Partial<LeaveActionsProps> = {}) {
    return <LeaveActions
        leave={{ ...leave, pending: true }}
        permissions={{ canApprove: true, canReject: true, canHold: true }}
        onInspect={() => inspectLeave(41)}
        onApprove={() => approveLeave(41)}
        onReject={reason => rejectLeave(41, reason)}
        onHold={() => suspendLeave(41)}
        {...overrides}
    />
}
beforeEach(() => {
    Object.values(api).forEach(mock => mock.mockReset())
    api.get.mockResolvedValue(response(empty))
    api.post.mockResolvedValue(response({}))
    api.put.mockResolvedValue(response({}))
    api.del.mockResolvedValue(response(''))
})

describe('Đơn nghỉ và tạm ngừng nhận lịch', () => {
    it('giữ riêng Chờ duyệt/Tạm ngừng và đủ hai trạng thái cuối', () => {
        render(<AdminLeavesManagement
            leaves={[{ ...leave, id: 3, leaveStatus: 'TU_CHOI' }, { ...leave, id: 2, leaveStatus: 'DA_DUYET' }, leave]}
            isLoading={false}
            workflowFor={() => ({ bookingHeld: true, permissions: {} })}
        />)
        expect(screen.getByText('Chờ duyệt')).toBeTruthy()
        expect(screen.getByText('Đã duyệt')).toBeTruthy()
        expect(screen.getByText('Từ chối')).toBeTruthy()
    })

    it('từ chối sau tạm khóa gửi đúng ID/lý do, khóa gửi lặp, giữ nội dung khi lỗi', async () => {
        const pending = deferred()
        api.post.mockReturnValueOnce(pending.promise)
        render(actions({ leave: { ...leave, pending: true, bookingHeld: true } }))
        expect(screen.queryByRole('button', { name: 'Tạm ngừng nhận lịch' })).toBeNull()
        fireEvent.click(screen.getByRole('button', { name: 'Từ chối' }))
        const field = screen.getByLabelText('Lý do từ chối')
        expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(true)
        fireEvent.change(field, { target: { value: '  Chưa bố trí được người thay  ' } })
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }))
        expect((screen.getByRole('button', { name: 'Đang xử lý…' }) as HTMLButtonElement).disabled).toBe(true)
        expect((screen.getByRole('button', { name: 'Đóng' }) as HTMLButtonElement).disabled).toBe(true)
        expect(api.post).toHaveBeenCalledExactlyOnceWith('/schedules/leave/41/reject', { reason: 'Chưa bố trí được người thay' })
        pending.reject(serverError('Đơn vừa được thay đổi'))
        expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Đơn vừa được thay đổi')
        expect((field as HTMLTextAreaElement).value).toContain('Chưa bố trí')
    })

    it('duyệt bị chặn khi có lịch hẹn và phân bổ, có thể kiểm lại', async () => {
        api.get.mockResolvedValueOnce(response(blocked)).mockResolvedValueOnce(response(empty))
        render(actions())
        fireEvent.click(screen.getByRole('button', { name: 'Duyệt' }))
        expect(await screen.findByText('1203')).toBeTruthy()
        expect(screen.getByText('9811')).toBeTruthy()
        expect(screen.getByText(/Lễ tân liên hệ/)).toBeTruthy()
        expect(screen.getByText(/Admin xử lý phân bổ/)).toBeTruthy()
        expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(true)
        expect(api.post).not.toHaveBeenCalled()
        fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra lại ảnh hưởng' }))
        await waitFor(() => expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(false))
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }))
        await waitFor(() => expect(api.post).toHaveBeenCalledExactlyOnceWith('/schedules/leave/41/approve'))
    })

    it('lỗi đọc ảnh hưởng giữ nút duyệt khóa', async () => {
        api.get.mockRejectedValueOnce(new Error('Không đọc được ảnh hưởng'))
        render(actions())
        fireEvent.click(screen.getByRole('button', { name: 'Duyệt' }))
        expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Không đọc được ảnh hưởng')
        expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(true)
    })

    it('hiện ảnh hưởng mới khi backend từ chối dù tiền kiểm đã trống', async () => {
        api.post.mockRejectedValueOnce(serverError('Có lịch hẹn mới', blocked))
        render(actions())
        fireEvent.click(screen.getByRole('button', { name: 'Duyệt' }))
        await waitFor(() => expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(false))
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }))
        expect(await screen.findByText('1203')).toBeTruthy()
        expect(screen.getByText('Có lịch hẹn mới')).toBeTruthy()
        expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(true)
    })

    it('ẩn thao tác khi thiếu quyền hoặc đơn đã xử lý', () => {
        const ui = render(actions({ permissions: {} }))
        expect(screen.queryByRole('button', { name: 'Duyệt' })).toBeNull()
        expect(screen.queryByRole('button', { name: 'Từ chối' })).toBeNull()
        ui.rerender(actions({ leave: { ...leave, pending: false } }))
        expect(screen.queryByRole('button', { name: 'Duyệt' })).toBeNull()
    })

    it('quyền bị thu hồi khi dialog mở sẽ khóa xác nhận', async () => {
        const ui = render(actions())
        fireEvent.click(screen.getByRole('button', { name: 'Duyệt' }))
        await waitFor(() => expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(false))
        ui.rerender(actions({ permissions: { canApprove: false } }))
        expect((screen.getByRole('button', { name: 'Xác nhận' }) as HTMLButtonElement).disabled).toBe(true)
        expect(api.post).not.toHaveBeenCalled()
    })

    it('tạm khóa tải lại đơn và giờ sau thành công, vẫn từ chối được', async () => {
        let held = false
        let reads = 0
        api.get.mockImplementation((url: string) => {
            if (url.startsWith('/schedules/leave/doctor/')) { reads++; return Promise.resolve(response([{ ...leave, suspended: held }])) }
            return Promise.resolve(response(empty))
        })
        api.post.mockImplementation(() => { held = true; return Promise.resolve(response({})) })
        function Page() {
            const { data = [] } = useLeavesByDoctor(5)
            const commands = useScheduleWorkflow()
            return <AdminLeavesManagement leaves={data} isLoading={false}
                workflowFor={item => ({
                    bookingHeld: item.suspended,
                    permissions: { canHold: true, canReject: true },
                    onHold: () => commands.mutateAsync({ action: 'suspend', id: item.id }),
                    onReject: reason => commands.mutateAsync({ action: 'reject', id: item.id, reason }),
                })} />
        }
        render(wrap(<Page />))
        fireEvent.click(await screen.findByRole('button', { name: 'Tạm ngừng nhận lịch' }))
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }))
        await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
        expect(api.post).toHaveBeenCalledWith('/schedules/leave/41/suspend')
        expect(reads).toBeGreaterThan(1)
        expect(screen.getByText('Chờ duyệt')).toBeTruthy()
        expect(screen.getByText('Tạm ngừng nhận lịch')).toBeTruthy()
        expect(screen.getByRole('button', { name: 'Từ chối' })).toBeTruthy()
    })
})

describe('Đơn của bác sĩ', () => {
    it('đơn cùng ngày/lý do giữ riêng trạng thái; rút đúng một ID đã tạm khóa', async () => {
        const rows = [{ ...leave, suspended: true }, { ...leave, id: 42, leaveStatus: 'DA_DUYET' }, { ...leave, id: 43, leaveStatus: 'TU_CHOI' }]
        api.get.mockResolvedValue(response(rows))
        render(wrap(<LeavesList />))
        expect(await screen.findByText('Đã duyệt')).toBeTruthy()
        expect(screen.getByText('Từ chối')).toBeTruthy()
        expect(screen.queryByRole('button', { name: 'Sửa đơn' })).toBeNull()
        fireEvent.click(screen.getByRole('button', { name: 'Rút đơn' }))
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }))
        await waitFor(() => expect(api.del).toHaveBeenCalledExactlyOnceWith('/schedules/leave/41'))
    })

    it('sửa đơn gửi một buổi đúng hợp đồng, giữ form khi bị từ chối', async () => {
        api.get.mockResolvedValue(response([leave]))
        api.put.mockRejectedValueOnce(serverError('Đơn đang tạm khóa'))
        render(wrap(<LeavesList status='CHO_DUYET' />))
        fireEvent.click(await screen.findByRole('button', { name: 'Sửa đơn' }))
        fireEvent.change(screen.getByLabelText('Ngày nghỉ'), { target: { value: '2026-11-27' } })
        fireEvent.change(screen.getByLabelText('Buổi nghỉ'), { target: { value: 'TOI' } })
        fireEvent.change(screen.getByLabelText('Lý do nghỉ'), { target: { value: 'Lý do mới' } })
        fireEvent.click(screen.getByRole('button', { name: 'Lưu đơn' }))
        expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'Đơn đang tạm khóa')
        expect(api.put).toHaveBeenCalledExactlyOnceWith('/schedules/leave/41', { day: '2026-11-27', shifts: ['TOI'], reason: 'Lý do mới' })
        expect((screen.getByLabelText('Ngày nghỉ') as HTMLInputElement).value).toBe('2026-11-27')
        expect(api.get).toHaveBeenCalledWith('/schedules/leave/me', { params: { status: 'CHO_DUYET' } })
    })
})

describe('Ca tuần', () => {
    const schedule: WeeklyScheduleView = { id: 73, doctorId: 5, doctorName: 'Bác sĩ thử', day: 'MONDAY', startTime: '08:00:00', endTime: '09:00:00' }

    it('danh sách ca tuần sửa bằng ID ca, gửi HH:mm và tải lại sau thành công', async () => {
        let updated = false
        let reads = 0
        api.get.mockImplementation((url: string) => {
            if (url === '/schedules') {
                reads++
                return Promise.resolve(response([{ id: 73, doctor: { id: 5, fullName: 'Bác sĩ thử' }, day: 'MONDAY', startTime: updated ? '08:30:00' : '08:00:00', endTime: updated ? '09:30:00' : '09:00:00' }]))
            }
            return Promise.resolve(response(empty))
        })
        api.put.mockImplementation(() => { updated = true; return Promise.resolve(response({})) })
        function Page() {
            const { data = [] } = useWeeklySchedules(5)
            return <WeeklyScheduleManagement schedules={data} />
        }
        render(wrap(<Page />))
        fireEvent.click(await screen.findByRole('button', { name: 'Sửa ca 73' }))
        fireEvent.change(screen.getByLabelText('Giờ bắt đầu'), { target: { value: '08:30' } })
        fireEvent.change(screen.getByLabelText('Giờ kết thúc'), { target: { value: '09:30' } })
        fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra ảnh hưởng' }))
        await waitFor(() => expect((screen.getByRole('button', { name: 'Lưu thay đổi' }) as HTMLButtonElement).disabled).toBe(false))
        fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
        await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
        expect(api.get).toHaveBeenCalledWith('/schedules', { params: { doctorId: 5 } })
        expect(api.get).toHaveBeenCalledWith('/schedules/73/impact', { params: { day: 'MONDAY', startTime: '08:30', endTime: '09:30' } })
        expect(api.put).toHaveBeenCalledExactlyOnceWith('/schedules/73', { day: 'MONDAY', startTime: '08:30', endTime: '09:30' })
        expect(reads).toBeGreaterThan(1)
        expect(screen.getByText('08:30–09:30')).toBeTruthy()
    })

    it('sửa đúng ID ca, tiền kiểm lại khi đổi form và giữ lỗi kèm ảnh hưởng mới', async () => {
        api.put.mockRejectedValueOnce(serverError('Không thể thu hẹp ca', blocked))
        render(<ScheduleChangeDialog schedule={schedule} action='edit' onClose={vi.fn()}
            onInspect={change => inspectSchedule(schedule.id, change)} onConfirm={change => changeSchedule(schedule.id, change)} />)
        fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra ảnh hưởng' }))
        await screen.findByRole('status')
        fireEvent.change(screen.getByLabelText('Thứ trong tuần'), { target: { value: 'TUESDAY' } })
        expect((screen.getByRole('button', { name: 'Lưu thay đổi' }) as HTMLButtonElement).disabled).toBe(true)
        fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra ảnh hưởng' }))
        await waitFor(() => expect((screen.getByRole('button', { name: 'Lưu thay đổi' }) as HTMLButtonElement).disabled).toBe(false))
        fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
        expect(await screen.findByText('1203')).toBeTruthy()
        expect(api.put).toHaveBeenCalledExactlyOnceWith('/schedules/73', { day: 'TUESDAY', startTime: '08:00', endTime: '09:00' })
        expect((screen.getByLabelText('Thứ trong tuần') as HTMLSelectElement).value).toBe('TUESDAY')
    })

    it('xóa ca còn ảnh hưởng bị khóa, kiểm lại trống mới gửi DELETE', async () => {
        api.get.mockResolvedValueOnce(response(blocked)).mockResolvedValueOnce(response(empty))
        render(<ScheduleChangeDialog schedule={schedule} action='delete' onClose={vi.fn()}
            onInspect={() => inspectSchedule(73)} onConfirm={() => changeSchedule(73)} />)
        fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra ảnh hưởng' }))
        await screen.findByText('1203')
        expect((screen.getByRole('button', { name: 'Xác nhận xóa' }) as HTMLButtonElement).disabled).toBe(true)
        expect(api.del).not.toHaveBeenCalled()
        fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra ảnh hưởng' }))
        await waitFor(() => expect((screen.getByRole('button', { name: 'Xác nhận xóa' }) as HTMLButtonElement).disabled).toBe(false))
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận xóa' }))
        await waitFor(() => expect(api.del).toHaveBeenCalledExactlyOnceWith('/schedules/73'))
    })

    it('lịch đủ bảy ngày và giữ ảnh/bộ chuyển tuần', async () => {
        api.get.mockResolvedValue(response([{ id: 5, profileImage: 'https://example.test/doctor.jpg' }]))
        render(wrap(<ScheduleCalendar schedules={[{ date: '2026-11-26', dateName: 'THURSDAY', totalSlot: 1, doctors: [{ id: 5, fullName: 'Bác sĩ thử', position: 'BS', shift: 'SANG', available: true, roomName: '', invalidTimes: [], examinationFee: 1 }] }]} isLoading={false}
            weekStart={new Date(2026, 10, 23)} onPrevWeek={vi.fn()} onNextWeek={vi.fn()} onCurrentWeek={vi.fn()} />))
        expect(screen.getAllByRole('columnheader')).toHaveLength(8)
        expect(screen.getByText('23/11')).toBeTruthy()
        expect(screen.getByText('29/11')).toBeTruthy()
        expect(screen.getByRole('button', { name: 'Tuần hiện tại' })).toBeTruthy()
        await waitFor(() => expect(within(screen.getByRole('table')).getByRole('img').getAttribute('src')).toBe('https://example.test/doctor.jpg'))
    })
})
