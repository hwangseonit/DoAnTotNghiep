import { useEffect, useRef } from 'react';
import { formatFee, formatYmd, normalizeTime, timeLabel } from './doctorBooking';
import './AppointmentSuccessDialog.css';

// Cùng nhãn trạng thái với trang /dat-lich/thanh-cong/:id (D8-R1: HOAN_THANH của lịch hẹn = đã tiếp nhận)
const STATUS_MAP = {
    DA_XAC_NHAN: { label: 'Đã xác nhận', tone: 'success' },
    HOAN_THANH: { label: 'Đã tiếp nhận', tone: 'info' },
    HUY: { label: 'Đã hủy', tone: 'danger' },
    KHONG_DEN: { label: 'Không đến', tone: 'secondary' },
};

const FOCUSABLE = 'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * Popup "Đặt lịch thành công" hiển thị trên chính trang Đặt lịch (không điều hướng, không nền toàn màn hình).
 * - Chỉ nhận dữ liệu của lịch vừa tạo (response POST); không gọi API, đóng popup không gửi lại yêu cầu.
 * - Đóng bằng nút X hoặc Escape (onClose). Nút điều hướng giữ đích như trang thành công cũ: /profile và /.
 * - Bàn phím chỉ thao tác trong popup: Tab/Shift+Tab xoay vòng, focus lạc ra ngoài bị kéo về; cuộn nền bị khóa khi mở.
 * - Khi đóng, trả focus về phần tử đang focus trước khi mở nếu còn dùng được, nếu không thì về fallbackFocusRef.
 */
const AppointmentSuccessDialog = ({ appointment, onClose, onNavigate, fallbackFocusRef }) => {
    const dialogRef = useRef(null);
    const closeRef = useRef(null);
    const onCloseRef = useRef(onClose);
    onCloseRef.current = onClose;

    useEffect(() => {
        const previous = document.activeElement;
        const fallbackNode = fallbackFocusRef ? fallbackFocusRef.current : null;   // điểm trả focus dự phòng (đầu trang Đặt lịch)
        const body = document.body;
        const previousOverflow = body.style.overflow;
        body.style.overflow = 'hidden';
        if (closeRef.current) closeRef.current.focus();

        const onKeyDown = (event) => {
            if (event.key === 'Escape') {
                event.preventDefault();
                event.stopPropagation();
                onCloseRef.current();
                return;
            }
            if (event.key !== 'Tab' || !dialogRef.current) return;
            const nodes = Array.from(dialogRef.current.querySelectorAll(FOCUSABLE));
            if (nodes.length === 0) {
                event.preventDefault();
                return;
            }
            const first = nodes[0];
            const last = nodes[nodes.length - 1];
            const active = document.activeElement;
            if (!dialogRef.current.contains(active)) {
                event.preventDefault();
                first.focus();
            } else if (event.shiftKey && active === first) {
                event.preventDefault();
                last.focus();
            } else if (!event.shiftKey && active === last) {
                event.preventDefault();
                first.focus();
            }
        };
        const onFocusIn = (event) => {
            if (dialogRef.current && !dialogRef.current.contains(event.target) && closeRef.current) closeRef.current.focus();
        };
        document.addEventListener('keydown', onKeyDown, true);
        document.addEventListener('focusin', onFocusIn);

        return () => {
            document.removeEventListener('keydown', onKeyDown, true);
            document.removeEventListener('focusin', onFocusIn);
            body.style.overflow = previousOverflow;
            const usable = previous && previous !== document.body && previous.isConnected && !previous.disabled
                && typeof previous.focus === 'function';
            const target = usable ? previous : fallbackNode;
            if (target && typeof target.focus === 'function') target.focus();
        };
    }, [fallbackFocusRef]);

    const patientName = appointment.patientResponse && appointment.patientResponse.fullName;
    const doctor = appointment.doctorResponse;
    const healthPlan = appointment.healthPlanResponse;
    // Lịch dịch vụ: giờ là giờ đến tiếp nhận, thu tại quầy — không suy ra đã thanh toán
    const isServiceAppointment = !(doctor && doctor.fullName) && !!(healthPlan && healthPlan.name);
    const time = normalizeTime(appointment.time);
    const fee = formatFee(appointment.totalAmount);
    const confirmed = appointment.status === 'DA_XAC_NHAN';
    const status = STATUS_MAP[appointment.status] || { label: appointment.status || 'Không xác định', tone: 'secondary' };

    const rows = [
        ['Mã lịch hẹn', `#${appointment.id}`],
        ['Bệnh nhân', patientName || 'N/A'],
        ['Ngày khám', formatYmd(appointment.date) || appointment.date || 'N/A'],
        [isServiceAppointment ? 'Giờ đến tiếp nhận' : 'Giờ khám', time ? timeLabel(time) : (appointment.time || 'N/A')],
    ];
    if (doctor && doctor.fullName) rows.push(['Bác sĩ', `${doctor.fullName}${doctor.position ? ` - ${doctor.position}` : ''}`]);
    if (healthPlan && healthPlan.name) rows.push(['Dịch vụ', healthPlan.name]);
    rows.push([isServiceAppointment ? 'Giá dịch vụ (thanh toán tại quầy)' : 'Phí khám', fee ?? 'Chưa có thông tin']);
    if (appointment.symptoms) rows.push(['Triệu chứng', appointment.symptoms]);

    return (
        <div className="appt-success-overlay" data-testid="appointment-success-overlay">
            <div
                ref={dialogRef}
                className="appt-success-dialog"
                role="dialog"
                aria-modal="true"
                aria-labelledby="appt-success-title"
            >
                <button ref={closeRef} type="button" className="appt-success-close" aria-label="Đóng" onClick={() => onCloseRef.current()}>
                    <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" focusable="false">
                        <path d="M6 6l12 12M18 6L6 18" stroke="currentColor" strokeWidth="2" strokeLinecap="round" fill="none" />
                    </svg>
                </button>
                <div className="appt-success-icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24" width="34" height="34" focusable="false">
                        <path d="M5 12.5l4.5 4.5L19 7.5" stroke="#fff" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" fill="none" />
                    </svg>
                </div>
                <h2 id="appt-success-title" className="appt-success-title">{confirmed ? 'Đặt lịch thành công!' : 'Thông tin lịch hẹn'}</h2>
                {confirmed && (
                    <p className="appt-success-message">
                        Cảm ơn bạn đã đặt lịch khám tại Phòng khám đa khoa thông minh. Vui lòng đến phòng khám đúng giờ hẹn.
                    </p>
                )}
                <dl className="appt-success-details">
                    {rows.map(([label, value]) => (
                        <div className="appt-success-row" key={label}>
                            <dt>{label}</dt>
                            <dd>{value}</dd>
                        </div>
                    ))}
                    <div className="appt-success-row">
                        <dt>Trạng thái</dt>
                        <dd><span className={`appt-success-badge appt-success-badge--${status.tone}`}>{status.label}</span></dd>
                    </div>
                </dl>
                <div className="appt-success-actions">
                    <button type="button" className="appt-success-btn" onClick={() => onNavigate('/profile')}>
                        Xem hồ sơ bệnh án
                    </button>
                    <button type="button" className="appt-success-btn appt-success-btn--outline" onClick={() => onNavigate('/')}>
                        Về trang chủ
                    </button>
                </div>
            </div>
        </div>
    );
};

export default AppointmentSuccessDialog;
