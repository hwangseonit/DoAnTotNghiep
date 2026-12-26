// MOBILE-IMAGES: chụp màn hình Pixel_9 để kiểm ảnh đúng nội dung, không trùng: trang chủ, Dịch vụ (Tất cả / Gói khám / Xét nghiệm,
// cuộn nhiều màn), danh sách Gói khám (luồng đặt gói), Chuyên khoa. Môi trường THỬ, CHỈ ĐỌC (không đặt lịch, không ghi DB).

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart';
import 'package:integration_test/integration_test.dart';
import 'package:tumed/screens/booking/booking_type_selection_screen.dart' show BookingType;
import 'package:tumed/screens/booking/department_selection_screen.dart';
import 'package:tumed/screens/booking/package_booking_screen.dart';
import 'package:tumed/screens/main/main_navigation_screen.dart';
import 'package:tumed/screens/main/services_screen.dart';
import 'package:tumed/services/auth_service.dart';
import 'package:tumed/utils/clinic_images.dart';


void mark(String s) => debugPrint('M5ACCEPT $s');

Future<void> pumpFor(WidgetTester t, int ms) async {
  final end = DateTime.now().add(Duration(milliseconds: ms));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 200));
  }
}

Future<void> pumpUntil(WidgetTester t, bool Function() ok, String what, {int seconds = 30}) async {
  final end = DateTime.now().add(Duration(seconds: seconds));
  while (DateTime.now().isBefore(end)) {
    await t.pump(const Duration(milliseconds: 250));
    if (ok()) return;
  }
  throw TestFailure('Hết thời gian chờ: $what');
}

Future<void> shot(WidgetTester t, String name) async {
  await pumpFor(t, 800);
  mark('SHOT $name');
  await pumpFor(t, 6000);
}

Future<void> showApp(WidgetTester t, Widget home) async {
  await t.pumpWidget(const SizedBox());
  await t.pump(const Duration(milliseconds: 100));
  await t.pumpWidget(GetMaterialApp(key: UniqueKey(), home: home));
  await t.pump(const Duration(milliseconds: 200));
}

Finder photos(String prefix) => find.byWidgetPredicate((w) => w.key is ValueKey && '${(w.key as ValueKey).value}'.startsWith(prefix));

/// Cuộn danh sách dọc chính xuống [steps] lần, mỗi lần chụp một màn.
Future<void> scrollShots(WidgetTester t, String base, {int steps = 4, double dy = 520}) async {
  await shot(t, '$base-1');
  for (var i = 2; i <= steps + 1; i++) {
    final scroll = find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down).last;
    await t.drag(scroll, Offset(0, -dy));
    await pumpFor(t, 600);
    await shot(t, '$base-$i');
  }
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('M5: ảnh trang chủ, Dịch vụ, Gói khám, Chuyên khoa trên Pixel_9', timeout: const Timeout(Duration(minutes: 15)), (t) async {
    final login = await AuthService.login('0900000001', 'mat-khau-gia-khong-co-that');
    expect(login['success'], isTrue);
    mark('START login ok');

    // trang chủ: banner, khối hero, tin
    await showApp(t, const MainNavigationScreen());
    await pumpFor(t, 4000);
    await scrollShots(t, 'home', steps: 2, dy: 650);

    // Danh mục lấy từ máy chủ giả 10.0.2.2:18080 (bản sao danh mục công khai của hệ thống chính).
    {
      // Dịch vụ: Tất cả (cuộn hết, gom mã đã dựng)
      await showApp(t, const ServicesScreen());
      await pumpUntil(t, () => photos('svc-photo-').evaluate().isNotEmpty, 'thẻ dịch vụ có khung ảnh', seconds: 40);
      final seen = <String>{};
      void collect() => seen.addAll(photos('svc-photo-').evaluate().map((e) => '${(e.widget.key as ValueKey).value}'.substring('svc-photo-'.length)));
      await shot(t, 'services-all-1');
      for (var i = 2; i <= 9; i++) {
        collect();
        await t.drag(find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down).last, const Offset(0, -520));
        await pumpFor(t, 600);
        await shot(t, 'services-all-$i');
      }
      collect();
      mark('SERVICES codes=${seen.length}');
      expect(seen.length, 12, reason: 'đủ 12 mục: $seen');
      expect(seen.where((k) => servicePhotoOf(k) == null), isEmpty, reason: 'mục thiếu ảnh');
      // tab Gói khám, Xét nghiệm
      await t.tap(find.text('Gói khám').first);
      await pumpFor(t, 1500);
      await scrollShots(t, 'services-goi-kham', steps: 3);
      await t.tap(find.text('Xét nghiệm').first);
      await pumpFor(t, 1500);
      await scrollShots(t, 'services-xet-nghiem', steps: 1);
      mark('STEP services PASS');

      // trang chi tiết (cùng ảnh với thẻ)
      await t.drag(find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down).last, const Offset(0, 4000));
      await pumpFor(t, 600);
      final card = photos('svc-photo-').first;
      await t.ensureVisible(card);
      await pumpFor(t, 400);
      await t.tap(card);
      await pumpUntil(t, () => photos('svc-detail-photo-').evaluate().isNotEmpty, 'chi tiết có ảnh');
      await shot(t, 'service-detail');
      mark('STEP detail PASS');

      // Gói khám (luồng đặt gói M1)
      await showApp(t, const PackageBookingScreen(patientId: 1, patientName: 'Bệnh nhân thử'));
      await pumpUntil(t, () => photos('pk-photo-').evaluate().isNotEmpty, 'danh sách gói có ảnh', seconds: 40);
      await scrollShots(t, 'goi-kham', steps: 5, dy: 560);
      mark('STEP packages PASS');

      // Chuyên khoa
      await showApp(t, const DepartmentSelectionScreen(bookingType: BookingType.specialist));
      await pumpUntil(t, () => photos('dept-photo-').evaluate().isNotEmpty, 'danh sách khoa có ảnh', seconds: 40);
      await shot(t, 'chuyen-khoa');
      mark('STEP departments PASS');
    }
    await AuthService.logout();
    mark('DONE');
  });
}
