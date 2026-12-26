import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:stomp_dart_client/stomp_dart_client.dart';

import 'api_endpoints.dart';
import 'auth_service.dart';

/// MOBILE-SYNC-4: MỘT kết nối STOMP dùng chung cho chat lễ tân và sự kiện thanh toán (cùng mô hình web sau CHATBOT-HISTORY-FIX5).
/// - Mỗi đích (destination) có đúng MỘT đăng ký phía máy chủ; nhiều nơi nghe cùng đích được phân biệt bằng `purpose`
///   ('nen', 'badge', 'phong', 'thanh-toan'…). Gọi lại cùng đích + purpose thì THAY callback.
/// - Đăng ký khi chưa kết nối được giữ lại và gửi lên ở onConnect; mất kết nối thì client tự nối lại sau [reconnectDelay]
///   và mọi đích còn người nghe được đăng ký lại.
/// - [endSession] (đăng xuất / đổi tài khoản): tăng số phiên, đóng socket, xóa mọi đăng ký và hàng chờ; callback, hàm hủy
///   và sự kiện của client cũ bị bỏ qua.
/// - Không ghi log nội dung tin, token hay khung STOMP; lỗi STOMP chỉ giữ MÃ đã lọc ([errorCodeOf]).
class StompHub {
  StompHub._();

  /// Thời gian chờ kết nối lại do thư viện tự làm khi socket đóng.
  static Duration reconnectDelay = const Duration(seconds: 5);

  /// Cho phép test thay transport (không mở socket thật).
  @visibleForTesting
  static StompTransport Function(StompTransportCallbacks callbacks, String url, String token)? transportFactory;

  static int _session = 0;
  static StompTransport? _transport;
  static bool _connected = false;
  static String? _lastErrorCode;
  static int _nextRegId = 0;
  static final Map<String, _Channel> _channels = {};
  static final List<Completer<bool>> _waiters = [];
  static final ValueNotifier<bool> status = ValueNotifier<bool>(false);
  static final List<VoidCallback> _sessionEndListeners = [];

  static int get session => _session;
  static bool get connected => _connected;
  static String? get lastErrorCode => _lastErrorCode;

  /// Địa chỉ STOMP thô của endpoint SockJS `/ws` (Spring `withSockJS()` nhận WebSocket thô ở `/ws/websocket`).
  static String wsUrlFor(String baseUrl) {
    const path = '/ws/websocket';
    if (baseUrl.startsWith('https://')) return baseUrl.replaceFirst('https://', 'wss://') + path;
    if (baseUrl.startsWith('http://')) return baseUrl.replaceFirst('http://', 'ws://') + path;
    return 'wss://$baseUrl$path';
  }

  /// Mã lỗi đã lọc từ khung ERROR (vd. CHAT_403); không giữ nguyên văn thân lỗi.
  static String? errorCodeOf(String? text) {
    if (text == null) return null;
    final m = RegExp(r'\b[A-Z][A-Z0-9]*_\d{3}\b').firstMatch(text);
    return m?.group(0);
  }

  /// Đăng ký lắng nghe khi phiên kết thúc (vd. dọn trạng thái màn hình). Trả hàm hủy.
  static VoidCallback onSessionEnd(VoidCallback cb) {
    _sessionEndListeners.add(cb);
    return () => _sessionEndListeners.remove(cb);
  }

  /// Bảo đảm có kết nối của phiên hiện tại. Trả true khi đã kết nối trong [timeout].
  static Future<bool> ensureConnected({Duration timeout = const Duration(seconds: 10)}) async {
    if (_connected && _transport != null) return true;
    final mySession = _session;
    if (_transport == null) {
      final token = await AuthService.getAccessToken();
      if (mySession != _session) return false; // phiên đổi trong lúc chờ token
      if (token == null || token.isEmpty) return false;
      if (_transport == null) _open(token);
    }
    if (_connected) return true;
    final c = Completer<bool>();
    _waiters.add(c);
    return c.future.timeout(timeout, onTimeout: () {
      _waiters.remove(c);
      return false;
    });
  }

  static void _open(String token) {
    final mySession = _session;
    bool mine() => mySession == _session;
    final callbacks = StompTransportCallbacks(
      onConnect: () {
        if (!mine()) return;
        _setConnected(true);
        _lastErrorCode = null;
        for (final entry in _channels.entries) {
          _subscribeOnServer(entry.key, entry.value);
        }
        final ws = List<Completer<bool>>.from(_waiters);
        _waiters.clear();
        for (final w in ws) {
          if (!w.isCompleted) w.complete(true);
        }
      },
      onClosed: () {
        if (!mine()) return;
        _setConnected(false);
        // Đăng ký phía máy chủ mất theo socket; giữ người nghe để đăng ký lại khi client tự nối lại.
        for (final ch in _channels.values) {
          ch.serverUnsub = null;
        }
      },
      onStompError: (String? body) {
        if (!mine()) return;
        _lastErrorCode = errorCodeOf(body) ?? 'STOMP_ERROR';
      },
    );
    final url = wsUrlFor(ApiEndpoints.baseUrl);
    final factory = transportFactory ?? (cb, u, t) => RealStompTransport(cb, u, t, reconnectDelay);
    _transport = factory(callbacks, url, token);
    _transport!.activate();
  }

  static void _setConnected(bool v) {
    _connected = v;
    if (status.value != v) status.value = v;
  }

  static void _subscribeOnServer(String destination, _Channel ch) {
    final t = _transport;
    if (!_connected || t == null || ch.serverUnsub != null) return;
    final mySession = _session;
    try {
      ch.serverUnsub = t.subscribe(destination, (String? body) {
        if (mySession != _session) return;
        _deliver(destination, body);
      });
    } catch (_) {
      ch.serverUnsub = null;
    }
  }

  static void _deliver(String destination, String? body) {
    final ch = _channels[destination];
    if (ch == null || body == null) return;
    Map<String, dynamic>? data;
    try {
      final decoded = json.decode(body);
      if (decoded is Map) data = Map<String, dynamic>.from(decoded);
    } catch (_) {
      data = null;
    }
    if (data == null) return;
    for (final cb in List.of(ch.listeners.values)) {
      try {
        cb.fn(data);
      } catch (_) {}
    }
  }

  /// Nghe [destination] cho mục đích [purpose]. Trả hàm hủy CHỈ gỡ đúng đăng ký này (không gỡ nếu đã bị thay hoặc phiên đã đổi).
  static VoidCallback listen(String destination, String purpose, void Function(Map<String, dynamic>) onMessage) {
    final ch = _channels.putIfAbsent(destination, () => _Channel());
    final id = ++_nextRegId;
    final mySession = _session;
    ch.listeners[purpose] = _Listener(id, onMessage);
    _subscribeOnServer(destination, ch);
    return () => _unlisten(destination, purpose, id, mySession);
  }

  static void _unlisten(String destination, String purpose, int id, int session) {
    if (session != _session) return;
    final ch = _channels[destination];
    if (ch == null) return;
    final cur = ch.listeners[purpose];
    if (cur == null || cur.id != id) return;
    ch.listeners.remove(purpose);
    if (ch.listeners.isEmpty) {
      final un = ch.serverUnsub;
      ch.serverUnsub = null;
      _channels.remove(destination);
      if (un != null) {
        try {
          un();
        } catch (_) {}
      }
    }
  }

  /// Gửi khung SEND tới đích ứng dụng (vd. /app/chat.send) kèm JWT của phiên.
  static Future<void> send(String destination, Map<String, dynamic> body) async {
    final ok = await ensureConnected();
    final t = _transport;
    if (!ok || t == null) throw StateError('STOMP_NOT_CONNECTED');
    final token = await AuthService.getAccessToken();
    if (token == null) throw StateError('STOMP_NO_SESSION');
    t.send(destination, json.encode(body), {'content-type': 'application/json', 'Authorization': 'Bearer $token'});
  }

  /// Kết thúc phiên: đóng socket, xóa mọi đăng ký (đang hoạt động lẫn đang chờ) và hàng chờ kết nối.
  static void endSession() {
    _session += 1;
    final t = _transport;
    _transport = null;
    _setConnected(false);
    _channels.clear();
    _lastErrorCode = null;
    final ws = List<Completer<bool>>.from(_waiters);
    _waiters.clear();
    for (final w in ws) {
      if (!w.isCompleted) w.complete(false);
    }
    if (t != null) {
      try {
        t.deactivate();
      } catch (_) {}
    }
    for (final cb in List.of(_sessionEndListeners)) {
      try {
        cb();
      } catch (_) {}
    }
  }

  /// Ảnh chụp trạng thái để kiểm thử (không chứa dữ liệu tin).
  static Map<String, dynamic> snapshot() => {
        'session': _session,
        'connected': _connected,
        'hasTransport': _transport != null,
        'destinations': {
          for (final e in _channels.entries)
            e.key: {'purposes': e.value.listeners.keys.toList()..sort(), 'active': e.value.serverUnsub != null},
        },
      };

  /// Kiểm thử: phát một khung cục bộ tới người nghe của [destination] ĐANG đăng ký trên máy chủ (PayOS giả). Không gửi mạng.
  @visibleForTesting
  static bool debugInjectLocal(String destination, Map<String, dynamic> payload) {
    final ch = _channels[destination];
    if (ch == null || ch.serverUnsub == null) return false;
    _deliver(destination, json.encode(payload));
    return true;
  }

  @visibleForTesting
  static void debugReset() {
    endSession();
    _sessionEndListeners.clear();
    transportFactory = null;
  }
}

class _Listener {
  final int id;
  final void Function(Map<String, dynamic>) fn;
  _Listener(this.id, this.fn);
}

class _Channel {
  final Map<String, _Listener> listeners = {};
  void Function()? serverUnsub;
}

class StompTransportCallbacks {
  final void Function() onConnect;
  final void Function() onClosed;
  final void Function(String? body) onStompError;
  const StompTransportCallbacks({required this.onConnect, required this.onClosed, required this.onStompError});
}

/// Lớp mỏng bọc client STOMP để test thay được.
abstract class StompTransport {
  void activate();
  void deactivate();
  void Function() subscribe(String destination, void Function(String? body) onBody);
  void send(String destination, String body, Map<String, String> headers);
}

class RealStompTransport implements StompTransport {
  late final StompClient _client;

  RealStompTransport(StompTransportCallbacks cb, String url, String token, Duration reconnectDelay) {
    _client = StompClient(
      config: StompConfig(
        url: url,
        onConnect: (_) => cb.onConnect(),
        onStompError: (StompFrame f) => cb.onStompError(f.headers['message'] ?? f.body),
        onDisconnect: (_) => cb.onClosed(),
        onWebSocketDone: () => cb.onClosed(),
        onWebSocketError: (_) => cb.onClosed(),
        stompConnectHeaders: {'Authorization': 'Bearer $token', 'accept-version': '1.1,1.2'},
        webSocketConnectHeaders: {'Authorization': 'Bearer $token'},
        heartbeatIncoming: const Duration(seconds: 10),
        heartbeatOutgoing: const Duration(seconds: 10),
        connectionTimeout: const Duration(seconds: 8),
        reconnectDelay: reconnectDelay,
      ),
    );
  }

  @override
  void activate() => _client.activate();

  @override
  void deactivate() => _client.deactivate();

  @override
  void Function() subscribe(String destination, void Function(String? body) onBody) {
    final un = _client.subscribe(destination: destination, callback: (StompFrame f) => onBody(f.body));
    return () => un();
  }

  @override
  void send(String destination, String body, Map<String, String> headers) =>
      _client.send(destination: destination, body: body, headers: headers);
}
