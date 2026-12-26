// MOBILE-SYNC-2: quy tắc thuần cho đặt lịch theo BÁC SĨ, theo DỊCH VỤ KHÁM và XÉT NGHIỆM LẺ, và danh sách "Lịch của tôi".
// Cùng hợp đồng với web bệnh nhân:
//   phongkham-client-main/src/components/Appointment/doctorBooking.js (GET /schedules/available, payload, mã lỗi bác sĩ),
//   .../serviceBooking.js (GET /specialty-services, GET /appointments/service-availability, payload, mã lỗi dịch vụ),
//   src/pages/ProfilePage.jsx + AppointmentSuccessPage.jsx (nhãn trạng thái), d8pkg/MyPackageAppointmentsPage.jsx (hủy).
// Không UI, không mạng — kiểm bằng unit test.

const slotMinutes = 30;

/// 'HH:mm' hoặc 'HH:mm:00' (giờ 00–23, phút 00–59) → 'HH:mm:00'; sai dạng/ngoài miền/giây khác 00 → null (giống normalizeTime web).
String? normalizeTime(dynamic value) {
  if (value is! String) return null;
  final m = RegExp(r'^(\d{2}):(\d{2})(?::(\d{2}))?$').firstMatch(value);
  if (m == null) return null;
  final h = int.parse(m.group(1)!), mi = int.parse(m.group(2)!);
  if (h > 23 || mi > 59) return null;
  if (m.group(3) != null && m.group(3) != '00') return null;
  return '${m.group(1)}:${m.group(2)}:00';
}

String hhmm(String time) => time.length >= 5 ? time.substring(0, 5) : time;

String _fmtMinutes(int total) => '${(total ~/ 60).toString().padLeft(2, '0')}:${(total % 60).toString().padLeft(2, '0')}';

/// 'HH:mm - HH:mm' (suất 30 phút) cho giờ khám bác sĩ.
String doctorSlotLabel(String time) {
  final start = int.parse(time.substring(0, 2)) * 60 + int.parse(time.substring(3, 5));
  return '${_fmtMinutes(start)} - ${_fmtMinutes(start + slotMinutes)}';
}

const Map<String, String> shiftLabels = {'SANG': 'Buổi sáng', 'CHIEU': 'Buổi chiều', 'TOI': 'Buổi tối'};

class SlotGroup {
  final String key;
  final String label;
  final List<String> times; // 'HH:mm:00'
  const SlotGroup(this.key, this.label, this.times);
}

class DayResult {
  final bool ok;
  final String? reason;
  final List<SlotGroup> groups;
  final num? price; // phí khám (bác sĩ) hoặc giá dự kiến (dịch vụ)
  final bool scheduled; // bác sĩ: có dòng lịch trong ngày
  const DayResult.ok(this.groups, this.price, {this.scheduled = true})
      : ok = true,
        reason = null;
  const DayResult.fail(this.reason)
      : ok = false,
        groups = const [],
        price = null,
        scheduled = false;
  Set<String> get bookable => {for (final g in groups) ...g.times};
}

bool _sameId(dynamic a, dynamic b) => a != null && b != null && '$a' == '$b';

List<SlotGroup> _group(Map<String, Set<String>> byShift, List<String> order) {
  final keys = [...order, ...(byShift.keys.where((k) => !order.contains(k)).toList()..sort())];
  final seen = <String>{};
  final out = <SlotGroup>[];
  for (final k in keys) {
    final bucket = byShift[k];
    if (bucket == null) continue;
    final times = bucket.where((t) => !seen.contains(t)).toList()..sort();
    seen.addAll(times);
    if (times.isEmpty) continue;
    out.add(SlotGroup(k, shiftLabels[k] ?? 'Ca $k', times));
  }
  return out;
}

/// Giờ đặt được của ĐÚNG bác sĩ và ĐÚNG ngày từ GET /schedules/available (web extractDoctorDay).
/// Không dùng data[0]; availableTimes là nguồn duy nhất; mảng rỗng hợp lệ; thiếu/sai kiểu/giờ sai → không hợp lệ.
DayResult extractDoctorDay(dynamic payload, {required String date, required int doctorId}) {
  if (payload is! Map || payload['data'] is! List) return const DayResult.fail('Phản hồi lịch khám không đúng định dạng');
  final days = (payload['data'] as List).where((d) => d is Map && d['date'] == date).toList();
  if (days.length != 1) return const DayResult.fail('Phản hồi lịch khám không có đúng dữ liệu của ngày đã chọn');
  final day = days.single as Map;
  if (day['doctors'] is! List) return const DayResult.fail('Phản hồi lịch khám thiếu danh sách bác sĩ');
  final byShift = <String, Set<String>>{};
  num? fee;
  for (final e in day['doctors'] as List) {
    if (e is! Map || !_sameId(e['id'], doctorId)) continue;
    if (e['availableTimes'] is! List) return const DayResult.fail('Dữ liệu giờ khả dụng của bác sĩ không hợp lệ');
    final shift = e['shift'] is String && (e['shift'] as String).isNotEmpty ? e['shift'] as String : 'KHAC';
    final bucket = byShift.putIfAbsent(shift, () => <String>{});
    for (final raw in e['availableTimes'] as List) {
      final t = normalizeTime(raw);
      if (t == null) return const DayResult.fail('Dữ liệu giờ khả dụng của bác sĩ chứa giờ không hợp lệ');
      bucket.add(t);
    }
    final f = e['examinationFee'];
    if (fee == null && f is num && f.isFinite && f >= 0) fee = f;
  }
  return DayResult.ok(_group(byShift, const ['SANG', 'CHIEU', 'TOI']), fee, scheduled: byShift.isNotEmpty);
}

/// GET /appointments/service-availability của ĐÚNG dịch vụ và ĐÚNG ngày (web extractServiceAvailability, đủ kiểm price,
/// slotMinutes, capacity, groups[].shift). Giá là DỰ KIẾN; nhóm rỗng hợp lệ (hết chỗ).
DayResult extractServiceDay(dynamic payload, {required int serviceId, required String date}) {
  if (payload is! Map || payload['data'] is! Map) return const DayResult.fail('Phản hồi giờ tiếp nhận không đúng định dạng');
  final d = payload['data'] as Map;
  if (!_sameId(d['serviceId'], serviceId) || d['date'] != date) {
    return const DayResult.fail('Phản hồi giờ tiếp nhận không thuộc dịch vụ/ngày đã chọn');
  }
  final price = d['price'];
  if (price is! num || !price.isFinite || price < 0) return const DayResult.fail('Phản hồi giờ tiếp nhận có giá không hợp lệ');
  bool posInt(dynamic v) => v is int && v > 0;
  if (!posInt(d['slotMinutes']) || !posInt(d['capacity'])) {
    return const DayResult.fail('Phản hồi giờ tiếp nhận thiếu thông tin khung giờ/sức chứa');
  }
  if (d['groups'] is! List) return const DayResult.fail('Phản hồi giờ tiếp nhận thiếu danh sách ca');
  final byShift = <String, Set<String>>{};
  for (final g in d['groups'] as List) {
    if (g is! Map || g['shift'] is! String || (g['shift'] as String).isEmpty || g['availableTimes'] is! List) {
      return const DayResult.fail('Dữ liệu ca tiếp nhận không hợp lệ');
    }
    final bucket = byShift.putIfAbsent(g['shift'] as String, () => <String>{});
    for (final raw in g['availableTimes'] as List) {
      final t = normalizeTime(raw);
      if (t == null) return const DayResult.fail('Dữ liệu giờ tiếp nhận chứa giờ không hợp lệ');
      bucket.add(t);
    }
  }
  return DayResult.ok(_group(byShift, const ['SANG', 'CHIEU']), price);
}

// ---------------------------------------------------------------- danh mục dịch vụ

enum ServiceKind { specialty, lab }

/// Loại trên danh mục /specialty-services: DICH_VU (khám theo dịch vụ) hoặc XET_NGHIEM (xét nghiệm lẻ); thiếu type = DICH_VU.
String catalogTypeOf(ServiceKind k) => k == ServiceKind.lab ? 'XET_NGHIEM' : 'DICH_VU';

List<Map<String, dynamic>> catalogItems(dynamic payload) {
  final list = payload is List ? payload : (payload is Map && payload['data'] is List ? payload['data'] as List : const []);
  return list.whereType<Map>().map((e) => Map<String, dynamic>.from(e)).toList();
}

/// Mục ĐANG nhận đặt lịch của đúng loại (web: (type ?? 'DICH_VU') === catalogTypeOf(type) && salesOpen !== false).
List<Map<String, dynamic>> bookableCatalog(List<Map<String, dynamic>> items, ServiceKind kind) => items
    .where((s) => (s['type'] ?? 'DICH_VU') == catalogTypeOf(kind) && s['salesOpen'] != false && s['id'] is int)
    .toList();

// ---------------------------------------------------------------- payload POST /appointments

/// Nhánh bác sĩ: đúng 5 trường {patientId, doctorId, date, time, symptoms}; không healthPlanId, giá, trạng thái.
Map<String, dynamic> doctorBookingPayload(
        {required int patientId, required int doctorId, required String date, required String time, String? symptoms}) =>
    {'patientId': patientId, 'doctorId': doctorId, 'date': date, 'time': normalizeTime(time) ?? time, 'symptoms': (symptoms ?? '').trim()};

/// Nhánh dịch vụ/xét nghiệm: đúng 5 trường {patientId, healthPlanId, date, time, symptoms}; không doctorId.
Map<String, dynamic> serviceBookingPayload(
        {required int patientId, required int healthPlanId, required String date, required String time, String? symptoms}) =>
    {
      'patientId': patientId,
      'healthPlanId': healthPlanId,
      'date': date,
      'time': normalizeTime(time) ?? time,
      'symptoms': (symptoms ?? '').trim(),
    };

// ---------------------------------------------------------------- lỗi POST

/// Hành động sau lỗi: tải lại giờ + bỏ giờ, chỉ bỏ giờ, tải lại (khóa tạm), tải lại hồ sơ, tải lại danh mục, không gì.
enum BookingAction { reloadClearTime, clearTime, lockRetry, reloadPatients, reloadServices, none }

class BookingError {
  final bool unknown; // có thể đã lưu: KHÔNG tự gửi lại, hướng người dùng kiểm tra lịch
  final String? code;
  final BookingAction action;
  final String message;
  const BookingError({required this.unknown, this.code, required this.action, required this.message});
}

const unknownOutcomeMessage = 'Chưa xác định yêu cầu đã được lưu hay chưa. Vui lòng kiểm tra lịch hẹn trước khi đặt lại.';

const Map<String, (BookingAction, String)> doctorErrorActions = {
  'APPT_409_DOCTOR': (BookingAction.reloadClearTime, 'Khung giờ này vừa có người đặt. Vui lòng chọn giờ khác.'),
  'APPT_409_LEAVE': (BookingAction.reloadClearTime, 'Bác sĩ nghỉ trong khung giờ này. Vui lòng chọn giờ khác.'),
  'APPT_400_SLOT': (BookingAction.reloadClearTime, 'Khung giờ không còn thuộc lịch làm việc của bác sĩ. Vui lòng chọn lại.'),
  'APPT_400_DATE': (BookingAction.reloadClearTime, 'Ngày khám nằm ngoài khoảng được phép đặt. Vui lòng chọn lại.'),
  'APPT_400_PAST': (BookingAction.reloadClearTime, 'Khung giờ đã qua. Vui lòng chọn giờ khác.'),
  'APPT_409_PATIENT': (BookingAction.clearTime, 'Bệnh nhân đã có lịch hẹn trùng khung giờ này. Vui lòng chọn giờ khác.'),
  'APPT_409_LOCK': (
    BookingAction.lockRetry,
    'Hệ thống đang xử lý lịch khác của bác sĩ/bệnh nhân. Lịch đã được tải lại; vui lòng kiểm tra và bấm đặt lịch lại.'
  ),
  'APPT_403': (BookingAction.reloadPatients, 'Bạn không có quyền đặt lịch cho bệnh nhân này.'),
};

const _serviceUnavailable = 'Dịch vụ không còn được phép đặt lịch (ngừng hoạt động hoặc đã thay đổi). Vui lòng chọn dịch vụ khác.';

const Map<String, (BookingAction, String)> serviceErrorActions = {
  'APPT_409_SERVICE_FULL': (
    BookingAction.reloadClearTime,
    'Giờ tiếp nhận này vừa đủ chỗ. Danh sách giờ đã được tải lại; vui lòng chọn giờ khác.'
  ),
  'APPT_409_PATIENT': (
    BookingAction.clearTime,
    'Bệnh nhân đã có lịch hẹn khác giao với giờ này (kể cả lịch khám bác sĩ). Danh sách giờ còn chỗ của dịch vụ không kiểm tra lịch riêng của bệnh nhân; vui lòng chọn giờ khác.'
  ),
  'APPT_409_LOCK': (
    BookingAction.lockRetry,
    'Hệ thống đang xử lý lịch khác của dịch vụ/bệnh nhân. Danh sách giờ đã được tải lại; vui lòng kiểm tra và bấm đặt lịch lại.'
  ),
  'APPT_400_SERVICE_SLOT': (BookingAction.reloadClearTime, 'Giờ đã chọn không thuộc khung nhận lịch của dịch vụ. Vui lòng chọn lại.'),
  'APPT_400_DATE': (BookingAction.reloadClearTime, 'Ngày đã chọn nằm ngoài khoảng được phép đặt. Vui lòng chọn lại.'),
  'APPT_400_PAST': (BookingAction.reloadClearTime, 'Giờ đã chọn đã qua. Vui lòng chọn giờ khác.'),
  'APPT_400_SERVICE': (BookingAction.reloadServices, _serviceUnavailable),
  'APPT_409_SERVICE_NOT_ON_SALE': (
    BookingAction.reloadServices,
    'Dịch vụ khám này đang tạm ngừng nhận đặt lịch trực tuyến. Danh sách dịch vụ đã được tải lại; vui lòng chọn dịch vụ khác hoặc đặt khám với bác sĩ.'
  ),
  'APPT_409_PACKAGE_NOT_ON_SALE': (BookingAction.reloadServices, 'Gói khám này đang tạm ngừng nhận đặt lịch. Vui lòng chọn dịch vụ khác.'),
  'EXAM_FEE_400': (BookingAction.reloadServices, _serviceUnavailable),
  'HP_500_PKG': (BookingAction.reloadServices, _serviceUnavailable),
  'APPT_500_SERVICE_PRICE': (BookingAction.none, 'Giá dịch vụ chưa được cấu hình. Vui lòng liên hệ phòng khám.'),
  'APPT_403': (BookingAction.reloadPatients, 'Bạn không có quyền đặt lịch cho bệnh nhân này.'),
  'APPT_400_PATIENT': (BookingAction.reloadPatients, 'Hồ sơ bệnh nhân không hợp lệ. Danh sách bệnh nhân đã được tải lại.'),
};

/// Phân loại lỗi POST đặt lịch (web classifyBookingError): không nhận/không đọc được phản hồi hoặc 5xx không mã đã biết →
/// unknown (có thể đã lưu); mã nghiệp vụ đã biết → bị từ chối kèm hành động. Không trường hợp nào tự gửi lại.
BookingError classifyBookingError(
    {int? status, String? code, String? message, bool network = false, required Map<String, (BookingAction, String)> actions}) {
  if (network || status == null) {
    return const BookingError(unknown: true, action: BookingAction.none, message: unknownOutcomeMessage);
  }
  if (status == 401) {
    return BookingError(unknown: false, code: code, action: BookingAction.none, message: 'Bạn cần đăng nhập để thực hiện thao tác này.');
  }
  if (code != null && actions.containsKey(code)) {
    final a = actions[code]!;
    return BookingError(unknown: false, code: code, action: a.$1, message: a.$2);
  }
  if (code == 'APPT_500_FEE') {
    return BookingError(
        unknown: false, code: code, action: BookingAction.none, message: 'Phí khám của bác sĩ chưa được cấu hình. Vui lòng liên hệ phòng khám.');
  }
  if (status >= 500) return const BookingError(unknown: true, action: BookingAction.none, message: unknownOutcomeMessage);
  final m = (message != null && message.trim().isNotEmpty) ? message : null;
  if (status == 409) {
    return BookingError(unknown: false, code: code, action: BookingAction.reloadClearTime, message: m ?? 'Khung giờ không còn khả dụng.');
  }
  return BookingError(
      unknown: false, code: code, action: BookingAction.none, message: m ?? 'Đặt lịch thất bại. Vui lòng kiểm tra lại thông tin.');
}

// ---------------------------------------------------------------- "Lịch của tôi"

/// Nhãn trạng thái theo web (ProfilePage + AppointmentSuccessPage + trang lịch gói).
const Map<String, String> appointmentStatusLabel = {
  'CHO_THANH_TOAN': 'Chờ thanh toán',
  'DA_THANH_TOAN': 'Đã thanh toán',
  'DA_XAC_NHAN': 'Đã xác nhận',
  'DANG_KHAM': 'Đang khám',
  'HOAN_THANH': 'Đã tiếp nhận',
  'HUY': 'Đã hủy',
  'KHONG_DEN': 'Không đến',
};

String appointmentStatusText(String? s) => appointmentStatusLabel[s] ?? (s == null || s.isEmpty ? 'Không xác định' : s);

enum AppointmentKind { package, doctor, specialty, other }

class MyAppointment {
  final int id;
  final AppointmentKind kind;
  final String title; // bác sĩ / dịch vụ / gói
  final String patientName;
  final String date; // yyyy-MM-dd
  final String time; // HH:mm
  final String status;
  final num? price;
  final String? cancelReason;
  final Map<String, dynamic> raw;
  const MyAppointment({
    required this.id,
    required this.kind,
    required this.title,
    required this.patientName,
    required this.date,
    required this.time,
    required this.status,
    this.price,
    this.cancelReason,
    required this.raw,
  });

  /// Backend (PackageCancelCommand) chỉ cho bệnh nhân hủy lịch GÓI và lịch DỊCH VỤ CHUYÊN KHOA (không bác sĩ, dịch vụ thuộc
  /// danh mục /specialty-services — gồm khám theo dịch vụ và xét nghiệm lẻ), khi đang DA_XAC_NHAN. Lịch bác sĩ: không.
  /// Hạn 2 giờ trước giờ hẹn do backend quyết định (APPT_409_CANCEL_NOT_ALLOWED).
  bool get canCancel => status == 'DA_XAC_NHAN' && (kind == AppointmentKind.package || kind == AppointmentKind.specialty);
}

String _t(dynamic v) => v is String ? hhmm(v) : '';

/// Gộp GET /appointments/me (lịch của hồ sơ chính) và GET /appointments/packages (lịch gói của mọi hồ sơ liên kết):
/// lịch gói chỉ lấy từ /packages; dòng /me là lịch gói (packageVersionId/slotId khác null hoặc trùng id) bị bỏ để không hiện trùng.
/// `specialtyIds`: id dịch vụ trong danh mục /specialty-services (để biết lịch dịch vụ chuyên khoa được hủy).
List<MyAppointment> mergeMyAppointments(List<Map<String, dynamic>> me, List<Map<String, dynamic>> packages, Set<int> specialtyIds) {
  final out = <MyAppointment>[];
  final pkgIds = <int>{};
  for (final p in packages) {
    final id = p['id'];
    if (id is! int || !pkgIds.add(id)) continue;
    out.add(MyAppointment(
      id: id,
      kind: AppointmentKind.package,
      title: '${p['packageName'] ?? 'Gói khám'}',
      patientName: '${p['patientName'] ?? ''}',
      date: '${p['date'] ?? ''}',
      time: _t(p['time']),
      status: '${p['status'] ?? ''}',
      price: p['lockedPrice'] is num ? p['lockedPrice'] as num : null,
      cancelReason: p['cancelReason'] is String ? p['cancelReason'] as String : null,
      raw: p,
    ));
  }
  final seen = <int>{};
  for (final a in me) {
    final id = a['id'];
    if (id is! int || pkgIds.contains(id) || !seen.add(id)) continue;
    if (a['packageVersionId'] != null || a['slotId'] != null) continue; // lịch gói: đã có ở /packages hoặc không thuộc hồ sơ hiện
    final doctor = a['doctorResponse'];
    final plan = a['healthPlanResponse'];
    final hasDoctor = doctor is Map && doctor['id'] != null;
    final planId = plan is Map && plan['id'] is int ? plan['id'] as int : null;
    final kind = hasDoctor
        ? AppointmentKind.doctor
        : (planId != null && specialtyIds.contains(planId) ? AppointmentKind.specialty : AppointmentKind.other);
    final title = hasDoctor
        ? '${doctor['fullName'] ?? doctor['position'] ?? 'Bác sĩ'}'
        : (plan is Map && plan['name'] != null ? '${plan['name']}' : 'Khám bệnh');
    final patient = a['patientResponse'];
    out.add(MyAppointment(
      id: id,
      kind: kind,
      title: title,
      patientName: patient is Map ? '${patient['fullName'] ?? ''}' : '',
      date: '${a['date'] ?? ''}',
      time: _t(a['time']),
      status: '${a['status'] ?? ''}',
      price: a['totalAmount'] is num ? a['totalAmount'] as num : null,
      raw: a,
    ));
  }
  out.sort((x, y) => '${y.date} ${y.time}'.compareTo('${x.date} ${x.time}')); // mới nhất trước
  return out;
}
