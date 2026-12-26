import 'package:flutter/foundation.dart';

import 'stomp_hub.dart';

/// MOBILE-SYNC-4: sự kiện thanh toán qua [StompHub] (cùng kết nối với chat). Java chỉ phát:
/// - `/topic/appointments.{id}` khi PayOS báo đã thanh toán lịch hẹn (PaymentEvent PAYMENT_SUCCESS);
/// - `/topic/invoice.{id}` khi PayOS báo đã thanh toán hóa đơn.
/// Không còn đăng ký `/topic/appointments` chung (Java không phát tới đích đó).
class WebSocketService {
  WebSocketService._();

  static String appointmentDestination(int appointmentId) => '/topic/appointments.$appointmentId';
  static String invoiceDestination(int invoiceId) => '/topic/invoice.$invoiceId';

  static Future<bool> connect() => StompHub.ensureConnected();

  /// Nghe sự kiện thanh toán của MỘT lịch hẹn ('thanh-toan'). Trả hàm hủy chỉ gỡ đăng ký do nơi gọi tạo.
  static VoidCallback listenAppointmentPayment(int appointmentId, void Function(PaymentEvent) onEvent) =>
      StompHub.listen(appointmentDestination(appointmentId), 'thanh-toan', (m) => onEvent(PaymentEvent.fromJson(m)));

  static Future<void> disconnect() async => StompHub.endSession();

  static bool get isConnected => StompHub.connected;
}

/// PaymentEvent của Java: {event, message, appointmentId} (với hóa đơn, appointmentId mang id hóa đơn).
/// Web coi là thành công khi event SUCCESS/PAYMENT_SUCCESS hoặc eventType PAYMENT_SUCCESS.
class PaymentEvent {
  final String event;
  final String message;
  final int? id;

  PaymentEvent({required this.event, required this.message, this.id});

  factory PaymentEvent.fromJson(Map<String, dynamic> json) {
    final raw = json['event'] ?? json['eventType'];
    final id = json['appointmentId'] ?? json['id'];
    return PaymentEvent(
      event: raw?.toString() ?? '',
      message: json['message']?.toString() ?? '',
      id: id is int ? id : int.tryParse(id?.toString() ?? ''),
    );
  }

  bool get isSuccess => event == 'SUCCESS' || event == 'PAYMENT_SUCCESS';
}
