import { act, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { CONTACT_INFO } from '../../config/contactInfo';
import ZaloPage from '../../pages/ZaloPage';
import FloatingContact from './FloatingContact';

const Where = () => <div data-testid="where">{useLocation().pathname}</div>;

const renderBar = () => render(
    <MemoryRouter initialEntries={['/']}>
        <FloatingContact />
        <Where />
    </MemoryRouter>
);

describe('Thanh liên hệ nhanh', () => {
    it('có ba mục: hotline gọi được, Đặt lịch ngay, Zalo', () => {
        renderBar();
        expect(screen.getByRole('link', { name: new RegExp(CONTACT_INFO.hotline) })).toHaveAttribute('href', `tel:${CONTACT_INFO.hotline}`);
        expect(screen.getByRole('button', { name: /đặt lịch khám ngay/i })).toBeTruthy();
        expect(screen.getByRole('button', { name: /zalo/i })).toBeTruthy();
    });

    it('Đặt lịch ngay đi tới trang đặt lịch; Zalo đi tới trang Zalo', () => {
        renderBar();
        fireEvent.click(screen.getByRole('button', { name: /đặt lịch khám ngay/i }));
        expect(screen.getByTestId('where').textContent).toBe('/dat-lich');
        fireEvent.click(screen.getByRole('button', { name: /zalo/i }));
        expect(screen.getByTestId('where').textContent).toBe('/zalo');
    });

    it('ở đầu trang thu gọn (--reveal 0); cuộn xuống thì mở dần tới 1', async () => {
        renderBar();
        const bar = screen.getByRole('navigation', { name: /liên hệ nhanh/i });
        expect(bar.style.getPropertyValue('--reveal')).toBe('0.000');
        // Trang giả lập cao 2768px, cửa sổ 768px => cuộn được 2000px; thanh hiện đầy đủ ở 2/3 = khoảng 1333px
        Object.defineProperty(document.documentElement, 'scrollHeight', { configurable: true, value: 2768 });
        const raf = window.requestAnimationFrame;
        const queue = [];
        window.requestAnimationFrame = (cb) => { queue.push(cb); return queue.length; }; // giống trình duyệt: gọi lại sau, không đồng bộ
        const scrollTo = async (y) => {
            await act(async () => {
                window.scrollY = y;
                window.dispatchEvent(new Event('scroll'));
                queue.splice(0).forEach((cb) => cb(0));
            });
        };
        try {
            await scrollTo(667);
            expect(parseFloat(bar.style.getPropertyValue('--reveal'))).toBeCloseTo(0.5, 2);
            await scrollTo(1333);
            expect(parseFloat(bar.style.getPropertyValue('--reveal'))).toBeCloseTo(1, 2);
            await scrollTo(2000);
            expect(bar.style.getPropertyValue('--reveal')).toBe('1.000');
            await scrollTo(0);
            expect(bar.style.getPropertyValue('--reveal')).toBe('0.000');
        } finally {
            window.requestAnimationFrame = raf;
            delete document.documentElement.scrollHeight;
            window.scrollY = 0;
        }
    });
});

describe('Trang Zalo', () => {
    it('hiện thông tin phòng khám, nút Nhắn tin và mã QR minh họa', () => {
        render(
            <MemoryRouter initialEntries={['/zalo']}>
                <Routes><Route path="/zalo" element={<ZaloPage />} /></Routes>
            </MemoryRouter>
        );
        expect(screen.getByRole('heading', { level: 1 }).textContent).toContain('Phòng Khám Đa Khoa Thông Minh');
        expect(screen.getByRole('link', { name: /nhắn tin/i })).toHaveAttribute('href', `https://zalo.me/${CONTACT_INFO.hotline}`);
        expect(screen.getByRole('img', { name: /mã qr minh họa/i })).toBeTruthy();
        expect(screen.getByText(CONTACT_INFO.address)).toBeTruthy();
    });
});
