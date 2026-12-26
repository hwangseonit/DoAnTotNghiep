import 'dart:convert';

import 'package:http/http.dart' as http;

import '../utils/auth_rules.dart' show parseApiError, networkErrorMessage;
import 'api_endpoints.dart';
import 'auth_service.dart';
import 'package_booking_service.dart' show ApiResult;

/// MOBILE-SYNC-3: hồ sơ, kết quả xét nghiệm và đơn thuốc — cùng API web bệnh nhân (appointmentService.js):
/// GET /medical-record/{id}, GET /lab-orders/{id}, GET /prescriptions/medical-record/{id}.
/// Quyền do Java quyết định (bệnh nhân chỉ xem hồ sơ của chính mình/người thân đã xác thực; không có quyền → 404).
/// Không ghi log body, token hay dữ liệu bệnh nhân.
class MedicalResultService {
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

  static ApiResult<T> _fail<T>(http.Response r, String notFound, String fallback) {
    if (r.statusCode == 401) return ApiResult.fail('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.', status: 401);
    if (r.statusCode == 404 || r.statusCode == 403) return ApiResult.fail(notFound, status: r.statusCode);
    final e = parseApiError(r.statusCode, utf8.decode(r.bodyBytes), fallback: fallback);
    return ApiResult.fail(r.statusCode >= 500 ? fallback : e.message, status: r.statusCode, code: e.code);
  }

  static Future<ApiResult<Map<String, dynamic>>> _getMap(String url, String notFound, String fallback) async {
    try {
      final r = await http.get(Uri.parse(url), headers: await _headers());
      if (r.statusCode != 200) return _fail(r, notFound, fallback);
      final b = _decode(r);
      if (b is Map && b['data'] is Map) return ApiResult.ok(Map<String, dynamic>.from(b['data'] as Map));
      return ApiResult.fail(fallback, status: 200);
    } catch (_) {
      return const ApiResult.fail(networkErrorMessage);
    }
  }

  /// MOBILE-SYNC-4: hóa đơn của phiếu (web InvoiceModal: GET /medical-record/{id}/invoice). data null → ok(null) = chưa có hóa đơn.
  static Future<ApiResult<Map<String, dynamic>?>> getInvoice(int recordId) async {
    const notFound = 'Không tìm thấy thông tin hóa đơn';
    const fallback = 'Không thể tải thông tin hóa đơn';
    try {
      final r = await http.get(Uri.parse('${ApiEndpoints.getMedicalRecord}/$recordId/invoice'), headers: await _headers());
      if (r.statusCode != 200) return _fail(r, notFound, fallback);
      final b = _decode(r);
      if (b is! Map) return const ApiResult.fail(fallback, status: 200);
      if (b['data'] == null) return const ApiResult.ok(null, 200);
      if (b['data'] is Map) return ApiResult.ok(Map<String, dynamic>.from(b['data'] as Map), 200);
      return const ApiResult.fail(fallback, status: 200);
    } catch (_) {
      return const ApiResult.fail(networkErrorMessage);
    }
  }

  /// MOBILE-SYNC-4: chi tiết một lịch hẹn (web PaymentPage: GET /appointments/{id}).
  static Future<ApiResult<Map<String, dynamic>>> getAppointment(int appointmentId) => _getMap(
      '${ApiEndpoints.getAppointmentById}/$appointmentId', 'Không tìm thấy lịch hẹn', 'Không tải được thông tin lịch hẹn. Vui lòng thử lại.');

  /// Chi tiết phiếu khám (kèm labOrders, invoiceDetailsResponse).
  static Future<ApiResult<Map<String, dynamic>>> getRecord(int recordId) => _getMap(
      '${ApiEndpoints.getMedicalRecord}/$recordId', 'Không tìm thấy thông tin hồ sơ', 'Không tải được hồ sơ. Vui lòng thử lại.');

  /// Chỉ định xét nghiệm kèm kết quả (labResultResponse: paramResults, urls…).
  static Future<ApiResult<Map<String, dynamic>>> getLabOrder(int labOrderId) => _getMap('${ApiEndpoints.labOrders}/$labOrderId',
      'Không tìm thấy kết quả xét nghiệm', 'Không tải được kết quả xét nghiệm. Vui lòng thử lại.');

  /// Đơn thuốc của phiếu. Java trả HTTP 200 với data = "DT_404" khi phiếu CHƯA có đơn → ok(null) (không phải lỗi).
  static Future<ApiResult<Map<String, dynamic>?>> getPrescription(int recordId) async {
    try {
      final r = await http.get(Uri.parse('${ApiEndpoints.fullBaseUrl}/prescriptions/medical-record/$recordId'),
          headers: await _headers());
      if (r.statusCode == 404) return const ApiResult.ok(null);
      if (r.statusCode != 200) return _fail(r, 'Không tìm thấy đơn thuốc', 'Không tải được đơn thuốc. Vui lòng thử lại.');
      final b = _decode(r);
      if (b is Map && b['data'] is Map) return ApiResult.ok(Map<String, dynamic>.from(b['data'] as Map));
      if (b is Map && (b['data'] == 'DT_404' || b['data'] == null)) return const ApiResult.ok(null);
      return const ApiResult.fail('Không tải được đơn thuốc. Vui lòng thử lại.', status: 200);
    } catch (_) {
      return const ApiResult.fail(networkErrorMessage);
    }
  }
}
