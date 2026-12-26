import 'package:flutter/material.dart';

import '../../services/package_booking_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/package_booking_rules.dart';

/// MOBILE-SYNC-1: "Lịch gói của tôi" — GET /api/appointments/packages; hủy POST /api/appointments/{id}/cancel
/// (chỉ lịch DA_XAC_NHAN; hạn hủy và quyền do backend quyết định). Lịch đã hủy vẫn hiển thị với trạng thái "Đã hủy".
class MyPackageAppointmentsScreen extends StatefulWidget {
  const MyPackageAppointmentsScreen({super.key});

  @override
  State<MyPackageAppointmentsScreen> createState() => _MyPackageAppointmentsScreenState();
}

class _MyPackageAppointmentsScreenState extends State<MyPackageAppointmentsScreen> {
  List<Map<String, dynamic>>? _list;
  String? _error;
  int? _busyId;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final r = await PackageBookingService.getMyPackageAppointments();
    if (!mounted) return;
    setState(() {
      _list = r.data ?? [];
      _error = r.error;
    });
  }

  Future<void> _cancel(Map<String, dynamic> a) async {
    // Hộp thoại tự giữ TextEditingController (dispose theo vòng đời của nó) và trả về lý do; null = không hủy.
    final reason = await showDialog<String>(
      context: context,
      builder: (_) => CancelReasonDialog(
        summary: '${a['packageName'] ?? ''} · ${dayText('${a['date'] ?? ''}')} lúc ${_hhmm(a['time'])}',
      ),
    );
    if (reason == null || !mounted) return;
    setState(() => _busyId = a['id'] as int?);
    final r = await PackageBookingService.cancel(a['id'] as int, reason: reason);
    if (!mounted) return;
    setState(() => _busyId = null);
    if (r.ok) {
      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Đã hủy lịch.')));
      setState(() => _error = null);
      await _load();
    } else {
      setState(() => _error = r.error);
    }
  }

  static String _hhmm(dynamic t) => t == null ? '' : '$t'.length >= 5 ? '$t'.substring(0, 5) : '$t';

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(title: const Text('Lịch gói của tôi'), backgroundColor: Colors.white, foregroundColor: AppColors.primary),
      body: RefreshIndicator(
        onRefresh: _load,
        child: ListView(
          key: const Key('pk-my-list'),
          padding: const EdgeInsets.all(16),
          children: [
            if (_error != null)
              Container(
                key: const Key('pk-my-error'),
                margin: const EdgeInsets.only(bottom: 8),
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(color: AppColors.error.withValues(alpha: 0.08), borderRadius: BorderRadius.circular(8)),
                child: Text(_error!, style: const TextStyle(color: AppColors.error)),
              ),
            if (_list == null) const Center(child: Padding(padding: EdgeInsets.all(24), child: CircularProgressIndicator())),
            if (_list != null && _list!.isEmpty && _error == null) const Text('Chưa có lịch gói khám nào.'),
            ...?_list?.map(_item),
          ],
        ),
      ),
    );
  }

  Widget _item(Map<String, dynamic> a) {
    final status = a['status'] as String?;
    final cancelled = status == 'HUY';
    return Card(
      key: Key('pk-appt-${a['id']}'),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(child: Text('${a['packageName'] ?? ''}', style: const TextStyle(fontWeight: FontWeight.w700))),
                Container(
                  key: Key('pk-status-${a['id']}'),
                  padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                  decoration: BoxDecoration(
                    color: (cancelled ? AppColors.error : AppColors.success).withValues(alpha: 0.12),
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Text(statusLabel(status),
                      style: TextStyle(fontSize: 12, color: cancelled ? AppColors.error : AppColors.success)),
                ),
              ],
            ),
            const SizedBox(height: 6),
            Text('Người khám: ${a['patientName'] ?? ''}'),
            Text('${dayText('${a['date'] ?? ''}')} lúc ${_hhmm(a['time'])}'),
            if (a['lockedPrice'] != null) Text('Giá gói: ${money(a['lockedPrice'] as num?)}'),
            if (cancelled && a['cancelReason'] != null) Text('Lý do hủy: ${a['cancelReason']}'),
            if (canCancelPackageAppointment(status))
              Align(
                alignment: Alignment.centerRight,
                child: OutlinedButton(
                  key: Key('pk-cancel-${a['id']}'),
                  onPressed: _busyId == a['id'] ? null : () => _cancel(a),
                  child: Text(_busyId == a['id'] ? 'Đang hủy…' : 'Hủy lịch'),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class CancelReasonDialog extends StatefulWidget {
  final String summary;
  const CancelReasonDialog({super.key, required this.summary});

  @override
  State<CancelReasonDialog> createState() => CancelReasonDialogState();
}

class CancelReasonDialogState extends State<CancelReasonDialog> {
  final _reason = TextEditingController();

  @override
  void dispose() {
    _reason.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Hủy lịch gói khám?'),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(widget.summary),
          const SizedBox(height: 8),
          TextField(
            key: const Key('pk-cancel-reason'),
            controller: _reason,
            decoration: const InputDecoration(labelText: 'Lý do (không bắt buộc)'),
          ),
        ],
      ),
      actions: [
        TextButton(onPressed: () => Navigator.pop(context), child: const Text('Không')),
        ElevatedButton(
          key: const Key('pk-cancel-confirm'),
          onPressed: () => Navigator.pop(context, _reason.text),
          child: const Text('Hủy lịch'),
        ),
      ],
    );
  }
}
