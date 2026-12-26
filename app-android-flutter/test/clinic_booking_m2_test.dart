// MOBILE-SYNC-2: kiểm payload, mã lỗi nghiệp vụ, phản hồi đến muộn và "Lịch của tôi" bằng API GIẢ
// (http.runWithClient + MockClient). Không mạng thật, không tạo lịch, không đụng DB/Java/web.
import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tumed/screens/booking/booking_type_selection_screen.dart';
import 'package:tumed/screens/booking/clinic_booking_confirm_screen.dart';
import 'package:tumed/screens/booking/doctor_booking_screen.dart';
import 'package:tumed/screens/booking/service_booking_screen.dart';
import 'package:tumed/screens/main/schedule_screen.dart';
import 'package:tumed/screens/main/services_screen.dart';
import 'package:tumed/screens/patient/patient_selection_screen.dart';
import 'package:tumed/utils/clinic_booking_rules.dart';
import 'package:tumed/utils/package_booking_rules.dart' show bookableDates, ymd;

const fakeToken = 'header.FAKE-TEST-JWT.signature';

http.Response jsonRes(Object body, [int status = 200]) =>
    http.Response.bytes(utf8.encode(json.encode(body)), status, headers: {'content-type': 'application/json'});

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
  List<http.Request> where(String method, String path) =>
      requests.where((r) => r.method == method && r.url.path == path).toList();
}

Future<void> with_(Fake b, Future<void> Function() body) => http.runWithClient(body, () => b.client);

void bigScreen(WidgetTester t) {
  t.view.physicalSize = const Size(900, 2800);
  t.view.devicePixelRatio = 1.0;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
}

Future<void> settle(WidgetTester t, [int n = 10]) async {
  for (var i = 0; i < n; i++) {
    await t.pump(const Duration(milliseconds: 60));
  }
}

final d = bookableDates().map(ymd).toList();

Map<String, dynamic> doctorDay(String date, int doctorId, List<String> times, {String shift = 'SANG', num fee = 200000}) => {
      'data': [
        {'date': date, 'doctors': [
          {'id': doctorId, 'shift': shift, 'examinationFee': fee, 'availableTimes': times},
        ]},
      ],
    };

Map<String, dynamic> serviceDay(int serviceId, String date, List<String> times, {num price = 150000}) => {
      'data': {
        'serviceId': serviceId,
        'date': date,
        'price': price,
        'slotMinutes': 30,
        'capacity': 5,
        'groups': [
          {'shift': 'SANG', 'availableTimes': times},
        ],
      },
    };

Finder keyPrefix(String p) => find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith(p));
List<String> shownTimes(String p) =>
    keyPrefix(p).evaluate().map((e) => '${(e.widget.key as ValueKey).value}'.substring(p.length)).toList()..sort();

final catalog = {
  'data': [
    {'id': 30, 'name': 'Khám tai mũi họng theo dịch vụ', 'type': 'DICH_VU', 'salesOpen': true, 'departmentName': 'Tai mũi họng'},
    {'id': 32, 'name': 'Khám da liễu (tạm ngừng)', 'type': 'DICH_VU', 'salesOpen': false},
    {'id': 33, 'name': 'Dịch vụ thiếu type', 'salesOpen': true},
    {'id': 31, 'name': 'Xét nghiệm CBC', 'type': 'XET_NGHIEM', 'salesOpen': true},
    {'id': 34, 'name': 'Xét nghiệm đóng', 'type': 'XET_NGHIEM', 'salesOpen': false},
  ]
};

void main() {
  setUp(() => SharedPreferences.setMockInitialValues({'access_token': fakeToken}));

  // ------------------------------------------------------------------ quy tắc thuần
  group('quy tắc thuần (hợp đồng web)', () {
    test('extractDoctorDay: đúng ngày + đúng bác sĩ, không dùng data[0]; gộp ca, loại trùng; giờ lẻ giữ nguyên', () {
      final p = {
        'data': [
          {'date': d[1], 'doctors': [{'id': 5, 'shift': 'SANG', 'availableTimes': ['08:00']}]},
          {'date': d[0], 'doctors': [
            {'id': 9, 'shift': 'SANG', 'availableTimes': ['09:00:00']},
            {'id': 5, 'shift': 'CHIEU', 'examinationFee': 250000, 'availableTimes': ['13:30:00', '07:15']},
            {'id': 5, 'shift': 'SANG', 'availableTimes': ['07:15:00', '07:00:00']},
          ]},
        ]
      };
      final r = extractDoctorDay(p, date: d[0], doctorId: 5);
      expect(r.ok, isTrue);
      expect(r.groups.map((g) => g.key), ['SANG', 'CHIEU']);
      expect(r.groups[0].times, ['07:00:00', '07:15:00']);
      expect(r.groups[1].times, ['13:30:00'], reason: '07:15 trùng giữa hai ca chỉ hiện ở ca đầu');
      expect(r.price, 250000);
      expect(doctorSlotLabel('07:15:00'), '07:15 - 07:45');
    });
    test('extractDoctorDay: không có dòng của bác sĩ → scheduled=false; sai dữ liệu → không hợp lệ', () {
      expect(extractDoctorDay(doctorDay(d[0], 9, ['08:00']), date: d[0], doctorId: 5).scheduled, isFalse);
      expect(extractDoctorDay(doctorDay(d[0], 5, ['8h']), date: d[0], doctorId: 5).ok, isFalse);
      expect(extractDoctorDay(doctorDay(d[0], 5, ['08:00:30']), date: d[0], doctorId: 5).ok, isFalse);
      expect(extractDoctorDay({'data': []}, date: d[0], doctorId: 5).ok, isFalse);
      expect(extractDoctorDay({'data': {}}, date: d[0], doctorId: 5).ok, isFalse);
      expect(extractDoctorDay({'data': [{'date': d[0], 'doctors': [{'id': 5, 'availableTimes': null}]}]}, date: d[0], doctorId: 5).ok, isFalse);
    });
    test('extractServiceDay: đủ kiểm price/slotMinutes/capacity/shift, đúng dịch vụ + ngày', () {
      final ok = extractServiceDay(serviceDay(30, d[0], ['08:00:00', '07:30']), serviceId: 30, date: d[0]);
      expect(ok.ok, isTrue);
      expect(ok.bookable, {'07:30:00', '08:00:00'});
      expect(ok.price, 150000);
      Map<String, dynamic> mut(void Function(Map m) f) {
        final p = serviceDay(30, d[0], ['08:00']);
        f(p['data'] as Map);
        return p;
      }
      expect(extractServiceDay(mut((m) => m['price'] = -1), serviceId: 30, date: d[0]).ok, isFalse);
      expect(extractServiceDay(mut((m) => m.remove('capacity')), serviceId: 30, date: d[0]).ok, isFalse);
      expect(extractServiceDay(mut((m) => (m['groups'] as List)[0].remove('shift')), serviceId: 30, date: d[0]).ok, isFalse);
      expect(extractServiceDay(serviceDay(31, d[0], ['08:00']), serviceId: 30, date: d[0]).ok, isFalse);
      expect(extractServiceDay(serviceDay(30, d[1], ['08:00']), serviceId: 30, date: d[0]).ok, isFalse);
      expect(extractServiceDay(serviceDay(30, d[0], [], price: 0), serviceId: 30, date: d[0]).groups, isEmpty);
    });
    test('payload: bác sĩ gửi doctorId (không healthPlanId); dịch vụ/xét nghiệm gửi healthPlanId (không doctorId)', () {
      expect(doctorBookingPayload(patientId: 1, doctorId: 5, date: d[0], time: '07:15', symptoms: ' ho '),
          {'patientId': 1, 'doctorId': 5, 'date': d[0], 'time': '07:15:00', 'symptoms': 'ho'});
      expect(serviceBookingPayload(patientId: 1, healthPlanId: 31, date: d[0], time: '08:00:00'),
          {'patientId': 1, 'healthPlanId': 31, 'date': d[0], 'time': '08:00:00', 'symptoms': ''});
    });
    test('phân loại lỗi POST: mạng/5xx không mã → chưa rõ; mã nghiệp vụ → hành động đúng', () {
      expect(classifyBookingError(network: true, actions: doctorErrorActions).unknown, isTrue);
      expect(classifyBookingError(status: 502, actions: doctorErrorActions).unknown, isTrue);
      final dr = classifyBookingError(status: 409, code: 'APPT_409_DOCTOR', actions: doctorErrorActions);
      expect([dr.unknown, dr.action, dr.message], [false, BookingAction.reloadClearTime, doctorErrorActions['APPT_409_DOCTOR']!.$2]);
      expect(classifyBookingError(status: 409, code: 'APPT_409_PATIENT', actions: doctorErrorActions).action, BookingAction.clearTime);
      expect(classifyBookingError(status: 403, code: 'APPT_403', actions: doctorErrorActions).action, BookingAction.reloadPatients);
      expect(classifyBookingError(status: 500, code: 'APPT_500_FEE', actions: doctorErrorActions).unknown, isFalse);
      expect(classifyBookingError(status: 409, code: 'X', message: 'm', actions: doctorErrorActions).action, BookingAction.reloadClearTime);
      expect(classifyBookingError(status: 409, code: 'APPT_409_SERVICE_NOT_ON_SALE', actions: serviceErrorActions).action,
          BookingAction.reloadServices);
      expect(classifyBookingError(status: 500, code: 'APPT_500_SERVICE_PRICE', actions: serviceErrorActions).unknown, isFalse);
      expect(classifyBookingError(status: 409, code: 'APPT_409_SERVICE_FULL', actions: serviceErrorActions).action,
          BookingAction.reloadClearTime);
    });
    test('danh mục: đúng loại, bỏ mục salesOpen=false, thiếu type coi là DICH_VU', () {
      final items = catalogItems(catalog);
      expect(bookableCatalog(items, ServiceKind.specialty).map((s) => s['id']), [30, 33]);
      expect(bookableCatalog(items, ServiceKind.lab).map((s) => s['id']), [31]);
    });
    test('Lịch của tôi: gộp /me + /packages, không trùng lịch gói, nút hủy đúng loại và trạng thái', () {
      final me = [
        {'id': 10, 'status': 'DA_XAC_NHAN', 'date': d[0], 'time': '08:00:00', 'doctorResponse': {'id': 5, 'fullName': 'BS A'},
         'patientResponse': {'fullName': 'P'}},
        {'id': 11, 'status': 'DA_XAC_NHAN', 'date': d[1], 'time': '07:30:00', 'healthPlanResponse': {'id': 30, 'name': 'Khám TMH'}},
        {'id': 12, 'status': 'HUY', 'date': d[1], 'time': '09:00:00', 'healthPlanResponse': {'id': 31, 'name': 'XN CBC'}},
        {'id': 13, 'status': 'DA_XAC_NHAN', 'date': d[2], 'time': '09:00:00', 'healthPlanResponse': {'id': 99, 'name': 'DV ngoài danh mục'}},
        {'id': 20, 'status': 'DA_XAC_NHAN', 'date': d[2], 'time': '07:00:00', 'packageVersionId': 7, 'healthPlanResponse': {'id': 4}},
        {'id': 21, 'status': 'HOAN_THANH', 'date': d[0], 'time': '07:00:00', 'slotId': 3},
      ];
      final pk = [
        {'id': 20, 'status': 'DA_XAC_NHAN', 'date': d[2], 'time': '07:00:00', 'packageName': 'Gói cơ bản', 'patientName': 'P', 'lockedPrice': 450000},
        {'id': 22, 'status': 'HOAN_THANH', 'date': d[3], 'time': '07:00:00', 'packageName': 'Gói nhanh', 'patientName': 'Q'},
      ];
      final rows = mergeMyAppointments(me, pk, {30, 31});
      expect(rows.map((r) => r.id).toList()..sort(), [10, 11, 12, 13, 20, 22], reason: '20 chỉ một lần, 21 (lịch gói trong /me) bỏ');
      MyAppointment r(int id) => rows.firstWhere((x) => x.id == id);
      expect([r(10).kind, r(11).kind, r(12).kind, r(13).kind, r(20).kind],
          [AppointmentKind.doctor, AppointmentKind.specialty, AppointmentKind.specialty, AppointmentKind.other, AppointmentKind.package]);
      expect({for (final x in rows) x.id: x.canCancel}, {10: false, 11: true, 12: false, 13: false, 20: true, 22: false});
      expect(appointmentStatusText('HOAN_THANH'), 'Đã tiếp nhận');
      expect(appointmentStatusText('KHONG_DEN'), 'Không đến');
      expect(appointmentStatusText('CHO_THANH_TOAN'), 'Chờ thanh toán');
    });
  });

  // ------------------------------------------------------------------ khám theo bác sĩ
  group('khám theo bác sĩ (API giả)', () {
    Fake doctorBackend(Map<String, Completer<Object>> pending, {FutureOr<Object> Function(http.Request)? post}) => Fake({
          'GET /api/departments/7/doctors': (_) => [
                {'id': 5, 'fullName': 'BS An', 'position': 'BSCKI'},
                {'id': 6, 'fullName': 'BS Bình'},
              ],
          'GET /api/schedules/available': (r) {
            final k = '${r.url.queryParameters['doctorId']}|${r.url.queryParameters['startDate']}';
            final c = pending[k];
            if (c != null) return c.future;
            return doctorDay(r.url.queryParameters['startDate']!, int.parse(r.url.queryParameters['doctorId']!), ['08:00:00', '08:30']);
          },
          if (post != null) 'POST /api/appointments': post,
        });

    Widget app() => const MaterialApp(
        home: DoctorBookingScreen(patientId: 1, patientName: 'Người A', departmentId: 7, departmentName: 'Nội'));

    testWidgets('đổi bác sĩ: phản hồi của bác sĩ cũ về SAU bị bỏ; giờ chỉ từ availableTimes', (t) async {
      bigScreen(t);
      final pending = {'5|${d[0]}': Completer<Object>(), '6|${d[0]}': Completer<Object>()};
      final b = doctorBackend(pending);
      await with_(b, () async {
        await t.pumpWidget(app());
        await settle(t);
        await t.tap(find.byKey(const Key('dr-doctor-5')));
        await settle(t);
        await t.tap(find.byKey(const Key('dr-doctor-6')));
        await settle(t);
        final q = b.where('GET', '/api/schedules/available').map((r) => r.url.queryParameters).toList();
        expect(q, [
          {'startDate': d[0], 'endDate': d[0], 'doctorId': '5'},
          {'startDate': d[0], 'endDate': d[0], 'doctorId': '6'},
        ]);
        pending['6|${d[0]}']!.complete(doctorDay(d[0], 6, ['10:00:00', '07:15']));
        await settle(t);
        pending['5|${d[0]}']!.complete(doctorDay(d[0], 5, ['08:00:00']));
        await settle(t);
        expect(shownTimes('dr-time-'), ['07:15', '10:00']);
        expect(find.text('07:15 - 07:45'), findsOneWidget);
      });
    });

    testWidgets('đổi ngày: phản hồi của ngày cũ về SAU bị bỏ', (t) async {
      bigScreen(t);
      final pending = {'5|${d[0]}': Completer<Object>(), '5|${d[1]}': Completer<Object>()};
      final b = doctorBackend(pending);
      await with_(b, () async {
        await t.pumpWidget(app());
        await settle(t);
        await t.tap(find.byKey(const Key('dr-doctor-5')));
        await settle(t);
        await t.tap(find.byKey(Key('dr-date-${d[1]}')));
        await settle(t);
        pending['5|${d[1]}']!.complete(doctorDay(d[1], 5, ['14:00']));
        await settle(t);
        pending['5|${d[0]}']!.complete(doctorDay(d[0], 5, ['08:00']));
        await settle(t);
        expect(shownTimes('dr-time-'), ['14:00']);
      });
    });

    testWidgets('bác sĩ không có lịch ngày đó → báo, không có giờ, không đi tiếp', (t) async {
      bigScreen(t);
      final b = Fake({
        'GET /api/departments/7/doctors': (_) => [{'id': 5, 'fullName': 'BS An'}],
        'GET /api/schedules/available': (r) => {'data': [{'date': r.url.queryParameters['startDate'], 'doctors': []}]},
      });
      await with_(b, () async {
        await t.pumpWidget(app());
        await settle(t);
        await t.tap(find.byKey(const Key('dr-doctor-5')));
        await settle(t);
        expect(find.byKey(const Key('dr-no-schedule')), findsOneWidget);
        expect(t.widget<ElevatedButton>(find.byKey(const Key('dr-next'))).onPressed, isNull);
      });
    });

    testWidgets('xác nhận: POST đúng payload bác sĩ, khóa khi gửi (bấm lại không gửi lặp), thành công theo lịch backend', (t) async {
      bigScreen(t);
      final post = Completer<Object>();
      final b = doctorBackend({}, post: (_) => post.future);
      await with_(b, () async {
        await t.pumpWidget(app());
        await settle(t);
        await t.tap(find.byKey(const Key('dr-doctor-5')));
        await settle(t);
        await t.tap(find.byKey(const Key('dr-time-08:30')));
        await settle(t);
        await t.tap(find.byKey(const Key('dr-next')));
        await settle(t, 14);
        expect(find.byType(ClinicBookingConfirmScreen), findsOneWidget);
        expect(find.text('BS An'), findsOneWidget);
        await t.enterText(find.byKey(const Key('cf-symptoms')), 'đau đầu');
        await t.tap(find.byKey(const Key('cf-submit')));
        await settle(t);
        expect(t.widget<ElevatedButton>(find.byKey(const Key('cf-submit'))).onPressed, isNull);
        await t.tap(find.byKey(const Key('cf-submit')), warnIfMissed: false);
        await settle(t);
        final posts = b.where('POST', '/api/appointments');
        expect(posts.length, 1);
        expect(json.decode(posts.single.body), {'patientId': 1, 'doctorId': 5, 'date': d[0], 'time': '08:30:00', 'symptoms': 'đau đầu'});
        post.complete({
          'data': {'id': 501, 'status': 'DA_XAC_NHAN', 'date': d[0], 'time': '08:30:00', 'totalAmount': 200000,
                   'doctorResponse': {'id': 5, 'fullName': 'BS An'}, 'patientResponse': {'fullName': 'Người A'}}
        });
        await settle(t, 14);
        expect(find.byKey(const Key('cf-success')), findsOneWidget);
        expect(find.text('#501'), findsOneWidget);
        expect(find.text('Đã xác nhận'), findsOneWidget);
        expect(find.text('08:30 - 09:00'), findsOneWidget);
      });
    });

    testWidgets('lỗi APPT_409_DOCTOR → câu riêng, "Chọn lại giờ" quay lại và tải lại giờ, bỏ giờ đã chọn', (t) async {
      bigScreen(t);
      final b = doctorBackend({}, post: (_) => jsonRes({'data': 'APPT_409_DOCTOR', 'message': 'x'}, 409));
      await with_(b, () async {
        await t.pumpWidget(app());
        await settle(t);
        await t.tap(find.byKey(const Key('dr-doctor-5')));
        await settle(t);
        await t.tap(find.byKey(const Key('dr-time-08:00')));
        await settle(t);
        await t.tap(find.byKey(const Key('dr-next')));
        await settle(t, 14);
        await t.tap(find.byKey(const Key('cf-submit')));
        await settle(t);
        expect(find.text(doctorErrorActions['APPT_409_DOCTOR']!.$2), findsOneWidget);
        final before = b.where('GET', '/api/schedules/available').length;
        await t.tap(find.byKey(const Key('cf-back')));
        await settle(t, 14);
        expect(find.byType(DoctorBookingScreen), findsOneWidget);
        expect(b.where('GET', '/api/schedules/available').length, before + 1);
        expect(find.byKey(const Key('dr-notice')), findsOneWidget);
        expect(t.widget<ElevatedButton>(find.byKey(const Key('dr-next'))).onPressed, isNull, reason: 'giờ cũ đã bị bỏ');
      });
    });

    testWidgets('mất kết nối khi gửi → "chưa rõ đã lưu", khóa gửi lại, hướng tới Lịch của tôi', (t) async {
      bigScreen(t);
      final b = doctorBackend({}, post: (_) => throw const SocketLikeException());
      await with_(b, () async {
        await t.pumpWidget(app());
        await settle(t);
        await t.tap(find.byKey(const Key('dr-doctor-5')));
        await settle(t);
        await t.tap(find.byKey(const Key('dr-time-08:00')));
        await settle(t);
        await t.tap(find.byKey(const Key('dr-next')));
        await settle(t, 14);
        await t.tap(find.byKey(const Key('cf-submit')));
        await settle(t);
        expect(find.byKey(const Key('cf-unknown')), findsOneWidget);
        expect(find.text(unknownOutcomeMessage), findsOneWidget);
        expect(t.widget<ElevatedButton>(find.byKey(const Key('cf-submit'))).onPressed, isNull);
        expect(find.byKey(const Key('cf-check-my')), findsOneWidget);
        expect(b.where('POST', '/api/appointments').length, 1);
      });
    });
  });

  // ------------------------------------------------------------------ dịch vụ khám / xét nghiệm lẻ
  group('khám theo dịch vụ và xét nghiệm lẻ (API giả)', () {
    Fake serviceBackend(Map<String, Completer<Object>> pending, {FutureOr<Object> Function(http.Request)? post}) => Fake({
          'GET /api/specialty-services': (_) => catalog,
          'GET /api/appointments/service-availability': (r) {
            final k = '${r.url.queryParameters['serviceId']}|${r.url.queryParameters['date']}';
            final c = pending[k];
            if (c != null) return c.future;
            return serviceDay(int.parse(r.url.queryParameters['serviceId']!), r.url.queryParameters['date']!, ['07:30:00', '08:00:00']);
          },
          if (post != null) 'POST /api/appointments': post,
        });

    testWidgets('danh mục đúng loại + đang mở bán; đổi dịch vụ: phản hồi muộn của dịch vụ cũ bị bỏ; giá từ backend', (t) async {
      bigScreen(t);
      final pending = {'30|${d[0]}': Completer<Object>(), '33|${d[0]}': Completer<Object>()};
      final b = serviceBackend(pending);
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: ServiceBookingScreen(kind: ServiceKind.specialty, patientId: 1, patientName: 'A')));
        await settle(t);
        expect(keyPrefix('sv-service-').evaluate().map((e) => '${(e.widget.key as ValueKey).value}').toList(),
            ['sv-service-30', 'sv-service-33'], reason: 'không có mục tạm ngừng (32) hay xét nghiệm');
        await t.tap(find.byKey(const Key('sv-service-30')));
        await settle(t);
        await t.tap(find.byKey(const Key('sv-service-33')));
        await settle(t);
        pending['33|${d[0]}']!.complete(serviceDay(33, d[0], ['09:00'], price: 175000));
        await settle(t);
        pending['30|${d[0]}']!.complete(serviceDay(30, d[0], ['07:00'], price: 99000));
        await settle(t);
        expect(shownTimes('sv-time-'), ['09:00']);
        expect(find.text('Giá dự kiến: 175.000 đ (thanh toán tại quầy)'), findsOneWidget);
      });
    });

    testWidgets('xét nghiệm: chỉ mục XET_NGHIEM mở bán; xác nhận gửi healthPlanId, KHÔNG doctorId', (t) async {
      bigScreen(t);
      final b = serviceBackend({}, post: (_) => {'data': {'id': 777, 'status': 'DA_XAC_NHAN', 'totalAmount': 150000,
                                                           'healthPlanResponse': {'id': 31, 'name': 'Xét nghiệm CBC'}}});
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: ServiceBookingScreen(kind: ServiceKind.lab, patientId: 2, patientName: 'B')));
        await settle(t);
        expect(keyPrefix('sv-service-').evaluate().length, 1);
        await t.tap(find.byKey(const Key('sv-service-31')));
        await settle(t);
        await t.tap(find.byKey(Key('sv-date-${d[2]}')));
        await settle(t);
        await t.tap(find.byKey(const Key('sv-time-08:00')));
        await settle(t);
        await t.tap(find.byKey(const Key('sv-next')));
        await settle(t, 14);
        expect(find.byKey(const Key('cf-counter-note')), findsOneWidget);
        await t.tap(find.byKey(const Key('cf-submit')));
        await settle(t, 14);
        final body = json.decode(b.where('POST', '/api/appointments').single.body) as Map;
        expect(body, {'patientId': 2, 'healthPlanId': 31, 'date': d[2], 'time': '08:00:00', 'symptoms': ''});
        expect(body.containsKey('doctorId'), isFalse);
        expect(find.byKey(const Key('cf-success')), findsOneWidget);
        expect(find.text('Giá dịch vụ (thanh toán tại quầy)'), findsOneWidget);
      });
    });

    testWidgets('lỗi APPT_409_SERVICE_NOT_ON_SALE → câu riêng, quay lại tải lại danh mục', (t) async {
      bigScreen(t);
      final b = serviceBackend({}, post: (_) => jsonRes({'data': 'APPT_409_SERVICE_NOT_ON_SALE', 'message': 'x'}, 409));
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: ServiceBookingScreen(kind: ServiceKind.specialty, patientId: 1, patientName: 'A')));
        await settle(t);
        await t.tap(find.byKey(const Key('sv-service-30')));
        await settle(t);
        await t.tap(find.byKey(const Key('sv-time-07:30')));
        await settle(t);
        await t.tap(find.byKey(const Key('sv-next')));
        await settle(t, 14);
        await t.tap(find.byKey(const Key('cf-submit')));
        await settle(t);
        expect(find.text(serviceErrorActions['APPT_409_SERVICE_NOT_ON_SALE']!.$2), findsOneWidget);
        await t.tap(find.byKey(const Key('cf-back')));
        await settle(t, 14);
        expect(b.where('GET', '/api/specialty-services').length, 2);
        expect(find.byKey(const Key('sv-notice')), findsOneWidget);
      });
    });

    testWidgets('giờ trống: lỗi đóng bán khi tải giờ → câu riêng, không có giờ', (t) async {
      bigScreen(t);
      final b = Fake({
        'GET /api/specialty-services': (_) => catalog,
        'GET /api/appointments/service-availability': (_) => jsonRes({'data': 'APPT_409_SERVICE_NOT_ON_SALE', 'message': 'x'}, 409),
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: ServiceBookingScreen(kind: ServiceKind.specialty, patientId: 1, patientName: 'A')));
        await settle(t);
        await t.tap(find.byKey(const Key('sv-service-30')));
        await settle(t);
        expect(find.textContaining('tạm ngừng nhận đặt lịch trực tuyến'), findsOneWidget);
        expect(keyPrefix('sv-time-'), findsNothing);
      });
    });
  });

  // ------------------------------------------------------------------ lối vào
  group('lối vào mở đúng luồng (API giả)', () {
    testWidgets('màn chọn loại: chuyên khoa → khoa → bác sĩ; dịch vụ khám; xét nghiệm', (t) async {
      bigScreen(t);
      final b = Fake({
        'GET /api/departments': (_) => {'data': [{'id': 7, 'name': 'Nội tổng quát'}]},
        'GET /api/departments/7/doctors': (_) => [{'id': 5, 'fullName': 'BS An'}],
        'GET /api/specialty-services': (_) => catalog,
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: BookingTypeSelectionScreen(patientId: 1, patientName: 'A')));
        await settle(t);
        await t.tap(find.text('Khám theo dịch vụ'));
        await settle(t, 14);
        expect(t.widget<ServiceBookingScreen>(find.byType(ServiceBookingScreen)).kind, ServiceKind.specialty);
        await t.pageBack();
        await settle(t, 14);
        await t.tap(find.text('Xét nghiệm'));
        await settle(t, 14);
        expect(t.widget<ServiceBookingScreen>(find.byType(ServiceBookingScreen)).kind, ServiceKind.lab);
        await t.pageBack();
        await settle(t, 14);
        await t.tap(find.text('Khám chuyên khoa'));
        await settle(t, 14);
        await t.tap(find.text('Nội tổng quát'));
        await settle(t, 14);
        final dr = t.widget<DoctorBookingScreen>(find.byType(DoctorBookingScreen));
        expect([dr.patientId, dr.departmentId], [1, 7]);
        expect(find.byKey(const Key('dr-doctor-5')), findsOneWidget);
      });
    });

    final services = [
      {'id': 31, 'code': 'XN_CBC', 'name': 'Xét nghiệm CBC', 'price': 150000, 'type': 'XET_NGHIEM'},
      {'id': 30, 'code': 'DV30', 'name': 'Khám tai mũi họng theo dịch vụ', 'price': 200000, 'type': 'DICH_VU'},
      {'id': 32, 'code': 'DV32', 'name': 'Khám da liễu (tạm ngừng)', 'price': 200000, 'type': 'DICH_VU'},
      {'id': 40, 'code': 'DV40', 'name': 'Dịch vụ tại quầy', 'price': 100000, 'type': 'DICH_VU'},
    ];
    Fake tabBackend() => Fake({
          'GET /api/services': (_) => {'data': services},
          'GET /api/packages': (_) => {'data': [{'id': 4, 'name': 'Gói', 'price': 1, 'salesOpen': true}]},
          'GET /api/specialty-services': (_) => catalog,
          'GET /api/patients/relationships': (_) => {
                'data': [{'id': 2, 'fullName': 'Hồ sơ đã xác thực', 'phone': '0900000001', 'verified': true}]
              },
          'GET /api/appointments/service-availability': (r) =>
              serviceDay(int.parse(r.url.queryParameters['serviceId']!), r.url.queryParameters['date']!, ['08:00']),
        });
    Future<void> openBook(WidgetTester t, String name) async {
      await t.pumpWidget(const MaterialApp(home: Scaffold(body: ServicesScreen())));
      await settle(t, 14);
      await t.tap(find.text(name).first);
      await settle(t, 14);
      await t.tap(find.text('Đặt lịch ngay'));
      await settle(t, 14);
    }

    testWidgets('tab Dịch vụ: xét nghiệm trong danh mục → chọn hồ sơ → luồng xét nghiệm chọn sẵn đúng mục', (t) async {
      bigScreen(t);
      final b = tabBackend();
      await with_(b, () async {
        await openBook(t, 'Xét nghiệm CBC');
        expect(find.byType(PatientSelectionScreen), findsOneWidget);
        await t.tap(find.byKey(const Key('patient-card-2')));
        await settle(t, 14);
        final sv = t.widget<ServiceBookingScreen>(find.byType(ServiceBookingScreen));
        expect([sv.kind, sv.patientId, sv.preselectServiceId], [ServiceKind.lab, 2, 31]);
        expect(b.where('GET', '/api/appointments/service-availability').single.url.queryParameters['serviceId'], '31');
      });
    });

    testWidgets('tab Dịch vụ: dịch vụ khám mở bán → luồng khám theo dịch vụ chọn sẵn', (t) async {
      bigScreen(t);
      final b = tabBackend();
      await with_(b, () async {
        await openBook(t, 'Khám tai mũi họng theo dịch vụ');
        await t.tap(find.byKey(const Key('patient-card-2')));
        await settle(t, 14);
        final sv = t.widget<ServiceBookingScreen>(find.byType(ServiceBookingScreen));
        expect([sv.kind, sv.preselectServiceId], [ServiceKind.specialty, 30]);
      });
    });

    testWidgets('tab Dịch vụ: mục tạm ngừng hoặc không có trong danh mục → báo, không mở luồng đặt', (t) async {
      bigScreen(t);
      final b = tabBackend();
      await with_(b, () async {
        await openBook(t, 'Khám da liễu (tạm ngừng)');
        expect(find.textContaining('đang tạm ngừng nhận đặt lịch trực tuyến'), findsOneWidget);
        expect(find.byType(PatientSelectionScreen), findsNothing);
        await t.pump(const Duration(seconds: 5));
        await settle(t, 14);
        await openBook(t, 'Dịch vụ tại quầy');
        expect(find.textContaining('chưa mở đặt trực tuyến'), findsOneWidget);
        expect(find.byType(PatientSelectionScreen), findsNothing);
        expect(b.where('GET', '/api/patients/relationships'), isEmpty);
      });
    });
  });

  // ------------------------------------------------------------------ Lịch của tôi
  group('Lịch của tôi (API giả)', () {
    testWidgets('gộp /me + /packages không trùng; nhãn theo web; nút hủy chỉ ở lịch gói/dịch vụ chuyên khoa đã xác nhận', (t) async {
      bigScreen(t);
      var cancelled = false;
      final b = Fake({
        'GET /api/appointments/me': (_) => {
              'data': {
                'content': [
                  {'id': 10, 'status': 'DA_XAC_NHAN', 'date': d[0], 'time': '08:00:00', 'doctorResponse': {'id': 5, 'fullName': 'BS An'},
                   'patientResponse': {'fullName': 'Người A'}},
                  {'id': 11, 'status': cancelled ? 'HUY' : 'DA_XAC_NHAN', 'date': d[1], 'time': '07:30:00',
                   'healthPlanResponse': {'id': 30, 'name': 'Khám TMH'}, 'patientResponse': {'fullName': 'Người A'}},
                  {'id': 20, 'status': 'DA_XAC_NHAN', 'date': d[2], 'time': '07:00:00', 'packageVersionId': 7,
                   'healthPlanResponse': {'id': 4, 'name': 'Gói cơ bản'}},
                ]
              }
            },
        'GET /api/appointments/packages': (_) => {
              'data': [
                {'id': 20, 'status': 'DA_XAC_NHAN', 'date': d[2], 'time': '07:00:00', 'packageName': 'Gói cơ bản', 'patientName': 'Người A'},
              ]
            },
        'GET /api/specialty-services': (_) => catalog,
        'POST /api/appointments/11/cancel': (_) {
          cancelled = true;
          return {'data': null, 'message': 'ok'};
        },
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: ScheduleScreen()));
        await settle(t, 20);
        expect(find.byKey(const Key('my-appt-20')), findsOneWidget, reason: 'lịch gói chỉ một lần');
        expect(find.byKey(const Key('my-appt-10')), findsOneWidget);
        expect(find.byKey(const Key('my-appt-11')), findsOneWidget);
        expect(find.text('Gói: Gói cơ bản'), findsOneWidget);
        expect(find.byKey(const Key('my-cancel-10')), findsNothing, reason: 'lịch bác sĩ không hủy trên ứng dụng');
        expect(find.byKey(const Key('my-cancel-11')), findsOneWidget);
        expect(find.byKey(const Key('my-cancel-20')), findsOneWidget);
        expect(find.text('Đã xác nhận'), findsWidgets);

        await t.tap(find.byKey(const Key('my-cancel-11')));
        await settle(t, 10);
        await t.enterText(find.byKey(const Key('pk-cancel-reason')), 'Bận');
        await t.tap(find.byKey(const Key('pk-cancel-confirm')));
        await settle(t, 20);
        expect(json.decode(b.where('POST', '/api/appointments/11/cancel').single.body), {'reason': 'Bận'});
        expect(find.byKey(const Key('my-appt-11')), findsNothing, reason: 'đã chuyển sang tab Đã hủy');
      });
    });
  });
}

class SocketLikeException implements Exception {
  const SocketLikeException();
}
