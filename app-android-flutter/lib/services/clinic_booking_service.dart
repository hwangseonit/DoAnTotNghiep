import 'dart:convert';

import 'package:http/http.dart' as http;

import '../utils/clinic_booking_rules.dart';
import 'api_endpoints.dart';
import 'auth_service.dart';
import 'package_booking_service.dart';

/// Kết quả POST đặt lịch: thành công (lịch backend vừa tạo) hoặc lỗi đã phân loại (có thể "chưa rõ đã lưu").
class BookingResult {
  final Map<String, dynamic>? created;
  final BookingError? error;
  bool get ok => error == null;
  const BookingResult.ok(this.created) : error = null;
  const BookingResult.fail(this.error) : created = null;
}

/// MOBILE-SYNC-2: API đặt lịch theo bác sĩ / dịch vụ khám / xét nghiệm lẻ và "Lịch của tôi", cùng hợp đồng web.
/// Không ghi log body, token hay dữ liệu bệnh nhân.
class ClinicBookingService {
  static Future<Map<String, String>> _headers() async {
    final token = await AuthService.getAccessToken();
    return {
      'Content-Type': 'application/json',
      if (token != null && token.isNotEmpty) 'Authorization': 'Bearer $token',
    };
  }

  static dynamic _decode(http.Response r) {
    try {
      return json.decode(utf8.decode(r.bodyBytes));
    } catch (_) {
      return null;
    }
  }

  static ApiResult<T> _fail<T>(http.Response r, String fallback) {
    final b = _decode(r);
    final msg = b is Map && b['message'] is String ? b['message'] as String : null;
    final code = b is Map && b['data'] is String ? b['data'] as String : null;
    if (r.statusCode == 401) return ApiResult.fail('Bạn cần đăng nhập để thực hiện thao tác này.', status: 401, code: code);
    return ApiResult.fail(msg ?? fallback, status: r.statusCode, code: code);
  }

  static const _network = 'Không kết nối được máy chủ. Vui lòng kiểm tra mạng và thử lại.';

  static List<Map<String, dynamic>> _list(dynamic body) =>
      (body is List ? body : (body is Map && body['data'] is List ? body['data'] as List : const []))
          .whereType<Map>()
          .map((e) => Map<String, dynamic>.from(e))
          .toList();

  /// GET /api/departments/{id}/doctors — bác sĩ của khoa (web getDoctorsByDepartment; trả mảng trực tiếp).
  static Future<ApiResult<List<Map<String, dynamic>>>> getDoctorsByDepartment(int departmentId) async {
    try {
      final r = await http.get(Uri.parse('${ApiEndpoints.fullBaseUrl}/departments/$departmentId/doctors'), headers: await _headers());
      if (r.statusCode != 200) return _fail(r, 'Không thể tải danh sách bác sĩ');
      return ApiResult.ok(_list(_decode(r)));
    } catch (_) {
      return const ApiResult.fail(_network);
    }
  }

  /// GET /api/schedules/available?startDate=&endDate=&doctorId= — nguồn giờ DUY NHẤT của nhánh bác sĩ.
  static Future<ApiResult<DayResult>> getDoctorDay(int doctorId, String date) async {
    try {
      final uri = Uri.parse('${ApiEndpoints.fullBaseUrl}/schedules/available')
          .replace(queryParameters: {'startDate': date, 'endDate': date, 'doctorId': '$doctorId'});
      final r = await http.get(uri, headers: await _headers());
      if (r.statusCode != 200) return _fail(r, 'Không tải được lịch khám của bác sĩ.');
      final d = extractDoctorDay(_decode(r), date: date, doctorId: doctorId);
      if (!d.ok) return ApiResult.fail(d.reason);
      return ApiResult.ok(d);
    } catch (_) {
      return const ApiResult.fail(_network);
    }
  }

  /// GET /api/specialty-services — danh mục khám theo dịch vụ + xét nghiệm lẻ (kèm salesOpen).
  static Future<ApiResult<List<Map<String, dynamic>>>> getSpecialtyServices() async {
    try {
      final r = await http.get(Uri.parse('${ApiEndpoints.fullBaseUrl}/specialty-services'), headers: await _headers());
      if (r.statusCode != 200) return _fail(r, 'Không thể tải danh sách dịch vụ');
      return ApiResult.ok(catalogItems(_decode(r)));
    } catch (_) {
      return const ApiResult.fail(_network);
    }
  }

  /// GET /api/appointments/service-availability?serviceId=&date= — giá dự kiến + giờ đến tiếp nhận còn chỗ.
  static Future<ApiResult<DayResult>> getServiceDay(int serviceId, String date) async {
    try {
      final uri = Uri.parse(ApiEndpoints.serviceAvailability).replace(queryParameters: {'serviceId': '$serviceId', 'date': date});
      final r = await http.get(uri, headers: await _headers());
      if (r.statusCode != 200) {
        final f = _fail<DayResult>(r, 'Không tải được giờ tiếp nhận của dịch vụ.');
        final code = f.code;
        if (code == 'APPT_409_SERVICE_NOT_ON_SALE' || code == 'APPT_409_PACKAGE_NOT_ON_SALE') {
          return ApiResult.fail('Dịch vụ này đang tạm ngừng nhận đặt lịch trực tuyến. Vui lòng chọn dịch vụ khác hoặc đặt khám với bác sĩ.',
              status: f.status, code: code);
        }
        if (code == 'APPT_400_SERVICE' || code == 'EXAM_FEE_400' || code == 'HP_500_PKG') {
          return ApiResult.fail('Dịch vụ này hiện không nhận đặt lịch. Vui lòng chọn dịch vụ khác.', status: f.status, code: code);
        }
        return ApiResult.fail('Không tải được giờ tiếp nhận của dịch vụ.', status: f.status, code: code);
      }
      final d = extractServiceDay(_decode(r), serviceId: serviceId, date: date);
      if (!d.ok) return ApiResult.fail(d.reason);
      return ApiResult.ok(d);
    } catch (_) {
      return const ApiResult.fail(_network);
    }
  }

  /// POST /api/appointments với payload đã dựng sẵn (doctorBookingPayload / serviceBookingPayload). Không tự gửi lại.
  static Future<BookingResult> book(Map<String, dynamic> payload, Map<String, (BookingAction, String)> actions) async {
    http.Response r;
    try {
      r = await http.post(Uri.parse(ApiEndpoints.bookAppointment), headers: await _headers(), body: json.encode(payload));
    } catch (_) {
      return BookingResult.fail(classifyBookingError(network: true, actions: actions));
    }
    final b = _decode(r);
    if (r.statusCode == 200 || r.statusCode == 201) {
      if (b is Map && b['data'] is Map) return BookingResult.ok(Map<String, dynamic>.from(b['data'] as Map));
      // thành công nhưng không đọc được lịch: không coi là lỗi gửi lại; báo "chưa rõ" để người dùng kiểm tra
      return BookingResult.fail(classifyBookingError(network: true, actions: actions));
    }
    if (b == null) return BookingResult.fail(classifyBookingError(network: true, actions: actions));
    return BookingResult.fail(classifyBookingError(
      status: r.statusCode,
      code: b is Map && b['data'] is String ? b['data'] as String : null,
      message: b is Map && b['message'] is String ? b['message'] as String : null,
      actions: actions,
    ));
  }

  /// GET /api/appointments/me — lịch của hồ sơ chính (Page: data.content).
  static Future<ApiResult<List<Map<String, dynamic>>>> getMyAppointments() async {
    try {
      final uri = Uri.parse(ApiEndpoints.getMyAppointments).replace(queryParameters: {'page': '1', 'limit': '100'});
      final r = await http.get(uri, headers: await _headers());
      if (r.statusCode != 200) return _fail(r, 'Không tải được lịch hẹn');
      final b = _decode(r);
      final data = b is Map ? b['data'] : null;
      return ApiResult.ok(_list(data is Map && data['content'] is List ? data['content'] : data));
    } catch (_) {
      return const ApiResult.fail(_network);
    }
  }
}
