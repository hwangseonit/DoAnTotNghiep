// Chân dung minh họa của Đội ngũ bác sĩ: gắn theo ID bác sĩ, giữ nguyên khi tìm kiếm/lọc và ở trang chủ; ảnh cũ không bị đổi.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import appointmentService from '../services/appointmentService';
import Doctors from './Doctors';
import { DOCTOR_PORTRAITS, portraitOf } from './doctorPortraits';

vi.mock('../services/appointmentService', () => ({
    default: { getDoctors: vi.fn(), getDegrees: vi.fn(), getDepartments: vi.fn() },
}));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn(), warning: vi.fn() } }));

const doc = (id, fullName, departmentId, degreeId) => ({
    id, fullName, position: 'Bác sĩ', examinationFee: 100000,
    departmentResponse: { id: departmentId, name: `Khoa ${departmentId}` },
    degreeResponse: { degreeId, degreeName: `Bằng ${degreeId}` },
});
const DOCTORS = [
    doc(1, 'Phạm Hoàng Nam', 1, 1), doc(2, 'Đinh Thị Mai Hương', 1, 1), doc(3, 'Võ Anh Tuấn', 2, 1),
    doc(4, 'Trần Văn Sơn', 3, 2), doc(5, 'Nguyễn Sỹ Quang Huy', 3, 3), doc(6, 'Nguyễn Bảo Khánh', 4, 3),
];

const renderDoctors = (isHomePage = false) => render(<MemoryRouter><Doctors isHomePage={isHomePage} /></MemoryRouter>);
const cards = () => screen.getAllByRole('heading', { level: 4 }).map((h) => {
    const img = h.closest('.team-member').querySelector('.pic img');
    return [h.textContent, img.getAttribute('src'), img.getAttribute('alt')];
});
const srcByName = () => Object.fromEntries(cards().map(([name, src]) => [name, src]));

beforeEach(() => {
    vi.clearAllMocks();
    appointmentService.getDoctors.mockResolvedValue({ data: DOCTORS });
    appointmentService.getDegrees.mockResolvedValue({ data: [{ degreeId: 1, degreeName: 'Bằng 1' }, { degreeId: 2, degreeName: 'Bằng 2' }, { degreeId: 3, degreeName: 'Bằng 3' }] });
    appointmentService.getDepartments.mockResolvedValue([{ id: 1, name: 'Khoa 1' }, { id: 2, name: 'Khoa 2' }, { id: 3, name: 'Khoa 3' }, { id: 4, name: 'Khoa 4' }]);
});

describe('Chân dung bác sĩ theo ID', () => {
    it('maps each of the six doctor IDs to its own, distinct portrait file', () => {
        const ids = [1, 2, 3, 4, 5, 6];
        const urls = ids.map((id) => portraitOf(id));
        expect(urls.every(Boolean)).toBe(true);
        expect(new Set(urls).size).toBe(6);
        expect(Object.keys(DOCTOR_PORTRAITS).map(Number).sort()).toEqual(ids);
        expect(portraitOf(99)).toBeNull();
    });

    it('shows each doctor with the portrait of their own ID, keeping the card order', async () => {
        renderDoctors();
        await screen.findByText('Phạm Hoàng Nam');
        const shown = cards();
        expect(shown.map(([name]) => name)).toEqual(DOCTORS.map((d) => d.fullName));
        shown.forEach(([name, src, alt], index) => {
            expect(src).toBe(portraitOf(DOCTORS[index].id));
            expect(alt).toBe(name);
        });
    });

    it('keeps the same portrait per doctor after filtering by department, degree and name', async () => {
        renderDoctors();
        await screen.findByText('Phạm Hoàng Nam');
        const before = srcByName();
        const [departmentSelect, degreeSelect] = screen.getAllByRole('combobox');

        fireEvent.change(departmentSelect, { target: { value: '3' } });
        expect(cards().map(([n]) => n)).toEqual(['Trần Văn Sơn', 'Nguyễn Sỹ Quang Huy']);
        for (const [name, src] of cards()) expect(src).toBe(before[name]);

        fireEvent.change(departmentSelect, { target: { value: '' } });
        fireEvent.change(degreeSelect, { target: { value: '3' } });
        expect(cards().map(([n]) => n)).toEqual(['Nguyễn Sỹ Quang Huy', 'Nguyễn Bảo Khánh']);
        for (const [name, src] of cards()) expect(src).toBe(before[name]);

        fireEvent.change(degreeSelect, { target: { value: '' } });
        fireEvent.change(screen.getByPlaceholderText('Nhập tên bác sĩ...'), { target: { value: 'Tuấn' } });
        expect(cards()).toEqual([['Võ Anh Tuấn', before['Võ Anh Tuấn'], 'Võ Anh Tuấn']]);
        expect(before['Võ Anh Tuấn']).toBe(portraitOf(3));
    });

    it('keeps the portrait attached to the doctor when the API order changes', async () => {
        appointmentService.getDoctors.mockResolvedValue({ data: [...DOCTORS].reverse() });
        renderDoctors();
        await screen.findByText('Nguyễn Bảo Khánh');
        const srcs = srcByName();
        for (const d of DOCTORS) expect(srcs[d.fullName]).toBe(portraitOf(d.id));
    });

    it('home page (same component) gives the same person the same portrait', async () => {
        renderDoctors(true);
        await screen.findByText('Phạm Hoàng Nam');
        for (const [name, src] of cards()) expect(src).toBe(portraitOf(DOCTORS.find((d) => d.fullName === name).id));
    });

    it('a doctor without a portrait keeps the previous default image, which is not one of the new portraits', async () => {
        appointmentService.getDoctors.mockResolvedValue({ data: [doc(99, 'Bác sĩ mới', 1, 1)] });
        renderDoctors();
        await screen.findByText('Bác sĩ mới');
        const [[, src]] = cards();
        expect(src).toBeTruthy();
        expect(Object.values(DOCTOR_PORTRAITS)).not.toContain(src);
    });

    it('keeps the card controls: "Đặt lịch ngay" is still inside each card', async () => {
        renderDoctors();
        await screen.findByText('Phạm Hoàng Nam');
        const card = screen.getByText('Phạm Hoàng Nam').closest('.team-member');
        expect(within(card).getAllByRole('button', { name: 'Đặt lịch ngay' }).length).toBeGreaterThan(0);
    });
});

describe('Tệp ảnh', () => {
    const here = path.dirname(fileURLToPath(import.meta.url));
    const root = path.resolve(here, '../assets/images/doctors');
    const read = (rel) => fs.readFileSync(path.join(root, rel));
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

    it('six portraits are square 600x600 JPEG photos, all different, and no SVG portrait is left', () => {
        const files = [1, 2, 3, 4, 5, 6].map((id) => read(`portraits/doctor-${id}.jpg`));
        for (const buf of files) {
            expect(buf[0]).toBe(0xff);
            expect(buf[1]).toBe(0xd8);
            expect(jpegSize(buf)).toEqual([600, 600]);
            expect(buf.length).toBeLessThan(300 * 1024);
        }
        expect(new Set(files.map((f) => sha(f))).size).toBe(6);
        expect(fs.readdirSync(path.join(root, 'portraits')).filter((f) => f.endsWith('.svg'))).toEqual([]);
    });

    it('the previous images are untouched (still used by the Services page)', () => {
        const expected = {
            'doctors-1.jpg': 'b09361bbf0f9bc6976f195be32f1260f982966747d99ab335b661fd62aee44f0',
            'doctors-2.jpg': '2ff7f6f655fc1fbe080f6a76ffd00e9bd080f678fd2b0c41af9b9888e5d87d1a',
            'doctors-3.jpg': '99ebc2939be73e10e906fb92cc7dceaf93840157379bc43e14df9c6fdbe2fb29',
            'doctors-4.jpg': 'aedbf2b2ad8a146a24d83ea88ff70afec41f1ca66741e3ac825c434e6990c71a',
        };
        for (const [file, hash] of Object.entries(expected)) expect(sha(read(file))).toBe(hash);
        const services = fs.readFileSync(path.resolve(here, 'Services.jsx'), 'utf8');
        for (const n of [1, 2, 3, 4]) expect(services).toContain(`doctors/doctors-${n}.jpg`);
    });
});
