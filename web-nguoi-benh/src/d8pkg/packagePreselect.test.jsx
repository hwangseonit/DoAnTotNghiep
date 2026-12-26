// CHATBOT-LIVE-FLOW-1: chatbot chuyển sang /goi-kham?goi=ID → trang chọn sẵn gói theo ID, nhưng trạng thái bán, giá và giờ
// trống luôn lấy lại từ backend (danh sách /packages và service-availability), không dùng số liệu mà chat đã hiển thị.
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const apiRequest = vi.fn();
const svc = { getPatients: vi.fn(), getServiceAvailability: vi.fn(), createAppointment: vi.fn() };
vi.mock('../services/api', () => ({ default: (...a) => apiRequest(...a), apiRequest: (...a) => apiRequest(...a), ApiError: class extends Error {} }));
vi.mock('../services/appointmentService', () => ({ default: svc }));
vi.mock('../components/Header', () => ({ default: () => <div>header</div> }));
vi.mock('../components/Footer', () => ({ default: () => <div>footer</div> }));

const PKG = (id, name, price, salesOpen) => ({
    id, code: `G${id}`, name, price, salesOpen, versionId: id * 10,
    steps: [{ id: id * 100, type: 'KHAM', name: 'Khám tổng quát', roomNumber: 'A02' }], components: [],
});
// giá/trạng thái của backend KHÁC với số liệu giả định mà chat từng hiển thị (giá 1 đ, đang mở)
const BACKEND_PACKAGES = [PKG(6, 'Gói cơ bản giả', 450000, true), PKG(9, 'Gói nhanh giả', 350000, false), PKG(10, 'Gói mở khác giả', 270000, true)];

const renderAt = async (url) => {
    const { default: Page } = await import('./PackageBookingPage');
    return render(<MemoryRouter initialEntries={[url]}><Page /></MemoryRouter>);
};

beforeEach(() => {
    localStorage.setItem('accessToken', 'x');
    apiRequest.mockImplementation(async (url) => (url === '/packages' ? { data: BACKEND_PACKAGES } : { data: [] }));
    svc.getPatients.mockResolvedValue({ data: [{ id: 1, fullName: 'Người khám giả' }] });
    svc.getServiceAvailability.mockResolvedValue({ data: { groups: [{ shift: 'SANG', availableTimes: ['08:00:00', '08:30:00'] }] } });
    svc.createAppointment.mockResolvedValue({ data: { id: 77 } });
});
afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
});

describe('Gói Khám: chọn sẵn từ chatbot (?goi=ID)', () => {
    it('chọn sẵn đúng gói sau khi tải lại danh sách từ backend; giá lấy từ backend; giờ trống tải theo ID gói', async () => {
        await renderAt('/goi-kham?goi=10&price=1&time=08:00&salesOpen=true');
        const detail = await screen.findByTestId('pk-detail');
        expect(detail.textContent).toContain('Gói mở khác giả');
        expect(detail.textContent).toContain('270.000');           // giá từ backend, không phải 1 đ trong URL
        expect(screen.getByTestId('pk-preselect-note').textContent).toContain('tải lại từ hệ thống');
        expect(apiRequest).toHaveBeenCalledWith('/packages', 'GET');
        await waitFor(() => expect(svc.getServiceAvailability).toHaveBeenCalled());
        expect(svc.getServiceAvailability.mock.calls[0][0]).toBe(10);   // theo ID gói được chọn sẵn
        // giờ trống tải từ backend, và CHƯA có giờ nào được chọn sẵn từ ngoài
        expect(screen.getByLabelText('Giờ đến').value).toBe('');
        expect(screen.queryByTestId('pk-summary')).toBeNull();
        expect(screen.getByRole('button', { name: 'Xác nhận đặt lịch' }).disabled).toBe(true);
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });

    it('không chọn sẵn cho tới khi danh sách gói tải xong (không dùng dữ liệu cũ)', async () => {
        let release;
        apiRequest.mockImplementation((url) => new Promise((res) => { release = () => res({ data: url === '/packages' ? BACKEND_PACKAGES : [] }); }));
        await renderAt('/goi-kham?goi=6');
        expect(screen.queryByTestId('pk-detail')).toBeNull();
        expect(svc.getServiceAvailability).not.toHaveBeenCalled();
        release();
        await screen.findByTestId('pk-detail');
    });

    it('gói đã đóng bán ở backend: hiện lý do, không có form đặt và không gọi giờ trống', async () => {
        await renderAt('/goi-kham?goi=9');
        const detail = await screen.findByTestId('pk-detail');
        expect(detail.textContent).toContain('tạm ngừng nhận đặt lịch');
        expect(screen.getByTestId('pk-preselect-note').textContent).toContain('tạm ngừng');
        expect(screen.queryByRole('button', { name: 'Xác nhận đặt lịch' })).toBeNull();
        expect(svc.getServiceAvailability).not.toHaveBeenCalled();
    });

    it('ID không còn trong danh sách: báo rõ và không chọn gói nào', async () => {
        await renderAt('/goi-kham?goi=999');
        const note = await screen.findByTestId('pk-preselect-note');
        expect(note.textContent).toContain('không còn trong danh sách');
        expect(screen.queryByTestId('pk-detail')).toBeNull();
    });

    it.each(['abc', '-5', '7.5', '', '6;drop'])('tham số goi không hợp lệ (%s): bỏ qua, không chọn sẵn', async (bad) => {
        await renderAt(`/goi-kham?goi=${encodeURIComponent(bad)}`);
        await screen.findByText('Gói cơ bản giả');
        expect(screen.queryByTestId('pk-preselect-note')).toBeNull();
        expect(screen.queryByTestId('pk-detail')).toBeNull();
    });

    it('không có ?goi: hành vi cũ, không chọn sẵn', async () => {
        await renderAt('/goi-kham');
        await screen.findByText('Gói cơ bản giả');
        expect(screen.queryByTestId('pk-detail')).toBeNull();
    });

    it('vẫn đặt được như cũ sau khi người dùng tự chọn giờ (hợp đồng POST không đổi)', async () => {
        await renderAt('/goi-kham?goi=6');
        await screen.findByTestId('pk-detail');
        await waitFor(() => expect(svc.getServiceAvailability).toHaveBeenCalled());
        fireEvent.click(screen.getByLabelText('Giờ đến'));
        fireEvent.click(await screen.findByText('08:30'));
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đặt lịch' }));
        await waitFor(() => expect(svc.createAppointment).toHaveBeenCalledTimes(1));
        const body = svc.createAppointment.mock.calls[0][0];
        expect(body.healthPlanId).toBe(6);
        expect(body.time).toBe('08:30:00');
        expect(Object.keys(body).sort()).toEqual(['date', 'healthPlanId', 'patientId', 'symptoms', 'time'].filter((k) => k in body).sort());
    });
});
