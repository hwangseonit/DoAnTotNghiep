import 'package:flutter/material.dart';
import '../../utils/app_colors.dart';
import 'home_screen.dart';
import 'services_screen.dart';
import 'schedule_screen.dart';
import 'profile_screen.dart';
import '../patient/patient_selection_screen.dart';
import '../../services/chat_background.dart';

class MainNavigationScreen extends StatefulWidget {
  final int initialIndex;
  
  const MainNavigationScreen({super.key, this.initialIndex = 0});

  @override
  State<MainNavigationScreen> createState() => _MainNavigationScreenState();
}

class _MainNavigationScreenState extends State<MainNavigationScreen> {
  late int _currentIndex;

  final List<Widget> _screens = [
    const HomeScreen(),
    const ServicesScreen(),
    const ScheduleScreen(),
    const ProfileScreen(),
  ];

  @override
  void initState() {
    super.initState();
    _currentIndex = widget.initialIndex;
    // MOBILE-SYNC-4: nghe tin lễ tân ở nền cho phiên đăng nhập hiện tại (mỗi phiên một lần; đổi tài khoản thì nạp lại)
    ChatBackground.start();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: _screens[_currentIndex],
      floatingActionButton: Container(
        width: 56,
        height: 56,
        decoration: BoxDecoration(
          gradient: LinearGradient(
            colors: AppColors.blueGradient,
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
          ),
          shape: BoxShape.circle,
          boxShadow: [
            BoxShadow(
              color: AppColors.primary.withOpacity(0.3),
              blurRadius: 20,
              offset: const Offset(0, 10),
            ),
          ],
        ),
        child: FloatingActionButton(
          onPressed: () {
            // Navigate to patient selection screen
            Navigator.push(
              context,
              MaterialPageRoute(
                builder: (context) => const PatientSelectionScreen(),
              ),
            );
          },
          backgroundColor: Colors.transparent,
          elevation: 0,
          child: const Icon(
            Icons.add,
            color: Colors.white,
            size: 28,
          ),
        ),
      ),
      floatingActionButtonLocation: FloatingActionButtonLocation.centerDocked,
      bottomNavigationBar: Container(
        decoration: BoxDecoration(
          color: Colors.white,
          boxShadow: [
            BoxShadow(
              color: Colors.black.withOpacity(0.05),
              blurRadius: 20,
              offset: const Offset(0, -5),
            ),
          ],
        ),
        child: BottomAppBar(
          shape: const CircularNotchedRectangle(),
          notchMargin: 8,
          color: Colors.white,
          elevation: 0,
          child: Container(
            height: 70,
            padding: const EdgeInsets.symmetric(horizontal: 5), // Giảm padding
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceEvenly, // Thay đổi layout
              children: [
                Expanded(child: _buildNavItem(0, Icons.home_outlined, Icons.home, 'Trang chủ')),
                Expanded(child: _buildNavItem(1, Icons.medical_services_outlined, Icons.medical_services, 'Dịch vụ')), // Rút ngắn text
                const SizedBox(width: 40), // Space for FAB
                Expanded(child: _buildNavItem(2, Icons.calendar_today_outlined, Icons.calendar_today, 'Lịch hẹn')),
                Expanded(child: _buildNavItem(3, Icons.person_outline, Icons.person, 'Cá nhân')),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildNavItem(int index, IconData outlineIcon, IconData filledIcon, String label) {
    final isSelected = _currentIndex == index;
    
    return GestureDetector(
      onTap: () {
        setState(() {
          _currentIndex = index;
        });
      },
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              isSelected ? filledIcon : outlineIcon,
              color: isSelected ? AppColors.primary : AppColors.grey,
              size: 22,
            ),
            const SizedBox(height: 2),
            Flexible( // Thêm Flexible
              child: Text(
                label,
                style: TextStyle(
                  fontSize: 8, // Giảm font size
                  fontWeight: isSelected ? FontWeight.w600 : FontWeight.w400,
                  color: isSelected ? AppColors.primary : AppColors.grey,
                ),
                textAlign: TextAlign.center,
                overflow: TextOverflow.ellipsis, // Thêm overflow handling
                maxLines: 1,
              ),
            ),
            if (isSelected)
              Container(
                margin: const EdgeInsets.only(top: 2),
                width: 4,
                height: 4,
                decoration: BoxDecoration(
                  color: AppColors.primary,
                  shape: BoxShape.circle,
                ),
              ),
          ],
        ),
      ),
    );
  }
}