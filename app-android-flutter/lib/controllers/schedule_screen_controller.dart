import 'package:get/get.dart';

class ScheduleScreenController extends GetxController {
  static ScheduleScreenController get to => Get.find<ScheduleScreenController>();
  
  // Tab controller index
  final RxInt currentTabIndex = 0.obs;
  
  // Auto refresh flag
  final RxBool shouldAutoRefresh = false.obs;
  
  /// Switch to "Đã xác nhận" tab (index 0)
  void switchToConfirmedTab() {
    currentTabIndex.value = 0;
    shouldAutoRefresh.value = true;
  }
  
  /// Switch to specific tab
  void switchToTab(int index) {
    currentTabIndex.value = index;
  }
  
  /// Trigger auto refresh
  void triggerRefresh() {
    shouldAutoRefresh.value = true;
  }
  
  /// Reset auto refresh flag
  void resetAutoRefresh() {
    shouldAutoRefresh.value = false;
  }
}
