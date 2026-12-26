import 'dart:convert';
import 'package:http/http.dart' as http;
import 'package:shared_preferences/shared_preferences.dart';
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'package:get/get.dart';
import '../controllers/schedule_screen_controller.dart';
import '../utils/auth_rules.dart';
import 'stomp_hub.dart';

class AuthService {
  // SharedPreferences keys
  static const String _accessTokenKey = 'access_token';
  static const String _userDataKey = 'user_data';
  static const String _isLoggedInKey = 'is_logged_in';
  
  // Memory cache for faster access
  static String? _cachedAccessToken;
  static Map<String, dynamic>? _cachedUserData;
  static bool? _cachedIsLoggedIn;

  // MOBILE-SYNC-3: xin mã OTP ĐĂNG NHẬP (POST /auth/send-otp {to}). Thành công = có `challengeId` (web requestOtp);
  // 'challenge' là OtpChallenge của lần xin mã này — lần gửi lại thay hẳn challenge cũ. 429 → 'retryAfterSeconds'.
  static Future<Map<String, dynamic>> sendOtp(String phoneNumber) async {
    final processedPhone = normalizePhoneNumber(phoneNumber);
    try {
      final response = await http
          .post(
            Uri.parse(ApiEndpoints.sendOtp),
            headers: {ApiConstants.contentType: ApiConstants.applicationJson},
            body: json.encode({'to': processedPhone}),
          )
          .timeout(const Duration(seconds: 30));
      if (response.statusCode == ApiConstants.success || response.statusCode == ApiConstants.created) {
        dynamic body;
        try {
          body = json.decode(utf8.decode(response.bodyBytes));
        } catch (_) {
          body = null;
        }
        final challenge = parseOtpChallenge(processedPhone, body);
        if (challenge == null) {
          return {
            'success': false,
            'message': 'Không nhận được mã phiên OTP từ máy chủ. Vui lòng thử lại.',
            'normalizedPhone': processedPhone,
          };
        }
        return {
          'success': true,
          'message': 'Nếu số điện thoại đã đăng ký, mã OTP đã được gửi đến số này.',
          'challenge': challenge,
          'normalizedPhone': processedPhone,
        };
      }
      final err = parseApiError(response.statusCode, utf8.decode(response.bodyBytes),
          headers: response.headers, fallback: 'Gửi OTP thất bại. Vui lòng thử lại.');
      return {
        'success': false,
        'message': err.message,
        'code': err.code,
        'status': err.status,
        'retryAfterSeconds': err.retryAfterSeconds,
        'normalizedPhone': processedPhone,
      };
    } catch (_) {
      return {'success': false, 'message': networkErrorMessage, 'normalizedPhone': processedPhone};
    }
  }

  // MOBILE-SYNC-3: xin mã OTP ĐĂNG KÝ (POST /auth/register-otp {to}) — web sendRegisterOTP. SĐT đã có tài khoản → Java báo lỗi.
  static Future<Map<String, dynamic>> sendRegisterOtp(String phoneNumber) async {
    final processedPhone = normalizePhoneNumber(phoneNumber);
    try {
      final response = await http.post(
        Uri.parse(ApiEndpoints.sendRegisterOtp),
        headers: {ApiConstants.contentType: ApiConstants.applicationJson},
        body: json.encode({'to': processedPhone}),
      );
      if (response.statusCode == ApiConstants.success || response.statusCode == ApiConstants.created) {
        return {'success': true, 'message': 'Mã OTP đã được gửi đến số điện thoại của bạn', 'normalizedPhone': processedPhone};
      }
      final err = parseApiError(response.statusCode, utf8.decode(response.bodyBytes),
          headers: response.headers, fallback: 'Gửi OTP thất bại. Vui lòng thử lại.');
      return {'success': false, 'message': err.message, 'code': err.code, 'status': err.status, 'normalizedPhone': processedPhone};
    } catch (_) {
      return {'success': false, 'message': networkErrorMessage, 'normalizedPhone': processedPhone};
    }
  }

  // MOBILE-SYNC-3: xác thực OTP ĐĂNG KÝ (POST /auth/verify-otp {phone, otp}) — web verifyOTP; đúng khi `data` == true.
  static Future<Map<String, dynamic>> verifyRegisterOtp(String phoneNumber, String otp) async {
    final processedPhone = normalizePhoneNumber(phoneNumber);
    if (!otpCodePattern.hasMatch(otp)) {
      return {'success': false, 'message': 'Mã OTP gồm đúng 6 chữ số.'};
    }
    try {
      final response = await http.post(
        Uri.parse(ApiEndpoints.verifyOtp),
        headers: {ApiConstants.contentType: ApiConstants.applicationJson},
        body: json.encode({'phone': processedPhone, 'otp': int.parse(otp)}),
      );
      if (response.statusCode == ApiConstants.success) {
        dynamic body;
        try {
          body = json.decode(utf8.decode(response.bodyBytes));
        } catch (_) {
          body = null;
        }
        if (body is Map && body['data'] == true) return {'success': true, 'message': 'Xác thực OTP thành công'};
        return {'success': false, 'message': 'Mã OTP không chính xác'};
      }
      final err = parseApiError(response.statusCode, utf8.decode(response.bodyBytes),
          fallback: 'Xác thực OTP thất bại. Vui lòng thử lại.');
      return {'success': false, 'message': err.message, 'code': err.code, 'status': err.status};
    } catch (_) {
      return {'success': false, 'message': networkErrorMessage};
    }
  }

  // Đăng nhập bằng mật khẩu hoặc OTP (POST /auth/login {username, password, type[, challengeId]}).
  // MOBILE-SYNC-3: type OTP BẮT BUỘC challengeId của lần xin mã hiện hành (Java OTP-1, web requestOtpLogin); thiếu → không gửi.
  // Lỗi trả 'code' (vd OTP_400_EXPIRED/OTP_400_LOCKED → challenge hết dùng được) và câu của Java.
  static Future<Map<String, dynamic>> login(String phoneNumber, String password, {String type = "PASSWORD", String? challengeId}) async {
    final processedPhone = normalizePhoneNumber(phoneNumber);
    if (type == 'OTP' && (challengeId == null || challengeId.isEmpty)) {
      return {'success': false, 'message': 'Mã OTP không còn hiệu lực. Vui lòng gửi lại mã OTP.', 'data': null, 'code': 'OTP_CHALLENGE_MISSING'};
    }
    try {
      final response = await http.post(
        Uri.parse(ApiEndpoints.login),
        headers: {ApiConstants.contentType: ApiConstants.applicationJson},
        body: json.encode({
          'username': processedPhone,
          'password': password,
          'type': type,
          if (type == 'OTP') 'challengeId': challengeId,
        }),
      );
      if (response.statusCode == ApiConstants.success) {
        dynamic responseBody;
        try {
          responseBody = json.decode(utf8.decode(response.bodyBytes));
        } catch (_) {
          responseBody = null;
        }
        final rawData = responseBody is Map ? responseBody['data'] : null;
        final Map<String, dynamic> data = rawData is Map ? Map<String, dynamic>.from(rawData) : <String, dynamic>{};
        if (data['accessToken'] == null) {
          return {'success': false, 'message': 'Đăng nhập thất bại: không nhận được phiên đăng nhập.', 'data': null};
        }
        // Ứng dụng chỉ dành cho bệnh nhân
        final userResponse = data['userResponse'];
        if (userResponse is Map && userResponse['role'] != null && userResponse['role'] != 'BENH_NHAN') {
          return {
            'success': false,
            'message': 'Ứng dụng này chỉ dành cho bệnh nhân. Vui lòng sử dụng trang web quản trị.',
            'data': null,
          };
        }
        data['normalizedPhone'] = processedPhone;
        // MOBILE-SYNC-4: phiên mới (kể cả đổi tài khoản không qua đăng xuất) không kế thừa kết nối/đăng ký của phiên cũ
        StompHub.endSession();
        await _saveUserData(data);
        return {'success': true, 'message': 'Đăng nhập thành công', 'data': data};
      }
      final err = parseApiError(response.statusCode, utf8.decode(response.bodyBytes),
          headers: response.headers,
          fallback: type == 'OTP' ? 'Mã OTP không chính xác. Vui lòng thử lại.' : 'Đăng nhập thất bại. Vui lòng kiểm tra lại thông tin.');
      return {'success': false, 'message': err.message, 'code': err.code, 'status': err.status, 'data': null};
    } catch (_) {
      return {'success': false, 'message': networkErrorMessage, 'data': null};
    }
  }

  // Test authentication
  static Future<Map<String, dynamic>> testAuth() async {
    try {
      final token = await getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final response = await http.get(
        Uri.parse(ApiEndpoints.testAuth),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == ApiConstants.success) {
        return {
          'success': true,
          'message': 'Token hợp lệ',
          'data': json.decode(response.body),
        };
      } else {
        // Token might be expired, clear user data
        await _clearUserData();
        return {
          'success': false,
          'message': 'Token không hợp lệ hoặc hết hạn',
          'data': null,
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': null,
      };
    }
  }

  // MOBILE-SYNC-3: đăng xuất = xóa phiên TRÊN MÁY (Java không có API đăng xuất; JWT không thu hồi được ở server):
  // xóa token/refresh/user/cờ đăng nhập/cờ chat trong SharedPreferences và bộ nhớ, ngắt kết nối STOMP/WebSocket đang mở
  // bằng phiên cũ, bỏ controller GetX của màn Lịch. Lỗi ở bước nào cũng không chặn các bước còn lại.
  static Future<void> logout() async {
    _cachedAccessToken = null;
    _cachedUserData = null;
    _cachedIsLoggedIn = false;
    // MOBILE-SYNC-4: kết thúc phiên STOMP dùng chung (chat + thanh toán): đóng socket, xóa mọi đăng ký và hàng chờ.
    try {
      StompHub.endSession();
    } catch (_) {}
    try {
      if (Get.isRegistered<ScheduleScreenController>()) {
        Get.delete<ScheduleScreenController>(force: true);
      }
    } catch (_) {}
    await _clearUserData();
  }

  // Save user data to SharedPreferences
  static Future<void> _saveUserData(Map<String, dynamic> data) async {
    
    // Save access token - Backend returns "accessToken" (camelCase)
    String? token;
    if (data.containsKey('accessToken')) {
      token = data['accessToken'];
    } else if (data.containsKey('access_token')) {
      token = data['access_token'];
    } else if (data.containsKey('token')) {
      token = data['token'];
    } else if (data.containsKey('jwt')) {
      token = data['jwt'];
    }
    
    if (token != null) {
      _cachedAccessToken = token.toString();
    } else {
      // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
    }
    
    // Save to cache
    _cachedUserData = data;
    _cachedIsLoggedIn = token != null;
    
    // Persist to SharedPreferences
    try {
      final prefs = await SharedPreferences.getInstance();
      if (token != null) {
        await prefs.setString(_accessTokenKey, token.toString());
      }
      await prefs.setString(_userDataKey, json.encode(data));
      await prefs.setBool(_isLoggedInKey, token != null);
    } catch (e) {
      // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
    }
  }

  // Clear user data from SharedPreferences
  static Future<void> _clearUserData() async {
    
    // Clear cache
    _cachedAccessToken = null;
    _cachedUserData = null;
    _cachedIsLoggedIn = false;
    
    // Clear SharedPreferences
    try {
      final prefs = await SharedPreferences.getInstance();
      // MOBILE-SYNC-3: xóa MỌI khóa phiên (token, refresh, user, cờ đăng nhập, cờ chat)
      for (final k in sessionPreferenceKeys) {
        await prefs.remove(k);
      }
    } catch (e) {
      // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
    }
  }

  // Get access token from SharedPreferences
  static Future<String?> getAccessToken() async {
    // Return cached value if available
    if (_cachedAccessToken != null) {
      return _cachedAccessToken;
    }
    
    // Load from SharedPreferences
    try {
      final prefs = await SharedPreferences.getInstance();
      _cachedAccessToken = prefs.getString(_accessTokenKey);
      if (_cachedAccessToken != null) {
        // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
      }
      return _cachedAccessToken;
    } catch (e) {
      return null;
    }
  }

  /// MOBILE-SYNC-4: id TÀI KHOẢN đang đăng nhập (userResponse.id của Java; dữ liệu cũ có thể lưu ở user/id).
  static Future<int?> getCurrentUserId() async {
    final d = await getUserData();
    final raw = d?['userResponse']?['id'] ?? d?['user']?['id'] ?? d?['id'];
    return raw is int ? raw : int.tryParse(raw?.toString() ?? '');
  }

  // Get user data from SharedPreferences
  static Future<Map<String, dynamic>?> getUserData() async {
    // Return cached value if available
    if (_cachedUserData != null) {
      return _cachedUserData;
    }
    
    // Load from SharedPreferences
    try {
      final prefs = await SharedPreferences.getInstance();
      final userDataString = prefs.getString(_userDataKey);
      if (userDataString != null) {
        _cachedUserData = json.decode(userDataString);
      }
      return _cachedUserData;
    } catch (e) {
      return null;
    }
  }

  // Check if user is logged in from SharedPreferences
  static Future<bool> isLoggedIn() async {
    // Return cached value if available
    if (_cachedIsLoggedIn != null) {
      return _cachedIsLoggedIn!;
    }
    
    // Load from SharedPreferences
    try {
      final prefs = await SharedPreferences.getInstance();
      _cachedIsLoggedIn = prefs.getBool(_isLoggedInKey) ?? false;
      
      // Also verify we have a valid token
      if (_cachedIsLoggedIn == true) {
        final token = await getAccessToken();
        _cachedIsLoggedIn = token != null && token.isNotEmpty;
      }
      
      return _cachedIsLoggedIn!;
    } catch (e) {
      return false;
    }
  }

  // Get phone number from stored user data
  static Future<String?> getPhoneNumber() async {
    final userData = await getUserData();
    if (userData == null) return null;
    if (userData['username'] != null) return userData['username'];
    if (userData['phone'] != null) return userData['phone'];
    if (userData['phoneNumber'] != null) return userData['phoneNumber'];
    if (userData['normalizedPhone'] != null) return userData['normalizedPhone'];
    final userResponse = userData['userResponse'];
    if (userResponse is Map<String, dynamic>) {
      return userResponse['phone'] ?? userResponse['username'];
    }
    return null;
  }

  // Validate phone number format
  static bool isValidPhoneNumber(String phoneNumber) {
    // Remove spaces and dashes
    String cleanPhone = phoneNumber.replaceAll(RegExp(r'[\s-]'), '');
    
    // Vietnam phone number formats:
    // - 0xxxxxxxxx (10-11 digits starting with 0)
    // - +84xxxxxxxxx (12-13 digits starting with +84)
    // - 84xxxxxxxxx (11-12 digits starting with 84)
    
    if (cleanPhone.startsWith('+84')) {
      // +84 format: should be 12-13 digits total
      final regExp = RegExp(r'^\+84[3-9][0-9]{8,9}$');
      return regExp.hasMatch(cleanPhone);
    } else if (cleanPhone.startsWith('84') && !cleanPhone.startsWith('840')) {
      // 84 format without +: should be 11-12 digits total
      final regExp = RegExp(r'^84[3-9][0-9]{8,9}$');
      return regExp.hasMatch(cleanPhone);
    } else {
      // Local format: 0xxxxxxxxx (10-11 digits)
      final regExp = RegExp(r'^0[3-9][0-9]{8,9}$');
      return regExp.hasMatch(cleanPhone);
    }
  }

  // Validate OTP format
  static bool isValidOtp(String otp) {
    // OTP should be exactly 6 digits
    final regExp = RegExp(r'^[0-9]{6}$');
    return regExp.hasMatch(otp.trim());
  }

  // Format phone number for display
  static String formatPhoneNumber(String phoneNumber) {
    String cleanPhone = phoneNumber.replaceAll(RegExp(r'[\s-]'), '');
    
    if (cleanPhone.startsWith('+84')) {
      return cleanPhone;
    } else if (cleanPhone.startsWith('84')) {
      return '+$cleanPhone';
    } else if (cleanPhone.startsWith('0')) {
      return '+84${cleanPhone.substring(1)}';
    } else {
      return '+84$cleanPhone';
    }
  }

  static String normalizePhoneNumber(String phoneNumber) {
    String cleanPhone = phoneNumber.replaceAll(RegExp(r'[\s-]'), '');

    if (cleanPhone.startsWith('+84')) {
      return '0${cleanPhone.substring(3)}';
    } else if (cleanPhone.startsWith('84')) {
      return '0${cleanPhone.substring(2)}';
    } else if (!cleanPhone.startsWith('0')) {
      return '0$cleanPhone';
    }

    return cleanPhone;
  }

  // Get headers with authentication token
  static Future<Map<String, String>> getAuthHeaders() async {
    final token = await getAccessToken();
    return {
      ApiConstants.contentType: ApiConstants.applicationJson,
      if (token != null) ApiConstants.authorization: 'Bearer $token',
    };
  }

  // Get basic headers without authentication
  static Map<String, String> getBasicHeaders() {
    return {
      ApiConstants.contentType: ApiConstants.applicationJson,
    };
  }

  // Đăng ký (POST /auth/register) — Java trả LoginResponse (token + user) như web; lưu phiên khi thành công.
  // MOBILE-SYNC-3: lỗi hiển thị theo phản hồi Java (mảng câu lỗi @Valid, {data: mã, message}, hoặc câu của RuntimeException).
  static Future<Map<String, dynamic>> register(Map<String, dynamic> registerData) async {
    try {
      final response = await http.post(
        Uri.parse(ApiEndpoints.register),
        headers: {ApiConstants.contentType: ApiConstants.applicationJson},
        body: json.encode(registerData),
      );
      if (response.statusCode == ApiConstants.success || response.statusCode == ApiConstants.created) {
        dynamic responseBody;
        try {
          responseBody = json.decode(utf8.decode(response.bodyBytes));
        } catch (_) {
          responseBody = null;
        }
        final data = responseBody is Map && responseBody['data'] is Map ? Map<String, dynamic>.from(responseBody['data']) : null;
        if (data != null && data['accessToken'] != null) {
          // MOBILE-SYNC-4: phiên mới (kể cả đổi tài khoản không qua đăng xuất) không kế thừa kết nối/đăng ký của phiên cũ
        StompHub.endSession();
        await _saveUserData(data);
          return {'success': true, 'message': 'Đăng ký thành công', 'data': data};
        }
        return {'success': false, 'message': 'Đăng ký thất bại: không nhận được phiên đăng nhập.'};
      }
      final err = parseApiError(response.statusCode, utf8.decode(response.bodyBytes), fallback: 'Đăng ký thất bại. Vui lòng thử lại.');
      return {'success': false, 'message': err.message, 'code': err.code, 'status': err.status};
    } catch (_) {
      return {'success': false, 'message': networkErrorMessage};
    }
  }

  // Reset Password - Đổi mật khẩu cho user hiện tại
  static Future<Map<String, dynamic>> resetPassword({
    String? oldPassword,
    required String newPassword,
    required String confirmPassword,
  }) async {
    try {
      final token = await getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
        };
      }

      final requestBody = {
        'password': newPassword,
        'confirmPassword': confirmPassword,
      };
      
      // Thêm oldPassword nếu có
      if (oldPassword != null && oldPassword.isNotEmpty) {
        requestBody['oldPassword'] = oldPassword;
      }

      final response = await http.post(
        Uri.parse(ApiEndpoints.resetPassword),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode(requestBody),
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Đổi mật khẩu thành công',
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Đổi mật khẩu thất bại',
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
      };
    }
  }
}