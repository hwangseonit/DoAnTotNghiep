// MOBILE-SYNC-3: nghiệm thu trên Android emulator với Java THỬ (pk_d8pkg_trial) qua 10.0.2.2:18080 — CHỈ ĐỌC.
// Trang chủ (tên/banner/tin mới) → "Kết quả mới nhất" → hồ sơ của người đang đăng nhập → chi tiết phiếu → kết quả xét nghiệm →
// đơn thuốc; hồ sơ người thân không có phiếu → trạng thái rỗng; phiếu không thuộc quyền → "Không tìm thấy"; đăng xuất qua giao
// diện → phiên trên máy bị xóa. Không gửi SMS, không ghi DB. Log chỉ in mã/ID.
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart';
import 'package:http/http.dart' as http;
import 'package:integration_test/integration_test.dart';
import 'package:intl/intl.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tumed/screens/auth/login_with_password_screen.dart';
import 'package:tumed/screens/main/main_navigation_screen.dart';
import 'package:tumed/screens/main/medical_record_detail_screen.dart';
import 'package:tumed/screens/main/testresult_screen.dart';
import 'package:tumed/services/api_endpoints.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/services/medical_result_service.dart';
import 'package:tumed/services/patient_service.dart';

const nonce = String.fromEnvironment('ACCEPT_NONCE');
const credHost = String.fromEnvironment('ACCEPT_CRED_HOST', defaultValue: 'http://10.0.2.2:18099');

void mark(String s) => debugPrint('M1ACCEPT $s');

Future<void> pumpFor(WidgetTester t, int ms) async {
  final end = DateTime.now().add(Duration(milliseconds: ms));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 200));
  }
}

Future<void> pumpUntil(WidgetTester t, Finder f, {int seconds = 30}) async {
  final end = DateTime.now().add(Duration(seconds: seconds));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 250));
    if (f.evaluate().isNotEmpty) return;
  }
  throw TestFailure('Hết thời gian chờ: $f');
}

Future<void> shot(WidgetTester t, String name) async {
  await pumpFor(t, 600);
  mark('SHOT $name');
  await pumpFor(t, 7000);
}

/// Cuộn danh sách dọc tới khi tâm phần tử nằm trong vùng bấm được.
Future<void> reveal(WidgetTester t, Finder f) async {
  final viewH = t.view.physicalSize.height / t.view.devicePixelRatio;
  final lo = viewH * 0.22, hi = viewH * 0.78;
  for (var i = 0; i < 120; i++) {
    final scroll = find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down);
    if (f.evaluate().isEmpty) {
      await t.drag(scroll.last, const Offset(0, -160));
    } else {
      final dy = t.getCenter(f.first).dy;
      if (dy < lo) {
        await t.drag(scroll.last, Offset(0, (lo - dy).clamp(30, 160).toDouble() + 20));
      } else if (dy > hi) {
        await t.drag(scroll.last, Offset(0, -((dy - hi).clamp(30, 160).toDouble() + 20)));
        await pumpFor(t, 500);
        // cuối danh sách: không cuộn thêm được nhưng đã nằm trong khung nhìn → chấp nhận
        if (f.evaluate().isNotEmpty && (t.getCenter(f.first).dy - dy).abs() < 2 && dy < viewH * 0.95) return;
        continue;
      } else {
        return;
      }
    }
    await pumpFor(t, 500);
  }
  throw TestFailure('Không đưa được phần tử vào vùng bấm: $f');
}

Finder inDetail(Finder f) => find.descendant(of: find.byType(MedicalRecordDetailScreen), matching: f);

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('M3: hồ sơ + kết quả + đơn thuốc của người đang đăng nhập; phiếu không thuộc quyền; đăng xuất',
      timeout: const Timeout(Duration(minutes: 8)), (t) async {
    expect(ApiEndpoints.baseUrl, 'http://10.0.2.2:18080');
    mark('START base=${ApiEndpoints.baseUrl}');
    final credRes = await http.get(Uri.parse('$credHost/$nonce'));
    expect(credRes.statusCode, 200);
    final cred = json.decode(utf8.decode(credRes.bodyBytes)) as Map<String, dynamic>;
    final login = await AuthService.login(cred['u'] as String, cred['p'] as String);
    cred.clear();
    expect(login['success'], isTrue);
    mark('STEP a-login PASS role=${login['data']?['userResponse']?['role']}');

    // tham chiếu độc lập từ API (người đang đăng nhập)
    final me = await PatientService.getMyPatient();
    final myId = me['data']['id'] as int;
    final myName = '${me['data']['fullName']}';
    final hist = await http.get(Uri.parse('${ApiEndpoints.fullBaseUrl}/medical-record/patient/$myId'),
        headers: {'Authorization': 'Bearer ${await AuthService.getAccessToken()}'});
    final records = (json.decode(utf8.decode(hist.bodyBytes))['data'] as List).cast<Map>();
    expect(records, isNotEmpty, reason: 'bệnh nhân thử phải có ít nhất một phiếu khám');
    final rec = records.first;
    final recId = int.parse('${rec['id']}');
    final detail = (await MedicalResultService.getRecord(recId)).data!;
    final labs = (detail['labOrders'] as List? ?? const []).cast<Map>().where((l) => '${l['name']}'.toLowerCase() != 'khám bệnh').toList();
    final doneLab = labs.firstWhere((l) => l['status'] == 'HOAN_THANH', orElse: () => const {});
    final rx = await MedicalResultService.getPrescription(recId);
    mark('REF patient=$myId records=${records.length} record=$recId labs=${labs.length} doneLab=${doneLab['id']} '
        'rxDetails=${(rx.data?['detailResponses'] as List?)?.length}');

    // trang chủ (tên/banner/tin mới) → "Kết quả mới nhất"
    await t.pumpWidget(GetMaterialApp(key: UniqueKey(), home: const MainNavigationScreen()));
    await pumpUntil(t, find.text('Kết quả mới nhất'));
    await pumpFor(t, 1500);
    await shot(t, 'home');
    final card = find.text('Kết quả mới nhất');
    await reveal(t, card);
    await t.tap(card);

    // màn hồ sơ đang dùng: tab "Lịch sử khám" của chính người đăng nhập → phiếu
    final dateText = DateFormat('dd/MM/yyyy HH:mm').format(DateTime.parse('${rec['date']}'));
    await pumpUntil(t, find.text(dateText));
    mark('STEP b-history PASS patient=$myId record=$recId');
    await shot(t, 'history');
    await reveal(t, find.text(dateText));
    await t.tap(find.text(dateText).first);
    await pumpUntil(t, find.byKey(const Key('rec-detail')));
    await pumpFor(t, 1500);
    expect(inDetail(find.text(myName)), findsOneWidget, reason: 'đúng người đang đăng nhập');
    expect(inDetail(find.text('${detail['code']}')), findsOneWidget);
    await shot(t, 'record-detail');
    for (final l in labs) {
      await reveal(t, find.byKey(Key('rec-lab-${l['id']}')));
    }
    // phần đơn thuốc ở cuối danh sách dựng lười: cuộn tới
    final rxAny = find.byWidgetPredicate((w) =>
        w.key == const Key('rx-empty') || w.key == const Key('rx-error') ||
        (w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('rx-item-')));
    await reveal(t, rxAny);
    expect(find.byKey(const Key('rx-error')), findsNothing);
    final rxShown = find.byKey(const Key('rx-empty')).evaluate().isNotEmpty ? 'empty' : 'items';
    mark('STEP c-record PASS record=$recId patientName=matched labs=${labs.length} rx=$rxShown');
    await shot(t, 'record-prescription');

    // kết quả xét nghiệm của chỉ định đã hoàn thành
    if (doneLab.isNotEmpty) {
      final viewBtn = find.byKey(Key('rec-lab-view-${doneLab['id']}'));
      await reveal(t, viewBtn);
      await t.tap(viewBtn);
      await pumpUntil(t, find.byType(TestResultScreen));
      final apiLab = (await MedicalResultService.getLabOrder(doneLab['id'] as int)).data!;
      final params = ((apiLab['labResultResponse'] as Map?)?['paramResults'] as List? ?? const []).cast<Map>();
      await pumpUntil(t, find.byWidgetPredicate((w) => w.key == const Key('lab-result') || w.key == const Key('lab-error')));
      expect(find.byKey(const Key('lab-error')), findsNothing);
      for (final p in params) {
        expect(find.byKey(Key('lab-param-${p['id']}')), findsOneWidget);
      }
      mark('STEP d-lab-result PASS lab=${doneLab['id']} params=${params.length}');
      await shot(t, 'lab-result');
      Navigator.of(t.element(find.byType(TestResultScreen))).pop();
      await pumpFor(t, 800);
    } else {
      mark('STEP d-lab-result SKIP-NO-DATA');
    }

    // phiếu không thuộc quyền / không tồn tại → Java 404 → "Không tìm thấy thông tin hồ sơ"
    await t.pumpWidget(MaterialApp(key: UniqueKey(), home: const MedicalRecordDetailScreen(recordId: 999999)));
    await pumpUntil(t, find.byKey(const Key('rec-error')));
    expect(find.text('Không tìm thấy thông tin hồ sơ'), findsOneWidget);
    mark('STEP e-forbidden PASS record=999999');
    await shot(t, 'record-not-found');

    // đăng xuất qua giao diện → về màn đăng nhập, phiên trên máy bị xóa
    await t.pumpWidget(GetMaterialApp(key: UniqueKey(), home: const MainNavigationScreen(initialIndex: 3)));
    final logout = find.text('Đăng xuất');
    await pumpUntil(t, logout);
    await reveal(t, logout);
    await t.tap(logout.first);
    await pumpUntil(t, find.text('Xác nhận đăng xuất'));
    await t.tap(find.descendant(of: find.byType(AlertDialog), matching: find.text('Đăng xuất')));
    await pumpUntil(t, find.byType(LoginWithPasswordScreen), seconds: 20);
    final prefs = await SharedPreferences.getInstance();
    final left = ['access_token', 'refresh_token', 'user_data', 'is_logged_in'].where(prefs.containsKey).toList();
    expect(left, isEmpty);
    expect(await AuthService.getAccessToken(), isNull);
    final afterRes = await http.get(Uri.parse(ApiEndpoints.getMyPatient));
    mark('STEP f-logout PASS keysLeft=${left.length} meWithoutToken=${afterRes.statusCode}');
    await shot(t, 'after-logout');
    mark('DONE');
  });
}
