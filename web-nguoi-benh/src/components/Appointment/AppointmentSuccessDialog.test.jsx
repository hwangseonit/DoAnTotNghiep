import { afterEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import AppointmentSuccessDialog from './AppointmentSuccessDialog';

const DOCTOR_APPOINTMENT = {
    id: 41, status: 'DA_XAC_NHAN', totalAmount: 300000, date: '2026-10-21', time: '13:00:00', symptoms: 'Ho kéo dài',
    patientResponse: { fullName: 'Nguyen A' },
    doctorResponse: { id: 4, fullName: 'Trần Văn Sơn', position: 'Bác sĩ Chuyên khoa II' },
};

function setup(props = {}) {
    const onClose = vi.fn();
    const onNavigate = vi.fn();
    const fallbackFocusRef = { current: null };
    // Trang Đặt lịch luôn còn; chỉ popup được mở/đóng (như trong ứng dụng thật)
    const tree = (open) => (
        <div>
            <h1 tabIndex={-1} ref={(el) => { fallbackFocusRef.current = el; }}>Trang Đặt lịch</h1>
            <button type="button">Nút phía sau</button>
            {open && (
                <AppointmentSuccessDialog
                    appointment={DOCTOR_APPOINTMENT}
                    onClose={onClose}
                    onNavigate={onNavigate}
                    fallbackFocusRef={fallbackFocusRef}
                    {...props}
                />
            )}
        </div>
    );
    const view = render(tree(true));
    const closeDialog = () => view.rerender(tree(false));
    return { onClose, onNavigate, fallbackFocusRef, closeDialog, ...view };
}

afterEach(() => {
    document.body.style.overflow = '';
});

describe('AppointmentSuccessDialog', () => {
    it('is a modal dialog with the success title, check icon and an overlay over the page', () => {
        setup();
        const dialog = screen.getByRole('dialog', { name: 'Đặt lịch thành công!' });
        expect(dialog).toHaveAttribute('aria-modal', 'true');
        expect(dialog.querySelector('.appt-success-icon svg')).toBeTruthy();
        expect(screen.getByTestId('appointment-success-overlay')).toContainElement(dialog);
        expect(screen.getByText('Trang Đặt lịch')).toBeInTheDocument();   // trang phía sau vẫn còn trong DOM
    });

    it('shows the confirmation details of the created appointment', () => {
        setup();
        const dialog = screen.getByRole('dialog');
        const row = (label) => within(dialog).getByText(label, { selector: 'dt' }).nextElementSibling;
        expect(row('Mã lịch hẹn')).toHaveTextContent('#41');
        expect(row('Bệnh nhân')).toHaveTextContent('Nguyen A');
        expect(row('Ngày khám')).toHaveTextContent('21/10/2026');
        expect(row('Giờ khám')).toHaveTextContent('13:00');
        expect(row('Bác sĩ')).toHaveTextContent('Trần Văn Sơn - Bác sĩ Chuyên khoa II');
        expect(row('Phí khám')).toHaveTextContent(/300\.000/);
        expect(row('Trạng thái')).toHaveTextContent('Đã xác nhận');
        expect(row('Triệu chứng')).toHaveTextContent('Ho kéo dài');
    });

    it('labels a service appointment with the arrival time and the counter price', () => {
        setup({ appointment: { id: 7, status: 'DA_XAC_NHAN', totalAmount: 150000, date: '2026-10-21', time: '07:00:00',
            healthPlanResponse: { id: 1, name: 'Gói khám' } } });
        const dialog = screen.getByRole('dialog');
        expect(within(dialog).getByText('Giờ đến tiếp nhận', { selector: 'dt' })).toBeInTheDocument();
        expect(within(dialog).getByText('Giá dịch vụ (thanh toán tại quầy)', { selector: 'dt' })).toBeInTheDocument();
        expect(within(dialog).getByText('Dịch vụ', { selector: 'dt' }).nextElementSibling).toHaveTextContent('Gói khám');
        expect(within(dialog).queryByText('Bác sĩ', { selector: 'dt' })).toBeNull();
    });

    it('maps other statuses and omits the success message when not confirmed', () => {
        setup({ appointment: { ...DOCTOR_APPOINTMENT, status: 'HOAN_THANH' } });
        expect(screen.getByRole('dialog', { name: 'Thông tin lịch hẹn' })).toBeInTheDocument();
        expect(screen.getByText('Đã tiếp nhận')).toBeInTheDocument();
        expect(screen.queryByText(/Cảm ơn bạn đã đặt lịch/)).toBeNull();
    });

    it('keeps the existing navigation buttons and their destinations', async () => {
        const { onNavigate, onClose } = setup();
        const user = userEvent.setup();
        await user.click(screen.getByRole('button', { name: 'Xem hồ sơ bệnh án' }));
        expect(onNavigate).toHaveBeenLastCalledWith('/profile');
        await user.click(screen.getByRole('button', { name: 'Về trang chủ' }));
        expect(onNavigate).toHaveBeenLastCalledWith('/');
        expect(onClose).not.toHaveBeenCalled();
    });

    it('closes with the X button and with Escape', async () => {
        const { onClose } = setup();
        const user = userEvent.setup();
        await user.click(screen.getByRole('button', { name: 'Đóng' }));
        expect(onClose).toHaveBeenCalledTimes(1);
        await user.keyboard('{Escape}');
        expect(onClose).toHaveBeenCalledTimes(2);
    });

    it('does not close by clicking the dark overlay', () => {
        const { onClose } = setup();
        fireEvent.click(screen.getByTestId('appointment-success-overlay'));
        expect(onClose).not.toHaveBeenCalled();
    });

    it('moves focus into the dialog and keeps Tab / Shift+Tab inside it', async () => {
        setup();
        const user = userEvent.setup();
        const close = screen.getByRole('button', { name: 'Đóng' });
        const profile = screen.getByRole('button', { name: 'Xem hồ sơ bệnh án' });
        const home = screen.getByRole('button', { name: 'Về trang chủ' });
        expect(document.activeElement).toBe(close);
        await user.tab();
        expect(document.activeElement).toBe(profile);
        await user.tab();
        expect(document.activeElement).toBe(home);
        await user.tab();                       // cuối → quay về đầu, không ra ngoài
        expect(document.activeElement).toBe(close);
        await user.tab({ shift: true });        // đầu → quay về cuối
        expect(document.activeElement).toBe(home);
    });

    it('pulls focus back when something behind the overlay receives focus', () => {
        setup();
        screen.getByRole('button', { name: 'Nút phía sau' }).focus();
        expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Đóng' }));
    });

    it('locks page scrolling while open and restores it on close', () => {
        document.body.style.overflow = 'auto';
        const { closeDialog } = setup();
        expect(document.body.style.overflow).toBe('hidden');
        closeDialog();
        expect(document.body.style.overflow).toBe('auto');
    });

    it('returns focus to the previously focused control when it is still usable', () => {
        const origin = document.createElement('button');
        origin.textContent = 'Nút mở popup';
        document.body.appendChild(origin);
        origin.focus();
        const { closeDialog } = setup();
        expect(document.activeElement).not.toBe(origin);
        closeDialog();
        expect(document.activeElement).toBe(origin);
        origin.remove();
    });

    it('falls back to the page anchor when the previous control is disabled or gone', () => {
        const origin = document.createElement('button');
        document.body.appendChild(origin);
        origin.focus();
        const { closeDialog, fallbackFocusRef } = setup();
        origin.disabled = true;
        closeDialog();
        expect(document.activeElement).toBe(fallbackFocusRef.current);
        origin.remove();
    });

    it('does not call any network API (props only)', () => {
        const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(() => { throw new Error('không được gọi mạng'); });
        setup();
        expect(fetchSpy).not.toHaveBeenCalled();
        fetchSpy.mockRestore();
    });
});
