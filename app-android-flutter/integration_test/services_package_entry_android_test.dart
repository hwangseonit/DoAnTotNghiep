// MOBILE-SYNC-1 (chốt M1): trên Android emulator với Java THỬ (pk_d8pkg_trial) qua 10.0.2.2:18080, đi đường thật:
// Dịch vụ → tab Gói khám → "Đặt lịch ngay" → chọn hồ sơ → xem giờ trống. DỪNG TRƯỚC XÁC NHẬN: không POST /appointments,
// không tạo lịch. Log chỉ in mã/ID — không in mật khẩu, token hay dữ liệu bệnh nhân.
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart';
import 'package:http/http.dart' as http;
import 'package:integration_test/integration_test.dart';
import 'package:tumed/models/patient.dart';
import 'package:tumed/screens/booking/package_booking_screen.dart';
import 'package:tumed/screens/main/main_navigation_screen.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/services/api_endpoints.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/services/package_booking_service.dart';
import 'package:tumed/services/patient_service.dart';
import 'package:tumed/utils/package_booking_rules.dart';

const nonce = String.fromEnvironment('ACCEPT_NONCE');
const credHost = String.fromEnvironment('ACCEPT_CRED_HOST', defaultValue: 'http://10.0.2.2:18099');

void mark(String s) => debugPrint('M1ACCEPT $s');

Future<void> pumpUntil(WidgetTester t, Finder f, {int seconds = 40}) async {
  final end = DateTime.now().add(Duration(seconds: seconds));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 250));
    if (f.evaluate().isNotEmpty) return;
  }
  throw TestFailure('Hết thời gian chờ: $f');
}

Future<void> shot(WidgetTester t, String name) async {
  await t.pump(const Duration(milliseconds: 600));
  mark('SHOT $name');
  final end = DateTime.now().add(const Duration(seconds: 7));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 250));
  }
}

List<String> tabTexts() => find.byType(Tab).evaluate().map((e) => (e.widget as Tab).text ?? '?').toList();

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('Dịch vụ → Gói khám → Đặt lịch ngay → chọn hồ sơ → giờ trống (dừng trước xác nhận)', timeout: const Timeout(Duration(minutes: 4)), (t) async {
    expect(ApiEndpoints.baseUrl, 'http://10.0.2.2:18080');
    mark('START base=${ApiEndpoints.baseUrl}');

    // đăng nhập bằng tài khoản bệnh nhân thử (thông tin lấy MỘT lần từ runner, chỉ trong bộ nhớ)
    final credRes = await http.get(Uri.parse('$credHost/$nonce'));
    expect(credRes.statusCode, 200);
    final cred = json.decode(utf8.decode(credRes.bodyBytes)) as Map<String, dynamic>;
    final login = await AuthService.login(cred['u'] as String, cred['p'] as String);
    cred.clear();
    expect(login['success'], isTrue);
    mark('STEP a-login PASS role=${login['data']?['userResponse']?['role']}');

    // dữ liệu tham chiếu từ API (không dùng để dựng UI, chỉ để đối chiếu)
    final pk = await PackageBookingService.getPackages();
    expect(pk.ok, isTrue);
    final pkg = pk.data!.firstWhere((p) => p['id'] == 4 && p['salesOpen'] == true, orElse: () => pk.data!.firstWhere((p) => p['salesOpen'] == true));
    final pkgId = pkg['id'] as int;
    final pkgName = '${pkg['name']}';
    final rel = await PatientService.getMyPatients();
    final patients = (rel['data'] as List).map((e) => Patient.fromJson(Map<String, dynamic>.from(e))).toList();
    final patient = patients.firstWhere((p) => p.verified);
    final firstDate = ymd(bookableDates().first);
    final apiTimes = (await PackageBookingService.getAvailability(pkgId, firstDate)).data!.allTimes.toSet();
    final countBefore = (await PackageBookingService.getMyPackageAppointments()).data!.length;
    mark('REF package=$pkgId profile=${patient.id} date=$firstDate apiTimes=${apiTimes.length} myAppointments=$countBefore');

    // mở app tới màn chính rồi vào tab Dịch vụ
    await t.pumpWidget(GetMaterialApp(home: const MainNavigationScreen()));
    await t.pump(const Duration(seconds: 2));
    final navService = find.descendant(of: find.byType(BottomAppBar), matching: find.text('Dịch vụ'));
    await pumpUntil(t, navService);
    await t.tap(navService);
    await t.pump(const Duration(milliseconds: 100));
    final firstTabs = tabTexts();
    await pumpUntil(t, find.widgetWithText(Tab, 'Gói khám'));
    final finalTabs = tabTexts();
    expect(finalTabs, contains('Gói khám'));
    expect(t.takeException(), isNull, reason: 'không có assertion/ngoại lệ khi tab xuất hiện');
    mark('STEP tabs PASS first=${firstTabs.length} final=${finalTabs.length} hasGoiKham=true');

    // tab Gói khám bấm được
    await t.tap(find.widgetWithText(Tab, 'Gói khám'));
    await t.pump(const Duration(milliseconds: 600));
    final bar = t.widget<TabBar>(find.byType(TabBar));
    expect(bar.controller!.index, finalTabs.indexOf('Gói khám'));
    expect(bar.controller!.length, finalTabs.length);
    await pumpUntil(t, find.text(pkgName));
    mark('STEP goi-kham-tab PASS index=${bar.controller!.index}');
    await shot(t, 'services-package-tab');

    // bấm đúng gói → "Đặt lịch ngay"
    // màn hình nhỏ: cuộn tới thẻ gói, mở chi tiết, rồi cuộn trong bảng chi tiết (danh sách dựng lười) tới nút
    final card = find.text(pkgName).first;
    // cuộn từng bước nhỏ tới khi tâm thẻ nằm GIỮA thanh lọc ghim (phía trên) và thanh điều hướng (phía dưới), rồi mới bấm
    final viewH = t.view.physicalSize.height / t.view.devicePixelRatio;
    final lo = viewH * 0.38, hi = viewH * 0.80;
    final scrollView = find.byType(NestedScrollView);
    var placed = false;
    for (var i = 0; i < 150 && !placed; i++) {
      if (card.evaluate().isEmpty) {
        await t.drag(scrollView, const Offset(0, -150));
      } else {
        final dy = t.getCenter(card).dy;
        if (dy < lo) {
          await t.drag(scrollView, Offset(0, (lo - dy).clamp(20, 150).toDouble() + 10));
        } else if (dy > hi) {
          await t.drag(scrollView, Offset(0, -((dy - hi).clamp(20, 150).toDouble() + 10)));
        } else {
          placed = true;
        }
      }
      await t.pump(const Duration(milliseconds: 500));
      await t.pump(const Duration(milliseconds: 500));
    }
    expect(placed, isTrue, reason: 'không đưa được thẻ gói vào vùng bấm được');
    await t.tap(card);
    final sheet = find.byType(DraggableScrollableSheet);
    await pumpUntil(t, sheet, seconds: 15);
    final bookBtn = find.text('Đặt lịch ngay');
    await t.scrollUntilVisible(bookBtn, 250,
        scrollable: find.descendant(of: sheet, matching: find.byType(Scrollable)).first, maxScrolls: 40);
    await t.pump(const Duration(milliseconds: 300));
    await t.tap(bookBtn);

    // chọn hồ sơ (chỉ hồ sơ đã xác thực đi tiếp)
    await pumpUntil(t, find.byKey(Key('patient-card-${patient.id}')));
    final sel = t.widget<PatientSelectionScreen>(find.byType(PatientSelectionScreen));
    expect(sel.preselectPackageId, pkgId, reason: 'mở đúng gói');
    mark('STEP open-right-package PASS package=$pkgId');
    await shot(t, 'patient-select');
    await t.tap(find.byKey(Key('patient-card-${patient.id}')));

    // xem giờ trống của đúng gói
    await pumpUntil(t, find.byType(PackageBookingScreen));
    final booking = t.widget<PackageBookingScreen>(find.byType(PackageBookingScreen));
    expect([booking.patientId, booking.preselectPackageId], [patient.id, pkgId]);
    final chips = find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('pk-time-'));
    // màn hình nhỏ: danh sách dựng lười → cuộn xuống tới khi các chip giờ được dựng (giờ chỉ hiện sau khi API trả về)
    final bookingList = find.descendant(of: find.byType(PackageBookingScreen), matching: find.byType(Scrollable)).first;
    for (var i = 0; i < 40 && chips.evaluate().isEmpty; i++) {
      await t.pump(const Duration(milliseconds: 500));
      if (chips.evaluate().isEmpty) {
        await t.drag(bookingList, const Offset(0, -200));
      }
    }
    expect(chips.evaluate(), isNotEmpty, reason: 'giờ trống phải hiện sau khi chọn hồ sơ');
    await Scrollable.ensureVisible(t.element(chips.first), alignment: 0.3, duration: Duration.zero);
    await t.pump(const Duration(milliseconds: 500));
    final shown = chips.evaluate().map((e) => '${(e.widget.key as ValueKey).value}'.substring('pk-time-'.length)).toSet();
    expect(shown, apiTimes.map((x) => x.substring(0, 5)).toSet(), reason: 'giờ hiển thị = availableTimes của đúng gói/ngày');
    expect(t.widget<ElevatedButton>(find.byKey(const Key('pk-confirm'))).onPressed, isNull, reason: 'chưa chọn giờ → chưa xác nhận được');
    expect(find.byKey(const Key('pk-success')), findsNothing);
    expect(t.takeException(), isNull);
    mark('STEP times PASS package=$pkgId profile=${patient.id} date=$firstDate times=${shown.length}');
    await shot(t, 'times');

    // dừng trước xác nhận: không bấm "Xác nhận đặt lịch"
    final countAfter = (await PackageBookingService.getMyPackageAppointments()).data!.length;
    expect(countAfter, countBefore, reason: 'không tạo lịch');
    mark('STOP-BEFORE-CONFIRM myAppointments=$countAfter');
    mark('DONE');
  });
}
