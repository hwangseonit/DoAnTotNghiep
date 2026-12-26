import '../models/banner_model.dart';
import '../models/news_model.dart';

class MockData {
  // ========== BANNERS ==========
  static List<BannerModel> getBanners() {
    return [
      BannerModel(
        id: '1',
        imageUrl: 'https://medlatec.vn/media/32047/ung-thu-som.png',
        title: 'GIẢM 15% KHI ĐĂNG KÝ SÀNG LỌC UNG THƯ SỚM SPOT-MAS 10',
        description: 'Thời gian áp dụng: Từ 18/09 đến hết 31/12/2025',
      ),
      BannerModel(
        id: '2',
        imageUrl: 'https://medlatec.vn/media/32048/tuan-vang-uu-dai.png',
        title: '[TUẦN VÀNG ƯU ĐÃI] MEDLATEC GỬI TẶNG QUÝ KHÁCH HÀNG ƯU ĐÃI LÊN ĐẾN 500.000Đ',
        description: 'Thời gian áp dụng: 17/09 - 30/09/2025',
      ),
      BannerModel(
        id: '3',
        imageUrl: 'https://medlatec.vn/media/32049/cham-soc-he-tieu-hoa.png',
        title: 'Chăm sóc hệ tiêu hóa cùng MEDLATEC',
        description: 'Miễn phí xét nghiệm tại nhà và giảm tới 50% dịch vụ tại viện',
      ),
      BannerModel(
        id: '4',
        imageUrl: 'https://medlatec.vn/media/32050/tet-doan-vien.png',
        title: 'MEDLATEC GỬI TẶNG QUÝ KHÁCH HÀNG MÓN QUÀ TẾT ĐOÀN VIÊN',
        description: 'Voucher khám sức khỏe trị giá lên đến 1.000.000đ',
      ),
    ];
  }

  // ========== NEWS - VỀ MEDLATEC ==========
  static List<NewsModel> getAboutMedlatecNews() {
    return [
      NewsModel(
        id: '1',
        title: 'Chăm sóc hệ tiêu hóa cùng MEDLATEC: Miễn phí xét nghiệm tại nhà và giảm tới 50% dịch vụ tại viện',
        category: 'about_medlatec',
        thumbnail: 'https://medlatec.vn/media/32049/cham-soc-he-tieu-hoa.png',
        date: '18/10/2025',
        content: '''
# Chương trình chăm sóc hệ tiêu hóa

MEDLATEC triển khai chương trình chăm sóc sức khỏe hệ tiêu hóa với nhiều ưu đãi hấp dẫn:

## 🎁 Ưu đãi chính:

### 1. Miễn phí xét nghiệm tại nhà
- Lấy mẫu xét nghiệm tận nơi
- Đội ngũ y tế chuyên nghiệp
- Kết quả nhanh chóng

### 2. Giảm 50% dịch vụ tại viện
- Khám và tư vấn bác sĩ chuyên khoa
- Nội soi dạ dày, đại tràng
- Siêu âm ổ bụng

### 3. Tặng kèm
- Tài liệu hướng dẫn chăm sóc sức khỏe tiêu hóa
- Chế độ dinh dưỡng phù hợp
- Tư vấn từ chuyên gia dinh dưỡng

## 📅 Thời gian áp dụng:
Từ **18/10/2025** đến **31/10/2025**

## 📞 Đăng ký ngay:
- **Hotline:** 1900 56 56 56
- **Website:** medlatec.vn
- **Fanpage:** facebook.com/Medlatec

## 📍 Địa điểm:
Áp dụng tại tất cả các cơ sở MEDLATEC trên toàn quốc

---

*Lưu ý: Số lượng có hạn. Liên hệ sớm để được phục vụ tốt nhất!*
        ''',
        author: 'MEDLATEC',
      ),
      NewsModel(
        id: '2',
        title: 'Chăm sóc hệ tiêu hóa cùng MEDLATEC: Miễn phí xét nghiệm tại nhà và giảm tới 50% dịch vụ tại viện',
        category: 'about_medlatec',
        thumbnail: 'https://medlatec.vn/media/32049/cham-soc-he-tieu-hoa.png',
        date: '17/10/2025',
        content: '''
# Chăm sóc toàn diện cho hệ tiêu hóa của bạn

## Tại sao cần chăm sóc hệ tiêu hóa?

Hệ tiêu hóa đóng vai trò quan trọng trong việc hấp thụ dinh dưỡng và duy trì sức khỏe tổng thể. Các vấn đề về tiêu hóa có thể ảnh hưởng nghiêm trọng đến chất lượng cuộc sống.

## Các dịch vụ nổi bật:

### 1. Nội soi dạ dày không đau
- Công nghệ nội soi hiện đại từ Nhật Bản
- Bác sĩ giàu kinh nghiệm
- An toàn, không đau

### 2. Nội soi đại tràng
- Phát hiện sớm polyp, ung thư
- Quy trình chuẩn quốc tế
- Vệ sinh an toàn tuyệt đối

### 3. Xét nghiệm Hp
- Test nhanh phát hiện vi khuẩn Hp
- Chính xác cao
- Kết quả trong ngày

### 4. Siêu âm ổ bụng
- Máy siêu âm 4D hiện đại
- Kiểm tra toàn diện các cơ quan
- Bác sĩ chuyên khoa đọc kết quả

## Ưu đãi đặc biệt:
- ✅ Giảm 50% phí khám
- ✅ Miễn phí xét nghiệm cơ bản
- ✅ Tặng phiếu khám lần sau

📞 Đặt lịch ngay: **1900 56 56 56**
        ''',
        author: 'BS. Nguyễn Văn A - Trưởng khoa Tiêu hóa',
      ),
    ];
  }

  // ========== NEWS - CHẨN ĐOÁN HÌNH ẢNH 4.0 ==========
  static List<NewsModel> getDiagnosticNews() {
    return [
      NewsModel(
        id: '3',
        title: '[TIN VUI NGÀY MỚI] MEDLATEC GỬI TẶNG QUÝ KHÁCH HÀNG MÓN QUÀ TẾT ĐOÀN VIÊN',
        category: 'diagnostic_imaging',
        thumbnail: 'https://medlatec.vn/media/32050/tet-doan-vien.png',
        date: '25/09/2025',
        content: '''
# 🎉 Chương trình "Tết Đoàn Viên 2026"

MEDLATEC tri ân khách hàng nhân dịp Tết Nguyên Đán với những món quà ý nghĩa!

## 🎁 Quà tặng hấp dẫn:

### Gói 1: Khám sức khỏe tổng quát
- Voucher trị giá 1.000.000đ
- Khám tổng quát 30+ hạng mục
- Tư vấn miễn phí từ bác sĩ chuyên khoa

### Gói 2: Gói tầm soát ung thư
- Giảm 30% cho tất cả gói tầm soát
- Bao gồm: SPOT-MAS 10, xét nghiệm máu, chẩn đoán hình ảnh
- Kết quả trong 5 ngày làm việc

### Gói 3: Quà may mắn
- 100 phần quà đầu tiên
- Bộ quà sức khỏe cao cấp
- Sổ tay theo dõi sức khỏe

## 📅 Thời gian:
- **Đăng ký:** 01/01/2026 - 31/01/2026
- **Sử dụng voucher:** Đến 31/03/2026

## 💝 Điều kiện:
- Đặt lịch trước 15/01/2026
- Áp dụng cho tất cả khách hàng
- Không kết hợp với chương trình khác

## 📞 Đăng ký ngay:
- **Hotline:** 1900 56 56 56
- **Zalo:** 1900 56 56 56
- **Website:** medlatec.vn

---

*Chúc quý khách năm mới an khang thịnh vượng!*
        ''',
        author: 'MEDLATEC',
      ),
      NewsModel(
        id: '4',
        title: 'Chẩn đoán hình ảnh 4.0 - Công nghệ tiên tiến hàng đầu Việt Nam',
        category: 'diagnostic_imaging',
        thumbnail: 'https://medlatec.vn/media/32051/chan-doan-hinh-anh.png',
        date: '20/09/2025',
        content: '''
# Công nghệ Chẩn đoán hình ảnh 4.0 tại MEDLATEC

## 🔬 Giới thiệu:

MEDLATEC đầu tư hệ thống máy móc chẩn đoán hình ảnh hiện đại nhất với công nghệ 4.0, mang đến độ chính xác cao nhất cho quá trình chẩn đoán bệnh.

## 🏥 Trang thiết bị hiện đại:

### 1. Máy MRI 3.0 Tesla
- Công nghệ từ trường mạnh nhất
- Hình ảnh sắc nét, chi tiết
- Phát hiện bệnh sớm

### 2. Máy CT 128 lát cắt
- Chụp nhanh, giảm bức xạ
- Tái tạo hình ảnh 3D
- Chẩn đoán chính xác

### 3. Máy siêu âm 4D
- Hình ảnh sống động
- Theo dõi thai nhi rõ nét
- An toàn cho mẹ và bé

### 4. Máy X-quang kỹ thuật số
- Liều bức xạ thấp
- Kết quả tức thì
- Lưu trữ điện tử

## 👨‍⚕️ Đội ngũ bác sĩ:
- Giàu kinh nghiệm
- Đào tạo quốc tế
- Tận tâm, chu đáo

## 📊 Ưu điểm:
- ✅ Chẩn đoán chính xác 99%
- ✅ Kết quả nhanh chóng
- ✅ Tư vấn chi tiết
- ✅ Giá cả hợp lý

📞 Đặt lịch: **1900 56 56 56**
        ''',
        author: 'PGS.TS. Trần Văn B - Trưởng khoa Chẩn đoán hình ảnh',
      ),
    ];
  }

  // ========== NEWS - PHÒNG VÀ CHỮA BỆNH ==========
  static List<NewsModel> getPreventionNews() {
    return [
      NewsModel(
        id: '5',
        title: 'GIẢM 15% KHI ĐĂNG KÝ SÀNG LỌC UNG THƯ SỚM SPOT-MAS 10',
        category: 'prevention',
        thumbnail: 'https://medlatec.vn/media/32047/ung-thu-som.png',
        date: '18/09/2025',
        content: '''
# 🔬 Chương trình sàng lọc ung thư sớm SPOT-MAS 10

## Giới thiệu:

SPOT-MAS 10 là phương pháp sàng lọc ung thư hiện đại nhất hiện nay, giúp phát hiện sớm 10 loại ung thư phổ biến với độ chính xác cao.

## 💰 Ưu đãi đặc biệt:

### Giảm 15% khi đăng ký ngay!
- **Giá gốc:** 3.000.000đ
- **Giá ưu đãi:** 2.550.000đ
- **Tiết kiệm:** 450.000đ

### Quà tặng kèm:
- ✅ Tư vấn miễn phí từ bác sĩ chuyên khoa ung bướu
- ✅ Tài liệu hướng dẫn phòng chống ung thư
- ✅ Voucher khám lại miễn phí (nếu có bất thường)

## 🎯 10 loại ung thư được sàng lọc:

### Nhóm 1: Ung thư phổ biến ở nam giới
1. **Ung thư phổi** - Nguy hiểm số 1
2. **Ung thư gan** - Tỷ lệ cao tại Việt Nam
3. **Ung thư dạ dày** - Liên quan đến vi khuẩn Hp
4. **Ung thư đại trực tràng** - Có thể phòng tránh
5. **Ung thư tuyến tiền liệt** - Phổ biến ở tuổi trung niên

### Nhóm 2: Ung thư phổ biến ở nữ giới
6. **Ung thư vú** - Tỷ lệ mắc cao nhất
7. **Ung thư buồng trứng** - Khó phát hiện sớm
8. **Ung thư cổ tử cung** - Có thể phòng ngừa bằng vaccine

### Nhóm 3: Ung thư khác
9. **Ung thư tụy** - Nguy hiểm, tiến triển nhanh
10. **Ung thư thực quản** - Liên quan đến thói quen ăn uống

## 🔍 Quy trình thực hiện:

### Bước 1: Đăng ký và tư vấn (30 phút)
- Điền thông tin sức khỏe
- Bác sĩ tư vấn chi tiết
- Lên kế hoạch xét nghiệm

### Bước 2: Lấy mẫu xét nghiệm (15 phút)
- Lấy mẫu máu
- An toàn, không đau
- Quy trình chuẩn quốc tế

### Bước 3: Phân tích mẫu (3-5 ngày)
- Phòng xét nghiệm ISO 15189
- Công nghệ hiện đại
- Kiểm soát chất lượng nghiêm ngặt

### Bước 4: Nhận kết quả và tư vấn
- Kết quả chi tiết
- Bác sĩ giải thích rõ ràng
- Tư vấn theo dõi hoặc điều trị (nếu cần)

## 📅 Thời gian khuyến mãi:
- **Bắt đầu:** 18/09/2025
- **Kết thúc:** 31/12/2025
- **Áp dụng:** Tất cả các cơ sở MEDLATEC

## 👥 Ai nên sàng lọc?

### Nhóm nguy cơ cao:
- ✅ Người trên 40 tuổi
- ✅ Có tiền sử gia đình mắc ung thư
- ✅ Hút thuốc lá, uống rượu thường xuyên
- ✅ Sống trong môi trường ô nhiễm
- ✅ Căng thẳng kéo dài

### Khuyến nghị:
- Nên sàng lọc định kỳ 1 năm/lần
- Phát hiện sớm tăng tỷ lệ chữa khỏi lên 90%
- Chi phí điều trị giảm 70% khi phát hiện sớm

## 📞 Đăng ký ngay:
- **Hotline:** 1900 56 56 56
- **Zalo:** 1900 56 56 56
- **Website:** medlatec.vn/sang-loc-ung-thu
- **Fanpage:** facebook.com/Medlatec

## 📍 Địa điểm:
- Hà Nội: 42-44 Nghĩa Dũng, Ba Đình
- TP.HCM: 253 Hoàng Văn Thụ, Phú Nhuận
- 50+ cơ sở trên toàn quốc

---

**"Phát hiện sớm - Hy vọng sống - Tương lai tươi sáng"**

*Lưu ý: Chương trình có số lượng giới hạn. Đăng ký sớm để được phục vụ tốt nhất!*
        ''',
        author: 'BS. Lê Thị C - Chuyên khoa Ung bướu',
      ),
      NewsModel(
        id: '6',
        title: '🎁 [TUẦN VÀNG ƯU ĐÃI]: MEDLATEC GỬI TẶNG QUÝ KHÁCH HÀNG ƯU ĐÃI LÊN ĐẾN 500.000Đ',
        category: 'prevention',
        thumbnail: 'https://medlatec.vn/media/32048/tuan-vang-uu-dai.png',
        date: '17/09/2025',
        content: '''
# 🌟 TUẦN VÀNG ƯU ĐÃI - Ưu đãi lên đến 500.000đ

## 🎯 Chương trình áp dụng:

### 1. Gói khám sức khỏe tổng quát
- **Gói Basic:** Khám 15 hạng mục
- **Gói Standard:** Khám 30 hạng mục
- **Gói Premium:** Khám 50+ hạng mục
- **Gói VIP:** Khám toàn diện + tư vấn chuyên sâu

### 2. Gói khám tiền hôn nhân
- Xét nghiệm cho cả hai vợ chồng
- Tư vấn kế hoạch hóa gia đình
- Kiểm tra sức khỏe sinh sản

### 3. Gói khám cho người cao tuổi
- Khám tim mạch
- Đo loãng xương
- Kiểm tra tiểu đường, huyết áp
- Tầm soát ung thư

### 4. Gói khám cho trẻ em
- Khám tổng quát
- Đánh giá phát triển
- Tư vấn dinh dưỡng
- Tiêm chủng

## 💰 MỨC ƯU ĐÃI:

### Bậc 1: Hóa đơn từ 3.000.000đ
- **Giảm ngay:** 500.000đ
- **Tặng thêm:** Voucher 200.000đ lần sau

### Bậc 2: Hóa đơn từ 2.000.000đ
- **Giảm ngay:** 300.000đ
- **Tặng thêm:** Voucher 100.000đ lần sau

### Bậc 3: Hóa đơn từ 1.500.000đ
- **Giảm ngay:** 200.000đ
- **Tặng thêm:** Phiếu khám miễn phí

## 🎁 QUÀ TẶNG THÊM:

### Cho tất cả khách hàng:
- ✅ Tài liệu chăm sóc sức khỏe
- ✅ Sổ theo dõi sức khỏe cá nhân
- ✅ Tư vấn miễn phí qua hotline 24/7

### Cho 100 khách hàng đầu tiên:
- 🎁 Bộ quà tặng sức khỏe cao cấp
- 🎁 Voucher massage trị liệu
- 🎁 Thẻ thành viên VIP 1 năm

## 📅 THỜI GIAN:
- **Bắt đầu:** 17/09/2025 (Thứ 2)
- **Kết thúc:** 24/09/2025 (Chủ nhật)
- **Chỉ 7 ngày duy nhất!**

## 📋 ĐIỀU KIỆN:
- Đăng ký trước 16/09/2025 để được ưu tiên
- Áp dụng cho tất cả khách hàng
- Không kết hợp với chương trình khác
- Số lượng voucher có hạn

## 📞 ĐĂNG KÝ NGAY:
- **Hotline:** 1900 56 56 56
- **Website:** medlatec.vn
- **App:** TuMed (Tải trên App Store & Google Play)
- **Zalo OA:** @Medlatec

## 📍 ÁP DỤNG TẠI:
- ✅ Tất cả 50+ cơ sở MEDLATEC
- ✅ Hà Nội, TP.HCM, Đà Nẵng, Hải Phòng
- ✅ Các tỉnh thành khác trên toàn quốc

---

**"Sức khỏe là vàng - Đầu tư ngay hôm nay!"**

*Lưu ý: Chương trình chỉ diễn ra trong 7 ngày. Đăng ký ngay để không bỏ lỡ!*
        ''',
        author: 'MEDLATEC',
      ),
    ];
  }

  // ========== HELPER METHODS ==========
  
  // Lấy tất cả tin tức
  static List<NewsModel> getAllNews() {
    return [
      ...getAboutMedlatecNews(),
      ...getDiagnosticNews(),
      ...getPreventionNews(),
    ];
  }

  // Lấy tin tức theo category
  static List<NewsModel> getNewsByCategory(String category) {
    switch (category) {
      case 'about_medlatec':
        return getAboutMedlatecNews();
      case 'diagnostic_imaging':
        return getDiagnosticNews();
      case 'prevention':
        return getPreventionNews();
      default:
        return getAllNews();
    }
  }

  // Lấy tin tức theo ID
  static NewsModel? getNewsById(String id) {
    try {
      return getAllNews().firstWhere((news) => news.id == id);
    } catch (e) {
      return null;
    }
  }
}
