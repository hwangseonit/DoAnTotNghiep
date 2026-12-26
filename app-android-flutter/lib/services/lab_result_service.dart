import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class LabResultService {
  // Get lab order detail with complete result information
  static Future<Map<String, dynamic>> getLabOrderDetail(int labOrderId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      // Use lab-orders endpoint to get full lab order details including results
      final url = '${ApiEndpoints.labOrders}/$labOrderId';

      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Lấy chi tiết xét nghiệm thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy chi tiết xét nghiệm thất bại',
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

  // Get lab result details by lab order ID (using params endpoint)
  static Future<Map<String, dynamic>> getLabResultByOrderId(int labOrderId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      // Use lab-orders endpoint to get params/results
      final url = '${ApiEndpoints.labOrders}/$labOrderId/params';

      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Lấy chi tiết xét nghiệm thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy chi tiết xét nghiệm thất bại',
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
  
  // Legacy method name for backward compatibility
  static Future<Map<String, dynamic>> getLabResultDetails(int labOrderId) async {
    return getLabOrderDetail(labOrderId);
  }
}

