import { beforeEach, describe, expect, it, vi } from 'vitest';
import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom';
import appointmentService from '../services/appointmentService';
import authService from '../services/authService';
import { AuthProvider, useAuth } from '../contexts/AuthContext';
import AppointmentSuccessPage from './AppointmentSuccessPage';

vi.mock('../services/appointmentService', () => ({
    default: { getAppointmentById: vi.fn(), sendEmailSuccess: vi.fn() },
}));
vi.mock('../services/authService', () => ({
    default: { getCurrentUser: vi.fn(), loginWithPassword: vi.fn(), logout: vi.fn() },
}));

beforeEach(() => {
    authService.getCurrentUser.mockReturnValue({ id: 1 });
});

const appointment = (overrides = {}) => ({
    id: 41,
    patientResponse: { fullName: 'Nguyen A' },
    doctorResponse: { id: 5, fullName: 'BS Năm', position: 'ThS' },
    healthPlanResponse: null,
    date: '2026-10-21',
    time: '07:30:00',
    status: 'DA_XAC_NHAN',
    totalAmount: 100000,
    symptoms: 'ho',
    ...overrides,
});

const deferred = () => {
    let resolve;
    let reject;
    const promise = new Promise((res, rej) => {
        resolve = res;
        reject = rej;
    });
    return { promise, resolve, reject };
};

let goTo;
let auth;
const NavigatorProbe = () => {
    goTo = useNavigate();
    auth = useAuth();
    return null;
};

const renderAt = (entry) => render(
    <AuthProvider>
        <MemoryRouter initialEntries={[entry]}>
            <NavigatorProbe />
            <Routes>
                <Route path="/dat-lich/thanh-cong/:id" element={<AppointmentSuccessPage />} />
                <Route path="/profile" element={<p>Trang hồ sơ</p>} />
            </Routes>
        </MemoryRouter>
    </AuthProvider>,
);

describe('AppointmentSuccessPage', () => {
    beforeEach(() => {
        appointmentService.getAppointmentById.mockResolvedValue({ data: appointment() });
    });

    it('shows nested DTO fields, Vietnamese date, time and the backend fee, without claiming payment', async () => {
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText('Đặt lịch thành công!')).toBeInTheDocument();
        expect(screen.getByText('Nguyen A')).toBeInTheDocument();
        expect(screen.getByText('BS Năm - ThS')).toBeInTheDocument();
        expect(screen.getByText('Thứ 4, 21/10/2026')).toBeInTheDocument();
        expect(screen.getByText('07:30')).toBeInTheDocument();
        expect(screen.getByText('100.000đ')).toBeInTheDocument();
        expect(screen.getByText('Đã xác nhận')).toBeInTheDocument();
        expect(screen.queryByText(/thanh toán/i)).toBeNull();
        expect(appointmentService.sendEmailSuccess).not.toHaveBeenCalled();
    });

    it('shows a 0 fee and maps HUY / KHONG_DEN without a success headline', async () => {
        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: appointment({ status: 'HUY', totalAmount: 0 }) });
        const first = renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText('Đã hủy')).toBeInTheDocument();
        expect(screen.getByText('0đ')).toBeInTheDocument();
        expect(screen.queryByText('Đặt lịch thành công!')).toBeNull();
        first.unmount();

        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: appointment({ status: 'KHONG_DEN' }) });
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText('Không đến')).toBeInTheDocument();
    });

    it('waits for GET before showing details even if history still contains an old POST snapshot', async () => {
        const fresh = deferred();
        appointmentService.getAppointmentById.mockReturnValueOnce(fresh.promise);
        renderAt({ pathname: '/dat-lich/thanh-cong/41', state: { appointment: appointment({ totalAmount: 120000 }) } });
        expect(screen.queryByText('120.000đ')).not.toBeInTheDocument();
        expect(screen.queryByText('Đã xác nhận')).not.toBeInTheDocument();
        expect(appointmentService.getAppointmentById).toHaveBeenCalledWith('41');

        await act(async () => fresh.resolve({ data: appointment({ status: 'HUY', totalAmount: 120000 }) }));
        expect(screen.getByText('Đã hủy')).toBeInTheDocument();
        expect(screen.queryByText('Đã xác nhận')).toBeNull();
        expect(screen.queryByText('Đặt lịch thành công!')).toBeNull();
        expect(screen.queryByRole('alert')).toBeNull();
        expect(appointmentService.sendEmailSuccess).not.toHaveBeenCalled();
    });

    it('ignores the history snapshot on network failure and lets the user retry', async () => {
        appointmentService.getAppointmentById.mockRejectedValueOnce(new Error('network'));
        renderAt({ pathname: '/dat-lich/thanh-cong/41', state: { appointment: appointment() } });
        const alert = await screen.findByRole('alert');
        expect(alert).toHaveTextContent('Chưa hiển thị được lịch hẹn');
        expect(screen.queryByText('Nguyen A')).not.toBeInTheDocument();

        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: appointment({ status: 'HOAN_THANH' }) });
        await userEvent.click(screen.getByRole('button', { name: /Thử tải lại/ }));
        expect(await screen.findByText('Đã tiếp nhận')).toBeInTheDocument();
        expect(screen.queryByRole('alert')).toBeNull();
        expect(appointmentService.getAppointmentById).toHaveBeenCalledTimes(2);
        expect(appointmentService.sendEmailSuccess).not.toHaveBeenCalled();
    });

    it('ignores navigation state for another id and loads by GET', async () => {
        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: appointment({ id: 42 }) });
        renderAt({ pathname: '/dat-lich/thanh-cong/42', state: { appointment: appointment() } });
        expect(await screen.findByText('#42')).toBeInTheDocument();
        expect(appointmentService.getAppointmentById).toHaveBeenCalledWith('42');
    });

    it('shows an error with retry instead of a fake success when GET fails', async () => {
        appointmentService.getAppointmentById.mockRejectedValueOnce(new Error('network'));
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText('Chưa hiển thị được lịch hẹn')).toBeInTheDocument();
        expect(screen.queryByText('Đặt lịch thành công!')).toBeNull();

        await userEvent.click(screen.getByRole('button', { name: /Thử tải lại/ }));
        expect(await screen.findByText('Đặt lịch thành công!')).toBeInTheDocument();
        expect(appointmentService.getAppointmentById).toHaveBeenCalledTimes(2);
    });

    it('treats an invalid detail payload as an error', async () => {
        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: { id: 999 } });
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText(/Dữ liệu lịch hẹn không hợp lệ/)).toBeInTheDocument();
    });

    it('shows a service appointment with arrival-time and pay-at-counter labels, without implying payment', async () => {
        const service = appointment({
            doctorResponse: null, healthPlanResponse: { id: 1, name: 'PKLT goi' }, time: '07:00:00', totalAmount: 150000,
        });
        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: service });
        renderAt({ pathname: '/dat-lich/thanh-cong/41', state: { appointment: service } });

        expect(await screen.findByText('Đặt lịch thành công!')).toBeInTheDocument();
        expect(screen.getByText('Dịch vụ')).toBeInTheDocument();
        expect(screen.getByText('PKLT goi')).toBeInTheDocument();
        expect(screen.getByText('Giờ đến tiếp nhận')).toBeInTheDocument();
        expect(screen.getByText('07:00')).toBeInTheDocument();
        expect(screen.getByText('Giá dịch vụ (thanh toán tại quầy)')).toBeInTheDocument();
        expect(screen.getByText('150.000đ')).toBeInTheDocument();
        expect(screen.queryByText('Bác sĩ')).toBeNull();
        expect(screen.queryByText(/Đã thanh toán|thanh toán thành công/i)).toBeNull();
        expect(appointmentService.sendEmailSuccess).not.toHaveBeenCalled();
    });

    it('refreshing a service appointment re-reads it by GET and shows the stored status and amount', async () => {
        const fresh = deferred();
        appointmentService.getAppointmentById.mockReturnValueOnce(fresh.promise);
        const snapshot = appointment({ doctorResponse: null, healthPlanResponse: { id: 1, name: 'PKLT goi' }, totalAmount: 150000 });
        renderAt({ pathname: '/dat-lich/thanh-cong/41', state: { appointment: snapshot } });
        expect(screen.queryByText('150.000đ')).not.toBeInTheDocument();

        await act(async () => fresh.resolve({ data: { ...snapshot, status: 'HUY', totalAmount: 0 } }));
        expect(appointmentService.getAppointmentById).toHaveBeenCalledWith('41');
        expect(screen.getByText('Đã hủy')).toBeInTheDocument();
        expect(screen.getByText('0đ')).toBeInTheDocument();
        expect(screen.queryByText('Đặt lịch thành công!')).toBeNull();
    });

    it('a doctor appointment keeps the doctor labels', async () => {
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText('Giờ khám')).toBeInTheDocument();
        expect(screen.getByText('Phí khám')).toBeInTheDocument();
        expect(screen.queryByText('Giờ đến tiếp nhận')).toBeNull();
    });

    it('ignores a late response for a previous id', async () => {
        const slow = deferred();
        appointmentService.getAppointmentById
            .mockReturnValueOnce(slow.promise)
            .mockResolvedValueOnce({ data: appointment({ id: 50, patientResponse: { fullName: 'Tran B' } }) });
        renderAt('/dat-lich/thanh-cong/41');
        await act(async () => goTo('/dat-lich/thanh-cong/50'));
        expect(await screen.findByText('Tran B')).toBeInTheDocument();
        await act(async () => slow.resolve({ data: appointment() }));
        expect(screen.getByText('Tran B')).toBeInTheDocument();
        expect(screen.queryByText('Nguyen A')).toBeNull();
        expect(screen.getByText('#50')).toBeInTheDocument();
    });
});

describe('APPOINTMENT-OWNER-PHONE: 404 khi mở lịch hẹn', () => {
    const notFound = () => Object.assign(new Error('Không tìm thấy lịch hẹn'), { name: 'ApiError', status: 404, code: 'APPT_404' });

    it('404 và không có dữ liệu: "Không tìm thấy lịch hẹn", không còn câu "có thể đã được tạo", không có nút tải lại', async () => {
        appointmentService.getAppointmentById.mockRejectedValueOnce(notFound());
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByRole('heading', { name: 'Không tìm thấy lịch hẹn' })).toBeInTheDocument();
        expect(screen.queryByText(/có thể đã được tạo/)).toBeNull();
        expect(screen.queryByText('Chưa hiển thị được lịch hẹn')).toBeNull();
        expect(screen.queryByRole('button', { name: /Thử tải lại/ })).toBeNull();
        expect(screen.queryByText('Đặt lịch thành công!')).toBeNull();
        expect(screen.getByRole('button', { name: /Xem hồ sơ/ })).toBeInTheDocument();
    });

    it('lỗi khác 404 (mạng, 500) giữ nguyên thông báo "Chưa hiển thị được lịch hẹn" kèm thử lại', async () => {
        appointmentService.getAppointmentById.mockRejectedValueOnce(Object.assign(new Error('x'), { status: 500 }));
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText('Chưa hiển thị được lịch hẹn')).toBeInTheDocument();
        expect(screen.getByRole('button', { name: /Thử tải lại/ })).toBeInTheDocument();
        expect(screen.queryByRole('heading', { name: 'Không tìm thấy lịch hẹn' })).toBeNull();
    });

    it('bỏ snapshot POST cũ khi GET trả 404', async () => {
        appointmentService.getAppointmentById.mockRejectedValueOnce(notFound());
        renderAt({ pathname: '/dat-lich/thanh-cong/41', state: { appointment: appointment() } });
        expect(await screen.findByRole('heading', { name: 'Không tìm thấy lịch hẹn' })).toBeInTheDocument();
        expect(screen.queryByText('Nguyen A')).not.toBeInTheDocument();
    });

    it('xóa chi tiết từ GET trước đó khi GET lại cùng ID trả 404', async () => {
        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: appointment() })
            .mockRejectedValueOnce(notFound());
        renderAt('/dat-lich/thanh-cong/41');
        expect(await screen.findByText('Nguyen A')).toBeInTheDocument();
        await act(async () => goTo('/dat-lich/thanh-cong/41'));
        expect(await screen.findByRole('heading', { name: 'Không tìm thấy lịch hẹn' })).toBeInTheDocument();
        expect(screen.queryByText('Nguyen A')).not.toBeInTheDocument();
    });

    it.each([2, 1])('Back sau khi A đăng xuất và tài khoản %i đăng nhập chỉ dùng GET của phiên mới', async (id) => {
        const next = deferred();
        appointmentService.getAppointmentById.mockResolvedValueOnce({ data: appointment() })
            .mockReturnValueOnce(next.promise);
        renderAt({ pathname: '/dat-lich/thanh-cong/41', state: { appointment: appointment() } });
        expect(await screen.findByText('Nguyen A')).toBeInTheDocument();
        await act(async () => goTo('/profile'));
        act(() => auth.logout());
        authService.loginWithPassword.mockResolvedValueOnce({ data: { userResponse: { id } } });
        await act(async () => auth.login('test-user', 'test-password'));
        await act(async () => goTo(-1));
        expect(screen.queryByText('Nguyen A')).not.toBeInTheDocument();
        expect(appointmentService.getAppointmentById).toHaveBeenCalledTimes(2);
        if (id === 1) {
            await act(async () => next.resolve({ data: appointment({ status: 'HUY' }) }));
            expect(await screen.findByText('Đã hủy')).toBeInTheDocument();
        } else {
            await act(async () => next.reject(notFound()));
            expect(await screen.findByRole('heading', { name: 'Không tìm thấy lịch hẹn' })).toBeInTheDocument();
            expect(screen.queryByText('Nguyen A')).not.toBeInTheDocument();
        }
    });
});
