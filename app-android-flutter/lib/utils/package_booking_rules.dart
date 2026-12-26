// MOBILE-SYNC-1: quy tắc thuần cho luồng đặt GÓI KHÁM, cùng hợp đồng với web bệnh nhân (/goi-kham):
//   phongkham-client-main/src/d8pkg/PackageBookingPage.jsx, MyPackageAppointmentsPage.jsx, packageContent.js.
// Không có UI, không gọi mạng — để kiểm bằng unit test.

/// Ngày lịch phòng khám (Asia/Ho_Chi_Minh, UTC+7), chỉ phần ngày.
DateTime clinicToday([DateTime? nowUtc]) {
  final t = (nowUtc ?? DateTime.now().toUtc()).toUtc().add(const Duration(hours: 7));
  return DateTime.utc(t.year, t.month, t.day);
}

/// Bệnh nhân đặt từ NGÀY MAI đến 8 ngày tới (web: bookableWindow, addDays(today,1)…addDays(today,8)).
List<DateTime> bookableDates([DateTime? nowUtc]) {
  final today = clinicToday(nowUtc);
  return [for (var i = 1; i <= 8; i++) today.add(Duration(days: i))];
}

String ymd(DateTime d) =>
    '${d.year.toString().padLeft(4, '0')}-${d.month.toString().padLeft(2, '0')}-${d.day.toString().padLeft(2, '0')}';

/// "2026-11-18" → "18/11/2026"
String dayText(String isoDate) => isoDate.split('-').reversed.join('/');

const _weekdays = ['Thứ 2', 'Thứ 3', 'Thứ 4', 'Thứ 5', 'Thứ 6', 'Thứ 7', 'Chủ nhật'];
String weekdayText(DateTime d) => _weekdays[d.weekday - 1];

/// 450000 → "450.000 đ" (giống money() của web)
String money(num? value) {
  if (value == null) return '';
  final digits = value.round().toString();
  final buf = StringBuffer();
  for (var i = 0; i < digits.length; i++) {
    if (i > 0 && (digits.length - i) % 3 == 0) buf.write('.');
    buf.write(digits[i]);
  }
  return '$buf đ';
}

final _timeRe = RegExp(r'^([01]\d|2[0-3]):[0-5]\d(:[0-5]\d)?$');

class TimeGroup {
  final String key; // SANG | CHIEU
  final String label;
  final List<String> times; // "HH:mm"
  const TimeGroup(this.key, this.label, this.times);
}

class AvailabilityResult {
  final bool ok;
  final String? reason;
  final List<TimeGroup> groups;
  final num? price;
  const AvailabilityResult.ok(this.groups, this.price)
      : ok = true,
        reason = null;
  const AvailabilityResult.fail(this.reason)
      : ok = false,
        groups = const [],
        price = null;
  List<String> get allTimes => [for (final g in groups) ...g.times];
}

/// Đọc phản hồi GET /api/appointments/service-availability của ĐÚNG gói và ĐÚNG ngày.
/// CHẶT HƠN trang gói của web (web chỉ đọc groups): kiểm data.serviceId, data.date, groups là mảng, giờ đúng dạng.
/// Gom giờ thành "Buổi sáng" (< 12:00) và "Buổi chiều" (≥ 12:00) như web; loại trùng, sắp xếp.
AvailabilityResult parsePackageAvailability(dynamic payload, {required int serviceId, required String date}) {
  if (payload is! Map || payload['data'] is! Map) {
    return const AvailabilityResult.fail('Phản hồi giờ trống không đúng định dạng');
  }
  final data = payload['data'] as Map;
  if (data['serviceId'] == null || data['serviceId'].toString() != serviceId.toString() || data['date'] != date) {
    return const AvailabilityResult.fail('Phản hồi giờ trống không thuộc gói/ngày đã chọn');
  }
  if (data['groups'] is! List) {
    return const AvailabilityResult.fail('Phản hồi giờ trống thiếu danh sách ca');
  }
  final times = <String>{};
  for (final g in data['groups'] as List) {
    if (g is! Map || g['availableTimes'] is! List) {
      return const AvailabilityResult.fail('Dữ liệu ca không hợp lệ');
    }
    for (final raw in g['availableTimes'] as List) {
      if (raw is! String || !_timeRe.hasMatch(raw)) {
        return const AvailabilityResult.fail('Dữ liệu giờ không hợp lệ');
      }
      times.add(raw.substring(0, 5));
    }
  }
  final sorted = times.toList()..sort();
  final groups = <TimeGroup>[
    TimeGroup('SANG', 'Buổi sáng', sorted.where((t) => t.compareTo('12:00') < 0).toList()),
    TimeGroup('CHIEU', 'Buổi chiều', sorted.where((t) => t.compareTo('12:00') >= 0).toList()),
  ].where((g) => g.times.isNotEmpty).toList();
  final price = data['price'] is num ? data['price'] as num : null;
  return AvailabilityResult.ok(groups, price);
}

/// Body POST /api/appointments cho gói: ĐÚNG 5 trường như web (không doctorId, giá, trạng thái).
Map<String, dynamic> packageBookingPayload({
  required int patientId,
  required int packageId,
  required String date,
  required String time,
  String? symptoms,
}) =>
    {
      'patientId': patientId,
      'healthPlanId': packageId,
      'date': date,
      'time': time.length == 5 ? '$time:00' : time,
      'symptoms': (symptoms ?? '').trim(),
    };

const cashPaymentNote = 'Thanh toán tiền mặt tại quầy tiếp nhận khi đến khám.';

/// Câu lỗi theo mã trong `data` của phản hồi lỗi. Mã có trong web (packageContent.js ERROR_TEXT) dùng NGUYÊN câu của web;
/// mã gói/hủy khác dùng câu của backend (ErrorCode.java).
const Map<String, String> packageErrorText = {
  'APPT_409_PACKAGE_NOT_ON_SALE': 'Gói này đang tạm ngừng nhận đặt lịch. Vui lòng chọn gói khác hoặc liên hệ phòng khám.',
  'APPT_409_SERVICE_FULL': 'Khung giờ này đã đủ chỗ. Vui lòng chọn một giờ khác.',
  'APPT_409_PACKAGE_FULL': 'Suất khám của gói đã đủ chỗ. Vui lòng chọn một giờ khác.',
  'APPT_409_PACKAGE_RESOURCE_FULL':
      'Phòng hoặc nhân lực thực hiện gói đã hết chỗ hoặc không khả dụng ở giờ này. Vui lòng chọn một giờ khác.',
  'APPT_409_PACKAGE_SLOT_CLOSED': 'Suất khám của gói không mở hoặc không tồn tại. Vui lòng chọn ngày hoặc giờ khác.',
  'APPT_409_PATIENT': 'Người khám đã có lịch trùng giờ này. Vui lòng chọn một giờ khác.',
  'APPT_400_SERVICE_SLOT':
      'Giờ này không nằm trong khung nhận lịch (sáng 07:00–11:30, chiều 13:00–16:30). Vui lòng chọn lại giờ.',
  'APPT_400_DATE': 'Ngày khám nằm ngoài khoảng được đặt (từ ngày mai đến 8 ngày tới). Vui lòng chọn lại ngày.',
  'APPT_400_PAST': 'Giờ đã chọn đã qua. Vui lòng chọn giờ khác.',
  'APPT_400_REQ': 'Thiếu người khám, ngày hoặc giờ khám. Vui lòng chọn đủ thông tin.',
  'APPT_403': 'Bạn không có quyền đặt lịch cho hồ sơ này. Vui lòng chọn hồ sơ của bạn hoặc người thân đã liên kết.',
  'APPT_409_LOCK': 'Hệ thống đang xử lý lịch này. Vui lòng thử lại sau vài giây.',
  'APPT_409_RETRY': 'Lịch vừa thay đổi. Vui lòng tải lại trang và thử lại.',
  'APPT_400_SERVICE': 'Gói này hiện không đặt lịch được. Vui lòng chọn gói khác hoặc liên hệ phòng khám.',
  'APPT_409_CANCEL_NOT_ALLOWED':
      'Không hủy được lịch này (đã quá hạn hủy 2 giờ trước giờ hẹn hoặc lịch không còn ở trạng thái đã xác nhận).',
  'APPT_409_CANCEL_AFTER_RECEPTION':
      'Lịch đã được tiếp nhận tại quầy nên không hủy được trên ứng dụng. Vui lòng liên hệ quầy tiếp nhận.',
};

/// Mã lỗi khiến danh sách giờ phải tải lại (giờ vừa hết chỗ/đóng).
const reloadTimeCodes = {
  'APPT_409_SERVICE_FULL',
  'APPT_409_PACKAGE_FULL',
  'APPT_409_PACKAGE_RESOURCE_FULL',
  'APPT_409_PACKAGE_SLOT_CLOSED',
  'APPT_400_SERVICE_SLOT',
  'APPT_400_PAST',
};

String explainPackageError({int? status, String? code, String? message, bool network = false}) {
  if (network) return 'Không kết nối được máy chủ. Vui lòng kiểm tra mạng và thử lại.';
  if (status == 401 || code == 'AUTH_401_REQUIRED' || code == 'LOGIN_401') {
    return 'Bạn cần đăng nhập để thực hiện thao tác này.';
  }
  if (code != null && packageErrorText.containsKey(code)) return packageErrorText[code]!;
  if (message != null && message.trim().isNotEmpty) return message;
  return 'Có lỗi xảy ra. Vui lòng thử lại.';
}

/// Nhãn trạng thái lịch gói (web MyPackageAppointmentsPage STATUS).
const Map<String, String> packageStatusLabel = {
  'DA_XAC_NHAN': 'Đã xác nhận',
  'HOAN_THANH': 'Đã tiếp nhận',
  'HUY': 'Đã hủy',
  'KHONG_DEN': 'Không đến',
};

String statusLabel(String? status) => packageStatusLabel[status] ?? (status ?? '');

/// Chỉ lịch DA_XAC_NHAN mới có nút hủy (web: a.status === 'DA_XAC_NHAN').
bool canCancelPackageAppointment(String? status) => status == 'DA_XAC_NHAN';

/// Dữ liệu đã chốt tại thời điểm bấm "Xác nhận đặt lịch" (không đọc lại từ state đang thay đổi).
class BookingSnapshot {
  final int patientId;
  final String patientName;
  final int packageId;
  final String packageName;
  final String date; // yyyy-MM-dd
  final String time; // HH:mm
  final num? price;
  const BookingSnapshot({
    required this.patientId,
    required this.patientName,
    required this.packageId,
    required this.packageName,
    required this.date,
    required this.time,
    this.price,
  });
}

/// Nội dung hiển thị ở màn thành công.
class BookingSummary {
  final int? appointmentId;
  final String packageName;
  final String patientName;
  final String date;
  final String time;
  final num? price;
  const BookingSummary({
    required this.appointmentId,
    required this.packageName,
    required this.patientName,
    required this.date,
    required this.time,
    required this.price,
  });
}

String? _str(dynamic v) => v is String && v.trim().isNotEmpty ? v.trim() : null;

/// Ưu tiên thông tin của lịch backend vừa tạo (AppointmentResponse); trường nào thiếu/không hợp lệ thì dùng dữ liệu đã chốt
/// lúc bấm xác nhận. Không đọc state màn hình.
BookingSummary summarizeBooking(Map<String, dynamic>? created, BookingSnapshot snap) {
  final c = created ?? const <String, dynamic>{};
  final plan = c['healthPlanResponse'];
  final patient = c['patientResponse'];
  final rawDate = _str(c['date']);
  final rawTime = _str(c['time']);
  return BookingSummary(
    appointmentId: c['id'] is int ? c['id'] as int : null,
    packageName: (plan is Map ? _str(plan['name']) : null) ?? snap.packageName,
    patientName: (patient is Map ? _str(patient['fullName']) : null) ?? snap.patientName,
    date: rawDate != null && RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(rawDate) ? rawDate : snap.date,
    time: rawTime != null && _timeRe.hasMatch(rawTime) ? rawTime.substring(0, 5) : snap.time,
    price: c['lockedPrice'] is num ? c['lockedPrice'] as num : snap.price,
  );
}
