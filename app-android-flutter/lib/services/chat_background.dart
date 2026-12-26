import 'package:shared_preferences/shared_preferences.dart';

import '../utils/notification_helper.dart';
import 'auth_service.dart';
import 'chat_service.dart';
import 'stomp_chat_service.dart';
import 'stomp_hub.dart';

/// MOBILE-SYNC-4: nghe tin mới ở NỀN cho mọi phòng lễ tân của tài khoản đang đăng nhập (thông báo cục bộ + chấm đỏ).
/// Gắn với phiên của [StompHub]: mỗi phiên khởi động một lần; đăng xuất/đổi tài khoản thì hub xóa mọi đăng ký và
/// lần [start] kế tiếp (phiên mới) nạp lại phòng của tài khoản mới. Kết quả bất đồng bộ của phiên cũ bị bỏ.
class ChatBackground {
  ChatBackground._();

  static int? _startedSession;
  static final Map<int, void Function()> _cancels = {};
  static bool _hooked = false;

  /// Các phòng đang nghe ở nền (để kiểm thử).
  static List<int> get rooms => _cancels.keys.toList()..sort();

  static Future<void> start() async {
    if (!_hooked) {
      _hooked = true;
      StompHub.onSessionEnd(() {
        _startedSession = null;
        _cancels.clear(); // hub đã xóa đăng ký; chỉ bỏ hàm hủy cũ
      });
    }
    final mySession = StompHub.session;
    if (_startedSession == mySession) return;
    _startedSession = mySession;
    try {
      final userId = await AuthService.getCurrentUserId();
      if (mySession != StompHub.session) return;
      final result = await ChatService.getConversations();
      if (mySession != StompHub.session || result['success'] != true) return;
      for (final c in (result['data'] as List)) {
        final convId = int.tryParse(c.id.toString()) ?? 0;
        if (convId <= 0) continue;
        _cancels.remove(convId)?.call();
        _cancels[convId] = StompChatService.listenChat(convId, 'nen', (data) => _onMessage(mySession, userId, convId, data));
      }
      await StompChatService.connect();
    } catch (_) {
      // lỗi mạng: lần mở màn kế tiếp sẽ thử lại trong cùng phiên
      if (_startedSession == mySession) _startedSession = null;
    }
  }

  static Future<void> _onMessage(int mySession, int? userId, int convId, Map<String, dynamic> data) async {
    if (mySession != StompHub.session) return;
    final sender = data['senderId'];
    final senderId = sender is int ? sender : int.tryParse(sender?.toString() ?? '');
    if (senderId != null && userId != null && senderId == userId) return;
    try {
      final prefs = await SharedPreferences.getInstance();
      if (mySession != StompHub.session) return;
      final isChatOpen = prefs.getBool('is_chat_open') ?? false;
      if (!isChatOpen) {
        await NotificationHelper.showChatNotification(
          senderName: 'Lễ tân',
          message: data['message']?.toString() ?? 'Bạn có tin nhắn mới',
          conversationId: convId,
        );
      }
      await prefs.setBool('has_new_chat_badge', true);
    } catch (_) {}
  }
}
