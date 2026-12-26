import { afterEach, describe, expect, it } from 'vitest';
import {
    BOOKING_ERROR_ACTIONS,
    UNKNOWN_OUTCOME_MESSAGE,
    addDays,
    bookingWindow,
    buildDoctorBookingPayload,
    classifyBookingError,
    extractDoctorDay,
    formatFee,
    formatYmd,
    isDateInWindow,
    listDates,
    normalizeTime,
    slotLabel,
    todayInClinic,
} from './doctorBooking';
import { ApiError } from '../../services/api';

const envelope = (days) => ({ data: days, message: 'get available slots success' });
const entry = (overrides = {}) => ({
    id: 5, fullName: 'BS A', shift: 'SANG', examinationFee: 100000, available: true,
    invalidTimes: [], availableTimes: ['07:00:00', '07:30:00'], roomName: 'P1', ...overrides,
});

describe('normalizeTime', () => {
    it('accepts HH:mm and HH:mm:00 without rounding', () => {
        expect(normalizeTime('07:00')).toBe('07:00:00');
        expect(normalizeTime('07:30:00')).toBe('07:30:00');
        expect(normalizeTime('07:15')).toBe('07:15:00');
        expect(normalizeTime('23:59')).toBe('23:59:00');
        expect(normalizeTime('00:00:00')).toBe('00:00:00');
    });

    it('rejects malformed or out-of-range values', () => {
        for (const bad of ['7:00', '24:00', '07:60', '07:00:30', '07:00:00.000', '0700', '', ' 07:00', null, undefined, 700, [7, 0]]) {
            expect(normalizeTime(bad)).toBeNull();
        }
    });
});

describe('extractDoctorDay', () => {
    const ctx = { date: '2026-10-21', doctorId: 5 };

    it('selects the requested date and doctor, not data[0]', () => {
        const payload = envelope([
            { date: '2026-10-20', totalSlot: 1, doctors: [entry({ availableTimes: ['09:00:00'] })] },
            {
                date: '2026-10-21', totalSlot: 2, doctors: [
                    entry({ id: 6, availableTimes: ['08:00:00'] }),
                    entry({ availableTimes: ['07:00', '07:30'] }),
                ]
            },
        ]);
        const result = extractDoctorDay(payload, ctx);
        expect(result.ok).toBe(true);
        expect([...result.bookable]).toEqual(['07:00:00', '07:30:00']);
        expect(result.groups).toHaveLength(1);
        expect(result.groups[0].slots.map((s) => s.label)).toEqual(['07:00 - 07:30', '07:30 - 08:00']);
    });

    it('treats an empty availableTimes array as valid (no free slot)', () => {
        const result = extractDoctorDay(envelope([{ date: '2026-10-21', totalSlot: 1, doctors: [entry({ availableTimes: [] })] }]), ctx);
        expect(result.ok).toBe(true);
        expect(result.groups).toEqual([]);
        expect(result.bookable.size).toBe(0);
        expect(result.scheduled).toBe(true);   // có lịch làm nhưng hết suất
    });

    it('treats a doctor without a schedule row that day as valid and empty', () => {
        const result = extractDoctorDay(envelope([{ date: '2026-10-21', totalSlot: 1, doctors: [entry({ id: 99 })] }]), ctx);
        expect(result).toMatchObject({ ok: true, groups: [], scheduled: false });   // không có lịch làm ngày này
    });

    it.each([
        ['missing availableTimes', (e) => { delete e.availableTimes; }],
        ['null availableTimes', (e) => { e.availableTimes = null; }],
        ['string availableTimes', (e) => { e.availableTimes = '07:00:00'; }],
        ['bad time inside', (e) => { e.availableTimes = ['07:00:00', '25:00:00']; }],
        ['seconds not zero', (e) => { e.availableTimes = ['07:00:15']; }],
    ])('rejects %s instead of falling back to the old grid', (_name, mutate) => {
        const bad = entry();
        mutate(bad);
        const result = extractDoctorDay(envelope([{ date: '2026-10-21', doctors: [bad] }]), ctx);
        expect(result.ok).toBe(false);
        expect(result.reason).toMatch(/không hợp lệ/);
    });

    it('rejects payloads without the envelope or the selected day', () => {
        expect(extractDoctorDay([{ date: '2026-10-21', doctors: [] }], ctx).ok).toBe(false);
        expect(extractDoctorDay(null, ctx).ok).toBe(false);
        expect(extractDoctorDay(envelope([]), ctx).ok).toBe(false);
        expect(extractDoctorDay(envelope([{ date: '2026-10-22', doctors: [] }]), ctx).ok).toBe(false);
        expect(extractDoctorDay(envelope([{ date: '2026-10-21', doctors: null }]), ctx).ok).toBe(false);
        expect(extractDoctorDay(envelope([{ date: '2026-10-21', doctors: [] }, { date: '2026-10-21', doctors: [] }]), ctx).ok).toBe(false);
    });

    it('merges rows by shift label, de-duplicates and sorts; a time shared by two shifts is one booking moment', () => {
        const result = extractDoctorDay(envelope([{
            date: '2026-10-21', doctors: [
                entry({ shift: 'CHIEU', availableTimes: ['14:00:00', '13:00:00'] }),
                entry({ shift: 'SANG', availableTimes: ['08:00:00', '07:00:00', '08:00'] }),
                entry({ shift: 'TOI', availableTimes: ['13:00:00', '18:00:00'] }),
            ]
        }]), ctx);
        expect(result.ok).toBe(true);
        expect(result.groups.map((g) => g.key)).toEqual(['SANG', 'CHIEU', 'TOI']);
        expect(result.groups[0].slots.map((s) => s.value)).toEqual(['07:00:00', '08:00:00']);
        expect(result.groups[1].slots.map((s) => s.value)).toEqual(['13:00:00', '14:00:00']);
        expect(result.groups[2].slots.map((s) => s.value)).toEqual(['18:00:00']);
        expect(result.bookable.size).toBe(5);
    });

    it('keeps a mislabelled shift under its backend label and reflects the real range', () => {
        const result = extractDoctorDay(envelope([{
            date: '2026-10-21', doctors: [entry({ shift: 'TOI', availableTimes: ['13:00:00', '14:30:00'] })]
        }]), ctx);
        expect(result.groups).toEqual([
            expect.objectContaining({ key: 'TOI', label: 'Buổi tối', rangeLabel: '13:00 - 15:00' }),
        ]);
    });

    it('supports evening-only schedules and partial-leave gaps from availableTimes', () => {
        const evening = extractDoctorDay(envelope([{ date: '2026-10-21', doctors: [entry({ shift: 'TOI', availableTimes: ['17:00:00', '23:30:00'] })] }]), ctx);
        expect(evening.groups[0].rangeLabel).toBe('17:00 - 24:00');
        // nghỉ 09:00-10:00: backend không trả 09:00, 09:30 — FE vẫn cho chọn các giờ còn lại của ca
        const partial = extractDoctorDay(envelope([{
            date: '2026-10-21', doctors: [entry({ available: false, invalidTimes: [], availableTimes: ['08:30:00', '10:00:00'] })]
        }]), ctx);
        expect([...partial.bookable]).toEqual(['08:30:00', '10:00:00']);
    });

    it('keeps 07:15 starts as-is', () => {
        const result = extractDoctorDay(envelope([{ date: '2026-10-21', doctors: [entry({ availableTimes: ['07:15', '07:45'] })] }]), ctx);
        expect(result.groups[0].slots.map((s) => s.label)).toEqual(['07:15 - 07:45', '07:45 - 08:15']);
    });

    it('reads the fee as an estimate, 0 included, null when absent or invalid', () => {
        const day = (fee) => envelope([{ date: '2026-10-21', doctors: [entry({ examinationFee: fee })] }]);
        expect(extractDoctorDay(day(0), ctx).fee).toBe(0);
        expect(extractDoctorDay(day(150000), ctx).fee).toBe(150000);
        expect(extractDoctorDay(day(undefined), ctx).fee).toBeNull();
        expect(extractDoctorDay(day('100000'), ctx).fee).toBeNull();
        expect(extractDoctorDay(day(-1), ctx).fee).toBeNull();
    });

    it('matches doctor ids by value regardless of string/number', () => {
        const result = extractDoctorDay(envelope([{ date: '2026-10-21', doctors: [entry({ id: '5' })] }]), ctx);
        expect(result.bookable.size).toBe(2);
    });
});

describe('clinic calendar dates', () => {
    const originalTz = globalThis.process.env.TZ;
    afterEach(() => {
        globalThis.process.env.TZ = originalTz;
    });

    it('computes today in Asia/Ho_Chi_Minh on both sides of 17:00 UTC', () => {
        expect(todayInClinic(new Date('2026-10-20T16:59:59Z'))).toBe('2026-10-20');
        expect(todayInClinic(new Date('2026-10-20T17:00:00Z'))).toBe('2026-10-21');
    });

    it('does not depend on the machine time zone', () => {
        for (const tz of ['America/Los_Angeles', 'Pacific/Kiritimati', 'UTC', 'Asia/Ho_Chi_Minh']) {
            globalThis.process.env.TZ = tz;
            expect(todayInClinic(new Date('2026-10-20T16:59:59Z'))).toBe('2026-10-20');
            expect(formatYmd('2026-10-21')).toBe('Thứ 4, 21/10/2026');
            expect(bookingWindow(new Date('2026-10-20T17:30:00Z'))).toEqual({ today: '2026-10-21', min: '2026-10-22', max: '2026-10-29' });
        }
    });

    it('adds calendar days across month and year ends', () => {
        expect(addDays('2026-10-31', 1)).toBe('2026-11-01');
        expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
        expect(addDays('2028-02-28', 1)).toBe('2028-02-29');
        expect(listDates('2026-12-30', '2027-01-02')).toEqual(['2026-12-30', '2026-12-31', '2027-01-01', '2027-01-02']);
    });

    it('validates the booking window', () => {
        const window = bookingWindow(new Date('2026-10-20T02:00:00Z'));
        expect(window).toEqual({ today: '2026-10-20', min: '2026-10-21', max: '2026-10-28' });
        expect(isDateInWindow('2026-10-20', window)).toBe(false);
        expect(isDateInWindow('2026-10-21', window)).toBe(true);
        expect(isDateInWindow('2026-10-28', window)).toBe(true);
        expect(isDateInWindow('2026-10-29', window)).toBe(false);
        expect(isDateInWindow('2026-02-30', window)).toBe(false);
    });
});

describe('formatting', () => {
    it('formats fee with 0 as a valid value', () => {
        expect(formatFee(0)).toBe('0đ');
        expect(formatFee(100000)).toBe('100.000đ');
        expect(formatFee(null)).toBeNull();
        expect(formatFee(undefined)).toBeNull();
        expect(formatFee('100000')).toBeNull();
    });

    it('labels slots with a 30-minute end', () => {
        expect(slotLabel('11:00:00')).toBe('11:00 - 11:30');
        expect(slotLabel('07:15:00')).toBe('07:15 - 07:45');
    });
});

describe('POST payload and error classification', () => {
    it('sends only the contract fields', () => {
        const payload = buildDoctorBookingPayload({
            patientId: 3, doctorId: 5, date: '2026-10-21', time: '08:00:00', symptoms: 'ho',
            id: 99, status: 'HUY', totalAmount: 1, healthPlanId: 7, fee: 100000,
        });
        expect(payload).toEqual({ patientId: 3, doctorId: 5, date: '2026-10-21', time: '08:00:00', symptoms: 'ho' });
    });

    it.each(Object.keys(BOOKING_ERROR_ACTIONS))('maps %s to a rejected outcome with an explicit action', (code) => {
        const result = classifyBookingError(new ApiError('x', { kind: 'http', status: code.includes('409') ? 409 : 400, code }));
        expect(result.type).toBe('rejected');
        expect(result.action).toBe(BOOKING_ERROR_ACTIONS[code].action);
    });

    it('distinguishes doctor/leave, patient and lock conflicts', () => {
        const action = (code) => classifyBookingError(new ApiError('x', { kind: 'http', status: 409, code })).action;
        expect(action('APPT_409_DOCTOR')).toBe('reloadClearTime');
        expect(action('APPT_409_LEAVE')).toBe('reloadClearTime');
        expect(action('APPT_409_PATIENT')).toBe('clearTime');
        expect(action('APPT_409_LOCK')).toBe('lockRetry');
    });

    it('treats network, decode and unknown server errors as an unknown outcome', () => {
        for (const error of [
            new ApiError('Failed to fetch', { kind: 'network' }),
            new ApiError('bad json', { kind: 'decode', status: 200 }),
            new ApiError('boom', { kind: 'http', status: 500, code: '' }),
            new Error('unexpected'),
        ]) {
            expect(classifyBookingError(error)).toEqual({ type: 'unknown', message: UNKNOWN_OUTCOME_MESSAGE });
        }
    });

    it('keeps APPT_500_FEE and plain 4xx as definite rejections', () => {
        expect(classifyBookingError(new ApiError('x', { kind: 'http', status: 500, code: 'APPT_500_FEE' })).type).toBe('rejected');
        expect(classifyBookingError(new ApiError('Thiếu dữ liệu', { kind: 'http', status: 400, code: 'APPT_400_REQ' }))).toMatchObject({ type: 'rejected', action: 'none' });
    });
});
