import { useAIAssistant } from '../AIAssistant/useAIAssistant';
import { Link } from 'react-router-dom';
import bookingImg from '../../assets/images/home/cs-booking.jpg';
import resultsImg from '../../assets/images/home/cs-results.jpg';
import pricingImg from '../../assets/images/home/cs-pricing.jpg';
import consultImg from '../../assets/images/home/cs-consult.jpg';
import './CustomerServices.css';

// Bốn tiện ích số cho khách hàng. Ảnh lưu cục bộ (Pexels, xem assets/images/home/CREDITS.txt), không tải từ máy chủ ngoài.
const CUSTOMER_SERVICES = [
    {
        id: 0,
        icon: 'bi bi-calendar2-check',
        title: 'Đặt lịch khám, lấy mẫu tại nhà',
        description:
            'Đặt lịch lấy mẫu tại nhà hoặc đặt lịch khám chữa bệnh tại Phòng khám đa khoa thông minh, chọn ngày và giờ phù hợp ngay trên website.',
        buttonText: 'Đặt lịch',
        buttonLink: '/dat-lich',
        image: bookingImg,
        imageAlt: 'Nhân viên quầy tiếp nhận hướng dẫn khách chọn lịch hẹn',
        color: '#f58220',
    },
    {
        id: 1,
        icon: 'bi bi-file-earmark-medical',
        title: 'Tra cứu kết quả',
        description:
            'Xem kết quả sau khi sử dụng dịch vụ y tế tại Phòng khám đa khoa thông minh trong hồ sơ của bạn, mọi lúc mọi nơi.',
        buttonText: 'Tra cứu',
        buttonLink: '/profile',
        image: resultsImg,
        imageAlt: 'Bác sĩ cầm phim chụp để giải thích kết quả',
        color: '#0e9aa7',
    },
    {
        id: 2,
        icon: 'bi bi-receipt',
        title: 'Bảng giá dịch vụ',
        description:
            'Tra cứu giá các dịch vụ y tế và gói khám của Phòng khám đa khoa thông minh để chủ động chuẩn bị trước khi đến.',
        buttonText: 'Xem bảng giá',
        buttonLink: '/services',
        image: pricingImg,
        imageAlt: 'Khách thanh toán tại quầy thu ngân',
        color: '#e8833a',
    },
    {
        id: 3,
        icon: 'bi bi-chat-heart',
        title: 'Hỏi đáp tư vấn',
        description:
            'Đặt câu hỏi và nhận hướng dẫn, giải đáp thắc mắc nhanh chóng từ trợ lý ảo của phòng khám.',
        buttonText: 'Đặt câu hỏi',
        buttonLink: '/ai-chat',
        image: consultImg,
        imageAlt: 'Nhân viên y tế trao đổi và tư vấn cho khách bằng máy tính bảng',
        color: '#2f9e6b',
    },
];

const CustomerServices = () => {
    const { open: openAssistant } = useAIAssistant();
    return (
        <section className="cs-section" aria-labelledby="cs-title">
            <span className="cs-orb cs-orb-a" aria-hidden="true"></span>
            <span className="cs-orb cs-orb-b" aria-hidden="true"></span>
            <div className="container">
                <header className="cs-head">
                    <span className="cs-eyebrow">
                        <i className="bi bi-stars" aria-hidden="true"></i> Tiện ích số
                    </span>
                    <h2 id="cs-title">Tiện Ích Cho Khách Hàng</h2>
                    <p>Đặt lịch, tra cứu kết quả, xem giá và được giải đáp thắc mắc ngay trên một nền tảng.</p>
                </header>

                <div className="cs-grid">
                    {CUSTOMER_SERVICES.map((service, index) => (
                        <Link
                            key={service.id}
                            to={service.buttonLink}
                            className="cs-card"
                            style={{ '--cs-accent': service.color }}
                            aria-label={`${service.title}: ${service.buttonText}`}
                            onClick={service.buttonLink === '/ai-chat' ? (e) => { e.preventDefault(); openAssistant(); } : undefined}
                        >
                            <div className="cs-media">
                                <img src={service.image} alt={service.imageAlt} loading="lazy" />
                                <span className="cs-index" aria-hidden="true">{String(index + 1).padStart(2, '0')}</span>
                                <span className="cs-badge" aria-hidden="true">
                                    <i className={service.icon}></i>
                                </span>
                            </div>
                            <div className="cs-body">
                                <h3>{service.title}</h3>
                                <p>{service.description}</p>
                                <span className="cs-cta">
                                    {service.buttonText} <i className="bi bi-arrow-right" aria-hidden="true"></i>
                                </span>
                            </div>
                        </Link>
                    ))}
                </div>
            </div>
        </section>
    );
};

export default CustomerServices;
