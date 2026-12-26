import { useState, useEffect, useRef } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { toast } from 'sonner';
import { useAuth } from '../../contexts/AuthContext';
import authService from '../../services/authService';
import './Auth.css';

// OTP-1: mã OTP là đúng 6 chữ số (giữ số 0 đầu)
const OTP_CODE_PATTERN = /^\d{6}$/;
// Mã lỗi backend khiến challenge hiện hành không còn dùng được: phải xin mã mới (không tự xin)
const CHALLENGE_GONE_CODES = ['OTP_400_EXPIRED', 'OTP_400_LOCKED'];

const Login = () => {
    const navigate = useNavigate();
    const { login } = useAuth();

    const [loginType, setLoginType] = useState('password'); // 'password' or 'otp'
    const [formData, setFormData] = useState({
        phone: '',
        password: '',
        otp: '',
    });
    const [step, setStep] = useState(1); // 1: nhập phone, 2: nhập OTP
    const [loading, setLoading] = useState(false);
    const [countdown, setCountdown] = useState(0); // Thời gian chờ gửi lại OTP do server quyết định (giây)
    const countdownInterval = useRef(null);
    // OTP-1: challenge của lần xin mã hiện hành { phone, challengeId, expiresInSeconds }; null = cần xin mã
    const [challenge, setChallenge] = useState(null);
    // Mỗi lần xin mã/đổi SĐT/đổi kiểu đăng nhập/unmount tăng số phiên; response thuộc phiên cũ bị bỏ.
    // OTP-1-fix1: số phiên được kiểm NGAY trước khi commit phiên đăng nhập (AuthContext.login isCurrent), không chỉ sau await.
    const otpSession = useRef(0);
    // OTP-1-fix1: timer điều hướng sau đăng nhập; bị hủy khi đổi ngữ cảnh hoặc unmount
    const navigateTimer = useRef(null);

    const clearNavigateTimer = () => {
        if (navigateTimer.current) {
            clearTimeout(navigateTimer.current);
            navigateTimer.current = null;
        }
    };

    // Cleanup countdown, timer điều hướng và vô hiệu response OTP đang chờ khi component unmount
    useEffect(() => {
        return () => {
            otpSession.current += 1;
            if (countdownInterval.current) {
                clearInterval(countdownInterval.current);
            }
            if (navigateTimer.current) {
                clearTimeout(navigateTimer.current);
            }
        };
    }, []);

    const stopCountdown = () => {
        setCountdown(0);
        if (countdownInterval.current) {
            clearInterval(countdownInterval.current);
            countdownInterval.current = null;
        }
    };

    // Bắt đầu đếm ngược theo số giây server trả về (cooldown gửi lại, tách khỏi hạn dùng mã)
    const startCountdown = (seconds) => {
        if (countdownInterval.current) {
            clearInterval(countdownInterval.current);
        }
        if (!(seconds > 0)) {
            setCountdown(0);
            return;
        }
        setCountdown(seconds);
        countdownInterval.current = setInterval(() => {
            setCountdown((prev) => {
                if (prev <= 1) {
                    clearInterval(countdownInterval.current);
                    countdownInterval.current = null;
                    return 0;
                }
                return prev - 1;
            });
        }, 1000);
    };

    // Format thời gian countdown (mm:ss)
    const formatCountdown = (seconds) => {
        const minutes = Math.floor(seconds / 60);
        const secs = seconds % 60;
        return `${minutes}:${secs.toString().padStart(2, '0')}`;
    };

    const handleChange = (e) => {
        const { name, value } = e.target;
        if (loginType === 'otp' && name === 'phone' && value !== formData.phone) {
            // Đổi SĐT: challenge cũ không còn thuộc số mới
            otpSession.current += 1;
            setChallenge(null);
            clearNavigateTimer();
        }
        setFormData({
            ...formData,
            [name]: value,
        });
    };

    const handlePasswordLogin = async (e) => {
        e.preventDefault();
        setLoading(true);

        try {
            await login(formData.phone, formData.password, 'PASSWORD');
            toast.success('Đăng nhập thành công!');
            clearNavigateTimer();
            navigateTimer.current = setTimeout(() => {
                navigateTimer.current = null;
                navigate('/');
            }, 800);
        } catch (err) {
            toast.error(err.message || 'Đăng nhập thất bại. Vui lòng kiểm tra lại thông tin.');
        } finally {
            setLoading(false);
        }
    };

    // Xin mã OTP (lần đầu hoặc gửi lại). Không tự thử lại khi lỗi hoặc kết quả chưa rõ.
    const requestOtp = async (isResend) => {
        if (countdown > 0) {
            toast.warning(`Vui lòng đợi ${formatCountdown(countdown)} để gửi lại OTP`);
            return;
        }
        const phone = formData.phone;
        const session = ++otpSession.current;
        setLoading(true);

        try {
            const response = await authService.sendLoginOTP(phone);
            if (session !== otpSession.current) return; // kết quả của phiên cũ: bỏ
            const data = response && response.data;
            if (!data || typeof data.challengeId !== 'string' || !data.challengeId) {
                toast.error('Không nhận được mã phiên OTP từ máy chủ. Vui lòng thử lại.');
                return;
            }
            setChallenge({ phone, challengeId: data.challengeId, expiresInSeconds: data.expiresInSeconds });
            setFormData((prev) => ({ ...prev, otp: '' }));
            setStep(2);
            startCountdown(Number(data.resendAfterSeconds));
            toast.success(isResend
                ? 'Đã yêu cầu mã OTP mới. Nếu số điện thoại đã đăng ký, mã sẽ được gửi đến số này.'
                : 'Nếu số điện thoại đã đăng ký, mã OTP đã được gửi đến số này.');
        } catch (err) {
            if (session !== otpSession.current) return;
            if (err && err.status === 429 && err.retryAfterSeconds > 0) {
                startCountdown(err.retryAfterSeconds);
            }
            toast.error((err && err.message) || 'Gửi OTP thất bại. Vui lòng thử lại.');
        } finally {
            if (session === otpSession.current) setLoading(false);
        }
    };

    const handleSendOTP = (e) => {
        e.preventDefault();
        requestOtp(false);
    };

    const handleResendOTP = () => {
        requestOtp(true);
    };

    const handleOTPLogin = async (e) => {
        e.preventDefault();
        if (!challenge) {
            toast.error('Mã OTP không còn hiệu lực. Vui lòng gửi lại mã OTP.');
            return;
        }
        if (!OTP_CODE_PATTERN.test(formData.otp)) {
            toast.error('Mã OTP gồm đúng 6 chữ số.');
            return;
        }
        const session = otpSession.current;
        const isCurrent = () => session === otpSession.current;
        const current = challenge;
        setLoading(true);

        try {
            // AuthContext chỉ ghi localStorage/setUser nếu isCurrent() còn đúng ngay trước khi ghi; ngược lại trả null
            const response = await login(current.phone, formData.otp, 'OTP', current.challengeId, isCurrent);
            if (!response || !isCurrent()) return;
            toast.success('Đăng nhập thành công!');
            clearNavigateTimer();
            navigateTimer.current = setTimeout(() => {
                navigateTimer.current = null;
                if (isCurrent()) navigate('/');
            }, 800);
        } catch (err) {
            if (session !== otpSession.current) return;
            if (err && CHALLENGE_GONE_CODES.includes(err.code)) {
                setChallenge(null);
            }
            toast.error((err && err.message) || 'Mã OTP không chính xác. Vui lòng thử lại.');
        } finally {
            if (session === otpSession.current) setLoading(false);
        }
    };

    const switchLoginType = () => {
        otpSession.current += 1; // rời ngữ cảnh OTP: bỏ mọi response đang chờ
        setLoginType(loginType === 'password' ? 'otp' : 'password');
        setFormData({ phone: '', password: '', otp: '' });
        setStep(1);
        setChallenge(null);
        setLoading(false);
        stopCountdown();
        clearNavigateTimer();
    };

    // Quay lại bước nhập SĐT (đổi số): bỏ challenge và response đang chờ; cooldown của server vẫn áp nếu gửi lại
    const changePhone = () => {
        otpSession.current += 1;
        setChallenge(null);
        setFormData((prev) => ({ ...prev, otp: '' }));
        setStep(1);
        setLoading(false);
        clearNavigateTimer();
    };

    return (
        <div className="auth-container">
            <div className="auth-card">
                <div className="auth-header">
                    <Link to="/" className="auth-logo">
                        <img src="/logo_only.png" alt="Logo" />
                    </Link>
                    <h1>Phòng Khám Đa Khoa Thông Minh</h1>
                </div>

                {loginType === 'password' ? (
                    <form onSubmit={handlePasswordLogin} className="auth-form">
                        <div className="form-group">
                            <label htmlFor="phone">Số điện thoại</label>
                            <input
                                type="tel"
                                id="phone"
                                name="phone"
                                className="form-control"
                                placeholder="Nhập số điện thoại"
                                value={formData.phone}
                                onChange={handleChange}
                                required
                                disabled={loading}
                            />
                        </div>

                        <div className="form-group">
                            <label htmlFor="password">Mật khẩu</label>
                            <input
                                type="password"
                                id="password"
                                name="password"
                                className="form-control"
                                placeholder="Nhập mật khẩu"
                                value={formData.password}
                                onChange={handleChange}
                                required
                                disabled={loading}
                            />
                        </div>

                        <button type="submit" className="btn-submit" disabled={loading}>
                            {loading ? 'Đang xử lý...' : 'Đăng nhập'}
                        </button>

                        <div className="auth-switch-mode">
                            <button type="button" onClick={switchLoginType} disabled={loading}>
                                Đăng nhập bằng OTP
                            </button>
                        </div>
                    </form>
                ) : (
                    <>
                        {step === 1 ? (
                            <form onSubmit={handleSendOTP} className="auth-form">
                                <div className="form-group">
                                    <label htmlFor="phone-otp">Số điện thoại</label>
                                    <input
                                        type="tel"
                                        id="phone-otp"
                                        name="phone"
                                        className="form-control"
                                        placeholder="Nhập số điện thoại"
                                        value={formData.phone}
                                        onChange={handleChange}
                                        required
                                        disabled={loading}
                                    />
                                </div>

                                <button type="submit" className="btn-submit" disabled={loading || countdown > 0}>
                                    {loading ? 'Đang gửi...' : countdown > 0 ? `Đợi ${formatCountdown(countdown)}` : 'Gửi mã OTP'}
                                </button>

                                {countdown > 0 && (
                                    <div className="countdown-notice">
                                        <small>Bạn có thể gửi lại OTP sau {formatCountdown(countdown)}</small>
                                    </div>
                                )}

                                <div className="auth-switch-mode">
                                    <button type="button" onClick={switchLoginType}>
                                        Đăng nhập bằng mật khẩu
                                    </button>
                                </div>
                            </form>
                        ) : (
                            <form onSubmit={handleOTPLogin} className="auth-form">
                                <div className="form-group">
                                    <label htmlFor="otp">Mã OTP</label>
                                    <input
                                        type="text"
                                        id="otp"
                                        name="otp"
                                        className="form-control"
                                        placeholder="Nhập mã OTP"
                                        value={formData.otp}
                                        onChange={handleChange}
                                        required
                                        disabled={loading}
                                        maxLength={6}
                                        inputMode="numeric"
                                        autoComplete="one-time-code"
                                    />
                                    <small className="form-text pt-3">
                                        {challenge
                                            ? `Nếu số ${challenge.phone} đã đăng ký, mã OTP đã được gửi đến số này`
                                                + (challenge.expiresInSeconds > 0
                                                    ? ` (hiệu lực ${Math.ceil(challenge.expiresInSeconds / 60)} phút).`
                                                    : '.')
                                            : 'Mã OTP không còn hiệu lực. Vui lòng gửi lại mã OTP.'}
                                    </small>
                                </div>

                                <button type="submit" className="btn-submit" disabled={loading || !challenge}>
                                    {loading ? 'Đang xác thực...' : 'Xác nhận'}
                                </button>

                                <div className="auth-actions">
                                    <button
                                        type="button"
                                        className="btn-link"
                                        onClick={handleResendOTP}
                                        disabled={loading || countdown > 0}
                                    >
                                        {countdown > 0 ? `Gửi lại sau ${formatCountdown(countdown)}` : 'Gửi lại mã OTP'}
                                    </button>
                                    <button type="button" className="btn-link" onClick={changePhone}>
                                        Đổi số điện thoại
                                    </button>
                                    <button type="button" className="btn-link" onClick={switchLoginType}>
                                        Đăng nhập bằng mật khẩu
                                    </button>
                                </div>

                                {countdown > 0 && (
                                    <div className="countdown-notice">
                                        <small>⏱️ Vui lòng đợi {formatCountdown(countdown)} để gửi lại OTP</small>
                                    </div>
                                )}
                            </form>
                        )}
                    </>
                )}

                <div className="auth-footer">
                    <p>
                        Chưa có tài khoản? <Link to="/register">Đăng ký ngay</Link>
                    </p>
                </div>
            </div>
        </div>
    );
};

export default Login;
