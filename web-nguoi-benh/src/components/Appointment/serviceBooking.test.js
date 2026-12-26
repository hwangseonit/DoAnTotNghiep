import { describe, expect, it } from 'vitest';
import { ApiError } from '../../services/api';
import { BOOKING_ERROR_ACTIONS, classifyBookingError } from './doctorBooking';
import {
    SERVICE_BOOKING_ERROR_ACTIONS,
    UNKNOWN_OUTCOME_MESSAGE,
    arrivalDisplay,
    buildServiceBookingPayload,
    classifyServiceBookingError,
    extractServiceAvailability,
} from './serviceBooking';

const SELECT = { serviceId: 1, date: '2026-10-21' };
const payload = (overrides = {}, groups = [
    { shift: 'SANG', availableTimes: ['07:00:00', '07:30:00', '11:00:00'] },
    { shift: 'CHIEU', availableTimes: ['13:00:00', '16:00:00'] },
]) => ({
    data: { serviceId: 1, date: '2026-10-21', price: 150000, slotMinutes: 30, capacity: 5, groups, ...overrides },
    message: 'success',
});

describe('extractServiceAvailability — hợp đồng service-availability', () => {
    it('builds arrival-time groups only from availableTimes of the selected service and date', () => {
        const result = extractServiceAvailability(payload(), SELECT);

        expect(result.ok).toBe(true);
        expect(result.price).toBe(150000);
        expect(result.capacity).toBe(5);
        expect(result.slotMinutes).toBe(30);
        expect(result.groups.map((g) => g.key)).toEqual(['SANG', 'CHIEU']);
        expect(result.groups[0]).toMatchObject({ label: 'Buổi sáng', rangeLabel: 'Giờ đến 07:00 – 11:00' });
        expect(result.groups[0].slots).toEqual([
            { value: '07:00:00', label: '07:00' }, { value: '07:30:00', label: '07:30' }, { value: '11:00:00', label: '11:00' },
        ]);
        expect([...result.bookable]).toEqual(['07:00:00', '07:30:00', '11:00:00', '13:00:00', '16:00:00']);
        // không có giờ nào ngoài response (không có 11:30, 16:30, lưới cũ)
        expect(result.bookable.has('11:30:00')).toBe(false);
        expect(result.bookable.has('16:30:00')).toBe(false);
    });

    it('accepts HH:mm and HH:mm:00, dedupes across shifts and sorts, without rounding', () => {
        const result = extractServiceAvailability(payload({}, [
            { shift: 'CHIEU', availableTimes: ['13:00', '07:30'] },
            { shift: 'SANG', availableTimes: ['08:00', '07:30:00', '07:15'] },
        ]), SELECT);

        expect(result.ok).toBe(true);
        expect(result.groups[0].slots.map((s) => s.value)).toEqual(['07:15:00', '07:30:00', '08:00:00']);
        expect(result.groups[1].slots.map((s) => s.value)).toEqual(['13:00:00']); // 07:30 chỉ là một thời điểm
    });

    it('matches the service id as string or number', () => {
        expect(extractServiceAvailability(payload({ serviceId: '1' }), SELECT).ok).toBe(true);
        expect(extractServiceAvailability(payload(), { serviceId: '1', date: '2026-10-21' }).ok).toBe(true);
    });

    it('treats an empty list as valid (no free arrival time), distinct from a broken payload', () => {
        const none = extractServiceAvailability(payload({}, []), SELECT);
        const emptyShifts = extractServiceAvailability(payload({}, [{ shift: 'SANG', availableTimes: [] }]), SELECT);

        expect(none).toMatchObject({ ok: true, groups: [] });
        expect(none.bookable.size).toBe(0);
        expect(emptyShifts).toMatchObject({ ok: true, groups: [] });
    });

    it('accepts a price of 0', () => {
        const result = extractServiceAvailability(payload({ price: 0 }), SELECT);
        expect(result.ok).toBe(true);
        expect(result.price).toBe(0);
    });

    it.each([
        ['null payload', null],
        ['data is an array', { data: [] }],
        ['missing data', { message: 'x' }],
        ['other service', payload({ serviceId: 2 })],
        ['missing service id', payload({ serviceId: undefined })],
        ['other date', payload({ date: '2026-10-22' })],
        ['missing price', payload({ price: undefined })],
        ['null price', payload({ price: null })],
        ['negative price', payload({ price: -1 })],
        ['price as string', payload({ price: '150000' })],
        ['NaN price', payload({ price: Number.NaN })],
        ['slotMinutes 0', payload({ slotMinutes: 0 })],
        ['missing capacity', payload({ capacity: undefined })],
        ['groups null', payload({ groups: null })],
        ['group without shift', payload({}, [{ availableTimes: ['07:00:00'] }])],
        ['group not an object', payload({}, ['SANG'])],
        ['availableTimes null', payload({}, [{ shift: 'SANG', availableTimes: null }])],
        ['availableTimes string', payload({}, [{ shift: 'SANG', availableTimes: '07:00:00' }])],
        ['time with seconds', payload({}, [{ shift: 'SANG', availableTimes: ['07:00:30'] }])],
        ['hour out of range', payload({}, [{ shift: 'SANG', availableTimes: ['25:00'] }])],
        ['time as number', payload({}, [{ shift: 'SANG', availableTimes: [7] }])],
    ])('rejects a broken payload: %s', (_name, broken) => {
        const result = extractServiceAvailability(broken, SELECT);
        expect(result.ok).toBe(false);
        expect(result.reason).toEqual(expect.any(String));
        expect(result.groups).toBeUndefined();
    });
});

describe('payload và nhãn', () => {
    it('posts only the contract fields of the service branch', () => {
        const body = buildServiceBookingPayload({
            patientId: 3, healthPlanId: 1, date: '2026-10-21', time: '07:00:00', symptoms: undefined,
            doctorId: 5, id: 9, price: 1, status: 'HUY', serviceName: 'x',
        });
        expect(body).toEqual({ patientId: 3, healthPlanId: 1, date: '2026-10-21', time: '07:00:00', symptoms: '' });
        expect(Object.keys(body)).not.toContain('doctorId');
    });

    it('labels times as arrival times, not as a 30-minute service duration', () => {
        expect(arrivalDisplay('07:00:00')).toBe('07:00');
        expect(arrivalDisplay('')).toBe('');
    });
});

describe('classifyServiceBookingError', () => {
    const http = (status, code) => new ApiError('x', { kind: 'http', status, code });

    it.each([
        ['APPT_409_SERVICE_FULL', 409, 'reloadClearTime'],
        ['APPT_409_PATIENT', 409, 'clearTime'],
        ['APPT_409_LOCK', 409, 'lockRetry'],
        ['APPT_400_SERVICE_SLOT', 400, 'reloadClearTime'],
        ['APPT_400_DATE', 400, 'reloadClearTime'],
        ['APPT_400_PAST', 400, 'reloadClearTime'],
        ['APPT_400_SERVICE', 400, 'reloadServices'],
        ['EXAM_FEE_400', 400, 'reloadServices'],
        ['HP_500_PKG', 500, 'reloadServices'],
        ['APPT_500_SERVICE_PRICE', 500, 'none'],
        ['APPT_403', 403, 'reloadPatients'],
        ['APPT_400_PATIENT', 400, 'reloadPatients'],
    ])('%s is a rejection with action %s', (code, status, action) => {
        expect(classifyServiceBookingError(http(status, code))).toMatchObject({ type: 'rejected', code, action });
    });

    it('explains that the availability list does not check the patient’s own appointments', () => {
        expect(SERVICE_BOOKING_ERROR_ACTIONS.APPT_409_PATIENT.message).toContain('không kiểm tra lịch riêng của bệnh nhân');
        expect(SERVICE_BOOKING_ERROR_ACTIONS.APPT_409_SERVICE_FULL.message).toContain('vừa đủ chỗ');
    });

    it.each([
        ['network', new ApiError('Failed to fetch', { kind: 'network' })],
        ['decode', new ApiError('bad', { kind: 'decode', status: 200 })],
        ['5xx without code', http(503, undefined)],
        ['plain error', new Error('x')],
    ])('%s is an unknown outcome', (_name, error) => {
        expect(classifyServiceBookingError(error)).toEqual({ type: 'unknown', message: UNKNOWN_OUTCOME_MESSAGE });
    });

    it('the doctor branch classification is unchanged', () => {
        expect(classifyBookingError(http(409, 'APPT_409_DOCTOR'))).toMatchObject({ action: 'reloadClearTime' });
        expect(classifyBookingError(http(500, 'HP_500_PKG'))).toMatchObject({ type: 'unknown' });
        expect(Object.keys(BOOKING_ERROR_ACTIONS)).not.toContain('APPT_409_SERVICE_FULL');
    });
});
