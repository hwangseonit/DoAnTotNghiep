class ServiceModel {
  final int id;
  final String code;
  final String name;
  final double price;
  final String? description;
  final String? roomNumber;
  final String? roomName;
  final String type; // XET_NGHIEM, KHAM_BENH, CHAN_DOAN_HINH_ANH, etc.

  ServiceModel({
    required this.id,
    required this.code,
    required this.name,
    required this.price,
    this.description,
    this.roomNumber,
    this.roomName,
    required this.type,
  });

  factory ServiceModel.fromJson(Map<String, dynamic> json) {
    // Helper function to safely parse int
    int _parseInt(dynamic value) {
      if (value == null) return 0;
      if (value is int) return value;
      if (value is String) return int.tryParse(value) ?? 0;
      if (value is double) return value.toInt();
      return 0;
    }

    // Helper function to safely parse double
    double _parseDouble(dynamic value) {
      if (value == null) return 0.0;
      if (value is double) return value;
      if (value is int) return value.toDouble();
      if (value is String) return double.tryParse(value) ?? 0.0;
      return 0.0;
    }

    // Helper function to safely parse String
    String _parseString(dynamic value, String defaultValue) {
      if (value == null) return defaultValue;
      return value.toString();
    }

    return ServiceModel(
      id: _parseInt(json['id']),
      code: _parseString(json['code'], ''),
      name: _parseString(json['name'], 'Unnamed Service'),
      price: _parseDouble(json['price']),
      description: json['description']?.toString(),
      roomNumber: json['roomNumber']?.toString(),
      roomName: json['roomName']?.toString(),
      type: _parseString(json['type'], 'OTHER'),
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'code': code,
      'name': name,
      'price': price,
      'description': description,
      'roomNumber': roomNumber,
      'roomName': roomName,
      'type': type,
    };
  }

  // Helper method to get category from type
  String getCategory() {
    switch (type) {
      case 'XET_NGHIEM':
        return 'Xét nghiệm';
      case 'KHAM_BENH':
        return 'Khám bệnh';
      case 'CHAN_DOAN_HINH_ANH':
        return 'Chẩn đoán hình ảnh';
      case 'PHAU_THUAT':
        return 'Phẫu thuật';
      case 'DIEU_TRI':
        return 'Điều trị';
      case 'TRE_EM':
        return 'Dành cho trẻ em';
      case 'PHU_NU':
        return 'Sức khỏe phụ nữ';
      case 'TIM_MACH':
        return 'Tim mạch';
      case 'TIEU_HOA':
        return 'Tiêu hóa';
      default:
        return 'Khác';
    }
  }

  // Helper method to get duration based on type
  String getDuration() {
    switch (type) {
      case 'XET_NGHIEM':
        return '30-60 phút';
      case 'KHAM_BENH':
        return '15-30 phút';
      case 'CHAN_DOAN_HINH_ANH':
        return '30 phút';
      case 'PHAU_THUAT':
        return '1-3 giờ';
      case 'DIEU_TRI':
        return '30-60 phút';
      case 'TRE_EM':
        return '20-30 phút';
      case 'PHU_NU':
        return '30-45 phút';
      case 'TIM_MACH':
        return '30-60 phút';
      case 'TIEU_HOA':
        return '30-90 phút';
      default:
        return 'Liên hệ';
    }
  }

  // Helper method to generate rating (mock data)
  double getRating() {
    return 4.5 + (id % 6) * 0.1; // Generate ratings between 4.5-5.0
  }

  // Helper method to generate bookings (mock data)
  int getBookings() {
    return 50 + (id % 500); // Generate bookings between 50-550
  }
}
