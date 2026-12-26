import type { ReactNode } from 'react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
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
    del: vi.fn(),
}))
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

// Giữ nguyên Dialog/Form/Zod/DoctorImageUpload thật; chỉ đơn giản hóa Radix Select & Popover/Calendar để chọn trong jsdom
vi.mock('@/components/ui/select', () => ({
    Select: ({ value, defaultValue, onValueChange, children }: {
        value?: string
        defaultValue?: string
        onValueChange?: (v: string) => void
        children: ReactNode
    }) => (
        <select
            value={value ?? defaultValue ?? ''}
            onChange={(e) => onValueChange?.(e.target.value)}
        >
            <option value=''>--</option>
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

vi.mock('@/components/ui/popover', () => ({
    Popover: ({ children }: { children: ReactNode }) => <div>{children}</div>,
    PopoverTrigger: ({ children }: { children: ReactNode }) => <>{children}</>,
    PopoverContent: ({ children }: { children: ReactNode }) => <div>{children}</div>,
}))

vi.mock('@/components/ui/calendar', () => ({
    Calendar: ({ onSelect }: { onSelect?: (d: Date) => void }) => (
        <button type='button' onClick={() => onSelect?.(new Date(1990, 4, 1))}>
            Chọn 01/05/1990
        </button>
    ),
}))

import { CreateDoctorDialog } from './create-doctor-dialog'
import { EditDoctorDialog } from './edit-doctor-dialog'
import type { DoctorDetail } from '../types'

const wrap = (ui: ReactNode) => (
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        {ui}
    </QueryClientProvider>
)

const DOCTOR_DETAIL: DoctorDetail = {
    id: 10,
    fullName: 'Bác Sĩ Cũ',
    phone: '0901234567',
    address: '123 Lê Lợi',
    birth: '1988-03-15',
    gender: 'NAM',
    degreeResponse: { degreeId: 1, degreeName: 'Bác sĩ', examinationFee: 100000 },
    exp: 8,
    position: 'BS. Bác Sĩ Cũ',
    departmentResponse: { id: 2, name: 'Khoa Nội' },
    examinationFee: 100000,
    available: true,
    roomNumber: '101',
    roomName: 'Phòng Nội',
    profileImage: 'http://localhost:5173/doctors/cu.jpg',
}

beforeEach(() => {
    mocks.get.mockReset()
    mocks.post.mockReset()
    mocks.put.mockReset()
    mocks.get.mockImplementation((url: string) => {
        if (url === '/degrees') {
            return Promise.resolve({ data: { data: [{ degreeId: 1, degreeName: 'Bác sĩ', examinationFee: 100000 }] } })
        }
        if (url === '/departments') {
            return Promise.resolve({ data: { data: [{ id: 2, name: 'Khoa Nội' }] } })
        }
        if (url === '/doctors/10') {
            return Promise.resolve({ data: { data: DOCTOR_DETAIL } })
        }
        throw new Error(`Unexpected GET ${url}`)
    })
})

describe('Doctor dialogs submit payload with profileImage', () => {
    it('CreateDoctorDialog gửi profileImage trong payload POST /doctors', async () => {
        mocks.post.mockResolvedValueOnce({ data: { data: { id: 99 } } })
        render(wrap(<CreateDoctorDialog open onOpenChange={vi.fn()} />))

        await waitFor(() => expect(screen.getAllByRole('option', { name: 'Khoa Nội' }).length).toBeGreaterThan(0))

        fireEvent.change(screen.getByPlaceholderText(/dán URL ảnh/i), {
            target: { value: 'http://localhost:5173/doctors/moi.jpg' },
        })
        fireEvent.change(screen.getByPlaceholderText('Nguyễn Văn A'), { target: { value: 'Nguyễn Văn Mới' } })
        fireEvent.change(screen.getByPlaceholderText('doctor@hospital.com'), { target: { value: 'moi@clinic.vn' } })
        fireEvent.change(screen.getByPlaceholderText('0901234567'), { target: { value: '0912345678' } })
        fireEvent.change(screen.getByPlaceholderText('123 Nguyễn Trãi, Quận 1, TP.HCM'), { target: { value: 'Hà Nội' } })
        fireEvent.click(screen.getByRole('button', { name: 'Chọn 01/05/1990' }))

        const selects = screen.getAllByRole('combobox')
        fireEvent.change(selects[1], { target: { value: '2' } }) // departmentId
        fireEvent.change(selects[2], { target: { value: '1' } }) // degreeId

        fireEvent.click(screen.getByRole('button', { name: 'Thêm bác sĩ' }))

        await waitFor(() => expect(mocks.post).toHaveBeenCalledWith('/doctors', expect.objectContaining({
            fullName: 'Nguyễn Văn Mới',
            profileImage: 'http://localhost:5173/doctors/moi.jpg',
        })))
    })

    it('EditDoctorDialog gửi profileImage mới và nút ✕ khôi phục ảnh đã lưu trước khi gửi PUT /doctors', async () => {
        mocks.put.mockResolvedValue({ data: { data: DOCTOR_DETAIL } })
        render(wrap(<EditDoctorDialog open onOpenChange={vi.fn()} doctor={DOCTOR_DETAIL} />))

        const urlInput = await screen.findByPlaceholderText(/dán URL ảnh/i)
        expect((urlInput as HTMLInputElement).value).toBe('http://localhost:5173/doctors/cu.jpg')
        expect(screen.queryByRole('button', { name: /Khôi phục ảnh đã lưu/i })).toBeNull()

        fireEvent.change(urlInput, { target: { value: 'http://localhost:5173/doctors/moi-sua.jpg' } })
        expect((urlInput as HTMLInputElement).value).toBe('http://localhost:5173/doctors/moi-sua.jpg')

        // Bấm ✕ → khôi phục ảnh đã lưu
        fireEvent.click(screen.getByRole('button', { name: /Khôi phục ảnh đã lưu/i }))
        expect((urlInput as HTMLInputElement).value).toBe('http://localhost:5173/doctors/cu.jpg')

        // Đổi sang ảnh mới rồi lưu → payload PUT /doctors mang profileImage mới
        fireEvent.change(urlInput, { target: { value: 'http://localhost:5173/doctors/moi-sua.jpg' } })
        fireEvent.click(screen.getByRole('button', { name: 'Cập nhật' }))

        await waitFor(() => expect(mocks.put).toHaveBeenCalledWith('/doctors', expect.objectContaining({
            id: 10,
            profileImage: 'http://localhost:5173/doctors/moi-sua.jpg',
        })))
    })
})
