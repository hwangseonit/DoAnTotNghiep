import 'package:flutter/material.dart';

import '../../utils/app_colors.dart';
import '../../utils/package_booking_rules.dart';
import '../main/main_navigation_screen.dart';
import '../schedule/my_package_appointments_screen.dart';

/// MOBILE-SYNC-1: màn đặt gói thành công. Không gọi thanh toán trực tuyến; thanh toán tại quầy như web.
class PackageBookingSuccessScreen extends StatelessWidget {
  final int? appointmentId;
  final String packageName;
  final String patientName;
  final String date;
  final String time;
  final num? price;

  const PackageBookingSuccessScreen({
    super.key,
    required this.appointmentId,
    required this.packageName,
    required this.patientName,
    required this.date,
    required this.time,
    this.price,
  });

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        title: const Text('Đặt lịch thành công'),
        automaticallyImplyLeading: false,
        backgroundColor: Colors.white,
        foregroundColor: AppColors.primary,
      ),
      body: ListView(
        key: const Key('pk-success'),
        padding: const EdgeInsets.all(20),
        children: [
          const Icon(Icons.check_circle, color: AppColors.success, size: 64),
          const SizedBox(height: 12),
          const Text('Đặt lịch gói khám thành công',
              textAlign: TextAlign.center, style: TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
          const SizedBox(height: 16),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(14),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _row('Gói khám', packageName),
                  _row('Người khám', patientName),
                  _row('Ngày khám', dayText(date)),
                  _row('Giờ đến', time),
                  if (price != null) _row('Giá gói', money(price)),
                  if (appointmentId != null) _row('Mã lịch hẹn', '#$appointmentId'),
                ],
              ),
            ),
          ),
          const SizedBox(height: 12),
          const Text(cashPaymentNote, key: Key('pk-cash-note'), textAlign: TextAlign.center),
          const SizedBox(height: 6),
          const Text('Hãy đến quầy tiếp nhận đúng ngày hẹn.', textAlign: TextAlign.center),
          const SizedBox(height: 20),
          ElevatedButton(
            key: const Key('pk-go-my-packages'),
            style: ElevatedButton.styleFrom(backgroundColor: AppColors.primary, foregroundColor: Colors.white),
            onPressed: () => Navigator.of(context)
                .pushReplacement(MaterialPageRoute(builder: (_) => const MyPackageAppointmentsScreen())),
            child: const Text('Xem lịch gói của tôi'),
          ),
          TextButton(
            onPressed: () => Navigator.of(context).pushAndRemoveUntil(
                MaterialPageRoute(builder: (_) => const MainNavigationScreen()), (_) => false),
            child: const Text('Về trang chủ'),
          ),
        ],
      ),
    );
  }

  Widget _row(String k, String v) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            SizedBox(width: 110, child: Text(k, style: const TextStyle(color: AppColors.textSecondary))),
            Expanded(child: Text(v, style: const TextStyle(fontWeight: FontWeight.w600))),
          ],
        ),
      );
}
