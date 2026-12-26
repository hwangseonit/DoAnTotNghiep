import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import TimePickerModal from './TimePickerModal';
import DatePickerModal from './DatePickerModal';

const group = (key, label, times) => ({
    key, label, rangeLabel: `${times[0].slice(0, 5)} - x`, slots: times.map((t) => ({ value: t, label: `${t.slice(0, 5)} slot` })),
});

describe('TimePickerModal', () => {
    it('group mode shows only shifts with slots and selects the shift that contains the chosen time', () => {
        render(<TimePickerModal isOpen onClose={() => {}} onSelectTime={() => {}} selectedTime="18:00:00"
            groups={[group('SANG', 'Buổi sáng', ['07:00:00']), group('TOI', 'Buổi tối', ['18:00:00'])]} />);
        expect(screen.getAllByRole('tab')).toHaveLength(2);
        expect(screen.getByRole('tab', { name: /Buổi tối/ })).toHaveAttribute('aria-selected', 'true');
        expect(screen.getByRole('button', { name: '18:00 slot' })).toBeInTheDocument();
        expect(screen.queryByRole('tab', { name: /Buổi chiều/ })).toBeNull();
    });

    it('uses the default title without a hint (doctor branch) and a custom title/hint when given (service branch)', () => {
        const first = render(<TimePickerModal isOpen onClose={() => {}} onSelectTime={() => {}} selectedTime="" groups={[]} />);
        expect(screen.getByRole('heading', { name: 'Chọn giờ khám' })).toBeInTheDocument();
        expect(screen.queryByTestId('time-picker-hint')).toBeNull();
        first.unmount();

        render(<TimePickerModal isOpen onClose={() => {}} onSelectTime={() => {}} selectedTime="" groups={[]}
            title="Chọn giờ đến tiếp nhận" hint="Giờ đến quầy tiếp nhận" />);
        expect(screen.getByRole('heading', { name: 'Chọn giờ đến tiếp nhận' })).toBeInTheDocument();
        expect(screen.getByTestId('time-picker-hint')).toHaveTextContent('Giờ đến quầy tiếp nhận');
    });

    it('group mode shows the empty text when there is no slot', () => {
        render(<TimePickerModal isOpen onClose={() => {}} onSelectTime={() => {}} selectedTime="" groups={[]} emptyText="Bác sĩ không còn giờ trống" />);
        expect(screen.getByRole('status')).toHaveTextContent('Bác sĩ không còn giờ trống');
        expect(screen.queryByRole('tab')).toBeNull();
    });

    it('legacy mode (service branch) keeps the fixed grid filtered by isTimeSlotAvailable', async () => {
        const onSelect = vi.fn();
        const morning = [{ value: '07:00:00', label: '07:00 - 07:30' }, { value: '07:30:00', label: '07:30 - 08:00' }];
        const afternoon = [{ value: '13:00:00', label: '13:00 - 13:30' }];
        render(<TimePickerModal isOpen onClose={() => {}} onSelectTime={onSelect} selectedTime=""
            morningSlots={morning} afternoonSlots={afternoon} eveningSlots={[]}
            isTimeSlotAvailable={(value) => value !== '07:00:00'} />);
        expect(screen.getByText('7:00 - 12:00')).toBeInTheDocument();
        expect(screen.queryByRole('button', { name: '07:00 - 07:30' })).toBeNull();
        await userEvent.click(screen.getByRole('button', { name: '07:30 - 08:00' }));
        expect(onSelect).toHaveBeenCalledWith('07:30:00');
    });
});

describe('DatePickerModal', () => {
    const originalTz = globalThis.process.env.TZ;
    beforeEach(() => {
        vi.useFakeTimers({ toFake: ['Date'] });
    });
    afterEach(() => {
        vi.useRealTimers();
        globalThis.process.env.TZ = originalTz;
    });

    it.each(['America/Los_Angeles', 'Asia/Ho_Chi_Minh', 'UTC'])('renders clinic calendar dates the same under machine TZ %s', (tz) => {
        globalThis.process.env.TZ = tz;
        vi.setSystemTime(new Date('2026-10-20T16:30:00Z'));
        render(<DatePickerModal isOpen onClose={() => {}} onSelectDate={() => {}} selectedDate="2026-10-22"
            minDate="2026-10-21" maxDate="2026-10-28" today="2026-10-20" />);
        const buttons = screen.getAllByRole('button', { name: /\/10\/2026/ });
        expect(buttons).toHaveLength(8);
        expect(buttons[0]).toHaveTextContent('Ngày mai - 21/10/2026');
        expect(buttons[1]).toHaveTextContent('Thứ 5, 22/10/2026');
        expect(buttons[1]).toHaveClass('selected');
        expect(buttons[7]).toHaveTextContent('Thứ 4, 28/10/2026');
    });

    it('returns the calendar date string unchanged when selected', async () => {
        const onSelect = vi.fn();
        render(<DatePickerModal isOpen onClose={() => {}} onSelectDate={onSelect} selectedDate=""
            minDate="2026-12-31" maxDate="2027-01-02" today="2026-12-30" />);
        await userEvent.click(screen.getByRole('button', { name: /01\/01\/2027/ }));
        expect(onSelect).toHaveBeenCalledWith('2027-01-01');
    });
});
