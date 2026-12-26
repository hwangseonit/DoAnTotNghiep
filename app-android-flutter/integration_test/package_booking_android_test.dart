// MOBILE-SYNC-1: nghiệm thu luồng đặt gói trên Android emulator với Java THỬ (pk_d8pkg_trial) qua 10.0.2.2:18080.
// Chạy bằng local-dev/backup/MOBILE-SYNC-1-20261117/run-android-accept.ps1 (runner giữ mật khẩu trong bộ nhớ,
// trả đúng một lần qua 10.0.2.2:18099/<nonce>; nonce không phải thông tin đăng nhập).
// Log chỉ in mã/ID — không in mật khẩu, token, tên hay dữ liệu bệnh nhân.
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:integration_test/integration_test.dart';
import 'package:tumed/models/patient.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/services/api_endpoints.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/services/package_booking_service.dart';
import 'package:tumed/services/patient_service.dart';
import 'package:tumed/utils/package_booking_rules.dart';

const nonce = String.fromEnvironment('ACCEPT_NONCE');
const credHost = String.fromEnvironment('ACCEPT_CRED_HOST', defaultValue: 'http://10.0.2.2:18099');

void mark(String s) => debugPrint('M1ACCEPT $s');

Future<void> pumpUntil(WidgetTester t, Finder f, {int seconds = 30}) async {
  final end = DateTime.now().add(Duration(seconds: seconds));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 250));
    if (f.evaluate().isNotEmpty) return;
  }
  throw TestFailure('Hết thời gian chờ: $f');
}

final vScroll = find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down);
final hScroll = find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.right);

/// Cuộn danh sách dọc (dựng lười) tới khi thấy phần tử.
Future<void> revealV(WidgetTester t, Finder f) async {
  await t.scrollUntilVisible(f, 150, scrollable: vScroll.first, maxScrolls: 80);
  await t.pump(const Duration(milliseconds: 200));
}

/// Báo runner chụp màn hình rồi chờ cho runner chụp xong.
Future<void> shot(WidgetTester t, String name) async {
  await t.pump(const Duration(milliseconds: 600));
  mark('SHOT $name');
  final end = DateTime.now().add(const Duration(seconds: 7));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 250));
  }
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('MOBILE-SYNC-1 Android: đăng nhập → hồ sơ verified → đặt gói → lịch gói → hủy → HUY', (t) async {
    expect(ApiEndpoints.baseUrl, 'http://10.0.2.2:18080', reason: 'phải chạy với --dart-define=API_BASE_URL');
    mark('START base=${ApiEndpoints.baseUrl}');

    // (a) đăng nhập bằng tài khoản bệnh nhân thử (thông tin lấy MỘT lần từ runner, chỉ trong bộ nhớ)
    final credRes = await http.get(Uri.parse('$credHost/$nonce'));
    expect(credRes.statusCode, 200, reason: 'không lấy được thông tin đăng nhập từ runner');
    final cred = json.decode(utf8.decode(credRes.bodyBytes)) as Map<String, dynamic>;
    final login = await AuthService.login(cred['u'] as String, cred['p'] as String);
    cred.clear();
    expect(login['success'], isTrue, reason: 'đăng nhập thất bại');
    expect(login['data']?['userResponse']?['role'], 'BENH_NHAN');
    mark('STEP a-login PASS role=BENH_NHAN');

    // (b) danh sách chọn = relationships, chỉ hồ sơ verified đi tiếp
    final rel = await PatientService.getMyPatients();
    expect(rel['success'], isTrue);
    final patients = (rel['data'] as List).map((e) => Patient.fromJson(Map<String, dynamic>.from(e))).toList();
    final verified = patients.where((p) => p.verified).toList();
    expect(verified, isNotEmpty, reason: 'tài khoản thử phải có ít nhất một hồ sơ đã xác thực');
    await t.pumpWidget(const MaterialApp(home: PatientSelectionScreen()));
    await pumpUntil(t, find.byKey(Key('patient-card-${patients.first.id}')));
    for (final p in patients) {
      expect(find.byKey(Key('patient-card-${p.id}')), findsOneWidget);
      expect(find.byKey(Key('patient-unverified-${p.id}')), p.verified ? findsNothing : findsOneWidget);
    }
    mark('STEP b-profiles PASS total=${patients.length} verified=${verified.length} '
        'unverified=${patients.length - verified.length}');
    final unverified = patients.where((p) => !p.verified).toList();
    if (unverified.isNotEmpty) {
      final card = find.byKey(Key('patient-card-${unverified.first.id}'));
      await t.ensureVisible(card);
      await t.tap(card);
      await t.pump(const Duration(milliseconds: 500));
      expect(find.text('Gói khám'), findsNothing, reason: 'hồ sơ chưa xác thực không được đi tiếp');
      mark('STEP b-unverified-blocked PASS id=${unverified.first.id}');
      await t.pump(const Duration(seconds: 4)); // chờ snackbar tắt
    }
    final patient = verified.first;
    final card = find.byKey(Key('patient-card-${patient.id}'));
    await t.ensureVisible(card);
    await t.tap(card);
    await pumpUntil(t, find.text('Gói khám'));
    await t.tap(find.text('Gói khám'));

    // (c) gói từ /packages, chỉ salesOpen; giá = API
    final pk = await PackageBookingService.getPackages();
    expect(pk.ok, isTrue);
    final open = pk.data!.where((p) => p['salesOpen'] == true).toList();
    expect(open, isNotEmpty);
    final pkg = open.firstWhere((p) => p['id'] == 4, orElse: () => open.first);
    final pkgId = pkg['id'] as int;
    await pumpUntil(t, find.textContaining('Giá gói:'));
    await revealV(t, find.byKey(Key('pk-package-$pkgId')));
    expect(find.descendant(of: find.byKey(Key('pk-package-$pkgId')), matching: find.text('Giá gói: ${money(pkg['price'] as num)}')),
        findsOneWidget);
    mark('STEP c-packages PASS total=${pk.data!.length} open=${open.length} chosen=$pkgId price=${pkg['price']}');
    await t.tap(find.byKey(Key('pk-package-$pkgId')));

    // (d) ngày mai..+8, giờ ⊆ availableTimes của đúng gói/ngày
    final dates = bookableDates().map(ymd).toList();
    String? date;
    List<String> times = const [];
    for (final d in dates) {
      final chip = find.byKey(Key('pk-date-$d'));
      if (d == dates.first) await revealV(t, find.byKey(Key('pk-date-$d')));
      await t.scrollUntilVisible(chip, 80, scrollable: hScroll.first, maxScrolls: 40);
      await t.pump(const Duration(milliseconds: 200));
      await t.tap(chip);
      await t.pump(const Duration(milliseconds: 300));
      final api = await PackageBookingService.getAvailability(pkgId, d);
      expect(api.ok, isTrue);
      await t.pump(const Duration(milliseconds: 300));
      await pumpUntil(t, find.byWidgetPredicate((w) =>
          w.key == const Key('pk-no-times') ||
          (w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('pk-time-'))));
      final shown = find
          .byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('pk-time-'))
          .evaluate()
          .map((e) => '${(e.widget.key as ValueKey).value}'.substring('pk-time-'.length))
          .toList();
      expect(shown.toSet(), api.data!.allTimes.toSet(), reason: 'giờ hiển thị phải đúng availableTimes ($d)');
      if (shown.isNotEmpty) {
        date = d;
        times = shown;
        break;
      }
    }
    expect(date, isNotNull, reason: 'không có ngày nào còn giờ trống');
    final time = (times.toList()..sort()).first;
    mark('STEP d-dates-times PASS window=${dates.first}..${dates.last} date=$date times=${times.length} chosen=$time');
    final timeChip = find.byKey(Key('pk-time-$time'));
    await revealV(t, timeChip);
    await t.tap(timeChip);
    await t.pump(const Duration(milliseconds: 300));
    await revealV(t, find.byKey(const Key('pk-symptoms')));
    await t.enterText(find.byKey(const Key('pk-symptoms')), 'Nghiệm thu MOBILE-SYNC-1 trên Android');
    FocusManager.instance.primaryFocus?.unfocus();
    await revealV(t, find.byKey(const Key('pk-summary')));
    await shot(t, 'booking');

    // (e)(f) POST 5 trường, không PUT confirm; màn thành công có câu thanh toán tại quầy
    await t.tap(find.byKey(const Key('pk-confirm')));
    await pumpUntil(t, find.byKey(const Key('pk-success')), seconds: 40);
    expect(find.byKey(const Key('pk-cash-note')), findsOneWidget);
    expect(find.text(cashPaymentNote), findsOneWidget);
    final idText = find.textContaining(RegExp(r'^#\d+$')).evaluate().single.widget as Text;
    final apptId = int.parse(idText.data!.substring(1));
    mark('BOOKED id=$apptId patientId=${patient.id} packageId=$pkgId date=$date time=$time:00');
    await shot(t, 'success');

    // (g) lịch mới có ở /appointments/packages đúng người, gói, ngày, giờ
    await t.tap(find.byKey(const Key('pk-go-my-packages')));
    await pumpUntil(t, find.byKey(Key('pk-appt-$apptId')), seconds: 30);
    final mine = await PackageBookingService.getMyPackageAppointments();
    final row = mine.data!.firstWhere((a) => a['id'] == apptId);
    expect(row['status'], 'DA_XAC_NHAN');
    expect(row['date'], date);
    expect('${row['time']}'.substring(0, 5), time);
    expect(row['patientName'], patient.name);
    expect(row['packageName'], pkg['name']);
    expect(find.byKey(Key('pk-cancel-$apptId')), findsOneWidget);
    mark('STEP g-my-packages PASS id=$apptId status=DA_XAC_NHAN');
    await t.ensureVisible(find.byKey(Key('pk-appt-$apptId')));
    await shot(t, 'my-appointment');

    // (i) hủy chính lịch đó → HUY, lịch vẫn còn trong danh sách
    await t.tap(find.byKey(Key('pk-cancel-$apptId')));
    await pumpUntil(t, find.byKey(const Key('pk-cancel-confirm')));
    await t.enterText(find.byKey(const Key('pk-cancel-reason')), 'Nghiệm thu MOBILE-SYNC-1: hủy lịch vừa đặt');
    await t.tap(find.byKey(const Key('pk-cancel-confirm')));
    await pumpUntil(t, find.descendant(of: find.byKey(Key('pk-status-$apptId')), matching: find.text('Đã hủy')),
        seconds: 30);
    expect(find.byKey(Key('pk-cancel-$apptId')), findsNothing);
    final after = await PackageBookingService.getMyPackageAppointments();
    expect(after.data!.firstWhere((a) => a['id'] == apptId)['status'], 'HUY');
    mark('CANCELLED id=$apptId status=HUY');
    await t.ensureVisible(find.byKey(Key('pk-appt-$apptId')));
    await shot(t, 'cancelled');
    mark('DONE');
  });
}
