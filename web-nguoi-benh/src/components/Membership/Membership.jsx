import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { toast } from 'sonner';
import clinicImg from '../../assets/images/home/mb-clinic.jpg';
import careImg from '../../assets/images/home/mb-care.jpg';
import './Membership.css';

// Ảnh lưu cục bộ (Pexels, xem assets/images/home/CREDITS.txt), không tải từ máy chủ ngoài.
const MEMBER_BENEFITS = [
    { id: 1, icon: 'bi bi-journal-medical', text: 'Theo dõi lịch sử khám chữa bệnh' },
    { id: 2, icon: 'bi bi-calendar2-heart', text: 'Được đăng ký khám và tái khám với chuyên gia' },
    { id: 3, icon: 'bi bi-file-earmark-medical', text: 'Tra cứu kết quả nhanh chóng và chi tiết' },
    { id: 4, icon: 'bi bi-bell', text: 'Nhận thông báo quan trọng và video mới' },
    { id: 5, icon: 'bi bi-gift', text: 'Được đăng ký các gói khám độc quyền' },
];

const Membership = () => {
    const navigate = useNavigate();
    const [email, setEmail] = useState('');
    const [isSubmitting, setIsSubmitting] = useState(false);

    const handleSubmit = async (e) => {
        e.preventDefault();

        if (!email) {
            toast.error('Vui lòng nhập email của bạn');
            return;
        }

        const emailRegex = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
        if (!emailRegex.test(email)) {
            toast.error('Email không hợp lệ');
            return;
        }

        setIsSubmitting(true);

        // Giữ nguyên hành vi hiện có: chưa gọi API đăng ký nhận tin
        setTimeout(() => {
            toast.success('Đăng ký thành công! Chúng tôi sẽ liên hệ với bạn sớm.');
            setEmail('');
            setIsSubmitting(false);
        }, 1000);
    };

    return (
        <section className="mb-section" aria-labelledby="mb-title">
            <span className="mb-orb" aria-hidden="true"></span>
            <div className="container">
                <div className="mb-layout">
                    <div className="mb-visual">
                        <span className="mb-ring" aria-hidden="true"></span>
                        <div className="mb-photo mb-photo-main">
                            <img src={clinicImg} alt="Bác sĩ thăm khám cho bệnh nhân trong phòng khám sáng sủa" loading="lazy" />
                        </div>
                        <div className="mb-photo mb-photo-side">
                            <img src={careImg} alt="Bác sĩ thăm khám cho trẻ nhỏ" loading="lazy" />
                        </div>
                        <div className="mb-chip" aria-hidden="true">
                            <i className="bi bi-patch-check-fill"></i>
                            <span>
                                <strong>Thành viên</strong>
                                <small>Chăm sóc liên tục</small>
                            </span>
                        </div>
                    </div>

                    <div className="mb-content">
                        <span className="mb-eyebrow">
                            <i className="bi bi-heart-pulse" aria-hidden="true"></i> Quyền lợi thành viên
                        </span>
                        <h2 id="mb-title">
                            Ưu Đãi Thành Viên Của <span>Phòng Khám Đa Khoa Thông Minh</span>
                        </h2>

                        <ul className="mb-benefits">
                            {MEMBER_BENEFITS.map((benefit) => (
                                <li key={benefit.id} className="mb-benefit">
                                    <span className="mb-benefit-icon" aria-hidden="true">
                                        <i className={benefit.icon}></i>
                                    </span>
                                    <span>{benefit.text}</span>
                                </li>
                            ))}
                        </ul>

                        <form className="mb-form" onSubmit={handleSubmit} noValidate>
                            <label className="mb-form-title" htmlFor="mb-email">
                                Đăng ký email để nhận tin tức sức khỏe
                            </label>
                            <div className="mb-form-row">
                                <input
                                    id="mb-email"
                                    type="email"
                                    className="mb-input"
                                    placeholder="Nhập email của bạn"
                                    value={email}
                                    onChange={(e) => setEmail(e.target.value)}
                                    disabled={isSubmitting}
                                />
                                <button type="submit" className="mb-btn mb-btn-primary" disabled={isSubmitting}>
                                    {isSubmitting ? 'Đang xử lý...' : 'Đăng ký thành viên'}
                                </button>
                            </div>
                            <button type="button" className="mb-btn mb-btn-ghost" onClick={() => navigate('/contact')}>
                                <i className="bi bi-telephone" aria-hidden="true"></i> Liên hệ chúng tôi
                            </button>
                        </form>
                    </div>
                </div>
            </div>
        </section>
    );
};

export default Membership;
