import 'dart:async';

import 'package:flutter/foundation.dart';

import 'stomp_hub.dart';

/// MOBILE-SYNC-4: chat lễ tân qua [StompHub] (một kết nối dùng chung, tự nối lại, cách ly theo phiên).
/// Đích: SUBSCRIBE `/topic/chat/{id}`, SEND `/app/chat.send` (Java gán người gửi theo JWT; chỉ phòng LE_TAN).
class StompChatService {
  StompChatService._();

  static String destinationOf(int conversationId) => '/topic/chat/$conversationId';

  /// Kết nối (nếu chưa) cho phiên hiện tại.
  static Future<bool> connect() => StompHub.ensureConnected();

  /// Nghe phòng [conversationId] cho mục đích [purpose] ('nen', 'badge', 'phong'). Trả hàm hủy chỉ gỡ đăng ký này.
  static VoidCallback listenChat(int conversationId, String purpose, void Function(Map<String, dynamic>) onMessage) =>
      StompHub.listen(destinationOf(conversationId), purpose, onMessage);

  /// Gửi tin: {conversationId, senderId, message, sentTime, urls}. Ném lỗi nếu chưa kết nối được.
  static Future<void> sendChatMessage(Map<String, dynamic> messageData) =>
      StompHub.send('/app/chat.send', messageData);

  /// Đăng xuất/đổi tài khoản: kết thúc phiên STOMP.
  static Future<void> disconnect() async => StompHub.endSession();

  static bool get isConnected => StompHub.connected;

  static ValueListenable<bool> get status => StompHub.status;
}
