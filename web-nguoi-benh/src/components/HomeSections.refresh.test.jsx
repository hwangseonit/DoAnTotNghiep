// Mục "Tiện ích cho khách hàng" và "Ưu đãi thành viên" làm mới: ảnh mới lưu cục bộ (không còn ảnh Unsplash cũ), liên kết và biểu mẫu hoạt động.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';

const toast = vi.hoisted(() => ({ error: vi.fn(), success: vi.fn() }));
vi.mock('sonner', () => ({ toast }));

import CustomerServices from './CustomerServices/CustomerServices';
import Membership from './Membership/Membership';

const here = path.dirname(fileURLToPath(import.meta.url));
const src = (p) => fs.readFileSync(path.join(here, p), 'utf8');

describe('Tiện ích cho khách hàng', () => {
    it('4 thẻ, mỗi thẻ là một liên kết tới đúng trang và có ảnh riêng', () => {
        const { container } = render(<MemoryRouter><CustomerServices /></MemoryRouter>);
        expect(screen.getByRole('heading', { name: 'Tiện Ích Cho Khách Hàng' })).toBeInTheDocument();
        const links = [...container.querySelectorAll('a.cs-card')].map((a) => a.getAttribute('href'));
        expect(links).toEqual(['/dat-lich', '/profile', '/services', '/ai-chat']);
        const imgs = [...container.querySelectorAll('.cs-media img')].map((i) => i.getAttribute('src'));
        expect(new Set(imgs).size).toBe(4);
        expect([...container.querySelectorAll('.cs-media img')].every((i) => i.getAttribute('alt'))).toBe(true);
    });

    it('không còn ảnh tải từ Unsplash; ảnh mới nằm trong assets/images/home', () => {
        for (const file of ['CustomerServices/CustomerServices.jsx', 'Membership/Membership.jsx']) {
            expect(src(file)).not.toMatch(/unsplash/i);
        }
        for (const f of ['cs-booking', 'cs-results', 'cs-pricing', 'cs-consult', 'mb-clinic', 'mb-care']) {
            expect(fs.existsSync(path.join(here, `../assets/images/home/${f}.jpg`)), f).toBe(true);
        }
    });
});

describe('Ưu đãi thành viên', () => {
    const renderIt = () => render(<MemoryRouter><Membership /></MemoryRouter>);

    it('giữ tiêu đề, đủ 5 quyền lợi và ảnh cục bộ', () => {
        const { container } = renderIt();
        expect(screen.getByRole('heading', { level: 2 }).textContent).toBe('Ưu Đãi Thành Viên Của Phòng Khám Đa Khoa Thông Minh');
        expect(container.querySelectorAll('.mb-benefit')).toHaveLength(5);
        expect(container.querySelectorAll('.mb-photo img')).toHaveLength(2);
    });

    it('biểu mẫu: thiếu hoặc sai email báo lỗi; email đúng báo thành công', async () => {
        vi.useFakeTimers();
        renderIt();
        fireEvent.click(screen.getByRole('button', { name: 'Đăng ký thành viên' }));
        expect(toast.error).toHaveBeenCalledWith('Vui lòng nhập email của bạn');
        fireEvent.change(screen.getByPlaceholderText('Nhập email của bạn'), { target: { value: 'abc' } });
        fireEvent.click(screen.getByRole('button', { name: 'Đăng ký thành viên' }));
        expect(toast.error).toHaveBeenCalledWith('Email không hợp lệ');
        fireEvent.change(screen.getByPlaceholderText('Nhập email của bạn'), { target: { value: 'a@b.vn' } });
        fireEvent.click(screen.getByRole('button', { name: 'Đăng ký thành viên' }));
        await vi.advanceTimersByTimeAsync(1100);
        expect(toast.success).toHaveBeenCalled();
        vi.useRealTimers();
    });

    it('nút "Liên hệ chúng tôi" dẫn tới trang /contact (route có thật)', () => {
        render(
            <MemoryRouter initialEntries={['/']}>
                <Membership />
            </MemoryRouter>,
        );
        expect(src('Membership/Membership.jsx')).toContain("navigate('/contact')");
        expect(src('../App.jsx')).toContain('path="/contact"');
    });
});
