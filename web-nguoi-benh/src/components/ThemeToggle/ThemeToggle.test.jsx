import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import ThemeToggle from './ThemeToggle';
import { setTheme } from './themeStore';

afterEach(() => {
    setTheme('light');
    localStorage.clear();
});

describe('Công tắc Sáng / Tối', () => {
    it('mặc định sáng; gạt thì đổi data-theme, data-bs-theme, aria-checked và lưu localStorage', () => {
        render(<ThemeToggle />);
        const sw = screen.getByRole('switch', { name: /chế độ tối/i });
        expect(sw).toHaveAttribute('aria-checked', 'false');
        expect(document.documentElement.getAttribute('data-theme')).toBe('light');

        fireEvent.click(sw);
        expect(sw).toHaveAttribute('aria-checked', 'true');
        expect(sw).toHaveClass('is-dark');
        expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
        expect(document.documentElement.getAttribute('data-bs-theme')).toBe('dark');
        expect(localStorage.getItem('theme')).toBe('dark');

        fireEvent.click(sw);
        expect(sw).toHaveAttribute('aria-checked', 'false');
        expect(document.documentElement.getAttribute('data-theme')).toBe('light');
        expect(localStorage.getItem('theme')).toBe('light');
    });

    it('hai công tắc cùng đồng bộ trạng thái (bản đầy đủ và bản gọn trên màn hình nhỏ)', () => {
        render(<><ThemeToggle /><ThemeToggle className="d-lg-none" /></>);
        const [first, second] = screen.getAllByRole('switch');
        fireEvent.click(first);
        expect(second).toHaveAttribute('aria-checked', 'true');
    });
});
