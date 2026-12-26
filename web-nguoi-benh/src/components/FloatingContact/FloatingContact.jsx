import { useEffect, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { CONTACT_INFO, telHref } from '../../config/contactInfo';
import './FloatingContact.css';

// Thanh liên hệ nhanh bên phải màn hình: Đường dây nóng, Đặt lịch ngay, Zalo.
// Nằm góc dưới bên phải. Ở đầu trang chỉ lộ các tab biểu tượng nhỏ sát mép; cuộn xuống thì cả ba tab cùng dài dần ra, đều nhau,
// và hiện chữ. --reveal chạy tuyến tính 0 → 1 và đạt 1 khi cuộn tới khoảng 2/3 độ dài trang.
const REVEAL_AT = 2 / 3; // tỉ lệ độ dài trang cuộn được tại đó thanh hiện đầy đủ
const REVEAL_FALLBACK = 900; // dùng khi chưa đo được chiều dài trang (px)

const revealProgress = () => {
    const doc = document.documentElement;
    const scrollable = Math.max(doc.scrollHeight, document.body.scrollHeight) - window.innerHeight;
    const distance = scrollable > 0 ? scrollable * REVEAL_AT : REVEAL_FALLBACK;
    return Math.min(1, Math.max(0, window.scrollY / distance));
};

const FloatingContact = () => {
    const navigate = useNavigate();
    const barRef = useRef(null);

    useEffect(() => {
        let frame = 0;
        const update = () => {
            frame = 0;
            barRef.current?.style.setProperty('--reveal', revealProgress().toFixed(3));
        };
        const onScroll = () => {
            if (!frame) frame = requestAnimationFrame(update);
        };
        update();
        window.addEventListener('scroll', onScroll, { passive: true });
        window.addEventListener('resize', onScroll);
        return () => {
            window.removeEventListener('scroll', onScroll);
            window.removeEventListener('resize', onScroll);
            if (frame) cancelAnimationFrame(frame);
        };
    }, []);

    return (
        <nav className="floating-contact" ref={barRef} aria-label="Liên hệ nhanh">
            <a className="fc-item fc-phone" href={telHref(CONTACT_INFO.hotline)} aria-label={`Gọi đường dây nóng ${CONTACT_INFO.hotline}`}>
                <span className="fc-icon"><i className="bi bi-telephone-outbound-fill"></i></span>
                <span className="fc-label">{CONTACT_INFO.hotline}</span>
            </a>
            <button type="button" className="fc-item fc-book" onClick={() => navigate('/dat-lich')} aria-label="Đặt lịch khám ngay">
                <span className="fc-icon"><i className="bi bi-calendar2-check-fill"></i></span>
                <span className="fc-label">Đặt Lịch Ngay</span>
            </button>
            <button type="button" className="fc-item fc-zalo" onClick={() => navigate('/zalo')} aria-label="Chat qua Zalo">
                <span className="fc-icon"><span className="fc-zalo-mark">Zalo</span></span>
                <span className="fc-label">Chat Zalo</span>
            </button>
        </nav>
    );
};

export default FloatingContact;
