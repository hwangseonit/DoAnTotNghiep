import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { isD8PkgEnabled } from '../../d8pkg/featureFlag';
import imgTuVan from '../../assets/images/home/hero-tu-van.jpg';
import imgXetNghiem from '../../assets/images/home/hero-xet-nghiem.jpg';
import imgDoiNgu from '../../assets/images/home/hero-doi-ngu.jpg';
import './Carousel.css';

const AUTOPLAY_MS = 6000;

/**
 * Slider đầu trang chủ. Bố cục chia đôi: chữ và nút bên trái, ảnh thật bên phải (không đè chữ lên mặt người). Nền bên trái là chính ảnh của slide được làm mờ và phủ lớp tối nhẹ (không gian của ảnh) nên liền mạch với ảnh nét.
 * Mỗi slide có thông điệp và nút dẫn tới đúng việc người dùng cần làm. Tự chuyển sau 6 giây, dừng khi rê chuột/đang focus trong slider,
 * có nút tạm dừng, và không tự chạy nếu người dùng bật "giảm chuyển động". Ảnh: Pexels, xem assets/images/home/CREDITS.txt.
 */
const buildSlides = (pkgEnabled) => [
    {
        id: 'dat-lich',
        eyebrow: 'Phòng Khám Đa Khoa Thông Minh',
        title: 'Sức Khỏe Của Bạn, Ưu Tiên Của Chúng Tôi',
        text: 'Đặt lịch khám theo bác sĩ trực tuyến, theo dõi lịch hẹn, hồ sơ bệnh án và kết quả xét nghiệm ngay trên một nền tảng.',
        image: imgTuVan,
        alt: 'Bác sĩ trao đổi với bệnh nhân trong phòng khám sáng sủa',
        primary: { label: 'Đặt Lịch Khám', to: '/dat-lich' },
        secondary: { label: 'Liên Hệ Với Chúng Tôi', to: '/contact' },
    },
    {
        id: 'goi-kham',
        eyebrow: 'Gói Khám Và Xét Nghiệm',
        title: 'Khám Sức Khỏe Trọn Gói, Quy Trình Rõ Ràng',
        text: 'Chọn gói khám phù hợp, đặt lịch trực tuyến và đến đúng giờ hẹn. Xét nghiệm và gặp bác sĩ lần lượt theo một quy trình rõ ràng.',
        image: imgXetNghiem,
        alt: 'Kỹ thuật viên vận hành máy phân tích xét nghiệm trong phòng xét nghiệm hiện đại',
        primary: pkgEnabled ? { label: 'Xem Các Gói Khám', to: '/goi-kham' } : { label: 'Xem Dịch Vụ Khám', to: '/services' },
        secondary: pkgEnabled ? { label: 'Dịch Vụ Y Tế', to: '/services' } : { label: 'Đặt Lịch Khám', to: '/dat-lich' },
    },
    {
        id: 'bac-si',
        eyebrow: 'Đội Ngũ Bác Sĩ',
        title: 'Đội Ngũ Bác Sĩ Tận Tâm Đồng Hành Cùng Bạn',
        text: 'Xem thông tin từng bác sĩ, chọn chuyên khoa và khung giờ phù hợp rồi đặt lịch ngay trên trang.',
        image: imgDoiNgu,
        alt: 'Đội ngũ bác sĩ và điều dưỡng đứng cạnh nhau, mỉm cười',
        primary: { label: 'Gặp Đội Ngũ Bác Sĩ', to: '/doctors' },
        secondary: { label: 'Đặt Lịch Khám', to: '/dat-lich' },
    },
];

const prefersReducedMotion = () =>
    typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

const Carousel = () => {
    const slides = useMemo(() => buildSlides(isD8PkgEnabled()), []);
    const [current, setCurrent] = useState(0);
    const [paused, setPaused] = useState(prefersReducedMotion);
    const [hovered, setHovered] = useState(false);
    const [focused, setFocused] = useState(false);

    const running = !paused && !hovered && !focused;

    // Mỗi lần đổi slide (kể cả bấm tay) bộ đếm được tính lại từ đầu
    useEffect(() => {
        if (!running) return undefined;
        const timer = setTimeout(() => setCurrent((c) => (c + 1) % slides.length), AUTOPLAY_MS);
        return () => clearTimeout(timer);
    }, [running, current, slides.length]);

    const go = (index) => setCurrent((index + slides.length) % slides.length);

    return (
        <section
            className="hero-carousel"
            aria-roledescription="carousel"
            aria-label="Giới thiệu phòng khám"
            onMouseEnter={() => setHovered(true)}
            onMouseLeave={() => setHovered(false)}
            onFocus={() => setFocused(true)}
            onBlur={(e) => {
                if (!e.currentTarget.contains(e.relatedTarget)) setFocused(false);
            }}
        >
            <div className="hero-slides" aria-live={running ? 'off' : 'polite'}>
                {slides.map((slide, index) => {
                    const active = index === current;
                    const Heading = active ? 'h1' : 'h2';
                    return (
                        <div
                            key={slide.id}
                            className={`hero-slide ${active ? 'is-active' : ''}`}
                            role="group"
                            aria-roledescription="slide"
                            aria-label={`${index + 1} trên ${slides.length}`}
                            aria-hidden={!active}
                            style={{ '--hero-img': `url(${slide.image})` }}
                        >
                            <div className="hero-copy">
                                <p className="hero-eyebrow">{slide.eyebrow}</p>
                                <Heading className="hero-title">{slide.title}</Heading>
                                <p className="hero-text">{slide.text}</p>
                                <div className="hero-actions">
                                    <Link to={slide.primary.to} className="hero-btn hero-btn-primary" tabIndex={active ? undefined : -1}>
                                        {slide.primary.label}
                                    </Link>
                                    <Link to={slide.secondary.to} className="hero-btn hero-btn-outline" tabIndex={active ? undefined : -1}>
                                        {slide.secondary.label}
                                    </Link>
                                </div>
                            </div>
                            <div className="hero-media">
                                <img
                                    src={slide.image}
                                    alt={slide.alt}
                                    width="1280"
                                    height="960"
                                    loading={index === 0 ? 'eager' : 'lazy'}
                                    fetchPriority={index === 0 ? 'high' : undefined}
                                    decoding="async"
                                />
                            </div>
                        </div>
                    );
                })}
            </div>

            <div className="hero-controls">
                <button type="button" className="hero-arrow" onClick={() => go(current - 1)} aria-label="Slide trước">
                    <i className="bi bi-chevron-left" aria-hidden="true"></i>
                </button>
                <div className="hero-dots" role="group" aria-label="Chọn slide">
                    {slides.map((slide, index) => (
                        <button
                            key={slide.id}
                            type="button"
                            className={`hero-dot ${index === current ? 'is-active' : ''}`}
                            onClick={() => go(index)}
                            aria-label={`Chuyển đến slide ${index + 1}: ${slide.eyebrow}`}
                            aria-current={index === current ? 'true' : undefined}
                        >
                            <span aria-hidden="true"></span>
                        </button>
                    ))}
                </div>
                <button type="button" className="hero-arrow" onClick={() => go(current + 1)} aria-label="Slide sau">
                    <i className="bi bi-chevron-right" aria-hidden="true"></i>
                </button>
                <button
                    type="button"
                    className="hero-arrow hero-pause"
                    onClick={() => setPaused((p) => !p)}
                    aria-pressed={paused}
                    aria-label={paused ? 'Tiếp tục tự chuyển slide' : 'Tạm dừng tự chuyển slide'}
                >
                    <i className={`bi ${paused ? 'bi-play-fill' : 'bi-pause-fill'}`} aria-hidden="true"></i>
                </button>
            </div>
        </section>
    );
};

export default Carousel;
