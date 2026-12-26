import 'package:flutter/material.dart';

import '../../services/clinic_booking_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/clinic_booking_rules.dart';
import '../../utils/package_booking_rules.dart' show bookableDates, ymd, weekdayText, money;
import 'clinic_booking_confirm_screen.dart';
import '../../utils/clinic_images.dart';

/// MOBILE-SYNC-2: khám THEO DỊCH VỤ (không chọn bác sĩ) và XÉT NGHIỆM LẺ (web AppointmentForm nhánh DICH_VU_KHAM / XET_NGHIEM).
/// Danh mục + trạng thái mở bán: GET /specialty-services (lọc đúng loại, salesOpen != false). Giá dự kiến và giờ đến tiếp nhận:
/// GET /appointments/service-availability của đúng (dịch vụ, ngày); đổi dịch vụ/ngày → phản hồi muộn của lựa chọn cũ bị bỏ.
class ServiceBookingScreen extends StatefulWidget {
  final ServiceKind kind;
  final int patientId;
  final String patientName;
  final int? preselectServiceId;

  const ServiceBookingScreen({
    super.key,
    required this.kind,
    required this.patientId,
    required this.patientName,
    this.preselectServiceId,
  });

  @override
  State<ServiceBookingScreen> createState() => _ServiceBookingScreenState();
}

class _ServiceBookingScreenState extends State<ServiceBookingScreen> {
  List<Map<String, dynamic>>? _services;
  String? _catalogError;
  Map<String, dynamic>? _service;
  late final List<DateTime> _dates = bookableDates();
  late String _date = ymd(_dates.first);
  DayResult? _day;
  String? _dayError;
  bool _loadingDay = false;
  int _daySeq = 0;
  String? _time;
  String? _notice;

  bool get _lab => widget.kind == ServiceKind.lab;
  int? get _serviceId => _service?['id'] as int?;

  @override
  void initState() {
    super.initState();
    _loadCatalog(preselect: widget.preselectServiceId);
  }

  Future<void> _loadCatalog({int? preselect}) async {
    final r = await ClinicBookingService.getSpecialtyServices();
    if (!mounted) return;
    final list = r.ok ? bookableCatalog(r.data!, widget.kind) : <Map<String, dynamic>>[];
    setState(() {
      _services = list;
      _catalogError = r.error;
      // dịch vụ đang chọn không còn mở bán → bỏ chọn
      if (_serviceId != null && !list.any((s) => s['id'] == _serviceId)) {
        _service = null;
        _day = null;
        _time = null;
      }
    });
    if (preselect != null) {
      final found = list.where((s) => s['id'] == preselect);
      if (found.isNotEmpty) {
        _choose(found.first);
      } else if (r.ok) {
        setState(() => _notice = 'Dịch vụ đã chọn hiện không nhận đặt lịch trực tuyến. Vui lòng chọn dịch vụ khác.');
      }
    }
  }

  void _choose(Map<String, dynamic> s) {
    if (_serviceId == s['id']) return;
    setState(() {
      _service = s;
      _notice = null;
    });
    _loadDay();
  }

  void _chooseDate(String v) {
    if (v == _date) return;
    setState(() {
      _date = v;
      _notice = null;
    });
    _loadDay();
  }

  Future<void> _loadDay() async {
    final id = _serviceId;
    if (id == null) return;
    final date = _date;
    final seq = ++_daySeq;
    setState(() {
      _loadingDay = true;
      _day = null;
      _dayError = null;
      _time = null;
    });
    final r = await ClinicBookingService.getServiceDay(id, date);
    // Chỉ áp dụng phản hồi của yêu cầu mới nhất VÀ đúng (dịch vụ, ngày) đang chọn.
    if (!mounted || seq != _daySeq || _serviceId != id || _date != date) {
      return;
    }
    setState(() {
      _loadingDay = false;
      _day = r.data;
      _dayError = r.error;
    });
  }

  Future<void> _next() async {
    final s = _service, t = _time;
    if (s == null || t == null || _loadingDay) return;
    final action = await Navigator.of(context).push<BookingAction>(MaterialPageRoute(
      builder: (_) => ClinicBookingConfirmScreen(
        draft: BookingDraft.service(
          kind: widget.kind,
          patientId: widget.patientId,
          patientName: widget.patientName,
          serviceId: s['id'] as int,
          serviceName: '${s['name'] ?? 'Dịch vụ'}',
          departmentName: s['departmentName'] is String ? s['departmentName'] as String : null,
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
      case BookingAction.reloadServices:
        setState(() => _notice = 'Danh sách dịch vụ đã được tải lại; vui lòng chọn dịch vụ khác.');
        _loadCatalog();
      case BookingAction.reloadPatients:
        Navigator.of(context).pop();
      case BookingAction.none:
        break;
    }
  }

  @override
  Widget build(BuildContext context) {
    final day = _day;
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        title: Text(_lab ? 'Xét nghiệm' : 'Khám theo dịch vụ'),
        backgroundColor: Colors.white,
        foregroundColor: AppColors.primary,
      ),
      body: ListView(
        key: const Key('sv-list'),
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
        children: [
          Text('Người khám: ${widget.patientName}', key: const Key('sv-patient')),
          const SizedBox(height: 12),
          Text(_lab ? '1. Chọn xét nghiệm' : '1. Chọn dịch vụ khám', style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
          const SizedBox(height: 8),
          if (_notice != null) _box(_notice!, const Key('sv-notice'), color: AppColors.warning),
          if (_services == null) const Center(child: Padding(padding: EdgeInsets.all(12), child: CircularProgressIndicator())),
          if (_catalogError != null) _box(_catalogError!, const Key('sv-catalog-error')),
          if (_services != null && _services!.isEmpty && _catalogError == null)
            Text(_lab ? 'Hiện chưa có xét nghiệm nào nhận đặt lịch trực tuyến.' : 'Hiện chưa có dịch vụ khám nào nhận đặt lịch trực tuyến.',
                key: const Key('sv-empty')),
          ...?_services?.map((s) => Card(
                key: Key('sv-service-${s['id']}'),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                  side: BorderSide(color: _serviceId == s['id'] ? AppColors.primary : Colors.transparent, width: 2),
                ),
                child: ListTile(
                  leading: ClinicPhoto(
                    key: Key('sv-photo-${s['code']}'),
                    path: servicePhotoOf(s['code']?.toString()),
                    width: 64,
                    height: 48,
                    radius: 8,
                    fallbackIcon: _lab ? Icons.science : Icons.medical_services,
                  ),
                  title: Text('${s['name'] ?? ''}'),
                  subtitle: s['departmentName'] is String ? Text('${s['departmentName']}') : null,
                  onTap: () => _choose(s),
                ),
              )),
          if (_service != null) ...[
            const SizedBox(height: 12),
            const Text('2. Chọn ngày và giờ đến tiếp nhận', style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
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
                    key: Key('sv-date-$v'),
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
            if (_loadingDay) const Center(child: CircularProgressIndicator()),
            if (_dayError != null) _box(_dayError!, const Key('sv-day-error')),
            if (day != null) Text('Giá dự kiến: ${money(day.price)} (thanh toán tại quầy)', key: const Key('sv-price')),
            if (day != null && day.groups.isEmpty) const Text('Ngày này đã hết chỗ. Vui lòng chọn ngày khác.', key: Key('sv-no-times')),
            if (day != null)
              for (final g in day.groups) ...[
                const SizedBox(height: 8),
                Text(g.label, style: const TextStyle(fontWeight: FontWeight.w600)),
                const SizedBox(height: 6),
                Wrap(spacing: 8, runSpacing: 8, children: [
                  for (final t in g.times)
                    ChoiceChip(
                      key: Key('sv-time-${hhmm(t)}'),
                      label: Text(hhmm(t)),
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
              key: const Key('sv-next'),
              style: ElevatedButton.styleFrom(backgroundColor: AppColors.primary, foregroundColor: Colors.white),
              onPressed: _service != null && _time != null && !_loadingDay ? _next : null,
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
