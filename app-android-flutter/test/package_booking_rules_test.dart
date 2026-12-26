// MOBILE-SYNC-1: unit test quy tắc thuần của luồng đặt gói (không mạng, không UI).
import 'package:flutter_test/flutter_test.dart';
import 'package:tumed/models/patient.dart';
import 'package:tumed/utils/package_booking_rules.dart';

void main() {
  group('cửa sổ ngày (web bookableWindow: mai..+8, giờ Việt Nam)', () {
    test('8 ngày, bắt đầu từ ngày mai theo UTC+7', () {
      // 17/11 18:30 UTC = 18/11 01:30 giờ VN → ngày mai là 19/11
      final d = bookableDates(DateTime.utc(2026, 11, 17, 18, 30));
      expect(d.length, 8);
      expect(ymd(d.first), '2026-11-19');
      expect(ymd(d.last), '2026-11-26');
    });
    test('qua tháng/năm', () {
      final d = bookableDates(DateTime.utc(2026, 12, 28, 3));
      expect(ymd(d.first), '2026-12-29');
      expect(ymd(d.last), '2027-01-05');
    });
  });

  group('parsePackageAvailability (chặt hơn web)', () {
    Map<String, dynamic> ok(List<List<String>> groups) => {
          'data': {
            'serviceId': 4,
            'date': '2026-11-19',
            'groups': [for (final g in groups) {'availableTimes': g}],
          }
        };
    test('gom sáng/chiều, loại trùng, sắp xếp, bỏ giây', () {
      final r = parsePackageAvailability(ok([
        ['13:30:00', '08:00:00'],
        ['08:00:00', '07:00:00']
      ]), serviceId: 4, date: '2026-11-19');
      expect(r.ok, isTrue);
      expect(r.groups.map((g) => g.key), ['SANG', 'CHIEU']);
      expect(r.groups[0].times, ['07:00', '08:00']);
      expect(r.groups[1].times, ['13:30']);
    });
    test('không có giờ → danh sách rỗng (hết chỗ)', () {
      final r = parsePackageAvailability(ok([[]]), serviceId: 4, date: '2026-11-19');
      expect(r.ok, isTrue);
      expect(r.allTimes, isEmpty);
    });
    test('đối chứng âm: sai gói / sai ngày / thiếu groups / giờ sai dạng / sai định dạng', () {
      expect(parsePackageAvailability(ok([['08:00:00']]), serviceId: 5, date: '2026-11-19').ok, isFalse);
      expect(parsePackageAvailability(ok([['08:00:00']]), serviceId: 4, date: '2026-11-20').ok, isFalse);
      expect(
          parsePackageAvailability({'data': {'serviceId': 4, 'date': '2026-11-19'}}, serviceId: 4, date: '2026-11-19').ok,
          isFalse);
      expect(parsePackageAvailability(ok([['8h']]), serviceId: 4, date: '2026-11-19').ok, isFalse);
      expect(parsePackageAvailability(ok([['25:00:00']]), serviceId: 4, date: '2026-11-19').ok, isFalse);
      expect(parsePackageAvailability([], serviceId: 4, date: '2026-11-19').ok, isFalse);
    });
  });

  test('payload POST đúng 5 trường, giờ HH:mm:00', () {
    final p = packageBookingPayload(patientId: 7, packageId: 4, date: '2026-11-19', time: '08:00', symptoms: '  mệt ');
    expect(p.keys.toSet(), {'patientId', 'healthPlanId', 'date', 'time', 'symptoms'});
    expect(p['time'], '08:00:00');
    expect(p['healthPlanId'], 4);
    expect(p['symptoms'], 'mệt');
  });

  group('mã lỗi', () {
    test('mã gói, quyền, yêu cầu, hủy đều có câu riêng', () {
      for (final c in [
        'APPT_403',
        'APPT_400_REQ',
        'APPT_400_PAST',
        'APPT_409_PACKAGE_NOT_ON_SALE',
        'APPT_409_PACKAGE_FULL',
        'APPT_409_PACKAGE_RESOURCE_FULL',
        'APPT_409_PACKAGE_SLOT_CLOSED',
        'APPT_409_CANCEL_NOT_ALLOWED',
        'APPT_409_CANCEL_AFTER_RECEPTION',
      ]) {
        expect(explainPackageError(status: 409, code: c, message: 'backend-msg'), packageErrorText[c], reason: c);
      }
    });
    test('mã lạ → câu backend; không có gì → câu chung; 401; mạng', () {
      expect(explainPackageError(status: 400, code: 'X_UNKNOWN', message: 'Thông điệp backend'), 'Thông điệp backend');
      expect(explainPackageError(status: 500), 'Có lỗi xảy ra. Vui lòng thử lại.');
      expect(explainPackageError(status: 401), contains('đăng nhập'));
      expect(explainPackageError(network: true), contains('Không kết nối'));
    });
    test('mã hết chỗ/đóng suất → tải lại giờ', () {
      expect(reloadTimeCodes.contains('APPT_409_PACKAGE_FULL'), isTrue);
      expect(reloadTimeCodes.contains('APPT_409_PACKAGE_SLOT_CLOSED'), isTrue);
      expect(reloadTimeCodes.contains('APPT_403'), isFalse);
    });
  });

  test('trạng thái và quyền hủy', () {
    expect(statusLabel('HUY'), 'Đã hủy');
    expect(statusLabel('HOAN_THANH'), 'Đã tiếp nhận');
    expect(canCancelPackageAppointment('DA_XAC_NHAN'), isTrue);
    for (final s in ['HUY', 'HOAN_THANH', 'KHONG_DEN', null]) {
      expect(canCancelPackageAppointment(s), isFalse);
    }
  });

  test('money và dayText giống web', () {
    expect(money(450000), '450.000 đ');
    expect(money(1250000), '1.250.000 đ');
    expect(dayText('2026-11-19'), '19/11/2026');
  });

  test('Patient.verified đọc từ JSON verified (PatientResponse.isVerified)', () {
    expect(Patient.fromJson({'id': 1, 'fullName': 'A', 'verified': true}).verified, isTrue);
    expect(Patient.fromJson({'id': 2, 'fullName': 'B', 'verified': false}).verified, isFalse);
    expect(Patient.fromJson({'id': 3, 'fullName': 'C'}).verified, isFalse);
  });
}
