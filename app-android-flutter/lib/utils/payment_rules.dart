// MOBILE-SYNC-4: quy tắc hiển thị thanh toán, đối chiếu web bệnh nhân:
// - hóa đơn: components/MedicalRecord/InvoiceModal.jsx (GET /medical-record/{id}/invoice);
// - lịch hẹn: components/Appointment/PaymentPage.jsx (GET /appointments/{id}; QR chỉ khi CHO_THANH_TOAN;
//   nghe /topic/appointments.{id}, thành công khi event SUCCESS/PAYMENT_SUCCESS hoặc eventType PAYMENT_SUCCESS → tải lại).
// Bệnh nhân KHÔNG tạo link PayOS (Java đã bỏ POST /payments/appointment/{id}); lịch đặt mới thanh toán tại quầy.

const Map<String, String> invoiceStatusLabel = {
  'DA_THANH_TOAN': 'Đã thanh toán',
  'THANH_TOAN_MOT_PHAN': 'Thanh toán một phần',
  'CHUA_THANH_TOAN': 'Chưa thanh toán',
};

String invoiceStatusText(String? s) => invoiceStatusLabel[s] ?? (s == null || s.isEmpty ? '--' : s);

const Map<String, String> paymentMethodLabel = {
  'TIEN_MAT': 'Tiền mặt',
  'CHUYEN_KHOAN': 'Chuyển khoản',
  'THE': 'Thẻ',
};

String paymentMethodText(String? m) => paymentMethodLabel[m] ?? (m == null || m.isEmpty ? '--' : m);

/// Số tiền NULL là "Chưa xác định" (không ép 0) — như web MEDICAL-WORKFLOW-1-fix1.
String moneyOrUnknown(dynamic amount) {
  if (amount is! num) return 'Chưa xác định';
  final s = amount.round().toString();
  final b = StringBuffer();
  for (var i = 0; i < s.length; i++) {
    if (i > 0 && (s.length - i) % 3 == 0) b.write('.');
    b.write(s[i]);
  }
  return '${b.toString()} đ';
}

/// Còn phải trả: chỉ tính khi biết cả tổng và đã trả, và hai số khác nhau.
num? remainingAmount(dynamic total, dynamic paid) {
  if (total is! num || paid is! num || total == paid) return null;
  return total - paid;
}

/// QR thanh toán chỉ hiện khi lịch hẹn đang chờ thanh toán.
bool shouldShowPaymentQr(String? appointmentStatus) => appointmentStatus == 'CHO_THANH_TOAN';

/// Sự kiện thanh toán thành công (đúng điều kiện của web).
bool isPaymentSuccessEvent(Map<String, dynamic> event) =>
    event['event'] == 'SUCCESS' || event['event'] == 'PAYMENT_SUCCESS' || event['eventType'] == 'PAYMENT_SUCCESS';
