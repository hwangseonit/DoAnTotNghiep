import 'package:flutter/material.dart';
import 'package:get/get.dart';
import '../../utils/app_colors.dart';
import '../../services/user_service.dart'; // Import UserService
import '../../services/auth_service.dart'; // Import AuthService
import '../../services/patient_service.dart'; // Import PatientService
import 'history.dart'; 
import 'testresult_screen.dart';
import '../booking/booking_type_selection_screen.dart'; // Import BookingTypeSelectionScreen
import '../patient/patient_selection_screen.dart'; // Import PatientSelectionScreen
import '../tools/bmi_calculator_screen.dart'; // Import BMI Calculator Screen

// NEW - Import cho Home redesign
import '../../widgets/home/banner_slider.dart';
import '../../widgets/home/news_section.dart';
import '../../models/banner_model.dart';
import '../chat/ai_chat_screen.dart'; // Import AI Chat Screen
import '../chat/chat_screen.dart'; // Import Chat Screen
import '../notifications/notifications_screen.dart'; // Import Notifications Screen
import 'dart:async';
import '../../services/chat_service.dart';
import '../../services/stomp_chat_service.dart';
import '../../services/notification_service.dart';
import 'package:shared_preferences/shared_preferences.dart';

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  // User data
  Map<String, dynamic>? _userInfo;
  bool _isLoadingUser = false;
  bool _hasNewChat = false;
  bool _hasUnreadNotifications = false;
  // MOBILE-SYNC-4: hàm hủy đăng ký 'badge' do màn này tạo (chỉ gỡ đúng đăng ký của màn)
  final Map<int, VoidCallback> _chatBadgeSubs = {};
  int? _currentUserId;
  
  @override
  void initState() {
    super.initState();
    _loadUserInfo();
    _initChatBadge();
    _loadBadgePersisted();
    _checkUnreadNotifications();
  }

  @override
  void dispose() {
    for (final cancel in _chatBadgeSubs.values) {
      cancel();
    }
    _chatBadgeSubs.clear();
    super.dispose();
  }
  
  // Load user info from API
  Future<void> _loadUserInfo() async {
    setState(() => _isLoadingUser = true);
    
    try {
      // Ưu tiên lấy từ cached data (đã có name từ register/login)
      final cachedUserData = await AuthService.getUserData();
      
      // Try to get name from cached user data first
      String? userName;
      String? phone;
      String? avatar;
      
      if (cachedUserData != null) {
        // Check if user data has name directly
        if (cachedUserData['user'] != null) {
          userName = cachedUserData['user']['name'];
          phone = cachedUserData['user']['phone'];
        }
        
        // Also check userResponse (from login/register response)
        if (cachedUserData['userResponse'] != null) {
          userName ??= cachedUserData['userResponse']['name'];
          phone ??= cachedUserData['userResponse']['phone'];
        }
        
        // Check top level
        userName ??= cachedUserData['name'];
        phone ??= cachedUserData['phone'];
      }
      
      // If we have name from cache, use it
      if (userName != null && userName.isNotEmpty && userName != 'BENH_NHAN') {
        setState(() {
          _userInfo = {
            'name': userName,
            'phone': phone ?? '',
            'avatar': avatar,
          };
        });
        setState(() => _isLoadingUser = false);
        return;
      }
      
      // Otherwise, fetch from API
      final userResult = await UserService.getCurrentUser();
      
      if (userResult['success'] == true) {
        phone = userResult['data']?['phone'];
        userName = userResult['data']?['name'];
      }
      
      if (phone != null) {
        // Get patient info to get full name
        // MOBILE-SYNC-1: hồ sơ chính của tài khoản qua /patients/me (bỏ tra danh sách bệnh nhân theo SĐT).
        final patientResult = await PatientService.getMyPatient();

        if (patientResult['success'] == true) {
          final patientData = patientResult['data'];

          if (patientData is Map) {
            final patient = patientData;
            setState(() {
              _userInfo = {
                'name': patient['fullName'] ?? userName ?? 'Bệnh nhân',
                'phone': phone,
                'avatar': patient['profileImage'],
              };
            });
            return;
          }
        }
      }
      
      // Fallback if no patient info
      setState(() {
        _userInfo = {
          'name': userName ?? 'Bệnh nhân',
          'phone': phone ?? '',
        };
      });
      
    } catch (e) {
      setState(() {
        _userInfo = {
          'name': 'Bệnh nhân',
          'phone': '',
        };
      });
    } finally {
      setState(() => _isLoadingUser = false);
    }
  }

  Future<void> _initChatBadge() async {
    try {
      _currentUserId = await AuthService.getCurrentUserId();
      final result = await ChatService.getConversations();
      if (result['success'] != true || !mounted) return;
      for (final c in (result['data'] as List)) {
        final convId = int.tryParse(c.id.toString()) ?? 0;
        if (convId <= 0) continue;
        _chatBadgeSubs.remove(convId)?.call();
        _chatBadgeSubs[convId] = StompChatService.listenChat(convId, 'badge', (data) async {
          if (!mounted) return;
          try {
            final prefs = await SharedPreferences.getInstance();
            if (prefs.getBool('is_chat_open') ?? false) return;
          } catch (_) {}
          final dynamic sender = data['senderId'];
          final int? senderId = sender is int ? sender : int.tryParse(sender?.toString() ?? '');
          if (senderId != null && _currentUserId != null && senderId == _currentUserId) return;
          if (!mounted) return;
          setState(() => _hasNewChat = true);
          _persistBadge(true);
        });
      }
      await StompChatService.connect();
    } catch (_) {
      // lỗi mạng: không chặn trang chủ
    }
  }

  Future<void> _loadBadgePersisted() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final hasBadge = prefs.getBool('has_new_chat_badge') ?? false;
      if (!mounted) return;
      setState(() {
        _hasNewChat = hasBadge;
      });
    } catch (_) {}
  }

  Future<void> _checkUnreadNotifications() async {
    try {
      final result = await NotificationService.getUserNotifications();
      if (result['success'] == true && mounted) {
        final data = result['data'];
        final unreadCount = data['unreadCount'] ?? 0;
        setState(() {
          _hasUnreadNotifications = unreadCount > 0;
        });
      }
    } catch (e) {
      // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
    }
  }

  Future<void> _persistBadge(bool value) async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setBool('has_new_chat_badge', value);
    } catch (_) {}
  }
  
  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      body: SafeArea(
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Header with gradient background
              Container(
                decoration: BoxDecoration(
                  gradient: LinearGradient(
                    colors: AppColors.blueGradient,
                    begin: Alignment.topLeft,
                    end: Alignment.bottomRight,
                  ),
                ),
                child: Column(
                  children: [
                    // Top bar with greeting and icons
                    Padding(
                      padding: const EdgeInsets.all(20),
                      child: Row(
                        children: [
                          // Avatar
                          Container(
                            width: 40,
                            height: 40,
                            decoration: const BoxDecoration(
                              color: Colors.white24,
                              shape: BoxShape.circle,
                            ),
                            child: _userInfo?['avatar'] != null && _userInfo!['avatar'].toString().isNotEmpty
                              ? ClipOval(
                                  child: Image.network(
                                    _userInfo!['avatar'],
                                    width: 40,
                                    height: 40,
                                    fit: BoxFit.cover,
                                    errorBuilder: (context, error, stackTrace) {
                                      return const Icon(
                                        Icons.person,
                                        color: Colors.white,
                                        size: 24,
                                      );
                                    },
                                  ),
                                )
                              : const Icon(
                                  Icons.person,
                                  color: Colors.white,
                                  size: 24,
                                ),
                          ),
                          const SizedBox(width: 12),
                          
                          // Greeting
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  _isLoadingUser 
                                    ? 'Đang tải...' 
                                    : 'Chào ${_userInfo?['name'] ?? 'bạn'},',
                                  style: const TextStyle(
                                    fontSize: 18,
                                    fontWeight: FontWeight.w600,
                                    color: Colors.white,
                                  ),
                                ),
                                Text(
                                  'Chúc bạn một ngày tốt lành!',
                                  style: TextStyle(
                                    fontSize: 14,
                                    color: Colors.white.withOpacity(0.8),
                                  ),
                                ),
                              ],
                            ),
                          ),
                          
                          // Action buttons
                          Row(
                            children: [
                              Stack(
                                clipBehavior: Clip.none,
                                children: [
                                  IconButton(
                                    onPressed: () {
                                      setState(() => _hasNewChat = false);
                                      _persistBadge(false);
                                      Navigator.push(
                                        context,
                                        MaterialPageRoute(
                                          builder: (context) => const ChatScreen(),
                                        ),
                                      );
                                    },
                                    icon: const Icon(
                                      Icons.message,
                                      color: Colors.white,
                                      size: 24,
                                    ),
                                  ),
                                  if (_hasNewChat)
                                    Positioned(
                                      right: 10,
                                      top: 10,
                                      child: Container(
                                        width: 10,
                                        height: 10,
                                        decoration: const BoxDecoration(
                                          color: Colors.red,
                                          shape: BoxShape.circle,
                                        ),
                                      ),
                                    ),
                                ],
                              ),
                              Stack(
                                clipBehavior: Clip.none,
                                children: [
                              IconButton(
                                onPressed: () async {
                                  await Navigator.push(
                                    context,
                                    MaterialPageRoute(
                                      builder: (context) => const NotificationsScreen(),
                                    ),
                                  );
                                  // Refresh notification status khi quay lại
                                  _checkUnreadNotifications();
                                },
                                icon: const Icon(
                                  Icons.notifications_outlined,
                                  color: Colors.white,
                                  size: 24,
                                ),
                              ),
                                  // Notification badge - chỉ hiện dấu đỏ khi có thông báo chưa đọc
                                  if (_hasUnreadNotifications)
                                    Positioned(
                                      right: 10,
                                      top: 10,
                                      child: Container(
                                        width: 10,
                                        height: 10,
                                        decoration: const BoxDecoration(
                                          color: Colors.red,
                                          shape: BoxShape.circle,
                                        ),
                                      ),
                                    ),
                                ],
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                    
                    // Progress update banner
                    Container(
                      margin: const EdgeInsets.fromLTRB(20, 0, 20, 20),
                      padding: const EdgeInsets.all(20),
                      decoration: BoxDecoration(
                        color: Colors.white,
                        borderRadius: BorderRadius.circular(16),
                        boxShadow: [
                          BoxShadow(
                            color: Colors.black.withOpacity(0.05),
                            blurRadius: 20,
                            offset: const Offset(0, 5),
                          ),
                        ],
                      ),
                      child: Row(
                        children: [
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                const Text(
                                  'Cập nhật liên tục tiến trình dịch vụ của bạn',
                                  style: TextStyle(
                                    fontSize: 16,
                                    fontWeight: FontWeight.w600,
                                    color: AppColors.black,
                                  ),
                                ),
                                const SizedBox(height: 8),
                                Text(
                                  'Lịch hẹn của tôi đã được xác nhận chưa?\n\nAi là người đang đến lấy mẫu cho tôi? Dự kiến thời gian tới nội?\n\nXét nghiệm của tôi đã có kết quả chưa?',
                                  style: TextStyle(
                                    fontSize: 12,
                                    color: AppColors.grey,
                                    height: 1.4,
                                  ),
                                ),
                                const SizedBox(height: 16),
                                GestureDetector(
                                  onTap: () => _navigateToBookAppointment(),
                                  child: Container(
                                    padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
                                    decoration: BoxDecoration(
                                      gradient: LinearGradient(
                                        colors: AppColors.orangeGradient,
                                      ),
                                      borderRadius: BorderRadius.circular(20),
                                    ),
                                    child: const Text(
                                      'Đặt lịch ngay!',
                                      style: TextStyle(
                                        fontSize: 14,
                                        fontWeight: FontWeight.w600,
                                        color: Colors.white,
                                      ),
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                          const SizedBox(width: 16),
                          
                          // Illustration placeholder
                          Container(
                            width: 170, // chiều rộng ảnh
                            height: 160,
                            decoration: BoxDecoration(
                              color: AppColors.lightGrey,
                              borderRadius: BorderRadius.circular(12),
                            ),
                            child: ClipRRect(
                              borderRadius: BorderRadius.circular(12),
                              child: Image.asset(
                                'assets/images/home/app-hero.jpg',
                                width: 120,
                                height: 100,
                                fit: BoxFit.cover,
                                errorBuilder: (context, error, stackTrace) {
                                  // Fallback to icon if image fails to load
                                  return const Center(
                                    child: Icon(
                                      Icons.medical_services,
                                      size: 40,
                                      color: AppColors.grey,
                                    ),
                                  );
                                },
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              
              // Services grid
              Padding(
                padding: const EdgeInsets.all(20),
                child: Column(
                  children: [
                    // First row
                    Row(
                      children: [
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToLatestResults(),
                            child: _buildServiceCard(
                              icon: Icons.search,
                              title: 'Kết quả mới nhất',
                              color: AppColors.primary,
                            ),
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToMedicalHistory(),
                            child: _buildServiceCard(
                              icon: Icons.history,
                              title: 'Lịch sử khám',
                              color: AppColors.secondary,
                            ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 12),
                    
                    // Second row
                    Row(
                      children: [
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToBookAppointment(),
                            child: _buildServiceCard(
                              icon: Icons.local_hospital,
                              title: 'Đặt khám tại viện',
                              color: AppColors.success,
                            ),
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToHomeTest(),
                            child: _buildServiceCard(
                              icon: Icons.home,
                              title: 'Đặt XN tại nhà',
                              color: AppColors.warning,
                            ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 12),
                    
                    // Third row
                    Row(
                      children: [
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToCustomerService(),
                            child: _buildServiceCard(
                              icon: Icons.security,
                              title: 'CSKH',
                              color: AppColors.accent,
                              badge: null,
                            ),
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToPromotions(),
                            child: _buildServiceCard(
                              icon: Icons.card_giftcard,
                              title: 'Siêu ưu đãi',
                              color: AppColors.error,
                              badge: 'Mới',
                            ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 12),
                    
                    // Fourth row
                    Row(
                      children: [
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToBMICalculator(),
                            child: _buildServiceCard(
                              icon: Icons.calculate,
                              title: 'Chỉ số BMI',
                              color: AppColors.primary,
                              badge: 'Mới',
                            ),
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: GestureDetector(
                            onTap: () => _navigateToDirectConsult(),
                            child: _buildServiceCard(
                              icon: Icons.chat,
                              title: 'Chat tư vấn trực tiếp',
                              color: AppColors.secondary,
                              badge: 'Beta',
                            ),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              
              // Advertisement banner
              Container(
                margin: const EdgeInsets.fromLTRB(20, 0, 20, 20),
                height: 120,
                decoration: BoxDecoration(
                  gradient: const LinearGradient(
                    colors: [
                      Color(0xFFEAB308), // Muted Golden
                      Color(0xFFFEF3C7), // Very Light Cream
                      Color(0xFFFEF7E7), // Light Cream
                    ],
                    begin: Alignment.topLeft,
                    end: Alignment.bottomRight,
                    stops: [0.0, 0.5, 1.0],
                  ),
                  borderRadius: BorderRadius.circular(16),
                  boxShadow: [
                    BoxShadow(
                      color: const Color(0xFFEAB308).withOpacity(0.25),
                      blurRadius: 20,
                      offset: const Offset(0, 8),
                      spreadRadius: 0,
                    ),
                    BoxShadow(
                      color: const Color(0xFFFEF3C7).withOpacity(0.15),
                      blurRadius: 15,
                      offset: const Offset(0, 4),
                      spreadRadius: 2,
                    ),
                  ],
                ),
                child: Stack(
                  children: [
                    Positioned(
                      left: 20,
                      top: 20,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          const Text(
                            'Xét nghiệm',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w700,
                              color: Color(0xFF1F2937), // Dark Gray
                              letterSpacing: 0.8,
                              height: 1.3,
                            ),
                          ),
                          const SizedBox(height: 4),
                          const Text(
                            'SÀNG LỌC TRƯỚC SINH',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w800,
                              color: Color(0xFF7C2D12), // Rich Brown
                              letterSpacing: 1.2,
                              height: 1.2,
                            ),
                          ),
                          const SizedBox(height: 6),
                          const Text(
                            'NIPT', // MOBILE-SYNC-3: bỏ tên thương hiệu cũ
                            style: TextStyle(
                              fontSize: 20,
                              fontWeight: FontWeight.w900,
                              color: Color(0xFF92400E), // Deep Brown
                              letterSpacing: 1.2,
                              height: 1.1,
                            ),
                          ),
                        ],
                      ),
                    ),
                    
                    // Support icon
                    Positioned(
                      bottom: 16,
                      right: 16,
                      child: GestureDetector(
                        onTap: () => _navigateToCustomerService(),
                        child: Container(
                          width: 56,
                          height: 56,
                          decoration: BoxDecoration(
                            color: const Color(0xFF7C2D12).withOpacity(0.2),
                            shape: BoxShape.circle,
                            border: Border.all(
                              color: const Color(0xFF92400E).withOpacity(0.4),
                              width: 1.5,
                            ),
                            boxShadow: [
                              BoxShadow(
                                color: const Color(0xFF7C2D12).withOpacity(0.3),
                                blurRadius: 12,
                                offset: const Offset(0, 4),
                              ),
                              BoxShadow(
                                color: const Color(0xFFEAB308).withOpacity(0.2),
                                blurRadius: 8,
                                offset: const Offset(0, -2),
                              ),
                            ],
                          ),
                          child: const Icon(
                            Icons.headset_mic_rounded,
                            color: Color(0xFF92400E),
                            size: 28,
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              
              // Banner Slider - NEW
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20),
                child: BannerSlider(banners: BannerModel.getMockBanners()),
              ),
              
              const SizedBox(height: 32),
              
              // News Section - NEW
              const NewsSection(),
              
              const SizedBox(height: 100), // Space for bottom navigation
            ],
          ),
        ),
      ),
      floatingActionButton: Container(
        key: const ValueKey('ai_chat_container'),
        decoration: BoxDecoration(
          gradient: AppColors.accentGradient,
          borderRadius: BorderRadius.circular(30),
          boxShadow: [
            BoxShadow(
              color: AppColors.accent.withOpacity(0.4),
              blurRadius: 15,
              offset: const Offset(0, 8),
            ),
          ],
        ),
        child: FloatingActionButton.extended(
          heroTag: null, // MOBILE-SYNC-3: tránh trùng hero mặc định với FAB của màn chính (assertion khi chuyển màn)
          key: const ValueKey('ai_chat_fab'),
          onPressed: () {
            Navigator.push(
              context,
              MaterialPageRoute(
                builder: (context) => const AIChatScreen(),
              ),
            );
          },
          backgroundColor: Colors.transparent,
          elevation: 0,
          icon: const Icon(
            Icons.smart_toy,
            color: Colors.white,
            size: 24,
          ),
          label: const Text(
            'AI Chat',
            style: TextStyle(
              color: Colors.white,
              fontSize: 16,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
      ),
    );
  }

  // API-ready navigation methods
  void _loadNotifications() async {
    // Method này giờ không cần thiết vì đã navigate đến NotificationsScreen
    // TODO: Có thể dùng để refresh notification count từ API
    // final url = ApiEndpoints.getNotifications;
    // final response = await http.get(Uri.parse(url));
  }

  void _showSearchDialog() {
    showDialog(
      context: context,
      builder: (BuildContext context) {
        return AlertDialog(
          title: const Text(
            'Tìm kiếm',
            style: TextStyle(
              fontSize: 20,
              fontWeight: FontWeight.bold,
            ),
          ),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                decoration: InputDecoration(
                  hintText: 'Tìm kiếm dịch vụ, bác sĩ...',
                  prefixIcon: const Icon(Icons.search),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                  filled: true,
                  fillColor: Colors.grey.shade100,
                ),
                autofocus: true,
              ),
              const SizedBox(height: 16),
              // Quick search options
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  _buildQuickSearchChip('Khám tổng quát'),
                  _buildQuickSearchChip('Xét nghiệm'),
                  _buildQuickSearchChip('Chẩn đoán hình ảnh'),
                  _buildQuickSearchChip('Nha khoa'),
                ],
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).pop(),
              child: const Text('Hủy'),
            ),
            ElevatedButton(
              onPressed: () {
                Navigator.of(context).pop();
                ScaffoldMessenger.of(context).showSnackBar(
                  const SnackBar(
                    content: Text('Tính năng tìm kiếm đang phát triển'),
                    duration: Duration(seconds: 2),
                  ),
                );
              },
              style: ElevatedButton.styleFrom(
                backgroundColor: AppColors.primary,
                foregroundColor: Colors.white,
              ),
              child: const Text('Tìm kiếm'),
            ),
          ],
        );
      },
    );
  }

  Widget _buildQuickSearchChip(String label) {
    return ActionChip(
      label: Text(
        label,
        style: const TextStyle(fontSize: 12),
      ),
      onPressed: () {
        // TODO: Implement quick search
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text('Tìm kiếm: $label'),
            duration: const Duration(seconds: 1),
          ),
        );
      },
      backgroundColor: AppColors.primary.withOpacity(0.1),
      labelStyle: TextStyle(
        color: AppColors.primary,
        fontWeight: FontWeight.w500,
      ),
    );
  }

  void _navigateToMedicalHistory() async {
    try {
      // Lấy thông tin bệnh nhân hiện tại
      final patientResult = await PatientService.getMyPatient();
      
      if (patientResult['success'] == true && patientResult['data'] != null) {
        final patientId = patientResult['data']['id'];
        
        if (patientId != null) {
          Navigator.push(
            context,
            MaterialPageRoute(
              builder: (context) => PatientProfileScreen(
                patientId: patientId.toString(),
                initialTabIndex: 1, // Mở tab "Lịch sử khám"
              ),
            ),
          );
        } else {
          Get.snackbar(
            'Lỗi',
            'Không tìm thấy thông tin bệnh nhân',
            snackPosition: SnackPosition.BOTTOM,
          );
        }
      } else {
        Get.snackbar(
          'Lỗi',
          patientResult['message'] ?? 'Không thể tải thông tin bệnh nhân',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      Get.snackbar(
        'Lỗi',
        'Có lỗi xảy ra khi tải lịch sử khám',
        snackPosition: SnackPosition.BOTTOM,
      );
    }
  }

  void _navigateToLatestResults() async {
    try {
      // Lấy thông tin bệnh nhân hiện tại
      final patientResult = await PatientService.getMyPatient();
      
      if (patientResult['success'] == true && patientResult['data'] != null) {
        final patientId = patientResult['data']['id'];
        
        if (patientId != null) {
          // Navigate đến màn hình lịch sử với tab "Kết quả xét nghiệm"
          Navigator.push(
            context,
            MaterialPageRoute(
              builder: (context) => PatientProfileScreen(
                patientId: patientId.toString(),
                initialTabIndex: 1, // MOBILE-SYNC-3: tab "Lịch sử khám" → chi tiết hồ sơ có kết quả xét nghiệm, đơn thuốc
              ),
            ),
          );
        } else {
          Get.snackbar(
            'Lỗi',
            'Không tìm thấy thông tin bệnh nhân',
            snackPosition: SnackPosition.BOTTOM,
          );
        }
      } else {
        Get.snackbar(
          'Lỗi',
          patientResult['message'] ?? 'Không thể tải thông tin bệnh nhân',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      Get.snackbar(
        'Lỗi',
        'Có lỗi xảy ra khi tải kết quả xét nghiệm',
        snackPosition: SnackPosition.BOTTOM,
      );
    }
  }

  void _navigateToBookAppointment() {
    // Navigate to patient selection screen first
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => const PatientSelectionScreen(),
      ),
    );
  }

  void _navigateToHomeTest() async {
    // TODO: Call API to get available home test slots
    // final url = ApiEndpoints.getAvailableHomeTestSlots;
    // final response = await http.get(Uri.parse(url));
    
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Chức năng đặt XN tại nhà (Sẽ tích hợp API)'),
        duration: Duration(seconds: 2),
      ),
    );
  }

  void _navigateToCustomerService() async {
    // TODO: Call API to get support info
    // final url = ApiEndpoints.getFaq;
    // final response = await http.get(Uri.parse(url));
    
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Chức năng chăm sóc khách hàng (Sẽ tích hợp API)'),
        duration: Duration(seconds: 2),
      ),
    );
  }

  void _navigateToPromotions() async {
    // TODO: Call API to get active promotions
    // final url = ApiEndpoints.getActivePromotions;
    // final response = await http.get(Uri.parse(url));
    
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Chức năng siêu ưu đãi (Sẽ tích hợp API)'),
        duration: Duration(seconds: 2),
      ),
    );
  }

  void _navigateToBMICalculator() {
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => const BMICalculatorScreen(),
      ),
    );
  }

  void _navigateToDirectConsult() async {
    // Navigate to chat screen
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => const ChatScreen(),
      ),
    );
  }

  Widget _buildServiceCard({
    required IconData icon,
    required String title,
    required Color color,
    String? badge,
  }) {
    return Container(
      height: 80,
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(12),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withOpacity(0.05),
            blurRadius: 10,
            offset: const Offset(0, 2),
          ),
        ],
      ),
      child: Stack(
        children: [
          Padding(
            padding: const EdgeInsets.all(12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Container(
                  width: 32,
                  height: 32,
                  decoration: BoxDecoration(
                    color: color.withOpacity(0.1),
                    borderRadius: BorderRadius.circular(8),
                  ),
                  child: Icon(
                    icon,
                    color: color,
                    size: 20,
                  ),
                ),
                const SizedBox(height: 8),
                Expanded(
                  child: Text(
                    title,
                    style: const TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w500,
                      color: AppColors.black,
                      height: 1.2,
                    ),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
              ],
            ),
          ),
          
          // Badge
          if (badge != null)
            Positioned(
              top: 8,
              right: 8,
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                decoration: BoxDecoration(
                  color: badge == 'Mới' ? AppColors.error : AppColors.warning,
                  borderRadius: BorderRadius.circular(8),
                ),
                child: Text(
                  badge,
                  style: const TextStyle(
                    fontSize: 10,
                    fontWeight: FontWeight.w600,
                    color: Colors.white,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}