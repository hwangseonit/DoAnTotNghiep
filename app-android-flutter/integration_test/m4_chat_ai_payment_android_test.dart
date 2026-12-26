// MOBILE-SYNC-4: nghiệm thu trên Android emulator, MỘT lượt, môi trường THỬ: Java thử 10.0.2.2:18080 (pk_d8pkg_trial),
// chatbot hiện có (BGE-M3 + FAISS + Gemini) 10.0.2.2:18001 trỏ Java thử, trợ lý máy host 10.0.2.2:18098 (đóng vai lễ tân qua
// STOMP thật, bật/tắt mạng emulator, cấp mật khẩu thử một lần). Ghi DB thử: tin chat + phòng AI (cho phép trên DB thử).
// KHÔNG tạo lịch hẹn, KHÔNG gọi PayOS thật (sự kiện PayOS GIẢ phát cục bộ trên đăng ký thật). Log chỉ in mã/ID.
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_markdown/flutter_markdown.dart';
import 'package:tumed/widgets/typing_indicator.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart';
import 'package:http/http.dart' as http;
import 'package:integration_test/integration_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tumed/screens/booking/package_booking_screen.dart';
import 'package:tumed/screens/chat/ai_chat_screen.dart';
import 'package:tumed/screens/chat/chat_screen.dart';
import 'package:tumed/screens/main/main_navigation_screen.dart';
import 'package:tumed/screens/main/medical_record_detail_screen.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/screens/payment/appointment_payment_screen.dart';
import 'package:tumed/services/ai_chat_service.dart';
import 'package:tumed/services/api_endpoints.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/services/chat_background.dart';
import 'package:tumed/services/stomp_hub.dart';
import 'package:tumed/services/websocket_service.dart';
import 'package:tumed/utils/app_colors.dart';
import 'package:tumed/utils/clinic_booking_rules.dart' show appointmentStatusText;
import 'package:tumed/utils/payment_rules.dart';

const nonce = String.fromEnvironment('ACCEPT_NONCE');
const helper = String.fromEnvironment('ACCEPT_HELPER', defaultValue: 'http://10.0.2.2:18098');

void mark(String s) => debugPrint('M4ACCEPT $s');

Future<void> pumpFor(WidgetTester t, int ms) async {
  final end = DateTime.now().add(Duration(milliseconds: ms));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 200));
  }
}

Future<void> pumpUntil(WidgetTester t, bool Function() ok, String what, {int seconds = 30}) async {
  final end = DateTime.now().add(Duration(seconds: seconds));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 250));
    if (ok()) return;
  }
  // Chẩn đoán (không in nội dung tin/câu hỏi): trạng thái tải, thông báo lỗi của app, đăng ký STOMP
  final err = find.byKey(const Key('chat-error')).evaluate().map((e) => (e.widget as Text).data).join('|');
  mark('DIAG wait="$what" loading=${find.byType(CircularProgressIndicator).evaluate().length} chatError="$err" '
      'connected=${StompHub.connected} lastErr=${StompHub.lastErrorCode} dests=${(StompHub.snapshot()['destinations'] as Map).map((k, v) => MapEntry(k, (v as Map)['purposes']))}');
  mark('SHOT fail-${what.hashCode.abs()}');
  await pumpFor(t, 6000);
  throw TestFailure('Hết thời gian chờ: $what');
}

/// Dựng màn mới. GetMaterialApp dùng chung GlobalKey navigator (Get.key): thay app trong CÙNG khung hình thì Flutter chuyển nguyên
/// navigator cũ sang (giữ màn cũ). Chèn một khung trống để navigator cũ bị hủy hẳn.
Future<void> showApp(WidgetTester t, Widget home) async {
  await t.pumpWidget(const SizedBox());
  await t.pump(const Duration(milliseconds: 100));
  await t.pumpWidget(GetMaterialApp(key: UniqueKey(), home: home));
  await t.pump(const Duration(milliseconds: 200));
}

Future<void> shot(WidgetTester t, String name) async {
  await pumpFor(t, 600);
  mark('SHOT $name');
  await pumpFor(t, 6000);
}

/// Gọi trợ lý máy host. Trả JSON; lỗi HTTP → TestFailure.
Future<Map<String, dynamic>> rpc(String path, [Map<String, String>? q]) async {
  final uri = Uri.parse('$helper/$nonce/$path').replace(queryParameters: q);
  final r = await http.get(uri).timeout(const Duration(seconds: 150));
  if (r.statusCode != 200) throw TestFailure('helper $path → HTTP ${r.statusCode}');
  return json.decode(utf8.decode(r.bodyBytes)) as Map<String, dynamic>;
}

Future<void> login(String acc) async {
  final c = await rpc('cred', {'acc': acc});
  final res = await AuthService.login(c['u'] as String, c['p'] as String);
  c.clear();
  expect(res['success'], isTrue, reason: 'đăng nhập $acc');
}

Map<String, dynamic> dest(String d) => ((StompHub.snapshot()['destinations'] as Map)[d] as Map?)?.cast<String, dynamic>() ?? {};
List purposes(String d) => (dest(d)['purposes'] as List?) ?? const [];

Future<Map<String, dynamic>> apiGet(String url) async {
  final r = await http.get(Uri.parse(url), headers: await AuthService.getAuthHeaders());
  expect(r.statusCode, 200, reason: url);
  return json.decode(utf8.decode(r.bodyBytes)) as Map<String, dynamic>;
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('M4: chat lễ tân hai chiều + nối lại + rời phòng + đổi tài khoản; trợ lý AI (trích dẫn, mở gói M1); thanh toán (PayOS giả)',
      timeout: const Timeout(Duration(minutes: 20)), (t) async {
    expect(ApiEndpoints.baseUrl, 'http://10.0.2.2:18080');
    expect(AIChatService.baseUrl, 'http://10.0.2.2:18001');
    mark('START base=${ApiEndpoints.baseUrl} ai=${AIChatService.baseUrl}');
    final tag = DateTime.now().millisecondsSinceEpoch.toString();
    await rpc('staff/prepare');

    // ================= a) đăng nhập A, chat nền =================
    await login('A');
    expect(await AuthService.getCurrentUserId(), 3);
    await showApp(t, const MainNavigationScreen());
    await pumpUntil(t, () => ChatBackground.rooms.contains(1) && StompHub.connected, 'chat nền phòng 1 + kết nối', seconds: 40);
    await pumpUntil(t, () => dest('/topic/chat/1')['active'] == true, 'đăng ký /topic/chat/1 trên máy chủ');
    mark('STEP a-login-background PASS rooms=${ChatBackground.rooms} purposes=${purposes('/topic/chat/1')}');

    // ================= b) mở chat, nhận/gửi hai chiều =================
    await showApp(t, const ChatScreen());
    await pumpUntil(t, () => find.byKey(const Key('chat-input')).evaluate().isNotEmpty && purposes('/topic/chat/1').contains('phong'), 'màn chat phòng 1');
    final toPatient = 'M4 le tan gui benh nhan $tag';
    final sentByStaff = await rpc('staff/send', {'room': '1', 'text': toPatient});
    await pumpUntil(t, () => find.text(toPatient).evaluate().isNotEmpty, 'tin lễ tân hiện trên app', seconds: 30);
    mark('STEP b-chat-receive PASS msgId=${sentByStaff['id']}');
    final toStaff = 'M4 benh nhan gui le tan $tag';
    final expectFuture = rpc('staff/expect', {'room': '1', 'text': toStaff, 'ms': '30000'});
    await t.enterText(find.byKey(const Key('chat-input')), toStaff);
    await t.tap(find.byKey(const Key('chat-send')));
    final got = await expectFuture;
    expect(got['ok'], isTrue);
    expect(got['senderId'], 3, reason: 'Java gán người gửi theo JWT');
    await pumpUntil(t, () => find.text(toStaff).evaluate().isNotEmpty, 'tin của mình hiện sau khi máy chủ phát lại');
    expect(find.text(toStaff), findsOneWidget, reason: 'không trùng tin');
    mark('STEP c-chat-send PASS msgId=${got['id']} senderId=${got['senderId']}');
    await shot(t, 'chat-two-way');

    // ================= d) mất mạng → tự nối lại =================
    await rpc('net/cycle', {'on_after': '30000'}); // trợ lý tắt mạng sau 1 s, tự bật lại sau 30 s
    await pumpUntil(t, () => !StompHub.connected, 'mất kết nối', seconds: 25);
    await pumpUntil(t, () => find.byKey(const Key('chat-reconnecting')).evaluate().isNotEmpty, 'banner đang kết nối lại', seconds: 5);
    await shot(t, 'chat-reconnecting');
    await pumpUntil(t, () => StompHub.connected && dest('/topic/chat/1')['active'] == true, 'tự nối lại + đăng ký lại', seconds: 120);
    final afterReconnect = 'M4 sau khi noi lai $tag';
    await rpc('staff/send', {'room': '1', 'text': afterReconnect});
    await pumpUntil(t, () => find.text(afterReconnect).evaluate().isNotEmpty, 'tin sau khi nối lại', seconds: 30);
    mark('STEP d-reconnect PASS');

    // ================= e) rời phòng lúc đang nối lại =================
    await rpc('net/cycle', {'on_after': '20000'});
    await pumpUntil(t, () => !StompHub.connected, 'mất kết nối lần 2', seconds: 18);
    await showApp(t, const Scaffold(body: Text('đã rời phòng')));
    await pumpFor(t, 500);
    expect(StompHub.connected, isFalse, reason: 'vẫn đang mất kết nối khi rời phòng');
    expect(purposes('/topic/chat/1').contains('phong'), isFalse, reason: 'rời phòng khi đang nối lại → bỏ đăng ký phong');
    await pumpUntil(t, () => StompHub.connected && dest('/topic/chat/1')['active'] == true, 'nối lại lần 2', seconds: 120);
    expect(purposes('/topic/chat/1'), isNot(contains('phong')));
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool('has_new_chat_badge', false);
    await rpc('staff/send', {'room': '1', 'text': 'M4 chat nen sau khi roi phong $tag'});
    await pumpUntil(t, () => prefs.getBool('has_new_chat_badge') == true, 'chat nền vẫn nhận tin sau khi rời phòng', seconds: 30);
    mark('STEP e-leave-while-reconnecting PASS purposes=${purposes('/topic/chat/1')}');

    // ================= f) đổi tài khoản A → B =================
    await AuthService.logout();
    expect(StompHub.connected, isFalse);
    expect((StompHub.snapshot()['destinations'] as Map), isEmpty);
    expect(ChatBackground.rooms, isEmpty);
    await login('B');
    expect(await AuthService.getCurrentUserId(), 15);
    await showApp(t, const MainNavigationScreen());
    await pumpUntil(t, () => ChatBackground.rooms.isNotEmpty && StompHub.connected, 'chat nền của B', seconds: 40);
    expect(ChatBackground.rooms, [32]);
    await pumpUntil(t, () => dest('/topic/chat/32')['active'] == true, 'đăng ký phòng 32');
    expect(dest('/topic/chat/1'), isEmpty);
    await prefs.setBool('has_new_chat_badge', false);
    await rpc('staff/send', {'room': '1', 'text': 'M4 tin cho A khi B dang nhap $tag'});
    await pumpFor(t, 5000);
    expect(prefs.getBool('has_new_chat_badge') ?? false, isFalse, reason: 'B không nhận tin phòng của A');
    final toB = 'M4 le tan gui B $tag';
    await showApp(t, const ChatScreen());
    await pumpUntil(t, () => purposes('/topic/chat/32').contains('phong'), 'màn chat của B mở phòng 32');
    expect(find.text(toPatient), findsNothing, reason: 'không còn tin của A trên màn B');
    await rpc('staff/send', {'room': '32', 'text': toB});
    await pumpUntil(t, () => find.text(toB).evaluate().isNotEmpty, 'B nhận tin phòng 32', seconds: 30);
    mark('STEP f-switch-account PASS roomsB=${ChatBackground.rooms}');
    await shot(t, 'chat-account-b');
    await AuthService.logout();

    // ================= g) trợ lý AI: chatbot thật (Gemini) =================
    await login('A2');
    await showApp(t, const AIChatScreen());
    await pumpFor(t, 500);
    await t.enterText(find.byKey(const Key('ai-input')), 'Triệu chứng thường gặp của bệnh đái tháo đường là gì?');
    await t.tap(find.byKey(const Key('ai-send')));
    await pumpUntil(t,
        () => find.byKey(const Key('ai-send')).evaluate().isNotEmpty && find.byType(TypingIndicator).evaluate().isEmpty && find.textContaining('đái tháo đường').evaluate().length >= 1 && find.byType(MarkdownBody).evaluate().length >= 2,
        'trả lời câu y khoa', seconds: 150);
    expect(find.byKey(const Key('ai-sources-cited')), findsNothing, reason: 'không hiển thị nguồn trích');
    expect(find.byKey(const Key('ai-sources-related')), findsNothing);
    expect(find.textContaining(RegExp(r'[Sd+]')), findsNothing, reason: 'không hiển thị mã trích dẫn');
    mark('STEP g-ai-citation PASS (không hiển thị nguồn)');
    await shot(t, 'ai-citation');

    await t.enterText(find.byKey(const Key('ai-input')), 'Tôi muốn khám sức khỏe tổng quát, phòng khám có gói khám nào?');
    await t.tap(find.byKey(const Key('ai-send')));
    final pkgButtons = find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('ai-book-package-'));
    await pumpUntil(t,
        () => pkgButtons.evaluate().isNotEmpty ||
            find.textContaining('Không kết nối được trợ lý AI').evaluate().isNotEmpty ||
            find.textContaining('Trợ lý AI đang bận').evaluate().isNotEmpty,
        'gợi ý gói khám', seconds: 150);
    expect(pkgButtons.evaluate(), isNotEmpty, reason: 'chatbot phải gợi ý gói đang mở bán');
    final btn = pkgButtons.evaluate().first.widget;
    final pkgId = int.parse('${(btn.key as ValueKey).value}'.substring('ai-book-package-'.length));
    final packages = await apiGet(ApiEndpoints.packages);
    final pkg = (packages['data'] as List).cast<Map>().firstWhere((p) => p['id'] == pkgId);
    expect(pkg['salesOpen'], isTrue, reason: 'chỉ gợi ý gói đang mở bán');
    mark('AI package id=$pkgId');
    await shot(t, 'ai-package-card');
    // danh sách tin dựng lười: nút có thể đã ra khỏi khung nhìn sau khi chụp → cuộn tìm đúng nút theo key
    final pkgBtn = find.byKey(Key('ai-book-package-$pkgId'));
    final aiList = find.byType(Scrollable).first;
    for (var i = 0; i < 40 && pkgBtn.evaluate().isEmpty; i++) {
      await t.drag(aiList, Offset(0, i < 20 ? -250 : 250));
      await pumpFor(t, 300);
    }
    expect(pkgBtn.evaluate(), isNotEmpty, reason: 'tìm lại được nút gói $pkgId');
    await t.ensureVisible(pkgBtn.first);
    await pumpFor(t, 400);
    await t.tap(pkgBtn.first);
    await pumpUntil(t, () => find.byType(PatientSelectionScreen).evaluate().isNotEmpty, 'màn chọn người khám');
    expect(t.widget<PatientSelectionScreen>(find.byType(PatientSelectionScreen)).preselectPackageId, pkgId);
    final card = find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('patient-card-'));
    await pumpUntil(t, () => card.evaluate().isNotEmpty, 'hồ sơ đã xác thực');
    await t.tap(card.first);
    await pumpUntil(t, () => find.byType(PackageBookingScreen).evaluate().isNotEmpty, 'màn đặt gói (M1)');
    expect(t.widget<PackageBookingScreen>(find.byType(PackageBookingScreen)).preselectPackageId, pkgId);
    await pumpUntil(t, () => find.byKey(Key('pk-package-$pkgId')).evaluate().isNotEmpty, 'thẻ gói trong M1', seconds: 30);
    final shape = t.widget<Card>(find.byKey(Key('pk-package-$pkgId'))).shape as RoundedRectangleBorder;
    expect(shape.side.color, AppColors.primary, reason: 'gói được chọn sẵn đúng gói chatbot gợi ý');
    mark('STEP h-ai-open-package-m1 PASS package=$pkgId');
    await shot(t, 'm1-package-preselected');

    // ================= i) thanh toán theo web (PayOS GIẢ) =================
    final recs = await apiGet(ApiEndpoints.getMyMedicalRecords);
    final recList = (recs['data'] is List ? recs['data'] as List : (recs['data']?['content'] as List? ?? const [])).cast<Map>();
    expect(recList, isNotEmpty, reason: 'bệnh nhân thử có phiếu khám');
    final recordId = int.parse('${recList.first['id']}'); // /medical-record/me trả id dạng chuỗi
    final invRes = await http.get(Uri.parse('${ApiEndpoints.getMedicalRecord}/$recordId/invoice'), headers: await AuthService.getAuthHeaders());
    final inv = invRes.statusCode == 200 ? (json.decode(utf8.decode(invRes.bodyBytes)) as Map)['data'] : null;
    await showApp(t, MedicalRecordDetailScreen(recordId: recordId));
    bool invShown() => ['inv-status', 'inv-empty', 'inv-error'].any((k) => find.byKey(Key(k)).evaluate().isNotEmpty);
    await pumpUntil(t, () => find.byKey(const Key('rec-detail')).evaluate().isNotEmpty, 'chi tiết phiếu', seconds: 30);
    // mục Hóa đơn ở cuối danh sách dựng lười → cuộn xuống tới khi được dựng (và đã tải xong)
    for (var i = 0; i < 30 && !invShown(); i++) {
      await t.drag(find.byKey(const Key('rec-detail')), const Offset(0, -300));
      await pumpFor(t, 400);
    }
    await pumpUntil(t, invShown, 'mục hóa đơn', seconds: 30);
    if (inv is Map) {
      expect(find.descendant(of: find.byKey(const Key('inv-status')), matching: find.text(invoiceStatusText(inv['status'] as String?))), findsOneWidget);
      expect(find.descendant(of: find.byKey(const Key('inv-total')), matching: find.text(moneyOrUnknown(inv['totalAmount']))), findsOneWidget);
      mark('STEP i-invoice PASS record=$recordId invoice=${inv['id']} status=${inv['status']}');
    } else {
      expect(find.byKey(const Key('inv-error')), findsNothing, reason: 'API ${invRes.statusCode}');
      mark('STEP i-invoice PASS record=$recordId invoice=none http=${invRes.statusCode}');
    }
    await shot(t, 'record-invoice');

    final appts = await apiGet(ApiEndpoints.getMyAppointments);
    final apptList = (appts['data'] is List ? appts['data'] as List : (appts['data']?['content'] as List? ?? const [])).cast<Map>();
    expect(apptList, isNotEmpty, reason: 'bệnh nhân thử có lịch hẹn');
    final apptId = int.parse('${apptList.first['id']}');
    final apptApi = await apiGet('${ApiEndpoints.getAppointmentById}/$apptId');
    final apptStatus = (apptApi['data'] as Map)['status'] as String?;
    await showApp(t, AppointmentPaymentScreen(appointmentId: apptId, reloadDelay: const Duration(seconds: 1)));
    final payDest = WebSocketService.appointmentDestination(apptId);
    await pumpUntil(t, () => find.byKey(const Key('pay-status')).evaluate().isNotEmpty && dest(payDest)['active'] == true, 'màn lịch hẹn + đăng ký thanh toán', seconds: 40);
    await pumpFor(t, 1500);
    expect(StompHub.lastErrorCode, isNull, reason: 'Java chấp nhận SUBSCRIBE $payDest');
    expect(find.descendant(of: find.byKey(const Key('pay-status')), matching: find.text(appointmentStatusText(apptStatus))), findsOneWidget);
    expect(find.byKey(const Key('pay-qr-section')).evaluate().isNotEmpty, shouldShowPaymentQr(apptStatus));
    final getsBefore = DateTime.now();
    // PayOS GIẢ: khung PaymentEvent như Java phát sau webhook, đưa vào đúng đăng ký thật (không gửi mạng)
    expect(StompHub.debugInjectLocal(payDest, {'event': 'PAYMENT_SUCCESS', 'message': 'Payment successful for appointment', 'appointmentId': apptId}), isTrue);
    await pumpUntil(t, () => find.byKey(const Key('pay-success')).evaluate().isNotEmpty, 'báo thanh toán thành công');
    await shot(t, 'payment-success-fake');
    await pumpUntil(t, () => dest(payDest).isEmpty, 'tải lại rồi gỡ đăng ký thanh toán', seconds: 20);
    expect(DateTime.now().difference(getsBefore).inMilliseconds, greaterThan(900));
    mark('STEP j-payment-fake-payos PASS appointment=$apptId status=$apptStatus qr=${shouldShowPaymentQr(apptStatus)}');

    // ================= k) đăng xuất =================
    await AuthService.logout();
    expect(StompHub.connected, isFalse);
    expect((StompHub.snapshot()['destinations'] as Map), isEmpty);
    mark('STEP k-logout PASS');
    mark('DONE');
  });
}
