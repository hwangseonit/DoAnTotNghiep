import 'package:flutter/material.dart';

import '../../services/medical_result_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/medical_labels.dart';
import '../../utils/payment_rules.dart';
import 'testresult_screen.dart';

/// MOBILE-SYNC-3: chi tiết hồ sơ (phiếu khám) theo web MedicalRecordDetailPage: GET /api/medical-record/{id} và
/// GET /api/prescriptions/medical-record/{id}. Danh sách chỉ định lấy từ `labOrders` (bỏ dòng "Khám bệnh");
/// chỉ định HOAN_THANH có nút "Xem kết quả" → TestResultScreen (GET /lab-orders/{id}).
/// Mỗi phần có trạng thái riêng: đang tải / chưa có / lỗi API (có "Thử lại").
class MedicalRecordDetailScreen extends StatefulWidget {
  final int recordId;
  const MedicalRecordDetailScreen({super.key, required this.recordId});

  @override
  State<MedicalRecordDetailScreen> createState() => _MedicalRecordDetailScreenState();
}

class _MedicalRecordDetailScreenState extends State<MedicalRecordDetailScreen> {
  bool _loading = true;
  String? _error;
  Map<String, dynamic>? _record;

  bool _rxLoading = true;
  String? _rxError;
  Map<String, dynamic>? _rx;

  // MOBILE-SYNC-4: hóa đơn của phiếu (như web InvoiceModal)
  bool _invLoading = true;
  String? _invError;
  Map<String, dynamic>? _inv;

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
    final r = await MedicalResultService.getRecord(widget.recordId);
    if (!mounted) return;
    setState(() {
      _loading = false;
      _record = r.data;
      _error = r.error;
    });
    if (r.ok) {
      _loadRx();
      _loadInvoice();
    }
  }

  Future<void> _loadRx() async {
    setState(() {
      _rxLoading = true;
      _rxError = null;
    });
    final r = await MedicalResultService.getPrescription(widget.recordId);
    if (!mounted) return;
    setState(() {
      _rxLoading = false;
      _rx = r.data;
      _rxError = r.error;
    });
  }

  Future<void> _loadInvoice() async {
    setState(() {
      _invLoading = true;
      _invError = null;
    });
    final r = await MedicalResultService.getInvoice(widget.recordId);
    if (!mounted) return;
    setState(() {
      _invLoading = false;
      _inv = r.data;
      _invError = r.error;
    });
  }

  Widget _invoiceSection() {
    if (_invLoading) return const Padding(padding: EdgeInsets.all(8), child: Center(key: Key('inv-loading'), child: CircularProgressIndicator()));
    if (_invError != null) {
      return Row(children: [
        Expanded(child: Text(_invError!, key: const Key('inv-error'), style: const TextStyle(color: AppColors.error))),
        TextButton(key: const Key('inv-retry'), onPressed: _loadInvoice, child: const Text('Thử lại')),
      ]);
    }
    final inv = _inv;
    if (inv == null) return const Text('Không tìm thấy thông tin hóa đơn', key: Key('inv-empty'));
    final remaining = remainingAmount(inv['totalAmount'], inv['paidAmount']);
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      _row('Mã hóa đơn', orDash(inv['code']), key: const Key('inv-code')),
      _row('Ngày tạo', dateTimeText(inv['date'])),
      _row('Phương thức', paymentMethodText(inv['paymentMethod'] as String?)),
      _row('Trạng thái', invoiceStatusText(inv['status'] as String?), key: const Key('inv-status')),
      _row('Tổng tiền', moneyOrUnknown(inv['totalAmount']), key: const Key('inv-total')),
      _row('Đã thanh toán', moneyOrUnknown(inv['paidAmount']), key: const Key('inv-paid')),
      if (remaining != null) _row('Còn lại', moneyOrUnknown(remaining), key: const Key('inv-remaining')),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(title: const Text('Chi tiết hồ sơ'), backgroundColor: Colors.white, foregroundColor: AppColors.primary),
      body: _body(),
    );
  }

  Widget _body() {
    if (_loading) return const Center(key: Key('rec-loading'), child: CircularProgressIndicator());
    if (_error != null) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(mainAxisSize: MainAxisSize.min, children: [
            const Icon(Icons.error_outline, color: AppColors.error, size: 48),
            const SizedBox(height: 8),
            Text(_error!, key: const Key('rec-error'), textAlign: TextAlign.center),
            const SizedBox(height: 12),
            OutlinedButton(key: const Key('rec-retry'), onPressed: _load, child: const Text('Thử lại')),
          ]),
        ),
      );
    }
    final r = _record!;
    final labs = r['labOrders'] is List
        ? (r['labOrders'] as List).whereType<Map>().map((e) => Map<String, dynamic>.from(e)).where((l) => !isExamFeeName(l)).toList()
        : <Map<String, dynamic>>[];
    return ListView(
      key: const Key('rec-detail'),
      padding: const EdgeInsets.all(16),
      children: [
        _card('Thông tin phiếu khám', [
          _row('Mã phiếu', orDash(r['code']), key: const Key('rec-code')),
          _row('Ngày khám', dateTimeText(r['date'])),
          _row('Bác sĩ', orDash(r['doctorName'])),
          _row('Trạng thái', recordStatusText(r['status'] as String?), key: const Key('rec-status')),
          _row('Dịch vụ', orDash(r['healthPlanName'])),
        ]),
        _card('Thông tin bệnh nhân', [
          _row('Họ tên', orDash(r['patientName']), key: const Key('rec-patient')),
          _row('Giới tính', genderText(r['patientGender'] as String?)),
          _row('Số điện thoại', orDash(r['patientPhone'])),
          _row('Địa chỉ', orDash(r['patientAddress'])),
        ]),
        _card('Thông tin khám', [
          _row('Triệu chứng', orDash(r['symptoms'])),
          _row('Khám lâm sàng', orDash(r['clinicalExamination'])),
          _row('Chẩn đoán', orDash(r['diagnosis'])),
          _row('Hướng điều trị', orDash(r['treatmentPlan'])),
          _row('Ghi chú', orDash(r['note'])),
        ]),
        _card('Chỉ định xét nghiệm', [
          if (labs.isEmpty) const Text('Chưa có chỉ định xét nghiệm.', key: Key('rec-no-labs')),
          for (final l in labs)
            Container(
              key: Key('rec-lab-${l['id']}'),
              padding: const EdgeInsets.symmetric(vertical: 8),
              decoration: const BoxDecoration(border: Border(bottom: BorderSide(color: AppColors.divider))),
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Row(children: [
                  Expanded(child: Text(orDash(l['name']), style: const TextStyle(fontWeight: FontWeight.w600))),
                  Text(labStatusText(l['status'] as String?), style: const TextStyle(color: AppColors.primary)),
                ]),
                Text('Mã: ${orDash(l['code'])} · Phòng: ${orDash(l['room'])}', style: const TextStyle(color: AppColors.textSecondary)),
                Text('Bác sĩ: ${l['doctorPerforming'] ?? 'Chưa có'} · ${dateTimeText(l['createdAt'])}',
                    style: const TextStyle(color: AppColors.textSecondary)),
                if (labHasViewableResult(l['status'] as String?) && l['id'] is int)
                  Align(
                    alignment: Alignment.centerRight,
                    child: TextButton.icon(
                      key: Key('rec-lab-view-${l['id']}'),
                      icon: const Icon(Icons.description_outlined),
                      label: const Text('Xem kết quả'),
                      onPressed: () => Navigator.of(context).push(MaterialPageRoute(
                          builder: (_) => TestResultScreen(labOrderId: l['id'] as int, title: '${l['name'] ?? 'Kết quả xét nghiệm'}'))),
                    ),
                  ),
              ]),
            ),
        ]),
        _card('Đơn thuốc', [_rxSection()]),
        _card('Hóa đơn', [_invoiceSection()]),
      ],
    );
  }

  Widget _rxSection() {
    if (_rxLoading) return const Padding(padding: EdgeInsets.all(8), child: Center(key: Key('rx-loading'), child: CircularProgressIndicator()));
    if (_rxError != null) {
      return Row(children: [
        Expanded(child: Text(_rxError!, key: const Key('rx-error'), style: const TextStyle(color: AppColors.error))),
        TextButton(key: const Key('rx-retry'), onPressed: _loadRx, child: const Text('Thử lại')),
      ]);
    }
    final rx = _rx;
    final details = rx != null && rx['detailResponses'] is List
        ? (rx['detailResponses'] as List).whereType<Map>().map((e) => Map<String, dynamic>.from(e)).toList()
        : <Map<String, dynamic>>[];
    if (rx == null || details.isEmpty) {
      return Text(rx == null ? 'Chưa có đơn thuốc.' : 'Đơn thuốc ${orDash(rx['code'])} chưa có thuốc.', key: const Key('rx-empty'));
    }
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      _row('Mã đơn', orDash(rx['code'])),
      _row('Ngày kê', dateTimeText(rx['prescriptionDate'])),
      _row('Bác sĩ kê đơn', orDash(rx['doctorCreated'])),
      if (rx['generalInstructions'] != null) _row('Lời dặn', orDash(rx['generalInstructions'])),
      const SizedBox(height: 6),
      for (final d in details)
        Container(
          key: Key('rx-item-${d['id']}'),
          padding: const EdgeInsets.symmetric(vertical: 6),
          decoration: const BoxDecoration(border: Border(bottom: BorderSide(color: AppColors.divider))),
          child: Builder(builder: (_) {
            final m = d['medicineResponse'] is Map ? Map<String, dynamic>.from(d['medicineResponse'] as Map) : <String, dynamic>{};
            return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text('${orDash(m['name'])} ${m['concentration'] ?? ''}'.trim(), style: const TextStyle(fontWeight: FontWeight.w600)),
              Text('${orDash(m['dosageForm'])} · Số lượng: ${orDash(d['quantity'])} ${m['unit'] ?? ''}'.trim()),
              Text('Cách dùng: ${orDash(d['usageInstructions'])}', style: const TextStyle(color: AppColors.textSecondary)),
            ]);
          }),
        ),
    ]);
  }

  Widget _card(String title, List<Widget> children) => Card(
        margin: const EdgeInsets.only(bottom: 12),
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
          SizedBox(width: 130, child: Text(k, style: const TextStyle(color: AppColors.textSecondary))),
          Expanded(child: Text(v, style: const TextStyle(fontWeight: FontWeight.w600))),
        ]),
      );
}
