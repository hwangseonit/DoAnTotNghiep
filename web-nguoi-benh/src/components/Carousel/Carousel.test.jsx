// Slider đầu trang chủ: bố cục chia đôi, mỗi slide có thông điệp và nút riêng; tự chuyển nhưng dừng được; ảnh có mô tả.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import Carousel from './Carousel';

const renderCarousel = () => render(<MemoryRouter><Carousel /></MemoryRouter>);
const slideEls = (container) => [...container.querySelectorAll('.hero-slide')];

const mockReducedMotion = (reduce) => {
    window.matchMedia = vi.fn().mockImplementation((query) => ({
        matches: reduce && query.includes('prefers-reduced-motion'),
        media: query,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
    }));
};

beforeEach(() => {
    vi.useFakeTimers();
    mockReducedMotion(false);
});
afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllEnvs();
});

describe('Nội dung slider', () => {
    it('slide đang hiện có tiêu đề h1 và hai nút dẫn tới đặt lịch và liên hệ', () => {
        const { container } = renderCarousel();
        expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Sức Khỏe Của Bạn, Ưu Tiên Của Chúng Tôi');
        expect(screen.getByRole('link', { name: 'Đặt Lịch Khám' })).toHaveAttribute('href', '/dat-lich');
        expect(screen.getByRole('link', { name: 'Liên Hệ Với Chúng Tôi' })).toHaveAttribute('href', '/contact');
        expect(slideEls(container)).toHaveLength(3);
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[0]);
    });

    it('mỗi slide có thông điệp và nút riêng, chỉ slide đang hiện là h1 và là vùng đọc được', () => {
        const { container } = renderCarousel();
        fireEvent.click(screen.getByRole('button', { name: /Chuyển đến slide 3/ }));
        expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Đội Ngũ Bác Sĩ Tận Tâm Đồng Hành Cùng Bạn');
        expect(screen.getByRole('link', { name: 'Gặp Đội Ngũ Bác Sĩ' })).toHaveAttribute('href', '/doctors');
        const slides = slideEls(container);
        expect(slides.map((s) => s.getAttribute('aria-hidden'))).toEqual(['true', 'true', 'false']);
        // slide ẩn: nút không nằm trong thứ tự Tab
        expect(within(slides[0]).getAllByRole('link', { hidden: true }).every((a) => a.getAttribute('tabindex') === '-1')).toBe(true);
    });

    it('slide 2: gói khám tắt thì dẫn tới Dịch vụ khám; bật thì dẫn tới /goi-kham', () => {
        renderCarousel();
        fireEvent.click(screen.getByRole('button', { name: /Chuyển đến slide 2/ }));
        expect(screen.getByRole('link', { name: 'Xem Dịch Vụ Khám' })).toHaveAttribute('href', '/services');
    });

    it('slide 2 khi bật gói khám: nút chính tới /goi-kham', () => {
        vi.stubEnv('VITE_D8PKG_ENABLED', 'true');
        renderCarousel();
        fireEvent.click(screen.getByRole('button', { name: /Chuyển đến slide 2/ }));
        expect(screen.getByRole('link', { name: 'Xem Các Gói Khám' })).toHaveAttribute('href', '/goi-kham');
        expect(screen.getByRole('link', { name: 'Dịch Vụ Y Tế' })).toHaveAttribute('href', '/services');
    });

    it('ảnh thật có mô tả bằng chữ, kích thước khai báo; chỉ ảnh đầu tải ngay', () => {
        const { container } = renderCarousel();
        const imgs = [...container.querySelectorAll('.hero-media img')];
        expect(imgs).toHaveLength(3);
        for (const img of imgs) {
            expect(img.getAttribute('alt').length).toBeGreaterThan(10);
            expect(img.getAttribute('width')).toBe('1280');
            expect(img.getAttribute('height')).toBe('960');
        }
        expect(imgs.map((i) => i.getAttribute('loading'))).toEqual(['eager', 'lazy', 'lazy']);
    });
});

describe('Nền bên trái là không gian của ảnh', () => {
    it('mỗi slide mang biến --hero-img trỏ tới đúng ảnh của nó (không dùng nền màu phẳng riêng)', () => {
        const { container } = renderCarousel();
        const slides = slideEls(container);
        const imgs = [...container.querySelectorAll('.hero-media img')].map((i) => i.getAttribute('src'));
        slides.forEach((slide, i) => expect(slide.getAttribute('style')).toContain(`url(${imgs[i]})`));
        expect(new Set(imgs).size).toBe(3);
    });

    it('CSS: lớp nền dùng chính ảnh làm mờ + lớp tối nhẹ; chữ nằm trên các lớp đó', () => {
        const here = path.dirname(fileURLToPath(import.meta.url));
        const css = fs.readFileSync(path.join(here, 'Carousel.css'), 'utf8');
        expect(css).toMatch(/\.hero-slide::before\s*\{[^}]*var\(--hero-img\)[^}]*filter:\s*blur/s);
        expect(css).toMatch(/\.hero-slide::after\s*\{[^}]*linear-gradient\(90deg/s);
        expect(css).toMatch(/\.hero-copy\s*\{[^}]*z-index:\s*3/s);
    });
});

describe('Điều khiển', () => {
    it('nút trước/sau và chấm chuyển slide có tên tiếng Việt; chấm đang chọn có aria-current', () => {
        const { container } = renderCarousel();
        expect(screen.getByRole('button', { name: 'Slide trước' })).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', { name: 'Slide sau' }));
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[1]);
        fireEvent.click(screen.getByRole('button', { name: 'Slide trước' }));
        fireEvent.click(screen.getByRole('button', { name: 'Slide trước' }));
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[2]); // vòng lại cuối
        const dots = screen.getAllByRole('button', { name: /Chuyển đến slide/ });
        expect(dots).toHaveLength(3);
        expect(dots.map((d) => d.getAttribute('aria-current'))).toEqual([null, null, 'true']);
    });

    it('chấm dùng vùng bấm lớn 55x55 (CSS, bù thu phóng 0.8 của trang) và không còn tên tiếng Anh', () => {
        const here = path.dirname(fileURLToPath(import.meta.url));
        const css = fs.readFileSync(path.join(here, 'Carousel.css'), 'utf8');
        expect(css).toMatch(/\.hero-dot\s*\{[^}]*width:\s*55px;[^}]*height:\s*55px/s);
        expect(css).toMatch(/\.hero-text\s*\{[^}]*text-transform:\s*none/s);
        const src = fs.readFileSync(path.join(here, 'Carousel.jsx'), 'utf8');
        expect(src).not.toMatch(/Previous slide|Next slide|Go to slide/);
    });
});

describe('Tự chuyển slide', () => {
    it('tự chuyển sau 6 giây', () => {
        const { container } = renderCarousel();
        act(() => { vi.advanceTimersByTime(5900); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[0]);
        act(() => { vi.advanceTimersByTime(200); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[1]);
    });

    it('dừng khi rê chuột vào, chạy lại khi rời', () => {
        const { container } = renderCarousel();
        const section = container.querySelector('.hero-carousel');
        fireEvent.mouseEnter(section);
        act(() => { vi.advanceTimersByTime(20000); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[0]);
        fireEvent.mouseLeave(section);
        act(() => { vi.advanceTimersByTime(6100); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[1]);
    });

    it('dừng khi đang focus bên trong (bàn phím)', () => {
        const { container } = renderCarousel();
        fireEvent.focus(screen.getByRole('link', { name: 'Đặt Lịch Khám' }));
        act(() => { vi.advanceTimersByTime(20000); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[0]);
    });

    it('nút tạm dừng/tiếp tục: aria-pressed đổi theo, tạm dừng thì không tự chuyển', () => {
        const { container } = renderCarousel();
        const pause = screen.getByRole('button', { name: 'Tạm dừng tự chuyển slide' });
        expect(pause).toHaveAttribute('aria-pressed', 'false');
        fireEvent.click(pause);
        const resume = screen.getByRole('button', { name: 'Tiếp tục tự chuyển slide' });
        expect(resume).toHaveAttribute('aria-pressed', 'true');
        act(() => { vi.advanceTimersByTime(20000); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[0]);
        fireEvent.click(resume);
        act(() => { vi.advanceTimersByTime(6100); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[1]);
    });

    it('người dùng bật "giảm chuyển động": không tự chuyển, vẫn bấm tay được', () => {
        mockReducedMotion(true);
        const { container } = renderCarousel();
        expect(screen.getByRole('button', { name: 'Tiếp tục tự chuyển slide' })).toBeInTheDocument();
        act(() => { vi.advanceTimersByTime(30000); });
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[0]);
        fireEvent.click(screen.getByRole('button', { name: 'Slide sau' }));
        expect(container.querySelector('.hero-slide.is-active')).toBe(slideEls(container)[1]);
    });
});

describe('Tệp ảnh slider', () => {
    const here = path.dirname(fileURLToPath(import.meta.url));
    const dir = path.resolve(here, '../../assets/images/home');
    const jpegSize = (buf) => {
        let i = 2;
        while (i < buf.length) {
            if (buf[i] !== 0xff) { i += 1; continue; }
            const m = buf[i + 1];
            if (m >= 0xc0 && m <= 0xc3) return [buf.readUInt16BE(i + 7), buf.readUInt16BE(i + 5)];
            i += 2 + buf.readUInt16BE(i + 2);
        }
        return null;
    };

    it.each(['hero-tu-van', 'hero-xet-nghiem', 'hero-doi-ngu'])('%s.jpg là JPEG 1280x960 dưới 300 KB (thay ảnh PNG gần 2 MB cũ)', (name) => {
        const buf = fs.readFileSync(path.join(dir, `${name}.jpg`));
        expect(buf[0]).toBe(0xff);
        expect(buf[1]).toBe(0xd8);
        expect(jpegSize(buf)).toEqual([1280, 960]);
        expect(buf.length).toBeLessThan(300 * 1024);
    });

    it('nguồn ảnh được ghi trong CREDITS.txt', () => {
        const credits = fs.readFileSync(path.join(dir, 'CREDITS.txt'), 'utf8');
        for (const id of ['12599544', '9574519', '6129507']) expect(credits).toContain(id);
    });
});
