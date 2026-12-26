import 'dart:convert';

import 'package:http/http.dart' as http;

import '../utils/ai_chat_rules.dart';
import 'auth_service.dart';

/// MOBILE-SYNC-4: chatbot hiện có (AI-PageIndex-main/rag-gemini: BGE-M3 + FAISS + Gemini), cùng hợp đồng web aiService.
/// - Địa chỉ lấy từ cấu hình chạy: --dart-define=AI_API_BASE_URL=http://10.0.2.2:8000 (emulator). Không còn gắn cứng máy chủ cũ.
/// - POST /api/chat {message, conversation_history, conversation_id, user_id (id TÀI KHOẢN), token (JWT để chatbot gọi Java
///   và lưu lịch sử phòng AI)}.
/// - Không ghi log câu hỏi, câu trả lời, token.
class AIChatService {
  static const String baseUrl = String.fromEnvironment('AI_API_BASE_URL', defaultValue: 'http://localhost:8000');

  /// Cho phép test thay client HTTP.
  final http.Client _client;
  AIChatService({http.Client? client}) : _client = client ?? http.Client();

  Future<AIChatResponse> sendMessage({
    required String message,
    required List<ChatHistoryMessage> conversationHistory,
    int? conversationId,
  }) async {
    final token = await AuthService.getAccessToken();
    final userId = await AuthService.getCurrentUserId();
    if (token == null || userId == null) throw const AIChatException('Vui lòng đăng nhập để dùng trợ lý AI.');
    http.Response response;
    try {
      response = await _client
          .post(
            Uri.parse('$baseUrl/api/chat'),
            headers: const {'Content-Type': 'application/json'},
            body: jsonEncode({
              'message': message,
              'conversation_history': conversationHistory.map((m) => {'role': m.role, 'content': m.content}).toList(),
              'conversation_id': conversationId,
              'user_id': userId,
              'token': token,
            }),
          )
          .timeout(const Duration(seconds: 90));
    } catch (_) {
      throw const AIChatException('Không kết nối được trợ lý AI. Vui lòng thử lại sau.');
    }
    if (response.statusCode != 200) {
      throw AIChatException('Trợ lý AI đang bận (mã ${response.statusCode}). Vui lòng thử lại sau.');
    }
    try {
      final data = jsonDecode(utf8.decode(response.bodyBytes));
      return AIChatResponse.fromJson(Map<String, dynamic>.from(data as Map));
    } catch (_) {
      throw const AIChatException('Trợ lý AI trả dữ liệu không đọc được.');
    }
  }
}

class AIChatException implements Exception {
  final String message;
  const AIChatException(this.message);
  @override
  String toString() => message;
}

class AIChatResponse {
  final String response;
  final List<AISource> sources;
  final List<AISource>? retrieved; // null = backend cũ
  final bool needsAppointment;
  final List<RecommendedDoctor> recommendedDoctors;
  final List<AIRecommendedService> recommendedServices;
  final int? conversationId;
  final String? conversationName;
  final bool? grounded;
  final bool? evidenceExpected;

  AIChatResponse({
    required this.response,
    required this.sources,
    this.retrieved,
    required this.needsAppointment,
    required this.recommendedDoctors,
    this.recommendedServices = const [],
    this.conversationId,
    this.conversationName,
    this.grounded,
    this.evidenceExpected,
  });

  static List<Map<String, dynamic>> _maps(dynamic v) =>
      v is List ? v.whereType<Map>().map((e) => Map<String, dynamic>.from(e)).toList() : const [];

  factory AIChatResponse.fromJson(Map<String, dynamic> json) {
    return AIChatResponse(
      response: json['response']?.toString() ?? '',
      sources: _maps(json['sources']).map((s) => AISource.fromJson(s)).toList(),
      retrieved: json['retrieved'] is List ? _maps(json['retrieved']).map((s) => AISource.fromJson(s, defaultCited: false)).toList() : null,
      needsAppointment: json['needs_appointment'] == true,
      recommendedDoctors: _maps(json['recommended_doctors']).map(RecommendedDoctor.fromJson).toList(),
      recommendedServices: _maps(json['recommended_services']).map(AIRecommendedService.fromJson).toList(),
      conversationId: json['conversation_id'] is int ? json['conversation_id'] as int : int.tryParse('${json['conversation_id'] ?? ''}'),
      conversationName: json['conversation_name']?.toString(),
      grounded: json['grounded'] is bool ? json['grounded'] as bool : null,
      evidenceExpected: json['evidence_expected'] is bool ? json['evidence_expected'] as bool : null,
    );
  }
}

class RecommendedDoctor {
  final int? doctorId;
  final String doctorName;
  final String specialty;
  final String reason;

  RecommendedDoctor({this.doctorId, required this.doctorName, required this.specialty, required this.reason});

  factory RecommendedDoctor.fromJson(Map<String, dynamic> json) => RecommendedDoctor(
        doctorId: json['doctor_id'] is int ? json['doctor_id'] as int : null,
        doctorName: json['doctor_name']?.toString() ?? '',
        specialty: json['specialty']?.toString() ?? '',
        reason: json['reason']?.toString() ?? '',
      );
}

class ChatHistoryMessage {
  final String role;
  final String content;

  ChatHistoryMessage({required this.role, required this.content});
}
