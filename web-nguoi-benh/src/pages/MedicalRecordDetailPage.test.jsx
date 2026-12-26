// MW-LAB-DUPLICATE-1 (C.12) trên web bệnh nhân: MedicalRecordDetailPage thật; mock tại ranh giới appointmentService, router,
// Header/Footer/LabResultModal và toast. Kiểm: phiếu thường, hai chỉ định cùng dịch vụ (hai mục), dòng phí xung đột
// (labLinkConflict), response cũ thiếu/null labOrders và labOrders rỗng, nút xem kết quả theo id chỉ định.
import { render, screen, waitFor, within, fireEvent } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import appointmentService from '../services/appointmentService';
import MedicalRecordDetailPage from './MedicalRecordDetailPage';

const h = vi.hoisted(() => ({ modalIds: [] }));

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock('react-router-dom', () => ({ useParams: () => ({ id: '901' }), useNavigate: () => vi.fn() }));
vi.mock('../components/Header', () => ({ default: () => null }));
vi.mock('../components/Footer', () => ({ default: () => null }));
vi.mock('../components/MedicalRecord/LabResultModal', () => ({
    default: ({ isOpen, labOrderId }) => {
        if (isOpen) h.modalIds.push(labOrderId);
        return null;
    },
}));
vi.mock('../services/appointmentService', () => ({
    default: { getMedicalRecordDetail: vi.fn(), getPrescriptionByMedicalRecord: vi.fn() },
}));

const lab = (id, name, status = 'CHO_THUC_HIEN', extra = {}) => ({
    id, healthPlanId: 10, code: `XN${id}`, name, doctorPerforming: 'BS A', room: 'P1', createdAt: '2026-11-01T08:00:00', status, ...extra,
});
const line = (id, planId, name, extra = {}) => ({
    id, healthPlanId: planId, healthPlanName: name, healthPlanPrice: 50000, paid: 0, status: 'CHUA_THANH_TOAN',
    typeService: 'SINGLE', singleLab: null, multipleLab: null, labLinkConflict: false, ...extra,
});
const base = { id: '901', code: 'PK901', status: 'DANG_KHAM', date: '2026-11-01T08:00:00', patientName: 'BN Giả' };

async function show(record) {
    vi.mocked(appointmentService.getMedicalRecordDetail).mockResolvedValue({ data: { ...base, ...record } });
    vi.mocked(appointmentService.getPrescriptionByMedicalRecord).mockRejectedValue(new Error('no prescription'));
    const view = render(<MedicalRecordDetailPage />);
    await waitFor(() => expect(screen.getByText('PK901')).toBeInTheDocument());
    return view;
}

const items = () => screen.queryAllByTestId('lab-order-item');

beforeEach(() => {
    h.modalIds.length = 0;
    vi.mocked(appointmentService.getMedicalRecordDetail).mockReset();
    vi.mocked(appointmentService.getPrescriptionByMedicalRecord).mockReset();
    vi.spyOn(console, 'log').mockImplementation(() => {});
});

describe('chi tiết phiếu: chỉ định xét nghiệm (labOrders)', () => {
    it('phiếu thường: một chỉ định hiện một mục trong danh sách cấp phiếu, không lặp ở dòng phí', async () => {
        const s10 = lab(5, 'Xét nghiệm máu');
        await show({
            labOrders: [s10],
            invoiceDetailsResponse: [line(1, 10, 'Xét nghiệm máu', { singleLab: s10 })],
        });
        expect(screen.getByTestId('lab-orders-section')).toBeInTheDocument();
        expect(items()).toHaveLength(1);
        expect(screen.getAllByText('Xét nghiệm máu')).toHaveLength(1);       // không lặp ở khối dòng phí (singleLab bị bỏ)
        expect(screen.queryByTestId('lab-link-conflict')).toBeNull();
    });

    it('hai chỉ định cùng dịch vụ khác ID hiện hai mục riêng, đúng thứ tự backend (không sắp lại)', async () => {
        await show({
            labOrders: [lab(9, 'Xét nghiệm máu', 'HOAN_THANH'), lab(4, 'Xét nghiệm máu', 'CHO_THUC_HIEN')],
            invoiceDetailsResponse: [line(1, 10, 'Xét nghiệm máu', { labLinkConflict: true })],
        });
        const rows = items();
        expect(rows).toHaveLength(2);
        expect(within(rows[0]).getByText('Mã: XN9')).toBeInTheDocument();      // id 9 trước id 4: đúng thứ tự trả về
        expect(within(rows[1]).getByText('Mã: XN4')).toBeInTheDocument();
        expect(within(rows[0]).getByText('Hoàn thành')).toBeInTheDocument();
        expect(within(rows[1]).getByText('Chờ thực hiện')).toBeInTheDocument();
    });

    it('dòng phí xung đột: hiện "Chưa xác định được chỉ định tương ứng" tại dòng, giữ tên/tiền/trạng thái, không suy đoán', async () => {
        await show({
            labOrders: [lab(9, 'Xét nghiệm máu'), lab(4, 'Xét nghiệm máu')],
            invoiceDetailsResponse: [
                line(1, 10, 'Xét nghiệm máu', { labLinkConflict: true, status: 'THANH_TOAN_MOT_PHAN', healthPlanPrice: 50000, paid: 20000 }),
                line(2, 40, 'Siêu âm', { labLinkConflict: false }),
            ],
        });
        const conflicts = screen.getAllByTestId('lab-link-conflict');
        expect(conflicts).toHaveLength(1);                                       // chỉ dòng xung đột
        expect(within(conflicts[0]).getByText('Chưa xác định được chỉ định tương ứng')).toBeInTheDocument();
        expect(within(conflicts[0]).getByText('Xét nghiệm máu')).toBeInTheDocument();
        expect(within(conflicts[0]).getByText('Thanh toán một phần')).toBeInTheDocument();
        expect(within(conflicts[0]).getByText('50.000 đ')).toBeInTheDocument();
        expect(items()).toHaveLength(2);                                         // chỉ định vẫn đủ trong danh sách cấp phiếu
    });

    it('dòng gói không xung đột không còn hiện khối "Các dịch vụ trong gói" khi đã có labOrders (tránh lặp)', async () => {
        const inPackage = lab(7, 'Công thức máu', 'DANG_THUC_HIEN');
        await show({
            labOrders: [inPackage],
            invoiceDetailsResponse: [line(3, 20, 'Gói tổng quát', { typeService: 'MULTIPLE', multipleLab: [inPackage] })],
        });
        expect(items()).toHaveLength(1);
        expect(screen.getAllByText('Công thức máu')).toHaveLength(1);
        expect(screen.queryByText('Các dịch vụ trong gói:')).toBeNull();
    });

    it('nút "Xem kết quả" chỉ ở chỉ định HOAN_THANH và mở đúng ID chỉ định', async () => {
        await show({ labOrders: [lab(9, 'Xét nghiệm máu', 'HOAN_THANH'), lab(4, 'Xét nghiệm máu', 'DANG_THUC_HIEN')], invoiceDetailsResponse: [] });
        const buttons = screen.getAllByRole('button', { name: /Xem kết quả/ });
        expect(buttons).toHaveLength(1);
        fireEvent.click(buttons[0]);
        expect(h.modalIds).toContain(9);
    });

    it('chỉ định tên "Khám bệnh" (phí khám) vẫn không hiện như cách cũ', async () => {
        await show({ labOrders: [lab(1, 'Khám bệnh', 'HOAN_THANH')], invoiceDetailsResponse: [] });
        expect(screen.queryByTestId('lab-orders-section')).toBeNull();
    });

    it('labOrders rỗng: không có mục chỉ định, không lỗi, dòng phí vẫn hiện bình thường', async () => {
        await show({ labOrders: [], invoiceDetailsResponse: [line(1, 10, 'Xét nghiệm máu')] });
        expect(screen.queryByTestId('lab-orders-section')).toBeNull();
        expect(items()).toHaveLength(0);
        expect(screen.getByText('Dịch vụ y tế')).toBeInTheDocument();
    });
});

describe('response cũ thiếu labOrders: giữ cách hiển thị hiện hành', () => {
    it.each([['thiếu', undefined], ['null', null]])('labOrders %s: singleLab và multipleLab hiện như trước, không có danh sách mới', async (_n, value) => {
        const single = lab(5, 'Xét nghiệm máu');
        const inPackage = lab(7, 'Công thức máu', 'HOAN_THANH');
        const record = {
            invoiceDetailsResponse: [
                line(1, 10, 'Xét nghiệm máu', { singleLab: single }),
                line(3, 20, 'Gói tổng quát', { typeService: 'MULTIPLE', multipleLab: [inPackage] }),
            ],
        };
        if (value !== undefined) record.labOrders = value;
        await show(record);
        expect(screen.queryByTestId('lab-orders-section')).toBeNull();
        expect(items()).toHaveLength(0);
        expect(screen.getByText('Dịch vụ đơn lẻ:')).toBeInTheDocument();
        expect(screen.getByText('Xét nghiệm máu')).toBeInTheDocument();
        expect(screen.getByText('Các dịch vụ trong gói:')).toBeInTheDocument();
        expect(screen.getByText('Công thức máu')).toBeInTheDocument();
        expect(screen.getByRole('button', { name: /Xem kết quả/ })).toBeInTheDocument();
        expect(screen.queryByTestId('lab-link-conflict')).toBeNull();
    });
});
