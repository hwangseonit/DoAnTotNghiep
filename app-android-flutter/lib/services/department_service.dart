import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class DepartmentService {
  // Get all departments
  static Future<Map<String, dynamic>> getAllDepartments() async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final response = await http.get(
        Uri.parse(ApiEndpoints.getAllDepartments),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get All Departments Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        // Handle both array and object responses
        dynamic data = responseBody;
        if (responseBody is Map && responseBody.containsKey('data')) {
          data = responseBody['data'];
        }
        return {
          'success': true,
          'message': 'Lấy danh sách khoa/phòng thành công',
          'data': data,
        };
      } else {
        try {
          final errorData = json.decode(response.body);
          return {
            'success': false,
            'message': errorData['message'] ?? 'Lấy danh sách khoa/phòng thất bại',
            'data': null,
          };
        } catch (e) {
          return {
            'success': false,
            'message': 'Lỗi phản hồi từ server: ${response.body}',
            'data': null,
          };
        }
      }
    } catch (e) {
      print('Get All Departments Error: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': null,
      };
    }
  }

  // Get doctors by department
  static Future<Map<String, dynamic>> getDoctorsByDepartment(int departmentId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = '${ApiEndpoints.withId(ApiEndpoints.getDoctorsByDepartment, departmentId.toString())}/doctors';
      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get Doctors By Department Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': 'Lấy danh sách bác sĩ theo khoa thành công',
          'data': responseBody['data'] ?? responseBody,
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy danh sách bác sĩ theo khoa thất bại',
          'data': null,
        };
      }
    } catch (e) {
      print('Get Doctors By Department Error: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': null,
      };
    }
  }
}

