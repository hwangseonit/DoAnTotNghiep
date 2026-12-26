// MOBILE-SYNC-4: chat lễ tân (vòng đời STOMP, tự nối lại, cách ly phiên), trợ lý AI (URL cấu hình, trích dẫn, mở gói qua M1)
// và thanh toán (trạng thái theo web, PayOS GIẢ) — API GIẢ (http.runWithClient + MockClient) và STOMP GIẢ (StompHub.transportFactory).
// Không mạng thật, không Java/DB/PayOS/Gemini thật.
import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tumed/screens/booking/service_booking_screen.dart';
import 'package:tumed/screens/chat/ai_chat_screen.dart';
import 'package:tumed/screens/chat/chat_screen.dart';
import 'package:tumed/screens/main/medical_record_detail_screen.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/screens/payment/appointment_payment_screen.dart';
import 'package:tumed/services/ai_chat_service.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/services/chat_background.dart';
import 'package:tumed/services/stomp_hub.dart';
import 'package:tumed/utils/ai_chat_rules.dart';
import 'package:tumed/utils/clinic_booking_rules.dart' show ServiceKind;
import 'package:tumed/utils/payment_rules.dart';

const tokenA = 'header.FAKE-JWT-A.sig';
const tokenB = 'header.FAKE-JWT-B.sig';

http.Response jsonRes(Object? body, [int status = 200]) =>
    http.Response.bytes(utf8.encode(json.encode(body)), status, headers: {'content-type': 'application/json'});

class Fake {
  final List<http.Request> requests = [];
  final Map<String, FutureOr<Object?> Function(http.Request)> routes;
  Fake(this.routes);
  MockClient get client => MockClient((req) async {
        requests.add(req);
        final h = routes['${req.method} ${req.url.path}'];
        if (h == null) return jsonRes({'message': 'not found'}, 404);
        final out = await h(req);
        return out is http.Response ? out : jsonRes(out);
      });
  List<http.Request> where(String m, String p) => requests.where((r) => r.method == m && r.url.path == p).toList();
}

/// STOMP giả: ghi lại SUBSCRIBE/UNSUBSCRIBE/SEND; test chủ động gọi connect/close/push.
class FakeTransport implements StompTransport {
  final StompTransportCallbacks cb;
  final String url;
  final String token;
  int activations = 0, deactivations = 0;
  final Map<String, void Function(String?)> subs = {};
  final List<String> subscribeLog = [], unsubLog = [];
  final List<Map<String, dynamic>> sent = [];
  FakeTransport(this.cb, this.url, this.token);

  @override
  void activate() => activations++;
  @override
  void deactivate() {
    deactivations++;
    subs.clear(); // socket đóng
  }
  @override
  void Function() subscribe(String destination, void Function(String? body) onBody) {
    subscribeLog.add(destination);
    subs[destination] = onBody;
    return () {
      unsubLog.add(destination);
      subs.remove(destination);
    };
  }

  @override
  void send(String destination, String body, Map<String, String> headers) =>
      sent.add({'destination': destination, 'body': json.decode(body), 'headers': headers});

  void connect() => cb.onConnect();
  void close() {
    subs.clear(); // máy chủ mất đăng ký theo socket
    cb.onClosed();
  }

  bool push(String dest, Map<String, dynamic> m) {
    final f = subs[dest];
    if (f == null) return false;
    f(json.encode(m));
    return true;
  }
}

final transports = <FakeTransport>[];
FakeTransport get tr => transports.last;

void installFakeStomp() {
  transports.clear();
  StompHub.transportFactory = (cb, url, token) {
    final t = FakeTransport(cb, url, token);
    transports.add(t);
    return t;
  };
}

Map<String, dynamic> userData(int id) => {
      'accessToken': id == 3 ? tokenA : tokenB,
      'userResponse': {'id': id, 'role': 'BENH_NHAN'},
    };

void loginPrefs(int userId) {
  SharedPreferences.setMockInitialValues({
    'access_token': userId == 3 ? tokenA : tokenB,
    'user_data': json.encode(userData(userId)),
    'is_logged_in': true,
  });
}

Future<void> settle(WidgetTester t, [int n = 10]) async {
  for (var i = 0; i < n; i++) {
    await t.pump(const Duration(milliseconds: 60));
  }
}

void bigScreen(WidgetTester t) {
  t.view.physicalSize = const Size(900, 2400);
  t.view.devicePixelRatio = 1.0;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
}

Map<String, dynamic> msg(int id, int room, int sender, String text) =>
    {'id': id, 'conversationId': room, 'senderId': sender, 'message': text, 'sentTime': '2026-11-18T09:00:0${id % 10}'};

Fake chatApi({Map<int, List<Map<String, dynamic>>>? rooms}) {
  final data = rooms ?? {1: [msg(1, 1, 2, 'Chào bạn')]};
  return Fake({
    'GET /api/conversations': (_) => {
          'data': [for (final id in data.keys) {'id': id, 'patientName': 'BN', 'responder': 'LE_TAN', 'isNewMessage': false}]
        },
    for (final e in data.entries)
      'GET /api/conversations/${e.key}/messages': (_) => {
            'data': {'messages': e.value, 'totalMessage': e.value.length, 'totalUnread': 0, 'lastReadId': 0, 'hasMoreOld': false}
          },
  });
}

void main() {
  setUp(() async {
    StompHub.debugReset();
    installFakeStomp();
    loginPrefs(3);
    await AuthService.logout(); // xóa cache phiên của test trước
    loginPrefs(3);
    transports.clear();
  });

  // ------------------------------------------------------------------ StompHub
  group('StompHub: đăng ký dùng chung, nối lại, cách ly phiên (như web FIX5)', () {
    test('đăng ký chờ gửi ở onConnect; một SUBSCRIBE mỗi đích; hủy từng purpose, purpose cuối mới UNSUBSCRIBE', () async {
      final got = <String>[];
      final cNen = StompHub.listen('/topic/chat/1', 'nen', (m) => got.add('nen:${m['id']}'));
      final cPhong = StompHub.listen('/topic/chat/1', 'phong', (m) => got.add('phong:${m['id']}'));
      final f = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      expect(tr.subscribeLog, isEmpty, reason: 'chưa kết nối thì chưa SUBSCRIBE');
      tr.connect();
      expect(await f, isTrue);
      expect(tr.subscribeLog, ['/topic/chat/1']);
      expect(tr.url, 'ws://localhost:8080/ws/websocket');
      expect(tr.token, tokenA);
      tr.push('/topic/chat/1', msg(5, 1, 2, 'x'));
      expect(got, ['nen:5', 'phong:5']);
      cPhong();
      expect(tr.unsubLog, isEmpty);
      tr.push('/topic/chat/1', msg(6, 1, 2, 'y'));
      expect(got.last, 'nen:6');
      cNen();
      expect(tr.unsubLog, ['/topic/chat/1']);
      expect(StompHub.snapshot()['destinations'], isEmpty);
    });

    test('mất kết nối → tự nối lại: đích còn người nghe được SUBSCRIBE lại; rời phòng lúc đang nối lại thì không đăng ký lại', () async {
      final got = <String>[];
      StompHub.listen('/topic/chat/1', 'nen', (m) => got.add('nen'));
      final cPhong = StompHub.listen('/topic/chat/2', 'phong', (m) => got.add('phong2'));
      final f = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      tr.connect();
      await f;
      expect(tr.subscribeLog, unorderedEquals(['/topic/chat/1', '/topic/chat/2']));
      tr.close();
      expect(StompHub.connected, isFalse);
      expect(StompHub.status.value, isFalse);
      cPhong(); // rời phòng 2 khi đang nối lại
      expect(tr.unsubLog, isEmpty, reason: 'đăng ký phía máy chủ đã mất theo socket');
      tr.subscribeLog.clear();
      tr.connect(); // thư viện tự nối lại
      expect(StompHub.connected, isTrue);
      expect(tr.subscribeLog, ['/topic/chat/1']);
      expect(tr.push('/topic/chat/1', msg(9, 1, 2, 'sau khi nối lại')), isTrue);
      expect(got, ['nen']);
      expect(transports.length, 1, reason: 'nối lại dùng cùng client, không mở client mới');
    });

    test('gọi lại cùng đích + purpose thay callback; hàm hủy CŨ không gỡ đăng ký mới', () async {
      final got = <String>[];
      final old = StompHub.listen('/topic/appointments.7', 'thanh-toan', (m) => got.add('old'));
      StompHub.listen('/topic/appointments.7', 'thanh-toan', (m) => got.add('new'));
      final f = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      tr.connect();
      await f;
      old();
      tr.push('/topic/appointments.7', {'event': 'PAYMENT_SUCCESS'});
      expect(got, ['new']);
      expect(tr.unsubLog, isEmpty);
    });

    test('endSession (đăng xuất/đổi tài khoản): đóng client, xóa mọi đăng ký và hàng chờ; sự kiện, hàm hủy của phiên cũ bị bỏ', () async {
      final got = <String>[];
      final cOld = StompHub.listen('/topic/chat/1', 'nen', (m) => got.add('A'));
      final pending = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      final a = tr;
      a.connect();
      await pending;
      final s0 = StompHub.session;
      // một đăng ký đang chờ (chưa kết nối) ở phiên cũ
      StompHub.endSession();
      expect(StompHub.session, s0 + 1);
      expect(a.deactivations, 1);
      expect(StompHub.snapshot()['destinations'], isEmpty);
      expect(StompHub.connected, isFalse);
      // phiên B
      loginPrefs(4);
      await AuthService.logout();
      loginPrefs(4);
      StompHub.listen('/topic/chat/16', 'nen', (m) => got.add('B'));
      final fb = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      final b = tr;
      expect(identical(a, b), isFalse);
      expect(b.token, tokenB);
      // client cũ còn gọi lại: bị bỏ qua
      a.connect();
      a.push('/topic/chat/1', msg(1, 1, 2, 'tin phòng A'));
      expect(StompHub.connected, isFalse);
      b.connect();
      await fb;
      cOld(); // hàm hủy phiên cũ không làm gì
      expect(b.subscribeLog, ['/topic/chat/16']);
      expect(b.unsubLog, isEmpty);
      b.push('/topic/chat/16', msg(2, 16, 2, 'tin phòng B'));
      expect(got, ['B']);
    });

    test('chờ kết nối bị hủy khi phiên kết thúc; lỗi STOMP chỉ giữ MÃ đã lọc', () async {
      final f = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      StompHub.endSession();
      expect(await f, isFalse);
      expect(StompHub.errorCodeOf('CHAT_403: không có quyền đọc phòng 9 (Bearer abc.def.ghi)'), 'CHAT_403');
      expect(StompHub.errorCodeOf('Failed to send message'), isNull);
      final f2 = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      tr.cb.onStompError('CHAT_403: phòng 9, token header.secret.sig');
      expect(StompHub.lastErrorCode, 'CHAT_403');
      tr.connect();
      await f2;
    });

    test('gửi tin: SEND /app/chat.send kèm JWT của phiên; chưa kết nối được thì báo lỗi, không gửi', () async {
      final f = StompHub.ensureConnected(timeout: const Duration(seconds: 2));
      await Future<void>.delayed(Duration.zero);
      tr.connect();
      await f;
      await StompHub.send('/app/chat.send', {'conversationId': 1, 'senderId': 3, 'message': 'xin chào'});
      expect(tr.sent.single['destination'], '/app/chat.send');
      expect((tr.sent.single['headers'] as Map)['Authorization'], 'Bearer $tokenA');
      expect((tr.sent.single['body'] as Map)['conversationId'], 1);
      StompHub.endSession();
      expect(await StompHub.ensureConnected(timeout: const Duration(milliseconds: 50)), isFalse);
    });
  });

  // ------------------------------------------------------------------ ChatScreen + ChatBackground
  group('Chat lễ tân trên màn (API + STOMP giả)', () {
    testWidgets('nhận/gửi hai chiều, nối lại thì nạp bù tin, rời màn chỉ gỡ đăng ký "phong"', (t) async {
      bigScreen(t);
      final api = chatApi();
      await http.runWithClient(() async {
        StompHub.listen('/topic/chat/1', 'nen', (_) {}); // chat nền đang chạy
        await t.pumpWidget(const MaterialApp(home: ChatScreen()));
        await settle(t, 4);
        tr.connect();
        await settle(t);
        expect(find.text('Chào bạn'), findsOneWidget);
        expect(tr.subscribeLog, ['/topic/chat/1']);
        expect((StompHub.snapshot()['destinations'] as Map)['/topic/chat/1']['purposes'], ['nen', 'phong']);
        // lễ tân → bệnh nhân
        tr.push('/topic/chat/1', msg(2, 1, 2, 'Lễ tân trả lời'));
        await settle(t, 3);
        expect(find.text('Lễ tân trả lời'), findsOneWidget);
        // bệnh nhân → lễ tân
        await t.enterText(find.byKey(const Key('chat-input')), 'Tôi muốn hỏi giờ khám');
        await t.tap(find.byKey(const Key('chat-send')));
        await settle(t, 3);
        expect(tr.sent.single['destination'], '/app/chat.send');
        expect((tr.sent.single['body'] as Map)['message'], 'Tôi muốn hỏi giờ khám');
        expect((tr.sent.single['body'] as Map)['conversationId'], 1);
        tr.push('/topic/chat/1', msg(3, 1, 3, 'Tôi muốn hỏi giờ khám')); // máy chủ phát lại
        tr.push('/topic/chat/1', msg(3, 1, 3, 'Tôi muốn hỏi giờ khám')); // trùng id → bỏ
        await settle(t, 3);
        expect(find.text('Tôi muốn hỏi giờ khám'), findsOneWidget);
        // mất kết nối → banner; nối lại → đăng ký lại + nạp bù
        tr.close();
        await settle(t, 2);
        expect(find.byKey(const Key('chat-reconnecting')), findsOneWidget);
        final before = api.where('GET', '/api/conversations/1/messages').length;
        tr.connect();
        await settle(t);
        expect(find.byKey(const Key('chat-reconnecting')), findsNothing);
        expect(tr.subscribeLog.where((d) => d == '/topic/chat/1').length, 2);
        expect(api.where('GET', '/api/conversations/1/messages').length, before + 1);
        // rời màn
        await t.pumpWidget(const MaterialApp(home: SizedBox()));
        await settle(t, 2);
        expect((StompHub.snapshot()['destinations'] as Map)['/topic/chat/1']['purposes'], ['nen']);
        expect(tr.unsubLog, isEmpty);
      }, () => api.client);
    });

    testWidgets('đổi tài khoản A → B trong cùng tiến trình: chat nền chỉ nghe phòng của B; tin phòng A không tới', (t) async {
      final apiA = chatApi(rooms: {1: [msg(1, 1, 2, 'A')]});
      await http.runWithClient(() async {
        final started = ChatBackground.start();
        await settle(t, 3);
        tr.connect();
        await settle(t, 3);
        await started;
      }, () => apiA.client);
      expect(ChatBackground.rooms, [1]);
      final a = tr;
      expect(a.subscribeLog, ['/topic/chat/1']);
      final staleA = a.subs['/topic/chat/1']!; // callback của phiên A (giả lập khung đến muộn)
      await AuthService.logout();
      expect(ChatBackground.rooms, isEmpty);
      expect(a.deactivations, 1);
      // B đăng nhập
      loginPrefs(4);
      final apiB = chatApi(rooms: {16: [msg(7, 16, 2, 'B')]});
      await http.runWithClient(() async {
        final started = ChatBackground.start();
        await settle(t, 3);
        tr.connect();
        await settle(t, 3);
        await started;
      }, () => apiB.client);
      final b = tr;
      expect(identical(a, b), isFalse);
      expect(b.token, tokenB);
      expect(ChatBackground.rooms, [16]);
      expect(b.subscribeLog, ['/topic/chat/16']);
      expect(a.push('/topic/chat/1', msg(9, 1, 2, 'tin cho A')), isFalse, reason: 'client A đã đóng');
      staleA(json.encode(msg(9, 1, 2, 'tin cho A đến muộn')));
      await t.pump(const Duration(milliseconds: 100));
      final prefs = await SharedPreferences.getInstance();
      expect(prefs.getBool('has_new_chat_badge') ?? false, isFalse, reason: 'khung muộn của phiên A không bật chấm đỏ cho B');
      expect(apiB.requests.every((r) => r.headers['Authorization'] == 'Bearer $tokenB'), isTrue);
    });
  });

  // ------------------------------------------------------------------ AI
  group('Trợ lý AI (chatbot giả, hợp đồng web aiService)', () {
    Map<String, dynamic> aiReply({int conv = 41}) => {
          'response': 'Gói khám tổng quát phù hợp với bạn [S1].',
          'sources': [
            {'id': 'S1', 'document_name': 'Huong_dan_kham_suc_khoe', 'page': 3, 'content': '...', 'pdf_filename': 'Huong dan.pdf', 'cited': true}
          ],
          'retrieved': [
            {'document_name': 'Tai_lieu_khac', 'page': 7, 'content': '...', 'cited': false}
          ],
          'needs_appointment': true,
          'recommended_doctors': [],
          'recommended_services': [
            {'service_id': 2, 'service_name': 'Gói khám tổng quát', 'service_type': 'GOI', 'kind': 'package', 'kind_label': 'Gói khám sức khỏe', 'price': 1500000, 'version_id': 5, 'slots_status': 'ok'},
            {'service_id': 12, 'service_name': 'Xét nghiệm CBC', 'service_type': 'XET_NGHIEM', 'kind': 'lab', 'kind_label': 'Xét nghiệm', 'price': 120000, 'slots_status': 'closed'},
          ],
          'conversation_id': conv,
          'conversation_name': 'Khám tổng quát',
          'grounded': true,
          'evidence_expected': true,
        };

    test('URL từ cấu hình (mặc định localhost:8000, không còn máy chủ cũ); body gửi user_id TÀI KHOẢN + token + conversation_id', () async {
      expect(AIChatService.baseUrl, 'http://localhost:8000');
      final seen = <Map<String, dynamic>>[];
      final client = MockClient((req) async {
        expect(req.url.toString(), 'http://localhost:8000/api/chat');
        expect(req.headers.containsKey('X-User-Id'), isFalse);
        seen.add(json.decode(req.body) as Map<String, dynamic>);
        return jsonRes(aiReply());
      });
      final svc = AIChatService(client: client);
      final r1 = await svc.sendMessage(message: 'Tôi muốn khám tổng quát', conversationHistory: []);
      await svc.sendMessage(message: 'Giá bao nhiêu?', conversationHistory: [], conversationId: r1.conversationId);
      expect(seen[0]['user_id'], 3);
      expect(seen[0]['token'], tokenA);
      expect(seen[0]['conversation_id'], isNull);
      expect(seen[1]['conversation_id'], 41);
      expect(r1.recommendedServices.first.isPackage, isTrue);
      expect(r1.retrieved!.single.cited, isFalse);
    });

    test('quy tắc: tách nguồn, thiếu căn cứ, đích đặt lịch, link PDF, giá dự kiến', () {
      const cited = AISource(id: 'S1', documentName: 'A', page: 2);
      const notCited = AISource(documentName: 'B', page: 4, cited: false);
      final legacy = splitSources([cited, notCited], null);
      expect(legacy.legacy, isTrue);
      expect(legacy.cited.length, 2);
      final now = splitSources([cited, notCited], [const AISource(documentName: 'C', page: 1, cited: false)]);
      expect(now.cited.map((s) => s.documentName), ['A']);
      expect(now.related.map((s) => s.documentName), ['B', 'C']);
      expect(showNoEvidenceNotice(isAssistant: true, grounded: false, evidenceExpected: true), isTrue);
      expect(showNoEvidenceNotice(isAssistant: true, grounded: false, evidenceExpected: false), isFalse);
      expect(showNoEvidenceNotice(isAssistant: true, grounded: true), isFalse);
      final legacyPkg = bookingTargetOf(const AIRecommendedService(serviceId: 4, serviceName: 'G', versionId: 9));
      expect([legacyPkg.package, legacyPkg.id], [true, 4]);
      final lab = bookingTargetOf(const AIRecommendedService(serviceId: 12, serviceName: 'CBC', serviceType: 'XET_NGHIEM', kind: 'lab'));
      expect([lab.package, lab.lab, lab.id], [false, true, 12]);
      expect(sourcePdfFilename(const AISource(documentName: 'Tai_lieu_structure', page: 1)), 'Tai_lieu.pdf');
      expect(buildAiPdfUrl('http://10.0.2.2:18001', 'Huong dan.pdf', 3), 'http://10.0.2.2:18001/api/pdfs/Huong%20dan.pdf#page=3');
      expect(aiPriceText(const AIRecommendedService(serviceName: 'x', price: 1500000, kindLabel: 'Gói')), '1.500.000đ (dự kiến)');
    });

    testWidgets('màn AI: hiện nguồn được trích + tài liệu liên quan; thẻ gói mở M1 đúng gói; mục tạm ngừng không có nút; không log nội dung', (t) async {
      bigScreen(t);
      final bodies = <Map<String, dynamic>>[];
      final client = MockClient((req) async {
        bodies.add(json.decode(req.body) as Map<String, dynamic>);
        return jsonRes(aiReply());
      });
      final printed = <String>[];
      await runZoned(() async {
        await t.pumpWidget(MaterialApp(home: AIChatScreen(service: AIChatService(client: client))));
        await t.enterText(find.byKey(const Key('ai-input')), 'Tôi muốn khám tổng quát');
        await t.tap(find.byKey(const Key('ai-send')));
        await settle(t);
        // Không hiển thị nguồn/tài liệu trích dẫn và mã [S1] (yêu cầu 18/11)
        expect(find.byKey(const Key('ai-sources-cited')), findsNothing);
        expect(find.byKey(const Key('ai-sources-related')), findsNothing);
        expect(find.textContaining('Huong_dan_kham_suc_khoe'), findsNothing);
        expect(find.textContaining('Tai_lieu_khac'), findsNothing);
        expect(find.textContaining('[S1]'), findsNothing);
        expect(find.textContaining('Gói khám tổng quát phù hợp với bạn'), findsOneWidget);
        expect(find.text('Gói khám tổng quát'), findsOneWidget);
        expect(find.text('1.500.000đ (dự kiến)'), findsOneWidget);
        expect(find.byKey(const Key('ai-book-service-12')), findsNothing);
        expect(find.text('Mục này đang tạm ngừng nhận đặt trực tuyến.'), findsOneWidget);
        // tin thứ hai giữ cùng phòng AI
        await t.enterText(find.byKey(const Key('ai-input')), 'Giá bao nhiêu?');
        await t.tap(find.byKey(const Key('ai-send')));
        await settle(t);
        expect(bodies[1]['conversation_id'], 41);
        await settle(t, 30); // thẻ có ảnh làm danh sách dài hơn khung: chờ hoạt cảnh tự cuộn xuống cuối kết thúc trước khi bấm
        // mở gói qua luồng M1
        final b = find.byKey(const Key('ai-book-package-2')).first;
        await t.ensureVisible(b);
        await settle(t, 3);
        final c = t.getCenter(b);
        final size = t.view.physicalSize / t.view.devicePixelRatio;
        expect(c.dy > 0 && c.dy < size.height && c.dx > 0 && c.dx < size.width, isTrue, reason: 'nút nằm trong khung nhìn: $c / $size');
        await t.tap(b);
        await settle(t, 12);
        final sel = t.widget<PatientSelectionScreen>(find.byType(PatientSelectionScreen));
        expect(sel.preselectPackageId, 2);
        expect(sel.nextScreen, isNull);
      }, zoneSpecification: ZoneSpecification(print: (_, __, ___, line) => printed.add(line)));
      final all = printed.join('\n');
      expect(all.contains('khám tổng quát'), isFalse);
      expect(all.contains(tokenA), isFalse);
    });

    testWidgets('mục dịch vụ/xét nghiệm đang mở → M2 với dịch vụ chọn sẵn', (t) async {
      bigScreen(t);
      final reply = aiReply()..['recommended_services'] = [
          {'service_id': 12, 'service_name': 'Xét nghiệm CBC', 'service_type': 'XET_NGHIEM', 'kind': 'lab', 'kind_label': 'Xét nghiệm', 'price': 120000, 'slots_status': 'ok'}
        ];
      final client = MockClient((req) async => jsonRes(reply));
      await t.pumpWidget(MaterialApp(home: AIChatScreen(service: AIChatService(client: client))));
      await t.enterText(find.byKey(const Key('ai-input')), 'xét nghiệm máu');
      await t.tap(find.byKey(const Key('ai-send')));
      await settle(t);
      await t.ensureVisible(find.byKey(const Key('ai-book-service-12')));
      await t.tap(find.byKey(const Key('ai-book-service-12')));
      await settle(t, 4);
      final sel = t.widget<PatientSelectionScreen>(find.byType(PatientSelectionScreen));
      final next = sel.nextScreen!(1, 'BN') as ServiceBookingScreen;
      expect([next.kind, next.preselectServiceId], [ServiceKind.lab, 12]);
    });

    testWidgets('đăng xuất khi màn AI còn mở: bỏ hội thoại và phòng AI của phiên cũ', (t) async {
      bigScreen(t);
      final bodies = <Map<String, dynamic>>[];
      final client = MockClient((req) async {
        bodies.add(json.decode(req.body) as Map<String, dynamic>);
        return jsonRes(aiReply());
      });
      await t.pumpWidget(MaterialApp(home: AIChatScreen(service: AIChatService(client: client))));
      await t.enterText(find.byKey(const Key('ai-input')), 'câu của A');
      await t.tap(find.byKey(const Key('ai-send')));
      await settle(t);
      expect(find.text('câu của A'), findsOneWidget);
      await AuthService.logout();
      await settle(t, 2);
      expect(find.text('câu của A'), findsNothing);
      loginPrefs(4);
      await t.enterText(find.byKey(const Key('ai-input')), 'câu của B');
      await t.tap(find.byKey(const Key('ai-send')));
      await settle(t);
      expect(bodies.last['conversation_id'], isNull);
      expect(bodies.last['user_id'], 4);
      expect(bodies.last['token'], tokenB);
    });
  });

  // ------------------------------------------------------------------ Thanh toán
  group('Thanh toán theo web (API giả, PayOS GIẢ)', () {
    test('quy tắc: nhãn hóa đơn/phương thức, tiền chưa xác định, còn lại, QR chỉ khi chờ thanh toán, sự kiện thành công', () {
      expect(invoiceStatusText('THANH_TOAN_MOT_PHAN'), 'Thanh toán một phần');
      expect(invoiceStatusText('DA_THANH_TOAN'), 'Đã thanh toán');
      expect(invoiceStatusText(null), '--');
      expect(paymentMethodText('CHUYEN_KHOAN'), 'Chuyển khoản');
      expect(moneyOrUnknown(null), 'Chưa xác định');
      expect(moneyOrUnknown(250000), '250.000 đ');
      expect(remainingAmount(300000, 100000), 200000);
      expect(remainingAmount(300000, 300000), isNull);
      expect(remainingAmount(null, 1), isNull);
      expect(shouldShowPaymentQr('CHO_THANH_TOAN'), isTrue);
      expect(shouldShowPaymentQr('DA_XAC_NHAN'), isFalse);
      expect(isPaymentSuccessEvent({'event': 'PAYMENT_SUCCESS'}), isTrue);
      expect(isPaymentSuccessEvent({'event': 'SUCCESS'}), isTrue);
      expect(isPaymentSuccessEvent({'eventType': 'PAYMENT_SUCCESS'}), isTrue);
      expect(isPaymentSuccessEvent({'event': 'PAYMENT_FAILED'}), isFalse);
    });

    Map<String, dynamic> record() => {
          'id': 5, 'code': 'PK5', 'status': 'HOAN_THANH', 'patientName': 'BN thử', 'labOrders': [],
        };

    testWidgets('chi tiết phiếu: mục hóa đơn như web InvoiceModal (một phần, còn lại); chưa có; lỗi + thử lại', (t) async {
      bigScreen(t);
      var mode = 'partial';
      final api = Fake({
        'GET /api/medical-record/5': (_) => {'data': record()},
        'GET /api/prescriptions/medical-record/5': (_) => {'data': 'DT_404'},
        'GET /api/medical-record/5/invoice': (_) {
          if (mode == 'error') return jsonRes({'message': 'x'}, 500);
          if (mode == 'none') return {'data': null};
          return {
            'data': {'id': 9, 'code': 'HD9', 'paymentMethod': 'TIEN_MAT', 'status': 'THANH_TOAN_MOT_PHAN', 'totalAmount': 300000, 'paidAmount': 100000, 'date': '2026-11-18T08:00:00'}
          };
        },
      });
      await http.runWithClient(() async {
        await t.pumpWidget(const MaterialApp(home: MedicalRecordDetailScreen(recordId: 5)));
        await settle(t);
        expect(find.descendant(of: find.byKey(const Key('inv-status')), matching: find.text('Thanh toán một phần')), findsOneWidget);
        expect(find.descendant(of: find.byKey(const Key('inv-remaining')), matching: find.text('200.000 đ')), findsOneWidget);
        expect(find.text('Tiền mặt'), findsOneWidget);
        mode = 'error';
        await t.pumpWidget(const MaterialApp(home: SizedBox()));
        await t.pumpWidget(const MaterialApp(home: MedicalRecordDetailScreen(recordId: 5)));
        await settle(t);
        expect(find.byKey(const Key('inv-error')), findsOneWidget);
        mode = 'none';
        await t.ensureVisible(find.byKey(const Key('inv-retry')));
        await t.tap(find.byKey(const Key('inv-retry')));
        await settle(t);
        expect(find.byKey(const Key('inv-empty')), findsOneWidget);
      }, () => api.client);
    });

    testWidgets('màn lịch hẹn: QR chỉ khi CHO_THANH_TOAN; PayOS GIẢ báo thành công → tải lại, hết QR, gỡ đúng đăng ký của màn', (t) async {
      bigScreen(t);
      var status = 'CHO_THANH_TOAN';
      final api = Fake({
        'GET /api/appointments/7': (_) => {
              'data': {'id': 7, 'status': status, 'qr': status == 'CHO_THANH_TOAN' ? 'payos-qr-gia' : null, 'date': '2026-11-20', 'time': '08:00', 'totalAmount': 200000, 'patientResponse': {'fullName': 'BN thử'}}
            },
      });
      await http.runWithClient(() async {
        StompHub.listen('/topic/chat/1', 'nen', (_) {});
        await t.pumpWidget(const MaterialApp(home: AppointmentPaymentScreen(appointmentId: 7, reloadDelay: Duration(milliseconds: 100))));
        await settle(t, 3);
        tr.connect();
        await settle(t, 3);
        expect(find.byKey(const Key('pay-qr')), findsOneWidget);
        expect(tr.subscribeLog, unorderedEquals(['/topic/chat/1', '/topic/appointments.7']));
        // sự kiện không phải thành công: bỏ qua
        tr.push('/topic/appointments.7', {'event': 'PAYMENT_PENDING', 'message': 'x', 'appointmentId': 7});
        await settle(t, 3);
        expect(find.byKey(const Key('pay-success')), findsNothing);
        // PayOS GIẢ: Java phát PaymentEvent PAYMENT_SUCCESS
        status = 'DA_XAC_NHAN';
        tr.push('/topic/appointments.7', {'event': 'PAYMENT_SUCCESS', 'message': 'Payment successful for appointment', 'appointmentId': 7});
        await settle(t, 3);
        expect(find.byKey(const Key('pay-success')), findsOneWidget);
        await t.pump(const Duration(milliseconds: 200));
        await settle(t);
        expect(api.where('GET', '/api/appointments/7').length, 2);
        expect(find.byKey(const Key('pay-qr')), findsNothing);
        expect(find.descendant(of: find.byKey(const Key('pay-status')), matching: find.text('Đã xác nhận')), findsOneWidget);
        expect(tr.unsubLog, ['/topic/appointments.7']);
        expect((StompHub.snapshot()['destinations'] as Map).keys, ['/topic/chat/1']);
        await t.pumpWidget(const MaterialApp(home: SizedBox()));
        await settle(t, 3);
      }, () => api.client);
    });

    testWidgets('rời màn trước khi có sự kiện: chỉ gỡ đăng ký thanh toán của màn; lịch đã xác nhận không có QR', (t) async {
      bigScreen(t);
      final api = Fake({
        'GET /api/appointments/8': (_) => {'data': {'id': 8, 'status': 'DA_XAC_NHAN', 'date': '2026-11-20', 'time': '09:00', 'totalAmount': null}},
      });
      await http.runWithClient(() async {
        StompHub.listen('/topic/chat/1', 'nen', (_) {});
        await t.pumpWidget(const MaterialApp(home: AppointmentPaymentScreen(appointmentId: 8)));
        await settle(t, 3);
        tr.connect();
        await settle(t, 3);
        expect(find.byKey(const Key('pay-qr-section')), findsNothing);
        expect(find.descendant(of: find.byKey(const Key('pay-total')), matching: find.text('Chưa xác định')), findsOneWidget);
        await t.pumpWidget(const MaterialApp(home: SizedBox()));
        await settle(t, 2);
        expect(tr.unsubLog, ['/topic/appointments.8']);
        expect((StompHub.snapshot()['destinations'] as Map).keys, ['/topic/chat/1']);
      }, () => api.client);
    });
  });
}
