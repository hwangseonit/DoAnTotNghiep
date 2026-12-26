class NewsModel {
  final String id;
  final String title;
  final String category;
  final String thumbnail;
  final String date;
  final String content;
  final String? author;

  NewsModel({
    required this.id,
    required this.title,
    required this.category,
    required this.thumbnail,
    required this.date,
    required this.content,
    this.author,
  });

  factory NewsModel.fromJson(Map<String, dynamic> json) {
    return NewsModel(
      id: json['id'].toString(),
      title: json['title'] ?? '',
      category: json['category'] ?? '',
      thumbnail: json['thumbnail'] ?? '',
      date: json['date'] ?? '',
      content: json['content'] ?? '',
      author: json['author'],
    );
  }

  // Helper để check category
  bool isAboutClinic() => category == 'about_clinic';
  bool isDiagnosticImaging() => category == 'diagnostic_imaging';
  bool isPrevention() => category == 'prevention';

  // MOBILE-SYNC-3: tin mẫu TRUNG TÍNH của Phòng Khám Đa Khoa Thông Minh (thay các bài sao chép từ một cơ sở y tế khác,
  // có logo/khuyến mãi/ảnh tải từ trang ngoài). Không nêu giá, ưu đãi hay hotline; ảnh dùng tài nguyên trong ứng dụng.
  static List<NewsModel> getMockNews() {
    return [
      NewsModel(
        id: '1',
        title: 'Đặt lịch khám trực tuyến tại Phòng Khám Đa Khoa Thông Minh',
        category: 'about_clinic',
        thumbnail: 'assets/images/news/dat-lich-truc-tuyen.jpg',
        date: '17/11/2026',
        author: 'Phòng Khám Đa Khoa Thông Minh',
        content: '''Bạn có thể đặt lịch khám ngay trên ứng dụng:

• Khám chuyên khoa: chọn chuyên khoa, bác sĩ, ngày và giờ còn trống.
• Khám theo dịch vụ và xét nghiệm: chọn dịch vụ đang nhận đặt lịch trực tuyến và giờ đến.
• Gói khám: chọn gói, ngày và giờ còn chỗ.

Giờ trống, giá và trạng thái nhận đặt lịch được cập nhật trực tiếp từ hệ thống của phòng khám. Lịch đã đặt xem tại mục "Lịch hẹn".''',
      ),
      NewsModel(
        id: '2',
        title: 'Chuẩn bị trước khi đi khám và làm xét nghiệm',
        category: 'diagnostic_imaging',
        thumbnail: 'assets/images/news/chuan-bi-truoc-khi-kham.jpg',
        date: '17/11/2026',
        author: 'Phòng Khám Đa Khoa Thông Minh',
        content: '''Để buổi khám diễn ra thuận lợi:

• Đến quầy tiếp nhận đúng ngày và giờ đã đặt.
• Mang theo giấy tờ tùy thân và kết quả khám, đơn thuốc cũ (nếu có).
• Với một số xét nghiệm máu, bác sĩ có thể yêu cầu nhịn ăn trước khi lấy mẫu; hãy làm theo hướng dẫn được cung cấp.
• Kết quả xét nghiệm và đơn thuốc được cập nhật trong mục hồ sơ khám trên ứng dụng khi phòng khám hoàn tất.''',
      ),
      NewsModel(
        id: '3',
        title: 'Chăm sóc hệ tiêu hóa mỗi ngày',
        category: 'prevention',
        thumbnail: 'assets/images/news/cham-soc-tieu-hoa.jpg',
        date: '17/11/2026',
        author: 'Phòng Khám Đa Khoa Thông Minh',
        content: '''Một số thói quen giúp hệ tiêu hóa khỏe mạnh:

• Ăn uống đủ bữa, đủ chất xơ từ rau, trái cây và ngũ cốc nguyên hạt.
• Uống đủ nước, hạn chế rượu bia và đồ ăn quá cay, nhiều dầu mỡ.
• Vận động đều đặn và ngủ đủ giấc.
• Đi khám khi có dấu hiệu đau bụng kéo dài, rối loạn tiêu hóa, đi ngoài ra máu hoặc sụt cân không rõ nguyên nhân.

Thông tin chỉ mang tính tham khảo, không thay cho tư vấn của bác sĩ.''',
      ),
    ];
  }

  // Lấy news theo category
  static List<NewsModel> getNewsByCategory(String category) {
    return getMockNews().where((news) => news.category == category).toList();
  }
}
