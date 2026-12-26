import 'package:flutter/material.dart';

import '../../services/package_booking_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/package_booking_rules.dart';
import 'package_booking_success_screen.dart';
import '../../utils/clinic_images.dart';

/// MOBILE-SYNC-1: đặt GÓI KHÁM cho một hồ sơ đã xác thực.
/// Gói, trạng thái bán, giá: GET /api/packages. Giờ: CHỈ từ service-availability của đúng gói/ngày. Ngày: từ mai đến +8.
/// Tạo lịch: POST /api/appointments (5 trường). Không xác nhận thêm, không tự sinh giờ.
class PackageBookingScreen extends StatefulWidget {
  final int patientId;
  final String patientName;
  final int? preselectPackageId;

  const PackageBookingScreen({super.key, required this.patientId, required this.patientName, this.preselectPackageId});

  @override
  State<PackageBookingScreen> createState() => _PackageBookingScreenState();
}

class _PackageBookingScreenState extends State<PackageBookingScreen> {
  List<Map<String, dynamic>>? _packages;
  String? _loadError;
  Map<String, dynamic>? _selected;
  late final List<DateTime> _dates = bookableDates();
  late String _date = ymd(_dates.first);
  AvailabilityResult? _availability;
  bool _loadingTimes = false;
  // Mã yêu cầu tải giờ mới nhất: phản hồi cũ (về muộn, sai gói hoặc sai ngày) bị bỏ.
  int _timesSeq = 0;
  String? _timeError;
  String? _time;
  final _symptoms = TextEditingController();
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _loadPackages();
  }

  @override
  void dispose() {
    _symptoms.dispose();
    super.dispose();
  }

  Future<void> _loadPackages() async {
    final r = await PackageBookingService.getPackages();
    if (!mounted) return;
    setState(() {
      _packages = r.data ?? [];
      _loadError = r.error;
      if (_selected != null) {
        _selected = _packages!.firstWhere((p) => p['id'] == _selected!['id'], orElse: () => <String, dynamic>{});
        if (_selected!.isEmpty) _selected = null;
      }
    });
    final pre = widget.preselectPackageId;
    if (pre != null && _selected == null) {
      final found = _packages!.where((p) => p['id'] == pre);
      if (found.isNotEmpty) _choose(found.first);
    }
  }

  void _choose(Map<String, dynamic> pkg) {
    if (_busy) {
      return; // đang gửi đặt lịch: khóa chọn gói
    }
    if (pkg['salesOpen'] != true) {
      _snack('Gói này đang tạm ngừng nhận đặt lịch. Vui lòng chọn gói khác.');
      return;
    }
    setState(() {
      _selected = pkg;
      _error = null;
    });
    _loadTimes();
  }

  Future<void> _loadTimes() async {
    final pkg = _selected;
    if (pkg == null) return;
    final pkgId = pkg['id'] as int;
    final date = _date;
    final seq = ++_timesSeq;
    setState(() {
      _loadingTimes = true;
      _availability = null;
      _timeError = null;
      _time = null;
    });
    final r = await PackageBookingService.getAvailability(pkgId, date);
    // Chỉ áp dụng phản hồi của yêu cầu mới nhất VÀ đúng gói, đúng ngày đang chọn.
    if (!mounted || seq != _timesSeq || _selected?['id'] != pkgId || _date != date) {
      return;
    }
    setState(() {
      _loadingTimes = false;
      _availability = r.data;
      _timeError = r.error;
    });
  }

  Future<void> _submit() async {
    final pkg = _selected;
    if (pkg == null || _time == null || _busy || _loadingTimes) {
      return;
    }
    // Chốt dữ liệu NGAY khi bấm (đồng bộ, trước mọi await) và khóa giao diện để không gửi lặp.
    final snap = BookingSnapshot(
      patientId: widget.patientId,
      patientName: widget.patientName,
      packageId: pkg['id'] as int,
      packageName: '${pkg['name']}',
      date: _date,
      time: _time!,
      price: pkg['price'] as num?,
    );
    final symptoms = _symptoms.text;
    _busy = true;
    setState(() => _error = null);
    final r = await PackageBookingService.book(
        patientId: snap.patientId, packageId: snap.packageId, date: snap.date, time: snap.time, symptoms: symptoms);
    if (!mounted) return;
    setState(() => _busy = false);
    if (r.ok) {
      final sum = summarizeBooking(r.data, snap);
      Navigator.of(context).pushReplacement(MaterialPageRoute(
        builder: (_) => PackageBookingSuccessScreen(
          appointmentId: sum.appointmentId,
          packageName: sum.packageName,
          patientName: sum.patientName,
          date: sum.date,
          time: sum.time,
          price: sum.price,
        ),
      ));
      return;
    }
    setState(() => _error = r.error);
    if (reloadTimeCodes.contains(r.code)) _loadTimes();
    if (r.code == 'APPT_409_PACKAGE_NOT_ON_SALE' || r.code == 'APPT_400_SERVICE') _loadPackages();
  }

  void _snack(String m) => ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(m)));

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(title: const Text('Đặt gói khám'), backgroundColor: Colors.white, foregroundColor: AppColors.primary),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
        children: [
          _stepTitle('1', 'Người khám'),
          Card(
            child: ListTile(
              leading: const Icon(Icons.person, color: AppColors.primary),
              title: Text(widget.patientName, key: const Key('pk-patient-name')),
              subtitle: const Text('Hồ sơ đã xác thực'),
            ),
          ),
          const SizedBox(height: 12),
          _stepTitle('2', 'Chọn gói khám'),
          if (_packages == null) const Padding(padding: EdgeInsets.all(16), child: Center(child: CircularProgressIndicator())),
          if (_loadError != null) _errorBox(_loadError!, key: const Key('pk-load-error')),
          if (_packages != null && _packages!.isEmpty && _loadError == null)
            const Text('Hiện chưa có gói khám nào. Vui lòng quay lại sau hoặc liên hệ phòng khám.'),
          ...?_packages?.map(_packageCard),
          if (_selected != null) ...[
            const SizedBox(height: 12),
            _stepTitle('3', 'Chọn ngày và giờ đến'),
            SizedBox(
              height: 64,
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                itemCount: _dates.length,
                separatorBuilder: (_, __) => const SizedBox(width: 8),
                itemBuilder: (_, i) => _dateChip(_dates[i]),
              ),
            ),
            const SizedBox(height: 12),
            _timesSection(),
            const SizedBox(height: 12),
            _stepTitle('4', 'Triệu chứng hoặc ghi chú'),
            TextField(
              key: const Key('pk-symptoms'),
              controller: _symptoms,
              enabled: !_busy,
              maxLines: 2,
              decoration: const InputDecoration(border: OutlineInputBorder(), hintText: 'Không bắt buộc'),
            ),
          ],
          if (_selected != null && _time != null) ...[
            const SizedBox(height: 12),
            Container(
              key: const Key('pk-summary'),
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(color: AppColors.success.withValues(alpha: 0.1), borderRadius: BorderRadius.circular(8)),
              child: Text('${dayText(_date)} lúc $_time · ${money(_selected!['price'] as num?)}',
                  style: const TextStyle(fontWeight: FontWeight.w600)),
            ),
          ],
          if (_error != null) _errorBox(_error!, key: const Key('pk-error')),
        ],
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              SizedBox(
                width: double.infinity,
                height: 48,
                child: ElevatedButton(
                  key: const Key('pk-confirm'),
                  style: ElevatedButton.styleFrom(backgroundColor: AppColors.primary, foregroundColor: Colors.white),
                  onPressed: (_selected != null && _time != null && !_busy) ? _submit : null,
                  child: Text(_busy ? 'Đang đặt lịch…' : 'Xác nhận đặt lịch'),
                ),
              ),
              const SizedBox(height: 6),
              const Text(cashPaymentNote, style: TextStyle(fontSize: 12, color: AppColors.textSecondary)),
            ],
          ),
        ),
      ),
    );
  }

  Widget _stepTitle(String n, String text) => Padding(
        padding: const EdgeInsets.only(bottom: 8),
        child: Text('$n. $text', style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
      );

  Widget _errorBox(String text, {Key? key}) => Container(
        key: key,
        margin: const EdgeInsets.only(top: 8),
        padding: const EdgeInsets.all(12),
        decoration: BoxDecoration(color: AppColors.error.withValues(alpha: 0.08), borderRadius: BorderRadius.circular(8)),
        child: Text(text, style: const TextStyle(color: AppColors.error)),
      );

  Widget _packageCard(Map<String, dynamic> pkg) {
    final open = pkg['salesOpen'] == true;
    final selected = _selected?['id'] == pkg['id'];
    return Opacity(
      opacity: open ? 1 : 0.55,
      child: Card(
        key: Key('pk-package-${pkg['id']}'),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(12),
          side: BorderSide(color: selected ? AppColors.primary : Colors.transparent, width: 2),
        ),
        child: InkWell(
          borderRadius: BorderRadius.circular(12),
          onTap: _busy ? null : () => _choose(pkg),
          child: Padding(
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                AspectRatio(
                  aspectRatio: 4 / 3,
                  child: ClinicPhoto(key: Key('pk-photo-${pkg['code']}'), path: servicePhotoOf(pkg['code']?.toString()), fallbackIcon: Icons.medical_services),
                ),
                const SizedBox(height: 10),
                Text('${pkg['name']}', style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
                const SizedBox(height: 6),
                Row(
                  children: [
                    Text('Giá gói: ${money(pkg['price'] as num?)}', style: const TextStyle(color: AppColors.primary)),
                    const Spacer(),
                    Text(open ? 'Đang nhận đặt lịch' : 'Tạm ngừng nhận đặt lịch',
                        style: TextStyle(fontSize: 12, color: open ? AppColors.success : AppColors.error)),
                  ],
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _dateChip(DateTime d) {
    final value = ymd(d);
    final selected = value == _date;
    return ChoiceChip(
      key: Key('pk-date-$value'),
      label: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(weekdayText(d), style: const TextStyle(fontSize: 11)),
          Text('${d.day.toString().padLeft(2, '0')}/${d.month.toString().padLeft(2, '0')}'),
        ],
      ),
      selected: selected,
      onSelected: _busy
          ? null
          : (_) {
              if (selected) return;
              setState(() => _date = value);
              _loadTimes();
            },
    );
  }

  Widget _timesSection() {
    if (_loadingTimes) return const Center(child: CircularProgressIndicator());
    if (_timeError != null) return _errorBox(_timeError!, key: const Key('pk-time-error'));
    final a = _availability;
    if (a == null) return const SizedBox.shrink();
    if (a.allTimes.isEmpty) {
      return const Text('Ngày này đã hết chỗ. Vui lòng chọn ngày khác.', key: Key('pk-no-times'));
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (final g in a.groups) ...[
          Text(g.label, style: const TextStyle(fontWeight: FontWeight.w600)),
          const SizedBox(height: 6),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final t in g.times)
                ChoiceChip(
                  key: Key('pk-time-$t'),
                  label: Text(t),
                  selected: _time == t,
                  onSelected: _busy ? null : (_) => setState(() => _time = t),
                ),
            ],
          ),
          const SizedBox(height: 10),
        ],
      ],
    );
  }
}
