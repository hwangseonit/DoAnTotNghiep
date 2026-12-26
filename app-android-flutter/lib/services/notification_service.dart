import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class NotificationService {
  // Lấy thông báo của người dùng hiện tại
  static Future<Map<String, dynamic>> getUserNotifications() async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = '${ApiEndpoints.fullBaseUrl}/users/notifications';
      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get User Notifications Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return {
          'success': true,
          'message': data['message'] ?? 'Lấy thông báo thành công',
          'data': data['data'] ?? [],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lỗi khi lấy thông báo',
          'data': null,
        };
      }
    } catch (e) {
      print('Error getting user notifications: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
        'data': null,
      };
    }
  }

  // Lấy tất cả thông báo hệ thống (chung)
  static Future<Map<String, dynamic>> getSystemNotifications({int page = 0, int size = 20}) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = '${ApiEndpoints.fullBaseUrl}/notifications?page=$page&size=$size';
      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get System Notifications Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return {
          'success': true,
          'message': data['message'] ?? 'Lấy thông báo thành công',
          'data': data['data'] ?? [],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lỗi khi lấy thông báo',
          'data': null,
        };
      }
    } catch (e) {
      print('Error getting system notifications: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
        'data': null,
      };
    }
  }

  // Đánh dấu đã đọc tất cả thông báo
  static Future<Map<String, dynamic>> markAllAsRead() async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
        };
      }

      final url = '${ApiEndpoints.fullBaseUrl}/users/notifications/mark-as-read';
      final response = await http.post(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Mark All As Read Response: ${response.statusCode}');

      if (response.statusCode == 204 || response.statusCode == 200) {
        return {
          'success': true,
          'message': 'Đã đánh dấu tất cả thông báo là đã đọc',
        };
      } else {
        return {
          'success': false,
          'message': 'Lỗi khi đánh dấu đã đọc',
        };
      }
    } catch (e) {
      print('Error marking notifications as read: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
      };
    }
  }

  // Lấy chi tiết một thông báo
  static Future<Map<String, dynamic>> getNotificationById(int notificationId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = '${ApiEndpoints.fullBaseUrl}/notifications/$notificationId';
      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );

      print('Get Notification By ID Response: ${response.statusCode} - ${response.body}');

      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return {
          'success': true,
          'message': data['message'] ?? 'Lấy chi tiết thông báo thành công',
          'data': data['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lỗi khi lấy chi tiết thông báo',
          'data': null,
        };
      }
    } catch (e) {
      print('Error getting notification by ID: $e');
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
        'data': null,
      };
    }
  }
}
