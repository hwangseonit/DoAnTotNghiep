import 'package:flutter/material.dart';

import '../../services/clinic_booking_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/clinic_booking_rules.dart';
import '../../utils/package_booking_rules.dart' show dayText, money;
import '../main/main_navigation_screen.dart';

enum BookingDraftKind { doctor, specialty, lab }

/// Lựa chọn đã chốt ở màn trước (bác sĩ hoặc dịch vụ/xét nghiệm). Giờ dạng 'HH:mm:00'.
class BookingDraft {
  final BookingDraftKind kind;
  final int patientId;
  final String patientName;
  final int? doctorId;
  final String? doctorName;
  final int? serviceId;
  final String? serviceName;
  final String? departmentName;
  final String date;
  final String time;
  final num? price;

  const BookingDraft.doctor({
    required this.patientId,
    required this.patientName,
    required int this.doctorId,
    required String this.doctorName,
    this.departmentName,
    required this.date,
    required this.time,
    this.price,
  })  : kind = BookingDraftKind.doctor,
        serviceId = null,
        serviceName = null;

  BookingDraft.service({
    required ServiceKind kind,
    required this.patientId,
    required this.patientName,
    required int this.serviceId,
    required String this.serviceName,
    this.departmentName,
    required this.date,
    required this.time,
    this.price,
  })  : kind = kind == ServiceKind.lab ? BookingDraftKind.lab : BookingDraftKind.specialty,
        doctorId = null,
        doctorName = null;

  bool get isDoctor => kind == BookingDraftKind.doctor;

  /// Body POST /appointments: nhánh bác sĩ gửi doctorId, nhánh dịch vụ/xét nghiệm gửi healthPlanId — không bao giờ cả hai.
  Map<String, dynamic> payload(String symptoms) => isDoctor
      ? doctorBookingPayload(patientId: patientId, doctorId: doctorId!, date: date, time: time, symptoms: symptoms)
      : serviceBookingPayload(patientId: patientId, healthPlanId: serviceId!, date: date, time: time, symptoms: symptoms);

  Map<String, (BookingAction, String)> get errorActions => isDoctor ? doctorErrorActions : serviceErrorActions;
}

/// MOBILE-SYNC-2: xác nhận đặt lịch bác sĩ / dịch vụ / xét nghiệm. Gửi đúng MỘT lần (khóa khi đang gửi), không tự gửi lại.
/// Kết quả "chưa rõ đã lưu" → khóa gửi, hướng tới "Lịch của tôi". Bị từ chối có hành động → quay lại màn chọn với hành động đó.
class ClinicBookingConfirmScreen extends StatefulWidget {
  final BookingDraft draft;
  const ClinicBookingConfirmScreen({super.key, required this.draft});

  @override
  State<ClinicBookingConfirmScreen> createState() => _ClinicBookingConfirmScreenState();
}

class _ClinicBookingConfirmScreenState extends State<ClinicBookingConfirmScreen> {
  final _symptoms = TextEditingController();
  bool _busy = false;
  BookingError? _error;
  Map<String, dynamic>? _created;

  @override
  void dispose() {
    _symptoms.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_busy || _created != null || (_error?.unknown ?? false)) return;
    final payload = widget.draft.payload(_symptoms.text); // chốt dữ liệu trước await
    _busy = true;
    setState(() => _error = null);
    final r = await ClinicBookingService.book(payload, widget.draft.errorActions);
    if (!mounted) return;
    setState(() {
      _busy = false;
      _created = r.created;
      _error = r.error;
    });
  }

  void _goMyAppointments() => Navigator.of(context)
      .pushAndRemoveUntil(MaterialPageRoute(builder: (_) => const MainNavigationScreen(initialIndex: 2)), (_) => false);

  @override
  Widget build(BuildContext context) {
    final d = widget.draft;
    if (_created != null) return _success(d, _created!);
    final err = _error;
    final locked = _busy || (err?.unknown ?? false);
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(title: const Text('Xác nhận đặt lịch'), backgroundColor: Colors.white, foregroundColor: AppColors.primary),
      body: ListView(
        key: const Key('cf-list'),
        padding: const EdgeInsets.all(16),
        children: [
          Card(
            child: Padding(
              padding: const EdgeInsets.all(14),
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                _row('Người khám', d.patientName),
                if (d.isDoctor) _row('Bác sĩ', d.doctorName ?? ''),
                if (!d.isDoctor) _row(d.kind == BookingDraftKind.lab ? 'Xét nghiệm' : 'Dịch vụ', d.serviceName ?? ''),
                if (d.departmentName != null) _row('Chuyên khoa', d.departmentName!),
                _row('Ngày khám', dayText(d.date)),
                _row(d.isDoctor ? 'Giờ khám' : 'Giờ đến', d.isDoctor ? doctorSlotLabel(d.time) : hhmm(d.time)),
                if (d.price != null) _row(d.isDoctor ? 'Phí khám' : 'Giá dự kiến', money(d.price)),
              ]),
            ),
          ),
          const SizedBox(height: 8),
          if (!d.isDoctor) const Text('Thanh toán tại quầy tiếp nhận khi đến khám.', key: Key('cf-counter-note')),
          const SizedBox(height: 12),
          TextField(
            key: const Key('cf-symptoms'),
            controller: _symptoms,
            enabled: !locked,
            maxLines: 2,
            decoration: const InputDecoration(border: OutlineInputBorder(), labelText: 'Triệu chứng hoặc ghi chú (không bắt buộc)'),
          ),
          if (err != null) ...[
            const SizedBox(height: 12),
            Container(
              key: Key(err.unknown ? 'cf-unknown' : 'cf-error'),
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(color: AppColors.error.withValues(alpha: 0.08), borderRadius: BorderRadius.circular(8)),
              child: Text(err.message, style: const TextStyle(color: AppColors.error)),
            ),
            const SizedBox(height: 8),
            if (err.unknown)
              OutlinedButton(key: const Key('cf-check-my'), onPressed: _goMyAppointments, child: const Text('Xem lịch của tôi'))
            else if (err.action != BookingAction.none)
              OutlinedButton(
                key: const Key('cf-back'),
                onPressed: () => Navigator.of(context).pop(err.action),
                child: Text(err.action == BookingAction.reloadServices
                    ? 'Chọn dịch vụ khác'
                    : err.action == BookingAction.reloadPatients
                        ? 'Chọn lại hồ sơ'
                        : 'Chọn lại giờ'),
              ),
          ],
        ],
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
          child: SizedBox(
            height: 48,
            child: ElevatedButton(
              key: const Key('cf-submit'),
              style: ElevatedButton.styleFrom(backgroundColor: AppColors.primary, foregroundColor: Colors.white),
              onPressed: locked ? null : _submit,
              child: Text(_busy ? 'Đang đặt lịch…' : 'Xác nhận đặt lịch'),
            ),
          ),
        ),
      ),
    );
  }

  /// Màn thành công theo web AppointmentSuccessPage: ưu tiên lịch backend vừa tạo, thiếu thì dùng lựa chọn đã chốt.
  Widget _success(BookingDraft d, Map<String, dynamic> c) {
    final doctor = c['doctorResponse'];
    final plan = c['healthPlanResponse'];
    final patient = c['patientResponse'];
    String? s(dynamic v) => v is String && v.trim().isNotEmpty ? v : null;
    final date = s(c['date']) ?? d.date;
    final time = normalizeTime(c['time']) ?? d.time;
    final fee = c['totalAmount'] is num ? c['totalAmount'] as num : d.price;
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
          title: const Text('Đặt lịch thành công'),
          automaticallyImplyLeading: false,
          backgroundColor: Colors.white,
          foregroundColor: AppColors.primary),
      body: ListView(
        key: const Key('cf-success'),
        padding: const EdgeInsets.all(20),
        children: [
          const Icon(Icons.check_circle, color: AppColors.success, size: 64),
          const SizedBox(height: 8),
          const Text('Đặt lịch thành công!', textAlign: TextAlign.center, style: TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
          const SizedBox(height: 12),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(14),
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                if (c['id'] is int) _row('Mã lịch hẹn', '#${c['id']}'),
                _row('Người khám', (patient is Map ? s(patient['fullName']) : null) ?? d.patientName),
                if (d.isDoctor) _row('Bác sĩ', (doctor is Map ? s(doctor['fullName']) : null) ?? d.doctorName ?? ''),
                if (!d.isDoctor) _row('Dịch vụ', (plan is Map ? s(plan['name']) : null) ?? d.serviceName ?? ''),
                _row('Ngày khám', dayText(date)),
                _row(d.isDoctor ? 'Giờ khám' : 'Giờ đến', d.isDoctor ? doctorSlotLabel(time) : hhmm(time)),
                if (fee != null) _row(d.isDoctor ? 'Phí khám' : 'Giá dịch vụ (thanh toán tại quầy)', money(fee)),
                _row('Trạng thái', appointmentStatusText(s(c['status']))),
              ]),
            ),
          ),
          const SizedBox(height: 16),
          ElevatedButton(key: const Key('cf-go-my'), onPressed: _goMyAppointments, child: const Text('Xem lịch của tôi')),
        ],
      ),
    );
  }

  Widget _row(String k, String v) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
          SizedBox(width: 130, child: Text(k, style: const TextStyle(color: AppColors.textSecondary))),
          Expanded(child: Text(v, style: const TextStyle(fontWeight: FontWeight.w600))),
        ]),
      );
}
