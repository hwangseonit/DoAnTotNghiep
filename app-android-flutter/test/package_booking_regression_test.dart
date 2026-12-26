// MOBILE-SYNC-1 (sửa hai điểm P1 theo review): hồi quy bằng API GIẢ (http.runWithClient + MockClient). Không mạng thật,
// không tạo lịch, không đụng DB/Java/web.
//  P1-1: phản hồi giờ trống về ngược thứ tự (đổi ngày / đổi gói) không ghi đè; khóa điều khiển khi đang gửi; màn thành công
//        lấy dữ liệu từ lịch backend vừa tạo, thiếu trường thì dùng dữ liệu đã chốt lúc bấm xác nhận.
//  P1-2: "Đặt lịch ngay" ở tab Dịch vụ: gói khám → luồng M1 chọn sẵn đúng gói; dịch vụ thường giữ luồng cũ.
import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tumed/screens/booking/package_booking_screen.dart';
import 'package:tumed/screens/booking/service_selection_screen.dart';
import 'package:tumed/screens/main/services_screen.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/utils/package_booking_rules.dart';

const fakeToken = 'header.FAKE-TEST-JWT.signature';

http.Response jsonRes(Object body, [int status = 200]) =>
    http.Response.bytes(utf8.encode(json.encode(body)), status, headers: {'content-type': 'application/json'});

/// Backend giả: handler có thể trả về Future để điều khiển thứ tự phản hồi.
class Fake {
  final List<http.Request> requests = [];
  final Map<String, FutureOr<Object> Function(http.Request)> routes;
  Fake(this.routes);

  MockClient get client => MockClient((req) async {
        requests.add(req);
        final h = routes['${req.method} ${req.url.path}'];
        if (h == null) return jsonRes({'message': 'not found'}, 404);
        final out = await h(req);
        return out is http.Response ? out : jsonRes(out);
      });

  Iterable<http.Request> where(String method, String path) =>
      requests.where((r) => r.method == method && r.url.path == path);
}

Future<void> with_(Fake b, Future<void> Function() body) => http.runWithClient(body, () => b.client);

void bigScreen(WidgetTester t) {
  t.view.physicalSize = const Size(900, 2600);
  t.view.devicePixelRatio = 1.0;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
}

/// Không dùng pumpAndSettle: vòng xoay tải chạy mãi.
Future<void> settle(WidgetTester t, [int n = 8]) async {
  for (var i = 0; i < n; i++) {
    await t.pump(const Duration(milliseconds: 60));
  }
}

final pkgList = {
  'data': [
    {'id': 4, 'name': 'Khám sức khỏe cơ bản', 'price': 450000, 'salesOpen': true},
    {'id': 6, 'name': 'Gói nâng cao', 'price': 900000, 'salesOpen': true},
  ]
};

Map<String, dynamic> avail(http.Request r, List<String> times) => {
      'data': {
        'serviceId': int.parse(r.url.queryParameters['serviceId']!),
        'date': r.url.queryParameters['date'],
        'groups': [
          {'availableTimes': times}
        ],
      }
    };

Finder timeChips() => find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith('pk-time-'));
String timeOf(Element e) => '${(e.widget.key as ValueKey).value}'.substring('pk-time-'.length);

void main() {
  setUp(() => SharedPreferences.setMockInitialValues({'access_token': fakeToken}));

  final d = bookableDates().map(ymd).toList();

  group('P1-1 phản hồi giờ trống về ngược thứ tự', () {
    testWidgets('đổi ngày: phản hồi của ngày cũ về SAU không ghi đè ngày mới', (t) async {
      bigScreen(t);
      final pending = <String, Completer<Object>>{};
      final b = Fake({
        'GET /api/packages': (_) => pkgList,
        'GET /api/appointments/service-availability': (r) =>
            (pending[r.url.queryParameters['date']!] = Completer<Object>()).future,
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'A')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-package-4')));
        await settle(t);
        expect(pending.keys, [d[0]], reason: 'ngày đầu đang chờ phản hồi');
        await t.tap(find.byKey(Key('pk-date-${d[1]}')));
        await settle(t);
        expect(pending.keys.toSet(), {d[0], d[1]});

        // ngày MỚI (d1) về trước, ngày CŨ (d0) về sau
        final reqs = b.where('GET', '/api/appointments/service-availability').toList();
        pending[d[1]]!.complete(avail(reqs[1], ['09:00:00']));
        await settle(t);
        pending[d[0]]!.complete(avail(reqs[0], ['08:00:00']));
        await settle(t);

        expect(timeChips().evaluate().map(timeOf), ['09:00'], reason: 'chỉ giờ của ngày đang chọn');
        expect(find.byKey(const Key('pk-time-08:00')), findsNothing);
        expect(find.byType(CircularProgressIndicator), findsNothing);
      });
    });

    testWidgets('đổi gói: phản hồi của gói cũ về SAU không ghi đè gói mới', (t) async {
      bigScreen(t);
      final pending = <String, Completer<Object>>{};
      final b = Fake({
        'GET /api/packages': (_) => pkgList,
        'GET /api/appointments/service-availability': (r) =>
            (pending[r.url.queryParameters['serviceId']!] = Completer<Object>()).future,
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'A')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-package-4')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-package-6')));
        await settle(t);
        final reqs = b.where('GET', '/api/appointments/service-availability').toList();
        expect(reqs.map((r) => r.url.queryParameters['serviceId']), ['4', '6']);

        pending['6']!.complete(avail(reqs[1], ['10:00:00']));
        await settle(t);
        pending['4']!.complete(avail(reqs[0], ['08:00:00']));
        await settle(t);

        expect(timeChips().evaluate().map(timeOf), ['10:00'], reason: 'chỉ giờ của gói đang chọn');
      });
    });

    testWidgets('phản hồi giờ đúng thứ tự vẫn hoạt động (đối chứng dương)', (t) async {
      bigScreen(t);
      final b = Fake({
        'GET /api/packages': (_) => pkgList,
        'GET /api/appointments/service-availability': (r) => avail(r, ['08:00:00', '13:30:00']),
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'A')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-package-4')));
        await settle(t);
        expect(timeChips().evaluate().map(timeOf).toSet(), {'08:00', '13:30'});
      });
    });
  });

  group('P1-1 khóa khi đang gửi + màn thành công', () {
    Future<Fake> openAndStartSubmit(WidgetTester t, Completer<Object> post, {Map<String, dynamic>? Function()? unused}) async {
      final b = Fake({
        'GET /api/packages': (_) => pkgList,
        'GET /api/appointments/service-availability': (r) => avail(r, ['07:30:00', '08:00:00']),
        'POST /api/appointments': (_) => post.future,
      });
      return b;
    }

    testWidgets('đang gửi: khóa ngày, giờ, gói, ghi chú và nút xác nhận; bấm lại không gửi lặp', (t) async {
      bigScreen(t);
      final post = Completer<Object>();
      final b = await openAndStartSubmit(t, post);
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'Người A')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-package-4')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-time-08:00')));
        await settle(t);
        await t.enterText(find.byKey(const Key('pk-symptoms')), 'ho');
        await t.tap(find.byKey(const Key('pk-confirm')));
        await settle(t);

        expect(b.where('POST', '/api/appointments').length, 1);
        expect(t.widget<ElevatedButton>(find.byKey(const Key('pk-confirm'))).onPressed, isNull);
        expect(find.text('Đang đặt lịch…'), findsOneWidget);
        expect(t.widget<TextField>(find.byKey(const Key('pk-symptoms'))).enabled, isFalse);
        expect(t.widget<ChoiceChip>(find.byKey(Key('pk-date-${d[1]}'))).onSelected, isNull);
        expect(t.widget<ChoiceChip>(find.byKey(const Key('pk-time-07:30'))).onSelected, isNull);

        // thao tác trong lúc đang gửi: không đổi ngày/giờ/gói, không tải giờ lại, không gửi lặp
        final availBefore = b.where('GET', '/api/appointments/service-availability').length;
        await t.tap(find.byKey(Key('pk-date-${d[1]}')), warnIfMissed: false);
        await t.tap(find.byKey(const Key('pk-time-07:30')), warnIfMissed: false);
        await t.tap(find.byKey(const Key('pk-package-6')), warnIfMissed: false);
        await t.tap(find.byKey(const Key('pk-confirm')), warnIfMissed: false);
        await t.tap(find.byKey(const Key('pk-confirm')), warnIfMissed: false);
        await settle(t);
        expect(b.where('GET', '/api/appointments/service-availability').length, availBefore);
        expect(b.where('POST', '/api/appointments').length, 1, reason: 'không gửi lặp');
        final body = json.decode(b.where('POST', '/api/appointments').single.body) as Map;
        expect(body, {'patientId': 7, 'healthPlanId': 4, 'date': d[0], 'time': '08:00:00', 'symptoms': 'ho'});

        post.complete({'data': {'id': 55}});
        await settle(t, 20);
        expect(find.byKey(const Key('pk-success')), findsOneWidget);
        expect(b.where('POST', '/api/appointments').length, 1);
      });
    });

    testWidgets('thành công: ưu tiên dữ liệu của lịch backend vừa tạo', (t) async {
      bigScreen(t);
      final post = Completer<Object>();
      final b = await openAndStartSubmit(t, post);
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'Người A')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-package-4')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-time-08:00')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-confirm')));
        await settle(t);
        post.complete({
          'data': {
            'id': 91,
            'date': d[0],
            'time': '08:00:00',
            'healthPlanResponse': {'id': 4, 'name': 'Tên gói từ backend'},
            'patientResponse': {'id': 7, 'fullName': 'Tên người từ backend'},
            'lockedPrice': 400000,
          }
        });
        await settle(t, 20);
        expect(find.text('Tên gói từ backend'), findsOneWidget);
        expect(find.text('Tên người từ backend'), findsOneWidget);
        expect(find.text('400.000 đ'), findsOneWidget);
        expect(find.text('#91'), findsOneWidget);
        expect(find.text('Khám sức khỏe cơ bản'), findsNothing);
      });
    });

    testWidgets('thành công: API thiếu trường hiển thị → dùng dữ liệu đã chốt lúc bấm xác nhận', (t) async {
      bigScreen(t);
      final post = Completer<Object>();
      final b = await openAndStartSubmit(t, post);
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: PackageBookingScreen(patientId: 7, patientName: 'Người A')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-package-4')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-time-08:00')));
        await settle(t);
        await t.tap(find.byKey(const Key('pk-confirm')));
        await settle(t);
        post.complete({'data': {'id': 77}});
        await settle(t, 20);
        expect(find.text('Khám sức khỏe cơ bản'), findsOneWidget);
        expect(find.text('Người A'), findsOneWidget);
        expect(find.text(dayText(d[0])), findsOneWidget);
        expect(find.text('08:00'), findsOneWidget);
        expect(find.text('450.000 đ'), findsOneWidget);
        expect(find.text('#77'), findsOneWidget);
      });
    });

    test('summarizeBooking: trường sai kiểu/định dạng bị bỏ, dùng dữ liệu đã chốt', () {
      const snap = BookingSnapshot(
          patientId: 7, patientName: 'N', packageId: 4, packageName: 'P', date: '2026-11-18', time: '08:00', price: 450000);
      final s = summarizeBooking({
        'id': 'x',
        'date': '18/11/2026',
        'time': '8h',
        'healthPlanResponse': {'name': ''},
        'patientResponse': 5,
        'lockedPrice': '400000',
      }, snap);
      expect([s.appointmentId, s.packageName, s.patientName, s.date, s.time, s.price], [null, 'P', 'N', '2026-11-18', '08:00', 450000]);
      expect(summarizeBooking(null, snap).packageName, 'P');
    });
  });

  group('P1-2 "Đặt lịch ngay" ở tab Dịch vụ', () {
    final services = [
      {'id': 4, 'code': 'GKCB', 'name': 'Khám sức khỏe cơ bản', 'price': 450000, 'type': 'DICH_VU'},
      {'id': 20, 'code': 'DV20', 'name': 'Dịch vụ lẻ thường', 'price': 100000, 'type': 'DICH_VU'},
    ];
    Fake backend() => Fake({
          'GET /api/services': (_) => {'data': services},
          'GET /api/packages': (_) => pkgList,
          'GET /api/patients/relationships': (_) => {
                'data': [
                  {'id': 1, 'fullName': 'Hồ sơ chưa xác thực', 'phone': '0900000002', 'verified': false},
                  {'id': 2, 'fullName': 'Hồ sơ đã xác thực', 'phone': '0900000001', 'verified': true},
                ]
              },
          'GET /api/appointments/service-availability': (r) => avail(r, ['08:00:00']),
          // MOBILE-SYNC-2: dịch vụ không phải gói được đối chiếu với danh mục đặt trực tuyến; id 20 không có trong danh mục
          'GET /api/specialty-services': (_) => {'data': []},
        });

    Future<void> openDetail(WidgetTester t, String name) async {
      await t.pumpWidget(const MaterialApp(home: Scaffold(body: ServicesScreen())));
      await settle(t, 12);
      final card = find.text(name);
      expect(card, findsWidgets);
      await t.tap(card.first);
      await settle(t, 12);
      expect(find.text('Đặt lịch ngay'), findsOneWidget);
    }

    testWidgets('gói khám: vào luồng M1, chọn sẵn đúng gói, chọn hồ sơ đã xác thực, giờ lấy từ API', (t) async {
      bigScreen(t);
      final b = backend();
      await with_(b, () async {
        await openDetail(t, 'Khám sức khỏe cơ bản');
        await t.tap(find.text('Đặt lịch ngay'));
        await settle(t, 12);

        expect(find.byType(PatientSelectionScreen), findsOneWidget);
        expect(t.widget<PatientSelectionScreen>(find.byType(PatientSelectionScreen)).preselectPackageId, 4);
        expect(find.byKey(const Key('patient-unverified-1')), findsOneWidget);
        expect(b.where('GET', '/api/appointments/service-availability'), isEmpty, reason: 'chưa chọn hồ sơ thì chưa tải giờ');

        // hồ sơ chưa xác thực bị chặn
        await t.tap(find.byKey(const Key('patient-card-1')));
        await settle(t);
        expect(find.byType(PackageBookingScreen), findsNothing);

        // hồ sơ đã xác thực: vào đặt gói, gói #4 đã chọn sẵn, giờ do API trả về
        await t.tap(find.byKey(const Key('patient-card-2')));
        await settle(t, 14);
        final screen = t.widget<PackageBookingScreen>(find.byType(PackageBookingScreen));
        expect([screen.patientId, screen.preselectPackageId], [2, 4]);
        final a = b.where('GET', '/api/appointments/service-availability').toList();
        expect(a.length, 1);
        expect(a.single.url.queryParameters, {'serviceId': '4', 'date': d[0]});
        expect(find.byKey(const Key('pk-time-08:00')), findsOneWidget);
        expect(b.where('POST', '/api/appointments'), isEmpty, reason: 'không tạo lịch');
        expect(find.byType(ServiceSelectionScreen), findsNothing, reason: 'không đi luồng cũ');
      });
    });

    // MOBILE-SYNC-2 thay hành vi P1-2 cũ ("dịch vụ thường giữ luồng cũ"): như web, dịch vụ không phải gói và không có trong danh
    // mục /specialty-services thì báo "chưa mở đặt trực tuyến", không mở luồng cũ (ServiceSelectionScreen tự sinh giờ).
    testWidgets('dịch vụ thường (không phải gói, không có trong danh mục đặt trực tuyến): báo, không vào luồng gói hay luồng cũ', (t) async {
      bigScreen(t);
      final b = backend();
      await with_(b, () async {
        await openDetail(t, 'Dịch vụ lẻ thường');
        await t.tap(find.text('Đặt lịch ngay'));
        await settle(t, 14);

        expect(find.byType(PatientSelectionScreen), findsNothing);
        expect(find.byType(PackageBookingScreen), findsNothing);
        expect(find.byType(ServiceSelectionScreen), findsNothing, reason: 'không còn luồng cũ tự sinh giờ');
        expect(find.textContaining('chưa mở đặt trực tuyến'), findsOneWidget);
        expect(b.where('GET', '/api/patients/relationships'), isEmpty);
      });
    });

    testWidgets('không tải được danh sách gói: báo lỗi, không đi tiếp', (t) async {
      bigScreen(t);
      final b = Fake({
        'GET /api/services': (_) => {'data': services},
        'GET /api/packages': (_) => jsonRes({'message': 'lỗi'}, 500),
      });
      await with_(b, () async {
        await openDetail(t, 'Khám sức khỏe cơ bản');
        await t.tap(find.text('Đặt lịch ngay'));
        await settle(t, 12);
        expect(find.byType(PatientSelectionScreen), findsNothing);
        expect(find.byType(ServiceSelectionScreen), findsNothing);
        expect(find.byType(SnackBar), findsOneWidget);
        expect(b.where('GET', '/api/patients/relationships'), isEmpty);
      });
    });
  });
  group('Thanh lọc tab Dịch vụ (TabController theo số tab thực tế)', () {
    final mixed = [
      {'id': 4, 'code': 'GKCB', 'name': 'Khám sức khỏe cơ bản', 'price': 450000, 'type': 'DICH_VU'},
      {'id': 30, 'code': 'XN1', 'name': 'Xét nghiệm máu tổng quát', 'price': 120000, 'type': 'XET_NGHIEM'},
    ];
    TabBar bar(WidgetTester t) => t.widget<TabBar>(find.byType(TabBar));
    List<String> tabTexts() => find.byType(Tab).evaluate().map((e) => (e.widget as Tab).text!).toList();

    testWidgets('API trả chậm: lúc đầu chỉ có "Tất cả" (không assertion), sau đó tab Gói khám/Xét nghiệm xuất hiện và bấm được',
        (t) async {
      bigScreen(t);
      final slow = Completer<Object>();
      final b = Fake({'GET /api/services': (_) => slow.future});
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: Scaffold(body: ServicesScreen())));
        await settle(t, 10);
        // giai đoạn đang chờ API: đúng 1 tab, controller khớp
        expect(tabTexts(), ['Tất cả']);
        expect(bar(t).controller!.length, 1);
        expect(find.byType(CircularProgressIndicator), findsWidgets);

        slow.complete({'data': mixed});
        await settle(t, 14);
        expect(tabTexts(), ['Tất cả', 'Gói khám', 'Xét nghiệm'], reason: 'header phải cập nhật tab mới');
        expect(bar(t).controller!.length, 3);

        // tab Gói khám bấm được và lọc đúng
        await t.tap(find.widgetWithText(Tab, 'Gói khám'));
        await settle(t, 14);
        expect(bar(t).controller!.index, 1);
        expect(find.text('Khám sức khỏe cơ bản'), findsWidgets);
        expect(find.text('Xét nghiệm máu tổng quát'), findsNothing);

        await t.tap(find.widgetWithText(Tab, 'Xét nghiệm'));
        await settle(t, 14);
        expect(bar(t).controller!.index, 2);
        expect(find.text('Xét nghiệm máu tổng quát'), findsWidgets);
        expect(find.text('Khám sức khỏe cơ bản'), findsNothing);

        await t.tap(find.widgetWithText(Tab, 'Tất cả'));
        await settle(t, 14);
        expect(bar(t).controller!.index, 0);
        expect(find.text('Khám sức khỏe cơ bản'), findsWidgets);
        expect(find.text('Xét nghiệm máu tổng quát'), findsWidgets);
      });
    });

    testWidgets('API lỗi: chỉ có tab "Tất cả", không assertion', (t) async {
      bigScreen(t);
      final b = Fake({'GET /api/services': (_) => jsonRes({'message': 'lỗi'}, 500)});
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: Scaffold(body: ServicesScreen())));
        await settle(t, 14);
        expect(tabTexts(), ['Tất cả']);
        expect(bar(t).controller!.length, 1);
      });
    });

    testWidgets('chỉ có một loại dịch vụ: 2 tab, bấm được', (t) async {
      bigScreen(t);
      final b = Fake({'GET /api/services': (_) => {'data': [mixed[0]]}});
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: Scaffold(body: ServicesScreen())));
        await settle(t, 14);
        expect(tabTexts(), ['Tất cả', 'Gói khám']);
        await t.tap(find.widgetWithText(Tab, 'Gói khám'));
        await settle(t, 14);
        expect(bar(t).controller!.index, 1);
        expect(find.text('Khám sức khỏe cơ bản'), findsWidgets);
      });
    });
  });
}
