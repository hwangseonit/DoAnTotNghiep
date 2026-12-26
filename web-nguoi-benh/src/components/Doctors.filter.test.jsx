// CATALOG-STAFF-BOOKING: Đội ngũ bác sĩ — tên, chức danh, khoa, bằng cấp lấy từ API; bộ lọc theo ID (không theo chữ),
// nên đổi tên khoa/bằng cấp không làm lệch kết quả lọc; "Đặt lịch ngay" mang đúng bác sĩ sang form đặt lịch.
import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import appointmentService from '../services/appointmentService';
import Doctors from './Doctors';

vi.mock('../services/appointmentService', () => ({
    default: { getDoctors: vi.fn(), getDegrees: vi.fn(), getDepartments: vi.fn() },
}));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn(), warning: vi.fn() } }));

const DOCTORS = [
    { id: 1, fullName: 'Phạm Hoàng Nam', position: 'Bác sĩ', examinationFee: 100000,
        departmentResponse: { id: 1, name: 'Khoa Khám bệnh' }, degreeResponse: { degreeId: 1, degreeName: 'Bác sĩ' } },
    { id: 3, fullName: 'Võ Anh Tuấn', position: 'Bác sĩ', examinationFee: 100000,
        departmentResponse: { id: 2, name: 'Khoa Khám tổng quát' }, degreeResponse: { degreeId: 1, degreeName: 'Bác sĩ' } },
    { id: 4, fullName: 'Trần Văn Sơn', position: 'Bác sĩ Chuyên khoa II', examinationFee: 300000,
        departmentResponse: { id: 3, name: 'Khoa Nội tổng quát' }, degreeResponse: { degreeId: 2, degreeName: 'Bác sĩ Chuyên khoa II' } },
    { id: 6, fullName: 'Nguyễn Bảo Khánh', position: 'Thạc sĩ, Bác sĩ', examinationFee: 240000,
        departmentResponse: { id: 4, name: 'Khoa Xét nghiệm' }, degreeResponse: { degreeId: 3, degreeName: 'Thạc sĩ Y học' } },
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

const shownNames = () => screen.getAllByRole('heading', { level: 4 }).map((h) => h.textContent);

beforeEach(() => {
    vi.clearAllMocks();
    appointmentService.getDoctors.mockResolvedValue({ data: DOCTORS });
    appointmentService.getDegrees.mockResolvedValue({ data: [
        { degreeId: 1, degreeName: 'Bác sĩ' }, { degreeId: 2, degreeName: 'Bác sĩ Chuyên khoa II' }, { degreeId: 3, degreeName: 'Thạc sĩ Y học' },
    ] });
    appointmentService.getDepartments.mockResolvedValue([
        { id: 1, name: 'Khoa Khám bệnh' }, { id: 2, name: 'Khoa Khám tổng quát' }, { id: 3, name: 'Khoa Nội tổng quát' }, { id: 4, name: 'Khoa Xét nghiệm' },
    ]);
});

it('shows names and titles exactly as returned by the API', async () => {
    renderPage();
    await screen.findByText('Phạm Hoàng Nam');
    expect(shownNames()).toEqual(['Phạm Hoàng Nam', 'Võ Anh Tuấn', 'Trần Văn Sơn', 'Nguyễn Bảo Khánh']);
    expect(screen.getAllByText('Bác sĩ', { selector: 'span' })).toHaveLength(2);
    expect(screen.getByText('Bác sĩ Chuyên khoa II', { selector: 'span' })).toBeTruthy();
    expect(screen.queryByText(/PKLT/)).toBeNull();
});

it('filters by department ID and by degree ID, independent of the display names', async () => {
    renderPage();
    await screen.findByText('Phạm Hoàng Nam');
    const [departmentSelect, degreeSelect] = screen.getAllByRole('combobox');
    expect(within(departmentSelect).getByRole('option', { name: 'Khoa Khám tổng quát' })).toHaveValue('2');

    fireEvent.change(departmentSelect, { target: { value: '1' } });
    expect(shownNames()).toEqual(['Phạm Hoàng Nam']);
    fireEvent.change(departmentSelect, { target: { value: '2' } });
    expect(shownNames()).toEqual(['Võ Anh Tuấn']);
    fireEvent.change(departmentSelect, { target: { value: '3' } });
    expect(shownNames()).toEqual(['Trần Văn Sơn']);

    fireEvent.change(departmentSelect, { target: { value: '' } });
    fireEvent.change(degreeSelect, { target: { value: '1' } });
    expect(shownNames()).toEqual(['Phạm Hoàng Nam', 'Võ Anh Tuấn']);
    fireEvent.change(degreeSelect, { target: { value: '3' } });
    expect(shownNames()).toEqual(['Nguyễn Bảo Khánh']);
});

it('"Đặt lịch ngay" carries the selected doctor ID to the booking form', async () => {
    renderPage();
    // vùng nhỏ nhất quanh tên bác sĩ có nút "Đặt lịch ngay" của chính thẻ đó
    let card = await screen.findByText('Trần Văn Sơn');
    while (card && card.querySelectorAll('.btn-appointment-now').length === 0) card = card.parentElement;
    expect(card.querySelectorAll('.btn-appointment-now')).toHaveLength(1);
    fireEvent.click(card.querySelector('.btn-appointment-now'));
    expect(screen.getByText('Đặt lịch với bác sĩ ID 4 — Trần Văn Sơn')).toBeTruthy();
});
