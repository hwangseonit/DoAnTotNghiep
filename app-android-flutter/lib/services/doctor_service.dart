import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class DoctorService {
  // Get all doctors
  static Future<Map<String, dynamic>> getAllDoctors() async {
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
        Uri.parse(ApiEndpoints.getAllDoctors),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get All Doctors Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Lấy danh sách bác sĩ thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy danh sách bác sĩ thất bại',
          'data': null,
        };
      }
    } catch (e) {
      print('Get All Doctors Error: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': null,
      };
    }
  }

  // Get doctor by ID
  static Future<Map<String, dynamic>> getDoctorById(int doctorId) async {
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
        Uri.parse(ApiEndpoints.withId(ApiEndpoints.getDoctorById, doctorId.toString())),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get Doctor By ID Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Lấy thông tin bác sĩ thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy thông tin bác sĩ thất bại',
          'data': null,
        };
      }
    } catch (e) {
      print('Get Doctor By ID Error: $e');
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

      final response = await http.get(
        Uri.parse(ApiEndpoints.withId(ApiEndpoints.getDoctorsByDepartment, departmentId.toString())),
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
          'message': responseBody['message'] ?? 'Lấy danh sách bác sĩ thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy danh sách bác sĩ thất bại',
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

