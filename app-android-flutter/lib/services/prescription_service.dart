import 'dart:convert';
import 'package:http/http.dart' as http;
import 'api_endpoints.dart';
import 'auth_service.dart';

class PrescriptionService {
  // Get prescription by medical record ID
  static Future<Map<String, dynamic>> getPrescriptionByMedicalRecordId(int medicalRecordId) async {
    try {
      final token = await AuthService.getAccessToken();
      
      if (token == null) {
        return {
          'success': false,
          'message': 'Không tìm thấy token xác thực',
        };
      }

      final url = Uri.parse('${ApiEndpoints.baseUrl}/api/prescriptions/medical-record/$medicalRecordId');
      
      final response = await http.get(
        url,
        headers: {
          'Content-Type': 'application/json',
          'Authorization': 'Bearer $token',
        },
      );


      if (response.statusCode == 200) {
        final jsonData = json.decode(utf8.decode(response.bodyBytes));
        final data = jsonData['data'];
        
        // Check if data is an error code (String) or actual prescription data (Map)
        if (data is String) {
          // Backend returns error code as string (e.g., "DT_404")
          return {
            'success': false,
            'message': jsonData['message'] ?? 'Không tìm thấy đơn thuốc',
            'data': null,
          };
        }
        
        // Valid prescription data
        return {
          'success': true,
          'data': data,
          'message': jsonData['message'] ?? 'Thành công',
        };
      } else if (response.statusCode == 404) {
        return {
          'success': false,
          'message': 'Không tìm thấy đơn thuốc',
        };
      } else {
        return {
          'success': false,
          'message': 'Lỗi khi tải đơn thuốc: ${response.statusCode}',
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Đã xảy ra lỗi: $e',
      };
    }
  }
}
