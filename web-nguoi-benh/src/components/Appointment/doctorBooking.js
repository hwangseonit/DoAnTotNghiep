// Hàm thuần cho nhánh đặt lịch theo bác sĩ (hợp đồng backend T2.1). Không phụ thuộc React hay múi giờ máy.

export const CLINIC_TIME_ZONE = 'Asia/Ho_Chi_Minh';
export const SLOT_MINUTES = 30;
export const MAX_DAYS_AHEAD = 8;

const SHIFT_ORDER = ['SANG', 'CHIEU', 'TOI'];
const SHIFT_LABELS = { SANG: 'Buổi sáng', CHIEU: 'Buổi chiều', TOI: 'Buổi tối' };

const pad2 = (n) => String(n).padStart(2, '0');

// ---------------------------------------------------------------- giờ

/**
 * Chuẩn hóa giờ backend về 'HH:mm:00'. Chỉ nhận 'HH:mm' hoặc 'HH:mm:00' với giờ 00–23, phút 00–59.
 * Không làm tròn: '07:15' giữ nguyên là '07:15:00'. Trả về null nếu sai định dạng hoặc ngoài miền.
 */
export const normalizeTime = (value) => {
    if (typeof value !== 'string') return null;
    const match = /^(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(value);
    if (!match) return null;
    const hour = Number(match[1]);
    const minute = Number(match[2]);
    if (hour > 23 || minute > 59) return null;
    if (match[3] !== undefined && match[3] !== '00') return null;
    return `${match[1]}:${match[2]}:00`;
};

const minutesOf = (time) => Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));

const formatMinutes = (total) => `${pad2(Math.floor(total / 60))}:${pad2(total % 60)}`;

/** 'HH:mm' từ giờ đã chuẩn hóa. */
export const timeLabel = (time) => (typeof time === 'string' ? time.slice(0, 5) : '');

/** 'HH:mm - HH:mm' (suất 30 phút); suất cuối ngày hiển thị 24:00. */
export const slotLabel = (time) => {
    const start = minutesOf(time);
    return `${formatMinutes(start)} - ${formatMinutes(start + SLOT_MINUTES)}`;
};

// ---------------------------------------------------------------- payload GET /schedules/available

const isPlainObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value);

const sameId = (a, b) => a !== null && a !== undefined && b !== null && b !== undefined && String(a) === String(b);

/**
 * Lấy giờ đặt được của ĐÚNG bác sĩ và ĐÚNG ngày từ response GET /schedules/available.
 * Hợp đồng: { data: [{ date, dateName, totalSlot, doctors: [{ id, shift, examinationFee, availableTimes, ... }] }] }.
 * - Không dùng data[0] mặc định; totalSlot là số dòng lịch, không phải số giờ.
 * - availableTimes là nguồn duy nhất; mảng rỗng hợp lệ; thiếu/null/sai kiểu/chứa giờ sai → không hợp lệ.
 * - Gộp các dòng cùng nhãn ca, loại trùng, sắp xếp; một giờ trùng giữa hai ca chỉ là MỘT thời điểm đặt
 *   (hiển thị ở ca đầu tiên theo thứ tự SANG, CHIEU, TOI, nhãn khác).
 * Trả về { ok: true, groups, bookable: Set, fee } hoặc { ok: false, reason }.
 */
export const extractDoctorDay = (payload, { date, doctorId }) => {
    if (!isPlainObject(payload) || !Array.isArray(payload.data)) {
        return { ok: false, reason: 'Phản hồi lịch khám không đúng định dạng' };
    }
    const days = payload.data.filter((day) => isPlainObject(day) && day.date === date);
    if (days.length !== 1) {
        return { ok: false, reason: 'Phản hồi lịch khám không có đúng dữ liệu của ngày đã chọn' };
    }
    const day = days[0];
    if (!Array.isArray(day.doctors)) {
        return { ok: false, reason: 'Phản hồi lịch khám thiếu danh sách bác sĩ' };
    }

    const timesByShift = new Map();
    let fee = null;
    for (const entry of day.doctors) {
        if (!isPlainObject(entry) || !sameId(entry.id, doctorId)) continue;
        if (!Array.isArray(entry.availableTimes)) {
            return { ok: false, reason: 'Dữ liệu giờ khả dụng của bác sĩ không hợp lệ' };
        }
        const shift = typeof entry.shift === 'string' && entry.shift ? entry.shift : 'KHAC';
        const bucket = timesByShift.get(shift) || new Set();
        for (const raw of entry.availableTimes) {
            const time = normalizeTime(raw);
            if (time === null) {
                return { ok: false, reason: 'Dữ liệu giờ khả dụng của bác sĩ chứa giờ không hợp lệ' };
            }
            bucket.add(time);
        }
        timesByShift.set(shift, bucket);
        if (fee === null && typeof entry.examinationFee === 'number' && Number.isFinite(entry.examinationFee)
            && entry.examinationFee >= 0) {
            fee = entry.examinationFee;
        }
    }

    const order = [...SHIFT_ORDER, ...[...timesByShift.keys()].filter((s) => !SHIFT_ORDER.includes(s)).sort()];
    const bookable = new Set();
    const groups = [];
    for (const shift of order) {
        const bucket = timesByShift.get(shift);
        if (!bucket) continue;
        const times = [...bucket].filter((t) => !bookable.has(t)).sort();
        times.forEach((t) => bookable.add(t));
        if (times.length === 0) continue;
        groups.push({
            key: shift,
            label: SHIFT_LABELS[shift] || `Ca ${shift}`,
            rangeLabel: `${timeLabel(times[0])} - ${formatMinutes(minutesOf(times[times.length - 1]) + SLOT_MINUTES)}`,
            slots: times.map((t) => ({ value: t, label: slotLabel(t) })),
        });
    }
    // CATALOG-STAFF-BOOKING: API chỉ trả bác sĩ có lịch làm trong ngày → không có dòng nào = bác sĩ không có lịch khám ngày này
    return { ok: true, groups, bookable, fee, scheduled: timesByShift.size > 0 };
};

// ---------------------------------------------------------------- ngày lịch 'YYYY-MM-DD'

/** Ngày hôm nay tại phòng khám (Asia/Ho_Chi_Minh), không phụ thuộc múi giờ máy. */
export const todayInClinic = (now = new Date()) => {
    const parts = new Intl.DateTimeFormat('en-CA', {
        timeZone: CLINIC_TIME_ZONE, year: 'numeric', month: '2-digit', day: '2-digit',
    }).formatToParts(now);
    const get = (type) => parts.find((p) => p.type === type).value;
    return `${get('year')}-${get('month')}-${get('day')}`;
};

export const isValidYmd = (value) => {
    if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
    const [y, m, d] = value.split('-').map(Number);
    const date = new Date(Date.UTC(y, m - 1, d));
    return date.getUTCFullYear() === y && date.getUTCMonth() === m - 1 && date.getUTCDate() === d;
};

/** Cộng ngày theo lịch (UTC thuần, không bị ảnh hưởng giờ mùa hè/múi giờ máy). */
export const addDays = (ymd, days) => {
    const [y, m, d] = ymd.split('-').map(Number);
    const date = new Date(Date.UTC(y, m - 1, d + days));
    return `${date.getUTCFullYear()}-${pad2(date.getUTCMonth() + 1)}-${pad2(date.getUTCDate())}`;
};

/** Khoảng bệnh nhân được đặt: từ ngày mai tới hôm nay + 8 (theo giờ phòng khám). */
export const bookingWindow = (now = new Date()) => {
    const today = todayInClinic(now);
    return { today, min: addDays(today, 1), max: addDays(today, MAX_DAYS_AHEAD) };
};

export const isDateInWindow = (ymd, window) => isValidYmd(ymd) && ymd >= window.min && ymd <= window.max;

export const listDates = (min, max) => {
    const dates = [];
    if (!isValidYmd(min) || !isValidYmd(max)) return dates;
    for (let d = min; d <= max && dates.length < 400; d = addDays(d, 1)) {
        dates.push(d);
    }
    return dates;
};

const WEEKDAYS = ['Chủ nhật', 'Thứ 2', 'Thứ 3', 'Thứ 4', 'Thứ 5', 'Thứ 6', 'Thứ 7'];

/** 'Thứ 4, 21/10/2026' (hoặc '21/10/2026' nếu withWeekday=false) — tính trên lịch, không theo múi giờ máy. */
export const formatYmd = (ymd, { withWeekday = true } = {}) => {
    if (!isValidYmd(ymd)) return '';
    const [y, m, d] = ymd.split('-').map(Number);
    const text = `${pad2(d)}/${pad2(m)}/${y}`;
    if (!withWeekday) return text;
    return `${WEEKDAYS[new Date(Date.UTC(y, m - 1, d)).getUTCDay()]}, ${text}`;
};

// ---------------------------------------------------------------- phí

/** Phí là số hữu hạn ≥ 0 (0 hợp lệ); trả về chuỗi hiển thị hoặc null nếu không có/không hợp lệ. */
export const formatFee = (value) => {
    if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) return null;
    return `${value.toLocaleString('vi-VN')}đ`;
};

// ---------------------------------------------------------------- gửi yêu cầu

/** Body POST /appointments cho nhánh bác sĩ: chỉ đúng các trường hợp đồng; không id, giá, trạng thái. */
export const buildDoctorBookingPayload = ({ patientId, doctorId, date, time, symptoms }) => ({
    patientId,
    doctorId,
    date,
    time,
    symptoms: symptoms || '',
});

export const BOOKING_ERROR_ACTIONS = {
    APPT_409_DOCTOR: { action: 'reloadClearTime', message: 'Khung giờ này vừa có người đặt. Vui lòng chọn giờ khác.' },
    APPT_409_LEAVE: { action: 'reloadClearTime', message: 'Bác sĩ nghỉ trong khung giờ này. Vui lòng chọn giờ khác.' },
    APPT_400_SLOT: { action: 'reloadClearTime', message: 'Khung giờ không còn thuộc lịch làm việc của bác sĩ. Vui lòng chọn lại.' },
    APPT_400_DATE: { action: 'reloadClearTime', message: 'Ngày khám nằm ngoài khoảng được phép đặt. Vui lòng chọn lại.' },
    APPT_400_PAST: { action: 'reloadClearTime', message: 'Khung giờ đã qua. Vui lòng chọn giờ khác.' },
    APPT_409_PATIENT: { action: 'clearTime', message: 'Bệnh nhân đã có lịch hẹn trùng khung giờ này. Vui lòng chọn giờ khác.' },
    APPT_409_LOCK: { action: 'lockRetry', message: 'Hệ thống đang xử lý lịch khác của bác sĩ/bệnh nhân. Lịch đã được tải lại; vui lòng kiểm tra và bấm đặt lịch lại.' },
    APPT_403: { action: 'reloadPatients', message: 'Bạn không có quyền đặt lịch cho bệnh nhân này.' },
};

export const UNKNOWN_OUTCOME_MESSAGE =
    'Chưa xác định yêu cầu đã được lưu hay chưa. Vui lòng kiểm tra lịch hẹn trước khi đặt lại.';

/**
 * Phân loại lỗi POST đặt lịch:
 * - 'unknown': không nhận được/không đọc được phản hồi, hoặc lỗi máy chủ chưa xác định → có thể đã lưu;
 * - 'rejected': backend từ chối rõ ràng (kèm action theo mã lỗi).
 * Không loại nào dẫn tới tự gửi lại POST. `actions` mặc định là bảng của nhánh bác sĩ; nhánh dịch vụ truyền bảng riêng.
 */
export const classifyBookingError = (error, actions = BOOKING_ERROR_ACTIONS) => {
    const kind = error && error.kind;
    if (kind === 'network' || kind === 'decode' || !kind) {
        return { type: 'unknown', message: UNKNOWN_OUTCOME_MESSAGE };
    }
    const code = error.code;
    if (code && actions[code]) {
        return { type: 'rejected', code, ...actions[code] };
    }
    if (code === 'APPT_500_FEE') {
        return { type: 'rejected', code, action: 'none', message: 'Phí khám của bác sĩ chưa được cấu hình. Vui lòng liên hệ phòng khám.' };
    }
    if (typeof error.status === 'number' && error.status >= 500) {
        return { type: 'unknown', message: UNKNOWN_OUTCOME_MESSAGE };
    }
    if (error.status === 409) {
        return { type: 'rejected', code, action: 'reloadClearTime', message: error.message || 'Khung giờ không còn khả dụng.' };
    }
    return { type: 'rejected', code, action: 'none', message: error.message || 'Đặt lịch thất bại. Vui lòng kiểm tra lại thông tin.' };
};
