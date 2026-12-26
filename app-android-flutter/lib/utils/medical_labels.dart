// MOBILE-SYNC-3: nhãn hồ sơ / xét nghiệm theo web bệnh nhân (pages/MedicalRecordDetailPage.jsx, ProfilePage.jsx,
// components/MedicalRecord/LabResultModal.jsx) và enum Java (MedicalRecord.RecordStatus, LabOrder.TestStatus,
// LabResultDetail.RangeStatus). Không UI, không mạng.

/// Trạng thái phiếu khám (RecordStatus) + trạng thái thanh toán dòng phí (web getStatusText).
const Map<String, String> recordStatusLabel = {
  'CHO_KHAM': 'Chờ khám',
  'DANG_KHAM': 'Đang khám',
  'CHO_XET_NGHIEM': 'Chờ xét nghiệm',
  'HOAN_THANH': 'Hoàn thành',
  'HUY': 'Đã hủy',
  'DA_THANH_TOAN': 'Đã thanh toán',
  'THANH_TOAN_MOT_PHAN': 'Thanh toán một phần',
  'CHUA_THANH_TOAN': 'Chưa thanh toán',
  'CHO_THUC_HIEN': 'Chờ thực hiện',
  'DANG_THUC_HIEN': 'Đang thực hiện',
};

/// Trạng thái chỉ định xét nghiệm (LabOrder.TestStatus: CHO_THUC_HIEN, DANG_THUC_HIEN, CHO_KET_QUA, HOAN_THANH, HUY_BO).
const Map<String, String> labStatusLabel = {
  'CHO_THUC_HIEN': 'Chờ thực hiện',
  'DANG_THUC_HIEN': 'Đang thực hiện',
  'CHO_KET_QUA': 'Chờ kết quả',
  'HOAN_THANH': 'Hoàn thành',
  'HUY_BO': 'Đã hủy',
  'HUY': 'Đã hủy',
};

/// Mức chỉ số so với khoảng tham chiếu (RangeStatus).
const Map<String, String> rangeStatusLabel = {
  'THAP': 'Thấp',
  'TRUNG_BINH': 'Bình thường',
  'CAO': 'Cao',
  'CHUA_XAC_DINH': 'Chưa xác định',
};

String recordStatusText(String? s) => recordStatusLabel[s] ?? (s == null || s.isEmpty ? '--' : s);
String labStatusText(String? s) => labStatusLabel[s] ?? (s == null || s.isEmpty ? '--' : s);
String rangeStatusText(String? s) => rangeStatusLabel[s] ?? (s == null || s.isEmpty ? '--' : s);

String genderText(String? g) => g == 'NAM' ? 'Nam' : g == 'NU' ? 'Nữ' : g == 'KHAC' ? 'Khác' : (g ?? '--');

/// Dòng "Khám bệnh" (phí khám) không phải chỉ định xét nghiệm (web isExamFeeName).
bool isExamFeeName(Map<String, dynamic> lab) => '${lab['name'] ?? ''}'.toLowerCase() == 'khám bệnh';

/// Chỉ xem được kết quả khi chỉ định đã hoàn thành (web: lab.status === 'HOAN_THANH').
bool labHasViewableResult(String? status) => status == 'HOAN_THANH';

/// '2026-11-15T22:30:00' → '15/11/2026 22:30'; thiếu → '--'.
String dateTimeText(dynamic v) {
  if (v is! String || v.isEmpty) return '--';
  final d = DateTime.tryParse(v);
  if (d == null) return v;
  String two(int n) => n.toString().padLeft(2, '0');
  final hasTime = v.contains('T') || v.contains(' ');
  return '${two(d.day)}/${two(d.month)}/${d.year}${hasTime ? ' ${two(d.hour)}:${two(d.minute)}' : ''}';
}

String orDash(dynamic v) => v == null || '$v'.trim().isEmpty ? '--' : '$v';
