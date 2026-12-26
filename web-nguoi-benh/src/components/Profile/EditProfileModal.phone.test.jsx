// MEDICAL-WORKFLOW-1: bệnh nhân không tự đổi SĐT hồ sơ (căn cứ liên kết tài khoản). Component thật; mock tại ranh giới
// appointmentService và toast. Server vẫn là hàng rào (PATIENT_409_PHONE, PatientOwnershipHttpTest).
import { fireEvent, render, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import appointmentService from '../../services/appointmentService';
import EditProfileModal from './EditProfileModal';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock('../../services/appointmentService', () => ({ default: { updatePatient: vi.fn() } }));

const profile = { id: 100, phone: '0900000100', fullName: 'Chu ho so', email: 'a@pk-local.test' };

beforeEach(() => {
    vi.mocked(appointmentService.updatePatient).mockReset();
    vi.mocked(appointmentService.updatePatient).mockResolvedValue({});
});

describe('EditProfileModal: số điện thoại chỉ đọc', () => {
    it('ô SĐT chỉ đọc, có hướng dẫn liên hệ lễ tân', () => {
        const { container, getByText } = render(
            <EditProfileModal isOpen onClose={() => {}} profile={profile} onSuccess={() => {}} />
        );
        const phone = container.querySelector('input[name="phone"]');
        expect(phone).toHaveAttribute('readonly');
        expect(phone).toHaveValue('0900000100');
        expect(getByText(/liên hệ lễ tân/)).toBeInTheDocument();
    });

    it('gửi cập nhật luôn kèm SĐT hiện tại của hồ sơ, kể cả khi ô bị sửa bằng script', async () => {
        const { container } = render(
            <EditProfileModal isOpen onClose={() => {}} profile={profile} onSuccess={() => {}} />
        );
        fireEvent.change(container.querySelector('input[name="phone"]'), { target: { name: 'phone', value: '0999999999' } });
        fireEvent.change(container.querySelector('input[name="fullName"]'), { target: { name: 'fullName', value: 'Ten moi' } });
        fireEvent.submit(container.querySelector('form'));

        await waitFor(() => expect(appointmentService.updatePatient).toHaveBeenCalledTimes(1));
        const body = vi.mocked(appointmentService.updatePatient).mock.calls[0][0];
        expect(body.phone).toBe('0900000100');
        expect(body.fullName).toBe('Ten moi');
        expect(body.id).toBe(100);
    });

    it('hồ sơ chưa có SĐT gửi null (không tạo SĐT mới)', async () => {
        const { container } = render(
            <EditProfileModal isOpen onClose={() => {}} profile={{ ...profile, phone: null }} onSuccess={() => {}} />
        );
        fireEvent.submit(container.querySelector('form'));
        await waitFor(() => expect(appointmentService.updatePatient).toHaveBeenCalledTimes(1));
        expect(vi.mocked(appointmentService.updatePatient).mock.calls[0][0].phone).toBeNull();
    });
});
