import 'package:flutter/material.dart';

/// MOBILE-IMAGES: ảnh chụp thật cho dịch vụ / xét nghiệm / gói khám / chuyên khoa. Mỗi mục MỘT ảnh riêng (không dùng chung giữa
/// các mục); cùng một mục dùng ảnh của chính nó ở danh sách và trang chi tiết. Nguồn và giấy phép: IMAGE_CREDITS.md.
/// Ảnh 4:3 (960x720) cho thẻ; banner 2:1 (1080x540).
const String _s = 'assets/images/services/';
const String _d = 'assets/images/departments/';

/// Theo MÃ dịch vụ của backend (ổn định, không theo thứ tự thẻ) — cùng cách web bệnh nhân (servicePhotos.js).
const Map<String, String> servicePhotoByCode = {
  'GOI_KHAM_NHANH': '${_s}GOI_KHAM_NHANH.jpg',
  'GOI_KSK_CB': '${_s}GOI_KSK_CB.jpg',
  'GOI_KSK_TQ': '${_s}GOI_KSK_TQ.jpg',
  'GOI_THAN_HUYET_HOC': '${_s}GOI_THAN_HUYET_HOC.jpg',
  'GOI_TIEU_DUONG': '${_s}GOI_TIEU_DUONG.jpg',
  'GOI_TU_VAN_DINH_DUONG': '${_s}GOI_TU_VAN_DINH_DUONG.jpg',
  'KHAM_DINH_DUONG': '${_s}KHAM_DINH_DUONG.jpg',
  'PKLT-DV-01': '${_s}PKLT-DV-01.jpg',
  'PKLT-MW-DV01': '${_s}PKLT-MW-DV01.jpg',
  'PKLT-MW-XN01': '${_s}PKLT-MW-XN01.jpg',
  'XN_MAU_TQ': '${_s}XN_MAU_TQ.jpg',
  'XN_CREATININ': '${_s}XN_CREATININ.jpg',
};

/// Ảnh theo mã dịch vụ; null nếu chưa có (nơi gọi hiện khung trung tính, không mượn ảnh của mục khác).
String? servicePhotoOf(String? code) => code == null ? null : servicePhotoByCode[code];

/// Ảnh chuyên khoa theo tên khoa (4 khoa của hệ thống); null nếu chưa có.
String? departmentPhotoOf(String? name) {
  final n = (name ?? '').toLowerCase();
  if (n.contains('xét nghiệm')) return '${_d}xet-nghiem.jpg';
  if (n.contains('nội')) return '${_d}noi-tong-quat.jpg';
  if (n.contains('tổng quát')) return '${_d}kham-tong-quat.jpg';
  if (n.contains('khám bệnh')) return '${_d}kham-benh.jpg';
  return null;
}

const String bannerBookingPhoto = 'assets/images/home/banner-dat-lich.jpg';
const String bannerResultsPhoto = 'assets/images/home/banner-ket-qua.jpg';
const String homeHeroPhoto = 'assets/images/home/app-hero.jpg';
const String newsBookingPhoto = 'assets/images/news/dat-lich-truc-tuyen.jpg';
const String newsPreparePhoto = 'assets/images/news/chuan-bi-truoc-khi-kham.jpg';
const String newsDigestivePhoto = 'assets/images/news/cham-soc-tieu-hoa.jpg';

/// Khung ảnh 4:3 thống nhất cho thẻ. [path] null hoặc không tải được → khung xám nhạt có biểu tượng (không mượn ảnh khác).
class ClinicPhoto extends StatelessWidget {
  final String? path;
  final double? width;
  final double? height;
  final double radius;
  final IconData fallbackIcon;
  final Color fallbackColor;

  const ClinicPhoto({super.key, required this.path, this.width, this.height, this.radius = 12, this.fallbackIcon = Icons.local_hospital, this.fallbackColor = Colors.black26});

  @override
  Widget build(BuildContext context) {
    final placeholder = Container(color: const Color(0xFFEFF3F1), child: Center(child: Icon(fallbackIcon, size: 32, color: fallbackColor)));
    final p = path;
    return ClipRRect(
      borderRadius: BorderRadius.circular(radius),
      child: SizedBox(
        width: width,
        height: height,
        child: p == null ? placeholder : Image.asset(p, fit: BoxFit.cover, errorBuilder: (_, __, ___) => placeholder),
      ),
    );
  }
}
