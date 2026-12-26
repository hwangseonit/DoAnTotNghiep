// MOBILE-SYNC-1: widget test luồng đặt gói với HTTP giả (http.runWithClient + MockClient), không gọi mạng thật.
import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tumed/screens/booking/package_booking_screen.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/screens/schedule/my_package_appointments_screen.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/utils/package_booking_rules.dart';

const fakeToken = 'header.FAKE-TEST-JWT.signature';
const fakePassword = 'Mat-khau-gia-123';

http.Response jsonRes(Object body, [int status = 200]) =>
    http.Response.bytes(utf8.encode(json.encode(body)), status, headers: {'content-type': 'application/json'});

class FakeBackend {
  final List<http.Request> requests = [];
  final Map<String, dynamic Function(http.Request)> routes;
  FakeBackend(this.routes);

  MockClient get client => MockClient((req) async {
        requests.add(req);
        final key = '${req.method} ${req.url.path}';
        final h = routes[key];
        if (h == null) return jsonRes({'message': 'not found: $key'}, 404);
        final out = h(req);
        return out is http.Response ? out : jsonRes(out);
      });

  Iterable<http.Request> where(String method, String path) =>
      requests.where((r) => r.method == method && r.url.path == path);
}

Future<void> withBackend(FakeBackend b, Future<void> Function() body) => http.runWithClient(body, () => b.client);

void setBigScreen(WidgetTester tester) {
  tester.view.physicalSize = const Size(900, 2400);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
}

final packages = {
  'data': [
    {'id': 4, 'name': 'Khám sức khỏe cơ bản', 'price': 450000, 'salesOpen': true},
    {'id': 5, 'name': 'Gói tạm ngừng', 'price': 900000, 'salesOpen': false},
  ]
};

Map<String, dynamic> availability(http.Request r, List<String> times) => {
      'data': {
        'serviceId': int.parse(r.url.queryParameters['serviceId']!),
        'date': r.url.queryParameters['date'],
        'groups': [
          {'availableTimes': times}
        ],
      }
    };

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({'access_token': fakeToken});
  });

  testWidgets('(c)(d)(e)(f) đặt gói: chỉ gói salesOpen, giờ từ API, POST 5 trường, không PUT confirm, câu thanh toán tại quầy',
      (tester) async {
    setBigScreen(tester);
    final b = FakeBackend({
      'GET /api/packages': (_) => packages,
      'GET /api/appointments/service-availability': (r) => availability(r, ['08:00:00', '13:30:00']),
      'POST /api/appointments': (_) => {
            'data': {'id': 991, 'status': 'DA_XAC_NHAN'}
          },
    });
    await withBackend(b, () async {
      await tester.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'Bệnh nhân A')));
      await tester.pumpAndSettle();
      expect(find.text('Giá gói: 450.000 đ'), findsOneWidget);

      // gói tạm ngừng: không tải giờ
      await tester.tap(find.byKey(const Key('pk-package-5')));
      await tester.pumpAndSettle();
      expect(b.where('GET', '/api/appointments/service-availability'), isEmpty);
      expect(find.byKey(const Key('pk-confirm')), findsOneWidget);
      expect(tester.widget<ElevatedButton>(find.byKey(const Key('pk-confirm'))).onPressed, isNull);

      await tester.tap(find.byKey(const Key('pk-package-4')));
      await tester.pumpAndSettle();
      final avail = b.where('GET', '/api/appointments/service-availability').single;
      final firstDay = ymd(bookableDates().first);
      expect(avail.url.queryParameters, {'serviceId': '4', 'date': firstDay});
      expect(avail.headers['Authorization'], 'Bearer $fakeToken');
      // 8 chip ngày, chỉ giờ từ API
      expect(find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('pk-date-')),
          findsNWidgets(8));
      expect(find.byKey(const Key('pk-time-08:00')), findsOneWidget);
      expect(find.byKey(const Key('pk-time-13:30')), findsOneWidget);
      expect(find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('pk-time-')),
          findsNWidgets(2));

      await tester.tap(find.byKey(const Key('pk-time-08:00')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('pk-confirm')));
      await tester.pumpAndSettle();

      final post = b.where('POST', '/api/appointments').single;
      final body = json.decode(post.body) as Map<String, dynamic>;
      expect(body, {'patientId': 7, 'healthPlanId': 4, 'date': firstDay, 'time': '08:00:00', 'symptoms': ''});
      expect(b.requests.where((r) => r.method == 'PUT'), isEmpty, reason: 'không gọi PUT /appointments/confirm');
      expect(find.byKey(const Key('pk-cash-note')), findsOneWidget);
      expect(find.text(cashPaymentNote), findsWidgets);
      expect(find.text('#991'), findsOneWidget);
    });
  });

  testWidgets('(h) lỗi gói đầy → câu riêng và tải lại giờ; APPT_403 → câu quyền', (tester) async {
    setBigScreen(tester);
    var code = 'APPT_409_PACKAGE_FULL';
    final b = FakeBackend({
      'GET /api/packages': (_) => packages,
      'GET /api/appointments/service-availability': (r) => availability(r, ['08:00:00']),
      'POST /api/appointments': (_) => jsonRes({'data': code, 'message': 'backend'}, code == 'APPT_403' ? 403 : 409),
    });
    await withBackend(b, () async {
      await tester.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'A')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('pk-package-4')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('pk-time-08:00')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('pk-confirm')));
      await tester.pumpAndSettle();
      expect(find.text(packageErrorText['APPT_409_PACKAGE_FULL']!), findsOneWidget);
      expect(b.where('GET', '/api/appointments/service-availability').length, 2, reason: 'tải lại giờ sau khi đầy');
      expect(find.byKey(const Key('pk-success')), findsNothing);

      code = 'APPT_403';
      await tester.tap(find.byKey(const Key('pk-time-08:00')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('pk-confirm')));
      await tester.pumpAndSettle();
      expect(find.text(packageErrorText['APPT_403']!), findsOneWidget);
    });
  });

  testWidgets('(i) lịch gói của tôi: hủy lịch DA_XAC_NHAN → hiển thị Đã hủy, dòng vẫn còn; lỗi hủy có câu riêng',
      (tester) async {
    setBigScreen(tester);
    var status = 'DA_XAC_NHAN';
    var cancelCode = '';
    Map<String, dynamic> row() => {
          'id': 991,
          'packageName': 'Khám sức khỏe cơ bản',
          'patientName': 'Bệnh nhân A',
          'date': '2026-11-19',
          'time': '08:00:00',
          'status': status,
          'lockedPrice': 450000,
        };
    final b = FakeBackend({
      'GET /api/appointments/packages': (_) => {
            'data': [row()]
          },
      'POST /api/appointments/991/cancel': (_) {
        if (cancelCode.isNotEmpty) return jsonRes({'data': cancelCode, 'message': 'x'}, 409);
        status = 'HUY';
        return {'data': null, 'message': 'ok'};
      },
    });
    await withBackend(b, () async {
      await tester.pumpWidget(const MaterialApp(home: MyPackageAppointmentsScreen()));
      await tester.pumpAndSettle();
      expect(find.text('Đã xác nhận'), findsOneWidget);

      // lỗi hủy sau tiếp nhận
      cancelCode = 'APPT_409_CANCEL_AFTER_RECEPTION';
      await tester.tap(find.byKey(const Key('pk-cancel-991')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('pk-cancel-confirm')));
      await tester.pumpAndSettle();
      expect(find.text(packageErrorText['APPT_409_CANCEL_AFTER_RECEPTION']!), findsOneWidget);

      cancelCode = '';
      await tester.tap(find.byKey(const Key('pk-cancel-991')));
      await tester.pumpAndSettle();
      await tester.enterText(find.byKey(const Key('pk-cancel-reason')), 'Bận việc');
      await tester.tap(find.byKey(const Key('pk-cancel-confirm')));
      await tester.pumpAndSettle();
      final cancels = b.where('POST', '/api/appointments/991/cancel').toList();
      expect(json.decode(cancels.last.body), {'reason': 'Bận việc'});
      expect(find.text('Đã hủy'), findsOneWidget);
      expect(find.byKey(const Key('pk-appt-991')), findsOneWidget, reason: 'lịch đã hủy vẫn hiển thị');
      expect(find.byKey(const Key('pk-cancel-991')), findsNothing);
    });
  });

  testWidgets('(b) chọn hồ sơ: chỉ hồ sơ verified đi tiếp; hồ sơ chưa xác thực có nhãn và bị chặn', (tester) async {
    setBigScreen(tester);
    final b = FakeBackend({
      'GET /api/patients/relationships': (_) => {
            'data': [
              {'id': 1, 'fullName': 'Hồ sơ đã xác thực', 'phone': '0900000001', 'verified': true},
              {'id': 2, 'fullName': 'Hồ sơ chưa xác thực', 'phone': '0900000002', 'verified': false},
            ]
          },
    });
    await withBackend(b, () async {
      await tester.pumpWidget(const MaterialApp(home: PatientSelectionScreen()));
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('patient-unverified-2')), findsOneWidget);
      expect(find.byKey(const Key('patient-unverified-1')), findsNothing);

      await tester.tap(find.byKey(const Key('patient-card-2')));
      await tester.pumpAndSettle();
      expect(find.textContaining('chưa xác thực nên chưa đặt lịch'), findsOneWidget);
      expect(find.text('Gói khám'), findsNothing, reason: 'không sang màn chọn loại đặt lịch');

      await tester.tap(find.byKey(const Key('patient-card-1')));
      await tester.pumpAndSettle();
      expect(find.text('Gói khám'), findsOneWidget);
    });
  });

  test('(a) đăng nhập: log không chứa mật khẩu và JWT', () async {
    final logs = <String>[];
    final b = FakeBackend({
      'POST /api/auth/login': (_) => {
            'data': {
              'accessToken': fakeToken,
              'refreshToken': 'refresh-$fakeToken',
              'userResponse': {'id': 1, 'role': 'BENH_NHAN', 'phone': '0900000001'},
            },
            'message': 'ok',
          },
    });
    await runZoned(
      () => withBackend(b, () async {
        final r = await AuthService.login('0900000001', fakePassword);
        expect(r['success'], isTrue);
      }),
      zoneSpecification: ZoneSpecification(print: (_, __, ___, line) => logs.add(line)),
    );
    final sent = json.decode(b.requests.single.body) as Map;
    expect(sent['password'], fakePassword, reason: 'đối chứng: mật khẩu có đi trong request');
    final all = logs.join('\n');
    expect(all.contains(fakePassword), isFalse);
    expect(all.contains('FAKE-TEST-JWT'), isFalse);
  });
}
