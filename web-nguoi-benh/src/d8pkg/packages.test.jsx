// Trang Gói Khám: luồng đặt dịch vụ hiện có (giờ khả dụng và chống trùng do máy chủ), không còn biểu ngữ kỹ thuật/mock/"Nháp".
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const apiRequest = vi.fn();
const svc = { getPatients: vi.fn(), getServiceAvailability: vi.fn(), createAppointment: vi.fn() };
vi.mock('../services/api', () => ({ default: (...a) => apiRequest(...a), apiRequest: (...a) => apiRequest(...a), ApiError: class extends Error {} }));
vi.mock('../services/appointmentService', () => ({ default: svc }));
vi.mock('../components/Header', () => ({ default: () => <div>header</div> }));
vi.mock('../components/Footer', () => ({ default: () => <div>footer</div> }));

const PACKAGES = [
    {
        id: 6, code: 'GOI_KSK_CB', name: 'Khám sức khỏe cơ bản', price: 450000, salesOpen: true, versionId: 1,
        steps: [
            { id: 1, type: 'TIEP_NHAN', name: 'Tiếp nhận, thu tiền', roomNumber: 'TN02' },
            { id: 2, type: 'XET_NGHIEM', name: 'Xét nghiệm đường huyết (Glucose)', roomNumber: 'XN01' },
            { id: 3, type: 'XET_NGHIEM', name: 'Xét nghiệm máu tổng quát (CBC)', roomNumber: '204A' },
            { id: 4, type: 'KHAM', name: 'Khám Nội tổng quát', roomNumber: '101A' },
        ],
        components: [{ name: 'Xét nghiệm đường huyết (Glucose)', roomNumber: 'XN01' }, { name: 'Xét nghiệm máu tổng quát (CBC)', roomNumber: '204A' }],
    },
    {
        id: 9, code: 'GOI_KHAM_NHANH', name: 'Khám sức khỏe nhanh', price: 350000, salesOpen: false, versionId: 2,
        steps: [{ id: 5, type: 'KHAM', name: 'Khám tổng quát', roomNumber: 'A02' }], components: [],
    },
];

const renderPage = async () => {
    const { default: Page } = await import('./PackageBookingPage');
    return render(<MemoryRouter><Page /></MemoryRouter>);
};

beforeEach(() => {
    localStorage.setItem('accessToken', 'x');
    apiRequest.mockImplementation(async (url) => (url === '/packages' ? { data: PACKAGES } : { data: [] }));
    svc.getPatients.mockResolvedValue({ data: [{ id: 1, fullName: 'Nguyễn Văn A' }] });
    svc.getServiceAvailability.mockResolvedValue({ data: { groups: [{ shift: 'SANG', availableTimes: ['08:00:00', '08:30:00'] }, { shift: 'CHIEU', availableTimes: ['13:00:00'] }] } });
    svc.createAppointment.mockResolvedValue({ data: { id: 77 } });
});
afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
});

describe('Gói Khám (bệnh nhân)', () => {
    it('không còn biểu ngữ LOCAL-RELEASE, URL backend, dòng dữ liệu thật/API thiếu/mock và nhãn "Nháp"', async () => {
        const { container } = await renderPage();
        await screen.findByText('Khám sức khỏe cơ bản');
        const text = container.textContent;
        for (const banned of ['LOCAL-RELEASE', 'local-release', 'Nháp', 'dữ liệu thật', 'DỮ LIỆU GIẢ', 'chưa có API', 'mock', '127.0.0.1', 'localhost', 'ma trận quyền']) {
            expect(text, banned).not.toContain(banned);
        }
    });

    it('thẻ gói theo mẫu: ảnh, nhãn trạng thái, giá; gói đóng bán không đặt được và nói rõ lý do', async () => {
        await renderPage();
        const open = (await screen.findByText('Khám sức khỏe cơ bản')).closest('article');
        expect(within(open).getByText('Đang nhận đặt lịch')).toBeInTheDocument();
        expect(within(open).getByText('450.000 đ')).toBeInTheDocument();
        expect(within(open).getByRole('img')).toBeInTheDocument();
        const closed = screen.getByText('Khám sức khỏe nhanh').closest('article');
        expect(within(closed).getByText('Tạm ngừng nhận đặt lịch')).toBeInTheDocument();
        expect(within(closed).getByRole('button', { name: 'Chưa nhận đặt lịch' })).toBeDisabled();
    });

    it('chi tiết gói bám cấu hình thật: lượt khám, từng xét nghiệm, quy trình, cách tính phí, mục chờ xác nhận', async () => {
        await renderPage();
        fireEvent.click(within((await screen.findByText('Khám sức khỏe cơ bản')).closest('article')).getByRole('button', { name: 'Đặt lịch' }));
        const detail = await screen.findByTestId('pk-detail');
        expect(detail).toHaveTextContent('lượt khám Nội tổng quát với bác sĩ');
        expect(detail).toHaveTextContent('Xét nghiệm đường huyết (Glucose) (phòng XN01)');
        expect(detail).toHaveTextContent('Xét nghiệm máu tổng quát (CBC) (phòng 204A)');
        expect(detail).toHaveTextContent('Phí gói 450.000 đ đã gồm lượt khám');
        expect(detail).toHaveTextContent('thanh toán tại quầy');
        // Hướng dẫn chuẩn bị (nội dung mẫu được người dùng chấp nhận 14/11/2026)
        expect(detail).toHaveTextContent('nhịn ăn ít nhất 8 giờ');
        // Không còn chữ nội bộ (phiếu, hóa đơn, bộ phận phụ trách) trong phần hướng dẫn cho bệnh nhân
        expect(detail).not.toHaveTextContent(/tạo một phiếu khám|bộ phận phụ trách|đang xác nhận/);
    });

    it('đặt lịch: giờ khả dụng lấy từ service-availability, gửi đúng hồ sơ/gói/ngày/giờ', async () => {
        await renderPage();
        fireEvent.click(within((await screen.findByText('Khám sức khỏe cơ bản')).closest('article')).getByRole('button', { name: 'Đặt lịch' }));
        await waitFor(() => expect(screen.getByLabelText('Giờ đến')).not.toBeDisabled());
        expect(svc.getServiceAvailability).toHaveBeenCalledWith(6, expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/));
        fireEvent.click(screen.getByLabelText('Giờ đến'));
        fireEvent.click(await screen.findByRole('button', { name: '08:30' }));
        expect(screen.getByLabelText('Giờ đến')).toHaveValue('08:30');
        expect(await screen.findByTestId('pk-summary')).toHaveTextContent('08:30');
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đặt lịch' }));
        await waitFor(() => expect(svc.createAppointment).toHaveBeenCalledTimes(1));
        expect(svc.createAppointment).toHaveBeenCalledWith(expect.objectContaining({ patientId: 1, healthPlanId: 6, time: '08:30:00' }));
        expect(await screen.findByTestId('pk-booked')).toHaveTextContent('Đặt lịch thành công');
    });

    it('ngày và giờ là ô bấm để mở cửa sổ chọn như trang Đặt lịch: giờ chia theo buổi, đổi ngày thì chọn lại giờ', async () => {
        await renderPage();
        fireEvent.click(within((await screen.findByText('Khám sức khỏe cơ bản')).closest('article')).getByRole('button', { name: 'Đặt lịch' }));
        const timeInput = await screen.findByLabelText('Giờ đến');
        expect(timeInput).toHaveAttribute('readonly');
        expect(screen.getByLabelText('Ngày khám')).toHaveAttribute('readonly');
        // chưa bấm: không còn dãy nút giờ nằm sẵn trong form
        expect(screen.queryByRole('button', { name: '08:30' })).toBeNull();

        await waitFor(() => expect(timeInput).not.toBeDisabled());
        fireEvent.click(timeInput);
        const dialogTitle = await screen.findByText('Chọn giờ đến');
        const modal = dialogTitle.closest('.time-picker-modal');
        expect(within(modal).getByRole('tab', { name: /Buổi sáng/ })).toBeInTheDocument();
        expect(within(modal).getByRole('tab', { name: /Buổi chiều/ })).toBeInTheDocument();
        expect(within(modal).getByRole('button', { name: '08:00' })).toBeInTheDocument();
        fireEvent.click(within(modal).getByRole('tab', { name: /Buổi chiều/ }));
        fireEvent.click(within(modal).getByRole('button', { name: '13:00' }));
        expect(screen.queryByText('Chọn giờ đến')).toBeNull();
        expect(timeInput).toHaveValue('13:00');

        // đổi ngày bằng cửa sổ chọn ngày: giờ đã chọn bị xóa, giờ khả dụng tải lại theo ngày mới
        const before = svc.getServiceAvailability.mock.calls.length;
        fireEvent.click(screen.getByLabelText('Ngày khám'));
        const dateModal = (await screen.findByText('Chọn ngày khám')).closest('.time-picker-modal');
        const options = within(dateModal).getAllByRole('button').filter((b) => b.classList.contains('date-option-btn'));
        expect(options).toHaveLength(8);
        fireEvent.click(options[3]);
        await waitFor(() => expect(svc.getServiceAvailability.mock.calls.length).toBeGreaterThan(before));
        await waitFor(() => expect(screen.getByLabelText('Giờ đến')).toHaveValue(''));
    });

    it('ngày hết chỗ: ô giờ báo rõ và cửa sổ chọn giờ nói không còn giờ trống', async () => {
        svc.getServiceAvailability.mockResolvedValue({ data: { groups: [] } });
        await renderPage();
        fireEvent.click(within((await screen.findByText('Khám sức khỏe cơ bản')).closest('article')).getByRole('button', { name: 'Đặt lịch' }));
        expect(await screen.findByTestId('pk-no-times')).toHaveTextContent('hết chỗ');
        fireEvent.click(screen.getByLabelText('Giờ đến'));
        expect(await screen.findByRole('status')).toHaveTextContent('hết chỗ');
        expect(screen.queryByRole('button', { name: 'Xác nhận đặt lịch' })).toBeDisabled();
    });

    it('lỗi từ máy chủ được giải thích và nêu việc cần làm tiếp', async () => {
        svc.createAppointment.mockRejectedValue(Object.assign(new Error('x'), { code: 'APPT_409_SERVICE_FULL', status: 409 }));
        await renderPage();
        fireEvent.click(within((await screen.findByText('Khám sức khỏe cơ bản')).closest('article')).getByRole('button', { name: 'Đặt lịch' }));
        await waitFor(() => expect(screen.getByLabelText('Giờ đến')).not.toBeDisabled());
        fireEvent.click(screen.getByLabelText('Giờ đến'));
        fireEvent.click(await screen.findByRole('button', { name: '08:00' }));
        fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đặt lịch' }));
        expect(await screen.findByTestId('pk-error')).toHaveTextContent('đã đủ chỗ. Vui lòng chọn một giờ khác');
    });

    it('chưa đăng nhập: xem được gói, được mời đăng nhập để đặt', async () => {
        localStorage.clear();
        await renderPage();
        fireEvent.click(within((await screen.findByText('Khám sức khỏe cơ bản')).closest('article')).getByRole('button', { name: 'Đặt lịch' }));
        expect(await screen.findByTestId('pk-login')).toBeInTheDocument();
        expect(svc.getPatients).not.toHaveBeenCalled();
    });

    it('đủ 6 gói đã nạp: không còn khối "gói đang hoàn thiện"', async () => {
        await renderPage();
        await screen.findByText('Khám sức khỏe cơ bản');
        expect(screen.queryByTestId('pk-pending')).toBeNull();
        expect(screen.queryByText(/đang hoàn thiện/)).toBeNull();
    });

    it('thanh tìm kiếm như trang Dịch vụ y tế: tìm theo tên (không dấu), lọc loại, khoảng giá, đặt lại; không khớp thì báo rõ', async () => {
        await renderPage();
        await screen.findByText('Khám sức khỏe cơ bản');
        expect(screen.getAllByRole('article')).toHaveLength(2);

        fireEvent.change(screen.getByLabelText(/Tìm kiếm gói khám/), { target: { value: 'nhanh' } });
        expect(screen.getAllByRole('article')).toHaveLength(1);
        expect(screen.getByText('Khám sức khỏe nhanh')).toBeInTheDocument();
        expect(screen.getByText(/Tìm thấy/)).toHaveTextContent('1');

        fireEvent.change(screen.getByLabelText(/Tìm kiếm gói khám/), { target: { value: 'xyz-khong-co' } });
        expect(screen.queryAllByRole('article')).toHaveLength(0);
        expect(screen.getByTestId('pk-nomatch')).toBeInTheDocument();

        fireEvent.click(screen.getByRole('button', { name: /Đặt lại/ }));
        expect(screen.getAllByRole('article')).toHaveLength(2);

        fireEvent.change(screen.getByLabelText(/Khoảng giá/), { target: { value: 'under400' } });
        expect(screen.getAllByRole('article')).toHaveLength(1);
        expect(screen.getByText('Khám sức khỏe nhanh')).toBeInTheDocument();
        fireEvent.change(screen.getByLabelText(/Khoảng giá/), { target: { value: '400-700' } });
        expect(screen.getAllByRole('article')).toHaveLength(1);
        expect(screen.getByText('Khám sức khỏe cơ bản')).toBeInTheDocument();

        fireEvent.click(screen.getByRole('button', { name: /Đặt lại/ }));
        fireEvent.change(screen.getByLabelText(/Loại gói/), { target: { value: 'Khám nhanh' } });
        expect(screen.getAllByRole('article')).toHaveLength(1);
        expect(screen.getByText('Khám sức khỏe nhanh')).toBeInTheDocument();
    });

    it('thẻ gói dùng cùng lưới và lớp thẻ với trang Dịch vụ y tế; bấm cả thẻ mở chi tiết gói', async () => {
        const { container } = await renderPage();
        const card = (await screen.findByText('Khám sức khỏe cơ bản')).closest('article');
        expect(card.classList.contains('service-card-modern')).toBe(true);
        expect(container.querySelector('.row.gy-4 .col-lg-4 article')).not.toBeNull();
        expect(card.querySelector('.service-card-image img')).not.toBeNull();
        fireEvent.click(card);
        expect(await screen.findByTestId('pk-detail')).toBeInTheDocument();
    });

    it('nền xanh cuộn dùng chung lớp trang Dịch vụ y tế (services has-page-banner)', async () => {
        const { container } = await renderPage();
        await screen.findByText('Khám sức khỏe cơ bản');
        expect(container.querySelector('section.services.has-page-banner.pk-packages')).not.toBeNull();
        const here = path.dirname(fileURLToPath(import.meta.url));
        const css = fs.readFileSync(path.join(here, '../assets/css/main.css'), 'utf8');
        expect(css).toMatch(/\.services\.has-page-banner\s*\{[^}]*background-attachment:\s*fixed/);
    });
});

describe('Lịch gói của tôi', () => {
    it('hiện lịch, hủy được lịch đã xác nhận, không có biểu ngữ kỹ thuật', async () => {
        apiRequest.mockImplementation(async (url, method) => {
            if (url === '/appointments/packages') return { data: [{ id: 5, packageName: 'Khám sức khỏe cơ bản', patientName: 'Nguyễn Văn A', date: '2026-11-12', time: '08:00:00', status: 'DA_XAC_NHAN', lockedPrice: 450000 }] };
            if (method === 'POST') return { data: {} };
            return { data: [] };
        });
        const { default: Page } = await import('./MyPackageAppointmentsPage');
        const { container } = render(<MemoryRouter><Page /></MemoryRouter>);
        expect(await screen.findByText('Khám sức khỏe cơ bản')).toBeInTheDocument();
        expect(container.textContent).not.toMatch(/LOCAL-RELEASE|Nháp|mock|ma trận quyền/);
        fireEvent.click(screen.getByRole('button', { name: 'Hủy lịch' }));
        await waitFor(() => expect(apiRequest).toHaveBeenCalledWith('/appointments/5/cancel', 'POST', { reason: undefined }));
    });
});
