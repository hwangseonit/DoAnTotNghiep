import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'

const postMock = vi.hoisted(() => vi.fn())
vi.mock('@/lib/api-client', () => ({ post: postMock }))
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }))

import { toast } from 'sonner'
import { DoctorImageUpload } from './doctor-image-upload'

const fileInput = (container: HTMLElement) =>
    container.querySelector('input[type="file"]') as HTMLInputElement

describe('DoctorImageUpload', () => {
    it('hiển thị ảnh hiện có và dán URL trả về đúng giá trị (đã trim), rỗng → undefined', () => {
        const onChange = vi.fn()
        render(<DoctorImageUpload value='/doctors/a.jpg' onChange={onChange} />)
        expect(screen.getByAltText('Ảnh bác sĩ').getAttribute('src')).toBe('/doctors/a.jpg')
        const box = screen.getByPlaceholderText(/dán URL ảnh/i)
        fireEvent.change(box, { target: { value: '  http://127.0.0.1:5173/doctors/b.jpg ' } })
        expect(onChange).toHaveBeenLastCalledWith('http://127.0.0.1:5173/doctors/b.jpg')
        fireEvent.change(box, { target: { value: '' } })
        expect(onChange).toHaveBeenLastCalledWith(undefined)
    })

    it('upload thành công: gọi POST /files (multipart, type=doctors) và trả URL từ backend', async () => {
        postMock.mockResolvedValueOnce({ data: { data: 'https://files.example/phongkham/doctors/x.png' } })
        const onChange = vi.fn()
        const { container } = render(<DoctorImageUpload onChange={onChange} />)
        const file = new File(['x'], 'x.png', { type: 'image/png' })
        fireEvent.change(fileInput(container), { target: { files: [file] } })
        await waitFor(() => expect(onChange).toHaveBeenCalledWith('https://files.example/phongkham/doctors/x.png'))
        const [url, body] = postMock.mock.calls[0]
        expect(url).toBe('/files')
        expect((body as FormData).get('type')).toBe('doctors')
        expect((body as FormData).get('file')).toBe(file)
    })

    it('từ chối file sai định dạng hoặc quá 5MB, không gọi API', () => {
        postMock.mockClear()
        const onChange = vi.fn()
        const { container } = render(<DoctorImageUpload onChange={onChange} />)
        fireEvent.change(fileInput(container), {
            target: { files: [new File(['x'], 'x.gif', { type: 'image/gif' })] },
        })
        const big = new File(['x'], 'big.jpg', { type: 'image/jpeg' })
        Object.defineProperty(big, 'size', { value: 6 * 1024 * 1024 })
        fireEvent.change(fileInput(container), { target: { files: [big] } })
        expect(postMock).not.toHaveBeenCalled()
        expect(onChange).not.toHaveBeenCalled()
        expect(toast.error).toHaveBeenCalledTimes(2)
    })

    it('upload lỗi mạng: báo lỗi và không đổi giá trị', async () => {
        postMock.mockRejectedValueOnce(new Error('network'))
        const onChange = vi.fn()
        const { container } = render(<DoctorImageUpload onChange={onChange} />)
        fireEvent.change(fileInput(container), {
            target: { files: [new File(['x'], 'x.jpg', { type: 'image/jpeg' })] },
        })
        await waitFor(() => expect(toast.error).toHaveBeenCalledWith('Không thể upload ảnh'))
        expect(onChange).not.toHaveBeenCalled()
    })

    it('nút ✕ không hiện khi chưa sửa ảnh đã lưu; khi đổi hoặc xóa trắng sẽ hiện và khôi phục ảnh đã lưu', () => {
        const onChange = vi.fn()
        const saved = '/doctors/cu.jpg'
        const { rerender } = render(
            <DoctorImageUpload value={saved} savedValue={saved} onChange={onChange} />
        )
        expect(screen.queryByRole('button', { name: /Khôi phục ảnh đã lưu/i })).toBeNull()

        rerender(
            <DoctorImageUpload value='/doctors/moi.jpg' savedValue={saved} onChange={onChange} />
        )
        fireEvent.click(screen.getByRole('button', { name: /Khôi phục ảnh đã lưu/i }))
        expect(onChange).toHaveBeenLastCalledWith(saved)

        rerender(<DoctorImageUpload value={undefined} savedValue={saved} onChange={onChange} />)
        fireEvent.click(screen.getByRole('button', { name: /Khôi phục ảnh đã lưu/i }))
        expect(onChange).toHaveBeenLastCalledWith(saved)
    })
})
