// Ảnh minh họa dịch vụ theo MÃ dịch vụ (ổn định, không theo thứ tự thẻ). Trang chủ, danh sách Dịch vụ y tế và trang Xem chi tiết
// dùng chung bảng này nên cùng một dịch vụ luôn cùng một ảnh. Ảnh: Pexels (xem local-dev/backup/FE-SERVICE-PHOTOS-*), cắt 4:3, 1200x900.
// Dịch vụ chưa có ảnh ở đây giữ ảnh mặc định cũ của từng trang.
import khamDinhDuong from '../assets/images/services/KHAM_DINH_DUONG.jpg';
import pkltDv01 from '../assets/images/services/PKLT-DV-01.jpg';
import pkltMwDv01 from '../assets/images/services/PKLT-MW-DV01.jpg';
import pkltMwXn01 from '../assets/images/services/PKLT-MW-XN01.jpg';
import xnMauTq from '../assets/images/services/XN_MAU_TQ.jpg';
// Ảnh 6 gói khám (15/11/2026): Pexels, cắt 4:3, 1200x900; nguồn và giấy phép trong assets/images/packages/CREDITS.txt
import goiKhamNhanh from '../assets/images/packages/GOI_KHAM_NHANH.jpg';
import goiKskCb from '../assets/images/packages/GOI_KSK_CB.jpg';
import goiKskTq from '../assets/images/packages/GOI_KSK_TQ.jpg';
import goiThanHuyetHoc from '../assets/images/packages/GOI_THAN_HUYET_HOC.jpg';
import goiTieuDuong from '../assets/images/packages/GOI_TIEU_DUONG.jpg';
import goiTuVanDinhDuong from '../assets/images/packages/GOI_TU_VAN_DINH_DUONG.jpg';

export const SERVICE_PHOTOS = {
    'GOI_KSK_CB': goiKskCb,         // Gói khám sức khỏe cơ bản: Pexels 5215000
    'PKLT-DV-01': pkltDv01,         // Gói khám sức khỏe tổng quát (chỉ minh họa chủ đề; vẫn "Chưa mở đăng ký")
    'PKLT-MW-DV01': pkltMwDv01,     // Khám theo khoa tại quầy
    'PKLT-MW-XN01': pkltMwXn01,     // Xét nghiệm đường huyết (Glucose)
    'XN_MAU_TQ': xnMauTq,           // Xét nghiệm máu tổng quát (CBC)
    'GOI_TU_VAN_DINH_DUONG': goiTuVanDinhDuong, // Gói tư vấn dinh dưỡng: Pexels 15319040
    'GOI_KHAM_NHANH': goiKhamNhanh,   // Gói khám nhanh: Pexels 7108344
    'GOI_KSK_TQ': goiKskTq,           // Gói khám sức khỏe tổng quát: Pexels 8460100
    'GOI_TIEU_DUONG': goiTieuDuong,   // Gói tầm soát tiểu đường: Pexels 6941101
    'GOI_THAN_HUYET_HOC': goiThanHuyetHoc, // Gói thận - huyết học: Pexels 8460346
    'KHAM_DINH_DUONG': khamDinhDuong, // Khám tư vấn dinh dưỡng (ảnh CC0, xem assets/images/services/CREDITS.txt)
};

/** Ảnh theo mã dịch vụ; null nếu chưa có. */
export const servicePhotoOf = (code) => (typeof code === 'string' ? SERVICE_PHOTOS[code] ?? null : null);
