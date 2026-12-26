// Đặt lịch theo dịch vụ (14/11/2026): Khám theo dịch vụ và Xét nghiệm dùng danh mục /specialty-services (chỉ mục đang nhận đặt);
// Gói khám chuyển sang trang Gói Khám; nhãn không còn chú thích kỹ thuật trong ngoặc.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import appointmentService from '../../services/appointmentService';
import { ApiError } from '../../services/api';
import AppointmentForm from './AppointmentForm';

vi.mock('../../services/appointmentService', () => ({
    default: {
        getPatients: vi.fn(), getDepartments: vi.fn(), getDoctorsByDepartment: vi.fn(), getServices: vi.fn(), getSpecialtyServices: vi.fn(),
        getAvailableSchedules: vi.fn(), getInvalidTimesForService: vi.fn(), getServiceAvailability: vi.fn(), createAppointment: vi.fn(), sendEmailSuccess: vi.fn(),
    },
}));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() } }));
vi.mock('../Profile/AddFamilyMemberModal', () => ({ default: () => null }));
const navigateMock = vi.fn();
vi.mock('react-router-dom', async (importOriginal) => ({ ...(await importOriginal()), useNavigate: () => navigateMock }));

const svc = appointmentService;
const CATALOG = [
    { id: 8, code: 'KHAM_DINH_DUONG', name: 'Khám tư vấn dinh dưỡng', type: 'DICH_VU', price: 200000, roomNumber: 'A01', departmentName: 'Khám bệnh', salesOpen: true, version: 1 },
    { id: 3, code: 'PKLT-MW-DV01', name: 'Khám bệnh ban đầu', type: 'DICH_VU', price: 120000, roomNumber: 'B01', departmentName: 'Nội', salesOpen: false, version: 0 },
    { id: 5, code: 'XN_MAU_TQ', name: 'Xét nghiệm máu tổng quát (CBC)', type: 'XET_NGHIEM', price: 150000, roomNumber: '204A', departmentName: 'Xét nghiệm', salesOpen: true, version: 1 },
    { id: 12, code: 'XN_CREATININ', name: 'Xét nghiệm Creatinin máu', type: 'XET_NGHIEM', price: 80000, roomNumber: '204B', departmentName: 'Xét nghiệm', salesOpen: false, version: 0 },
];
const avail = (serviceId, date) => ({
    data: { serviceId, date, price: 200000, slotMinutes: 30, capacity: 5, groups: [{ shift: 'SANG', availableTimes: ['07:00:00', '07:30:00'] }] },
});

async function choose(user) {
    await screen.findByRole('option', { name: /Nguyen A/ });
    await user.selectOptions(screen.getByLabelText(/Chọn bệnh nhân/), '3');
    await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'DICH_VU_KHAM');
    await screen.findByRole('option', { name: /Khám tư vấn dinh dưỡng/ });
    await user.selectOptions(screen.getByLabelText(/Chọn dịch vụ khám/), '8');
    await user.click(screen.getByLabelText('Ngày khám'));
    await user.click(screen.getByRole('button', { name: 'Ngày mai - 21/10/2026' }));
}

beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-20T02:00:00Z'));
    svc.getPatients.mockResolvedValue({ data: [{ id: 3, fullName: 'Nguyen A', code: 'BN1', verified: true }] });
    svc.getDepartments.mockResolvedValue([]);
    svc.getSpecialtyServices.mockResolvedValue({ data: CATALOG });
    svc.getServiceAvailability.mockImplementation((id, date) => Promise.resolve(avail(id, date)));
    svc.createAppointment.mockResolvedValue({ data: { id: 41, status: 'DA_XAC_NHAN', totalAmount: 200000, date: '2026-10-21', time: '07:00:00', healthPlanResponse: { id: 8, name: 'Khám tư vấn dinh dưỡng' } } });
    svc.sendEmailSuccess.mockResolvedValue({});
});
afterEach(() => {
    vi.useRealTimers();
    vi.clearAllMocks();
    vi.unstubAllEnvs();
});

describe('Khám theo dịch vụ (không chọn bác sĩ)', () => {
    it('bốn loại khám đều chọn được, nhãn gọn không có chú thích trong ngoặc', async () => {
        vi.stubEnv('VITE_D8PKG_ENABLED', 'true');
        render(<MemoryRouter><AppointmentForm /></MemoryRouter>);
        await screen.findByRole('option', { name: /Nguyen A/ });
        for (const name of ['Khám chuyên khoa', 'Khám theo dịch vụ', 'Xét nghiệm', 'Gói khám']) {
            expect(screen.getByRole('option', { name })).not.toBeDisabled();
        }
        expect(screen.getByLabelText(/Chọn loại khám/).textContent).not.toMatch(/\(/);
        expect(screen.queryByTestId('service-booking-closed-hint')).toBeNull();
    });

    it('chọn Gói khám chuyển sang trang Gói Khám', async () => {
        vi.stubEnv('VITE_D8PKG_ENABLED', 'true');
        const user = userEvent.setup();
        render(<MemoryRouter><AppointmentForm /></MemoryRouter>);
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'DICH_VU');
        expect(navigateMock).toHaveBeenCalledWith('/goi-kham');
        expect(svc.getServices).not.toHaveBeenCalled();
    });

    it('danh mục lấy từ /specialty-services, chỉ hiện dịch vụ khám ĐANG nhận đặt', async () => {
        const user = userEvent.setup();
        render(<MemoryRouter><AppointmentForm /></MemoryRouter>);
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'DICH_VU_KHAM');
        expect(await screen.findByRole('option', { name: /Khám tư vấn dinh dưỡng — Khám bệnh$/ })).not.toBeDisabled();
        expect(screen.queryByRole('option', { name: /Khám bệnh ban đầu/ })).toBeNull(); // đang đóng: không hiện cho bệnh nhân
        expect(screen.queryByRole('option', { name: /Xét nghiệm máu/ })).toBeNull(); // xét nghiệm nằm ở loại riêng
        expect(svc.getSpecialtyServices).toHaveBeenCalled();
        expect(svc.getServices).not.toHaveBeenCalled();
        expect(screen.getByTestId('specialty-note')).toHaveTextContent('không cần chọn bác sĩ');
    });

    it('xem giờ qua service-availability rồi đặt lịch đúng payload dịch vụ', async () => {
        const user = userEvent.setup();
        render(<MemoryRouter><AppointmentForm /></MemoryRouter>);
        await choose(user);
        await waitFor(() => expect(svc.getServiceAvailability).toHaveBeenLastCalledWith(8, '2026-10-21'));
        expect(await screen.findByTestId('service-price-estimate')).toHaveTextContent('200.000đ');
        await user.click(screen.getByLabelText('Giờ hẹn'));
        await user.click(await screen.findByRole('button', { name: '07:30' }));
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        await user.click(await screen.findByRole('button', { name: /Xác nhận/ }));
        await waitFor(() => expect(svc.createAppointment).toHaveBeenCalledTimes(1));
        expect(svc.createAppointment).toHaveBeenCalledWith(expect.objectContaining({ patientId: 3, healthPlanId: 8, date: '2026-10-21', time: '07:30:00' }));
        expect(svc.createAppointment.mock.calls[0][0].doctorId).toBeUndefined();
    });

    it('xét nghiệm: chỉ hiện xét nghiệm đang nhận đặt, có hướng dẫn nhịn ăn, đặt lịch không chọn bác sĩ', async () => {
        const user = userEvent.setup();
        render(<MemoryRouter><AppointmentForm /></MemoryRouter>);
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.selectOptions(screen.getByLabelText(/Chọn bệnh nhân/), '3');
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'XET_NGHIEM');
        expect(await screen.findByRole('option', { name: 'Xét nghiệm máu tổng quát (CBC)' })).toBeInTheDocument();
        expect(screen.queryByRole('option', { name: /Creatinin/ })).toBeNull();
        expect(screen.queryByRole('option', { name: /dinh dưỡng/ })).toBeNull();
        expect(screen.getByTestId('lab-note')).toHaveTextContent('nhịn ăn ít nhất 8 giờ');
        await user.selectOptions(screen.getByLabelText(/Chọn xét nghiệm/), '5');
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: 'Ngày mai - 21/10/2026' }));
        await waitFor(() => expect(svc.getServiceAvailability).toHaveBeenLastCalledWith(5, '2026-10-21'));
        await user.click(screen.getByLabelText('Giờ hẹn'));
        await user.click(await screen.findByRole('button', { name: '07:00' }));
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        await user.click(await screen.findByRole('button', { name: /Xác nhận/ }));
        await waitFor(() => expect(svc.createAppointment).toHaveBeenCalledTimes(1));
        expect(svc.createAppointment).toHaveBeenCalledWith(expect.objectContaining({ patientId: 3, healthPlanId: 5, date: '2026-10-21', time: '07:00:00' }));
        expect(svc.createAppointment.mock.calls[0][0].doctorId).toBeUndefined();
        expect(svc.getServices).not.toHaveBeenCalled();
    });

    it('dịch vụ bị đóng bán lúc xem giờ: báo rõ lý do, không có giờ để đặt', async () => {
        svc.getServiceAvailability.mockRejectedValue(new ApiError('x', { kind: 'http', status: 409, code: 'APPT_409_SERVICE_NOT_ON_SALE' }));
        const user = userEvent.setup();
        render(<MemoryRouter><AppointmentForm /></MemoryRouter>);
        await choose(user);
        expect(await screen.findByTestId('service-slot-status')).toHaveTextContent('tạm ngừng nhận đặt lịch trực tuyến');
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });
});
