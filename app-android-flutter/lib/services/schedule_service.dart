import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class ScheduleService {
  // Get available schedules with filters
  static Future<Map<String, dynamic>> getAvailableSchedules({
    required String startDate,
    required String endDate,
    int? departmentId,
    int? doctorId,
    String? shift,
  }) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final queryParams = {
        'startDate': startDate,
        'endDate': endDate,
        if (departmentId != null) 'departmentId': departmentId.toString(),
        if (doctorId != null) 'doctorId': doctorId.toString(),
        if (shift != null) 'shift': shift,
      };

      final url = ApiEndpoints.withQuery(
        ApiEndpoints.getAvailableSchedules,
        queryParams,
      );

      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get Available Schedules Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Lấy lịch làm việc thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy lịch làm việc thất bại',
          'data': null,
        };
      }
    } catch (e) {
      print('Get Available Schedules Error: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': null,
      };
    }
  }

  // Create schedule (for admin use, but included for completeness)
  static Future<Map<String, dynamic>> createSchedule(Map<String, dynamic> scheduleData) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final response = await http.post(
        Uri.parse(ApiEndpoints.createSchedule),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode(scheduleData),
      );

      print('Create Schedule Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == ApiConstants.success || response.statusCode == ApiConstants.created) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Tạo lịch làm việc thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Tạo lịch làm việc thất bại',
          'data': null,
        };
      }
    } catch (e) {
      print('Create Schedule Error: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': null,
      };
    }
  }
}

