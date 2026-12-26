// MEDICAL-WORKFLOW-1-fix1: hóa đơn JSON có thể trả tổng/đã thu/phương thức NULL. Component thật (Modal thật); mock tại
// ranh giới appointmentService và toast. Số tiền thiếu hiển thị "Chưa xác định", không ép 0, không tính số dư giả,
// phương thức NULL không tự gán "Tiền mặt".
import { render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import appointmentService from '../../services/appointmentService';
import InvoiceModal from './InvoiceModal';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock('../../services/appointmentService', () => ({ default: { getInvoiceByMedicalRecord: vi.fn() } }));

const base = { id: 80, code: 'HD80', status: 'CHUA_THANH_TOAN', paymentMethod: null, date: null };

async function show(invoice) {
    vi.mocked(appointmentService.getInvoiceByMedicalRecord).mockResolvedValue({ data: { ...base, ...invoice } });
    const view = render(<InvoiceModal isOpen onClose={() => {}} medicalRecordId={1000} />);
    await waitFor(() => expect(screen.getByText('Mã: HD80')).toBeInTheDocument());
    const text = (cls) => view.container.querySelector(`.${cls}`)?.textContent ?? null;
    return { total: text('invoice-total'), paid: text('invoice-paid'), remaining: text('invoice-remaining'), view };
}

beforeEach(() => {
    vi.mocked(appointmentService.getInvoiceByMedicalRecord).mockReset();
});

describe('InvoiceModal: số tiền NULL', () => {
    it.each([
        ['tổng NULL', { totalAmount: null, paidAmount: 50000 }, 'Chưa xác định', '50.000 đ'],
        ['đã thu NULL', { totalAmount: 100000, paidAmount: null }, '100.000 đ', 'Chưa xác định'],
        ['cả hai NULL', { totalAmount: null, paidAmount: null }, 'Chưa xác định', 'Chưa xác định'],
    ])('%s: hiển thị chưa xác định, không tính số dư', async (_name, amounts, total, paid) => {
        const r = await show(amounts);
        expect(r.total).toBe(total);
        expect(r.paid).toBe(paid);
        expect(r.remaining).toContain('Chưa xác định');
        expect(r.remaining).not.toMatch(/\d/);
    });

    it('phí 0 hợp lệ: 0 đ, không có dòng còn lại', async () => {
        const r = await show({ totalAmount: 0, paidAmount: 0, status: 'DA_THANH_TOAN' });
        expect(r.total).toBe('0 đ');
        expect(r.paid).toBe('0 đ');
        expect(r.remaining).toBeNull();
    });

    it('thanh toán một phần hợp lệ: còn lại đúng số', async () => {
        const r = await show({ totalAmount: 100000, paidAmount: 40000, paymentMethod: 'TIEN_MAT' });
        expect(r.remaining).toBe('60.000 đ');
        expect(screen.getByText('Tiền mặt')).toBeInTheDocument();
    });

    it('phương thức NULL không bị hiển thị thành tiền mặt', async () => {
        await show({ totalAmount: 100000, paidAmount: 100000, paymentMethod: null });
        expect(screen.queryByText('Tiền mặt')).toBeNull();
        expect(screen.getAllByText('--').length).toBeGreaterThan(0);
    });
});
