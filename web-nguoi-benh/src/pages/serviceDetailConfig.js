// SERVICE-KSK / CATALOG-STAFF-BOOKING: mã dịch vụ có nội dung riêng trên trang chi tiết. Giá, phòng, thành phần và mô tả
// tổng quan luôn lấy từ API; các mã dưới đây chỉ chọn KHUNG nội dung (không ghi cứng giá/phòng/tên từ dữ liệu).
export { COUNTER_EXAM_CODE } from '../components/Appointment/serviceBooking';

export const CBC_CODE = 'XN_MAU_TQ';
export const GLUCOSE_CODE = 'PKLT-MW-XN01';
/** Gói tổng quát cũ: giữ lịch sử, trạng thái "Chưa mở đăng ký"; không dùng nội dung của gói mới. */
export const LEGACY_PACKAGE_CODE = 'PKLT-DV-01';
/** Gói khám sức khỏe cơ bản tại quầy (đã nạp pk_local 08/11/2026; đạt kiểm thủ công tại quầy 09/11/2026). */
export const KSK_PACKAGE_CODE = 'GOI_KSK_CB';

/** Khám tư vấn dinh dưỡng (id 8): dịch vụ khám lẻ, không có thành phần gói; đặt trực tuyến ở loại "Khám theo dịch vụ". */
export const NUTRITION_CONSULT_CODE = 'KHAM_DINH_DUONG';

/** Xét nghiệm lẻ có nội dung riêng; đặt trực tuyến (từ 14/11/2026) hoặc theo chỉ định của bác sĩ. */
export const CREATININ_CODE = 'XN_CREATININ';

/**
 * Gói đã nghiệm thu luồng tạo phiếu tại quầy: chỉ gói trong danh sách mới hiện "Đăng ký tại quầy lễ tân" và hướng dẫn quầy.
 * GOI_KSK_CB đạt kiểm thủ công tại quầy (phiếu PK1794166257, 09/11/2026). Vẫn chưa mở đặt trực tuyến; PKLT-DV-01 không nằm trong danh sách.
 */
export const COUNTER_PACKAGE_CODES = [KSK_PACKAGE_CODE];
