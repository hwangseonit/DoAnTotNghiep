// MOBILE-SYNC-3: quy tắc thuần cho đăng nhập OTP, đăng ký và đăng xuất — cùng hợp đồng web bệnh nhân
// (phongkham-client-main/src/services/authService.js, components/Auth/Login.jsx, Register.jsx) và Java
// (AuthController, AuthServiceImpl, OtpChallengeService, GlobalExceptionHandler). Không UI, không mạng.
import 'dart:convert';

/// Mã OTP đúng 6 chữ số (web OTP_CODE_PATTERN).
final otpCodePattern = RegExp(r'^\d{6}$');

/// Mã lỗi khiến challenge hiện tại không còn dùng được → phải xin mã mới (web CHALLENGE_GONE_CODES).
const challengeGoneCodes = {'OTP_400_EXPIRED', 'OTP_400_LOCKED'};

/// Challenge của lần xin mã OTP đăng nhập hiện hành (POST /auth/send-otp → data).
class OtpChallenge {
  final String phone;
  final String challengeId;
  final int resendAfterSeconds;
  final int expiresInSeconds;
  const OtpChallenge({required this.phone, required this.challengeId, required this.resendAfterSeconds, required this.expiresInSeconds});
}

int _int(dynamic v, int fallback) => v is int ? v : (v is num ? v.toInt() : (v is String ? int.tryParse(v) ?? fallback : fallback));

/// Đọc `data` của phản hồi send-otp; thiếu `challengeId` (chuỗi, khác rỗng) → null (web: "Không nhận được mã phiên OTP").
OtpChallenge? parseOtpChallenge(String phone, dynamic body) {
  final data = body is Map ? body['data'] : null;
  if (data is! Map) return null;
  final id = data['challengeId'];
  if (id is! String || id.isEmpty) return null;
  return OtpChallenge(
    phone: phone,
    challengeId: id,
    resendAfterSeconds: _int(data['resendAfterSeconds'], 60).clamp(0, 3600),
    expiresInSeconds: _int(data['expiresInSeconds'], 300).clamp(0, 3600),
  );
}

/// Lỗi từ Java đã chuẩn hóa: `code` = `data` khi là chuỗi khác rỗng; `message` = câu của backend (đã là tiếng Việt).
class ApiError {
  final int? status;
  final String? code;
  final String message;
  final int? retryAfterSeconds; // 429: header Retry-After
  const ApiError({this.status, this.code, required this.message, this.retryAfterSeconds});
}

const networkErrorMessage = 'Không kết nối được máy chủ. Vui lòng kiểm tra mạng và thử lại.';

/// Đọc lỗi theo GlobalExceptionHandler:
/// - AppException / OtpRateLimitException: `{data: "<MÃ>", message}` (+ header Retry-After cho 429);
/// - lỗi kiểm dữ liệu @Valid (400): MẢNG các câu lỗi → nối lại;
/// - RuntimeException (500): `{data: "", message: "Số điện thoại đã được đăng ký"...}` → hiện đúng câu của Java.
/// Không đọc được → câu dự phòng theo ngữ cảnh.
ApiError parseApiError(int status, String body, {Map<String, String>? headers, required String fallback}) {
  dynamic decoded;
  try {
    decoded = body.isEmpty ? null : json.decode(body);
  } catch (_) {
    decoded = null;
  }
  final retry = headers == null ? null : int.tryParse(headers['retry-after'] ?? headers['Retry-After'] ?? '');
  if (decoded is List) {
    final msgs = decoded.whereType<String>().where((m) => m.trim().isNotEmpty).toList();
    return ApiError(status: status, message: msgs.isEmpty ? fallback : msgs.join('\n'), retryAfterSeconds: retry);
  }
  if (decoded is Map) {
    final code = decoded['data'] is String && (decoded['data'] as String).isNotEmpty ? decoded['data'] as String : null;
    final msg = decoded['message'] is String && (decoded['message'] as String).trim().isNotEmpty ? decoded['message'] as String : null;
    return ApiError(status: status, code: code, message: msg?.trim() ?? fallback, retryAfterSeconds: retry);
  }
  return ApiError(status: status, message: fallback, retryAfterSeconds: retry);
}

/// Mọi khóa phiên lưu trên máy (SharedPreferences) phải xóa khi đăng xuất.
const sessionPreferenceKeys = [
  'access_token',
  'refresh_token',
  'user_data',
  'is_logged_in',
  'has_new_chat_badge',
  'is_chat_open',
];

/// Thân POST /auth/register đúng các trường RegisterRequest (web Register.jsx). Mật khẩu KHÔNG cắt khoảng trắng (như web).
Map<String, dynamic> registerPayload({
  required String phone,
  required String email,
  required String name,
  required String birth, // yyyy-MM-dd
  required String gender, // NAM | NU | KHAC
  required String password,
  required String confirmPassword,
}) =>
    {
      'phone': phone,
      'email': email.trim(),
      'name': name.trim(),
      'birth': birth,
      'gender': gender,
      'password': password,
      'confirmPassword': confirmPassword,
    };
