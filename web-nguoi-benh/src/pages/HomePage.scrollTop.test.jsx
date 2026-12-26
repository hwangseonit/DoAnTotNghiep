// Nút cuộn lên đầu trang ở trang chủ: ẩn khi ở đầu trang, hiện sau khi cuộn xuống, bấm thì cuộn về đầu.
import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';

vi.mock('../components/Header', () => ({ default: () => <header /> }));
vi.mock('../components/Carousel', () => ({ default: () => <div /> }));
vi.mock('../components/CustomerServices', () => ({ default: () => <div /> }));
vi.mock('../components/Hero', () => ({ default: () => <div /> }));
vi.mock('../components/News', () => ({ default: () => <div /> }));
vi.mock('../components/Services', () => ({ default: () => <div /> }));
vi.mock('../components/Departments', () => ({ default: () => <div /> }));
vi.mock('../components/Membership', () => ({ default: () => <div /> }));
vi.mock('../components/Testimonials', () => ({ default: () => <div /> }));
vi.mock('../components/Doctors', () => ({ default: () => <div /> }));
vi.mock('../components/Contact', () => ({ default: () => <div /> }));
vi.mock('../components/Footer', () => ({ default: () => <footer /> }));

import HomePage from './HomePage';

const scrollTo = (y) =>
    act(() => {
        window.scrollY = y;
        window.dispatchEvent(new Event('scroll'));
    });

afterEach(() => {
    window.scrollY = 0;
});

describe('nút cuộn lên đầu trang (trang chủ)', () => {
    it('ẩn ở đầu trang, hiện khi đã cuộn xuống và ẩn lại khi về đầu', () => {
        render(<HomePage />);
        const button = document.querySelector('.scroll-top-home');
        expect(button).not.toBeNull();
        expect(button.classList.contains('active')).toBe(false);
        expect(button).toHaveAttribute('aria-hidden', 'true');

        scrollTo(120);
        expect(button.classList.contains('active')).toBe(false);

        scrollTo(900);
        expect(button.classList.contains('active')).toBe(true);
        expect(button).toHaveAttribute('aria-hidden', 'false');

        scrollTo(0);
        expect(button.classList.contains('active')).toBe(false);
    });

    it('bấm nút thì cuộn mượt về đầu trang', () => {
        const spy = vi.spyOn(window, 'scrollTo').mockImplementation(() => {});
        render(<HomePage />);
        scrollTo(900);
        fireEvent.click(screen.getByLabelText('Cuộn lên đầu trang'));
        expect(spy).toHaveBeenCalledWith({ top: 0, behavior: 'smooth' });
    });
});
