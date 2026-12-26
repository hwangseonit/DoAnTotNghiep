import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import appointmentService from '../services/appointmentService';
import ServiceDetailPage from './ServiceDetailPage';
import ServicesPage from './ServicesPage';
import { COUNTER_PACKAGE_CODES } from './serviceDetailConfig';

vi.mock('../components/Header', () => ({ default: () => null }));
vi.mock('../components/Footer', () => ({ default: () => null }));
vi.mock('../d8pkg/featureFlag', () => ({ isD8PkgEnabled: () => true }));
vi.mock('../services/appointmentService', () => ({
    default: { getServiceDetail: vi.fn(), getServices: vi.fn() },
}));

function DoctorDirectory() {
    const location = useLocation();
    return <p>{location.state == null ? 'Chọn bác sĩ' : 'Có dịch vụ chọn sẵn'}</p>;
}

function BookingPage() {
    const location = useLocation();
    return <p>{'Đặt lịch: ' + JSON.stringify(location.state)}</p>;
}

function open(service) {
    appointmentService.getServiceDetail.mockResolvedValueOnce({ data: service });
    render(
        <MemoryRouter initialEntries={['/services/5']}>
            <Routes>
                <Route path="/services" element={<ServicesPage />} />
                <Route path="/services/:id" element={<ServiceDetailPage />} />
                <Route path="/doctors" element={<DoctorDirectory />} />
                <Route path="/dat-lich" element={<BookingPage />} />
                <Route path="/goi-kham" element={<p>Trang Gói Khám</p>} />
            </Routes>
        </MemoryRouter>
    );
}

/** Nội dung của một mục trong khung "Mô tả dịch vụ" (section có aria-label = tiêu đề). */
const section = (title) => screen.getByRole('region', { name: title });
const sectionTitles = () => within(screen.getByText((_, el) => el?.classList?.contains('service-description')))
    .getAllByRole('heading', { level: 5 }).map((h) => h.textContent);

const STANDARD = ['Tổng quan', 'Dịch vụ bao gồm những gì', 'Cách tính phí', 'Nơi thực hiện', 'Các bước sử dụng', 'Cách xem kết quả và hóa đơn'];

const CBC = { code: 'XN_MAU_TQ', name: 'Xét nghiệm máu tổng quát (CBC)', type: 'XET_NGHIEM', price: 150000,
    description: 'Công thức máu gồm 5 chỉ số', roomName: 'Phòng Xét nghiệm - 204A' };
const GLUCOSE = { code: 'PKLT-MW-XN01', name: 'Xét nghiệm đường huyết (Glucose)', type: 'XET_NGHIEM', price: 80000,
    description: 'Định lượng glucose trong máu.', roomName: 'Phòng xét nghiệm đường huyết - XN01' };
// tên và mô tả theo danh mục đã chuẩn hóa trên pk_local (14/11/2026)
const COUNTER = { code: 'PKLT-MW-DV01', name: 'Khám bệnh ban đầu', type: 'DICH_VU', price: 120000,
    description: 'Bác sĩ Khoa Khám bệnh khám ban đầu, đánh giá triệu chứng, chỉ định xét nghiệm khi cần hoặc hướng dẫn bạn khám chuyên khoa phù hợp.' };
const LEGACY = { code: 'PKLT-DV-01', name: 'Gói khám sức khỏe tổng quát', type: 'DICH_VU', price: 150000,
    description: 'Gói khám chưa mở đăng ký. Danh mục dịch vụ đi kèm sẽ được công bố khi gói sẵn sàng.', subPlans: [] };
// Phản hồi API chi tiết gói với JAR có bản vá SERVICE-KSK (roomName của gói); JAR đang ghim chưa trả trường này
const KSK = {
    code: 'GOI_KSK_CB', name: 'Gói khám sức khỏe cơ bản', type: 'DICH_VU', price: 450000,
    description: 'Gồm một lượt khám Nội tổng quát, xét nghiệm máu tổng quát (CBC) và xét nghiệm đường huyết (Glucose).',
    roomName: 'Phòng khám Nội tổng quát - 101A', roomNumber: '101A',
    subPlans: [
        { id: 5, name: 'Xét nghiệm máu tổng quát (CBC)', roomName: 'Phòng Xét nghiệm - 204A' },
        { id: 4, name: 'Xét nghiệm đường huyết (Glucose)', roomName: 'Phòng xét nghiệm đường huyết - XN01' },
    ],
};

// ---------------------------------------------------------------- xét nghiệm lẻ (đặt trực tuyến từ 14/11/2026, hoặc theo chỉ định bác sĩ)

it('CBC: six sections, the five indicators explained, online lab booking CTA', async () => {
    open(CBC);
    const description = await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
    expect(description.closest('.col-lg-8').previousElementSibling).toHaveClass('col-lg-4');
    expect(sectionTitles()).toEqual(STANDARD);
    const includes = section('Dịch vụ bao gồm những gì');
    for (const [abbr, meaning] of [['RBC:', 'Số lượng hồng cầu.'], ['WBC:', 'Số lượng bạch cầu.'], ['PLT:', 'Số lượng tiểu cầu.'],
        ['Hb:', 'Lượng huyết sắc tố.'], ['Hct:', 'Tỷ lệ thể tích hồng cầu trong máu.']]) {
        expect(within(includes).getByText(abbr).parentElement).toHaveTextContent(`${abbr} ${meaning}`);
    }
    expect(section('Tổng quan')).toHaveTextContent('đặt lịch xét nghiệm trực tuyến');
    expect(section('Cách tính phí')).toHaveTextContent('Đặt lịch xét nghiệm: 150.000 đ, thanh toán tại quầy khi tiếp nhận.');
    expect(section('Cách tính phí')).toHaveTextContent('Khi bác sĩ chỉ định trong lượt khám: 150.000 đ');
    expect(section('Các bước sử dụng')).toHaveTextContent('Đến quầy tiếp nhận đúng giờ hẹn');
    expect(section('Nơi thực hiện')).toHaveTextContent('Phòng Xét nghiệm - 204A');
    expect(section('Cách xem kết quả và hóa đơn')).toHaveTextContent('Hồ sơ khám bệnh');
    expect(screen.queryByText(/nhịn ăn|trả kết quả sau|cam kết/i)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Đặt lịch xét nghiệm' }));
    expect(screen.getByText(/^Đặt lịch: .*"selectedService".*"XN_MAU_TQ"/)).toBeTruthy();
});

it('Glucose: its own single-indicator content, no CBC indicators, online lab booking CTA', async () => {
    open(GLUCOSE);
    expect(await screen.findByText(/Một chỉ số glucose máu/)).toBeTruthy();
    expect(sectionTitles()).toEqual(STANDARD);
    expect(screen.queryByText('RBC:')).toBeNull();
    expect(section('Tổng quan')).toHaveTextContent('glucose (đường) trong máu');
    expect(section('Cách tính phí')).toHaveTextContent('80.000 đ');
    expect(section('Nơi thực hiện')).toHaveTextContent('Phòng xét nghiệm đường huyết - XN01');
    fireEvent.click(screen.getByRole('button', { name: 'Đặt lịch xét nghiệm' }));
    expect(screen.getByText(/^Đặt lịch: .*"PKLT-MW-XN01"/)).toBeTruthy();
});

it('an unconfigured lab keeps its API description and can be booked online', async () => {
    open({ code: 'GLU', name: 'Glucose khác', type: 'XET_NGHIEM', description: 'Định lượng glucose.' });
    expect(await screen.findByText('Định lượng glucose.')).toBeTruthy();
    expect(screen.queryByText('RBC:')).toBeNull();
    expect(screen.getByRole('button', { name: 'Đặt lịch xét nghiệm' })).toBeEnabled();
    expect(screen.getAllByText('Chưa có thông tin phòng', { exact: false }).length).toBeGreaterThan(0);
});

// ---------------------------------------------------------------- khám theo khoa tại quầy

it('initial exam service: booked online without choosing a doctor, price paid at the counter', async () => {
    open({ ...COUNTER, roomName: 'Quầy tiếp nhận và hướng dẫn khám - TN02' });
    const cta = await screen.findByRole('button', { name: 'Đặt lịch khám' });
    expect(sectionTitles()).toEqual(STANDARD);
    expect(section('Tổng quan')).toHaveTextContent('không cần chọn bác sĩ trước');
    expect(section('Cách tính phí')).toHaveTextContent('Giá dịch vụ: 120.000 đ, thanh toán tại quầy khi tiếp nhận.');
    expect(section('Các bước sử dụng')).toHaveTextContent('Đến quầy tiếp nhận đúng giờ hẹn');
    expect(section('Nơi thực hiện')).toHaveTextContent('Quầy tiếp nhận và hướng dẫn khám - TN02');
    expect(screen.queryByText(/phân công bác sĩ|Đặt khám theo bác sĩ/)).toBeNull();
    expect(cta).toBeEnabled();
    fireEvent.click(cta);
    expect(screen.getByText(/^Đặt lịch: .*"selectedService".*"PKLT-MW-DV01"/)).toBeTruthy();
});

// ---------------------------------------------------------------- hai gói: cũ và mới

it('legacy PKLT-DV-01 keeps "Chưa mở đăng ký" and never shows the new package content', async () => {
    open(LEGACY);
    await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
    expect(screen.queryByRole('button', { name: /Chưa mở đăng ký|Đăng ký|Đặt/ })).toBeNull(); // gói chỉ giới thiệu, không có nút đặt
    expect(sectionTitles()).toEqual(STANDARD);
    expect(section('Tổng quan')).toHaveTextContent('Gói khám chưa mở đăng ký.');
    expect(section('Dịch vụ bao gồm những gì')).toHaveTextContent('Chưa công bố thành phần gói.');
    expect(section('Cách tính phí')).toHaveTextContent('đối chiếu các phiếu đã sử dụng gói này trước đây');
    expect(screen.getByText('Phòng của gói:')).toBeTruthy();
    expect(screen.queryByText(/Giá trọn gói/)).toBeNull();
    expect(screen.queryByText(/Gói bao gồm/)).toBeNull();
    expect(screen.queryByText(/CBC|Glucose/)).toBeNull();
    expect(screen.queryByRole('button', { name: 'Đăng ký tại quầy lễ tân' })).toBeNull();
    expect(screen.queryByText(/Đến quầy lễ tân để đăng ký gói khám/)).toBeNull();
});

it('GOI_KSK_CB: four sections, package room separate from each lab room, single price, counter registration only', async () => {
    open(KSK);
    await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
    expect(screen.queryByRole('button', { name: /Đăng ký|Đặt/ })).toBeNull();
    expect(sectionTitles()).toEqual(['Tổng quan', 'Gói bao gồm', 'Chi phí', 'Quy trình và tra cứu']);
    const includes = section('Gói bao gồm');
    expect(includes).toHaveTextContent('Một lượt khám tại phòng của gói: Phòng khám Nội tổng quát - 101A.');
    expect(within(includes).getByText('Xét nghiệm máu tổng quát (CBC) — thực hiện tại Phòng Xét nghiệm - 204A')).toBeTruthy();
    expect(within(includes).getByText('Xét nghiệm đường huyết (Glucose) — thực hiện tại Phòng xét nghiệm đường huyết - XN01')).toBeTruthy();
    expect(section('Chi phí')).toHaveTextContent('Giá trọn gói: 450.000 đ, gồm lượt khám và các xét nghiệm trong gói.');
    expect(section('Chi phí')).toHaveTextContent('Không thu thêm phí khám hay phí các xét nghiệm trong gói.');
    const flow = section('Quy trình và tra cứu');
    expect(flow).toHaveTextContent('Đến quầy lễ tân để đăng ký gói khám. Nhân viên sẽ xác nhận thông tin, hướng dẫn thanh toán và chỉ dẫn phòng thực hiện.');
    expect(flow).toHaveTextContent('Hồ sơ khám bệnh');
    expect(screen.getByText('Phòng của gói:').parentElement).toHaveTextContent('Phòng khám Nội tổng quát - 101A');
});

it('GOI_KSK_CB with the pinned JAR (no package room in the API) shows the missing room instead of guessing', async () => {
    const { roomName, roomNumber, ...withoutRoom } = KSK;
    expect(roomName && roomNumber).toBeTruthy();
    open(withoutRoom);
    const includes = await screen.findByRole('region', { name: 'Gói bao gồm' });
    expect(includes).toHaveTextContent('Một lượt khám tại phòng của gói: Chưa có thông tin phòng.');
    expect(screen.queryByText(/101A/)).toBeNull();
});

it('only GOI_KSK_CB is a counter package; the detail page has no booking/registration button and creates no appointment', async () => {
    expect(COUNTER_PACKAGE_CODES).toEqual(['GOI_KSK_CB']);
    open(KSK);
    await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
    expect(screen.queryByRole('button')).toBeNull(); // không có nút nào ở cột thông tin của gói
    expect(screen.queryByRole('link', { name: /Đặt|Đăng ký/ })).toBeNull();
    expect(screen.queryByText(/^Đặt lịch:/)).toBeNull();
    expect(screen.queryByText('Chọn bác sĩ')).toBeNull();
    // hướng dẫn tại quầy là văn bản
    expect(section('Quy trình và tra cứu')).toHaveTextContent('Đến quầy lễ tân để đăng ký gói khám.');
    expect(Object.keys(appointmentService).sort()).toEqual(['getServiceDetail', 'getServices']);
});

it('other packages show only API data and never the counter registration text', async () => {
    open({ code: 'GOI_KHAC', name: 'Gói khác', type: 'DICH_VU', subPlans: [{ id: 2, name: 'Thành phần đã cấu hình' }] });
    expect(await screen.findByText('Thành phần đã cấu hình')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
    expect(screen.queryByText(/Đến quầy lễ tân để đăng ký gói khám/)).toBeNull();
});

it('nutrition consult shows API price, room and description, and can be booked online as an exam service', async () => {
    open({
        code: 'KHAM_DINH_DUONG', name: 'Khám tư vấn dinh dưỡng', type: 'DICH_VU', price: 200000, subPlans: [],
        description: 'Buổi khám tư vấn về chế độ ăn uống.', roomName: 'Phòng khám tổng quát 01 - A01',
    });
    expect(await screen.findByText('Buổi khám tư vấn về chế độ ăn uống.')).toBeTruthy();
    expect(section('Nơi thực hiện')).toHaveTextContent('Phòng khám tổng quát 01 - A01');
    expect(screen.getByText(/Giá dịch vụ: 200\.000/)).toBeTruthy();
    expect(screen.getByText('Phòng:')).toBeTruthy(); // dịch vụ khám, không phải "Phòng của gói"
    fireEvent.click(screen.getByRole('button', { name: 'Đặt lịch khám' }));
    expect(screen.getByText(/^Đặt lịch: .*"KHAM_DINH_DUONG"/)).toBeTruthy();
    expect(screen.queryByText('Chưa có thành phần gói trong danh mục.')).toBeNull();
});

it('creatinin shows its own content and online lab booking CTA', async () => {
    open({ code: 'XN_CREATININ', name: 'Xét nghiệm Creatinin máu', type: 'XET_NGHIEM', price: 80000, roomName: 'Phòng Xét nghiệm sinh hóa - 204B' });
    expect(await screen.findByText(/Một chỉ số creatinin máu/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Đặt lịch xét nghiệm' }));
    expect(screen.getByText(/^Đặt lịch: .*"XN_CREATININ"/)).toBeTruthy();
});

it('a package booked online (has a package version) links to the package page', async () => {
    open({ ...KSK, versionId: 11, salesOpen: true });
    await screen.findByRole('heading', { name: 'Mô tả dịch vụ' });
    expect(section('Quy trình và tra cứu')).toHaveTextContent('Xem và đặt gói khám');
    expect(screen.queryByText(/Đến quầy lễ tân để đăng ký gói khám/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Xem và đặt gói khám' }));
    expect(screen.getByText('Trang Gói Khám')).toBeTruthy();
});

// ---------------------------------------------------------------- danh sách: bộ lọc, lưới thẻ (giữ khung)

it('preserves the list card grid, filters by name and opens guidance from its first button', async () => {
    const service = { id: 5, code: 'XN_MAU_TQ', name: 'CBC', type: 'XET_NGHIEM', price: 150000 };
    appointmentService.getServices.mockResolvedValueOnce([service, { id: 6, name: 'Gói khám', type: 'DICH_VU' }]);
    appointmentService.getServiceDetail.mockResolvedValueOnce({ data: service });
    render(
        <MemoryRouter initialEntries={['/services']}>
            <Routes>
                <Route path="/services" element={<ServicesPage />} />
                <Route path="/services/:id" element={<ServiceDetailPage />} />
            </Routes>
        </MemoryRouter>
    );
    const title = await screen.findByRole('heading', { name: 'CBC' });
    const card = title.closest('.service-card-modern');
    expect(card.closest('.col-lg-4')).toBeTruthy();
    expect(card.querySelector('.service-card-image img')).toBeTruthy();
    fireEvent.change(screen.getByPlaceholderText('Nhập tên dịch vụ...'), { target: { value: 'CBC' } });
    expect(screen.queryByRole('heading', { name: 'Gói khám' })).toBeNull();
    const primary = screen.getByRole('button', { name: 'Xem chi tiết' });
    expect(primary).toHaveClass('btn-service-book');
    expect(primary.nextElementSibling).toBeNull(); // một nút duy nhất trên thẻ: nút chỉ mở trang mô tả
    fireEvent.click(primary);
    expect(await screen.findByRole('heading', { name: 'Mô tả dịch vụ' })).toBeTruthy();
    expect(appointmentService.getServiceDetail).toHaveBeenLastCalledWith('5');
});
