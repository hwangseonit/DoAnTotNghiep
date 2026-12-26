import 'package:flutter/material.dart';

import '../../services/medical_result_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/medical_labels.dart';
import '../../utils/package_booking_rules.dart' show money;

/// MOBILE-SYNC-3: kết quả MỘT chỉ định xét nghiệm từ GET /api/lab-orders/{id} (thay dữ liệu giả cũ; web LabResultModal).
/// Trạng thái: đang tải / lỗi API (có "Thử lại") / chưa có kết quả / có kết quả (chỉ số, kết luận, ảnh).
class TestResultScreen extends StatefulWidget {
  final int labOrderId;
  final String? title;

  const TestResultScreen({super.key, required this.labOrderId, this.title});

  @override
  State<TestResultScreen> createState() => _TestResultScreenState();
}

class _TestResultScreenState extends State<TestResultScreen> {
  bool _loading = true;
  String? _error;
  Map<String, dynamic>? _lab;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    final r = await MedicalResultService.getLabOrder(widget.labOrderId);
    if (!mounted) return;
    setState(() {
      _loading = false;
      _lab = r.data;
      _error = r.error;
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        title: Text(widget.title ?? 'Kết quả xét nghiệm'),
        backgroundColor: Colors.white,
        foregroundColor: AppColors.primary,
      ),
      body: _body(),
    );
  }

  Widget _body() {
    if (_loading) return const Center(key: Key('lab-loading'), child: CircularProgressIndicator());
    if (_error != null) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(mainAxisSize: MainAxisSize.min, children: [
            const Icon(Icons.error_outline, color: AppColors.error, size: 48),
            const SizedBox(height: 8),
            Text(_error!, key: const Key('lab-error'), textAlign: TextAlign.center),
            const SizedBox(height: 12),
            OutlinedButton(key: const Key('lab-retry'), onPressed: _load, child: const Text('Thử lại')),
          ]),
        ),
      );
    }
    final lab = _lab!;
    final result = lab['labResultResponse'] is Map ? Map<String, dynamic>.from(lab['labResultResponse'] as Map) : null;
    final params = result != null && result['paramResults'] is List
        ? (result['paramResults'] as List).whereType<Map>().map((e) => Map<String, dynamic>.from(e)).toList()
        : <Map<String, dynamic>>[];
    final urls = result != null && result['urls'] is List ? (result['urls'] as List).whereType<String>().toList() : <String>[];
    return ListView(
      key: const Key('lab-result'),
      padding: const EdgeInsets.all(16),
      children: [
        _card('Thông tin xét nghiệm', [
          _row('Mã xét nghiệm', orDash(lab['code'])),
          _row('Tên xét nghiệm', orDash(lab['healthPlanName'])),
          _row('Phòng', orDash(lab['room'])),
          _row('Bác sĩ thực hiện', orDash(lab['doctorPerformed'])),
          _row('Ngày chỉ định', dateTimeText(lab['orderDate'])),
          _row('Ngày dự kiến có kết quả', dateTimeText(lab['expectedResultDate'])),
          _row('Trạng thái', labStatusText(lab['status'] as String?), key: const Key('lab-status')),
          if (lab['price'] is num) _row('Giá', money(lab['price'] as num)),
        ]),
        if (result == null)
          Container(
            key: const Key('lab-no-result'),
            margin: const EdgeInsets.only(top: 12),
            padding: const EdgeInsets.all(16),
            decoration: BoxDecoration(color: AppColors.warning.withValues(alpha: 0.1), borderRadius: BorderRadius.circular(8)),
            child: const Text('Chưa có kết quả xét nghiệm. Kết quả sẽ hiển thị khi phòng khám hoàn tất.'),
          ),
        if (result != null) ...[
          _card('Kết quả', [
            _row('Ngày có kết quả', dateTimeText(result['date'])),
            if (result['summary'] != null) _row('Tóm tắt', orDash(result['summary'])),
            if (result['resultDetails'] != null) _row('Chi tiết', orDash(result['resultDetails'])),
            if (result['explanation'] != null) _row('Giải thích', orDash(result['explanation'])),
            if (result['note'] != null) _row('Ghi chú', orDash(result['note'])),
          ]),
          if (params.isNotEmpty)
            _card('Chỉ số xét nghiệm', [
              for (final p in params)
                Container(
                  key: Key('lab-param-${p['id']}'),
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  decoration: const BoxDecoration(border: Border(bottom: BorderSide(color: AppColors.divider))),
                  child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
                    Expanded(flex: 3, child: Text(orDash(p['name']), style: const TextStyle(fontWeight: FontWeight.w600))),
                    Expanded(flex: 2, child: Text('${orDash(p['value'])} ${p['unit'] ?? ''}'.trim())),
                    Expanded(flex: 2, child: Text(orDash(p['range']), style: const TextStyle(color: AppColors.textSecondary))),
                    Expanded(flex: 2, child: Text(rangeStatusText(p['rangeStatus'] as String?), textAlign: TextAlign.end)),
                  ]),
                ),
            ]),
          if (params.isEmpty) const Padding(padding: EdgeInsets.only(top: 8), child: Text('Kết quả không có chỉ số chi tiết.')),
          if (urls.isNotEmpty)
            _card('Hình ảnh kết quả', [
              for (final u in urls)
                Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: Image.network(u,
                      errorBuilder: (_, __, ___) => const Text('Không tải được ảnh kết quả.', style: TextStyle(color: AppColors.error))),
                ),
            ]),
        ],
        if (lab['diagnosis'] != null) _card('Chẩn đoán', [Text(orDash(lab['diagnosis']))]),
      ],
    );
  }

  Widget _card(String title, List<Widget> children) => Card(
        margin: const EdgeInsets.only(top: 12),
        child: Padding(
          padding: const EdgeInsets.all(14),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(title, style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
            const SizedBox(height: 8),
            ...children,
          ]),
        ),
      );

  Widget _row(String k, String v, {Key? key}) => Padding(
        key: key,
        padding: const EdgeInsets.symmetric(vertical: 3),
        child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
          SizedBox(width: 150, child: Text(k, style: const TextStyle(color: AppColors.textSecondary))),
          Expanded(child: Text(v, style: const TextStyle(fontWeight: FontWeight.w600))),
        ]),
      );
}
