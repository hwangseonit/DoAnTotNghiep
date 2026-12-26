import 'package:flutter/material.dart';

/// MOBILE-SYNC-3: thông báo ngắn (tiêu đề + nội dung) bằng SnackBar chuẩn của Flutter.
/// Thay Get.snackbar trong các màn đăng nhập/đăng ký: với GetX 4.7.2 + Flutter hiện tại, LẦN GỌI Get.snackbar ĐẦU TIÊN
/// sau khi mở app ném "No Overlay widget found" (đã tái hiện bằng test) nên lỗi đăng nhập/đăng ký đầu tiên có thể không hiện.
void showAppMessage(BuildContext context, String title, String message, {bool success = false}) {
  if (!context.mounted) return;
  final messenger = ScaffoldMessenger.maybeOf(context);
  if (messenger == null) return;
  messenger.hideCurrentSnackBar();
  messenger.showSnackBar(SnackBar(
    key: const Key('app-message'),
    behavior: SnackBarBehavior.floating,
    backgroundColor: success ? Colors.green.shade700 : null,
    duration: const Duration(seconds: 4),
    content: Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(title, style: const TextStyle(fontWeight: FontWeight.w700, color: Colors.white)),
        const SizedBox(height: 2),
        Text(message, style: const TextStyle(color: Colors.white)),
      ],
    ),
  ));
}
