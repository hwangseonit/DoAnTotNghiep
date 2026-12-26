// Ảnh dịch vụ theo MÃ dịch vụ: cùng một dịch vụ cùng một ảnh ở trang chủ, danh sách Dịch vụ y tế và trang Xem chi tiết;
// không phụ thuộc thứ tự thẻ; ảnh cũ (bác sĩ, departments) không bị đổi.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import appointmentService from '../services/appointmentService';
import Services from './Services';
import ServiceDetailPage from '../pages/ServiceDetailPage';
import { SERVICE_PHOTOS, servicePhotoOf } from './servicePhotos';

vi.mock('./Header', () => ({ default: () => null }));
vi.mock('./Footer', () => ({ default: () => null }));
vi.mock('../components/Header', () => ({ default: () => null }));
vi.mock('../components/Footer', () => ({ default: () => null }));
vi.mock('../services/appointmentService', () => ({
    default: { getServices: vi.fn(), getServiceDetail: vi.fn() },
}));

const PACKAGE_CODES = ['GOI_KSK_CB', 'GOI_TU_VAN_DINH_DUONG', 'GOI_KHAM_NHANH', 'GOI_KSK_TQ', 'GOI_TIEU_DUONG', 'GOI_THAN_HUYET_HOC'];
const CODES = ['GOI_KSK_CB', 'KHAM_DINH_DUONG', 'PKLT-DV-01', 'PKLT-MW-DV01', 'PKLT-MW-XN01', 'XN_MAU_TQ'];
const LIST = [
    { id: 1, code: 'PKLT-DV-01', name: 'Gói khám sức khỏe tổng quát', type: 'DICH_VU', price: 150000, description: 'a' },
    { id: 3, code: 'PKLT-MW-DV01', name: 'Khám theo khoa tại quầy', type: 'DICH_VU', price: 120000, description: 'b' },
    { id: 4, code: 'PKLT-MW-XN01', name: 'Xét nghiệm đường huyết (Glucose)', type: 'XET_NGHIEM', price: 80000, description: 'c' },
    { id: 5, code: 'XN_MAU_TQ', name: 'Xét nghiệm máu tổng quát (CBC)', type: 'XET_NGHIEM', price: 150000, description: 'd' },
    { id: 6, code: 'GOI_KSK_CB', name: 'Gói khám sức khỏe cơ bản', type: 'DICH_VU', price: 450000, description: 'e' },
    { id: 8, code: 'KHAM_DINH_DUONG', name: 'Khám tư vấn dinh dưỡng', type: 'DICH_VU', price: 200000, description: 'f' },
];

const renderList = (isHomePage = false) => render(<MemoryRouter><Services isHomePage={isHomePage} /></MemoryRouter>);
const photosByName = () => {
    const out = {};
    for (const h of screen.getAllByRole('heading')) {
        const card = h.closest('.service-card-modern');
        const img = card && card.querySelector('.service-card-image img');
        if (img) out[h.textContent] = img.getAttribute('src');
    }
    return out;
};

beforeEach(() => {
    vi.clearAllMocks();
    appointmentService.getServices.mockResolvedValue(LIST);
});

describe('Ảnh dịch vụ theo mã', () => {
    it('maps the six service codes to six distinct photos', () => {
        // 6 gói khám (15/11/2026) có ảnh riêng theo mã, ảnh Pexels mới; không dùng chung ảnh với dịch vụ cũ
        expect(Object.keys(SERVICE_PHOTOS).sort()).toEqual([...CODES, ...PACKAGE_CODES.filter((c) => !CODES.includes(c))].sort());
        const packageUrls = PACKAGE_CODES.map((c) => servicePhotoOf(c));
        expect(packageUrls.every(Boolean)).toBe(true);
        expect(new Set(packageUrls).size).toBe(6);
        expect(servicePhotoOf('GOI_TU_VAN_DINH_DUONG')).not.toBe(servicePhotoOf('KHAM_DINH_DUONG'));
        const urls = CODES.map((c) => servicePhotoOf(c));
        expect(urls.every(Boolean)).toBe(true);
        expect(new Set(urls).size).toBe(6);
        expect(servicePhotoOf('KHAC')).toBeNull();
        expect(servicePhotoOf(undefined)).toBeNull();
    });

    it('list page shows each service with the photo of its code', async () => {
        renderList();
        await screen.findByRole('heading', { name: 'Khám theo khoa tại quầy' });
        const shown = photosByName();
        for (const s of LIST) expect(shown[s.name]).toBe(servicePhotoOf(s.code));
    });

    it('the photo follows the code, not the card order', async () => {
        renderList();
        await screen.findByRole('heading', { name: 'Khám theo khoa tại quầy' });
        const first = photosByName();
        document.body.innerHTML = '';
        appointmentService.getServices.mockResolvedValue([...LIST].reverse());
        renderList();
        await screen.findByRole('heading', { name: 'Khám theo khoa tại quầy' });
        expect(photosByName()).toEqual(first);
    });

    it('home page (same component) shows the same photos as the list page', async () => {
        renderList(true);
        await screen.findByRole('heading', { name: 'Khám theo khoa tại quầy' });
        const shown = photosByName();
        const names = Object.keys(shown);
        expect(names.length).toBeGreaterThan(0);   // trang chủ chỉ hiện một phần danh sách
        for (const name of names) expect(shown[name]).toBe(servicePhotoOf(LIST.find((s) => s.name === name).code));
    });

    it('a service without a photo keeps the previous placeholder, which is not one of the new photos', async () => {
        appointmentService.getServices.mockResolvedValue([{ id: 9, code: 'KHAC', name: 'Dịch vụ khác', type: 'DICH_VU', price: 1, description: 'x' }]);
        renderList();
        await screen.findByRole('heading', { name: 'Dịch vụ khác' });
        const src = photosByName()['Dịch vụ khác'];
        expect(src).toBeTruthy();
        expect(Object.values(SERVICE_PHOTOS)).not.toContain(src);
    });

    it.each(LIST)('detail page of $code uses the same photo as the list', async (service) => {
        appointmentService.getServiceDetail.mockResolvedValue({ data: service });
        render(
            <MemoryRouter initialEntries={['/services/' + service.id]}>
                <Routes><Route path="/services/:id" element={<ServiceDetailPage />} /></Routes>
            </MemoryRouter>
        );
        const img = (await screen.findAllByAltText(service.name))[0];
        expect(img.getAttribute('src')).toBe(servicePhotoOf(service.code));
    });

    it('detail page of a service without a photo keeps the previous department image', async () => {
        appointmentService.getServiceDetail.mockResolvedValue({ data: { id: 9, code: 'KHAC', name: 'Dịch vụ khác', type: 'DICH_VU', price: 1 } });
        render(
            <MemoryRouter initialEntries={['/services/9']}>
                <Routes><Route path="/services/:id" element={<ServiceDetailPage />} /></Routes>
            </MemoryRouter>
        );
        const img = (await screen.findAllByAltText('Dịch vụ khác'))[0];
        expect(Object.values(SERVICE_PHOTOS)).not.toContain(img.getAttribute('src'));
    });
});

describe('Tệp ảnh', () => {
    const here = path.dirname(fileURLToPath(import.meta.url));
    const images = path.resolve(here, '../assets/images');
    const sha = (data) => crypto.createHash('sha256').update(data).digest('hex');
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

    it.each(CODES)('%s.jpg is a 1200x900 (4:3) JPEG under 400 KB, named by its service code', (code) => {
        const buf = fs.readFileSync(path.join(images, 'services', `${code}.jpg`));
        expect(buf[0]).toBe(0xff);
        expect(buf[1]).toBe(0xd8);
        expect(jpegSize(buf)).toEqual([1200, 900]);
        expect(buf.length).toBeLessThan(400 * 1024);
    });

    it.each(PACKAGE_CODES)('packages/%s.jpg is a 1200x900 (4:3) JPEG under 400 KB', (code) => {
        const buf = fs.readFileSync(path.join(images, 'packages', `${code}.jpg`));
        expect(buf[0]).toBe(0xff);
        expect(buf[1]).toBe(0xd8);
        expect(jpegSize(buf)).toEqual([1200, 900]);
        expect(buf.length).toBeLessThan(400 * 1024);
    });

    it('six package photos are all different and differ from every existing service photo (old files stay)', () => {
        const pkg = PACKAGE_CODES.map((c) => sha(fs.readFileSync(path.join(images, 'packages', `${c}.jpg`))));
        expect(new Set(pkg).size).toBe(6);
        const old = fs.readdirSync(path.join(images, 'services')).filter((f) => f.endsWith('.jpg'))
            .map((f) => sha(fs.readFileSync(path.join(images, 'services', f))));
        for (const h of pkg) expect(old).not.toContain(h);
        expect(fs.readFileSync(path.join(images, 'packages', 'CREDITS.txt'), 'utf8')).toContain('Pexels License');
    });

    it('the six service photos are all different files and none overwrites an existing image', () => {
        const hashes = CODES.map((c) => sha(fs.readFileSync(path.join(images, 'services', `${c}.jpg`))));
        expect(new Set(hashes).size).toBe(6);
        const expected = {
            'departments-1.jpg': '319378fce15836bb1a75b87ed57bb22ba4e3027d930d2855bb50d229db7dcb7f',
            'doctors/doctors-1.jpg': 'b09361bbf0f9bc6976f195be32f1260f982966747d99ab335b661fd62aee44f0',
            'doctors/doctors-2.jpg': '2ff7f6f655fc1fbe080f6a76ffd00e9bd080f678fd2b0c41af9b9888e5d87d1a',
            'doctors/doctors-3.jpg': '99ebc2939be73e10e906fb92cc7dceaf93840157379bc43e14df9c6fdbe2fb29',
            'doctors/doctors-4.jpg': 'aedbf2b2ad8a146a24d83ea88ff70afec41f1ca66741e3ac825c434e6990c71a',
        };
        for (const [file, hash] of Object.entries(expected)) expect(sha(fs.readFileSync(path.join(images, file)))).toBe(hash);
        const portraits = fs.readdirSync(path.join(images, 'doctors', 'portraits'));
        expect(portraits.length).toBe(6);   // chân dung bác sĩ không bị đụng tới
    });
});
