// APPOINTMENT-OWNER-PHONE: tab "Lịch sử đặt lịch" phân biệt lỗi 409 ACCOUNT_409_PATIENT_LINK (tài khoản chưa xác định được
// hồ sơ của chính mình) và lỗi tải khác với danh sách thực sự rỗng; trước đây mọi lỗi đều hiện "Chưa có lịch hẹn nào".
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../services/api';
import appointmentService from '../services/appointmentService';
import ProfilePage from './ProfilePage';

vi.mock('react-router-dom', () => ({ useNavigate: () => vi.fn() }));
// CHATBOT-HISTORY-FIX5: trang hồ sơ dùng chung luồng đăng xuất qua useAuth().logout
const authMocks = vi.hoisted(() => ({ logout: vi.fn() }));
vi.mock('../contexts/AuthContext', () => ({ useAuth: () => ({ logout: authMocks.logout }) }));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }));
vi.mock('../components/Header', () => ({ default: () => null }));
vi.mock('../components/Footer', () => ({ default: () => null }));
vi.mock('../components/DoctorName', () => ({ default: ({ name }) => <span>{name}</span> }));
vi.mock('../components/Auth/ChangePasswordModal', () => ({ default: () => null }));
vi.mock('../components/MedicalRecord/InvoiceModal', () => ({ default: () => null }));
vi.mock('../components/Profile/EditProfileModal', () => ({ default: () => null }));
vi.mock('../components/Profile/PatientLinkStatus', () => ({ default: () => null }));
vi.mock('../components/Profile/AddFamilyMemberModal', () => ({ default: () => null }));
vi.mock('../components/Profile/EditFamilyMemberModal', () => ({ default: () => null }));
vi.mock('../services/appointmentService', () => ({
    default: { getMyProfile: vi.fn(), getMyAppointments: vi.fn(), getMedicalRecords: vi.fn(), getPatients: vi.fn() },
}));

const EMPTY = 'Chưa có lịch hẹn nào';
const page = (content) => ({ data: { content, totalPages: 1, totalElements: content.length } });
const linkConflict = () => new ApiError('Cần đối soát liên kết Bản thân', {
    kind: 'http', status: 409, code: 'ACCOUNT_409_PATIENT_LINK', data: { data: 'ACCOUNT_409_PATIENT_LINK' },
});

const openHistory = async () => {
    render(<ProfilePage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Lịch sử đặt lịch' }));
};

beforeEach(() => {
    vi.clearAllMocks();
    vi.spyOn(console, 'error').mockImplementation(() => {});
    appointmentService.getMyProfile.mockResolvedValue({ data: { fullName: 'Người dùng Giả', email: 'a@b.c' } });
});

describe('Lịch sử đặt lịch — lỗi khác với danh sách rỗng', () => {
    it('409 liên kết hồ sơ: báo cần đối soát, không hiện "Chưa có lịch hẹn nào"', async () => {
        appointmentService.getMyAppointments.mockRejectedValue(linkConflict());
        await openHistory();
        const alert = await screen.findByTestId('appointments-link-error');
        expect(alert).toHaveAttribute('role', 'alert');
        expect(alert).toHaveTextContent('Chưa xác định được hồ sơ của tài khoản để hiển thị lịch hẹn.');
        expect(alert).toHaveTextContent('liên hệ lễ tân để đối soát hồ sơ');
        expect(screen.queryByText(EMPTY)).toBeNull();
        expect(screen.queryByTestId('appointments-load-error')).toBeNull();
    });

    it('409 khác mã hoặc lỗi máy chủ/mạng: báo không tải được và cho thử lại', async () => {
        appointmentService.getMyAppointments
            .mockRejectedValueOnce(new ApiError('Lỗi khác', { kind: 'http', status: 409, code: 'APPT_409_DOCTOR' }))
            .mockRejectedValueOnce(new ApiError('Không kết nối được', { kind: 'network' }))
            .mockResolvedValueOnce(page([]));
        await openHistory();
        expect(await screen.findByTestId('appointments-load-error')).toHaveTextContent('Không tải được lịch sử đặt lịch');
        expect(screen.queryByTestId('appointments-link-error')).toBeNull();
        expect(screen.queryByText(EMPTY)).toBeNull();

        fireEvent.click(screen.getByRole('button', { name: /Thử lại/ }));
        await waitFor(() => expect(appointmentService.getMyAppointments).toHaveBeenCalledTimes(2));
        expect(await screen.findByTestId('appointments-load-error')).toBeInTheDocument();

        fireEvent.click(screen.getByRole('button', { name: /Thử lại/ }));
        // lần thứ ba thành công và rỗng thật: lúc này mới hiện "Chưa có lịch hẹn nào"
        expect(await screen.findByText(EMPTY)).toBeInTheDocument();
        expect(screen.queryByRole('alert')).toBeNull();
    });

    it('danh sách thực sự rỗng: hiện "Chưa có lịch hẹn nào", không có cảnh báo', async () => {
        appointmentService.getMyAppointments.mockResolvedValue(page([]));
        await openHistory();
        expect(await screen.findByText(EMPTY)).toBeInTheDocument();
        expect(screen.queryByRole('alert')).toBeNull();
    });

    it('có lịch: hiện bảng như cũ', async () => {
        appointmentService.getMyAppointments.mockResolvedValue(page([{
            id: 9, status: 'DA_XAC_NHAN', date: '2026-11-10', time: '08:00:00', symptoms: '', invoiceCode: null,
            doctorResponse: { id: 1, fullName: 'Phạm Hoàng Nam' },
        }]));
        await openHistory();
        expect(await screen.findByText('#9')).toBeInTheDocument();
        expect(screen.queryByText(EMPTY)).toBeNull();
        expect(screen.queryByRole('alert')).toBeNull();
    });
});

it('CHATBOT-HISTORY-FIX5: nút Đăng xuất của trang hồ sơ gọi luồng đăng xuất dùng chung (useAuth().logout)', async () => {
    appointmentService.getMyAppointments.mockResolvedValue(page([]));
    const view = render(<ProfilePage />);
    await screen.findByRole('button', { name: 'Lịch sử đặt lịch' });
    fireEvent.click(view.container.querySelector('.menu-item.logout'));
    expect(authMocks.logout).toHaveBeenCalledTimes(1);
});
