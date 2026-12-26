import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { StrictMode } from 'react';
import { render } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ScrollReveal from './ScrollReveal';

let callback;
let ioOptions;
const observed = [];

beforeEach(() => {
    observed.length = 0;
    window.matchMedia = vi.fn().mockReturnValue({ matches: false });
    window.IntersectionObserver = class {
        constructor(cb, options) { callback = cb; ioOptions = options; }
        observe(el) { observed.push(el); }
        unobserve() {}
        disconnect() {}
    };
});

afterEach(() => {
    document.body.innerHTML = '';
});

// jsdom không có bố cục (mọi phần tử top = 0 = "đang trong khung nhìn"): đặt vị trí giả cho phần tử nằm dưới khung nhìn
const below = (el) => { el.getBoundingClientRect = () => ({ top: 9999, bottom: 10000 }); };

describe('Hiệu ứng hiện dần khi cuộn', () => {
    it('CSS có bộ đếm giờ tự hiện lại (nội dung không bao giờ kẹt trong suốt kể cả khi JS không chạy tới)', () => {
        const css = fs.readFileSync(path.join(path.dirname(fileURLToPath(import.meta.url)), 'ScrollReveal.css'), 'utf8');
        expect(css).toMatch(/\.reveal \{[^}]*animation:\s*reveal-failsafe/);
        expect(css).toMatch(/@keyframes reveal-failsafe/);
    });

    it('gắn lớp reveal và độ trễ lần lượt cho các thẻ cùng hàng; thêm reveal-run khi vào khung nhìn', () => {
        document.body.innerHTML = `
            <div class="departments-grid">
                <div class="department-item">1</div><div class="department-item">2</div><div class="department-item">3</div>
            </div>
            <div class="about-page"><div class="facility-main">ảnh</div></div>`;
        document.querySelectorAll('.department-item, .facility-main').forEach(below);
        render(<ScrollReveal />);
        const items = document.querySelectorAll('.department-item');
        expect(items[0]).toHaveClass('reveal', 'reveal-up');
        expect(items[0].style.getPropertyValue('--reveal-delay')).toBe('0ms');
        expect(items[2].style.getPropertyValue('--reveal-delay')).toBe('180ms');
        expect(document.querySelector('.facility-main')).toHaveClass('reveal', 'reveal-zoom');

        callback([{ isIntersecting: true, target: items[1] }, { isIntersecting: false, target: items[2] }]);
        expect(items[1]).toHaveClass('reveal-run');
        expect(items[2]).not.toHaveClass('reveal-run');
    });

    it('phần tử thêm vào sau (nội dung tải từ API) cũng được gắn hiệu ứng', async () => {
        render(<ScrollReveal />);
        const grid = document.createElement('div');
        grid.className = 'news-grid';
        grid.innerHTML = '<div class="news-card">tin</div>';
        below(grid.querySelector('.news-card'));
        document.body.appendChild(grid);
        await Promise.resolve();
        await new Promise((resolve) => setTimeout(resolve, 0));
        expect(grid.querySelector('.news-card')).toHaveClass('reveal');
    });

    it('phần tử đã nằm phía TRÊN khung nhìn (tải lại giữa trang) phải hiện, không được kẹt ở trạng thái trong suốt', () => {
        document.body.innerHTML = '<div class="departments-grid"><div class="department-item">1</div></div>';
        const el = document.querySelector('.department-item');
        below(el);
        render(<ScrollReveal />);
        expect(el).toHaveClass('reveal');
        callback([{ isIntersecting: false, target: el, rootBounds: { top: 0 }, boundingClientRect: { bottom: -300, top: -600 } }]);
        expect(el).toHaveClass('reveal-run');
    });

    it('kiểm bằng vị trí khi cuộn: phần tử có mép trên đã vào khung nhìn thì hiện dù IntersectionObserver chưa báo', () => {
        const raf = window.requestAnimationFrame;
        const queue = [];
        window.requestAnimationFrame = (cb) => { queue.push(cb); return queue.length; }; // bất đồng bộ như trình duyệt thật
        const flush = () => queue.splice(0).forEach((cb) => cb(0));
        try {
            document.body.innerHTML = '<div class="departments-grid"><div class="department-item">1</div><div class="department-item">2</div></div>';
            const [a, b] = document.querySelectorAll('.department-item');
            a.getBoundingClientRect = () => ({ top: 100, bottom: 200 });
            b.getBoundingClientRect = () => ({ top: 5000, bottom: 5100 });
            render(<ScrollReveal />);
            expect(a).toHaveClass('reveal'); // khối đang trong khung nhìn cũng có hiệu ứng
            expect(b).toHaveClass('reveal');
            window.dispatchEvent(new Event('scroll'));
            flush();
            expect(a).toHaveClass('reveal-run'); // đã trong khung nhìn: hiện ngay với hiệu ứng
            expect(b).not.toHaveClass('reveal-run');
            b.getBoundingClientRect = () => ({ top: 200, bottom: 300 });
            window.dispatchEvent(new Event('scroll'));
            flush();
            expect(b).toHaveClass('reveal-run');
        } finally {
            window.requestAnimationFrame = raf;
        }
    });

    it('bật giảm chuyển động thì không gắn hiệu ứng, nội dung hiện sẵn', () => {
        window.matchMedia = vi.fn().mockReturnValue({ matches: true });
        document.body.innerHTML = '<div class="departments-grid"><div class="department-item">1</div></div>';
        below(document.querySelector('.department-item'));
        render(<ScrollReveal />);
        expect(document.querySelector('.department-item')).not.toHaveClass('reveal');
    });
    // Hồi quy 14/11: dev chạy trong <StrictMode> nên effect chạy 2 lần (gắn, dọn, gắn lại). Bản cũ để lại cờ revealReady khi dọn nên lần
    // gắn lại bỏ qua mọi khối có sẵn lúc tải -> khối kẹt trong suốt tới bộ đếm cứu hộ ("vào trang không thấy gì").
    it('StrictMode (effect chạy 2 lần): khối có sẵn trong khung nhìn vẫn hiện ngay, không kẹt trong suốt', () => {
        document.body.innerHTML = '<div class="departments-grid"><div class="department-item">1</div></div>';
        const el = document.querySelector('.department-item');
        el.getBoundingClientRect = () => ({ top: 100, bottom: 200 });
        render(<StrictMode><ScrollReveal /></StrictMode>);
        expect(el).toHaveClass('reveal', 'reveal-run');
    });

    it('StrictMode: khối dưới khung nhìn vẫn được theo dõi sau lần gắn lại và hiện khi vào khung nhìn', () => {
        document.body.innerHTML = '<div class="departments-grid"><div class="department-item">1</div></div>';
        const el = document.querySelector('.department-item');
        below(el);
        render(<StrictMode><ScrollReveal /></StrictMode>);
        expect(el).toHaveClass('reveal');
        expect(el).not.toHaveClass('reveal-run');
        callback([{ isIntersecting: true, target: el }]);
        expect(el).toHaveClass('reveal-run');
    });

    it('bố cục dịch chuyển do nội dung tải sau (không có sự kiện cuộn): khối đã vào khung nhìn phải hiện', async () => {
        const raf = window.requestAnimationFrame;
        const queue = [];
        window.requestAnimationFrame = (cb) => { queue.push(cb); return queue.length; };
        const flush = () => queue.splice(0).forEach((cb) => cb(0));
        try {
            document.body.innerHTML = '<div class="departments-grid"><div class="department-item">1</div></div>';
            const el = document.querySelector('.department-item');
            below(el);
            render(<ScrollReveal />);
            flush();
            expect(el).not.toHaveClass('reveal-run');
            el.getBoundingClientRect = () => ({ top: 150, bottom: 250 }); // khối phía trên co lại, khối này dịch lên khung nhìn
            const note = document.createElement('p'); // DOM đổi nhưng phần tử thêm vào không thuộc bộ chọn hiệu ứng
            document.body.appendChild(note);
            await new Promise((resolve) => setTimeout(resolve, 0));
            flush();
            expect(el).toHaveClass('reveal-run');
        } finally {
            window.requestAnimationFrame = raf;
        }
    });

    it('ngưỡng IntersectionObserver là 0 để khối cao hơn màn hình chỉ lộ một phần vẫn hiện', () => {
        render(<ScrollReveal />);
        expect(ioOptions.threshold).toBe(0);
    });
});

