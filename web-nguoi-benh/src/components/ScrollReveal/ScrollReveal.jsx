import { useLayoutEffect } from 'react';
import './ScrollReveal.css';

// Hiệu ứng hiện dần khi cuộn tới: các khối (tiêu đề mục, thẻ, ảnh, chân trang) bay nhẹ lên và hiện ra lần lượt khi vào khung nhìn.
// Không sửa từng component: quét theo bộ chọn dưới đây, kể cả nội dung tải sau từ API (MutationObserver).
// Người dùng bật "giảm chuyển động" hoặc trình duyệt thiếu IntersectionObserver thì không áp hiệu ứng (nội dung hiện sẵn).
// Mọi khối (kể cả khối đang trong khung nhìn lúc tải trang) đều có hiệu ứng. AN TOÀN: CSS có bộ đếm giờ tự hiện lại sau vài giây
// (reveal-failsafe) nên dù mã JS lỗi hay trình duyệt không báo vị trí, nội dung cũng không bao giờ kẹt trong suốt.
// QUAN TRỌNG: phần tử đã nằm phía TRÊN khung nhìn (tải lại giữa trang, cuộn nhanh, nhảy tới mục bằng menu, quay lại trang) phải hiện ngay,
// nếu không nó sẽ vĩnh viễn trong suốt và bố cục "biến mất". Vì vậy ngoài IntersectionObserver còn có bước kiểm bằng vị trí khi cuộn.
const UP = [
    '.section-header',
    '.about-page .section-title',
    '.about-page .section-icon',
    '.about-page .about-eyebrow',
    '.about-page .about-heading',
    '.about-page .intro-text',
    '.customer-services .service-card',
    '.services-preview',
    '.departments-grid .department-item',
    '.services .row.gy-4 > [class*="col-"]',
    '.doctors .row.gy-4 > [class*="col-"]',
    '.news-grid .news-card',
    '.about-page .department-card',
    '.about-page .treatment-card',
    '.about-page .activity-card',
    '.contact-form-container',
    '.footer .footer-about',
    '.footer .footer-links',
].join(',');

const ZOOM = ['.about-page .facility-main', '.about-page .facility-item', '.contact-map-section'].join(',');

const MAX_STAGGER = 6;
const STAGGER_MS = 90;

const ScrollReveal = () => {
    useLayoutEffect(() => {
        const reduce = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
        if (reduce || typeof IntersectionObserver !== 'function') return undefined;

        const pending = new Set();

        const show = (el) => {
            if (!pending.has(el)) return;
            pending.delete(el);
            el.classList.add('reveal-run');
            io.unobserve(el);
        };

        // threshold 0: khối cao (cả mục dài hơn màn hình) chỉ cần lộ một phần là hiện; ngưỡng 0.1 cũ làm khối rất cao không bao giờ đạt
        // nếu chỉ lộ một dải mỏng, phải cuộn mới hiện.
        const io = new IntersectionObserver((entries) => {
            entries.forEach((entry) => {
                const top = entry.rootBounds ? entry.rootBounds.top : 0;
                const rect = entry.boundingClientRect;
                const passed = rect ? rect.bottom <= top : false; // đã nằm hẳn phía trên khung nhìn
                if (entry.isIntersecting || passed) show(entry.target);
            });
        }, { threshold: 0, rootMargin: '0px 0px -4% 0px' });

        // Kiểm bằng vị trí: phần tử có mép trên đã vào (hoặc vượt qua) khung nhìn thì hiện. Chạy lúc cuộn, đổi cỡ cửa sổ và sau khi nạp.
        let frame = 0;
        const check = () => {
            frame = 0;
            const limit = window.innerHeight * 0.98;
            pending.forEach((el) => {
                if (!el.isConnected) { pending.delete(el); return; }
                if (el.getBoundingClientRect().top < limit) show(el);
            });
        };
        const schedule = () => {
            if (!frame) frame = requestAnimationFrame(check);
        };

        const prepare = (el, kind) => {
            if (el.dataset.revealReady) return;
            el.dataset.revealReady = '1';
            const parent = el.parentElement;
            const index = parent ? Array.prototype.indexOf.call(parent.children, el) : 0;
            el.style.setProperty('--reveal-delay', `${Math.min(Math.max(index, 0), MAX_STAGGER) * STAGGER_MS}ms`);
            el.classList.add('reveal', kind === 'zoom' ? 'reveal-zoom' : 'reveal-up');
            pending.add(el);
            io.observe(el);
            schedule();
        };

        const scan = (root) => {
            if (root.nodeType !== 1) return;
            if (root.matches?.(UP)) prepare(root, 'up');
            if (root.matches?.(ZOOM)) prepare(root, 'zoom');
            root.querySelectorAll?.(UP).forEach((el) => prepare(el, 'up'));
            root.querySelectorAll?.(ZOOM).forEach((el) => prepare(el, 'zoom'));
        };

        scan(document.body);
        check(); // khối đang trong khung nhìn lúc tải: chạy hiệu ứng ngay, không chờ khung hình sau (tránh chớp trống)
        const mo = new MutationObserver((mutations) => {
            mutations.forEach((m) => m.addedNodes.forEach((node) => scan(node)));
            // nội dung tải từ API/đổi trang làm bố cục dịch chuyển mà không có sự kiện cuộn: kiểm lại vị trí các khối đang chờ
            schedule();
        });
        mo.observe(document.body, { childList: true, subtree: true });
        window.addEventListener('scroll', schedule, { passive: true });
        window.addEventListener('resize', schedule);
        window.addEventListener('load', schedule); // ảnh/font tải xong làm khối dịch vị trí
        const settle = window.setTimeout(schedule, 600); // sau khi bố cục ổn định (ảnh, font tải xong)

        return () => {
            window.clearTimeout(settle);
            window.removeEventListener('scroll', schedule);
            window.removeEventListener('resize', schedule);
            window.removeEventListener('load', schedule);
            if (frame) cancelAnimationFrame(frame);
            mo.disconnect();
            io.disconnect();
            // Trả các khối còn chờ về nguyên trạng. Nếu không, lần gắn lại (React StrictMode ở dev chạy effect 2 lần, HMR) thấy cờ
            // revealReady nên bỏ qua: khối kẹt trong suốt tới bộ đếm cứu hộ -> "vào trang không thấy gì".
            pending.forEach((el) => {
                delete el.dataset.revealReady;
                el.classList.remove('reveal', 'reveal-up', 'reveal-zoom');
                el.style.removeProperty('--reveal-delay');
            });
            pending.clear();
        };
    }, []);

    return null;
};

export default ScrollReveal;
