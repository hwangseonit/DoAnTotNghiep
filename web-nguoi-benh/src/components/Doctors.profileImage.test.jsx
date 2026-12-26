// DOCTOR-IMAGE-UPLOAD: bác sĩ mới thêm từ dashboard (có profileImage trong API) hiện đúng ảnh ở /doctors,
// không đổi ảnh chân dung theo ID của bác sĩ cũ; "Đặt lịch ngay" mang đúng bác sĩ mới sang form đặt lịch.
import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import appointmentService from '../services/appointmentService';
import Doctors from './Doctors';
import { portraitOf } from './doctorPortraits';

vi.mock('../services/appointmentService', () => ({
    default: { getDoctors: vi.fn(), getDegrees: vi.fn(), getDepartments: vi.fn() },
}));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn(), warning: vi.fn() } }));

const base = (id, fullName, extra = {}) => ({
    id, fullName, position: 'Bác sĩ', examinationFee: 100000,
    departmentResponse: { id: 1, name: 'Khoa 1' }, degreeResponse: { degreeId: 1, degreeName: 'Bằng 1' }, ...extra,
});
const DOCTORS = [
    base(1, 'Phạm Hoàng Nam'), // cũ, không có profileImage → chân dung theo ID
    base(99, 'Bác Sĩ Mới Một', { profileImage: 'http://127.0.0.1:5173/doctors/moi-1.jpg' }),
    base(100, 'Bác Sĩ Mới Hai', { profileImage: '/doctors/moi-2.jpg' }),
    base(101, 'Bác Sĩ Chưa Ảnh'), // mới, chưa có ảnh → ảnh mặc định, không lỗi
];

function BookingPage() {
    const location = useLocation();
    return <p>{`Đặt lịch với bác sĩ ID ${location.state?.doctorId} — ${location.state?.selectedDoctor?.fullName}`}</p>;
}

const renderPage = () => render(
    <MemoryRouter initialEntries={['/doctors']}>
        <Routes>
            <Route path="/doctors" element={<Doctors />} />
            <Route path="/dat-lich" element={<BookingPage />} />
        </Routes>
    </MemoryRouter>
);

const srcByName = () => Object.fromEntries(screen.getAllByRole('heading', { level: 4 }).map((h) => {
    const img = h.closest('.team-member').querySelector('.pic img');
    return [h.textContent, img.getAttribute('src')];
}));

beforeEach(() => {
    vi.clearAllMocks();
    appointmentService.getDoctors.mockResolvedValue({ data: DOCTORS });
    appointmentService.getDegrees.mockResolvedValue({ data: [{ degreeId: 1, degreeName: 'Bằng 1' }] });
    appointmentService.getDepartments.mockResolvedValue([{ id: 1, name: 'Khoa 1' }]);
});

it('shows the name once and only displays a valid title beneath it', async () => {
    appointmentService.getDoctors.mockResolvedValue({ data: [
        base(99, 'Lee Trần Hoàng Nam', { position: 'null. Lee Trần Hoàng Nam' }),
        base(100, 'Mai Hương', { position: 'ThS. Mai Hương' }),
    ] });
    renderPage();
    const name = await screen.findByRole('heading', { name: 'Lee Trần Hoàng Nam' });
    expect(name.closest('.member-info').querySelector('span')).toBeNull();
    expect(screen.getByText('ThS')).toBeTruthy();
});

it('uses profileImage from the API for a new doctor and keeps the ID portrait of old doctors', async () => {
    renderPage();
    await screen.findByText('Bác Sĩ Mới Một');
    const src = srcByName();
    expect(src['Bác Sĩ Mới Một']).toBe('http://127.0.0.1:5173/doctors/moi-1.jpg');
    expect(src['Bác Sĩ Mới Hai']).toBe('/doctors/moi-2.jpg');
    expect(src['Phạm Hoàng Nam']).toBe(portraitOf(1));
    // bác sĩ mới chưa có ảnh: vẫn có ảnh mặc định, không phải ảnh của người khác theo ID
    expect(src['Bác Sĩ Chưa Ảnh']).toBeTruthy();
    expect(src['Bác Sĩ Chưa Ảnh']).not.toBe('http://127.0.0.1:5173/doctors/moi-1.jpg');
});

it('"Đặt lịch ngay" of the new doctor carries that doctor ID and name to the booking form', async () => {
    renderPage();
    let card = await screen.findByText('Bác Sĩ Mới Một');
    while (card && card.querySelectorAll('.btn-appointment-now').length === 0) card = card.parentElement;
    expect(card.querySelectorAll('.btn-appointment-now')).toHaveLength(1);
    fireEvent.click(card.querySelector('.btn-appointment-now'));
    expect(screen.getByText('Đặt lịch với bác sĩ ID 99 — Bác Sĩ Mới Một')).toBeTruthy();
});
