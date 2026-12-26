// ACCOUNT-GUARD-1: DOM test form tự đổi mật khẩu (component thật; mock tại ranh giới authService và toast).
// Chính sách mật khẩu MỚI khớp backend: ≥ 15 ký tự, ≤ 72 byte, không trim; mật khẩu hiện tại không bị áp tối thiểu.
import { fireEvent, render, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { toast } from 'sonner';
import authService from '../../services/authService';
import ChangePasswordModal from './ChangePasswordModal';
import { PASSWORD_MAX_MESSAGE, PASSWORD_MIN_MESSAGE } from './passwordPolicy';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() } }));
vi.mock('../../services/authService', () => ({ default: { changePassword: vi.fn() } }));

function fill(container, { oldPassword, newPassword, confirmPassword = newPassword }) {
    const set = (name, value) =>
        fireEvent.change(container.querySelector(`input[name="${name}"]`), { target: { name, value } });
    set('oldPassword', oldPassword);
    set('newPassword', newPassword);
    set('confirmPassword', confirmPassword);
    fireEvent.submit(container.querySelector('form'));
}

beforeEach(() => {
    vi.mocked(toast.error).mockReset();
    vi.mocked(authService.changePassword).mockReset();
    localStorage.setItem('user', JSON.stringify({ id: 5 }));
});

describe('ChangePasswordModal: tự đổi mật khẩu', () => {
    it('mật khẩu mới 14 ký tự bị chặn với thông báo 15 ký tự, không gọi API', () => {
        const { container } = render(<ChangePasswordModal isOpen onClose={() => {}} />);
        fill(container, { oldPassword: 'abc123', newPassword: 'a'.repeat(14) });
        expect(toast.error).toHaveBeenCalledWith(PASSWORD_MIN_MESSAGE);
        expect(authService.changePassword).not.toHaveBeenCalled();
    });

    it('mật khẩu mới vượt 72 byte bị chặn, không gọi API', () => {
        const { container } = render(<ChangePasswordModal isOpen onClose={() => {}} />);
        fill(container, { oldPassword: 'abc123', newPassword: 'ệ'.repeat(25) });
        expect(toast.error).toHaveBeenCalledWith(PASSWORD_MAX_MESSAGE);
        expect(authService.changePassword).not.toHaveBeenCalled();
    });

    it('mật khẩu hiện tại ngắn (dữ liệu cũ) vẫn được chấp nhận; mật khẩu mới 15 ký tự gửi nguyên văn', async () => {
        vi.mocked(authService.changePassword).mockResolvedValue({});
        const { container } = render(<ChangePasswordModal isOpen onClose={() => {}} />);
        const newPassword = ' abcdefghijklm '; // 15 ký tự, có dấu cách đầu/cuối
        fill(container, { oldPassword: 'abc123', newPassword });
        await waitFor(() => expect(authService.changePassword).toHaveBeenCalledTimes(1));
        expect(authService.changePassword).toHaveBeenCalledWith(5, 'abc123', newPassword, newPassword);
        expect(toast.error).not.toHaveBeenCalled();
    });

    it('xác nhận không khớp bị chặn, không gọi API', () => {
        const { container } = render(<ChangePasswordModal isOpen onClose={() => {}} />);
        fill(container, { oldPassword: 'abc123', newPassword: 'b'.repeat(15), confirmPassword: 'c'.repeat(15) });
        expect(toast.error).toHaveBeenCalledWith('Mật khẩu xác nhận không khớp');
        expect(authService.changePassword).not.toHaveBeenCalled();
    });

    it('lỗi từ server (vd. mật khẩu hiện tại sai) được hiển thị', async () => {
        vi.mocked(authService.changePassword).mockRejectedValue(new Error('Mật khẩu hiện tại không đúng'));
        const { container } = render(<ChangePasswordModal isOpen onClose={() => {}} />);
        fill(container, { oldPassword: 'sai', newPassword: 'b'.repeat(15) });
        await waitFor(() => expect(toast.error).toHaveBeenCalledWith('Mật khẩu hiện tại không đúng'));
    });
});
