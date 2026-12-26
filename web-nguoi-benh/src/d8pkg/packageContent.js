// Nội dung mô tả gói khám cho bệnh nhân (6 gói, 14/11/2026). Lượt khám, xét nghiệm thành phần và quy trình lấy từ cấu hình gói do máy chủ trả về;
// hướng dẫn chuẩn bị là nội dung mẫu viết thận trọng (người dùng chấp nhận dùng nội dung mẫu để hoàn chỉnh trước khi nộp bài).
import { servicePhotoOf } from '../components/servicePhotos';

/** Nội dung theo MÃ gói. `visit` = lượt khám/tư vấn; xét nghiệm thành phần và quy trình lấy từ cấu hình gói do máy chủ trả về. */
export const PACKAGE_CONTENT = {
    GOI_KSK_CB: {
        category: 'Khám sức khỏe',
        tagline: 'Một lượt khám Nội tổng quát kèm xét nghiệm máu tổng quát và đường huyết.',
        visit: 'Một lượt khám Nội tổng quát với bác sĩ, bác sĩ xem kết quả xét nghiệm của gói và tư vấn cho bạn.',
        suitable: 'Người lớn muốn khám sức khỏe định kỳ.',
    },
    GOI_TU_VAN_DINH_DUONG: {
        category: 'Dinh dưỡng',
        tagline: 'Buổi tư vấn với bác sĩ về chế độ ăn uống và lối sống, kèm xét nghiệm đường huyết.',
        visit: 'Một buổi tư vấn dinh dưỡng với bác sĩ về chế độ ăn uống và lối sống phù hợp với tình trạng sức khỏe của bạn.',
        suitable: 'Người muốn được bác sĩ tư vấn về chế độ ăn uống và lối sống.',
    },
    GOI_KHAM_NHANH: {
        category: 'Khám nhanh',
        tagline: 'Một lượt khám tổng quát kèm xét nghiệm máu tổng quát, không cần xét nghiệm đường huyết.',
        visit: 'Một lượt khám tổng quát với bác sĩ, bác sĩ xem kết quả xét nghiệm máu tổng quát của gói.',
        suitable: 'Người cần kiểm tra sức khỏe nhanh, gọn.',
    },
    GOI_KSK_TQ: {
        category: 'Khám sức khỏe',
        tagline: 'Khám tổng quát kèm xét nghiệm đường huyết, máu tổng quát và chức năng thận.',
        visit: 'Một lượt khám tổng quát với bác sĩ, bác sĩ xem toàn bộ kết quả xét nghiệm của gói và tư vấn cho bạn.',
        suitable: 'Người từ 18 đến 59 tuổi muốn kiểm tra sức khỏe toàn diện hơn gói cơ bản.',
    },
    GOI_TIEU_DUONG: {
        category: 'Tầm soát',
        tagline: 'Xét nghiệm đường huyết và chức năng thận, kèm một lượt khám Nội.',
        visit: 'Một lượt khám Nội với bác sĩ. Bác sĩ đánh giá kết quả và chỉ định thêm xét nghiệm nếu cần.',
        suitable: 'Người từ 35 tuổi, người thừa cân hoặc có người thân mắc đái tháo đường.',
    },
    GOI_THAN_HUYET_HOC: {
        category: 'Theo dõi định kỳ',
        tagline: 'Xét nghiệm máu tổng quát và chức năng thận, kèm một lượt khám Nội.',
        visit: 'Một lượt khám Nội với bác sĩ, bác sĩ xem kết quả xét nghiệm và tư vấn theo dõi.',
        suitable: 'Người từ 50 tuổi hoặc đang dùng thuốc dài ngày cần theo dõi định kỳ.',
    },
};

/** Hướng dẫn chuẩn bị chung cho các gói (nội dung mẫu). */
export const PREPARATION_NOTE =
    'Chuẩn bị trước khi đến: gói có xét nghiệm đường huyết (Glucose) cần nhịn ăn ít nhất 8 giờ, vẫn được uống nước lọc. ' +
    'Mang theo giấy tờ tùy thân và đơn thuốc đang dùng (nếu có). Kết quả xét nghiệm được trả trong ngày khám để bác sĩ đọc và tư vấn.';

export const money = (n) => (n == null ? '' : `${Number(n).toLocaleString('vi-VN')} đ`);

/** Dữ liệu hiển thị của một gói: kết hợp cấu hình máy chủ (giá, bước, xét nghiệm) với nội dung mô tả theo mã. */
export const describePackage = (pkg) => {
    const content = PACKAGE_CONTENT[pkg.code] ?? {};
    const steps = pkg.steps ?? [];
    const exam = steps.filter((s) => s.type === 'KHAM');
    const labs = (pkg.components ?? []).map((c) => ({ name: c.name, room: c.roomNumber }));
    const examRooms = exam.map((s) => s.roomNumber).filter(Boolean);
    const visitText = content.visit ?? (exam.length ? `${exam.length} lượt khám với bác sĩ.` : 'Lượt khám theo cấu hình của gói.');
    return {
        photo: servicePhotoOf(pkg.code),
        category: content.category ?? 'Gói khám',
        tagline: content.tagline ?? pkg.description ?? '',
        suitable: content.suitable ?? null,
        visit: visitText + (examRooms.length ? ` Thực hiện tại phòng ${examRooms.join(", ")}.` : ""),
        labs,
        process: steps.map((s, i) => ({ order: i + 1, name: s.name, room: s.roomNumber ?? null })),
        fee:
            `Phí gói ${money(pkg.price)} đã gồm lượt khám${labs.length ? ' và các xét nghiệm thành phần của gói (không tính thêm tiền xét nghiệm trong gói)' : ''}. ` +
            'Bạn thanh toán tại quầy tiếp nhận khi đến khám. ' +
            'Dịch vụ bác sĩ chỉ định thêm ngoài gói được tính và thu riêng.',
        reception:
            'Đến quầy tiếp nhận đúng ngày giờ hẹn và báo họ tên người khám. Sau khi thanh toán, nhân viên hướng dẫn bạn lần lượt làm xét nghiệm ' +
            'và gặp bác sĩ theo thứ tự của gói.',
    };
};

/** Thông báo cho bệnh nhân theo mã lỗi của máy chủ: nói rõ vì sao thất bại và cần làm gì tiếp. */
export const ERROR_TEXT = {
    APPT_409_PACKAGE_NOT_ON_SALE: 'Gói này đang tạm ngừng nhận đặt lịch. Vui lòng chọn gói khác hoặc liên hệ phòng khám.',
    APPT_409_SERVICE_FULL: 'Khung giờ này đã đủ chỗ. Vui lòng chọn một giờ khác.',
    APPT_409_PATIENT: 'Người khám đã có lịch trùng giờ này. Vui lòng chọn một giờ khác.',
    APPT_400_SERVICE_SLOT: 'Giờ này không nằm trong khung nhận lịch (sáng 07:00–11:30, chiều 13:00–16:30). Vui lòng chọn lại giờ.',
    APPT_400_DATE: 'Ngày khám nằm ngoài khoảng được đặt (từ ngày mai đến 8 ngày tới). Vui lòng chọn lại ngày.',
    APPT_400_PAST: 'Giờ đã chọn đã qua. Vui lòng chọn giờ khác.',
    APPT_403: 'Bạn không có quyền đặt lịch cho hồ sơ này. Vui lòng chọn hồ sơ của bạn hoặc người thân đã liên kết.',
    APPT_409_LOCK: 'Hệ thống đang xử lý lịch này. Vui lòng thử lại sau vài giây.',
    APPT_409_RETRY: 'Lịch vừa thay đổi. Vui lòng tải lại trang và thử lại.',
    APPT_400_SERVICE: 'Gói này hiện không đặt lịch được. Vui lòng chọn gói khác hoặc liên hệ phòng khám.',
    APPT_409_CANCEL_NOT_ALLOWED: 'Không hủy được lịch này (đã quá hạn hủy 2 giờ trước giờ hẹn hoặc lịch không còn ở trạng thái đã xác nhận).',
    APPT_409_CANCEL_AFTER_RECEPTION: 'Lịch đã được tiếp nhận tại quầy nên không hủy được trên web. Vui lòng liên hệ quầy tiếp nhận.',
};

export const explainError = (error) => {
    if (!error) return null;
    if (error.status === 401 || error.code === 'AUTH_401_REQUIRED' || error.code === 'LOGIN_401') {
        return 'Bạn cần đăng nhập để thực hiện thao tác này.';
    }
    if (error.kind === 'network') return 'Không kết nối được máy chủ. Vui lòng kiểm tra mạng và thử lại.';
    return ERROR_TEXT[error.code] ?? error.message ?? 'Có lỗi xảy ra. Vui lòng thử lại.';
};
