class BannerModel {
  final String id;
  final String imageUrl;
  final String title;
  final String? description;
  final String? link;

  BannerModel({
    required this.id,
    required this.imageUrl,
    required this.title,
    this.description,
    this.link,
  });

  factory BannerModel.fromJson(Map<String, dynamic> json) {
    return BannerModel(
      id: json['id'].toString(),
      imageUrl: json['imageUrl'] ?? '',
      title: json['title'] ?? '',
      description: json['description'],
      link: json['link'],
    );
  }

  // MOBILE-SYNC-3: banner mẫu trung tính của Phòng Khám Đa Khoa Thông Minh (bỏ banner khuyến mãi/ảnh của cơ sở y tế khác, không tải ảnh ngoài)
  static List<BannerModel> getMockBanners() {
    return [
      BannerModel(
        id: '1',
        imageUrl: 'assets/images/home/banner-dat-lich.jpg',
        title: 'PHÒNG KHÁM ĐA KHOA THÔNG MINH',
        description: 'Đặt lịch khám chuyên khoa, dịch vụ, xét nghiệm và gói khám ngay trên ứng dụng',
      ),
      BannerModel(
        id: '2',
        imageUrl: 'assets/images/home/banner-ket-qua.jpg',
        title: 'XEM KẾT QUẢ KHÁM TRÊN ỨNG DỤNG',
        description: 'Hồ sơ, kết quả xét nghiệm và đơn thuốc cập nhật từ phòng khám',
      ),
    ];
  }
}
