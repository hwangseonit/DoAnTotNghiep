// Hàm thuần cho nhánh đặt lịch tiếp nhận theo dịch vụ (DICH_VU, XET_NGHIEM) — hợp đồng backend S1.
// Giờ ở nhánh này là GIỜ ĐẾN TIẾP NHẬN, không phải thời gian hoàn thành dịch vụ/gói.
import { UNKNOWN_OUTCOME_MESSAGE, classifyBookingError, normalizeTime, timeLabel } from './doctorBooking';

export const SERVICE_TYPES = ['XET_NGHIEM', 'DICH_VU'];

// Khám chuyên khoa đặt theo DỊCH VỤ (không chọn bác sĩ): danh mục từ GET /api/specialty-services, đặt/xem giờ qua luồng dịch vụ chung.
// Mở theo từng dịch vụ (salesOpen) do quản trị bật; xét nghiệm lẻ vẫn theo chỉ định bác sĩ.
export const SPECIALTY_TYPE = 'DICH_VU_KHAM';

// BOOKING-SYNC-1: quầy lễ tân chưa tiếp nhận được lịch theo dịch vụ (backend RCP_409_SERVICE_UNSUPPORTED) nên chưa mở đặt
// trực tuyến nhánh này; backend cũng từ chối POST chỉ có healthPlanId (APPT_409_SERVICE_ONLINE_CLOSED). Bật lại khi quầy hỗ trợ.
export const SERVICE_BOOKING_ONLINE = false;
// Mã "Khám theo khoa tại quầy": đặt trực tuyến thì đi theo khoa → bác sĩ → giờ
export const COUNTER_EXAM_CODE = 'PKLT-MW-DV01';
// CATALOG-STAFF-BOOKING: một bộ câu hướng dẫn dùng chung cho form, trang chi tiết dịch vụ và chatbot
export const LAB_ORDER_GUIDE = 'Thực hiện theo chỉ định của bác sĩ';
export const PACKAGE_ONLINE_CLOSED = 'Chưa mở đặt trực tuyến';
// Xét nghiệm lẻ (14/11/2026): bệnh nhân tự đặt qua danh mục đặt trực tuyến, mở theo từng xét nghiệm
export const LAB_TYPE = 'XET_NGHIEM';
/** Loại đặt theo dịch vụ (không chọn bác sĩ) dùng danh mục GET /api/specialty-services, lọc theo trường type của danh mục. */
export const ONLINE_SERVICE_TYPES = [SPECIALTY_TYPE, LAB_TYPE];
export const catalogTypeOf = (appointmentType) => (appointmentType === LAB_TYPE ? 'XET_NGHIEM' : 'DICH_VU');
export const SERVICE_BOOKING_CLOSED_HINT = 'Bạn có thể đặt dịch vụ khám và xét nghiệm ở trang Đặt lịch, đặt gói khám ở trang Gói Khám.';

const SHIFT_ORDER = ['SANG', 'CHIEU'];
const SHIFT_LABELS = { SANG: 'Buổi sáng', CHIEU: 'Buổi chiều', TOI: 'Buổi tối' };

const isPlainObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value);
const isPositiveInteger = (value) => Number.isInteger(value) && value > 0;

/** Nhãn một giờ đến tiếp nhận, ví dụ '07:00'. */
export const arrivalLabel = (time) => timeLabel(time);

/** Nhãn hiển thị ở ô giờ/hộp xác nhận, ví dụ '07:00'. */
export const arrivalDisplay = (time) => (time ? timeLabel(time) : '');

/**
 * Kiểm tra response GET /api/appointments/service-availability của ĐÚNG dịch vụ và ĐÚNG ngày.
 * Hợp đồng: { data: { serviceId, date, price, slotMinutes, capacity, groups: [{ shift, availableTimes }] }, message }.
 * - availableTimes là nguồn giờ duy nhất; nhóm rỗng/không có nhóm là hợp lệ (hết chỗ hoặc ngày ngoài khoảng).
 * - Thiếu/sai kiểu trường bắt buộc, sai dịch vụ/ngày, giờ sai định dạng → không hợp lệ (không dùng giờ nào).
 * - Gom theo nhãn ca, loại trùng giữa các ca, sắp xếp; giá 0 hợp lệ, giá là DỰ KIẾN (POST trả giá chính thức).
 * Trả về { ok: true, groups, bookable: Set, price, capacity, slotMinutes } hoặc { ok: false, reason }.
 */
export const extractServiceAvailability = (payload, { serviceId, date }) => {
    if (!isPlainObject(payload) || !isPlainObject(payload.data)) {
        return { ok: false, reason: 'Phản hồi giờ tiếp nhận không đúng định dạng' };
    }
    const data = payload.data;
    if (data.serviceId === null || data.serviceId === undefined || String(data.serviceId) !== String(serviceId)
        || data.date !== date) {
        return { ok: false, reason: 'Phản hồi giờ tiếp nhận không thuộc dịch vụ/ngày đã chọn' };
    }
    if (typeof data.price !== 'number' || !Number.isFinite(data.price) || data.price < 0) {
        return { ok: false, reason: 'Phản hồi giờ tiếp nhận có giá không hợp lệ' };
    }
    if (!isPositiveInteger(data.slotMinutes) || !isPositiveInteger(data.capacity)) {
        return { ok: false, reason: 'Phản hồi giờ tiếp nhận thiếu thông tin khung giờ/sức chứa' };
    }
    if (!Array.isArray(data.groups)) {
        return { ok: false, reason: 'Phản hồi giờ tiếp nhận thiếu danh sách ca' };
    }

    const timesByShift = new Map();
    for (const group of data.groups) {
        if (!isPlainObject(group) || typeof group.shift !== 'string' || !group.shift || !Array.isArray(group.availableTimes)) {
            return { ok: false, reason: 'Dữ liệu ca tiếp nhận không hợp lệ' };
        }
        const bucket = timesByShift.get(group.shift) || new Set();
        for (const raw of group.availableTimes) {
            const time = normalizeTime(raw);
            if (time === null) {
                return { ok: false, reason: 'Dữ liệu giờ tiếp nhận chứa giờ không hợp lệ' };
            }
            bucket.add(time);
        }
        timesByShift.set(group.shift, bucket);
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
            rangeLabel: `Giờ đến ${timeLabel(times[0])} – ${timeLabel(times[times.length - 1])}`,
            slots: times.map((t) => ({ value: t, label: arrivalLabel(t) })),
        });
    }
    return { ok: true, groups, bookable, price: data.price, capacity: data.capacity, slotMinutes: data.slotMinutes };
};

/** Body POST /appointments cho nhánh dịch vụ: chỉ đúng các trường hợp đồng; không doctorId, id, giá, trạng thái. */
export const buildServiceBookingPayload = ({ patientId, healthPlanId, date, time, symptoms }) => ({
    patientId,
    healthPlanId,
    date,
    time,
    symptoms: symptoms || '',
});

const SERVICE_UNAVAILABLE = 'Dịch vụ không còn được phép đặt lịch (ngừng hoạt động hoặc đã thay đổi). Vui lòng chọn dịch vụ khác.';

export const SERVICE_BOOKING_ERROR_ACTIONS = {
    APPT_409_SERVICE_FULL: { action: 'reloadClearTime', message: 'Giờ tiếp nhận này vừa đủ chỗ. Danh sách giờ đã được tải lại; vui lòng chọn giờ khác.' },
    APPT_409_PATIENT: {
        action: 'clearTime',
        message: 'Bệnh nhân đã có lịch hẹn khác giao với giờ này (kể cả lịch khám bác sĩ). Danh sách giờ còn chỗ của dịch vụ không kiểm tra lịch riêng của bệnh nhân; vui lòng chọn giờ khác.',
    },
    APPT_409_LOCK: { action: 'lockRetry', message: 'Hệ thống đang xử lý lịch khác của dịch vụ/bệnh nhân. Danh sách giờ đã được tải lại; vui lòng kiểm tra và bấm đặt lịch lại.' },
    APPT_400_SERVICE_SLOT: { action: 'reloadClearTime', message: 'Giờ đã chọn không thuộc khung nhận lịch của dịch vụ. Vui lòng chọn lại.' },
    APPT_400_DATE: { action: 'reloadClearTime', message: 'Ngày đã chọn nằm ngoài khoảng được phép đặt. Vui lòng chọn lại.' },
    APPT_400_PAST: { action: 'reloadClearTime', message: 'Giờ đã chọn đã qua. Vui lòng chọn giờ khác.' },
    APPT_400_SERVICE: { action: 'reloadServices', message: SERVICE_UNAVAILABLE },
    APPT_409_SERVICE_NOT_ON_SALE: { action: 'reloadServices', message: 'Dịch vụ khám này đang tạm ngừng nhận đặt lịch trực tuyến. Danh sách dịch vụ đã được tải lại; vui lòng chọn dịch vụ khác hoặc đặt khám với bác sĩ.' },
    APPT_409_PACKAGE_NOT_ON_SALE: { action: 'reloadServices', message: 'Gói khám này đang tạm ngừng nhận đặt lịch. Vui lòng chọn dịch vụ khác.' },
    EXAM_FEE_400: { action: 'reloadServices', message: SERVICE_UNAVAILABLE },
    HP_500_PKG: { action: 'reloadServices', message: SERVICE_UNAVAILABLE },
    APPT_500_SERVICE_PRICE: { action: 'none', message: 'Giá dịch vụ chưa được cấu hình. Vui lòng liên hệ phòng khám.' },
    APPT_403: { action: 'reloadPatients', message: 'Bạn không có quyền đặt lịch cho bệnh nhân này.' },
    APPT_400_PATIENT: { action: 'reloadPatients', message: 'Hồ sơ bệnh nhân không hợp lệ. Danh sách bệnh nhân đã được tải lại.' },
};

/**
 * Phân loại lỗi POST nhánh dịch vụ, cùng quy tắc với nhánh bác sĩ: lỗi mạng/không đọc được/5xx không mã → 'unknown'
 * (có thể đã lưu); mã nghiệp vụ đã biết (kể cả mã 5xx cấu hình) → 'rejected' kèm action. Không loại nào tự POST lại.
 */
export const classifyServiceBookingError = (error) => classifyBookingError(error, SERVICE_BOOKING_ERROR_ACTIONS);

export { UNKNOWN_OUTCOME_MESSAGE };
