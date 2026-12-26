import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { StrictMode } from 'react';
import { toast } from 'sonner';
import appointmentService from '../../services/appointmentService';
import { ApiError } from '../../services/api';
import AppointmentForm from './AppointmentForm';

vi.mock('../../services/appointmentService', () => ({
    default: {
        getPatients: vi.fn(),
        getDepartments: vi.fn(),
        getDoctorsByDepartment: vi.fn(),
        getServices: vi.fn(),
        getAvailableSchedules: vi.fn(),
        getInvalidTimesForService: vi.fn(),
        getServiceAvailability: vi.fn(),
        createAppointment: vi.fn(),
        sendEmailSuccess: vi.fn(),
    },
}));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() } }));
vi.mock('../Profile/AddFamilyMemberModal', () => ({ default: () => null }));
const navigateMock = vi.fn();
vi.mock('react-router-dom', async (importOriginal) => {
    const actual = await importOriginal();
    return { ...actual, useNavigate: () => navigateMock };
});

const PATIENTS = [
    { id: 3, fullName: 'Nguyen A', code: 'BN1', verified: true },
    { id: 4, fullName: 'Tran B', code: 'BN2', verified: true },
    { id: 8, fullName: 'Le C', code: 'BN3', verified: false },
];
const DOCTORS = [
    { id: 5, fullName: 'BS Năm', position: 'ThS' },
    { id: 6, fullName: 'BS Sáu', position: 'BS' },
];

const deferred = () => {
    let resolve;
    let reject;
    const promise = new Promise((res, rej) => {
        resolve = res;
        reject = rej;
    });
    return { promise, resolve, reject };
};

const daySchedule = (date, rows) => ({ data: [{ date, dateName: 'X', totalSlot: rows.length, doctors: rows }], message: 'ok' });
const row = (doctorId, shift, times, fee = 100000) => ({
    id: doctorId, fullName: 'BS', shift, examinationFee: fee, available: true, invalidTimes: [], availableTimes: times,
});
const schedule = (doctorId, times, date = '2026-10-21') => daySchedule(date, [row(doctorId, 'SANG', times)]);

const renderForm = () => render(<MemoryRouter><AppointmentForm /></MemoryRouter>);

const svc = appointmentService;

async function chooseDoctor(user, { patientId = '3', doctorId = '5', dateLabel = 'Ngày mai - 21/10/2026' } = {}) {
    await screen.findByRole('option', { name: /Nguyen A/ });
    await user.selectOptions(screen.getByLabelText(/Chọn bệnh nhân/), patientId);
    await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'CHUYEN_KHOA');
    await screen.findByRole('option', { name: 'Nội' });
    await user.selectOptions(screen.getByLabelText(/Chọn chuyên khoa/), '1');
    await screen.findByRole('option', { name: /BS Năm/ });
    if (doctorId) {
        await user.selectOptions(screen.getByLabelText(/Chọn bác sĩ/), doctorId);
    }
    if (dateLabel) {
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: dateLabel }));
    }
}

async function pickTime(user, label) {
    await user.click(screen.getByLabelText('Giờ khám'));
    await user.click(await screen.findByRole('button', { name: label }));
}

async function openConfirm(user) {
    await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
    return screen.findByRole('dialog', { name: 'Xác nhận đặt lịch' });
}

beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-20T02:00:00Z')); // 09:00 ngày 20/10 tại Việt Nam
    navigateMock.mockReset();
    svc.getPatients.mockResolvedValue({ data: PATIENTS });
    svc.getDepartments.mockResolvedValue([{ id: 1, name: 'Nội' }, { id: 2, name: 'Ngoại' }]);
    svc.getDoctorsByDepartment.mockResolvedValue(DOCTORS);
    svc.getServices.mockResolvedValue({ data: [{ id: 21, name: 'Xét nghiệm máu', type: 'XET_NGHIEM' }] });
    svc.getAvailableSchedules.mockResolvedValue(schedule(5, ['07:00:00', '07:30:00', '08:00:00']));
    svc.getInvalidTimesForService.mockResolvedValue({ data: { invalidTimes: ['07:00:00'] } });
    svc.createAppointment.mockResolvedValue({ data: { id: 41, status: 'DA_XAC_NHAN', totalAmount: 100000, date: '2026-10-21', time: '07:00:00' } });
    svc.sendEmailSuccess.mockResolvedValue({});
});

afterEach(() => {
    vi.useRealTimers();
});

it('prefills the doctor card selection in StrictMode without a success toast or booking request', async () => {
    render(
        <StrictMode>
            <MemoryRouter initialEntries={[{
                pathname: '/dat-lich',
                state: { selectedDoctor: { ...DOCTORS[1], departmentResponse: { id: 1, name: 'Nội' } } },
            }]}>
                <AppointmentForm />
            </MemoryRouter>
        </StrictMode>
    );

    await screen.findByRole('option', { name: /BS Sáu/ });
    expect(screen.getByLabelText(/Chọn loại khám/)).toHaveValue('CHUYEN_KHOA');
    expect(screen.getByLabelText(/Chọn chuyên khoa/)).toHaveValue('1');
    expect(screen.getByLabelText(/Chọn bác sĩ/)).toHaveValue('6');
    expect(toast.success).not.toHaveBeenCalled();
    expect(screen.queryByRole('dialog', { name: /Đặt lịch thành công/i })).not.toBeInTheDocument();
    expect(svc.createAppointment).not.toHaveBeenCalled();
});

describe('AppointmentForm — nhánh bác sĩ: giờ khả dụng', () => {
    it('uses only availableTimes of the selected doctor and date, shows evening and no legacy 11:30', async () => {
        svc.getAvailableSchedules.mockResolvedValue({
            data: [
                { date: '2026-10-20', doctors: [row(5, 'SANG', ['09:00:00'])] },
                {
                    date: '2026-10-21', totalSlot: 3, doctors: [
                        row(6, 'SANG', ['08:00:00']),
                        row(5, 'SANG', ['07:00', '11:00']),
                        row(5, 'TOI', ['18:00:00'], 100000),
                    ]
                },
            ], message: 'ok',
        });
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);

        expect(await screen.findByTestId('doctor-fee-estimate')).toHaveTextContent('100.000đ');
        expect(svc.getAvailableSchedules).toHaveBeenLastCalledWith({ startDate: '2026-10-21', endDate: '2026-10-21', doctorId: 5 });
        await user.click(screen.getByLabelText('Giờ khám'));
        expect(screen.getByRole('tab', { name: /Buổi sáng/ })).toHaveTextContent('07:00 - 11:30');
        expect(screen.getByRole('button', { name: '07:00 - 07:30' })).toBeInTheDocument();
        expect(screen.getByRole('button', { name: '11:00 - 11:30' })).toBeInTheDocument();
        expect(screen.queryByRole('button', { name: '11:30 - 12:00' })).toBeNull();
        expect(screen.queryByRole('button', { name: '08:00 - 08:30' })).toBeNull();
        await user.click(screen.getByRole('tab', { name: /Buổi tối/ }));
        expect(screen.getByRole('button', { name: '18:00 - 18:30' })).toBeInTheDocument();
    });

    it('opens the time picker on the only shift that has slots (evening only)', async () => {
        svc.getAvailableSchedules.mockResolvedValue(daySchedule('2026-10-21', [row(5, 'TOI', ['17:00:00', '17:30:00'])]));
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        await screen.findByTestId('doctor-fee-estimate');
        await user.click(screen.getByLabelText('Giờ khám'));
        expect(screen.getByRole('tab', { name: /Buổi tối/ })).toHaveAttribute('aria-selected', 'true');
        expect(screen.getByRole('button', { name: '17:30 - 18:00' })).toBeInTheDocument();
    });

    it('keeps the free slots of a partially-on-leave shift selectable (available=false is ignored)', async () => {
        svc.getAvailableSchedules.mockResolvedValue(daySchedule('2026-10-21', [
            { ...row(5, 'SANG', ['08:30:00', '10:00:00']), available: false, invalidTimes: ['07:30:00'] },
        ]));
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '10:00 - 10:30');
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('10:00 - 10:30');
    });

    it('blocks booking on an invalid payload and never falls back to the old grid', async () => {
        svc.getAvailableSchedules.mockResolvedValue(daySchedule('2026-10-21', [{ ...row(5, 'SANG', []), availableTimes: null }]));
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);

        expect(await screen.findByTestId('doctor-slot-status')).toHaveTextContent(/không hợp lệ/);
        await user.click(screen.getByLabelText('Giờ khám'));
        expect(screen.queryByRole('button', { name: /07:00 - 07:30/ })).toBeNull();
        expect(document.querySelector('.time-picker-empty')).toHaveTextContent(/không hợp lệ/);
        await user.click(screen.getByRole('button', { name: 'Đóng' }));
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });

    it('a failed reload clears the old time and never submits with stale slots', async () => {
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '07:30 - 08:00');

        svc.getAvailableSchedules.mockRejectedValueOnce(new ApiError('boom', { kind: 'network' }));
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: /22\/10\/2026/ }));

        expect(await screen.findByTestId('doctor-slot-status')).toHaveTextContent('Không tải được lịch khám');
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('');
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(svc.createAppointment).not.toHaveBeenCalled();
        expect(screen.queryByRole('dialog')).toBeNull();
    });
});

describe('AppointmentForm — response đến sai thứ tự', () => {
    it('A → B → A: only the latest request wins, stale success/failure leave no trace', async () => {
        const reqs = [deferred(), deferred(), deferred()];
        svc.getAvailableSchedules
            .mockReturnValueOnce(reqs[0].promise)
            .mockReturnValueOnce(reqs[1].promise)
            .mockReturnValueOnce(reqs[2].promise);
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user, { doctorId: '5' });
        await user.selectOptions(screen.getByLabelText(/Chọn bác sĩ/), '6');
        await user.selectOptions(screen.getByLabelText(/Chọn bác sĩ/), '5');
        expect(svc.getAvailableSchedules).toHaveBeenCalledTimes(3);

        await act(async () => reqs[2].resolve(schedule(5, ['09:00:00'])));
        await act(async () => reqs[0].resolve(schedule(5, ['07:00:00'])));
        await act(async () => reqs[1].reject(new ApiError('late', { kind: 'network' })));

        await user.click(screen.getByLabelText('Giờ khám'));
        expect(screen.getByRole('button', { name: '09:00 - 09:30' })).toBeInTheDocument();
        expect(screen.queryByRole('button', { name: '07:00 - 07:30' })).toBeNull();
        expect(toast.error).not.toHaveBeenCalled();
        expect(screen.queryByText('Không tải được lịch khám của bác sĩ.')).toBeNull();
    });

    it('deselecting the doctor invalidates the pending request', async () => {
        const pending = deferred();
        svc.getAvailableSchedules.mockReturnValueOnce(pending.promise);
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        await user.selectOptions(screen.getByLabelText(/Chọn bác sĩ/), '');
        await act(async () => pending.reject(new ApiError('x', { kind: 'network' })));
        await act(async () => Promise.resolve());

        expect(screen.queryByTestId('doctor-slot-status')).toBeNull();
        expect(screen.queryByTestId('doctor-fee-estimate')).toBeNull();
        expect(toast.error).not.toHaveBeenCalled();
    });

    it('changing the appointment type invalidates the pending doctor request', async () => {
        const pending = deferred();
        svc.getAvailableSchedules.mockReturnValueOnce(pending.promise);
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        // BOOKING-SYNC-1: nhánh dịch vụ đã đóng trên web; bỏ chọn loại khám vẫn phải vô hiệu yêu cầu lịch bác sĩ đang chờ
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), '');
        await act(async () => pending.resolve(daySchedule('2026-10-21', [{ ...row(5, 'SANG', []), availableTimes: 'bad' }])));

        expect(toast.error).not.toHaveBeenCalled();
        expect(screen.queryByTestId('doctor-slot-status')).toBeNull();
    });

    it('ignores the doctor list of a previously selected department', async () => {
        const dept1 = deferred();
        svc.getDoctorsByDepartment.mockImplementation((id) => (id === 1 ? dept1.promise : Promise.resolve([{ id: 7, fullName: 'BS Bảy', position: 'BS' }])));
        const user = userEvent.setup();
        renderForm();
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'CHUYEN_KHOA');
        await screen.findByRole('option', { name: 'Nội' });
        await user.selectOptions(screen.getByLabelText(/Chọn chuyên khoa/), '1');
        await user.selectOptions(screen.getByLabelText(/Chọn chuyên khoa/), '2');
        await screen.findByRole('option', { name: /BS Bảy/ });
        await act(async () => dept1.resolve(DOCTORS));

        const doctorSelect = screen.getByLabelText(/Chọn bác sĩ/);
        expect(within(doctorSelect).queryByRole('option', { name: /BS Năm/ })).toBeNull();
        expect(within(doctorSelect).getByRole('option', { name: /BS Bảy/ })).toBeInTheDocument();
    });
});

describe('AppointmentForm — đổi lựa chọn và bệnh nhân', () => {
    it('from a doctor card of department A: switching to B, loading doctor B, then back to A drops doctor B and its slots', async () => {
        const doctorA = { id: 5, fullName: 'BS Năm', position: 'ThS', departmentResponse: { id: 1, name: 'Nội' } };
        svc.getDoctorsByDepartment.mockImplementation((deptId) => Promise.resolve(
            deptId === 1 ? DOCTORS : [{ id: 7, fullName: 'BS Bảy', position: 'BS' }]));
        svc.getAvailableSchedules.mockImplementation(({ doctorId, startDate }) => Promise.resolve(
            schedule(doctorId, doctorId === 7 ? ['15:00:00'] : ['07:00:00'], startDate)));
        const user = userEvent.setup();
        render(
            <MemoryRouter initialEntries={[{ pathname: '/dat-lich', state: { selectedDoctor: doctorA } }]}>
                <AppointmentForm />
            </MemoryRouter>,
        );
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.selectOptions(screen.getByLabelText(/Chọn bệnh nhân/), '3');
        await waitFor(() => expect(screen.getByLabelText(/Chọn bác sĩ/)).toHaveValue('5'));

        await user.selectOptions(screen.getByLabelText(/Chọn chuyên khoa/), '2');
        await screen.findByRole('option', { name: /BS Bảy/ });
        await user.selectOptions(screen.getByLabelText(/Chọn bác sĩ/), '7');
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: 'Ngày mai - 21/10/2026' }));
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '15:00 - 15:30');

        await user.selectOptions(screen.getByLabelText(/Chọn chuyên khoa/), '1');
        await screen.findByRole('option', { name: /BS Năm/ });
        const callsAfterSwitch = svc.getAvailableSchedules.mock.calls.length;

        expect(screen.getByLabelText(/Chọn bác sĩ/)).toHaveValue('');
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('');
        expect(screen.queryByTestId('doctor-fee-estimate')).toBeNull();
        await user.click(screen.getByLabelText('Giờ khám'));
        expect(screen.queryByRole('button', { name: '15:00 - 15:30' })).toBeNull();
        if (screen.queryByRole('button', { name: 'Đóng' })) {
            await user.click(screen.getByRole('button', { name: 'Đóng' }));
        }
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(screen.queryByRole('dialog')).toBeNull();
        expect(svc.createAppointment).not.toHaveBeenCalled();
        expect(svc.getAvailableSchedules.mock.calls.length).toBe(callsAfterSwitch);
    });

    it('changing the patient closes the confirmation and clears the time', async () => {
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '07:00 - 07:30');
        await openConfirm(user);
        // overlay đang mở: đổi bệnh nhân qua sự kiện change trực tiếp
        fireEvent.change(screen.getByLabelText(/Chọn bệnh nhân/), { target: { value: '4' } });

        expect(screen.queryByRole('dialog')).toBeNull();
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('');
    });

    it('changing the doctor or the date clears the time', async () => {
        svc.getAvailableSchedules.mockImplementation(({ doctorId, startDate }) => Promise.resolve(schedule(doctorId, ['07:00:00'], startDate)));
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '07:00 - 07:30');
        await user.selectOptions(screen.getByLabelText(/Chọn bác sĩ/), '6');
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('');

        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '07:00 - 07:30');
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: /23\/10\/2026/ }));
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('');
    });

    it('blocks unverified patients in the doctor branch (S2: the service branch blocks them too)', async () => {
        const user = userEvent.setup();
        renderForm();
        await screen.findByRole('option', { name: /Le C/ });
        // chưa chọn loại khám: chưa áp chặn
        expect(screen.getByRole('option', { name: /Le C/ })).not.toBeDisabled();
        await user.selectOptions(screen.getByLabelText(/Chọn bệnh nhân/), '8');
        // nhánh dịch vụ (S1 yêu cầu liên kết đã xác thực) đã đóng trên web (BOOKING-SYNC-1); hành vi chặn của nhánh này
        // được giữ trong AppointmentForm.service.test.jsx (bật cờ SERVICE_BOOKING_ONLINE trong test)

        // nhánh bác sĩ: hiện cảnh báo, chặn đặt lịch
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'CHUYEN_KHOA');
        expect(screen.getByRole('option', { name: 'Le C - BN3 (chưa xác thực)' })).toBeDisabled();
        expect(screen.getByRole('alert')).toHaveTextContent('chưa được xác thực');
        await screen.findByRole('option', { name: 'Nội' });
        await user.selectOptions(screen.getByLabelText(/Chọn chuyên khoa/), '1');
        await screen.findByRole('option', { name: /BS Năm/ });
        await user.selectOptions(screen.getByLabelText(/Chọn bác sĩ/), '5');
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: 'Ngày mai - 21/10/2026' }));
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '07:00 - 07:30');
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(screen.queryByRole('dialog')).toBeNull();
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('chưa được xác thực'));
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });
});

describe('AppointmentForm — gửi yêu cầu', () => {
    async function readyToConfirm(user, time = '07:00 - 07:30') {
        renderForm();
        await chooseDoctor(user);
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, time);
        return openConfirm(user);
    }

    it('shows the snapshot with the estimated fee and posts only the contract fields', async () => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        expect(dialog).toHaveTextContent('Nguyen A');
        expect(dialog).toHaveTextContent('BS Năm');
        expect(dialog).toHaveTextContent('Thứ 4, 21/10/2026');
        expect(dialog).toHaveTextContent('07:00 - 07:30');
        expect(dialog).toHaveTextContent('100.000đ');
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(svc.createAppointment).toHaveBeenCalledTimes(1));
        expect(svc.createAppointment.mock.calls[0][0]).toEqual({
            patientId: 3, doctorId: 5, date: '2026-10-21', time: '07:00:00', symptoms: '',
        });
    });

    it('shows a 0 fee as 0đ', async () => {
        svc.getAvailableSchedules.mockResolvedValue(daySchedule('2026-10-21', [row(5, 'SANG', ['07:00:00'], 0)]));
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        expect(await screen.findByTestId('doctor-fee-estimate')).toHaveTextContent('0đ');
    });

    it('two confirmations while the POST is pending produce a single POST and lock the form', async () => {
        const post = deferred();
        svc.createAppointment.mockReturnValueOnce(post.promise);
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        const confirm = within(dialog).getByRole('button', { name: 'Xác nhận' });
        // Hai cú bấm trong cùng một lượt, trước khi React render lại: chỉ ref đồng bộ chặn được
        await act(async () => {
            confirm.click();
            confirm.click();
        });
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(screen.getByRole('button', { name: /Đang xử lý/ })).toBeDisabled();
        expect(screen.getByLabelText(/Chọn bác sĩ/)).toBeDisabled();
        fireEvent.click(screen.getByRole('button', { name: /Đang xử lý/ }));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        await act(async () => post.resolve({ data: { id: 41, status: 'DA_XAC_NHAN', totalAmount: 100000 } }));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('re-checks at confirmation: a slot that disappeared after opening the dialog is not posted', async () => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        // bỏ chọn bác sĩ khi hộp xác nhận đang mở (sự kiện trực tiếp lên select)
        fireEvent.change(screen.getByLabelText(/Chọn bác sĩ/), { target: { value: '' } });
        expect(screen.queryByRole('dialog')).toBeNull();
        expect(dialog).not.toBeInTheDocument();
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });

    it('re-checks the date at confirmation after midnight (Vietnam time)', async () => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        vi.setSystemTime(new Date('2026-10-21T17:00:01Z')); // đã sang 22/10 tại Việt Nam
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        expect(svc.createAppointment).not.toHaveBeenCalled();
        expect(toast.warning).toHaveBeenCalledWith(expect.stringContaining('không còn trong khoảng'));
        expect(screen.getByLabelText('Ngày khám')).toHaveValue('');
    });

    it.each([
        ['APPT_409_DOCTOR', true],
        ['APPT_409_LEAVE', true],
        ['APPT_400_SLOT', true],
    ])('%s clears the time, reloads the schedule and never re-posts', async (code) => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('conflict', { kind: 'http', status: 409, code }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        const getsBefore = svc.getAvailableSchedules.mock.calls.length;
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(svc.getAvailableSchedules.mock.calls.length).toBe(getsBefore + 1));
        expect(toast.error).toHaveBeenCalled();
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('');
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).not.toBeDisabled();
    });

    it('APPT_409_PATIENT clears the time without expecting the doctor schedule to resolve it', async () => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('conflict', { kind: 'http', status: 409, code: 'APPT_409_PATIENT' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        const getsBefore = svc.getAvailableSchedules.mock.calls.length;
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(screen.getByLabelText('Giờ khám')).toHaveValue(''));
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Bệnh nhân đã có lịch hẹn'));
        expect(svc.getAvailableSchedules.mock.calls.length).toBe(getsBefore);
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('APPT_409_LOCK keeps the choice but allows resubmitting only after a fresh successful reload', async () => {
        const reload = deferred();
        svc.createAppointment.mockRejectedValueOnce(new ApiError('lock', { kind: 'http', status: 409, code: 'APPT_409_LOCK' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        svc.getAvailableSchedules.mockReturnValueOnce(reload.promise);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('đang xử lý')));
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('07:00 - 07:30');
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(screen.queryByRole('dialog')).toBeNull(); // lịch đang tải lại → chưa cho xác nhận
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);

        await act(async () => reload.resolve(schedule(5, ['07:00:00', '08:00:00'])));
        const again = await openConfirm(user);
        expect(again).toHaveTextContent('07:00 - 07:30');
        expect(svc.createAppointment).toHaveBeenCalledTimes(1); // không tự gửi lại
    });

    it('APPT_409_LOCK followed by a reload where the time is gone clears it', async () => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('lock', { kind: 'http', status: 409, code: 'APPT_409_LOCK' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        svc.getAvailableSchedules.mockResolvedValueOnce(schedule(5, ['08:00:00']));
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));
        await waitFor(() => expect(screen.getByLabelText('Giờ khám')).toHaveValue(''));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it.each([
        ['network error', () => new ApiError('Failed to fetch', { kind: 'network' })],
        ['unreadable 2xx', () => new ApiError('bad', { kind: 'decode', status: 200 })],
        ['unknown 5xx', () => new ApiError('boom', { kind: 'http', status: 503 })],
    ])('%s becomes an unknown outcome without an immediate retry', async (_name, makeError) => {
        svc.createAppointment.mockRejectedValueOnce(makeError());
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        const banner = await screen.findByText(/Chưa xác định yêu cầu đã được lưu hay chưa/, { selector: 'strong' });
        expect(banner).toBeInTheDocument();
        expect(screen.getByRole('alert')).toHaveTextContent('lịch đặt cho người thân chưa tra cứu được');
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).toBeDisabled();
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(navigateMock).not.toHaveBeenCalled();

        await user.click(screen.getByRole('button', { name: 'Tôi đã kiểm tra, đặt lịch lại' }));
        expect(screen.getByLabelText('Giờ khám')).toHaveValue('');
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('a 2xx without a valid id is an unknown outcome', async () => {
        svc.createAppointment.mockResolvedValueOnce({ data: { status: 'DA_XAC_NHAN' } });
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));
        await screen.findByText(/Chưa xác định yêu cầu đã được lưu hay chưa/, { selector: 'strong' });
        expect(navigateMock).not.toHaveBeenCalled();
        expect(svc.sendEmailSuccess).not.toHaveBeenCalled();
    });

    it('success records the id even if the email fails and opens the popup on the booking page without navigating', async () => {
        svc.sendEmailSuccess.mockRejectedValueOnce(new Error('smtp down'));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        const popup = await screen.findByRole('dialog', { name: 'Đặt lịch thành công!' });
        expect(navigateMock).not.toHaveBeenCalled();
        expect(popup).toHaveTextContent('#41');
        expect(popup).toHaveTextContent(/100\.000/);
        expect(svc.sendEmailSuccess).toHaveBeenCalledTimes(1);
        expect(svc.sendEmailSuccess).toHaveBeenCalledWith(41);
        expect(toast.error).not.toHaveBeenCalled();
        expect(screen.getByText(/Đã đặt lịch thành công \(mã #41\)/)).toBeInTheDocument(); // thông báo trên trang phía sau
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).toBeDisabled();
    });

    it('shows the details of the created appointment from the response, with the existing buttons and destinations', async () => {
        svc.createAppointment.mockResolvedValueOnce({ data: {
            id: 41, status: 'DA_XAC_NHAN', totalAmount: 300000, date: '2026-10-21', time: '13:00:00',
            patientResponse: { fullName: 'Nguyen A' }, doctorResponse: { id: 4, fullName: 'Trần Văn Sơn', position: 'Bác sĩ Chuyên khoa II' },
        } });
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        const popup = await screen.findByRole('dialog', { name: 'Đặt lịch thành công!' });
        for (const text of ['#41', 'Nguyen A', '21/10/2026', '13:00', 'Trần Văn Sơn - Bác sĩ Chuyên khoa II', 'Phí khám', 'Đã xác nhận']) {
            expect(popup).toHaveTextContent(text);
        }
        expect(popup).toHaveTextContent(/300\.000/);
        await user.click(within(popup).getByRole('button', { name: 'Xem hồ sơ bệnh án' }));
        expect(navigateMock).toHaveBeenLastCalledWith('/profile');
        await user.click(within(popup).getByRole('button', { name: 'Về trang chủ' }));
        expect(navigateMock).toHaveBeenLastCalledWith('/');
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('does not open the popup when the booking fails', async () => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('conflict', { kind: 'http', status: 409, code: 'APPT_409_DOCTOR' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));
        await waitFor(() => expect(toast.error).toHaveBeenCalled());
        expect(screen.queryByRole('dialog', { name: 'Đặt lịch thành công!' })).toBeNull();
        expect(screen.queryByTestId('appointment-success-overlay')).toBeNull();
    });

    it('closing the popup keeps the booking page, never posts again and keeps the old success route reachable', async () => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));
        const popup = await screen.findByRole('dialog', { name: 'Đặt lịch thành công!' });
        await user.click(within(popup).getByRole('button', { name: 'Đóng' }));
        expect(screen.queryByRole('dialog', { name: 'Đặt lịch thành công!' })).toBeNull();
        expect(screen.getByLabelText(/Chọn loại khám/)).toHaveValue('CHUYEN_KHOA');   // thông tin đã chọn vẫn ở phía sau
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).toBeDisabled();
        fireEvent.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(navigateMock).not.toHaveBeenCalled();
        await user.click(screen.getByRole('button', { name: 'Xem chi tiết lịch hẹn' }));
        expect(navigateMock).toHaveBeenCalledWith('/dat-lich/thanh-cong/41');
    });

    it('Escape closes the popup and returns focus to the booking page', async () => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));
        await screen.findByRole('dialog', { name: 'Đặt lịch thành công!' });
        await user.keyboard('{Escape}');
        expect(screen.queryByRole('dialog', { name: 'Đặt lịch thành công!' })).toBeNull();
        expect(document.activeElement).toBe(document.querySelector('.appointment-header'));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(navigateMock).not.toHaveBeenCalled();
    });
});

describe('AppointmentForm — ngày theo giờ Việt Nam', () => {
    it('lists dates from the clinic calendar on both sides of 17:00 UTC', async () => {
        vi.setSystemTime(new Date('2026-10-20T16:59:00Z')); // 23:59 ngày 20/10 tại Việt Nam
        const user = userEvent.setup();
        const first = renderForm();
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.click(screen.getByLabelText('Ngày khám'));
        expect(screen.getAllByRole('button', { name: /\d{2}\/10\/2026/ })[0]).toHaveTextContent('Ngày mai - 21/10/2026');
        expect(screen.getByRole('button', { name: /28\/10\/2026/ })).toBeInTheDocument();
        expect(screen.queryByRole('button', { name: /29\/10\/2026/ })).toBeNull();
        first.unmount();

        vi.setSystemTime(new Date('2026-10-20T17:00:00Z')); // 00:00 ngày 21/10 tại Việt Nam
        renderForm();
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.click(screen.getByLabelText('Ngày khám'));
        expect(screen.getAllByRole('button', { name: /\d{2}\/1[01]\/2026/ })[0]).toHaveTextContent('Ngày mai - 22/10/2026');
        expect(screen.getByRole('button', { name: /29\/10\/2026/ })).toBeInTheDocument();
    });
});

// Nhánh dịch vụ (S2) có bộ test riêng: AppointmentForm.service.test.jsx. Ở đây chỉ kiểm nhánh bác sĩ không gọi API dịch vụ.
describe('AppointmentForm — hai nhánh không lẫn nguồn giờ', () => {
    it('the doctor branch never calls the service availability or legacy invalid-services endpoints', async () => {
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        await screen.findByTestId('doctor-fee-estimate');
        await pickTime(user, '07:00 - 07:30');

        expect(svc.getAvailableSchedules).toHaveBeenCalled();
        expect(svc.getServiceAvailability).not.toHaveBeenCalled();
        expect(svc.getInvalidTimesForService).not.toHaveBeenCalled();
    });
});

// CATALOG-STAFF-BOOKING: bác sĩ không có lịch làm trong ngày (API không trả dòng nào của bác sĩ) khác với bác sĩ có lịch nhưng hết suất
describe('AppointmentForm — bác sĩ chưa có suất', () => {
    it('says the doctor has no schedule that day when the API returns no row for the doctor', async () => {
        svc.getAvailableSchedules.mockResolvedValue(daySchedule('2026-10-21', [row(6, 'SANG', ['08:00:00'])]));
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        expect(await screen.findByTestId('doctor-slot-status'))
            .toHaveTextContent('Bác sĩ không có lịch khám trong ngày này. Vui lòng chọn ngày khác hoặc bác sĩ khác.');
    });

    it('says the doctor is fully booked when the doctor works that day but has no free slot', async () => {
        svc.getAvailableSchedules.mockResolvedValue(daySchedule('2026-10-21', [row(5, 'SANG', [])]));
        const user = userEvent.setup();
        renderForm();
        await chooseDoctor(user);
        expect(await screen.findByTestId('doctor-slot-status')).toHaveTextContent('Bác sĩ không còn giờ trống trong ngày này.');
    });
});
