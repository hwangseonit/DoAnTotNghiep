// Đặt lịch trực tuyến (cập nhật 14/11/2026, thay BOOKING-SYNC-1): khám chuyên khoa theo bác sĩ; khám theo dịch vụ và xét nghiệm lẻ theo
// danh mục đặt trực tuyến (mở theo từng mục); gói khám đặt ở trang Gói Khám. Nhánh "dịch vụ" chung cũ (cờ SERVICE_BOOKING_ONLINE) vẫn tắt.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import appointmentService from '../../services/appointmentService';
import AppointmentForm from './AppointmentForm';
import { SERVICE_BOOKING_ONLINE } from './serviceBooking';

vi.mock('../../services/appointmentService', () => ({
    default: {
        getPatients: vi.fn(),
        getDepartments: vi.fn(),
        getDoctorsByDepartment: vi.fn(),
        getServices: vi.fn(),
        getSpecialtyServices: vi.fn(),
        getAvailableSchedules: vi.fn(),
        getInvalidTimesForService: vi.fn(),
        getServiceAvailability: vi.fn(),
        createAppointment: vi.fn(),
        sendEmailSuccess: vi.fn(),
    },
}));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() } }));
vi.mock('../Profile/AddFamilyMemberModal', () => ({ default: () => null }));
const navigateMock = vi.fn();
vi.mock('react-router-dom', async (importOriginal) => {
    const actual = await importOriginal();
    return { ...actual, useNavigate: () => navigateMock };
});

const svc = appointmentService;
const CATALOG = [
    { id: 3, code: 'PKLT-MW-DV01', name: 'Khám bệnh ban đầu', type: 'DICH_VU', price: 120000, departmentName: 'Khám bệnh', salesOpen: true, version: 1 },
    { id: 5, code: 'XN_MAU_TQ', name: 'Xét nghiệm máu tổng quát (CBC)', type: 'XET_NGHIEM', price: 150000, departmentName: 'Xét nghiệm', salesOpen: true, version: 1 },
];

const renderAt = (state) => render(
    <MemoryRouter initialEntries={[{ pathname: '/dat-lich', state }]}>
        <AppointmentForm />
    </MemoryRouter>
);

beforeEach(() => {
    vi.clearAllMocks();
    vi.stubEnv('VITE_D8PKG_ENABLED', 'true');
    svc.getPatients.mockResolvedValue({ data: [{ id: 3, fullName: 'Nguyen A', code: 'BN1', verified: true }] });
    svc.getDepartments.mockResolvedValue([{ id: 1, name: 'Khoa Nội tổng quát' }]);
    svc.getDoctorsByDepartment.mockResolvedValue([]);
    svc.getServices.mockResolvedValue({ data: [] });
    svc.getSpecialtyServices.mockResolvedValue({ data: CATALOG });
});
afterEach(() => vi.unstubAllEnvs());

describe('Đặt lịch trực tuyến: bốn loại khám', () => {
    it('nhánh dịch vụ chung cũ vẫn tắt (khám theo dịch vụ và xét nghiệm đi danh mục đặt trực tuyến riêng)', () => {
        expect(SERVICE_BOOKING_ONLINE).toBe(false);
    });

    it('nhãn loại khám gọn, không có chú thích trong ngoặc, không còn dòng hướng dẫn "chưa mở"', async () => {
        renderAt(undefined);
        await screen.findByRole('option', { name: /Nguyen A/ });
        for (const name of ['Khám chuyên khoa', 'Khám theo dịch vụ', 'Xét nghiệm', 'Gói khám']) {
            expect(screen.getByRole('option', { name })).toBeEnabled();
        }
        expect(screen.queryByTestId('service-booking-closed-hint')).toBeNull();
        expect(screen.queryByText(/chỉ định của bác sĩ|chưa mở đặt trực tuyến/)).toBeNull();
    });

    it('chọn Gói khám chuyển sang trang Gói Khám, không tải danh mục dịch vụ', async () => {
        renderAt(undefined);
        await screen.findByRole('option', { name: /Nguyen A/ });
        const select = screen.getByLabelText(/Chọn loại khám/);
        fireEvent.change(select, { target: { value: 'DICH_VU' } });
        expect(navigateMock).toHaveBeenCalledWith('/goi-kham');
        expect(select).toHaveValue('');
        expect(svc.getServices).not.toHaveBeenCalled();
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });

    it('chọn khám chuyên khoa vẫn mở khoa → bác sĩ', async () => {
        renderAt(undefined);
        await screen.findByRole('option', { name: /Nguyen A/ });
        fireEvent.change(screen.getByLabelText(/Chọn loại khám/), { target: { value: 'CHUYEN_KHOA' } });
        expect(await screen.findByRole('option', { name: 'Khoa Nội tổng quát' })).toBeTruthy();
        expect(screen.getByLabelText(/Chọn chuyên khoa/)).toBeTruthy();
    });

    it('CTA khám theo khoa (appointmentType) mở sẵn nhánh chuyên khoa', async () => {
        renderAt({ appointmentType: 'CHUYEN_KHOA' });
        await waitFor(() => expect(screen.getByLabelText(/Chọn loại khám/)).toHaveValue('CHUYEN_KHOA'));
        expect(await screen.findByLabelText(/Chọn chuyên khoa/)).toBeTruthy();
        expect(svc.getServices).not.toHaveBeenCalled();
    });

    it.each([
        { service: { id: 5, code: 'XN_MAU_TQ', name: 'Xét nghiệm máu tổng quát (CBC)', type: 'XET_NGHIEM' }, type: 'XET_NGHIEM', label: /Chọn xét nghiệm/ },
        { service: { id: 3, code: 'PKLT-MW-DV01', name: 'Khám bệnh ban đầu', type: 'DICH_VU' }, type: 'DICH_VU_KHAM', label: /Chọn dịch vụ khám/ },
    ])('dịch vụ chọn sẵn từ trang chi tiết ($service.code) → mở đúng loại và chọn sẵn mục đang nhận đặt', async ({ service, type, label }) => {
        renderAt({ selectedService: service });
        await waitFor(() => expect(screen.getByLabelText(/Chọn loại khám/)).toHaveValue(type));
        await waitFor(() => expect(screen.getByLabelText(label)).toHaveValue(String(service.id)));
        expect(svc.getSpecialtyServices).toHaveBeenCalled();
        expect(svc.getServices).not.toHaveBeenCalled();
    });

    it('gói khám chọn sẵn (có phiên bản gói) → chuyển sang trang Gói Khám', async () => {
        renderAt({ selectedService: { id: 6, code: 'GOI_KSK_CB', name: 'Gói khám sức khỏe cơ bản', type: 'DICH_VU', versionId: 1 } });
        await waitFor(() => expect(navigateMock).toHaveBeenCalledWith('/goi-kham'));
        expect(svc.getServices).not.toHaveBeenCalled();
    });
});
