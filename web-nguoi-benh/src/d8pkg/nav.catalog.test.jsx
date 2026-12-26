// D8-PKG web bệnh nhân: mục "Gói Khám" ở Header (desktop và mobile) chỉ khi bật tính năng; "Dịch vụ y tế" chỉ giới thiệu gói
// (không nút đặt, quy trình/phòng/giá từ API); trang Đội ngũ bác sĩ lấy đúng danh sách của API (không ghi cứng/lọc theo hậu tố).
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const h = vi.hoisted(() => ({ getServices: vi.fn(), getServiceDetail: vi.fn(), getDoctors: vi.fn(), getDegrees: vi.fn(), getDepartments: vi.fn() }));

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn(), warning: vi.fn() } }));
vi.mock('../services/appointmentService', () => ({
    default: { getServices: h.getServices, getServiceDetail: h.getServiceDetail, getDoctors: h.getDoctors, getDegrees: h.getDegrees, getDepartments: h.getDepartments },
}));
vi.mock('../contexts/AuthContext', () => ({ useAuth: () => ({ user: null, logout: vi.fn(), isAuthenticated: false }) }));
vi.mock('../components/Notification', () => ({ NotificationBell: () => null }));
vi.mock('../components/Chat', () => ({ ChatIcon: () => null }));

const here = path.dirname(fileURLToPath(import.meta.url));
const srcRoot = path.resolve(here, '..');

beforeEach(() => vi.clearAllMocks());
afterEach(() => vi.unstubAllEnvs());

async function renderHeader(flag) {
    vi.resetModules();
    vi.stubEnv('VITE_D8PKG_ENABLED', flag);
    const { default: Header } = await import('../components/Header');
    return render(
        <MemoryRouter initialEntries={['/']}>
            <Routes>
                <Route path="/" element={<Header />} />
                <Route path="/goi-kham" element={<p>trang-goi-kham</p>} />
            </Routes>
        </MemoryRouter>,
    );
}

describe('Header: mục "Gói Khám"', () => {
    it('tắt (mặc định / giá trị khác "true"): không có mục Gói Khám ở thanh điều hướng', async () => {
        for (const flag of ['', 'false', '1', 'TRUE']) {
            const view = await renderHeader(flag);
            expect(screen.queryByRole('link', { name: 'Gói Khám' }), flag).toBeNull();
            expect(screen.getByRole('link', { name: 'Dịch vụ y tế' })).toBeTruthy(); // các mục cũ không đổi
            view.unmount();
        }
    });

    it('bật: có mục "Gói Khám" → /goi-kham, đặt ngay sau "Dịch vụ y tế", các mục cũ giữ nguyên thứ tự', async () => {
        await renderHeader('true');
        const nav = document.getElementById('navmenu');
        const labels = within(nav).getAllByRole('link').map((a) => a.textContent.trim());
        expect(labels).toEqual(['Trang chủ', 'Giới thiệu', 'Dịch vụ y tế', 'Gói Khám', 'Đội ngũ Bác sĩ', 'Tin tức y tế', 'Liên hệ']);
        expect(within(nav).getByRole('link', { name: 'Gói Khám' }).getAttribute('href')).toBe('/goi-kham');
    });

    it('mobile: mở menu (mobile-nav-active) vẫn thấy mục Gói Khám; bấm vào thì đóng menu và điều hướng /goi-kham', async () => {
        await renderHeader('true');
        const nav = document.getElementById('navmenu');
        fireEvent.click(nav.querySelector('.mobile-nav-toggle'));
        expect(nav.classList.contains('mobile-nav-active')).toBe(true);
        fireEvent.click(within(nav).getByRole('link', { name: 'Gói Khám' }));
        expect(await screen.findByText('trang-goi-kham')).toBeTruthy();
    });

    it('mobile: bấm Gói Khám khi menu mở đóng menu (closeMobileNav)', async () => {
        vi.resetModules();
        vi.stubEnv('VITE_D8PKG_ENABLED', 'true');
        const { default: Header } = await import('../components/Header');
        render(
            <MemoryRouter initialEntries={['/']}>
                <Header />
            </MemoryRouter>,
        );
        const nav = document.getElementById('navmenu');
        fireEvent.click(nav.querySelector('.mobile-nav-toggle'));
        expect(nav.classList.contains('mobile-nav-active')).toBe(true);
        fireEvent.click(within(nav).getByRole('link', { name: 'Gói Khám' }));
        expect(nav.classList.contains('mobile-nav-active')).toBe(false);
    });
});

// ---------------------------------------------------------------- Dịch vụ y tế: chi tiết gói chỉ giới thiệu
const PACKAGE = {
    id: 3, code: 'KHAM_DINH_DUONG', name: 'Tư vấn dinh dưỡng', type: 'DICH_VU', price: 270000,
    description: 'Buổi tư vấn chế độ ăn uống.', roomName: 'Phòng khám tổng quát 01', roomNumber: 'A01',
    salesOpen: true, version: 2, versionId: 31, subPlans: [],
    steps: [
        { id: 303, order: 3, type: 'KHAM', name: 'Tư vấn dinh dưỡng', required: true, roomName: 'Phòng khám tổng quát 01', roomNumber: 'A01', offsetMinutes: 20, durationMinutes: 30 },
        { id: 301, order: 1, type: 'TIEP_NHAN', name: 'Tiếp nhận, thu tiền', required: true, roomName: 'Quầy tiếp nhận', roomNumber: 'TN02', offsetMinutes: 0, durationMinutes: 10 },
        { id: 302, order: 2, type: 'XET_NGHIEM', name: 'Xét nghiệm đường huyết (Glucose)', required: true, roomName: 'Phòng xét nghiệm đường huyết', roomNumber: 'XN01', offsetMinutes: 10, durationMinutes: 10 },
    ],
};

async function openService(service, flag) {
    vi.resetModules();
    vi.stubEnv('VITE_D8PKG_ENABLED', flag);
    vi.doMock('../components/Header', () => ({ default: () => null }));
    vi.doMock('../components/Footer', () => ({ default: () => null }));
    h.getServiceDetail.mockResolvedValueOnce({ data: service });
    const { default: ServiceDetailPage } = await import('../pages/ServiceDetailPage');
    return render(
        <MemoryRouter initialEntries={['/services/3']}>
            <Routes>
                <Route path="/services/:id" element={<ServiceDetailPage />} />
            </Routes>
        </MemoryRouter>,
    );
}
const region = (name) => screen.getByRole('region', { name });

describe('Dịch vụ y tế: chi tiết gói (14/11/2026: gói đang bán có nút sang trang Gói Khám)', () => {
    afterEach(() => vi.doUnmock('../components/Header'));

    it('gói đang bán (bật Gói Khám): đúng một nút "Xem và đặt gói khám"; hiện mô tả, giá, phòng, thành phần và quy trình theo thứ tự từ API', async () => {
        await openService(PACKAGE, 'true');
        await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
        expect(screen.getAllByRole('button').map((b) => b.textContent.trim())).toEqual(['Xem và đặt gói khám']);
        expect(screen.queryByRole('link', { name: /Đăng ký/ })).toBeNull();
        expect(screen.getByText('Buổi tư vấn chế độ ăn uống.')).toBeTruthy();
        expect(screen.getAllByText(/270.000 đ/).length).toBeGreaterThan(0); // giá ở cột thông tin và ở mục chi phí
        expect(screen.getByText('Phòng của gói:').parentElement).toHaveTextContent('Phòng khám tổng quát 01');
        // thành phần suy từ bước xét nghiệm của API khi subPlans trống
        expect(region('Dịch vụ bao gồm những gì')).toHaveTextContent('Xét nghiệm đường huyết (Glucose) — thực hiện tại Phòng xét nghiệm đường huyết');
        const steps = within(region('Quy trình khám của gói')).getAllByRole('listitem').map((li) => li.textContent);
        expect(steps).toHaveLength(3);
        expect(steps[0]).toMatch(/^Tiếp nhận, thu tiền — Quầy tiếp nhận.*thực hiện khoảng 10 phút/);
        expect(steps[1]).toMatch(/^Xét nghiệm đường huyết \(Glucose\).*sau giờ đến khoảng 10 phút/);
        expect(steps[2]).toMatch(/^Tư vấn dinh dưỡng — Phòng khám tổng quát 01.*thực hiện khoảng 30 phút/); // bước khám
    });

    it('bật Gói Khám: chỉ dẫn sang trang Gói Khám; gói tạm ngừng bán hiện đúng trạng thái và không có nút', async () => {
        const view = await openService(PACKAGE, 'true');
        await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
        expect(screen.getByText(/mục “Gói Khám” trên thanh menu/)).toBeTruthy();
        expect(screen.queryByText(/Chưa mở đặt trực tuyến/)).toBeNull();
        view.unmount();
        await openService({ ...PACKAGE, salesOpen: false }, 'true');
        expect(await screen.findByText(/tạm ngừng nhận đặt lịch trực tuyến/)).toBeTruthy();
        expect(screen.queryByRole('button')).toBeNull();
    });

    it('tắt Gói Khám: giữ nội dung cũ "Chưa mở đặt trực tuyến", vẫn không có nút và vẫn hiện quy trình từ API', async () => {
        await openService(PACKAGE, '');
        await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
        expect(screen.queryByRole('button')).toBeNull();
        expect(screen.getByText(/Chưa mở đặt trực tuyến/)).toBeTruthy();
        expect(screen.queryByText(/mục “Gói Khám”/)).toBeNull();
        expect(region('Quy trình khám của gói')).toBeTruthy();
    });

    it('gói không có steps (API cũ): không thêm mục quy trình, không bịa nội dung', async () => {
        await openService({ ...PACKAGE, steps: [] }, 'true');
        await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
        expect(screen.queryByRole('region', { name: 'Quy trình khám của gói' })).toBeNull();
        expect(screen.getAllByRole('button').map((b) => b.textContent.trim())).toEqual(['Xem và đặt gói khám']);
    });

    it('gói không có phòng cấp gói (API trả chuỗi trống, như gói 3 mã mới): "Phòng của gói" lấy phòng của bước Khám, không ghi "Chưa có thông tin phòng"', async () => {
        await openService({ ...PACKAGE, code: 'GOI_TU_VAN_DINH_DUONG', roomName: '', roomNumber: '' }, 'true');
        await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
        expect(screen.getByText('Phòng của gói:').parentElement).toHaveTextContent('Phòng khám tổng quát 01 - A01');
        expect(screen.queryByText(/Chưa có thông tin phòng/)).toBeNull();
        expect(region('Quy trình khám của gói')).toBeTruthy();
    });

    it('gói không có phòng cấp gói và API không trả steps: ghi rõ chưa có thông tin phòng (không bịa)', async () => {
        await openService({ ...PACKAGE, code: 'GOI_TU_VAN_DINH_DUONG', roomName: '', roomNumber: '', steps: [] }, 'true');
        await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
        expect(screen.getByText('Phòng của gói:').parentElement).toHaveTextContent('Chưa có thông tin phòng');
    });

    it('xét nghiệm lẻ (CBC) có nút "Đặt lịch xét nghiệm" (đặt trực tuyến từ 14/11/2026)', async () => {
        await openService({ code: 'XN_MAU_TQ', name: 'CBC', type: 'XET_NGHIEM', price: 150000, description: 'Công thức máu' }, 'true');
        expect(await screen.findByRole('button', { name: 'Đặt lịch xét nghiệm' })).toBeTruthy();
    });
});

// ---------------------------------------------------------------- Đội ngũ bác sĩ: dữ liệu của API
describe('Đội ngũ bác sĩ lấy đúng danh sách từ API', () => {
    it('hiển thị đúng và đủ các bác sĩ API trả về (kể cả tên có hậu tố "(2)" hay ID ngoài bảng ảnh): không lọc, không ghi cứng', async () => {
        const doctors = [
            { id: 1, fullName: 'Bác sĩ Thật Một', position: 'Bác sĩ', examinationFee: 100000, departmentResponse: { id: 1, name: 'Khoa A' }, degreeResponse: { degreeId: 1, degreeName: 'Bác sĩ' } },
            { id: 2, fullName: 'Bác sĩ Bản Thử (2)', position: 'Bác sĩ', examinationFee: 100000, departmentResponse: { id: 1, name: 'Khoa A' }, degreeResponse: { degreeId: 1, degreeName: 'Bác sĩ' } },
            { id: 987, fullName: 'Bác sĩ Mới Hai', position: 'Bác sĩ', examinationFee: 100000, departmentResponse: { id: 2, name: 'Khoa B' }, degreeResponse: { degreeId: 1, degreeName: 'Bác sĩ' } },
        ];
        h.getDoctors.mockResolvedValue({ data: doctors });
        h.getDegrees.mockResolvedValue({ data: [{ degreeId: 1, degreeName: 'Bác sĩ' }] });
        h.getDepartments.mockResolvedValue([{ id: 1, name: 'Khoa A' }, { id: 2, name: 'Khoa B' }]);
        vi.resetModules();
        const { default: Doctors } = await import('../components/Doctors');
        render(
            <MemoryRouter>
                <Doctors />
            </MemoryRouter>,
        );
        await screen.findByText('Bác sĩ Thật Một');
        const names = screen.getAllByRole('heading', { level: 4 }).map((el) => el.textContent);
        expect(names).toEqual(['Bác sĩ Thật Một', 'Bác sĩ Bản Thử (2)', 'Bác sĩ Mới Hai']); // đủ cả ba, đúng thứ tự API, không bỏ "(2)"
        await waitFor(() => expect(h.getDoctors).toHaveBeenCalledTimes(1)); // một nguồn duy nhất: API hiện tại
    });

    it('mã nguồn danh sách bác sĩ không ghi cứng tên bác sĩ hay lọc theo hậu tố "(2)"', () => {
        for (const rel of ['components/Doctors.jsx', 'pages/DoctorsPage.jsx', 'services/appointmentService.js', 'components/DoctorName.jsx']) {
            const text = fs.readFileSync(path.join(srcRoot, rel), 'utf8');
            expect(text, rel).not.toMatch(/\(\s*2\s*\)/); // không có "(2)" trong mã (kể cả regex hay chuỗi so sánh)
            expect(text, rel).not.toMatch(/endsWith\(|\.replace\(\/\\\(/);
        }
        const doctors = fs.readFileSync(path.join(srcRoot, 'components/Doctors.jsx'), 'utf8');
        expect(doctors).toMatch(/appointmentService\.getDoctors\(\)/); // dữ liệu từ API
    });
});

// ---------------------------------------------------------------- thẻ dịch vụ: nút chỉ mở trang mô tả
describe('thẻ dịch vụ/gói ở trang chủ và Dịch vụ y tế', () => {
    const LIST = [
        { id: 6, code: 'GOI_KSK_CB', name: 'Gói khám sức khỏe cơ bản', type: 'DICH_VU', price: 450000, description: 'Gói A' },
        { id: 3, code: 'KHAM_DINH_DUONG', name: 'Tư vấn dinh dưỡng', type: 'DICH_VU', price: 270000, description: 'Gói B' },
        { id: 5, code: 'XN_MAU_TQ', name: 'Xét nghiệm CBC', type: 'XET_NGHIEM', price: 150000, description: 'Lẻ' },
    ];

    for (const isHomePage of [true, false]) {
        it(`${isHomePage ? 'trang chủ' : 'trang Dịch vụ y tế'}: mỗi thẻ có đúng một nút "Xem chi tiết" (không còn "Đặt lịch" / "Xem hướng dẫn") và nút mở trang chi tiết đúng dịch vụ`, async () => {
            h.getServices.mockResolvedValue({ data: LIST });
            vi.resetModules();
            const { default: Services } = await import('../components/Services');
            render(
                <MemoryRouter initialEntries={['/']}>
                    <Routes>
                        <Route path="/" element={<Services isHomePage={isHomePage} />} />
                        <Route path="/services/:id" element={<p>chi-tiet</p>} />
                    </Routes>
                </MemoryRouter>,
            );
            await screen.findByText('Gói khám sức khỏe cơ bản');
            const cards = [...document.querySelectorAll('.service-card-modern')];
            expect(cards.length).toBe(isHomePage ? 2 : 3); // trang chủ chỉ hiện các dịch vụ DICH_VU (gói)
            for (const card of cards) {
                const buttons = within(card).getAllByRole('button');
                expect(buttons.map((b) => b.textContent.trim())).toEqual(['Xem chi tiết']);
            }
            expect(screen.queryByRole('button', { name: /Đặt lịch|Xem hướng dẫn|Đăng ký/ })).toBeNull();
            fireEvent.click(within(cards[0]).getByRole('button', { name: 'Xem chi tiết' }));
            expect(await screen.findByText('chi-tiet')).toBeTruthy();
        });
    }
});
