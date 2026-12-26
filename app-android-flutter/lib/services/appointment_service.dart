import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class AppointmentService {
  // Book an appointment
  static Future<Map<String, dynamic>> bookAppointment(Map<String, dynamic> appointmentData) async {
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
        Uri.parse(ApiEndpoints.bookAppointment),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode(appointmentData),
      );


      if (response.statusCode == ApiConstants.success || response.statusCode == ApiConstants.created) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Đặt lịch thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Đặt lịch thất bại',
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

  // Get appointments by phone number
  static Future<Map<String, dynamic>> getAppointmentsByPhone(String phone) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      // Use /appointments?phone={phone} to get all appointments for this phone number
      final url = ApiEndpoints.withQuery(
        ApiEndpoints.getAppointmentsByPhone,
        {'phone': phone},
      );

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
          'message': responseBody['message'] ?? 'Lấy lịch khám thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy lịch khám thất bại',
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

  // Get all appointments (no filters)
  static Future<Map<String, dynamic>> getAllAppointments({
    int page = 1,
    int limit = 100, // Get more appointments to filter on client side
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

      // Try to get appointments with different statuses
      List<dynamic> allAppointments = [];
      
      // Get appointments with different statuses
      final statuses = ['CHO_THANH_TOAN', 'DA_XAC_NHAN', 'HOAN_THANH', 'KHONG_DEN', 'HUY'];
      
      for (String status in statuses) {
        Map<String, String> queryParams = {
          'page': page.toString(),
          'limit': limit.toString(),
          'status': status,
        };

        final url = ApiEndpoints.withQuery(
          ApiEndpoints.getAppointmentsByPhone,
          queryParams,
        );

        final response = await http.get(
          Uri.parse(url),
          headers: {
            ApiConstants.contentType: ApiConstants.applicationJson,
            ApiConstants.authorization: 'Bearer $token',
          },
        );


        if (response.statusCode == ApiConstants.success) {
          final responseBody = json.decode(response.body);
          final data = responseBody['data'];
          if (data != null && data is Map && data['content'] != null) {
            allAppointments.addAll(data['content']);
          } else if (data != null && data is List) {
            allAppointments.addAll(data);
          }
        }
      }

      return {
        'success': true,
        'message': 'Lấy lịch khám thành công',
        'data': {'content': allAppointments},
      };
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
        'data': null,
      };
    }
  }

  // Get my appointments (for current user)
  static Future<Map<String, dynamic>> getMyAppointments({
    String? date,
    String? status,
    int page = 1,
    int limit = 10,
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

      Map<String, String> queryParams = {
        'page': page.toString(),
        'limit': limit.toString(),
      };
      
      if (date != null) queryParams['date'] = date;
      if (status != null) queryParams['status'] = status;

      final url = ApiEndpoints.withQuery(
        ApiEndpoints.getMyAppointments,
        queryParams,
      );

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
          'message': responseBody['message'] ?? 'Lấy lịch khám thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy lịch khám thất bại',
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

  // Confirm appointment (change status)
  static Future<Map<String, dynamic>> confirmAppointment(Map<String, dynamic> appointmentData) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final response = await http.put(
        Uri.parse(ApiEndpoints.confirmAppointment),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode(appointmentData),
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Xác nhận lịch khám thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Xác nhận lịch khám thất bại',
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
}

