import 'dart:async';

import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';

import '../../services/medical_result_service.dart';
import '../../services/websocket_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/app_message.dart';
import '../../utils/clinic_booking_rules.dart' show appointmentStatusText;
import '../../utils/medical_labels.dart' show orDash;
import '../../utils/payment_rules.dart';

/// MOBILE-SYNC-4: chi tiết lịch hẹn + thanh toán, theo web `/dat-lich/thanh-toan/:id` (PaymentPage):
/// - GET /appointments/{id}; QR chỉ khi trạng thái CHO_THANH_TOAN và có `qr`;
/// - nghe `/topic/appointments.{id}` (mục đích 'thanh-toan'); sự kiện thành công → báo, tải lại, gỡ đăng ký;
/// - rời màn: chỉ gỡ đăng ký do màn này tạo (chat nền giữ nguyên).
/// Bệnh nhân không tạo link PayOS từ app (giống web).
class AppointmentPaymentScreen extends StatefulWidget {
  final int appointmentId;

  /// Thời gian chờ trước khi tải lại sau sự kiện thành công (web: 3 giây).
  final Duration reloadDelay;

  const AppointmentPaymentScreen({super.key, required this.appointmentId, this.reloadDelay = const Duration(seconds: 3)});

  @override
  State<AppointmentPaymentScreen> createState() => _AppointmentPaymentScreenState();
}

class _AppointmentPaymentScreenState extends State<AppointmentPaymentScreen> {
  bool _loading = true;
  String? _error;
  Map<String, dynamic>? _appt;
  VoidCallback? _cancelPayment;
  Timer? _reloadTimer;
  bool _paidNotice = false;

  @override
  void initState() {
    super.initState();
    _load();
    _cancelPayment = WebSocketService.listenAppointmentPayment(widget.appointmentId, _onPaymentEvent);
    WebSocketService.connect();
  }

  @override
  void dispose() {
    _reloadTimer?.cancel();
    _cancelPayment?.call();
    _cancelPayment = null;
    super.dispose();
  }

  void _onPaymentEvent(PaymentEvent e) {
    if (!mounted || !e.isSuccess) return;
    setState(() => _paidNotice = true);
    showAppMessage(context, 'Thanh toán', 'Thanh toán thành công!', success: true);
    _reloadTimer?.cancel();
    _reloadTimer = Timer(widget.reloadDelay, () {
      if (!mounted) return;
      _load();
      _cancelPayment?.call();
      _cancelPayment = null;
    });
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final r = await MedicalResultService.getAppointment(widget.appointmentId);
    if (!mounted) return;
    setState(() {
      _loading = false;
      _appt = r.data;
      _error = r.error;
    });
  }

  @override
  Widget build(BuildContext context) {
    final status = _appt?['status'] as String?;
    final showQr = shouldShowPaymentQr(status);
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        title: Text(showQr ? 'Thanh toán' : 'Thông tin lịch hẹn'),
        backgroundColor: Colors.white,
        foregroundColor: AppColors.primary,
      ),
      body: _body(status, showQr),
    );
  }

  Widget _body(String? status, bool showQr) {
    if (_loading && _appt == null) return const Center(key: Key('pay-loading'), child: CircularProgressIndicator());
    if (_error != null) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(mainAxisSize: MainAxisSize.min, children: [
            const Icon(Icons.error_outline, color: AppColors.error, size: 48),
            const SizedBox(height: 8),
            Text(_error!, key: const Key('pay-error'), textAlign: TextAlign.center),
            const SizedBox(height: 12),
            OutlinedButton(key: const Key('pay-retry'), onPressed: _load, child: const Text('Thử lại')),
          ]),
        ),
      );
    }
    final a = _appt!;
    final patient = a['patientResponse'] is Map ? a['patientResponse'] as Map : const {};
    final doctor = a['doctorResponse'] is Map ? a['doctorResponse'] as Map : const {};
    final plan = a['healthPlanResponse'] is Map ? a['healthPlanResponse'] as Map : const {};
    final qr = a['qr']?.toString();
    return ListView(
      key: const Key('pay-detail'),
      padding: const EdgeInsets.all(16),
      children: [
        if (_paidNotice)
          Container(
            key: const Key('pay-success'),
            margin: const EdgeInsets.only(bottom: 12),
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(color: AppColors.success.withOpacity(0.1), borderRadius: BorderRadius.circular(8)),
            child: const Text('Thanh toán thành công!', style: TextStyle(color: AppColors.success, fontWeight: FontWeight.w600)),
          ),
        if (showQr)
          Card(
            key: const Key('pay-qr-section'),
            margin: const EdgeInsets.only(bottom: 12),
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(children: [
                const Text('Quét mã QR để thanh toán', style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
                const SizedBox(height: 12),
                if (qr != null && qr.isNotEmpty)
                  QrImageView(key: const Key('pay-qr'), data: qr, size: 220)
                else
                  const Text('Đang tạo mã QR...', key: Key('pay-qr-pending')),
              ]),
            ),
          ),
        Card(
          child: Padding(
            padding: const EdgeInsets.all(14),
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              const Text('Thông tin lịch hẹn', style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
              const SizedBox(height: 8),
              _row('Trạng thái', appointmentStatusText(status), key: const Key('pay-status')),
              _row('Bệnh nhân', orDash(patient['fullName'])),
              if (doctor.isNotEmpty) _row('Bác sĩ', orDash(doctor['fullName'] ?? doctor['name'])),
              if (plan.isNotEmpty) _row('Dịch vụ', orDash(plan['name'])),
              _row('Ngày khám', orDash(a['date'])),
              _row('Giờ khám', orDash(a['time'])),
              _row('Tổng tiền', moneyOrUnknown(a['totalAmount']), key: const Key('pay-total')),
              _row('Mã hóa đơn', orDash(a['invoiceCode'])),
            ]),
          ),
        ),
      ],
    );
  }

  Widget _row(String k, String v, {Key? key}) => Padding(
        key: key,
        padding: const EdgeInsets.symmetric(vertical: 3),
        child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
          SizedBox(width: 110, child: Text(k, style: const TextStyle(color: AppColors.textSecondary))),
          Expanded(child: Text(v, style: const TextStyle(fontWeight: FontWeight.w600))),
        ]),
      );
}
