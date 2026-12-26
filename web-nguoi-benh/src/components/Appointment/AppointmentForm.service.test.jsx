import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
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
        getSpecialtyServices: vi.fn(),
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
// 14/11/2026: khám theo dịch vụ và xét nghiệm lẻ đặt trực tuyến qua danh mục /specialty-services (mục đang nhận đặt lịch)

const svc = appointmentService;

const PATIENTS = [
    { id: 3, fullName: 'Nguyen A', code: 'BN1', verified: true },
    { id: 4, fullName: 'Tran B', code: 'BN2', verified: true },
    { id: 8, fullName: 'Le C', code: 'BN3', verified: false },
];
const SERVICES = [
    { id: 1, name: 'PKLT goi', type: 'DICH_VU', salesOpen: true },
    { id: 2, name: 'Goi mien phi', type: 'DICH_VU', salesOpen: true },
    { id: 21, name: 'Xet nghiem mau', type: 'XET_NGHIEM', salesOpen: true },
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

const avail = (serviceId, date, groups = { SANG: ['07:00:00', '07:30:00', '08:00:00'], CHIEU: ['13:00:00'] }, price = 150000) => ({
    data: {
        serviceId, date, price, slotMinutes: 30, capacity: 5,
        groups: Object.entries(groups).map(([shift, availableTimes]) => ({ shift, availableTimes })),
    },
    message: 'success',
});

const renderForm = () => render(<MemoryRouter><AppointmentForm /></MemoryRouter>);

async function chooseService(user, { type = 'DICH_VU_KHAM', serviceId = '1', patientId = '3', dateLabel = 'Ngày mai - 21/10/2026' } = {}) {
    await screen.findByRole('option', { name: /Nguyen A/ });
    if (patientId) {
        await user.selectOptions(screen.getByLabelText(/Chọn bệnh nhân/), patientId);
    }
    await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), type);
    await screen.findByRole('option', { name: SERVICES.find((s) => String(s.id) === serviceId).name });
    await user.selectOptions(screen.getByLabelText(/Chọn (dịch vụ khám|xét nghiệm)/), serviceId);
    if (dateLabel) {
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: dateLabel }));
    }
}

async function pickArrival(user, label) {
    await user.click(screen.getByLabelText('Giờ hẹn'));
    await user.click(await screen.findByRole('button', { name: label }));
}

async function openConfirm(user) {
    await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
    return screen.findByRole('dialog', { name: 'Xác nhận đặt lịch' });
}

async function readyToConfirm(user, time = '07:00') {
    renderForm();
    await chooseService(user);
    await screen.findByTestId('service-price-estimate');
    await pickArrival(user, time);
    return openConfirm(user);
}

beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-20T02:00:00Z')); // 09:00 ngày 20/10 tại Việt Nam
    navigateMock.mockReset();
    svc.getPatients.mockResolvedValue({ data: PATIENTS });
    svc.getDepartments.mockResolvedValue([{ id: 1, name: 'Nội' }]);
    svc.getDoctorsByDepartment.mockResolvedValue([]);
    svc.getSpecialtyServices.mockImplementation(() => Promise.resolve({ data: SERVICES }));
    svc.getServiceAvailability.mockImplementation((id, date) => Promise.resolve(avail(id, date, undefined, id === 2 ? 0 : 150000)));
    svc.createAppointment.mockResolvedValue({
        data: { id: 41, status: 'DA_XAC_NHAN', totalAmount: 150000, date: '2026-10-21', time: '07:00:00', healthPlanResponse: { id: 1, name: 'PKLT goi' } },
    });
    svc.sendEmailSuccess.mockResolvedValue({});
});

afterEach(() => {
    vi.useRealTimers();
});

describe('Nhánh dịch vụ — nguồn giờ và giá', () => {
    it('loads arrival times of the selected service and date only from service-availability', async () => {
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);

        await waitFor(() => expect(svc.getServiceAvailability).toHaveBeenLastCalledWith(1, '2026-10-21'));
        expect(await screen.findByTestId('service-price-estimate')).toHaveTextContent('Giá: 150.000đ');
        await user.click(screen.getByLabelText('Giờ hẹn'));
        expect(screen.getByRole('heading', { name: 'Chọn giờ hẹn' })).toBeInTheDocument();
        expect(screen.getByTestId('time-picker-hint')).toHaveTextContent('đúng giờ đã chọn');
        expect(screen.getByRole('tab', { name: /Buổi sáng/ })).toHaveTextContent('Giờ đến 07:00 – 08:00');
        expect(screen.getAllByRole('button', { name: /^\d{2}:\d{2}$/ }).map((b) => b.textContent)).toEqual(['07:00', '07:30', '08:00']);
        expect(screen.queryByRole('button', { name: '11:30' })).toBeNull();
        expect(screen.queryByRole('button', { name: /07:00 - 07:30/ })).toBeNull();
        await user.click(screen.getByRole('tab', { name: /Buổi chiều/ }));
        expect(screen.getByRole('button', { name: '13:00' })).toBeInTheDocument();
        expect(svc.getInvalidTimesForService).not.toHaveBeenCalled();
        expect(svc.getAvailableSchedules).not.toHaveBeenCalled();
    });

    it('shows a 0 price as 0đ', async () => {
        const user = userEvent.setup();
        renderForm();
        await chooseService(user, { serviceId: '2' });
        expect(await screen.findByTestId('service-price-estimate')).toHaveTextContent('0đ');
    });

    it('an empty list is valid: no time can be chosen and nothing is posted', async () => {
        svc.getServiceAvailability.mockImplementation((id, date) => Promise.resolve(avail(id, date, {})));
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);

        expect(await screen.findByTestId('service-slot-status')).toHaveTextContent('không còn giờ tiếp nhận trống');
        expect(screen.getByTestId('service-slot-status')).not.toHaveClass('text-danger');
        await user.click(screen.getByLabelText('Giờ hẹn'));
        expect(document.querySelector('.time-picker-empty')).toHaveTextContent('không còn giờ tiếp nhận trống');
        expect(screen.queryAllByRole('button', { name: /^\d{2}:\d{2}$/ })).toHaveLength(0);
        await user.click(screen.getByRole('button', { name: 'Đóng' }));
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });

    it.each([
        ['other service', (id, date) => avail(2, date)],
        ['other date', (id) => avail(id, '2026-10-22')],
        ['groups null', (id, date) => ({ data: { ...avail(id, date).data, groups: null } })],
        ['time with seconds', (id, date) => avail(id, date, { SANG: ['07:00:30'] })],
        ['missing price', (id, date) => ({ data: { ...avail(id, date).data, price: undefined } })],
    ])('a broken payload (%s) blocks booking and never falls back to a fixed grid', async (_name, make) => {
        svc.getServiceAvailability.mockImplementation((id, date) => Promise.resolve(make(id, date)));
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);

        const status = await screen.findByTestId('service-slot-status');
        expect(status).toHaveClass('text-danger');
        expect(within(status).getByRole('button', { name: 'Tải lại' })).toBeInTheDocument();
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('không hợp lệ'));
        expect(screen.queryByTestId('service-price-estimate')).toBeNull();
        await user.click(screen.getByLabelText('Giờ hẹn'));
        expect(screen.queryAllByRole('button', { name: /^\d{2}:\d{2}/ })).toHaveLength(0);
        await user.click(screen.getByRole('button', { name: 'Đóng' }));
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(screen.queryByRole('dialog')).toBeNull();
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });

    it('a load error clears the previous time, offers reload and recovers only from fresh data', async () => {
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);
        await screen.findByTestId('service-price-estimate');
        await pickArrival(user, '07:30');
        expect(screen.getByLabelText('Giờ hẹn')).toHaveValue('07:30');

        svc.getServiceAvailability.mockRejectedValueOnce(new ApiError('boom', { kind: 'network' }));
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: /22\/10\/2026/ }));

        const status = await screen.findByTestId('service-slot-status');
        expect(status).toHaveTextContent('Không tải được giờ tiếp nhận của dịch vụ.');
        expect(screen.getByLabelText('Giờ hẹn')).toHaveValue('');
        await user.click(screen.getByLabelText('Giờ hẹn'));
        expect(screen.queryAllByRole('button', { name: /^\d{2}:\d{2}$/ })).toHaveLength(0);
        await user.click(screen.getByRole('button', { name: 'Đóng' }));

        await user.click(within(screen.getByTestId('service-slot-status')).getByRole('button', { name: 'Tải lại' }));
        expect(await screen.findByTestId('service-price-estimate')).toBeInTheDocument();
        expect(svc.getServiceAvailability).toHaveBeenLastCalledWith(1, '2026-10-22');
    });

    it('a service that the backend no longer accepts is explained on GET', async () => {
        svc.getServiceAvailability.mockRejectedValue(new ApiError('x', { kind: 'http', status: 400, code: 'APPT_400_SERVICE' }));
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);
        expect(await screen.findByTestId('service-slot-status')).toHaveTextContent('hiện không nhận đặt lịch');
    });

    it('while loading no time can be chosen', async () => {
        const pending = deferred();
        svc.getServiceAvailability.mockReturnValueOnce(pending.promise);
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);

        expect(screen.getByTestId('service-slot-status')).toHaveTextContent('Đang tải giờ tiếp nhận');
        await user.click(screen.getByLabelText('Giờ hẹn'));
        expect(document.querySelector('.time-picker-empty')).toHaveTextContent('Đang tải giờ tiếp nhận');
        expect(screen.queryAllByRole('button', { name: /^\d{2}:\d{2}$/ })).toHaveLength(0);
    });
});

describe('Nhánh dịch vụ — response đến sai thứ tự', () => {
    it('A → B → A: only the latest service request wins; stale success and failure leave no trace', async () => {
        const reqs = [deferred(), deferred(), deferred()];
        svc.getServiceAvailability
            .mockReturnValueOnce(reqs[0].promise)
            .mockReturnValueOnce(reqs[1].promise)
            .mockReturnValueOnce(reqs[2].promise);
        const user = userEvent.setup();
        renderForm();
        await chooseService(user, { serviceId: '1' });
        await user.selectOptions(screen.getByLabelText(/Chọn dịch vụ khám/), '2');
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: 'Ngày mai - 21/10/2026' }));
        await user.selectOptions(screen.getByLabelText(/Chọn dịch vụ khám/), '1');
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: 'Ngày mai - 21/10/2026' }));
        expect(svc.getServiceAvailability).toHaveBeenCalledTimes(3);

        await act(async () => reqs[2].resolve(avail(1, '2026-10-21', { SANG: ['09:00:00'] })));
        await act(async () => reqs[0].resolve(avail(1, '2026-10-21', { SANG: ['07:00:00'] })));
        await act(async () => reqs[1].reject(new ApiError('late', { kind: 'network' })));

        await user.click(screen.getByLabelText('Giờ hẹn'));
        expect(screen.getByRole('button', { name: '09:00' })).toBeInTheDocument();
        expect(screen.queryByRole('button', { name: '07:00' })).toBeNull();
        expect(toast.error).not.toHaveBeenCalled();
        expect(screen.queryByText('Không tải được giờ tiếp nhận của dịch vụ.')).toBeNull();
    });

    it('changing the type or unmounting ignores the pending availability (success and failure)', async () => {
        const first = deferred();
        svc.getServiceAvailability.mockReturnValueOnce(first.promise);
        const user = userEvent.setup();
        const view = renderForm();
        await chooseService(user);
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'XET_NGHIEM');
        await act(async () => first.resolve(avail(1, '2026-10-21', { SANG: ['07:00:30'] }))); // payload sai đến muộn
        expect(toast.error).not.toHaveBeenCalled();
        expect(screen.queryByTestId('service-slot-status')).toBeNull();

        const second = deferred();
        svc.getServiceAvailability.mockReturnValueOnce(second.promise);
        await screen.findByRole('option', { name: 'Xet nghiem mau' });
        await user.selectOptions(screen.getByLabelText(/Chọn xét nghiệm/), '21');
        expect(screen.getByTestId('service-slot-status')).toHaveTextContent('Đang tải');
        view.unmount();
        await act(async () => second.reject(new ApiError('after unmount', { kind: 'network' })));
        expect(toast.error).not.toHaveBeenCalled();
    });

    it('ignores the service list of a previously selected type', async () => {
        const lab = deferred();
        svc.getSpecialtyServices.mockReturnValueOnce(lab.promise); // lần gọi của loại Xét nghiệm (đến muộn)
        const user = userEvent.setup();
        renderForm();
        await screen.findByRole('option', { name: /Nguyen A/ });
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'XET_NGHIEM');
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'DICH_VU_KHAM');
        await screen.findByRole('option', { name: 'PKLT goi' });
        await act(async () => lab.resolve({ data: SERVICES })); // danh sách cũ đến muộn phải bị bỏ qua

        const select = screen.getByLabelText(/Chọn dịch vụ khám/);
        expect(within(select).queryByRole('option', { name: 'Xet nghiem mau' })).toBeNull();
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).not.toBeDisabled();
    });
});

describe('Nhánh dịch vụ — đổi lựa chọn', () => {
    it.each([
        ['service', async (user) => user.selectOptions(screen.getByLabelText(/Chọn dịch vụ khám/), '2')],
        ['date', async (user) => {
            await user.click(screen.getByLabelText('Ngày khám'));
            await user.click(screen.getByRole('button', { name: /23\/10\/2026/ }));
        }],
        ['type', async (user) => user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'XET_NGHIEM')],
        ['patient', async (user) => user.selectOptions(screen.getByLabelText(/Chọn bệnh nhân/), '4')],
    ])('changing the %s clears the chosen time', async (_name, change) => {
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);
        await screen.findByTestId('service-price-estimate');
        await pickArrival(user, '07:30');
        await change(user);
        expect(screen.getByLabelText(/Giờ (hẹn|khám)/)).toHaveValue('');
    });

    it.each([
        ['service', () => fireEvent.change(screen.getByLabelText(/Chọn dịch vụ khám/), { target: { value: '2' } })],
        ['patient', () => fireEvent.change(screen.getByLabelText(/Chọn bệnh nhân/), { target: { value: '4' } })],
    ])('changing the %s while confirming closes the dialog and posts nothing', async (_name, change) => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        change();
        expect(dialog).not.toBeInTheDocument();
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });

    it('blocks unverified patients in the service branch', async () => {
        const user = userEvent.setup();
        renderForm();
        await screen.findByRole('option', { name: /Le C/ });
        await user.selectOptions(screen.getByLabelText(/Chọn loại khám/), 'DICH_VU_KHAM');
        expect(screen.getByRole('option', { name: 'Le C - BN3 (chưa xác thực)' })).toBeDisabled();
        // chọn bằng sự kiện trực tiếp (vượt qua option bị khóa): cảnh báo và chặn ở bước đặt lịch
        fireEvent.change(screen.getByLabelText(/Chọn bệnh nhân/), { target: { value: '8' } });
        expect(screen.getByRole('alert')).toHaveTextContent('chưa được xác thực');
        await screen.findByRole('option', { name: 'PKLT goi' });
        await user.selectOptions(screen.getByLabelText(/Chọn dịch vụ khám/), '1');
        await user.click(screen.getByLabelText('Ngày khám'));
        await user.click(screen.getByRole('button', { name: 'Ngày mai - 21/10/2026' }));
        await screen.findByTestId('service-price-estimate');
        await pickArrival(user, '07:00');
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(screen.queryByRole('dialog')).toBeNull();
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('chưa được xác thực'));
        expect(svc.createAppointment).not.toHaveBeenCalled();
    });
});

describe('Nhánh dịch vụ — xác nhận và gửi', () => {
    it('confirms a snapshot of patient, service, date, arrival time and estimated price; posts only contract fields', async () => {
        const user = userEvent.setup();
        renderForm();
        await chooseService(user);
        await screen.findByTestId('service-price-estimate');
        await pickArrival(user, '07:00');
        await user.type(screen.getByLabelText(/Nhập vấn đề sức khỏe/), 'met');
        const dialog = await openConfirm(user);

        expect(dialog).toHaveTextContent('Nguyen A');
        expect(dialog).toHaveTextContent('Khám theo dịch vụ');
        expect(dialog).toHaveTextContent('PKLT goi');
        expect(dialog).toHaveTextContent('Thứ 4, 21/10/2026');
        expect(dialog).toHaveTextContent('07:00');
        expect(dialog).toHaveTextContent('150.000đ');
        expect(within(dialog).getByTestId('service-confirm-note')).toHaveTextContent('Thanh toán tại quầy');
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(svc.createAppointment).toHaveBeenCalledTimes(1));
        expect(svc.createAppointment.mock.calls[0][0]).toEqual({
            patientId: 3, healthPlanId: 1, date: '2026-10-21', time: '07:00:00', symptoms: 'met',
        });
    });

    it('two confirmations in the same tick produce a single POST and lock the form', async () => {
        const post = deferred();
        svc.createAppointment.mockReturnValueOnce(post.promise);
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        const confirm = within(dialog).getByRole('button', { name: 'Xác nhận' });
        await act(async () => {
            confirm.click();
            confirm.click();
        });
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(screen.getByRole('button', { name: /Đang xử lý/ })).toBeDisabled();
        expect(screen.getByLabelText(/Chọn dịch vụ khám/)).toBeDisabled();
        expect(screen.getByLabelText('Ngày khám')).toBeDisabled();
        await act(async () => post.resolve({ data: { id: 41, status: 'DA_XAC_NHAN', totalAmount: 150000 } }));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('re-checks the date at confirmation after midnight in Vietnam', async () => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        vi.setSystemTime(new Date('2026-10-21T17:00:01Z')); // đã sang 22/10 tại Việt Nam
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        expect(svc.createAppointment).not.toHaveBeenCalled();
        expect(toast.warning).toHaveBeenCalledWith(expect.stringContaining('không còn trong khoảng'));
        expect(screen.getByLabelText('Ngày khám')).toHaveValue('');
    });

    it('APPT_409_SERVICE_FULL clears the time, reloads availability and never re-posts', async () => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('full', { kind: 'http', status: 409, code: 'APPT_409_SERVICE_FULL' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        const before = svc.getServiceAvailability.mock.calls.length;
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(svc.getServiceAvailability.mock.calls.length).toBe(before + 1));
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('vừa đủ chỗ'));
        expect(screen.getByLabelText('Giờ hẹn')).toHaveValue('');
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(screen.queryByText(/Chưa xác định/)).toBeNull();
    });

    it('APPT_409_PATIENT clears the time and explains the patient overlap without reloading availability', async () => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('busy', { kind: 'http', status: 409, code: 'APPT_409_PATIENT' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        const before = svc.getServiceAvailability.mock.calls.length;
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(screen.getByLabelText('Giờ hẹn')).toHaveValue(''));
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('không kiểm tra lịch riêng của bệnh nhân'));
        expect(svc.getServiceAvailability.mock.calls.length).toBe(before);
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('APPT_409_LOCK keeps the choice but allows a manual retry only after a fresh valid reload', async () => {
        const reload = deferred();
        svc.createAppointment.mockRejectedValueOnce(new ApiError('lock', { kind: 'http', status: 409, code: 'APPT_409_LOCK' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        svc.getServiceAvailability.mockReturnValueOnce(reload.promise);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('đang xử lý')));
        expect(screen.getByLabelText('Giờ hẹn')).toHaveValue('07:00');
        await user.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(screen.queryByRole('dialog')).toBeNull();
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Đang tải giờ tiếp nhận'));

        await act(async () => reload.resolve(avail(1, '2026-10-21', { SANG: ['07:00:00', '08:00:00'] })));
        const again = await openConfirm(user);
        expect(again).toHaveTextContent('07:00');
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('APPT_409_LOCK followed by a reload where the time is gone clears it', async () => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('lock', { kind: 'http', status: 409, code: 'APPT_409_LOCK' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        svc.getServiceAvailability.mockResolvedValueOnce(avail(1, '2026-10-21', { SANG: ['08:00:00'] }));
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));
        await waitFor(() => expect(screen.getByLabelText('Giờ hẹn')).toHaveValue(''));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('APPT_400_SERVICE drops the service and reloads the list of the current type', async () => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('svc', { kind: 'http', status: 400, code: 'APPT_400_SERVICE' }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        const listCalls = svc.getSpecialtyServices.mock.calls.length;
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(svc.getSpecialtyServices.mock.calls.length).toBe(listCalls + 1));
        expect(svc.getServices).not.toHaveBeenCalled();
        expect(screen.getByLabelText(/Chọn dịch vụ khám/)).toHaveValue('');
        expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('không còn được phép đặt lịch'));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it.each([
        ['APPT_500_SERVICE_PRICE', 500, 'Giá dịch vụ chưa được cấu hình'],
        ['APPT_403', 403, 'không có quyền'],
        ['APPT_400_SERVICE_SLOT', 400, 'không thuộc khung nhận lịch'],
    ])('%s is a clear rejection, not an unknown outcome, and is never re-posted', async (code, status, text) => {
        svc.createAppointment.mockRejectedValueOnce(new ApiError('x', { kind: 'http', status, code }));
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        await waitFor(() => expect(toast.error).toHaveBeenCalledWith(expect.stringContaining(text)));
        expect(screen.queryByText(/Chưa xác định yêu cầu/)).toBeNull();
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).not.toBeDisabled();
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it.each([
        ['network error', () => Promise.reject(new ApiError('Failed to fetch', { kind: 'network' }))],
        ['unreadable 2xx', () => Promise.reject(new ApiError('bad', { kind: 'decode', status: 200 }))],
        ['5xx without code', () => Promise.reject(new ApiError('boom', { kind: 'http', status: 503 }))],
        ['2xx without id', () => Promise.resolve({ data: { status: 'DA_XAC_NHAN' } })],
    ])('%s becomes an unknown outcome without retry or navigation', async (_name, make) => {
        svc.createAppointment.mockImplementationOnce(make);
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        expect(await screen.findByText(/Chưa xác định yêu cầu đã được lưu hay chưa/, { selector: 'strong' })).toBeInTheDocument();
        expect(screen.getByRole('alert')).toHaveTextContent('bác sĩ/dịch vụ');
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).toBeDisabled();
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(navigateMock).not.toHaveBeenCalled();
        expect(svc.sendEmailSuccess).not.toHaveBeenCalled();

        const before = svc.getServiceAvailability.mock.calls.length;
        await user.click(screen.getByRole('button', { name: 'Tôi đã kiểm tra, đặt lịch lại' }));
        expect(screen.getByLabelText('Giờ hẹn')).toHaveValue('');
        await waitFor(() => expect(svc.getServiceAvailability.mock.calls.length).toBe(before + 1));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
    });

    it('success records the id before email, emails once without waiting and shows the popup instead of navigating', async () => {
        const email = deferred();
        svc.sendEmailSuccess.mockReturnValueOnce(email.promise);
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        const popup = await screen.findByRole('dialog', { name: 'Đặt lịch thành công!' }); // không chờ email
        expect(popup).toHaveTextContent('#41');
        expect(popup).toHaveTextContent(/150\.000/);
        expect(navigateMock).not.toHaveBeenCalled();
        expect(svc.sendEmailSuccess).toHaveBeenCalledTimes(1);
        expect(svc.sendEmailSuccess).toHaveBeenCalledWith(41);
        await act(async () => email.reject(new Error('smtp down')));
        expect(toast.error).not.toHaveBeenCalled();
        expect(screen.getByText(/Đã đặt lịch thành công \(mã #41\)/)).toBeInTheDocument();
        expect(screen.getByRole('button', { name: 'Đặt Lịch' })).toBeDisabled();
    });

    it('closing the popup keeps the created result and blocks a second POST', async () => {
        const user = userEvent.setup();
        const dialog = await readyToConfirm(user);
        await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }));

        const popup = await screen.findByRole('dialog', { name: 'Đặt lịch thành công!' });
        await user.click(within(popup).getByRole('button', { name: 'Đóng' }));
        expect(screen.queryByRole('dialog', { name: 'Đặt lịch thành công!' })).toBeNull();
        expect(await screen.findByText(/Đã đặt lịch thành công \(mã #41\)/)).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', { name: 'Đặt Lịch' }));
        expect(svc.createAppointment).toHaveBeenCalledTimes(1);
        expect(navigateMock).not.toHaveBeenCalled();
        expect(toast.error).not.toHaveBeenCalled();
    });
});
