# 📱 TuMed - Mobile App cho Bệnh Nhân

> **Ứng dụng quản lý sức khỏe và đặt lịch khám bệnh dành riêng cho bệnh nhân**

[![Flutter](https://img.shields.io/badge/Flutter-3.8+-02569B?logo=flutter)](https://flutter.dev)
[![Dart](https://img.shields.io/badge/Dart-3.0+-0175C2?logo=dart)](https://dart.dev)
[![License](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

---

## 🎯 Mục đích

Mobile app **chỉ dành cho bệnh nhân** (`role: BENH_NHAN`), cung cấp các tính năng:

- ✅ Đăng nhập qua OTP (SMS)
- ✅ Đặt lịch khám bệnh
- ✅ Xem lịch sử khám
- ✅ Xem kết quả xét nghiệm
- ✅ Quản lý hồ sơ sức khỏe
- ✅ Nhận thông báo

### ⚠️ Lưu ý quan trọng

**Ứng dụng này KHÔNG dành cho:**
- ❌ Bác sĩ (`BAC_SI`) → Sử dụng Web Admin
- ❌ Lễ tân (`LE_TAN`) → Sử dụng Web Admin
- ❌ Quản trị viên (`ADMIN`) → Sử dụng Web Admin

Nếu bạn là nhân viên y tế, vui lòng truy cập: **[http://localhost:3000](http://localhost:3000)**

---

## 🚀 Quick Start

### Prerequisites

```bash
Flutter SDK: >=3.8.1
Dart SDK: >=3.0.0
```

### Installation

```bash
# 1. Clone repository
git clone [repository-url]
cd DATN_Mobile

# 2. Install dependencies
flutter pub get

# 3. Run app
flutter run
```

### Backend Configuration

Đảm bảo backend đang chạy:

```bash
cd WebPhongKham/phongkham-be
./mvnw spring-boot:run
```

Backend sẽ chạy tại: `http://localhost:8080`

---

## 📱 Tính năng

### 1. **Authentication**
- Đăng nhập bằng số điện thoại
- Xác thực OTP qua SMS
- Auto-login với SharedPreferences
- Logout an toàn

### 2. **Profile Management**
- Xem thông tin cá nhân
- Cập nhật thông tin
- Quản lý ảnh đại diện
- Xem lịch sử hoạt động

### 3. **Appointment Booking** (Coming Soon)
- Đặt lịch khám
- Chọn bác sĩ
- Chọn khung giờ
- Xác nhận lịch hẹn

### 4. **Medical Records** (Coming Soon)
- Xem lịch sử khám bệnh
- Xem đơn thuốc
- Xem kết quả xét nghiệm
- Tải kết quả PDF

---

## 🔧 Configuration

### API Endpoints

Cấu hình trong `lib/services/api_endpoints.dart`:

```dart
// Development - Android Emulator
static const String baseUrl = 'http://10.0.2.2:8080';

// Development - iOS Simulator
// static const String baseUrl = 'http://localhost:8080';

// Development - Real Device (thay YOUR_IP)
// static const String baseUrl = 'http://192.168.1.100:8080';

// Production
// static const String baseUrl = 'https://api.tumed.vn';
```

---

## 📂 Project Structure

```
lib/
├── main.dart                    # Entry point
├── services/                    # API services
│   ├── auth_service.dart       # Authentication
│   ├── user_service.dart       # User management
│   ├── patient_service.dart    # Patient records
│   ├── api_endpoints.dart      # API URLs
│   └── api_constants.dart      # Constants
├── screens/                     # UI screens
│   ├── auth/                   # Login screens
│   │   ├── phone_auth_screen.dart
│   │   └── otp_verification_screen.dart
│   └── main/                   # Main screens
│       ├── home_screen.dart
│       ├── profile_screen.dart
│       ├── schedule_screen.dart
│       └── main_navigation_screen.dart
└── utils/                      # Utilities
    └── app_colors.dart         # Color constants
```

---

## 🔐 Security

### Role-Based Access Control

```dart
// Kiểm tra role khi login
if (role != 'BENH_NHAN') {
  return {
    'success': false,
    'message': 'Ứng dụng này chỉ dành cho bệnh nhân.',
  };
}
```

### Token Management

- JWT token lưu trong `SharedPreferences`
- Auto-refresh token khi hết hạn (Coming Soon)
- Secure storage cho sensitive data

---

## 🧪 Testing

### Manual Testing

```bash
# Run app in debug mode
flutter run

# Test flow:
1. Nhập SĐT → Gửi OTP
2. Nhập OTP → Đăng nhập
3. Navigate các screens
4. Logout → Kiểm tra clear session
5. Restart app → Kiểm tra auto-login
```

### Test Accounts

**Bệnh nhân (Mobile):**
```
Phone: 0123456789
Role: BENH_NHAN
✅ Có thể đăng nhập mobile
```

**Bác sĩ (Web Only):**
```
Phone: 0987654321
Role: BAC_SI
❌ Không thể đăng nhập mobile
→ Hiển thị: "Ứng dụng này chỉ dành cho bệnh nhân"
```

---

## 📖 Documentation

- [API Integration Guide](API_INTEGRATION_SUMMARY.md)
- [Backend Documentation](../WebPhongKham/phongkham-be/README.md)

---

## 🐛 Troubleshooting

### "Unable to connect to backend"

**Giải pháp:**
```bash
# 1. Check backend is running
curl http://localhost:8080/api/auth/send-otp

# 2. Update baseUrl in api_endpoints.dart
# Android Emulator: http://10.0.2.2:8080
# iOS Simulator: http://localhost:8080
# Real Device: http://YOUR_PC_IP:8080
```

### "Ứng dụng này chỉ dành cho bệnh nhân"

**Nguyên nhân:** Đang dùng tài khoản bác sĩ/lễ tân/admin

**Giải pháp:**
- Sử dụng tài khoản có `role = 'BENH_NHAN'`
- Nhân viên y tế dùng Web Portal: http://localhost:3000

---

## 🤝 Contributing

1. Fork the project
2. Create your feature branch (`git checkout -b feature/AmazingFeature`)
3. Commit your changes (`git commit -m 'Add some AmazingFeature'`)
4. Push to the branch (`git push origin feature/AmazingFeature`)
5. Open a Pull Request

---

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

---

## 👥 Team

- **Developer:** [Your Name]
- **Project:** Đồ án tốt nghiệp 2024

---

## 📞 Support

Nếu gặp vấn đề, vui lòng:
1. Check [API Integration Guide](API_INTEGRATION_SUMMARY.md)
2. Check [Issues](../../issues)
3. Contact: support@tumed.vn

---

**Made with ❤️ for patients | Dành cho bệnh nhân**
