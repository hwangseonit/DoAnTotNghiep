// MOBILE-SYNC-3: kiểm OTP đăng nhập (challengeId), đăng ký, đăng xuất, log, kết quả khám và nhận diện bằng API GIẢ
// (http.runWithClient + MockClient). Không gửi SMS thật, không mạng thật, không đụng DB/Java/web.
import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tumed/models/banner_model.dart';
import 'package:tumed/models/news_model.dart';
import 'package:tumed/screens/auth/otp_verification_login_screen.dart';
import 'package:tumed/screens/auth/otp_verification_screen.dart';
import 'package:tumed/screens/auth/register_info_screen.dart';
import 'package:tumed/screens/main/history.dart';
import 'package:tumed/screens/main/medical_record_detail_screen.dart';
import 'package:tumed/screens/main/testresult_screen.dart';
import 'package:tumed/services/api_constants.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/utils/auth_rules.dart';
import 'package:tumed/utils/medical_labels.dart';

const fakeToken = 'header.FAKE-TEST-JWT.signature';
const fakePassword = 'Mat-khau-dang-ky-123';

http.Response jsonRes(Object? body, [int status = 200, Map<String, String> headers = const {}]) =>
    http.Response.bytes(utf8.encode(json.encode(body)), status, headers: {'content-type': 'application/json', ...headers});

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
  List<http.Request> where(String m, String p) => requests.where((r) => r.method == m && r.url.path == p).toList();
}

Future<void> with_(Fake b, Future<void> Function() body) => http.runWithClient(body, () => b.client);

void bigScreen(WidgetTester t) {
  t.view.physicalSize = const Size(900, 2400);
  t.view.devicePixelRatio = 1.0;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
}

Future<void> settle(WidgetTester t, [int n = 10]) async {
  for (var i = 0; i < n; i++) {
    await t.pump(const Duration(milliseconds: 60));
  }
}

/// Đợi snackbar của GetX đóng hẳn (tránh timer treo khi kết thúc test).
Future<void> drainSnackbars(WidgetTester t) async {
  for (var i = 0; i < 12; i++) {
    await t.pump(const Duration(milliseconds: 500));
  }
}

Future<void> enterOtp(WidgetTester t, String code) async {
  await t.enterText(find.byType(EditableText).first, code);
  await settle(t);
}

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({'access_token': fakeToken});
  });

  // ------------------------------------------------------------------ OTP đăng nhập
  group('OTP đăng nhập: lưu và gửi đúng challengeId (web Login.jsx, Java OTP-1)', () {
    test('send-otp: đọc challenge; thiếu challengeId → thất bại; 429 → Retry-After', () async {
      var mode = 'ok';
      final b = Fake({
        'POST /api/auth/send-otp': (_) => mode == 'ok'
            ? {'data': {'challengeId': 'c-1', 'resendAfterSeconds': 60, 'expiresInSeconds': 300}, 'message': 'ok'}
            : mode == 'missing'
                ? {'data': {'resendAfterSeconds': 60}, 'message': 'ok'}
                : jsonRes({'data': 'OTP_429_COOLDOWN', 'message': 'Vui lòng chờ trước khi xin mã OTP mới'}, 429, {'retry-after': '42'}),
      });
      await with_(b, () async {
        final ok = await AuthService.sendOtp('+84 900 000 001');
        expect(json.decode(b.requests.last.body), {'to': '0900000001'});
        expect(ok['success'], isTrue);
        final c = ok['challenge'] as OtpChallenge;
        expect([c.phone, c.challengeId, c.resendAfterSeconds, c.expiresInSeconds], ['0900000001', 'c-1', 60, 300]);
        mode = 'missing';
        final miss = await AuthService.sendOtp('0900000001');
        expect([miss['success'], miss['message']], [false, 'Không nhận được mã phiên OTP từ máy chủ. Vui lòng thử lại.']);
        mode = 'limit';
        final lim = await AuthService.sendOtp('0900000001');
        expect([lim['success'], lim['code'], lim['retryAfterSeconds'], lim['message']],
            [false, 'OTP_429_COOLDOWN', 42, 'Vui lòng chờ trước khi xin mã OTP mới']);
      });
    });

    test('login OTP thiếu challengeId → không gửi request', () async {
      final b = Fake({});
      await with_(b, () async {
        final r = await AuthService.login('0900000001', '123456', type: 'OTP');
        expect(r['success'], isFalse);
        expect(b.requests, isEmpty);
      });
    });

    testWidgets('gửi đúng challengeId; gửi lại mã → dùng challengeId MỚI; mã hết hạn → bỏ challenge, phải xin mã mới', (t) async {
      bigScreen(t);
      var issued = 1;
      var loginReply = 'invalid';
      final b = Fake({
        'POST /api/auth/send-otp': (_) {
          issued++;
          return {'data': {'challengeId': 'c-$issued', 'resendAfterSeconds': 0, 'expiresInSeconds': 300}, 'message': 'ok'};
        },
        'POST /api/auth/login': (_) => loginReply == 'invalid'
            ? jsonRes({'data': 'OTP_400_INVALID', 'message': 'Mã OTP không đúng'}, 400)
            : jsonRes({'data': 'OTP_400_EXPIRED', 'message': 'Mã OTP đã hết hạn, đã được dùng hoặc đã được thay bằng mã mới; vui lòng xin mã mới'}, 400),
      });
      const c1 = OtpChallenge(phone: '0900000001', challengeId: 'c-1', resendAfterSeconds: 0, expiresInSeconds: 300);
      await with_(b, () async {
        await t.pumpWidget(const GetMaterialApp(home: OtpVerificationLoginScreen(phoneNumber: '0900000001', challenge: c1)));
        await settle(t);
        await enterOtp(t, '123456');
        var logins = b.where('POST', '/api/auth/login');
        expect(logins.length, 1);
        expect(json.decode(logins.last.body), {'username': '0900000001', 'password': '123456', 'type': 'OTP', 'challengeId': 'c-1'});
        await drainSnackbars(t);

        // gửi lại mã → challenge mới c-2
        await t.tap(find.byKey(const Key('otp-resend')));
        await settle(t);
        expect(b.where('POST', '/api/auth/send-otp').length, 1);
        await enterOtp(t, '654321');
        logins = b.where('POST', '/api/auth/login');
        expect(json.decode(logins.last.body)['challengeId'], 'c-2', reason: 'lần gửi lại thay challenge cũ');
        await drainSnackbars(t);

        // mã hết hạn → challenge bị bỏ: nhập lại KHÔNG gửi request cho tới khi xin mã mới
        loginReply = 'expired';
        await enterOtp(t, '111111');
        expect(b.where('POST', '/api/auth/login').length, 3);
        await drainSnackbars(t);
        await enterOtp(t, '222222');
        expect(b.where('POST', '/api/auth/login').length, 3, reason: 'không còn challenge → không gửi');
        await drainSnackbars(t);
        await t.tap(find.byKey(const Key('otp-resend')));
        await settle(t);
        loginReply = 'invalid';
        await enterOtp(t, '333333');
        expect(json.decode(b.where('POST', '/api/auth/login').last.body)['challengeId'], 'c-3');
        await drainSnackbars(t);
      });
    });

    testWidgets('chưa hết thời gian chờ → không gửi lại; 429 khi gửi lại → đếm lại theo Retry-After', (t) async {
      bigScreen(t);
      final b = Fake({
        'POST /api/auth/send-otp': (_) => jsonRes({'data': 'OTP_429_COOLDOWN', 'message': 'Vui lòng chờ trước khi xin mã OTP mới'}, 429,
            {'retry-after': '30'}),
      });
      const c1 = OtpChallenge(phone: '0900000001', challengeId: 'c-1', resendAfterSeconds: 60, expiresInSeconds: 300);
      await with_(b, () async {
        await t.pumpWidget(const GetMaterialApp(home: OtpVerificationLoginScreen(phoneNumber: '0900000001', challenge: c1)));
        await settle(t);
        await t.tap(find.byKey(const Key('otp-resend')), warnIfMissed: false);
        await settle(t);
        expect(b.where('POST', '/api/auth/send-otp'), isEmpty, reason: 'còn 60 giây chờ');
        await t.pump(const Duration(seconds: 61));
        await t.tap(find.byKey(const Key('otp-resend')));
        await settle(t);
        expect(b.where('POST', '/api/auth/send-otp').length, 1);
        expect(find.text('00:30'), findsOneWidget, reason: 'đếm lại theo Retry-After');
        await drainSnackbars(t);
      });
    });
  });

  // ------------------------------------------------------------------ đăng ký
  group('Đăng ký (web Register.jsx; Java register-otp / verify-otp / register)', () {
    testWidgets('màn OTP đăng ký: xác thực qua /auth/verify-otp; sai → ở lại; đúng → sang nhập thông tin; gửi lại dùng register-otp',
        (t) async {
      bigScreen(t);
      var verifyOk = false;
      final b = Fake({
        'POST /api/auth/verify-otp': (_) => {'data': verifyOk, 'message': 'ok'},
        'POST /api/auth/register-otp': (_) => {'data': null, 'message': 'ok'},
      });
      await with_(b, () async {
        await t.pumpWidget(const GetMaterialApp(home: OtpVerificationScreen(phoneNumber: '0900000009')));
        await settle(t);
        await enterOtp(t, '111111');
        expect(json.decode(b.where('POST', '/api/auth/verify-otp').single.body), {'phone': '0900000009', 'otp': 111111});
        expect(find.byType(RegisterInfoScreen), findsNothing);
        await drainSnackbars(t);

        await t.pump(const Duration(seconds: 301)); // hết 5 phút chờ như web
        await t.tap(find.byKey(const Key('otp-register-resend')));
        await settle(t);
        expect(b.where('POST', '/api/auth/register-otp').length, 1);
        expect(b.where('POST', '/api/auth/send-otp'), isEmpty, reason: 'không dùng OTP đăng nhập');
        await drainSnackbars(t);

        verifyOk = true;
        await enterOtp(t, '222222');
        await settle(t, 20);
        expect(find.byType(RegisterInfoScreen), findsOneWidget);
        await drainSnackbars(t);
      });
    });

    test('register: thành công lưu phiên; lỗi hiển thị đúng phản hồi Java (mảng @Valid, RuntimeException, AppException)', () async {
      SharedPreferences.setMockInitialValues({});
      var reply = 'ok';
      final b = Fake({
        'POST /api/auth/register': (_) => switch (reply) {
              'valid' => jsonRes(['must not be blank', 'Số điện thoại không hợp lệ'], 400),
              'runtime' => jsonRes({'data': '', 'message': 'Số điện thoại đã được đăng ký'}, 500),
              'app' => jsonRes({'data': 'PWD_400', 'message': 'Mật khẩu chưa đạt yêu cầu'}, 400),
              'garbage' => http.Response('<html>', 502),
              _ => {'data': {'accessToken': fakeToken, 'userResponse': {'role': 'BENH_NHAN'}}, 'message': 'ok'},
            },
      });
      await with_(b, () async {
        final payload = registerPayload(
            phone: '0900000009', email: ' a@b.c ', name: ' Người Mới ', birth: '2000-01-02', gender: 'NAM',
            password: ' $fakePassword ', confirmPassword: ' $fakePassword ');
        expect(payload, {
          'phone': '0900000009', 'email': 'a@b.c', 'name': 'Người Mới', 'birth': '2000-01-02', 'gender': 'NAM',
          'password': ' $fakePassword ', 'confirmPassword': ' $fakePassword ',
        }, reason: 'đúng RegisterRequest; mật khẩu không cắt khoảng trắng như web');
        final ok = await AuthService.register(payload);
        expect(ok['success'], isTrue);
        expect(await AuthService.getAccessToken(), fakeToken);
        for (final (mode, msg) in [
          ('valid', 'must not be blank\nSố điện thoại không hợp lệ'),
          ('runtime', 'Số điện thoại đã được đăng ký'),
          ('app', 'Mật khẩu chưa đạt yêu cầu'),
          ('garbage', 'Đăng ký thất bại. Vui lòng thử lại.'),
        ]) {
          reply = mode;
          final r = await AuthService.register(payload);
          expect([r['success'], r['message']], [false, msg], reason: mode);
        }
      });
    });

    test('không còn gọi /users/check-phone trong các luồng đăng nhập/đăng ký', () async {
      final b = Fake({
        'POST /api/auth/register-otp': (_) => {'data': null},
        'POST /api/auth/send-otp': (_) => {'data': {'challengeId': 'c', 'resendAfterSeconds': 1, 'expiresInSeconds': 1}},
        'POST /api/auth/verify-otp': (_) => {'data': true},
      });
      await with_(b, () async {
        await AuthService.sendRegisterOtp('0900000009');
        await AuthService.verifyRegisterOtp('0900000009', '123456');
        await AuthService.sendOtp('0900000009');
      });
      expect(b.requests.where((r) => r.url.path.contains('check-phone')), isEmpty);
    });
  });

  // ------------------------------------------------------------------ đăng xuất + log
  group('Đăng xuất và log', () {
    test('đăng xuất xóa mọi khóa phiên trên máy và bộ nhớ', () async {
      SharedPreferences.setMockInitialValues({
        'access_token': fakeToken,
        'refresh_token': 'r-$fakeToken',
        'user_data': '{"userResponse":{"phone":"0900000001"}}',
        'is_logged_in': true,
        'has_new_chat_badge': true,
        'is_chat_open': false,
      });
      expect(await AuthService.getAccessToken(), fakeToken);
      await AuthService.logout();
      final prefs = await SharedPreferences.getInstance();
      // danh sách cố định (không lấy từ mã đang kiểm) + không còn khóa phiên nào
      for (final k in ['access_token', 'refresh_token', 'user_data', 'is_logged_in', 'has_new_chat_badge', 'is_chat_open']) {
        expect(prefs.containsKey(k), isFalse, reason: k);
      }
      expect(prefs.getKeys(), isEmpty);
      expect(await AuthService.getAccessToken(), isNull);
      expect(await AuthService.isLoggedIn(), isFalse);
    });

    test('log không chứa mật khẩu, mã OTP, JWT khi đăng nhập/đăng ký', () async {
      SharedPreferences.setMockInitialValues({});
      final logs = <String>[];
      final b = Fake({
        'POST /api/auth/send-otp': (_) => {'data': {'challengeId': 'c-9', 'resendAfterSeconds': 1, 'expiresInSeconds': 1}},
        'POST /api/auth/login': (_) => {'data': {'accessToken': fakeToken, 'userResponse': {'role': 'BENH_NHAN'}}, 'message': 'ok'},
        'POST /api/auth/register': (_) => {'data': {'accessToken': fakeToken, 'userResponse': {'role': 'BENH_NHAN'}}, 'message': 'ok'},
        'POST /api/auth/verify-otp': (_) => {'data': true},
      });
      await runZoned(
        () => with_(b, () async {
          await AuthService.sendOtp('0900000001');
          await AuthService.login('0900000001', '987654', type: 'OTP', challengeId: 'c-9');
          await AuthService.login('0900000001', fakePassword);
          await AuthService.verifyRegisterOtp('0900000009', '135791');
          await AuthService.register(registerPayload(
              phone: '0900000009', email: 'a@b.c', name: 'N', birth: '2000-01-01', gender: 'NU',
              password: fakePassword, confirmPassword: fakePassword));
          await AuthService.logout();
        }),
        zoneSpecification: ZoneSpecification(print: (_, __, ___, line) => logs.add(line)),
      );
      final all = logs.join('\n');
      for (final secret in [fakePassword, '987654', '135791', 'FAKE-TEST-JWT']) {
        expect(all.contains(secret), isFalse, reason: secret);
      }
    });
  });

  // ------------------------------------------------------------------ kết quả khám
  group('Hồ sơ, kết quả xét nghiệm, đơn thuốc (web MedicalRecordDetailPage + LabResultModal)', () {
    Map<String, dynamic> record() => {
          'id': '1',
          'code': 'PK0001',
          'date': '2026-11-15T22:30:00',
          'doctorName': 'BS An',
          'status': 'DANG_KHAM',
          'healthPlanName': 'Khám sức khỏe nhanh',
          'patientName': 'Bệnh nhân thử 1',
          'patientGender': 'NAM',
          'patientPhone': '0900000001',
          'symptoms': 'ho',
          'labOrders': [
            {'id': 5, 'name': 'Khám bệnh', 'status': 'HOAN_THANH'},
            {'id': 7, 'code': 'XN7', 'name': 'Xét nghiệm CBC', 'status': 'HOAN_THANH', 'room': 'R204A', 'doctorPerforming': 'BS Khánh',
             'createdAt': '2026-11-15T22:40:00'},
            {'id': 8, 'code': 'XN8', 'name': 'Xét nghiệm GLUCOSE', 'status': 'CHO_THUC_HIEN'},
          ],
        };
    Map<String, dynamic> lab7({bool withResult = true}) => {
          'id': 7,
          'code': 'XN7',
          'healthPlanName': 'Xét nghiệm CBC',
          'room': 'R204A',
          'doctorPerformed': 'BS Khánh',
          'status': withResult ? 'HOAN_THANH' : 'CHO_KET_QUA',
          'orderDate': '2026-11-15T22:40:00',
          if (withResult)
            'labResultResponse': {
              'id': 1,
              'date': '2026-11-15T23:00:00',
              'summary': 'Trong giới hạn',
              'paramResults': [
                {'id': 11, 'name': 'WBC', 'value': '7.2', 'unit': 'G/L', 'range': '4-10', 'rangeStatus': 'TRUNG_BINH'},
                {'id': 12, 'name': 'HGB', 'value': '170', 'unit': 'g/L', 'range': '120-160', 'rangeStatus': 'CAO'},
              ],
              'urls': [],
            },
        };

    testWidgets('đang tải → hồ sơ đúng người, chỉ định (bỏ "Khám bệnh"), xem kết quả, chưa có đơn thuốc (DT_404 HTTP 200)', (t) async {
      bigScreen(t);
      final gate = Completer<Object>();
      final b = Fake({
        'GET /api/medical-record/1': (_) => gate.future,
        'GET /api/prescriptions/medical-record/1': (_) => {'data': 'DT_404', 'message': 'Không tìm thấy thuốc'},
        'GET /api/lab-orders/7': (_) => {'data': lab7(), 'message': 'ok'},
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: MedicalRecordDetailScreen(recordId: 1)));
        await settle(t, 3);
        expect(find.byKey(const Key('rec-loading')), findsOneWidget);
        gate.complete({'data': record(), 'message': 'ok'});
        await settle(t);
        expect(find.text('Bệnh nhân thử 1'), findsOneWidget);
        expect(find.text('PK0001'), findsOneWidget);
        expect(find.text('Đang khám'), findsOneWidget);
        expect(find.byKey(const Key('rec-lab-5')), findsNothing, reason: 'bỏ dòng phí "Khám bệnh"');
        expect(find.byKey(const Key('rec-lab-7')), findsOneWidget);
        expect(find.byKey(const Key('rec-lab-view-7')), findsOneWidget);
        expect(find.byKey(const Key('rec-lab-view-8')), findsNothing, reason: 'chưa hoàn thành → chưa xem được kết quả');
        expect(find.text('Chờ thực hiện'), findsOneWidget);
        expect(find.byKey(const Key('rx-empty')), findsOneWidget);
        expect(find.text('Chưa có đơn thuốc.'), findsOneWidget);

        await t.tap(find.byKey(const Key('rec-lab-view-7')));
        await settle(t, 14);
        expect(find.byType(TestResultScreen), findsOneWidget);
        expect(find.byKey(const Key('lab-param-11')), findsOneWidget);
        expect(find.byKey(const Key('lab-param-12')), findsOneWidget);
        expect(find.text('Bình thường'), findsOneWidget);
        expect(find.text('Cao'), findsOneWidget);
        expect(find.text('Hoàn thành'), findsWidgets);
      });
    });

    testWidgets('đơn thuốc có thuốc → hiện danh sách; lỗi API đơn thuốc → báo lỗi + thử lại', (t) async {
      bigScreen(t);
      var rxMode = 'error';
      final b = Fake({
        'GET /api/medical-record/1': (_) => {'data': record(), 'message': 'ok'},
        'GET /api/prescriptions/medical-record/1': (_) => rxMode == 'error'
            ? jsonRes({'data': '', 'message': 'Lỗi'}, 500)
            : {
                'data': {
                  'id': 3,
                  'code': 'DT1',
                  'doctorCreated': 'BS An',
                  'detailResponses': [
                    {'id': 31, 'quantity': 10, 'usageInstructions': 'Ngày 2 lần',
                     'medicineResponse': {'name': 'Paracetamol', 'concentration': '500mg', 'dosageForm': 'Viên', 'unit': 'viên'}},
                  ]
                }
              },
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: MedicalRecordDetailScreen(recordId: 1)));
        await settle(t);
        expect(find.byKey(const Key('rx-error')), findsOneWidget);
        rxMode = 'ok';
        await t.tap(find.byKey(const Key('rx-retry')));
        await settle(t);
        expect(find.byKey(const Key('rx-item-31')), findsOneWidget);
        expect(find.text('Paracetamol 500mg'), findsOneWidget);
      });
    });

    testWidgets('hồ sơ không thuộc người đăng nhập (Java 404) → "Không tìm thấy"; mất kết nối → lỗi + thử lại thành công', (t) async {
      bigScreen(t);
      var mode = '404';
      final b = Fake({
        'GET /api/medical-record/1': (_) => mode == '404'
            ? jsonRes({'data': 'MR_404', 'message': 'Không tìm thấy phiếu khám'}, 404)
            : mode == 'net'
                ? throw http.ClientException('down')
                : {'data': record(), 'message': 'ok'},
        'GET /api/prescriptions/medical-record/1': (_) => {'data': 'DT_404'},
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: MedicalRecordDetailScreen(recordId: 1)));
        await settle(t);
        expect(find.text('Không tìm thấy thông tin hồ sơ'), findsOneWidget);
        mode = 'net';
        await t.tap(find.byKey(const Key('rec-retry')));
        await settle(t);
        expect(find.text(networkErrorMessage), findsOneWidget);
        mode = 'ok';
        await t.tap(find.byKey(const Key('rec-retry')));
        await settle(t);
        expect(find.byKey(const Key('rec-detail')), findsOneWidget);
      });
    });

    testWidgets('kết quả xét nghiệm: chưa có kết quả; lỗi API → thử lại', (t) async {
      bigScreen(t);
      var mode = 'pending';
      final b = Fake({
        'GET /api/lab-orders/7': (_) => mode == 'pending' ? {'data': lab7(withResult: false)} : jsonRes({'message': 'x'}, 500),
      });
      await with_(b, () async {
        await t.pumpWidget(const MaterialApp(home: TestResultScreen(labOrderId: 7)));
        await settle(t);
        expect(find.byKey(const Key('lab-no-result')), findsOneWidget);
        expect(find.text('Chờ kết quả'), findsOneWidget);
        mode = 'error';
        await t.pumpWidget(const MaterialApp(home: TestResultScreen(labOrderId: 7, key: ValueKey('again'))));
        await settle(t);
        expect(find.byKey(const Key('lab-error')), findsOneWidget);
        mode = 'pending';
        await t.tap(find.byKey(const Key('lab-retry')));
        await settle(t);
        expect(find.byKey(const Key('lab-no-result')), findsOneWidget);
      });
    });

    testWidgets('màn hồ sơ đang dùng: chạm một lần khám → mở chi tiết hồ sơ mới', (t) async {
      bigScreen(t);
      final b = Fake({
        'GET /api/patients/1': (_) => {'data': {'id': 1, 'fullName': 'Bệnh nhân thử 1', 'phone': '0900000001', 'gender': 'NAM'}},
        'GET /api/medical-record/patient/1': (_) => {'data': [record()]},
        'GET /api/medical-record/1': (_) => {'data': record()},
        'GET /api/prescriptions/medical-record/1': (_) => {'data': 'DT_404'},
      });
      await with_(b, () async {
        await t.pumpWidget(const GetMaterialApp(home: PatientProfileScreen(patientId: '1', initialTabIndex: 1)));
        await settle(t, 20);
        final item = find.text('15/11/2026 22:30'); // thẻ lần khám hiển thị ngày giờ khám
        expect(item, findsWidgets);
        await t.tap(item.first);
        await settle(t, 20);
        expect(find.byType(MedicalRecordDetailScreen), findsOneWidget);
        expect(b.where('GET', '/api/medical-record/1').length, 1);
      });
    });

    test('nhãn trạng thái theo web/Java', () {
      expect([recordStatusText('CHO_XET_NGHIEM'), recordStatusText('HUY'), labStatusText('HUY_BO'), labStatusText('CHO_KET_QUA')],
          ['Chờ xét nghiệm', 'Đã hủy', 'Đã hủy', 'Chờ kết quả']);
      expect([rangeStatusText('THAP'), genderText('NU'), dateTimeText('2026-11-15T22:30:00')], ['Thấp', 'Nữ', '15/11/2026 22:30']);
    });
  });

  // ------------------------------------------------------------------ nhận diện
  test('nhận diện: tên phòng khám; banner/tin mẫu không còn thương hiệu cũ, ảnh/nguồn ngoài hay khuyến mãi', () {
    expect(ApiConstants.appName, 'Phòng Khám Đa Khoa Thông Minh');
    final banners = BannerModel.getMockBanners();
    final news = NewsModel.getMockNews();
    final text = [
      for (final b in banners) '${b.imageUrl} ${b.title} ${b.description}',
      for (final n in news) '${n.thumbnail} ${n.title} ${n.content} ${n.author} ${n.category}',
    ].join('\n').toLowerCase();
    for (final bad in ['medlatec', 'tumed', 'http', 'ưu đãi', 'giảm', 'hotline', '1900']) {
      expect(text.contains(bad), isFalse, reason: bad);
    }
    expect(news.map((n) => n.category).toSet(), {'about_clinic', 'diagnostic_imaging', 'prevention'});
  });
}
