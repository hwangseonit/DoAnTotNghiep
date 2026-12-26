import { fireEvent, render } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import Testimonials from './Testimonials';

describe('Khách hàng nói gì: dải đánh giá', () => {
    it('chạy mặc định; nhấp thì dừng; rời chuột thì chạy tiếp; rê chuột thôi không làm dừng', () => {
        const { container } = render(<Testimonials />);
        const marquee = container.querySelector('.reviews-marquee');
        expect(marquee).not.toHaveClass('is-paused');

        fireEvent.mouseEnter(marquee);
        fireEvent.mouseOver(marquee);
        expect(marquee).not.toHaveClass('is-paused');

        fireEvent.click(marquee);
        expect(marquee).toHaveClass('is-paused');

        fireEvent.mouseLeave(marquee);
        expect(marquee).not.toHaveClass('is-paused');
    });

    it('đang dừng thì chạm ra ngoài dải sẽ chạy tiếp (màn hình cảm ứng)', () => {
        const { container } = render(<Testimonials />);
        const marquee = container.querySelector('.reviews-marquee');
        fireEvent.click(marquee);
        expect(marquee).toHaveClass('is-paused');
        fireEvent.pointerDown(document.body);
        expect(marquee).not.toHaveClass('is-paused');
    });

    it('hiển thị đánh giá hai lần để vòng lặp liền mạch', () => {
        const { container } = render(<Testimonials />);
        expect(container.querySelectorAll('.review-card').length).toBe(22);
        expect(container.querySelectorAll('.review-card[aria-hidden="true"]').length).toBe(11);
    });
});
