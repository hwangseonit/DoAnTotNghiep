import React, { useEffect, useState } from 'react';
import { useLocation, useParams, useNavigate } from 'react-router-dom';
import { useAuth } from '../contexts/AuthContext';
import appointmentService from '../services/appointmentService';
import { formatFee, formatYmd, normalizeTime, timeLabel } from '../components/Appointment/doctorBooking';
import { CONTACT_INFO, telHref } from '../config/contactInfo';
import './AppointmentSuccessPage.css';

const STATUS_MAP = {
    DA_XAC_NHAN: { label: 'Đã xác nhận', class: 'success' },
    // D8-R1: HOAN_THANH của lịch hẹn = phòng khám đã tiếp nhận, không phải đã khám xong
    HOAN_THANH: { label: 'Đã tiếp nhận', class: 'info' },
    HUY: { label: 'Đã hủy', class: 'danger' },
    KHONG_DEN: { label: 'Không đến', class: 'secondary' },
};

const isAppointment = (value, id) => value !== null && typeof value === 'object' && String(value.id) === String(id);

/**
 * Trang chi tiết lấy dữ liệu từ GET của phiên hiện tại. History state có thể còn sau logout nên không dùng để hiển thị.
 * Không gửi lại POST/email, không suy ra trạng thái thanh toán.
 */
const AppointmentSuccessPage = () => {
    const { id } = useParams();
    const navigate = useNavigate();
    const { key } = useLocation();
    const { user, loading: authLoading } = useAuth();

    const [result, setResult] = useState(null);
    const [reloadNonce, setReloadNonce] = useState(0);

    useEffect(() => {
        if (!user) {
            setResult(null);
            return;
        }
        let active = true;
        const sameView = (previous) => previous?.id === id && previous.user === user;
        setResult((prev) => (sameView(prev) && prev.appointment
            ? { ...prev, status: 'loading', message: undefined }
            : { status: 'loading', id, user, appointment: null }));
        const fail = (message, status) => setResult((prev) => (
            status !== 404 && status !== 403 && status !== 401 && sameView(prev) && prev.appointment
            ? { ...prev, status: 'error', message }
            : { status: 'error', id, user, appointment: null, message, notFound: status === 404 }));
        appointmentService.getAppointmentById(id)
            .then((response) => {
                if (!active) return;
                const appointment = response && response.data;
                if (isAppointment(appointment, id)) {
                    setResult({ status: 'ready', id, user, appointment });
                } else {
                    fail('Dữ liệu lịch hẹn không hợp lệ.');
                }
            })
            .catch((error) => {
                if (!active) return;
                console.error(error);
                fail('Không tải được thông tin lịch hẹn.', error?.status);
            });
        return () => {
            active = false;
        };
    }, [id, key, user, reloadNonce]);

    const getStatusBadge = (status) => {
        const statusInfo = STATUS_MAP[status] || { label: status || 'Không xác định', class: 'secondary' };
        return (
            <span className={`status-badge status-${statusInfo.class}`}>
                {statusInfo.label}
            </span>
        );
    };

    const current = user && result?.id === id && result.user === user
        ? result
        : { status: user || authLoading ? 'loading' : 'error', appointment: null, message: 'Vui lòng đăng nhập để xem lịch hẹn.' };

    if (!current.appointment && current.status === 'loading') {
        return (
            <div className="success-page">
                <div className="container">
                    <div className="loading-container">
                        <div className="spinner-border text-primary" role="status">
                            <span className="visually-hidden">Loading...</span>
                        </div>
                        <p className="mt-3">Đang tải thông tin...</p>
                    </div>
                </div>
            </div>
        );
    }

    if (!current.appointment && current.notFound) {
        return (
            <div className="success-page">
                <div className="container">
                    <div className="success-content" role="alert">
                        <h1 className="success-title">Không tìm thấy lịch hẹn</h1>
                        <p className="success-message">Vui lòng kiểm tra lại mã lịch hẹn hoặc xem lịch sử đặt lịch trong hồ sơ.</p>
                        <div className="action-buttons">
                            <button className="btn btn-primary" onClick={() => navigate('/profile')}>
                                <i className="bi bi-person-circle"></i>
                                Xem hồ sơ
                            </button>
                            <button className="btn btn-outline" onClick={() => navigate('/')}>
                                <i className="bi bi-house-fill"></i>
                                Về trang chủ
                            </button>
                        </div>
                    </div>
                </div>
            </div>
        );
    }

    if (!current.appointment) {
        return (
            <div className="success-page">
                <div className="container">
                    <div className="success-content" role="alert">
                        <h1 className="success-title">Chưa hiển thị được lịch hẹn</h1>
                        <p className="success-message">
                            {current.message}
                            {user && ` Lịch hẹn mã #${id} có thể đã được tạo; vui lòng thử tải lại hoặc kiểm tra trong hồ sơ.`}
                        </p>
                        <div className="action-buttons">
                            <button className="btn btn-primary" onClick={() => setReloadNonce((n) => n + 1)}>
                                <i className="bi bi-arrow-clockwise"></i>
                                Thử tải lại
                            </button>
                            <button className="btn btn-outline" onClick={() => navigate('/profile')}>
                                <i className="bi bi-person-circle"></i>
                                Xem hồ sơ
                            </button>
                        </div>
                    </div>
                </div>
            </div>
        );
    }

    const appointment = current.appointment;
    const patientName = appointment.patientResponse && appointment.patientResponse.fullName;
    const doctor = appointment.doctorResponse;
    const healthPlan = appointment.healthPlanResponse;
    // Lịch dịch vụ (DICH_VU/XET_NGHIEM): giờ là giờ đến tiếp nhận; thu tại quầy — không suy ra đã thanh toán
    const isServiceAppointment = !(doctor && doctor.fullName) && !!(healthPlan && healthPlan.name);
    const time = normalizeTime(appointment.time);
    const fee = formatFee(appointment.totalAmount);
    const confirmed = appointment.status === 'DA_XAC_NHAN';

    return (
        <div className="success-page">
            <div className="container">
                <div className="success-content">
                    {/* Success Icon */}
                    <div className="success-icon">
                        <i className={`bi ${confirmed ? 'bi-check-circle-fill' : 'bi-info-circle-fill'}`}></i>
                    </div>

                    {/* Success Message */}
                    <h1 className="success-title">{confirmed ? 'Đặt lịch thành công!' : 'Thông tin lịch hẹn'}</h1>
                    {confirmed && (
                        <p className="success-message">
                            Cảm ơn bạn đã đặt lịch khám tại Phòng khám đa khoa thông minh.
                            Vui lòng đến phòng khám đúng giờ hẹn.
                        </p>
                    )}

                    {/* Trạng thái đồng bộ với máy chủ */}
                    {current.status === 'loading' && (
                        <p className="success-message" role="status">Đang cập nhật trạng thái mới nhất của lịch hẹn...</p>
                    )}
                    {current.status === 'error' && (
                        <div className="success-message" role="alert">
                            <p>
                                {current.message} Chưa cập nhật được trạng thái mới nhất của lịch hẹn #{id}.
                                Thông tin dưới đây là lần tải gần nhất.
                            </p>
                            <button className="btn btn-primary" onClick={() => setReloadNonce((n) => n + 1)}>
                                <i className="bi bi-arrow-clockwise"></i>
                                Thử tải lại
                            </button>
                        </div>
                    )}

                    {/* Appointment Details Card */}
                    <div className="appointment-details-card">
                        <div className="card-header">
                            <h2>
                                <i className="bi bi-calendar-check"></i>
                                Thông tin lịch hẹn
                            </h2>
                            {getStatusBadge(appointment.status)}
                        </div>

                        <div className="card-body">
                            <div className="info-grid">
                                {/* Mã lịch hẹn */}
                                <div className="info-item">
                                    <div className="info-label">
                                        <i className="bi bi-hash"></i>
                                        Mã lịch hẹn
                                    </div>
                                    <div className="info-value">#{appointment.id}</div>
                                </div>

                                {/* Bệnh nhân */}
                                <div className="info-item">
                                    <div className="info-label">
                                        <i className="bi bi-person-fill"></i>
                                        Bệnh nhân
                                    </div>
                                    <div className="info-value">{patientName || 'N/A'}</div>
                                </div>

                                {/* Ngày khám */}
                                <div className="info-item">
                                    <div className="info-label">
                                        <i className="bi bi-calendar3"></i>
                                        Ngày khám
                                    </div>
                                    <div className="info-value highlight">{formatYmd(appointment.date) || appointment.date || 'N/A'}</div>
                                </div>

                                {/* Giờ khám */}
                                <div className="info-item">
                                    <div className="info-label">
                                        <i className="bi bi-clock-fill"></i>
                                        {isServiceAppointment ? 'Giờ đến tiếp nhận' : 'Giờ khám'}
                                    </div>
                                    <div className="info-value highlight">{time ? timeLabel(time) : (appointment.time || 'N/A')}</div>
                                </div>

                                {/* Bác sĩ */}
                                {doctor && doctor.fullName && (
                                    <div className="info-item">
                                        <div className="info-label">
                                            <i className="bi bi-person-badge"></i>
                                            Bác sĩ
                                        </div>
                                        <div className="info-value">{doctor.fullName}{doctor.position ? ` - ${doctor.position}` : ''}</div>
                                    </div>
                                )}

                                {/* Dịch vụ (gói khám hoặc xét nghiệm) */}
                                {healthPlan && healthPlan.name && (
                                    <div className="info-item">
                                        <div className="info-label">
                                            <i className="bi bi-box-seam"></i>
                                            Dịch vụ
                                        </div>
                                        <div className="info-value">{healthPlan.name}</div>
                                    </div>
                                )}

                                {/* Phí khám (từ backend) */}
                                <div className="info-item">
                                    <div className="info-label">
                                        <i className="bi bi-cash-coin"></i>
                                        {isServiceAppointment ? 'Giá dịch vụ (thanh toán tại quầy)' : 'Phí khám'}
                                    </div>
                                    <div className="info-value">{fee ?? 'Chưa có thông tin'}</div>
                                </div>

                                {/* Triệu chứng */}
                                {appointment.symptoms && (
                                    <div className="info-item full-width">
                                        <div className="info-label">
                                            <i className="bi bi-file-medical"></i>
                                            Triệu chứng
                                        </div>
                                        <div className="info-value">{appointment.symptoms}</div>
                                    </div>
                                )}
                            </div>
                        </div>
                    </div>

                    {/* Important Notes */}
                    <div className="notes-card">
                        <h3>
                            <i className="bi bi-exclamation-circle"></i>
                            Lưu ý quan trọng
                        </h3>
                        <ul>
                            <li>Vui lòng đến phòng khám trước giờ hẹn 15 phút để làm thủ tục</li>
                            <li>Mang theo CMND/CCCD và sổ khám bệnh (nếu có)</li>
                            <li>Nếu cần hủy hoặc thay đổi lịch hẹn, vui lòng liên hệ trước 24 giờ</li>
                            <li>Hotline: <a href={telHref(CONTACT_INFO.hotline)}><strong>{CONTACT_INFO.hotline}</strong></a></li>
                        </ul>
                    </div>

                    {/* Action Buttons */}
                    <div className="action-buttons">
                        <button
                            className="btn btn-primary"
                            onClick={() => navigate('/profile')}
                        >
                            <i className="bi bi-person-circle"></i>
                            Xem hồ sơ bệnh án
                        </button>
                        <button
                            className="btn btn-outline"
                            onClick={() => navigate('/')}
                        >
                            <i className="bi bi-house-fill"></i>
                            Về trang chủ
                        </button>
                    </div>
                </div>
            </div>
        </div>
    );
};

export default AppointmentSuccessPage;
