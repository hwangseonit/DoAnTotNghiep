import 'dart:convert';

import 'package:http/http.dart' as http;

import '../utils/package_booking_rules.dart';
import 'api_endpoints.dart';
import 'auth_service.dart';

/// Kết quả gọi API đã chuẩn hóa. KHÔNG chứa token; `error` là câu tiếng Việt cho người dùng, `code` là mã lỗi backend.
class ApiResult<T> {
  final T? data;
  final int? status;
  final String? code;
  final String? error;
  bool get ok => error == null;
  const ApiResult.ok(this.data, [this.status])
      : code = null,
        error = null;
  const ApiResult.fail(this.error, {this.status, this.code}) : data = null;
}

/// MOBILE-SYNC-1: API của luồng đặt gói khám, cùng hợp đồng với web /goi-kham.
/// Không ghi log body, token hay dữ liệu bệnh nhân.
class PackageBookingService {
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

  static ApiResult<T> _failure<T>(http.Response r) {
    final body = _decode(r);
    final code = body is Map && body['data'] is String ? body['data'] as String : null;
    final message = body is Map && body['message'] is String ? body['message'] as String : null;
    return ApiResult.fail(explainPackageError(status: r.statusCode, code: code, message: message),
        status: r.statusCode, code: code);
  }

  static List<dynamic> _list(dynamic body) {
    if (body is List) return body;
    if (body is Map && body['data'] is List) return body['data'] as List;
    return const [];
  }

  /// GET /api/packages — danh mục gói (kèm salesOpen, giá hiện hành).
  static Future<ApiResult<List<Map<String, dynamic>>>> getPackages() async {
    try {
      final r = await http.get(Uri.parse(ApiEndpoints.packages), headers: await _headers());
      if (r.statusCode != 200) return _failure(r);
      return ApiResult.ok(_list(_decode(r)).whereType<Map>().map((e) => Map<String, dynamic>.from(e)).toList());
    } catch (_) {
      return ApiResult.fail(explainPackageError(network: true));
    }
  }

  /// GET /api/appointments/service-availability?serviceId=&date= — nguồn giờ DUY NHẤT.
  static Future<ApiResult<AvailabilityResult>> getAvailability(int packageId, String date) async {
    try {
      final uri = Uri.parse(ApiEndpoints.serviceAvailability)
          .replace(queryParameters: {'serviceId': '$packageId', 'date': date});
      final r = await http.get(uri, headers: await _headers());
      if (r.statusCode != 200) return _failure(r);
      final parsed = parsePackageAvailability(_decode(r), serviceId: packageId, date: date);
      if (!parsed.ok) return ApiResult.fail(parsed.reason);
      return ApiResult.ok(parsed);
    } catch (_) {
      return ApiResult.fail(explainPackageError(network: true));
    }
  }

  /// POST /api/appointments — body đúng 5 trường. Không gọi PUT /appointments/confirm (lịch tạo ra đã DA_XAC_NHAN).
  static Future<ApiResult<Map<String, dynamic>>> book({
    required int patientId,
    required int packageId,
    required String date,
    required String time,
    String? symptoms,
  }) async {
    try {
      final body = packageBookingPayload(
          patientId: patientId, packageId: packageId, date: date, time: time, symptoms: symptoms);
      final r = await http.post(Uri.parse(ApiEndpoints.bookAppointment), headers: await _headers(), body: json.encode(body));
      if (r.statusCode != 200 && r.statusCode != 201) return _failure(r);
      final decoded = _decode(r);
      final data = decoded is Map && decoded['data'] is Map ? Map<String, dynamic>.from(decoded['data']) : <String, dynamic>{};
      return ApiResult.ok(data, r.statusCode);
    } catch (_) {
      return ApiResult.fail(explainPackageError(network: true));
    }
  }

  /// GET /api/appointments/packages — lịch gói của tài khoản.
  static Future<ApiResult<List<Map<String, dynamic>>>> getMyPackageAppointments() async {
    try {
      final r = await http.get(Uri.parse(ApiEndpoints.myPackageAppointments), headers: await _headers());
      if (r.statusCode != 200) return _failure(r);
      return ApiResult.ok(_list(_decode(r)).whereType<Map>().map((e) => Map<String, dynamic>.from(e)).toList());
    } catch (_) {
      return ApiResult.fail(explainPackageError(network: true));
    }
  }

  /// POST /api/appointments/{id}/cancel — chỉ lịch DA_XAC_NHAN, trước giờ hẹn tối thiểu 2 giờ (backend quyết định).
  static Future<ApiResult<void>> cancel(int appointmentId, {String? reason}) async {
    try {
      final r = await http.post(Uri.parse(ApiEndpoints.cancelAppointment(appointmentId)),
          headers: await _headers(),
          body: json.encode({if (reason != null && reason.trim().isNotEmpty) 'reason': reason.trim()}));
      if (r.statusCode != 200) return _failure(r);
      return const ApiResult.ok(null);
    } catch (_) {
      return ApiResult.fail(explainPackageError(network: true));
    }
  }
}
