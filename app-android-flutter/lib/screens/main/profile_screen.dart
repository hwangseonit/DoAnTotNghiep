import 'package:flutter/material.dart';
import 'package:get/get.dart';
import '../../utils/app_colors.dart';
import '../../utils/app_message.dart';
import '../../services/auth_service.dart';
import '../../services/user_service.dart';
import '../../services/patient_service.dart';
import 'history.dart';
import 'family_members_screen.dart';
import '../auth/login_with_password_screen.dart';
import '../profile/change_password_screen.dart';

class ProfileScreen extends StatefulWidget {
  const ProfileScreen({super.key});

  @override
  State<ProfileScreen> createState() => _ProfileScreenState();
}

class _ProfileScreenState extends State<ProfileScreen> with WidgetsBindingObserver {
  // Loading state
  bool _isLoadingProfile = false;
  
  // User data
  Map<String, dynamic>? _userProfile;
  
  final List<Map<String, dynamic>> _profileOptions = [
    {
      'icon': Icons.person_outline,
      'title': 'Thông tin cá nhân',
      'subtitle': 'Họ tên, CCCD, ngày sinh, địa chỉ...',
      'color': AppColors.primary,
      'hasNotification': false,
      'action': 'personal_info',
    },
    {
      'icon': Icons.people_outline,
      'title': 'Thành viên gia đình',
      'subtitle': 'Quản lý hồ sơ người thân',
      'color': AppColors.success,
      'hasNotification': false,
      'action': 'family_members',
    },
    {
      'icon': Icons.lock_outline,
      'title': 'Đổi mật khẩu',
      'subtitle': 'Thay đổi mật khẩu đăng nhập',
      'color': AppColors.secondary,
      'hasNotification': false,
      'action': 'change_password',
    },
    {
      'icon': Icons.rate_review_outlined,
      'title': 'Góp ý về ứng dụng',
      'subtitle': 'Chia sẻ trải nghiệm của bạn',
      'color': AppColors.accent,
      'hasNotification': false,
      'action': 'feedback',
    },
    {
      'icon': Icons.logout,
      'title': 'Đăng xuất',
      'subtitle': 'Thoát khỏi tài khoản',
      'color': AppColors.error,
      'hasNotification': false,
      'action': 'logout',
    },
  ];

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _loadUserProfile();
  }
  
  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }
  
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    super.didChangeAppLifecycleState(state);
    // Reload profile when app becomes active (user might have logged in/out)
    if (state == AppLifecycleState.resumed) {
      _loadUserProfile();
    }
  }

  // Load user profile data
  Future<void> _loadUserProfile() async {
    setState(() => _isLoadingProfile = true);
    
    try {
      
      // Clear previous profile data first
      setState(() {
        _userProfile = null;
      });
      
      // Get patient info directly using getMyPatient
      final patientResult = await PatientService.getMyPatient();
      
      if (patientResult['success'] == true && patientResult['data'] != null) {
        final patient = patientResult['data'];
        
        // Format birth date
        String? birthFormatted;
        if (patient['birth'] != null) {
          try {
            final birthDate = DateTime.parse(patient['birth']);
            birthFormatted = '${birthDate.day.toString().padLeft(2, '0')}/${birthDate.month.toString().padLeft(2, '0')}/${birthDate.year}';
          } catch (e) {
            birthFormatted = patient['birth'];
          }
        }
        
        setState(() {
          _userProfile = {
            'id': patient['id'],
            'name': patient['fullName'] ?? patient['name'] ?? patient['patientName'] ?? 'Bệnh nhân',
            'phone': patient['phone'] ?? '',
            'email': patient['email'] ?? '',
            'dob': birthFormatted ?? 'Chưa cập nhật',
            'gender': patient['gender'] ?? '',
            'address': patient['address'] ?? '',
            'cccd': patient['cccd'] ?? '',
            'avatar_url': patient['profileImage'],
          };
        });
        return;
      } else {
        // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
      }
      
      // Fallback if no patient info
      setState(() {
        _userProfile = {
          'name': 'Bệnh nhân',
          'phone': '',
          'dob': 'Chưa cập nhật',
        };
      });
      
    } catch (e) {
      setState(() {
        _userProfile = {
          'name': 'Bệnh nhân',
          'phone': '',
          'dob': 'Chưa cập nhật',
        };
      });
    } finally {
      setState(() => _isLoadingProfile = false);
    }
  }

  // Handle profile option tap
  void _handleOptionTap(String action) async {
    switch (action) {
      case 'personal_info':
        await _navigateToPersonalInfo();
        break;
      case 'family_members':
        await _navigateToFamilyMembers();
        break;
      case 'change_password':
        await _handleChangePassword();
        break;
      case 'feedback':
        await _navigateToFeedback();
        break;
      case 'logout':
        await _handleLogout();
        break;
    }
  }

  // Navigation methods
  Future<void> _navigateToPersonalInfo() async {
    // Navigate to personal info screen (PatientProfileScreen with info tab)
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => PatientProfileScreen(
          patientId: _userProfile?['id']?.toString() ?? 'demo_user',
          initialTabIndex: 0, // Open "Thông tin" tab
        ),
      ),
    );
  }

  Future<void> _navigateToFamilyMembers() async {
    // Navigate to family members screen
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => const FamilyMembersScreen(),
      ),
    );
  }

  Future<void> _handleChangePassword() async {
    // Navigate to change password screen
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => const ChangePasswordScreen(),
      ),
    );
  }

  Future<void> _navigateToFeedback() async {
    // TODO: Call API to create feedback
    // Static for now
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Chức năng góp ý (Sắp ra mắt)'),
        duration: Duration(seconds: 2),
      ),
    );
  }

  Future<void> _handleLogout() async {
    // Show confirmation dialog
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Xác nhận đăng xuất'),
        content: const Text('Bạn có chắc chắn muốn đăng xuất?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Hủy'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(context, true),
            child: Text(
              'Đăng xuất',
              style: TextStyle(color: AppColors.error),
            ),
          ),
        ],
      ),
    );

    if (confirmed == true) {
      // Clear local storage and logout
      await AuthService.logout();
      
      // Navigate to login screen
      if (mounted) {
        showAppMessage(context, 'Đăng xuất thành công', 'Hẹn gặp lại bạn!');
        
        // Navigate to login screen and remove all previous routes
        Get.offAll(() => const LoginWithPasswordScreen());
      }
    }
  }

  // Handle avatar upload
  Future<void> _handleAvatarUpload() async {
    try {
      // TODO: Implement image picker and upload
      // final ImagePicker picker = ImagePicker();
      // final XFile? image = await picker.pickImage(source: ImageSource.gallery);
      // 
      // if (image != null) {
      //   final url = ApiEndpoints.uploadAvatar;
      //   var request = http.MultipartRequest('POST', Uri.parse(url));
      //   request.files.add(await http.MultipartFile.fromPath('avatar', image.path));
      //   request.headers[ApiConstants.authorization] = 'Bearer $accessToken';
      //   
      //   final response = await request.send();
      //   if (response.statusCode == ApiConstants.success) {
      //     await _loadUserProfile(); // Refresh profile
      //   }
      // }
      
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Chức năng upload avatar (Sẽ tích hợp API)'),
          duration: Duration(seconds: 2),
        ),
      );
    } catch (e) {
      // MOBILE-SYNC-1: bỏ log (có thể chứa token/dữ liệu bệnh nhân)
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      body: Container(
        decoration: BoxDecoration(
          gradient: LinearGradient(
            colors: AppColors.blueGradient,
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
          ),
        ),
        child: SafeArea(
          child: Column(
            children: [
              // Profile header
              Padding(
                padding: const EdgeInsets.all(20),
                child: Column(
                  children: [
                    // Profile picture and info
                    Row(
                      children: [
                        // Profile picture
                        GestureDetector(
                          onTap: _handleAvatarUpload,
                          child: Container(
                            width: 80,
                            height: 80,
                            decoration: BoxDecoration(
                              color: Colors.white.withOpacity(0.2),
                              shape: BoxShape.circle,
                              border: Border.all(
                                color: Colors.white.withOpacity(0.3),
                                width: 2,
                              ),
                            ),
                            child: Stack(
                              children: [
                                // Avatar or default icon
                                Center(
                                  child: _isLoadingProfile
                                    ? const SizedBox(
                                        width: 20,
                                        height: 20,
                                        child: CircularProgressIndicator(
                                          color: Colors.white,
                                          strokeWidth: 2,
                                        ),
                                      )
                                    : _userProfile?['avatar_url'] != null
                                      ? ClipOval(
                                          child: Image.network(
                                            _userProfile!['avatar_url'],
                                            width: 76,
                                            height: 76,
                                            fit: BoxFit.cover,
                                            errorBuilder: (context, error, stackTrace) => const Icon(
                                              Icons.person,
                                              color: Colors.white,
                                              size: 40,
                                            ),
                                          ),
                                        )
                                      : const Icon(
                                          Icons.person,
                                          color: Colors.white,
                                          size: 40,
                                        ),
                                ),
                                
                                // Camera button
                                Positioned(
                                  bottom: 0,
                                  right: 0,
                                  child: Container(
                                    width: 24,
                                    height: 24,
                                    decoration: BoxDecoration(
                                      color: Colors.white,
                                      shape: BoxShape.circle,
                                      boxShadow: [
                                        BoxShadow(
                                          color: Colors.black.withOpacity(0.1),
                                          blurRadius: 4,
                                          offset: const Offset(0, 2),
                                        ),
                                      ],
                                    ),
                                    child: Icon(
                                      Icons.camera_alt,
                                      color: AppColors.primary,
                                      size: 12,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                        
                        const SizedBox(width: 16),
                        
                        // User info
                        Expanded(
                          child: _isLoadingProfile
                            ? Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Container(
                                    height: 20,
                                    width: 150,
                                    decoration: BoxDecoration(
                                      color: Colors.white.withOpacity(0.3),
                                      borderRadius: BorderRadius.circular(4),
                                    ),
                                  ),
                                  const SizedBox(height: 8),
                                  Container(
                                    height: 14,
                                    width: 100,
                                    decoration: BoxDecoration(
                                      color: Colors.white.withOpacity(0.2),
                                      borderRadius: BorderRadius.circular(4),
                                    ),
                                  ),
                                ],
                              )
                            : Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    _userProfile?['name'] ?? 'Loading...',
                                    style: const TextStyle(
                                      fontSize: 20,
                                      fontWeight: FontWeight.w700,
                                      color: Colors.white,
                                    ),
                                  ),
                                  const SizedBox(height: 4),
                                  Text(
                                    _userProfile?['dob'] ?? 'Loading...',
                                    style: TextStyle(
                                      fontSize: 14,
                                      color: Colors.white.withOpacity(0.8),
                                    ),
                                  ),
                                ],
                              ),
                        ),
                        
                        // Expand/Refresh button
                        GestureDetector(
                          onTap: _loadUserProfile,
                          child: Container(
                            width: 32,
                            height: 32,
                            decoration: BoxDecoration(
                              color: Colors.white.withOpacity(0.2),
                              borderRadius: BorderRadius.circular(8),
                            ),
                            child: _isLoadingProfile
                              ? const SizedBox(
                                  width: 16,
                                  height: 16,
                                  child: CircularProgressIndicator(
                                    color: Colors.white,
                                    strokeWidth: 2,
                                  ),
                                )
                              : const Icon(
                                  Icons.refresh,
                                  color: Colors.white,
                                  size: 20,
                                ),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              
              // Profile options
              Expanded(
                child: Container(
                  decoration: const BoxDecoration(
                    color: Colors.white,
                    borderRadius: BorderRadius.only(
                      topLeft: Radius.circular(24),
                      topRight: Radius.circular(24),
                    ),
                  ),
                  child: SingleChildScrollView(
                    child: Padding(
                      padding: const EdgeInsets.all(20),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          const SizedBox(height: 8),
                          
                          // Personal section
                          const Text(
                            'Cá nhân',
                            style: TextStyle(
                              fontSize: 18,
                              fontWeight: FontWeight.w700,
                              color: AppColors.black,
                            ),
                          ),
                          const SizedBox(height: 20),
                          
                          // Profile options list
                          Column(
                            children: _profileOptions.map((option) {
                              return Container(
                                margin: const EdgeInsets.only(bottom: 16),
                                child: _buildOptionCard(option),
                              );
                            }).toList(),
                          ),
                          
                          const SizedBox(height: 100), // Space for bottom navigation
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildOptionCard(Map<String, dynamic> option) {
    return GestureDetector(
      onTap: () => _handleOptionTap(option['action']),
      child: Container(
        padding: const EdgeInsets.all(16),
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
        child: Row(
          children: [
            // Icon
            Container(
              width: 48,
              height: 48,
              decoration: BoxDecoration(
                color: option['color'].withOpacity(0.1),
                borderRadius: BorderRadius.circular(12),
              ),
              child: Icon(
                option['icon'],
                color: option['color'],
                size: 24,
              ),
            ),
            
            const SizedBox(width: 16),
            
            // Content
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    option['title'],
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                      color: AppColors.black,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    option['subtitle'],
                    style: TextStyle(
                      fontSize: 12,
                      color: AppColors.grey,
                      height: 1.3,
                    ),
                  ),
                ],
              ),
            ),
            
            // Notification badge and arrow
            Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                if (option['hasNotification'])
                  Container(
                    width: 8,
                    height: 8,
                    margin: const EdgeInsets.only(right: 8),
                    decoration: BoxDecoration(
                      color: AppColors.error,
                      shape: BoxShape.circle,
                    ),
                  ),
                Icon(
                  Icons.arrow_forward_ios,
                  size: 16,
                  color: AppColors.grey,
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}