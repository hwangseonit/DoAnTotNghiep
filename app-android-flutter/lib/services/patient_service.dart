import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'api_constants.dart';
import 'auth_service.dart';

class PatientService {
  // Get patients by phone number
  static Future<Map<String, dynamic>> getPatientsByPhone(String phone) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = ApiEndpoints.withQuery(
        ApiEndpoints.getPatients,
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
          'message': responseBody['message'] ?? 'Lấy danh sách bệnh nhân thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy danh sách bệnh nhân thất bại',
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

  // Create new patient
  static Future<Map<String, dynamic>> createPatient(Map<String, dynamic> patientData) async {
    try {
      // For new registration, no token needed
      // Backend will create user + patient
      final response = await http.post(
        Uri.parse(ApiEndpoints.createPatient),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
        },
        body: json.encode(patientData),
      );


      if (response.statusCode == ApiConstants.success || response.statusCode == ApiConstants.created) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Tạo hồ sơ bệnh nhân thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Tạo hồ sơ bệnh nhân thất bại',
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

  // Get patient by ID
  static Future<Map<String, dynamic>> getPatientById(int patientId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
          'data': null,
        };
      }

      final url = ApiEndpoints.withId(ApiEndpoints.getPatients, patientId.toString());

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
          'message': responseBody['message'] ?? 'Lấy thông tin bệnh nhân thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy thông tin bệnh nhân thất bại',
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

  // Get my patient (current logged in user)
  static Future<Map<String, dynamic>> getMyPatient() async {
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
        Uri.parse(ApiEndpoints.getMyPatient),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Lấy thông tin bệnh nhân thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy thông tin bệnh nhân thất bại',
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

  // Update patient information
  static Future<Map<String, dynamic>> updatePatient(Map<String, dynamic> patientData) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
        };
      }

      final response = await http.put(
        Uri.parse(ApiEndpoints.updatePatient),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode(patientData),
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Cập nhật thông tin thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Cập nhật thông tin thất bại',
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
      };
    }
  }

  // Get all patients/relationships for current user
  static Future<Map<String, dynamic>> getMyPatients() async {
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
        Uri.parse(ApiEndpoints.patientRelationships),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Lấy danh sách bệnh nhân thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Lấy danh sách bệnh nhân thất bại',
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

  // Add family member relationship
  static Future<Map<String, dynamic>> addFamilyMember(Map<String, dynamic> patientData) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
        };
      }

      final response = await http.post(
        Uri.parse(ApiEndpoints.patientRelationships),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode(patientData),
      );


      if (response.statusCode == ApiConstants.success || response.statusCode == ApiConstants.created) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Thêm thành viên gia đình thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Thêm thành viên gia đình thất bại',
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
      };
    }
  }

  // Verify family member relationship with OTP
  static Future<Map<String, dynamic>> verifyFamilyMember(Map<String, dynamic> verificationData) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
        };
      }

      final response = await http.post(
        Uri.parse(ApiEndpoints.patientRelationshipsVerify),
        headers: {
          ApiConstants.contentType: ApiConstants.applicationJson,
          ApiConstants.authorization: 'Bearer $token',
        },
        body: json.encode(verificationData),
      );


      if (response.statusCode == ApiConstants.success) {
        final responseBody = json.decode(response.body);
        return {
          'success': true,
          'message': responseBody['message'] ?? 'Xác thực thành công',
          'data': responseBody['data'],
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Xác thực thất bại',
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
      };
    }
  }

  // Delete family member relationship
  static Future<Map<String, dynamic>> deleteFamilyMember(int patientId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
        };
      }

      final url = ApiEndpoints.withId(ApiEndpoints.patientRelationships, patientId.toString());

      final response = await http.delete(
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
          'message': responseBody['message'] ?? 'Xóa thành viên gia đình thành công',
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Xóa thành viên gia đình thất bại',
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
      };
    }
  }

  // Delete patient
  static Future<Map<String, dynamic>> deletePatient(int patientId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {
          'success': false,
          'message': 'Chưa đăng nhập',
        };
      }

      final url = ApiEndpoints.withId(ApiEndpoints.getPatients, patientId.toString());

      final response = await http.delete(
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
          'message': responseBody['message'] ?? 'Xóa bệnh nhân thành công',
        };
      } else {
        final errorData = json.decode(response.body);
        return {
          'success': false,
          'message': errorData['message'] ?? 'Xóa bệnh nhân thất bại',
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: ${e.toString()}',
      };
    }
  }
}

