// Mục Chuyên khoa trang chủ: Khoa ngoại và Tiêu hóa dùng biểu tượng Healthicons (CC0) vì fa-scalpel / fa-stomach chỉ có ở Font Awesome Pro.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import Departments from './Departments';

const here = path.dirname(fileURLToPath(import.meta.url));
const iconOf = (name) => screen.getByText(name).closest('.department-item').querySelector('.department-icon i');

describe('Biểu tượng chuyên khoa', () => {
    it('Khoa ngoại và Tiêu hóa có biểu tượng SVG, tô theo màu chữ như các biểu tượng khác', () => {
        render(<Departments />);
        expect(iconOf('Khoa ngoại')).toHaveClass('dept-svg-icon', 'dept-svg-surgery');
        expect(iconOf('Tiêu hóa')).toHaveClass('dept-svg-icon', 'dept-svg-stomach');
        expect(iconOf('Khoa ngoại').className).not.toMatch(/fa-scalpel/);
        expect(iconOf('Tiêu hóa').className).not.toMatch(/fa-stomach/);
        expect(iconOf('Tim mạch')).toHaveClass('fas', 'fa-heart-pulse');   // các khoa khác giữ nguyên
        expect(document.querySelectorAll('.department-item')).toHaveLength(18);
    });

    it('CSS trỏ tới đúng tệp SVG có thật và dùng màu chữ hiện tại', () => {
        const css = fs.readFileSync(path.join(here, 'Departments.css'), 'utf8');
        expect(css).toMatch(/\.department-icon i\.dept-svg-icon\s*{[^}]*background-color:\s*currentColor/s);
        for (const [cls, file] of [['dept-svg-surgery', 'general-surgery.svg'], ['dept-svg-stomach', 'gastroenterology.svg']]) {
            const rule = css.match(new RegExp(`\\.${cls}\\s*{([^}]*)}`, 's'));
            expect(rule && rule[1]).toContain(`../../assets/icons/departments/${file}`);
            const svg = fs.readFileSync(path.resolve(here, '../../assets/icons/departments', file), 'utf8');
            expect(svg).toMatch(/viewBox="0 0 48 48"/);
            expect(svg).toMatch(/fill="currentColor"/);
            expect(svg).not.toMatch(/<script\b|<image\b|<foreignObject\b|href=/i);
        }
    });
});

describe('Hình minh họa khi rê chuột', () => {
    it('cả 18 khoa đều có ảnh minh họa với đường dẫn thật (không chỉ một vài khoa)', () => {
        render(<Departments />);
        const items = [...document.querySelectorAll('.department-item')];
        expect(items).toHaveLength(18);
        const srcs = items.map((item) => item.querySelector('img.department-hover-img')?.getAttribute('src'));
        srcs.forEach((src) => expect(src).toBeTruthy());
        expect(new Set(srcs).size).toBe(18);   // mỗi khoa một ảnh riêng
    });

    it('các tệp ảnh minh họa tồn tại', () => {
        const imgDir = path.resolve(here, '../../assets/images/departments');
        const files = fs.readdirSync(imgDir).filter((f) => f.endsWith('.png'));
        expect(files).toHaveLength(18);
    });
});
