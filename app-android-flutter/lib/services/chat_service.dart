import 'dart:convert';
import 'package:http/http.dart' as http;
import '../models/message_model.dart';
import '../models/conversation_model.dart';
import 'api_endpoints.dart';
import 'auth_service.dart';

class ChatService {
  // Lấy danh sách cuộc trò chuyện
  static Future<Map<String, dynamic>> getConversations() async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {'success': false, 'message': 'Chưa đăng nhập'};
      }

      final response = await http.get(
        Uri.parse(ApiEndpoints.conversations),
        headers: {
          'Authorization': 'Bearer $token',
          'Content-Type': 'application/json',
        },
      );

      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        List<ConversationModel> conversations = [];
        
        if (data['data'] is List) {
          conversations = (data['data'] as List)
              .map((item) => ConversationModel.fromJson(item))
              .toList();
        }

        return {
          'success': true,
          'data': conversations,
          'message': data['message'] ?? 'Lấy danh sách cuộc trò chuyện thành công'
        };
      } else {
        return {
          'success': false,
          'message': 'Lỗi: ${response.statusCode}'
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e'
      };
    }
  }

  // Lấy tin nhắn đầu tiên của cuộc trò chuyện
  static Future<Map<String, dynamic>> getMessages(int conversationId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {'success': false, 'message': 'Chưa đăng nhập'};
      }

      final response = await http.get(
        Uri.parse('${ApiEndpoints.conversations}/$conversationId/messages'),
        headers: {
          'Authorization': 'Bearer $token',
          'Content-Type': 'application/json',
        },
      );

      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        List<MessageModel> messages = [];
        
        if (data['data'] != null && data['data']['messages'] is List) {
          messages = (data['data']['messages'] as List)
              .map((item) => MessageModel.fromJson(item))
              .toList();
        }

        return {
          'success': true,
          'data': {
            'messages': messages,
            'totalMessage': data['data']['totalMessage'] ?? 0,
            'totalUnread': data['data']['totalUnread'] ?? 0,
            'lastReadId': data['data']['lastReadId'] ?? 0,
            'hasMoreOld': data['data']['hasMoreOld'] ?? false,
          },
          'message': data['message'] ?? 'Lấy tin nhắn thành công'
        };
      } else {
        return {
          'success': false,
          'message': 'Lỗi: ${response.statusCode}'
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e'
      };
    }
  }

  // Lấy thêm tin nhắn cũ
  static Future<Map<String, dynamic>> getMoreMessages(int conversationId, int beforeId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {'success': false, 'message': 'Chưa đăng nhập'};
      }

      final response = await http.get(
        Uri.parse('${ApiEndpoints.conversations}/$conversationId/messages/more?beforeId=$beforeId'),
        headers: {
          'Authorization': 'Bearer $token',
          'Content-Type': 'application/json',
        },
      );

      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        List<MessageModel> messages = [];
        
        if (data['data'] != null && data['data']['messages'] is List) {
          messages = (data['data']['messages'] as List)
              .map((item) => MessageModel.fromJson(item))
              .toList();
        }

        return {
          'success': true,
          'data': {
            'messages': messages,
            'hasMoreOld': data['data']['hasMoreOld'] ?? false,
          },
          'message': data['message'] ?? 'Lấy thêm tin nhắn thành công'
        };
      } else {
        return {
          'success': false,
          'message': 'Lỗi: ${response.statusCode}'
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e'
      };
    }
  }

  // Xóa tin nhắn
  static Future<Map<String, dynamic>> clearMessages(int conversationId) async {
    try {
      final token = await AuthService.getAccessToken();
      if (token == null) {
        return {'success': false, 'message': 'Chưa đăng nhập'};
      }

      final response = await http.delete(
        Uri.parse('${ApiEndpoints.conversations}/$conversationId/messages/clear'),
        headers: {
          'Authorization': 'Bearer $token',
          'Content-Type': 'application/json',
        },
      );

      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return {
          'success': true,
          'message': data['message'] ?? 'Xóa tin nhắn thành công'
        };
      } else {
        return {
          'success': false,
          'message': 'Lỗi: ${response.statusCode}'
        };
      }
    } catch (e) {
      return {
        'success': false,
        'message': 'Lỗi kết nối: $e'
      };
    }
  }
}
