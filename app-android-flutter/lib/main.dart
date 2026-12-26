import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'screens/auth/login_with_password_screen.dart';
import 'screens/auth/phone_auth_screen.dart';
import 'screens/main/main_navigation_screen.dart';
import 'utils/app_colors.dart';
import 'utils/notification_helper.dart';
import 'services/auth_service.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await NotificationHelper.initialize();
  runApp(const MyApp());
}

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    return GetMaterialApp(
      title: 'Phòng Khám Đa Khoa Thông Minh',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        primarySwatch: Colors.blue,
        primaryColor: AppColors.primary,
        fontFamily: 'SF Pro Display',
        scaffoldBackgroundColor: Colors.white,
        appBarTheme: const AppBarTheme(
          backgroundColor: Colors.transparent,
          elevation: 0,
          iconTheme: IconThemeData(color: Colors.black),
          titleTextStyle: TextStyle(
            color: Colors.black,
            fontSize: 18,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
      home: FutureBuilder<bool>(
        future: AuthService.isLoggedIn(),
        builder: (context, snapshot) {
          if (!snapshot.hasData) {
            return const Scaffold(
              body: Center(child: CircularProgressIndicator()),
            );
          }

          final isLoggedIn = snapshot.data ?? false;
          // MOBILE-SYNC-4: chat nền khởi động ở MainNavigationScreen (mỗi phiên đăng nhập), không ở đây
          return isLoggedIn ? const MainNavigationScreen() : const LoginWithPasswordScreen();
        },
      ),
      getPages: [
        GetPage(name: '/login', page: () => const LoginWithPasswordScreen()),
        GetPage(name: '/register', page: () => const PhoneAuthScreen()),
        GetPage(name: '/main', page: () => const MainNavigationScreen()),
      ],
    );
  }
}
