import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { toast } from 'sonner';
import Header from '../components/Header';
import Footer from '../components/Footer';
import { PageBanner } from '../components/ui';
import apiRequest from '../services/api';
import { explainError, money } from './packageContent';
import './packages.css';

const STATUS = {
    DA_XAC_NHAN: { label: 'Đã xác nhận', cls: '' },
    HOAN_THANH: { label: 'Đã tiếp nhận', cls: 'is-done' },
    HUY: { label: 'Đã hủy', cls: 'is-cancel' },
    KHONG_DEN: { label: 'Không đến', cls: 'is-cancel' },
};
const unwrap = (res) => (Array.isArray(res) ? res : res?.data ?? []);
const dayText = (iso) => (iso ? iso.split('-').reverse().join('/') : '');

/** Lịch gói của bệnh nhân: xem trạng thái và hủy trước tiếp nhận (hạn hủy: trước giờ hẹn tối thiểu 2 giờ). */
export default function MyPackageAppointmentsPage() {
    const loggedIn = Boolean(localStorage.getItem('accessToken'));
    const [list, setList] = useState(null);
    const [error, setError] = useState(null);
    const [reason, setReason] = useState({});
    const [busyId, setBusyId] = useState(null);

    const load = useCallback(() => {
        apiRequest('/appointments/packages', 'GET')
            .then((res) => {
                setList(unwrap(res));
                setError(null);
            })
            .catch((err) => {
                setList([]);
                setError(explainError(err));
            });
    }, []);

    useEffect(() => {
        if (loggedIn) load();
    }, [loggedIn, load]);

    const cancel = async (a) => {
        setBusyId(a.id);
        try {
            await apiRequest(`/appointments/${a.id}/cancel`, 'POST', { reason: reason[a.id] || undefined });
            toast.success('Đã hủy lịch.');
            setError(null);
            load();
        } catch (err) {
            setError(explainError(err));
        } finally {
            setBusyId(null);
        }
    };

    return (
        <div className="index-page">
            <Header />
            <main className="main">
                <section className="services section has-page-banner pk-packages">
                    <PageBanner breadcrumbs={[{ label: 'Trang chủ', link: '/' }, { label: 'Gói Khám', link: '/goi-kham' }, { label: 'Lịch gói của tôi' }]} title="Lịch gói khám của tôi" />
                    <div className="container" data-testid="pk-my-appointments">
                        <div className="pk-board">
                            <div className="pk-board-head">
                                <h2 className="pk-board-title">Lịch gói khám</h2>
                            </div>
                            <div className="pk-board-body">
                                {!loggedIn ? (
                                    <div className="pk-alert is-info" data-testid="pk-login">
                                        Bạn cần <Link to="/login">đăng nhập</Link> để xem lịch gói khám.
                                    </div>
                                ) : null}
                                {error ? <div className="pk-alert is-error" role="alert" data-testid="pk-error">{error}</div> : null}
                                {loggedIn && list && !list.length && !error ? (
                                    <p className="pk-muted">
                                        Chưa có lịch nào. <Link to="/goi-kham">Đặt lịch gói khám</Link>
                                    </p>
                                ) : null}
                                {(list ?? []).map((a) => {
                                    const st = STATUS[a.status] ?? { label: a.status, cls: '' };
                                    return (
                                        <div className="pk-appt" key={a.id} data-appointment-id={a.id}>
                                            <strong>{a.packageName}</strong>
                                            <span>{a.patientName}</span>
                                            <span>
                                                {dayText(a.date)} {String(a.time ?? '').slice(0, 5)}
                                            </span>
                                            <span>{money(a.lockedPrice)}</span>
                                            <span className={`pk-badge ${st.cls}`}>{st.label}</span>
                                            {a.status === 'DA_XAC_NHAN' ? (
                                                <div className="d-flex flex-wrap gap-2 w-100">
                                                    <input
                                                        aria-label={`Lý do hủy lịch ${a.id}`}
                                                        className="form-control form-control-sm w-auto"
                                                        placeholder="Lý do hủy (không bắt buộc)"
                                                        value={reason[a.id] ?? ''}
                                                        onChange={(e) => setReason({ ...reason, [a.id]: e.target.value })}
                                                    />
                                                    <button type="button" className="btn btn-sm btn-outline-danger" disabled={busyId === a.id} onClick={() => cancel(a)}>
                                                        Hủy lịch
                                                    </button>
                                                    <span className="pk-muted align-self-center">Hủy được trước giờ hẹn tối thiểu 2 giờ và trước khi tiếp nhận.</span>
                                                </div>
                                            ) : null}
                                            {a.status === 'HOAN_THANH' ? <span className="pk-muted">Đã tiếp nhận tại quầy; bác sĩ sẽ khám theo phiếu của bạn.</span> : null}
                                            {a.cancelReason ? <span className="pk-muted">Lý do hủy: {a.cancelReason}</span> : null}
                                        </div>
                                    );
                                })}
                            </div>
                        </div>
                    </div>
                </section>
            </main>
            <Footer />
        </div>
    );
}
