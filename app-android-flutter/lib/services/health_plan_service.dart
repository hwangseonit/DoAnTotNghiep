import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class HealthPlanService {
  // Get all services with optional type filter
  static Future<Map<String, dynamic>> getAllServices({String? type}) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      // Build URL with query parameters
      String url = ApiEndpoints.getAllServices;
      if (type != null) {
        url += '?type=$type';
      }

      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == ApiConstants.success) {
        try {
          // Decode response body
          final dynamic decodedBody = json.decode(response.body);
          
          // Handle different response structures
          List<dynamic> servicesData = [];
          
          if (decodedBody is List) {
            // Response is directly an array
            servicesData = decodedBody;
          } else if (decodedBody is Map) {
            // Response is an object, check for data field
            if (decodedBody.containsKey('data')) {
              final data = decodedBody['data'];
              if (data is List) {
                servicesData = data;
              } else {
                // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
              }
            } else {
              // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
            }
          }
          
          
          return {
            'success': true,
            'message': 'Lấy danh sách dịch vụ thành công',
            'data': servicesData,
          };
        } catch (e) {
          return {
            'success': false,
            'message': 'Lỗi parse dữ liệu: $e',
            'data': null,
          };
        }
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy danh sách dịch vụ thất bại',
          'data': null,
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': <dynamic>[], // Return empty list instead of null
      };
    }
  }
}

