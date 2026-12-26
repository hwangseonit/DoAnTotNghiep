// BRAND-CONTACT: thông tin liên hệ trên web bệnh nhân lấy từ MỘT nguồn (src/config/contactInfo.js) và hiển thị đồng bộ ở
// đầu trang (đường dây nóng), chân trang, trang Liên hệ (kèm iframe bản đồ tham chiếu) và trang thông tin lịch hẹn;
// đích bấm gọi tel:0979783601 và mailto:hoangsonvq1@gmail.com; không còn số/email cũ.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import appointmentService from '../services/appointmentService';
import AppointmentSuccessPage from '../pages/AppointmentSuccessPage';
import { CONTACT_INFO, mailHref, telHref } from '../config/contactInfo';
import Contact from './Contact';
import Footer from './Footer';
import Header from './Header';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock('../services/contactService', () => ({ default: { sendContactEmail: vi.fn() } }));
vi.mock('../services/appointmentService', () => ({ default: { getAppointmentById: vi.fn() } }));
// Trang chi tiết lịch hẹn chỉ tải khi đã đăng nhập; `user` phải là cùng một đối tượng giữa các lần render (trang so sánh theo tham chiếu)
const { signedInUser } = vi.hoisted(() => ({ signedInUser: { id: 1 } }));
vi.mock('../contexts/AuthContext', () => ({ useAuth: () => ({ user: signedInUser, logout: vi.fn(), isAuthenticated: true }) }));
vi.mock('./Notification', () => ({ NotificationBell: () => null }));
vi.mock('./Chat', () => ({ ChatIcon: () => null }));

const here = path.dirname(fileURLToPath(import.meta.url));
const projectRoot = path.resolve(here, '../..');
const read = (rel) => fs.readFileSync(path.join(projectRoot, rel), 'utf8');

const PHONE = '0979783601';
const EMAIL = 'hoangsonvq1@gmail.com';
const ADDRESS = 'A1 Vinhomes Gardenia, P. Hàm Nghi, Từ Liêm, Hà Nội, Việt Nam';
// sha256 của src iframe gốc trong Contact.jsx trước BRAND-RENAME (local-dev/backup/BRAND-RENAME-*/files/…/Contact.jsx)
const ORIGINAL_IFRAME_SHA256 = 'b8d57e2e06b8692ea5cefb205ffbac05686308a407965657430c59e0a0bd4a9e';

const inRouter = (ui) => render(<MemoryRouter>{ui}</MemoryRouter>);
const links = (container) => [...container.querySelectorAll('a')].map((a) => a.getAttribute('href'));

describe('nguồn cấu hình chung', () => {
    it('giá trị đã chốt, đích tel/mailto', () => {
        expect(CONTACT_INFO.hotline).toBe(PHONE);
        expect(CONTACT_INFO.phone).toBe(PHONE);
        expect(CONTACT_INFO.email).toBe(EMAIL);
        expect(CONTACT_INFO.email).toMatch(/@gmail\.com$/); // gmail.com, không phải gmai.com
        expect(CONTACT_INFO.email).not.toContain('@gmai.com');
        expect(CONTACT_INFO.address).toBe(ADDRESS);
        expect(CONTACT_INFO.mapTitle).toBe('Bản đồ vị trí tham chiếu');
        expect(telHref(PHONE)).toBe(`tel:${PHONE}`);
        expect(mailHref(EMAIL)).toBe(`mailto:${EMAIL}`);
        expect(Object.isFrozen(CONTACT_INFO)).toBe(true);
    });

    it('URL bản đồ giữ nguyên iframe gốc (không sửa tham số)', () => {
        const url = CONTACT_INFO.mapEmbedUrl;
        expect(crypto.createHash('sha256').update(url).digest('hex')).toBe(ORIGINAL_IFRAME_SHA256);
        expect(url.startsWith('https://www.google.com/maps/embed?pb=')).toBe(true);
        expect(url).toContain('0x31345557560111bd%3A0x966c9b1d158cda38');
        expect(url).toContain('!2d105.75217074636357!3d21.035559701940375');
    });
});

describe('đầu trang', () => {
    it('đường dây nóng bấm gọi được tới số mới; không còn số cũ', () => {
        const { container } = inRouter(<Header />);
        const hotline = screen.getByRole('link', { name: PHONE });
        expect(hotline.getAttribute('href')).toBe(`tel:${PHONE}`);
        expect(within(hotline.closest('.header-info-item')).getByText('Đường dây nóng')).toBeTruthy();
        expect(links(container)).not.toContain('tel:1900565656');
        expect(container.textContent).not.toContain('1900565656');
    });
});

describe('chân trang', () => {
    it('địa chỉ, điện thoại, email từ cấu hình; tel và mailto đúng', () => {
        const { container } = inRouter(<Footer />);
        expect(screen.getByText(`Địa chỉ: ${ADDRESS}`)).toBeTruthy();
        expect(screen.getByRole('link', { name: PHONE }).getAttribute('href')).toBe(`tel:${PHONE}`);
        expect(screen.getByRole('link', { name: EMAIL }).getAttribute('href')).toBe(`mailto:${EMAIL}`);
        expect(container.textContent).not.toMatch(/đang cập nhật/i);
        expect(container.textContent).not.toContain('contact@dakhoathaiha.vn');
        expect(container.textContent).toContain('@gmail.com');
        expect(container.textContent).not.toContain('@gmai.com');
    });
});

describe('trang Liên hệ', () => {
    it('iframe bản đồ đúng nguồn, có tiêu đề, giữ thuộc tính responsive và thông tin liên hệ', () => {
        const { container } = inRouter(<Contact isHomePage />);
        const iframe = container.querySelector('.contact-map-section iframe');
        expect(iframe).toBeTruthy();
        expect(iframe.getAttribute('src')).toBe(CONTACT_INFO.mapEmbedUrl);
        expect(iframe.getAttribute('title')).toBe('Bản đồ vị trí tham chiếu');
        expect(iframe.getAttribute('width')).toBe('100%');
        expect(iframe.getAttribute('height')).toBe('100%');
        expect(iframe.getAttribute('loading')).toBe('lazy');
        expect(iframe.getAttribute('referrerpolicy')).toBe('strict-origin-when-cross-origin');
        // giữ đúng cách viết của iframe gốc (allowFullScreen="" → React không xuất thuộc tính này, như trước BRAND-RENAME)
        expect(read('src/components/Contact.jsx')).toContain('allowFullScreen=""');

        const caption = container.querySelector('.contact-map-caption');
        expect(within(caption).getByText('Bản đồ vị trí tham chiếu')).toBeTruthy();
        expect(within(caption).getByText(ADDRESS)).toBeTruthy();
        expect(within(caption).getByRole('link', { name: PHONE }).getAttribute('href')).toBe(`tel:${PHONE}`);
        expect(within(caption).getByRole('link', { name: EMAIL }).getAttribute('href')).toBe(`mailto:${EMAIL}`);
        expect(container.querySelector('.contact-map-section').contains(caption)).toBe(true);
        expect(container.textContent).not.toContain('Bản đồ sẽ được cập nhật');
        expect(container.textContent).not.toContain('@gmai.com');
        expect(caption.querySelector('a[href^="mailto:"]').textContent).toBe(EMAIL);
    });

    it('khung bản đồ vẫn co giãn: thanh tiêu đề cố định, iframe chiếm phần còn lại', () => {
        const css = read('src/assets/css/main.css');
        expect(css).toMatch(/\.contact-map-section--captioned\s*{[^}]*display:\s*flex;[^}]*flex-direction:\s*column/s);
        expect(css).toMatch(/\.contact-map-section--captioned iframe\s*{[^}]*flex:\s*1 1 auto;[^}]*min-height:\s*0/s);
        expect(css).toMatch(/\.contact-map-section iframe\s*{[^}]*width:\s*100%/s); // luật responsive gốc còn nguyên
        expect(css).toMatch(/@media \(max-width: 992px\)[\s\S]*\.contact-map-section\s*{\s*height:\s*500px/);
    });
});

describe('thông tin lịch hẹn', () => {
    it('hotline giữ chỗ 1900-xxxx đã thành số thật bấm gọi được', async () => {
        appointmentService.getAppointmentById.mockResolvedValue({
            data: {
                id: 41, patientResponse: { fullName: 'Nguyen A' }, doctorResponse: { id: 5, fullName: 'BS Năm' },
                healthPlanResponse: null, date: '2026-10-21', time: '07:30:00', status: 'DA_XAC_NHAN', totalAmount: 100000,
            },
        });
        const { container } = render(
            <MemoryRouter initialEntries={['/dat-lich/thanh-cong/41']}>
                <Routes><Route path="/dat-lich/thanh-cong/:id" element={<AppointmentSuccessPage />} /></Routes>
            </MemoryRouter>,
        );
        await waitFor(() => expect(screen.getByRole('link', { name: PHONE })).toBeTruthy());
        expect(screen.getByRole('link', { name: PHONE }).getAttribute('href')).toBe(`tel:${PHONE}`);
        expect(container.textContent).not.toContain('1900-xxxx');
    });

    it('popup "Đặt lịch thành công" không hiển thị thông tin liên hệ nào cần đồng bộ', () => {
        const dialog = read('src/components/Appointment/AppointmentSuccessDialog.jsx');
        expect(dialog).not.toMatch(/tel:|mailto:|hotline|1900|@[a-z0-9-]+\.[a-z]/i);
    });
});

describe('không còn thông tin liên hệ cũ', () => {
    const walk = (dir) => fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
        const full = path.join(dir, e.name);
        if (e.isDirectory()) return walk(full);
        return /\.(jsx?|html)$/.test(e.name) && !/\.test\./.test(e.name) ? [full] : [];
    });
    const OLD = /1900[\s-]?(?:\d{3}[\s-]?\d{3}|xxxx)|09642|0379[\s.]?544|dakhoathaiha|3824[\s]?5678/i;
    // khối hotline cũ nằm trong chú thích JSX của tin tức mẫu (không hiển thị), nội dung tin giữ nguyên
    const ALLOW = new Set(['pages/NewsDetailPage.jsx']);

    it('mã nguồn và index.html không còn số/email cũ ngoài chú thích tin mẫu', () => {
        const src = path.join(projectRoot, 'src');
        const hits = [...walk(src), path.join(projectRoot, 'index.html')]
            .map((f) => path.relative(projectRoot, f).replace(/\\/g, '/').replace(/^src\//, ''))
            .filter((rel) => !ALLOW.has(rel))
            .filter((rel) => OLD.test(read(rel.startsWith('index') ? rel : `src/${rel}`)));
        expect(hits).toEqual([]);
    });

    it('không còn địa chỉ email sai tên miền (gmai.com) ở bất kỳ tệp nguồn nào', () => {
        const files = [...walk(path.join(projectRoot, 'src')), path.join(projectRoot, 'index.html')];
        // chỉ test này và chú thích đổi tên được nhắc tới tên sai
        expect(files.filter((f) => /@gmai\.com/.test(fs.readFileSync(f, 'utf8')))).toEqual([]);
    });

    it('các nơi hiển thị đều lấy từ cấu hình chung, không viết cứng số/email', () => {
        for (const rel of ['src/components/Header.jsx', 'src/components/Footer.jsx', 'src/components/Contact.jsx', 'src/pages/AppointmentSuccessPage.jsx']) {
            const text = read(rel);
            expect(text).toContain('CONTACT_INFO');
            expect(text).not.toContain(PHONE);
            expect(text).not.toContain(EMAIL);
        }
    });
});
