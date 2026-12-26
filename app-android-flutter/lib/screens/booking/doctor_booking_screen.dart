import 'package:flutter/material.dart';

import '../../services/clinic_booking_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/clinic_booking_rules.dart';
import '../../utils/package_booking_rules.dart' show bookableDates, ymd, weekdayText, money;
import 'clinic_booking_confirm_screen.dart';

/// MOBILE-SYNC-2: khám chuyên khoa theo BÁC SĨ (web AppointmentForm nhánh CHUYEN_KHOA).
/// Bác sĩ của khoa: GET /departments/{id}/doctors. Ngày: mai..+8 (giờ VN). Giờ: CHỈ từ availableTimes của
/// GET /schedules/available cho đúng (bác sĩ, ngày); đổi bác sĩ/ngày → phản hồi đến muộn của lựa chọn cũ bị bỏ.
class DoctorBookingScreen extends StatefulWidget {
  final int patientId;
  final String patientName;
  final int departmentId;
  final String departmentName;

  const DoctorBookingScreen({
    super.key,
    required this.patientId,
    required this.patientName,
    required this.departmentId,
    required this.departmentName,
  });

  @override
  State<DoctorBookingScreen> createState() => _DoctorBookingScreenState();
}

class _DoctorBookingScreenState extends State<DoctorBookingScreen> {
  List<Map<String, dynamic>>? _doctors;
  String? _doctorsError;
  Map<String, dynamic>? _doctor;
  late final List<DateTime> _dates = bookableDates();
  late String _date = ymd(_dates.first);
  DayResult? _day;
  String? _dayError;
  bool _loadingDay = false;
  int _daySeq = 0; // yêu cầu giờ mới nhất
  String? _time;
  String? _notice;

  @override
  void initState() {
    super.initState();
    _loadDoctors();
  }

  Future<void> _loadDoctors() async {
    final r = await ClinicBookingService.getDoctorsByDepartment(widget.departmentId);
    if (!mounted) return;
    setState(() {
      _doctors = r.data ?? [];
      _doctorsError = r.error;
    });
  }

  int? get _doctorId => _doctor?['id'] as int?;

  void _chooseDoctor(Map<String, dynamic> d) {
    if (_doctorId == d['id']) return;
    setState(() {
      _doctor = d;
      _notice = null;
    });
    _loadDay();
  }

  void _chooseDate(String value) {
    if (value == _date) return;
    setState(() {
      _date = value;
      _notice = null;
    });
    _loadDay();
  }

  Future<void> _loadDay() async {
    final doctorId = _doctorId;
    if (doctorId == null) return;
    final date = _date;
    final seq = ++_daySeq;
    setState(() {
      _loadingDay = true;
      _day = null;
      _dayError = null;
      _time = null;
    });
    final r = await ClinicBookingService.getDoctorDay(doctorId, date);
    // Chỉ áp dụng phản hồi của yêu cầu mới nhất VÀ đúng (bác sĩ, ngày) đang chọn.
    if (!mounted || seq != _daySeq || _doctorId != doctorId || _date != date) {
      return;
    }
    setState(() {
      _loadingDay = false;
      _day = r.data;
      _dayError = r.error;
    });
  }

  Future<void> _next() async {
    final d = _doctor, t = _time;
    if (d == null || t == null || _loadingDay) return;
    final action = await Navigator.of(context).push<BookingAction>(MaterialPageRoute(
      builder: (_) => ClinicBookingConfirmScreen(
        draft: BookingDraft.doctor(
          patientId: widget.patientId,
          patientName: widget.patientName,
          doctorId: d['id'] as int,
          doctorName: '${d['fullName'] ?? 'Bác sĩ'}',
          departmentName: widget.departmentName,
          date: _date,
          time: t,
          price: _day?.price,
        ),
      ),
    ));
    if (!mounted || action == null) return;
    switch (action) {
      case BookingAction.reloadClearTime:
      case BookingAction.lockRetry:
        setState(() => _notice = 'Danh sách giờ đã được tải lại; vui lòng chọn lại giờ.');
        _loadDay();
      case BookingAction.clearTime:
        setState(() => _time = null);
      case BookingAction.reloadPatients:
        Navigator.of(context).pop();
      case BookingAction.reloadServices:
      case BookingAction.none:
        break;
    }
  }

  @override
  Widget build(BuildContext context) {
    final day = _day;
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(title: const Text('Khám chuyên khoa'), backgroundColor: Colors.white, foregroundColor: AppColors.primary),
      body: ListView(
        key: const Key('dr-list'),
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
        children: [
          Text('Người khám: ${widget.patientName}', key: const Key('dr-patient')),
          Text('Chuyên khoa: ${widget.departmentName}', style: const TextStyle(color: AppColors.textSecondary)),
          const SizedBox(height: 12),
          const Text('1. Chọn bác sĩ', style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
          const SizedBox(height: 8),
          if (_doctors == null) const Center(child: Padding(padding: EdgeInsets.all(12), child: CircularProgressIndicator())),
          if (_doctorsError != null) _box(_doctorsError!, const Key('dr-doctors-error')),
          if (_doctors != null && _doctors!.isEmpty && _doctorsError == null) const Text('Khoa này chưa có bác sĩ nhận lịch.'),
          ...?_doctors?.map((d) => Card(
                key: Key('dr-doctor-${d['id']}'),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                  side: BorderSide(color: _doctorId == d['id'] ? AppColors.primary : Colors.transparent, width: 2),
                ),
                child: ListTile(
                  leading: const Icon(Icons.person, color: AppColors.primary),
                  title: Text('${d['fullName'] ?? 'Bác sĩ'}'),
                  subtitle: d['position'] != null ? Text('${d['position']}') : null,
                  onTap: () => _chooseDoctor(d),
                ),
              )),
          if (_doctor != null) ...[
            const SizedBox(height: 12),
            const Text('2. Chọn ngày và giờ khám', style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
            const SizedBox(height: 8),
            SizedBox(
              height: 64,
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                itemCount: _dates.length,
                separatorBuilder: (_, __) => const SizedBox(width: 8),
                itemBuilder: (_, i) {
                  final v = ymd(_dates[i]);
                  return ChoiceChip(
                    key: Key('dr-date-$v'),
                    label: Column(mainAxisSize: MainAxisSize.min, children: [
                      Text(weekdayText(_dates[i]), style: const TextStyle(fontSize: 11)),
                      Text('${v.substring(8, 10)}/${v.substring(5, 7)}'),
                    ]),
                    selected: v == _date,
                    onSelected: (_) => _chooseDate(v),
                  );
                },
              ),
            ),
            const SizedBox(height: 12),
            if (_notice != null) _box(_notice!, const Key('dr-notice'), color: AppColors.warning),
            if (_loadingDay) const Center(child: CircularProgressIndicator()),
            if (_dayError != null) _box(_dayError!, const Key('dr-day-error')),
            if (day != null && !day.scheduled) const Text('Bác sĩ không có lịch khám ngày này. Vui lòng chọn ngày khác.', key: Key('dr-no-schedule')),
            if (day != null && day.scheduled && day.groups.isEmpty) const Text('Ngày này đã hết giờ trống. Vui lòng chọn ngày khác.', key: Key('dr-no-times')),
            if (day != null && day.price != null) Text('Phí khám: ${money(day.price)}', key: const Key('dr-fee')),
            if (day != null)
              for (final g in day.groups) ...[
                const SizedBox(height: 8),
                Text(g.label, style: const TextStyle(fontWeight: FontWeight.w600)),
                const SizedBox(height: 6),
                Wrap(spacing: 8, runSpacing: 8, children: [
                  for (final t in g.times)
                    ChoiceChip(
                      key: Key('dr-time-${hhmm(t)}'),
                      label: Text(doctorSlotLabel(t)),
                      selected: _time == t,
                      onSelected: (_) => setState(() => _time = t),
                    ),
                ]),
              ],
          ],
        ],
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
          child: SizedBox(
            height: 48,
            child: ElevatedButton(
              key: const Key('dr-next'),
              style: ElevatedButton.styleFrom(backgroundColor: AppColors.primary, foregroundColor: Colors.white),
              onPressed: _doctor != null && _time != null && !_loadingDay ? _next : null,
              child: const Text('Tiếp tục'),
            ),
          ),
        ),
      ),
    );
  }

  Widget _box(String text, Key key, {Color color = AppColors.error}) => Container(
        key: key,
        margin: const EdgeInsets.only(top: 8),
        padding: const EdgeInsets.all(12),
        decoration: BoxDecoration(color: color.withValues(alpha: 0.08), borderRadius: BorderRadius.circular(8)),
        child: Text(text, style: TextStyle(color: color)),
      );
}
