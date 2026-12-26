import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class FamilyMemberService {
  // Lấy danh sách thành viên gia đình
  static Future<Map<String, dynamic>> getFamilyMembers() async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = ApiEndpoints.patientRelationships;
      final response = await http.get(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return {
          'success': true,
          'message': data['message'] ?? 'Lấy danh sách thành viên gia đình thành công',
          'data': data['data'] ?? [],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lỗi khi lấy danh sách thành viên gia đình',
          'data': null,
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
        'data': null,
      };
    }
  }

  // Thêm thành viên gia đình (backend yêu cầu relationshipName, có thể kèm phoneLink)
  static Future<Map<String, dynamic>> addFamilyMember({
    required String cccd,
    required String relationshipName,
    required String fullName,
    required String birth, // yyyy-MM-dd
    required String gender, // NAM/NU
    String? phoneLink,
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

      final url = ApiEndpoints.patientRelationships;
      final response = await http.post(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode({
          'cccd': cccd,
          'relationshipName': relationshipName,
          'fullName': fullName,
          'birth': birth,
          'gender': gender,
          if (phoneLink != null && phoneLink.isNotEmpty) 'phoneLink': phoneLink,
        }),
      );


      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return {
          'success': true,
          'message': data['message'] ?? 'Thêm thành viên gia đình thành công',
          'data': data['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lỗi khi thêm thành viên gia đình',
          'data': null,
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
        'data': null,
      };
    }
  }

  // Xác thực OTP cho thành viên gia đình
  static Future<Map<String, dynamic>> verifyFamilyMemberOTP({
    required String phone,
    required String otp,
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

      final url = ApiEndpoints.patientRelationshipsVerify;
      final response = await http.post(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode({
          'phone': phone,
          // backend yêu cầu số nguyên
          'otp': int.tryParse(otp),
        }),
      );


      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return {
          'success': true,
          'message': data['message'] ?? 'Xác thực OTP thành công',
          'data': data['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lỗi khi xác thực OTP',
          'data': null,
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
        'data': null,
      };
    }
  }

  // Xóa thành viên gia đình
  static Future<Map<String, dynamic>> removeFamilyMember(int patientId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = '${ApiEndpoints.patientRelationships}/$patientId';
      final response = await http.delete(
        Uri.parse(url),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == 204 || response.statusCode == 200) {
        return {
          'success': true,
          'message': 'Xóa thành viên gia đình thành công',
          'data': null,
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lỗi khi xóa thành viên gia đình',
          'data': null,
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e',
        'data': null,
      };
    }
  }
}
