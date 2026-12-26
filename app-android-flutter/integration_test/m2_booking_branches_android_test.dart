// MOBILE-SYNC-2: nghiệm thu trên Android emulator với Java THỬ (pk_d8pkg_trial) qua 10.0.2.2:18080.
// Mỗi nhánh: chọn người khám → chọn loại → bác sĩ / dịch vụ khám / xét nghiệm → xem giờ → tới màn xác nhận, DỪNG TRƯỚC khi gửi
// (không POST /appointments, không tạo lịch). Thêm "Lịch của tôi" (/me + /packages). Log chỉ in mã/ID, không dữ liệu nhạy cảm.
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:integration_test/integration_test.dart';
import 'package:tumed/models/patient.dart';
import 'package:tumed/screens/booking/clinic_booking_confirm_screen.dart';
import 'package:tumed/screens/booking/doctor_booking_screen.dart';
import 'package:tumed/screens/booking/service_booking_screen.dart';
import 'package:tumed/screens/main/schedule_screen.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/services/api_endpoints.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/services/clinic_booking_service.dart';
import 'package:tumed/services/department_service.dart';
import 'package:tumed/services/package_booking_service.dart';
import 'package:tumed/services/patient_service.dart';
import 'package:tumed/utils/clinic_booking_rules.dart';
import 'package:tumed/utils/package_booking_rules.dart' show bookableDates, ymd, dayText, money;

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

/// Cuộn danh sách dọc (dựng lười) từng bước nhỏ tới khi tâm phần tử nằm trong vùng bấm được của màn hình.
Future<void> reveal(WidgetTester t, Finder f, {Finder? within}) async {
  final viewH = t.view.physicalSize.height / t.view.devicePixelRatio;
  final lo = viewH * 0.22, hi = viewH * 0.78;
  final scroll = within ?? find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down).last;
  for (var i = 0; i < 120; i++) {
    if (f.evaluate().isEmpty) {
      await t.drag(scroll, const Offset(0, -160));
    } else {
      final dy = t.getCenter(f.first).dy;
      if (dy < lo) {
        await t.drag(scroll, Offset(0, (lo - dy).clamp(30, 160).toDouble() + 20));
      } else if (dy > hi) {
        await t.drag(scroll, Offset(0, -((dy - hi).clamp(30, 160).toDouble() + 20)));
      } else {
        return;
      }
    }
    await pumpFor(t, 500);
  }
  throw TestFailure('Không đưa được phần tử vào vùng bấm: $f');
}

Future<void> revealH(WidgetTester t, Finder f) async {
  final h = find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.right);
  await t.scrollUntilVisible(f, 90, scrollable: h.first, maxScrolls: 30);
  await pumpFor(t, 300);
}

Finder keyPrefix(String p) => find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith(p));
Set<String> shown(String p) =>
    keyPrefix(p).evaluate().map((e) => '${(e.widget.key as ValueKey).value}'.substring(p.length)).toSet();

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('M2: bác sĩ / dịch vụ / xét nghiệm tới màn xác nhận (dừng trước gửi) + Lịch của tôi',
      timeout: const Timeout(Duration(minutes: 9)), (t) async {
    expect(ApiEndpoints.baseUrl, 'http://10.0.2.2:18080');
    mark('START base=${ApiEndpoints.baseUrl}');
    final credRes = await http.get(Uri.parse('$credHost/$nonce'));
    expect(credRes.statusCode, 200);
    final cred = json.decode(utf8.decode(credRes.bodyBytes)) as Map<String, dynamic>;
    final login = await AuthService.login(cred['u'] as String, cred['p'] as String);
    cred.clear();
    expect(login['success'], isTrue);
    mark('STEP a-login PASS role=${login['data']?['userResponse']?['role']}');

    final rel = await PatientService.getMyPatients();
    final patient = (rel['data'] as List).map((e) => Patient.fromJson(Map<String, dynamic>.from(e))).firstWhere((p) => p.verified);
    final dates = bookableDates().map(ymd).toList();
    final countBefore = (await ClinicBookingService.getMyAppointments()).data!.length;
    final pkgBefore = (await PackageBookingService.getMyPackageAppointments()).data!.length;
    mark('REF profile=${patient.id} me=$countBefore packages=$pkgBefore window=${dates.first}..${dates.last}');

    /// Chọn người khám (màn thật) rồi tới màn chọn loại đặt lịch.
    Future<void> openTypeScreen() async {
      await t.pumpWidget(MaterialApp(key: UniqueKey(), home: const PatientSelectionScreen())); // cây màn mới cho mỗi nhánh
      final card = find.byKey(Key('patient-card-${patient.id}'));
      await pumpUntil(t, card);
      await reveal(t, card);
      await t.tap(card);
      await pumpUntil(t, find.text('Chọn loại khám'));
      await pumpFor(t, 500);
    }

    // ---------------------------------------------------------------- 1) bác sĩ (Java thật)
    final depts = await DepartmentService.getAllDepartments();
    final deptList = (depts['data'] is List ? depts['data'] as List : const []).whereType<Map>().toList();
    Map? dept;
    Map<String, dynamic>? doctor;
    String? dDate;
    DayResult? dDay;
    for (final dp in deptList) {
      final docs = await ClinicBookingService.getDoctorsByDepartment(dp['id'] as int);
      for (final doc in docs.data ?? const <Map<String, dynamic>>[]) {
        for (final day in dates) {
          final r = await ClinicBookingService.getDoctorDay(doc['id'] as int, day);
          if (doc['id'] == 1 && (day == dates[1] || day == dates.first)) {
            mark('DIAG doctor=1 date=$day ok=${r.ok} err=${r.error} scheduled=${r.data?.scheduled} groups=${r.data?.groups.length} times=${r.data?.bookable.length}');
          }
          if (r.ok && r.data!.groups.isNotEmpty) {
            dept = dp;
            doctor = doc;
            dDate = day;
            dDay = r.data;
            break;
          }
        }
        if (doctor != null) break;
      }
      if (doctor != null) break;
    }
    if (doctor == null) {
      // Java thử không có bác sĩ nào còn giờ (DB thử chưa có lịch làm việc bác sĩ): kiểm trạng thái "không có lịch" qua UI thật,
      // giờ và màn xác nhận của nhánh bác sĩ: SKIP-NO-DATA (đã kiểm bằng API giả).
      Map? nd;
      Map<String, dynamic>? ndoc;
      for (final dp in deptList) {
        final docs = await ClinicBookingService.getDoctorsByDepartment(dp['id'] as int);
        if ((docs.data ?? const []).isNotEmpty) {
          nd = dp;
          ndoc = docs.data!.first;
          break;
        }
      }
      expect(ndoc, isNotNull, reason: 'Java thử phải có ít nhất một khoa có bác sĩ');
      final api = await ClinicBookingService.getDoctorDay(ndoc!['id'] as int, dates.first);
      expect(api.ok, isTrue, reason: 'phản hồi /schedules/available thật phải đọc được');
      expect(api.data!.scheduled, isFalse);
      await openTypeScreen();
      await t.tap(find.text('Khám chuyên khoa'));
      final dn = find.text('${nd!['name']}');
      await pumpUntil(t, dn);
      await reveal(t, dn);
      await t.tap(dn.first);
      await pumpUntil(t, find.byType(DoctorBookingScreen));
      final dc = find.byKey(Key('dr-doctor-${ndoc['id']}'));
      await pumpUntil(t, dc);
      await reveal(t, dc);
      await t.tap(dc);
      await pumpUntil(t, find.byKey(const Key('dr-no-schedule')));
      expect(keyPrefix('dr-time-'), findsNothing);
      expect(t.widget<ElevatedButton>(find.byKey(const Key('dr-next'))).onPressed, isNull);
      mark('STEP doctor-noschedule PASS dept=${nd['id']} doctor=${ndoc['id']} date=${dates.first} (SKIP-NO-DATA: times/confirm)');
      await shot(t, 'doctor-no-schedule');
    } else {
    mark('REF doctor dept=${dept!['id']} doctor=${doctor['id']} date=$dDate times=${dDay!.bookable.length}');


    await openTypeScreen();
    await t.tap(find.text('Khám chuyên khoa'));
    final deptName = find.text('${dept['name']}');
    await pumpUntil(t, deptName);
    await reveal(t, deptName);
    await t.tap(deptName.first);
    await pumpUntil(t, find.byType(DoctorBookingScreen));
    final docCard = find.byKey(Key('dr-doctor-${doctor['id']}'));
    await pumpUntil(t, docCard);
    await reveal(t, docCard);
    await t.tap(docCard);
    await pumpFor(t, 800);
    final dChip = find.byKey(Key('dr-date-$dDate'));
    await reveal(t, find.byKey(Key('dr-date-${dates.first}')));
    await revealH(t, dChip);
    await t.tap(dChip);
    await pumpUntil(t, keyPrefix('dr-time-'));
    await pumpFor(t, 500);
    expect(shown('dr-time-'), dDay.bookable.map(hhmm).toSet(), reason: 'giờ = availableTimes của /schedules/available');
    final firstTime = (dDay.bookable.toList()..sort()).first;
    final tChip = find.byKey(Key('dr-time-${hhmm(firstTime)}'));
    await reveal(t, tChip);
    await t.tap(tChip);
    await pumpFor(t, 400);
    mark('STEP doctor-times PASS doctor=${doctor['id']} date=$dDate times=${dDay.bookable.length} chosen=${hhmm(firstTime)}');
    await shot(t, 'doctor-times');
    await t.tap(find.byKey(const Key('dr-next')));
    await pumpUntil(t, find.byType(ClinicBookingConfirmScreen));
    final cf = t.widget<ClinicBookingConfirmScreen>(find.byType(ClinicBookingConfirmScreen));
    final p1 = cf.draft.payload('');
    expect([p1['patientId'], p1['doctorId'], p1['date'], p1['time'], p1.containsKey('healthPlanId')],
        [patient.id, doctor['id'], dDate, firstTime, false]);
    expect(t.widget<ElevatedButton>(find.byKey(const Key('cf-submit'))).onPressed, isNotNull);
    // màn xác nhận hiển thị đúng thông tin đã chọn (người khám, bác sĩ, khoa, ngày, giờ, phí khám từ backend)
    expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(patient.name)), findsOneWidget);
    expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text('${doctor['fullName']}')), findsOneWidget);
    expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text('${dept['name']}')), findsOneWidget);
    expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(dayText(dDate!))), findsOneWidget);
    expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(doctorSlotLabel(firstTime))), findsOneWidget);
    if (dDay.price != null) expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(money(dDay.price))), findsOneWidget);
    mark('STEP doctor-confirm PASS payloadKeys=${(p1.keys.toList()..sort()).join(',')}');
    await shot(t, 'doctor-confirm');

    }

    // ---------------------------------------------------------------- 2) dịch vụ khám / 3) xét nghiệm (Java thật)
    final catalog = await ClinicBookingService.getSpecialtyServices();
    expect(catalog.ok, isTrue);
    for (final kind in [ServiceKind.specialty, ServiceKind.lab]) {
      final label = kind == ServiceKind.lab ? 'lab' : 'specialty';
      final items = bookableCatalog(catalog.data!, kind);
      Map<String, dynamic>? svc;
      String? sDate;
      DayResult? sDay;
      for (final s in items) {
        for (final day in dates) {
          final r = await ClinicBookingService.getServiceDay(s['id'] as int, day);
          if (r.ok && r.data!.groups.isNotEmpty) {
            svc = s;
            sDate = day;
            sDay = r.data;
            break;
          }
        }
        if (svc != null) break;
      }
      await openTypeScreen();
      final option = find.text(kind == ServiceKind.lab ? 'Xét nghiệm' : 'Khám theo dịch vụ');
      await reveal(t, option);
      await t.tap(option);
      await pumpUntil(t, find.byType(ServiceBookingScreen));
      await pumpUntil(t, find.byWidgetPredicate((w) =>
          w.key == const Key('sv-empty') || w.key == const Key('sv-catalog-error') ||
          (w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('sv-service-'))));
      final shownIds = shown('sv-service-');
      expect(shownIds, items.map((s) => '${s['id']}').toSet(), reason: 'danh mục = /specialty-services đúng loại, đang mở bán');
      if (svc == null) {
        // Java thử không có mục đúng loại còn giờ: ghi rõ, kiểm trạng thái rỗng/danh mục, không tính là đặt được
        mark('STEP $label-catalog PASS bookable=${items.length} withTimes=0 (SKIP-NO-DATA)');
        await shot(t, '$label-catalog');
        continue;
      }
      final sCard = find.byKey(Key('sv-service-${svc['id']}'));
      await reveal(t, sCard);
      await t.tap(sCard);
      await pumpFor(t, 800);
      await reveal(t, find.byKey(Key('sv-date-${dates.first}')));
      final sChip = find.byKey(Key('sv-date-$sDate'));
      await revealH(t, sChip);
      await t.tap(sChip);
      await pumpUntil(t, keyPrefix('sv-time-'));
      await pumpFor(t, 500);
      expect(shown('sv-time-'), sDay!.bookable.map(hhmm).toSet(), reason: 'giờ = availableTimes của service-availability');
      expect(find.byKey(const Key('sv-price')), findsOneWidget);
      final st = (sDay.bookable.toList()..sort()).first;
      final stChip = find.byKey(Key('sv-time-${hhmm(st)}'));
      await reveal(t, stChip);
      await t.tap(stChip);
      await pumpFor(t, 400);
      mark('STEP $label-times PASS service=${svc['id']} date=$sDate times=${sDay.bookable.length} price=${sDay.price}');
      await shot(t, '$label-times');
      await t.tap(find.byKey(const Key('sv-next')));
      await pumpUntil(t, find.byType(ClinicBookingConfirmScreen));
      final p2 = t.widget<ClinicBookingConfirmScreen>(find.byType(ClinicBookingConfirmScreen)).draft.payload('');
      expect([p2['patientId'], p2['healthPlanId'], p2['date'], p2['time'], p2.containsKey('doctorId')],
          [patient.id, svc['id'], sDate, st, false]);
      expect(t.widget<ElevatedButton>(find.byKey(const Key('cf-submit'))).onPressed, isNotNull);
      // màn xác nhận hiển thị đúng thông tin đã chọn (người khám, dịch vụ/xét nghiệm, ngày, giờ đến, giá dự kiến, ghi chú tại quầy)
      expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(patient.name)), findsOneWidget);
      expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text('${svc['name']}')), findsOneWidget);
      expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(dayText(sDate!))), findsOneWidget);
      expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(hhmm(st))), findsOneWidget);
      expect(find.descendant(of: find.byType(ClinicBookingConfirmScreen), matching: find.text(money(sDay.price))), findsOneWidget);
      expect(find.byKey(const Key('cf-counter-note')), findsOneWidget);
      mark('STEP $label-confirm PASS payloadKeys=${(p2.keys.toList()..sort()).join(',')}');
      await shot(t, '$label-confirm');
    }

    // ---------------------------------------------------------------- 4) Lịch của tôi (Java thật)
    final me = (await ClinicBookingService.getMyAppointments()).data!;
    final pk = (await PackageBookingService.getMyPackageAppointments()).data!;
    final ids = {for (final c in catalog.data!) if (c['id'] is int) c['id'] as int};
    final merged = mergeMyAppointments(me, pk, ids);
    await t.pumpWidget(MaterialApp(key: UniqueKey(), home: const ScheduleScreen()));
    await pumpFor(t, 4000);
    var cards = 0, dup = 0, cancels = 0;
    for (final m in merged) {
      // mỗi lịch nằm đúng một tab theo trạng thái; kiểm tab đang hiện (Đã xác nhận) và đếm trùng ở tab hiện tại
      final n = find.byKey(Key('my-appt-${m.id}')).evaluate().length;
      if (n > 1) dup++;
      if (m.status == 'DA_XAC_NHAN') {
        expect(n, 1, reason: 'lịch ${m.id} đã xác nhận phải hiện đúng một lần');
        cards++;
        expect(find.byKey(Key('my-cancel-${m.id}')).evaluate().length, m.canCancel ? 1 : 0);
        if (m.canCancel) cancels++;
      }
    }
    expect(dup, 0);
    final tabs = ['Đã tiếp nhận', 'Không đến', 'Đã hủy'];
    final st = {'Đã tiếp nhận': 'HOAN_THANH', 'Không đến': 'KHONG_DEN', 'Đã hủy': 'HUY'};
    var other = 0;
    for (final tab in tabs) {
      await t.tap(find.text(tab).first);
      await pumpFor(t, 1200);
      for (final m in merged.where((x) => x.status == st[tab])) {
        expect(find.byKey(Key('my-appt-${m.id}')).evaluate().length, 1, reason: 'lịch ${m.id} ($tab) đúng một lần');
        expect(find.byKey(Key('my-cancel-${m.id}')), findsNothing);
        other++;
      }
      if (tab == 'Đã hủy') await shot(t, 'my-appointments-cancelled');
    }
    mark('STEP my-appointments PASS me=${me.length} packages=${pk.length} merged=${merged.length} confirmed=$cards '
        'cancelButtons=$cancels otherTabs=$other');

    // dừng trước khi gửi: không bấm "Xác nhận đặt lịch" ở nhánh nào
    expect((await ClinicBookingService.getMyAppointments()).data!.length, countBefore);
    expect((await PackageBookingService.getMyPackageAppointments()).data!.length, pkgBefore);
    mark('STOP-BEFORE-CONFIRM me=$countBefore packages=$pkgBefore');
    mark('DONE');
  });
}
