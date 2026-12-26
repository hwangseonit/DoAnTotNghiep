// BRAND-RENAME: nhận diện hệ thống là "Hệ thống quản lý phòng khám đa khoa thông minh" (theo đề cương nhóm 8), không còn
// "Phòng khám đa khoa Thái Hà" ở tiêu đề tab, metadata, logo, chân trang, trang liên hệ, thông báo đặt lịch và ảnh có chữ.
// Chỉ giữ tên cũ ở nội dung tin tức mẫu (trích dẫn bài viết) và chatbot (đang hoãn) — xem BRAND_ALLOWLIST.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import Footer from './Footer';

const here = path.dirname(fileURLToPath(import.meta.url));
const projectRoot = path.resolve(here, '../..');
const read = (rel) => fs.readFileSync(path.join(projectRoot, rel), 'utf8');
const sha = (rel) => crypto.createHash('sha256').update(fs.readFileSync(path.join(projectRoot, rel))).digest('hex');

const FULL = 'Phòng Khám Đa Khoa Thông Minh';
const SYSTEM_NAME = 'Hệ thống quản lý phòng khám đa khoa thông minh'; // chỉ còn trong văn xuôi (Giới thiệu), không phải tiêu đề nhận diện
// "thái hà" có ranh giới chữ để không khớp nhầm "trạng thái hàng đợi"
const OLD_BRAND = /(?<![\p{L}])th[aáàảãạ]i[\s_-]?h[aàáảãạ](?![\p{L}])|thaiha|dakhoathaiha/iu;

// nội dung giữ nguyên có chủ đích (không dùng tên cũ làm nhận diện hệ thống)
const BRAND_ALLOWLIST = new Set([
    'pages/NewsDetailPage.jsx', // bài viết tin tức mẫu: trích dẫn nội dung gốc
]);

const walk = (dir) => fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const full = path.join(dir, e.name);
    if (e.isDirectory()) return walk(full);
    return /\.(jsx?|css|html)$/.test(e.name) && !/\.test\./.test(e.name) ? [full] : [];
});

describe('Nhận diện hệ thống', () => {
    it('tiêu đề tab và metadata dùng tên mới, không còn Thái Hà', () => {
        const html = read('index.html');
        expect(html).toContain(`<title>${FULL}</title>`);
        expect(html).toContain(`content="${FULL} - `);
        expect(html).not.toMatch(OLD_BRAND);
    });

    it('mã nguồn giao diện không còn tên cũ ngoài danh sách giữ có chủ đích', () => {
        const hits = walk(path.join(projectRoot, 'src'))
            .map((f) => path.relative(path.join(projectRoot, 'src'), f).replace(/\\/g, '/'))
            .filter((rel) => !BRAND_ALLOWLIST.has(rel))
            .filter((rel) => OLD_BRAND.test(fs.readFileSync(path.join(projectRoot, 'src', rel), 'utf8')));
        expect(hits).toEqual([]);
    });

    it('chân trang dùng tên mới và không còn địa chỉ/điện thoại/email của cơ sở cũ (thông tin liên hệ mới: ContactInfo.test.jsx)', () => {
        const { container } = render(<MemoryRouter><Footer /></MemoryRouter>);
        expect(screen.getByText(FULL)).toBeTruthy();
        expect(container.textContent).not.toMatch(OLD_BRAND);
        for (const old of ['3824 5678', 'dakhoathaiha', 'Thái Hà, Đống Đa', '1900565656', '09642']) {
            expect(container.textContent).not.toContain(old);
        }
    });

    it('trang liên hệ: bản đồ lấy từ cấu hình chung, tên cơ sở khác chỉ nằm trong URL iframe (vị trí tham chiếu)', () => {
        const contact = read('src/components/Contact.jsx');
        expect(contact).toContain('src={CONTACT_INFO.mapEmbedUrl}');
        expect(contact).not.toMatch(/vinmec|gardenia/i); // không có chữ tên cơ sở khác ngoài URL iframe (nằm trong cấu hình)
        expect(contact).not.toContain('Bản đồ sẽ được cập nhật');
    });

    it('trang Giới thiệu không dùng ảnh có biển tên cơ sở cũ', () => {
        const about = read('src/components/About.jsx');
        for (const old of ['toa_nha_thai_ha', 'about_1.jpg', 'banner_1.png', 'banner_new_1.webp']) {
            expect(about).not.toContain(old);
        }
        expect(about).toContain(SYSTEM_NAME);
    });

    it('logo mới đã thay logo cũ (khác tệp, đúng kích thước, không còn hotline cũ trong ảnh)', () => {
        const OLD = {
            'public/logo_header.png': '0720b1ac68a45332cb8ed29c1fd9d741b19060251e2709c47d400be1f9d0f62e',
            'public/logo_only.png': '87a06f2b4fb3e3dd60ff3d9886d65fe6dcedb66d9d24eb23585224ca5974fde8',
        };
        const SIZE = { 'public/logo_header.png': [927, 171], 'public/logo_only.png': [225, 225] };
        for (const [rel, oldHash] of Object.entries(OLD)) {
            expect(sha(rel)).not.toBe(oldHash);
            const buf = fs.readFileSync(path.join(projectRoot, rel));
            expect(buf.subarray(1, 4).toString('ascii')).toBe('PNG');
            expect([buf.readUInt32BE(16), buf.readUInt32BE(20)]).toEqual(SIZE[rel]);
        }
    });

    it('chữ thay thế dùng đúng dạng đầy đủ/ngắn theo vị trí', () => {
        expect(read('src/components/Hero.jsx')).toContain(`Chào Mừng Bạn Đến Với <span style={{ textTransform: 'none' }}>${FULL}</span>`);
        // slider mới (15/11/2026): tên phòng khám nằm ở dòng chữ nhỏ trên tiêu đề (eyebrow) của slide đầu
        expect(read('src/components/Carousel/Carousel.jsx')).toContain(`eyebrow: '${FULL}'`);
        expect(read('src/components/Auth/Login.jsx')).toContain(`<h1>${FULL}</h1>`);
        expect(read('src/components/Departments/Departments.jsx')).toContain(`textTransform: 'none' }}>${FULL}</span>`);
        expect(read('src/components/Appointment/AppointmentSuccessDialog.jsx')).toContain('tại Phòng khám đa khoa thông minh.');
        expect(read('src/pages/AppointmentSuccessPage.jsx')).toContain('tại Phòng khám đa khoa thông minh.');
    });
});
