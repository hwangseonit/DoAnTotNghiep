/**
 * ACCOUNT-GUARD-1: DOM test cho form tạo tài khoản và đặt lại mật khẩu của trang quản trị (component + zod + react-hook-form
 * thật). Mock tại ranh giới hook mutation (không gọi API). Chính sách khớp backend: ≥ 15 ký tự, ≤ 72 byte, không trim.
 */
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { PASSWORD_MAX_MESSAGE, PASSWORD_MIN_MESSAGE } from '../password-policy'
import { CreateUserDialog } from './create-user-dialog'
import { ResetPasswordDialog } from './reset-password-dialog'
import { EditUserDialog } from './edit-user-dialog'

const h = vi.hoisted(() => ({
    create: vi.fn(),
    reset: vi.fn(),
    update: vi.fn(),
    patient: { id: 5, name: 'Bệnh nhân', email: 'patient@pk-local.test', phone: '', role: 'BENH_NHAN' },
}))

vi.mock('../hooks/use-users-crud', () => ({
    useCreateUser: () => ({ mutate: h.create, isPending: false }),
    useResetUserPassword: () => ({ mutate: h.reset, isPending: false }),
    useUpdateUser: () => ({ mutate: h.update, isPending: false }),
    useUserDetail: () => ({
        data: h.patient,
        isLoading: false,
    }),
}))

const type = (placeholder: string, value: string) =>
    fireEvent.change(screen.getByPlaceholderText(placeholder), { target: { value } })

function fillCreate(password: string, confirm = password) {
    type('Nguyễn Văn A', 'Nhân Viên Giả')
    type('email@example.com', 'nv-gia@pk-local.test')
    type('0901234567', '0900000123')
    type('Nhập mật khẩu (tối thiểu 15 ký tự)', password)
    type('Nhập lại mật khẩu', confirm)
    fireEvent.click(screen.getByRole('button', { name: 'Thêm người dùng' }))
}

function fillReset(password: string, confirm = password) {
    type('Nhập mật khẩu mới (tối thiểu 15 ký tự)', password)
    type('Nhập lại mật khẩu', confirm)
    fireEvent.click(screen.getByRole('button', { name: 'Cập nhật mật khẩu' }))
}

beforeEach(() => {
    h.create.mockReset()
    h.reset.mockReset()
    h.update.mockReset()
})

it('cho nhập số mới của bệnh nhân nhưng giữ vai trò', async () => {
    render(<EditUserDialog open onOpenChange={() => {}} userId={5} />)
    expect(screen.getByLabelText('Số điện thoại').hasAttribute('readonly')).toBe(false)
    expect(screen.getByRole('combobox').hasAttribute('disabled')).toBe(true)
    type('Nguyễn Văn A', 'Tên mới')
    type('0901234567', '+84901234567')
    fireEvent.click(screen.getByRole('button', { name: 'Cập nhật' }))
    await waitFor(() => expect(h.update).toHaveBeenCalledTimes(1))
    expect(h.update.mock.calls[0][0]).toMatchObject({ name: 'Tên mới', phone: '+84901234567', role: 'BENH_NHAN' })
})

describe('Tạo tài khoản (quản trị)', () => {
    it('mật khẩu 14 ký tự bị chặn với thông báo 15 ký tự, không gửi', async () => {
        render(<CreateUserDialog open onOpenChange={() => {}} />)
        fillCreate('a'.repeat(14))
        expect(await screen.findByText(PASSWORD_MIN_MESSAGE)).toBeTruthy()
        expect(h.create).not.toHaveBeenCalled()
    })

    it('mật khẩu vượt 72 byte (ký tự có dấu) bị chặn, không gửi', async () => {
        render(<CreateUserDialog open onOpenChange={() => {}} />)
        fillCreate('ệ'.repeat(25)) // 25 ký tự, 75 byte
        expect(await screen.findByText(PASSWORD_MAX_MESSAGE)).toBeTruthy()
        expect(h.create).not.toHaveBeenCalled()
    })

    it('đủ 15 ký tự có dấu cách đầu/cuối: gửi nguyên văn, không trim, không gửi confirmPassword', async () => {
        render(<CreateUserDialog open onOpenChange={() => {}} />)
        const password = '  abcdefghijk  ' // 15 ký tự
        fillCreate(password)
        await waitFor(() => expect(h.create).toHaveBeenCalledTimes(1))
        const payload = h.create.mock.calls[0][0]
        expect(payload.password).toBe(password)
        expect(payload).not.toHaveProperty('confirmPassword')
        expect(payload.role).toBe('BENH_NHAN')
    })
})

describe('Đặt lại mật khẩu người khác (quản trị)', () => {
    it('mật khẩu 14 ký tự bị chặn, không gửi', async () => {
        render(<ResetPasswordDialog open onOpenChange={() => {}} userId={3} userName='Lễ tân Giả' />)
        fillReset('b'.repeat(14))
        expect(await screen.findByText(PASSWORD_MIN_MESSAGE)).toBeTruthy()
        expect(h.reset).not.toHaveBeenCalled()
    })

    it('xác nhận không khớp bị chặn, không gửi', async () => {
        render(<ResetPasswordDialog open onOpenChange={() => {}} userId={3} userName='Lễ tân Giả' />)
        fillReset('b'.repeat(15), 'c'.repeat(15))
        expect(await screen.findByText('Mật khẩu xác nhận không khớp')).toBeTruthy()
        expect(h.reset).not.toHaveBeenCalled()
    })

    it('đủ 15 ký tự: gửi đúng {id, password} theo hợp đồng hiện có', async () => {
        render(<ResetPasswordDialog open onOpenChange={() => {}} userId={3} userName='Lễ tân Giả' />)
        fillReset('b'.repeat(15))
        await waitFor(() => expect(h.reset).toHaveBeenCalledTimes(1))
        expect(h.reset.mock.calls[0][0]).toEqual({ id: 3, password: 'b'.repeat(15) })
    })
})
