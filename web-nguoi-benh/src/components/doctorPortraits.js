// Chân dung minh họa của mục Đội ngũ bác sĩ, gắn theo ID bác sĩ (đã xác minh trong pk_local) — không theo thứ tự thẻ,
// nên tìm kiếm/lọc/đổi thứ tự không làm đổi ảnh của một người. Trang chủ và /doctors dùng chung component Doctors nên dùng chung bảng này.
// Ảnh chân dung phong cách ảnh chụp (Pexels, người mẫu stock, không phải bác sĩ thật của dự án; xem local-dev/backup/FE-DOCTOR-PHOTOS-*/NGUON-ANH.md). Bác sĩ chưa có ảnh ở đây vẫn dùng ảnh mặc định cũ (xem Doctors.jsx).
import doctor1 from '../assets/images/doctors/portraits/doctor-1.jpg';
import doctor2 from '../assets/images/doctors/portraits/doctor-2.jpg';
import doctor3 from '../assets/images/doctors/portraits/doctor-3.jpg';
import doctor4 from '../assets/images/doctors/portraits/doctor-4.jpg';
import doctor5 from '../assets/images/doctors/portraits/doctor-5.jpg';
import doctor6 from '../assets/images/doctors/portraits/doctor-6.jpg';

export const DOCTOR_PORTRAITS = {
    1: doctor1, // Phạm Hoàng Nam
    2: doctor2, // Đinh Thị Mai Hương
    3: doctor3, // Võ Anh Tuấn
    4: doctor4, // Trần Văn Sơn
    5: doctor5, // Nguyễn Sỹ Quang Huy
    6: doctor6, // Nguyễn Bảo Khánh
};

/** Ảnh chân dung theo ID bác sĩ; null nếu chưa có. */
export const portraitOf = (doctorId) => DOCTOR_PORTRAITS[doctorId] ?? null;
