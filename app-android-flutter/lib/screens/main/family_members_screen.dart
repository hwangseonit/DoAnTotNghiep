import 'package:flutter/material.dart';
import 'package:get/get.dart';
import '../../utils/app_colors.dart';
import '../../services/family_member_service.dart';
import '../../services/patient_service.dart';
import 'history.dart';

class FamilyMembersScreen extends StatefulWidget {
  const FamilyMembersScreen({super.key});

  @override
  State<FamilyMembersScreen> createState() => _FamilyMembersScreenState();
}

class _FamilyMembersScreenState extends State<FamilyMembersScreen> {
  List<dynamic> _familyMembers = [];
  bool _isLoading = true;
  bool _isAddingMember = false;
  
  // Add member controllers
  final TextEditingController _cccdController = TextEditingController();
  final TextEditingController _otpController = TextEditingController();
  String _selectedRelationship = 'CON';
  
  // Edit member controllers
  final TextEditingController _editNameController = TextEditingController();
  final TextEditingController _editPhoneController = TextEditingController();
  final TextEditingController _editAddressController = TextEditingController();
  final TextEditingController _editEmailController = TextEditingController();
  final TextEditingController _editBirthController = TextEditingController(); // yyyy-MM-dd
  final TextEditingController _editBloodTypeController = TextEditingController();
  final TextEditingController _editWeightController = TextEditingController(); // kg
  final TextEditingController _editHeightNumberController = TextEditingController(); // cm
  final TextEditingController _editCccdController = TextEditingController();
  String _editSelectedGender = 'NAM';
  String _editSelectedRelationship = 'CON';

  @override
  void initState() {
    super.initState();
    print('🏠 FamilyMembersScreen initState called');
    _loadFamilyMembers();
  }

  @override
  void dispose() {
    _cccdController.dispose();
    _otpController.dispose();
    _editNameController.dispose();
    _editPhoneController.dispose();
    _editAddressController.dispose();
    _editEmailController.dispose();
    _editBirthController.dispose();
    _editBloodTypeController.dispose();
    _editWeightController.dispose();
    _editHeightNumberController.dispose();
    _editCccdController.dispose();
    super.dispose();
  }

  Future<void> _loadFamilyMembers() async {
    print('🏠 Loading family members...');
    setState(() => _isLoading = true);
    
    try {
      final result = await FamilyMemberService.getFamilyMembers();
      print('🏠 Family members result: $result');
      
      if (result['success'] == true && result['data'] != null) {
        print('🏠 Success: true, Data: ${result['data']}');
        print('🏠 Data type: ${result['data'].runtimeType}');
        print('🏠 Data is List: ${result['data'] is List}');
        
        if (result['data'] is List) {
          setState(() {
            _familyMembers = result['data'] as List<dynamic>;
          });
          print('🏠 Family members loaded successfully: ${_familyMembers.length} members');
          print('🏠 Family members data: $_familyMembers');
        } else {
          print('🏠 Data is not a List, it is: ${result['data'].runtimeType}');
          setState(() {
            _familyMembers = [];
          });
        }
      } else {
        print('🏠 Failed to load family members: ${result['message']}');
        print('🏠 Result data: ${result['data']}');
        print('🏠 Success: ${result['success']}');
        Get.snackbar(
          'Thông báo',
          result['message'] ?? 'Không thể tải danh sách thành viên gia đình',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      print('🏠 Error loading family members: $e');
      Get.snackbar(
        'Lỗi',
        'Có lỗi xảy ra khi tải danh sách thành viên gia đình',
        snackPosition: SnackPosition.BOTTOM,
      );
    } finally {
      setState(() => _isLoading = false);
      print('🏠 Loading completed. isLoading: $_isLoading, members count: ${_familyMembers.length}');
    }
  }

  Future<void> _addFamilyMember() async {
    final cccdController = TextEditingController();
    final fullNameController = TextEditingController();
    final birthController = TextEditingController();
    String genderValue = 'NAM';
    
    // Danh sách mối quan hệ
    final relationships = [
      'Vợ/Chồng',
      'Con',
      'Cha/Mẹ',
      'Anh/Chị/Em',
      'Ông/Bà',
      'Cháu',
      'Khác'
    ];
    String selectedRelationship = relationships[0];

    final result = await showDialog<Map<String, dynamic>>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('Thêm thành viên gia đình'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextField(
                  controller: cccdController,
                  decoration: const InputDecoration(
                    labelText: 'Số CCCD/CMND',
                    hintText: 'Nhập số CCCD/CMND của thành viên',
                    border: OutlineInputBorder(),
                  ),
                  keyboardType: TextInputType.number,
                ),
                const SizedBox(height: 16),
                TextField(
                  controller: fullNameController,
                  decoration: const InputDecoration(
                    labelText: 'Họ và tên',
                    hintText: 'Nhập họ và tên',
                    border: OutlineInputBorder(),
                  ),
                ),
                const SizedBox(height: 16),
                TextField(
                  controller: birthController,
                  decoration: const InputDecoration(
                    labelText: 'Ngày sinh (yyyy-MM-dd)',
                    hintText: 'Ví dụ: 2000-11-06',
                    border: OutlineInputBorder(),
                  ),
                  keyboardType: TextInputType.datetime,
                ),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  value: genderValue,
                  decoration: const InputDecoration(
                    labelText: 'Giới tính',
                    border: OutlineInputBorder(),
                  ),
                  items: const [
                    DropdownMenuItem(value: 'NAM', child: Text('Nam')),
                    DropdownMenuItem(value: 'NU', child: Text('Nữ')),
                  ],
                  onChanged: (v) => setDialogState(() => genderValue = v ?? 'NAM'),
                ),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  value: selectedRelationship,
                  decoration: const InputDecoration(
                    labelText: 'Mối quan hệ',
                    border: OutlineInputBorder(),
                  ),
                  items: relationships.map((relationship) {
                    return DropdownMenuItem(
                      value: relationship,
                      child: Text(relationship),
                    );
                  }).toList(),
                  onChanged: (value) {
                    setDialogState(() {
                      selectedRelationship = value!;
                    });
                  },
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Hủy'),
            ),
            ElevatedButton(
              onPressed: () async {
                if (cccdController.text.trim().isEmpty ||
                    fullNameController.text.trim().isEmpty ||
                    birthController.text.trim().isEmpty) {
                  Get.snackbar(
                    'Lỗi',
                    'Vui lòng nhập đủ CCCD, Họ tên, Ngày sinh',
                    snackPosition: SnackPosition.BOTTOM,
                  );
                  return;
                }

                // Map tên hiển thị => mã quan hệ backend
                String relationshipCode;
                switch (selectedRelationship) {
                  case 'Vợ/Chồng':
                    relationshipCode = 'VO'; // hoặc 'CHONG' tùy chọn người dùng, mặc định 'VO'
                    break;
                  case 'Con':
                    relationshipCode = 'CON';
                    break;
                  case 'Cha/Mẹ':
                    relationshipCode = 'CHA'; // mặc định CHA (có thể mở rộng chọn cụ thể)
                    break;
                  case 'Anh/Chị/Em':
                    relationshipCode = 'ANH'; // mặc định ANH (có thể mở rộng chọn cụ thể)
                    break;
                  case 'Ông/Bà':
                    relationshipCode = 'KHAC';
                    break;
                  case 'Cháu':
                    relationshipCode = 'KHAC';
                    break;
                  default:
                    relationshipCode = 'KHAC';
                }

                // Gọi API thêm thành viên
                final result = await FamilyMemberService.addFamilyMember(
                  cccd: cccdController.text.trim(),
                  relationshipName: relationshipCode,
                  fullName: fullNameController.text.trim(),
                  birth: birthController.text.trim(),
                  gender: genderValue,
                );

                if (result['success'] == true) {
                  Navigator.pop(context, result);
                } else {
                  Get.snackbar(
                    'Lỗi',
                    result['message'] ?? 'Không thể thêm thành viên gia đình',
                    snackPosition: SnackPosition.BOTTOM,
                  );
                }
              },
              child: const Text('Thêm'),
            ),
          ],
        ),
      ),
    );

    if (result != null && result['success'] == true) {
      // Bỏ bước OTP: reload danh sách ngay
      Navigator.of(context).pop();
      Get.snackbar(
        'Thành công',
        'Thêm thành viên gia đình thành công',
        snackPosition: SnackPosition.BOTTOM,
      );
      _loadFamilyMembers();
    }
  }

  void _showOTPVerificationDialog() {
    final phoneController = TextEditingController();
    final otpController = TextEditingController();

    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Xác thực OTP'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Text(
              'Nhập số điện thoại của thành viên để nhận mã OTP xác thực:',
              style: TextStyle(fontSize: 14),
            ),
            const SizedBox(height: 16),
            TextField(
              controller: phoneController,
              decoration: const InputDecoration(
                labelText: 'Số điện thoại',
                hintText: 'Nhập số điện thoại',
                border: OutlineInputBorder(),
              ),
              keyboardType: TextInputType.phone,
            ),
            const SizedBox(height: 16),
            TextField(
              controller: otpController,
              decoration: const InputDecoration(
                labelText: 'Mã OTP',
                hintText: 'Nhập mã OTP',
                border: OutlineInputBorder(),
              ),
              keyboardType: TextInputType.number,
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Hủy'),
          ),
          ElevatedButton(
            onPressed: () async {
              if (phoneController.text.trim().isEmpty || otpController.text.trim().isEmpty) {
                Get.snackbar(
                  'Lỗi',
                  'Vui lòng nhập đầy đủ thông tin',
                  snackPosition: SnackPosition.BOTTOM,
                );
                return;
              }

              // Gọi API xác thực OTP
              final result = await FamilyMemberService.verifyFamilyMemberOTP(
                phone: phoneController.text.trim(),
                otp: otpController.text.trim(),
              );

              if (result['success'] == true) {
                Navigator.pop(context);
                Get.snackbar(
                  'Thành công',
                  'Thêm thành viên gia đình thành công',
                  snackPosition: SnackPosition.BOTTOM,
                );
                _loadFamilyMembers(); // Reload danh sách
              } else {
                Get.snackbar(
                  'Lỗi',
                  result['message'] ?? 'Xác thực OTP thất bại',
                  snackPosition: SnackPosition.BOTTOM,
                );
              }
            },
            child: const Text('Xác thực'),
          ),
        ],
      ),
    );
  }

  Future<void> _removeFamilyMember(int patientId, String name) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Xác nhận xóa'),
        content: Text('Bạn có chắc chắn muốn xóa thành viên "$name" khỏi danh sách gia đình?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Hủy'),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(context, true),
            style: ElevatedButton.styleFrom(
              backgroundColor: Colors.red,
              foregroundColor: Colors.white,
            ),
            child: const Text('Xóa'),
          ),
        ],
      ),
    );

    if (confirmed == true) {
      final result = await FamilyMemberService.removeFamilyMember(patientId);
      
      if (result['success'] == true) {
        Get.snackbar(
          'Thành công',
          'Xóa thành viên gia đình thành công',
          snackPosition: SnackPosition.BOTTOM,
        );
        _loadFamilyMembers(); // Reload danh sách
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể xóa thành viên gia đình',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    print('🏠 FamilyMembersScreen build called - isLoading: $_isLoading, members count: ${_familyMembers.length}');
    print('🏠 Family members list: $_familyMembers');
    return Scaffold(
      backgroundColor: Colors.grey[50],
      appBar: AppBar(
        title: const Text('Thành viên gia đình'),
        backgroundColor: AppColors.primary,
        foregroundColor: Colors.white,
        actions: [
          IconButton(
            onPressed: _addFamilyMember,
            icon: const Icon(Icons.person_add),
            tooltip: 'Thêm thành viên',
          ),
        ],
      ),
      body: _isLoading
          ? const Center(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  CircularProgressIndicator(),
                  SizedBox(height: 16),
                  Text('Đang tải danh sách thành viên gia đình...'),
                ],
              ),
            )
          : _familyMembers.isEmpty
              ? Center(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      Icon(
                        Icons.family_restroom,
                        size: 80,
                        color: Colors.grey[400],
                      ),
                      const SizedBox(height: 16),
                      Text(
                        'Chưa có thành viên gia đình',
                        style: TextStyle(
                          fontSize: 18,
                          color: Colors.grey[600],
                        ),
                      ),
                      const SizedBox(height: 8),
                      Text(
                        'Nhấn nút + để thêm thành viên mới',
                        style: TextStyle(
                          fontSize: 14,
                          color: Colors.grey[500],
                        ),
                      ),
                      const SizedBox(height: 16),
                      Text(
                        'Debug: Members count = ${_familyMembers.length}',
                        style: TextStyle(
                          fontSize: 12,
                          color: Colors.grey[400],
                        ),
                      ),
                    ],
                  ),
                )
              : RefreshIndicator(
                  onRefresh: _loadFamilyMembers,
                  child: ListView.builder(
                    padding: const EdgeInsets.all(16),
                    itemCount: _familyMembers.length,
                    itemBuilder: (context, index) {
                      final member = _familyMembers[index];
                      print('🏠 Building member at index $index: ${member['name']}');
                      return _buildFamilyMemberCard(member);
                    },
                  ),
                ),
      floatingActionButton: FloatingActionButton(
        onPressed: _addFamilyMember,
        backgroundColor: AppColors.primary,
        child: const Icon(Icons.person_add, color: Colors.white),
      ),
    );
  }

  Widget _buildFamilyMemberCard(Map<String, dynamic> member) {
    print('🏠 Building family member card for: ${member['name']}');
    print('🏠 Member data: $member');
    print('🏠 Available fields: ${member.keys.toList()}');
    print('🏠 Name field: ${member['name']}');
    print('🏠 FullName field: ${member['fullName']}');
    print('🏠 PatientName field: ${member['patientName']}');
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      elevation: 2,
      child: InkWell(
        onTap: () => _navigateToMemberProfile(member),
        borderRadius: BorderRadius.circular(8),
        child: ListTile(
          leading: CircleAvatar(
            backgroundColor: AppColors.primary.withOpacity(0.1),
            child: Icon(
              Icons.person,
              color: AppColors.primary,
            ),
          ),
          title: Text(
            member['name'] ?? member['fullName'] ?? member['patientName'] ?? 'Không có tên',
            style: const TextStyle(
              fontWeight: FontWeight.w600,
              fontSize: 16,
            ),
          ),
          subtitle: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (member['phone'] != null)
                Text('SĐT: ${member['phone']}'),
              if (member['relationship'] != null)
                Text('Mối quan hệ: ${member['relationship']}'),
            ],
          ),
          trailing: PopupMenuButton<String>(
          onSelected: (value) {
            if (value == 'view') {
              _viewFamilyMemberDetail(member);
            } else if (value == 'edit') {
              _editFamilyMember(member);
            } else if (value == 'remove') {
              _removeFamilyMember(
                member['id'],
                member['name'] ?? 'Thành viên',
              );
            }
          },
          itemBuilder: (context) => [
            const PopupMenuItem(
              value: 'view',
              child: Row(
                children: [
                  Icon(Icons.visibility, color: AppColors.primary),
                  SizedBox(width: 8),
                  Text('Xem chi tiết'),
                ],
              ),
            ),
            const PopupMenuItem(
              value: 'edit',
              child: Row(
                children: [
                  Icon(Icons.edit, color: AppColors.primary),
                  SizedBox(width: 8),
                  Text('Chỉnh sửa'),
                ],
              ),
            ),
            const PopupMenuItem(
              value: 'remove',
              child: Row(
                children: [
                  Icon(Icons.delete, color: Colors.red),
                  SizedBox(width: 8),
                  Text('Xóa'),
                ],
              ),
            ),
          ],
        ),
        ),
      ),
    );
  }

  // Navigate to member profile (like personal info screen)
  void _navigateToMemberProfile(Map<String, dynamic> member) {
    print('🏠 Navigating to member profile: $member');
    
    // Navigate to PatientProfileScreen with member's ID
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => PatientProfileScreen(
          patientId: member['id']?.toString() ?? 'unknown',
          initialTabIndex: 0, // Open "Thông tin" tab
        ),
      ),
    );
  }

  // View family member detail (form view)
  void _viewFamilyMemberDetail(Map<String, dynamic> member) {
    print('🏠 Viewing family member detail: $member');
    
    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        title: Row(
          children: [
            Icon(Icons.person, color: AppColors.primary),
            const SizedBox(width: 8),
            const Text('Chi tiết thành viên'),
          ],
        ),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Avatar
              Center(
                child: CircleAvatar(
                  radius: 40,
                  backgroundColor: AppColors.primary.withOpacity(0.1),
                  backgroundImage: member['profileImage'] != null 
                    ? NetworkImage(member['profileImage']) 
                    : null,
                  child: member['profileImage'] == null
                    ? Icon(Icons.person, size: 40, color: AppColors.primary)
                    : null,
                ),
              ),
              const SizedBox(height: 20),
              
              // Personal Information
              _buildDetailRow('Họ và tên', member['name'] ?? member['fullName'] ?? member['patientName'] ?? 'Chưa cập nhật'),
              _buildDetailRow('Số điện thoại', member['phone'] ?? 'Chưa cập nhật'),
              _buildDetailRow('CCCD/CMND', member['cccd'] ?? 'Chưa cập nhật'),
              _buildDetailRow('Giới tính', _formatGender(member['gender'])),
              _buildDetailRow('Mối quan hệ', _formatRelationship(member['relationship'])),
              _buildDetailRow('Địa chỉ', member['address'] ?? 'Chưa cập nhật'),
              
              if (member['birth'] != null) ...[
                const SizedBox(height: 8),
                _buildDetailRow('Ngày sinh', _formatBirthDate(member['birth'])),
              ],
              
              if (member['bloodType'] != null) ...[
                const SizedBox(height: 8),
                _buildDetailRow('Nhóm máu', member['bloodType']),
              ],
              
              if (member['weight'] != null) ...[
                const SizedBox(height: 8),
                _buildDetailRow('Cân nặng', '${member['weight']} kg'),
              ],
              
              if (member['height'] != null) ...[
                const SizedBox(height: 8),
                _buildDetailRow('Chiều cao', '${member['height']} cm'),
              ],
              
              if (member['registrationDate'] != null) ...[
                const SizedBox(height: 8),
                _buildDetailRow('Ngày đăng ký', _formatRegistrationDate(member['registrationDate'])),
              ],
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Đóng'),
          ),
          ElevatedButton.icon(
            onPressed: () {
              Navigator.pop(context);
              _editFamilyMember(member);
            },
            icon: const Icon(Icons.edit, size: 18),
            label: const Text('Chỉnh sửa'),
          ),
        ],
      ),
    );
  }

  // Helper method to build detail row
  Widget _buildDetailRow(String label, String value) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            label,
            style: const TextStyle(
              fontWeight: FontWeight.w600,
              color: AppColors.grey,
              fontSize: 12,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            value,
            style: const TextStyle(
              fontSize: 16,
              color: AppColors.black,
            ),
          ),
        ],
      ),
    );
  }

  // Helper method to format gender
  String _formatGender(String? gender) {
    switch (gender) {
      case 'NAM':
        return 'Nam';
      case 'NU':
        return 'Nữ';
      default:
        return 'Chưa cập nhật';
    }
  }

  // Helper method to format relationship
  String _formatRelationship(String? relationship) {
    switch (relationship) {
      case 'CON':
        return 'Con';
      case 'VO':
        return 'Vợ';
      case 'CHONG':
        return 'Chồng';
      case 'CHA':
        return 'Cha';
      case 'ME':
        return 'Mẹ';
      case 'ANH':
        return 'Anh';
      case 'CHI':
        return 'Chị';
      case 'EM':
        return 'Em';
      case 'KHAC':
        return 'Khác';
      default:
        return 'Chưa cập nhật';
    }
  }

  // Helper method to format birth date
  String _formatBirthDate(String birthDate) {
    try {
      final date = DateTime.parse(birthDate);
      return '${date.day.toString().padLeft(2, '0')}/${date.month.toString().padLeft(2, '0')}/${date.year}';
    } catch (e) {
      return birthDate;
    }
  }

  // Helper method to format registration date
  String _formatRegistrationDate(String registrationDate) {
    try {
      final date = DateTime.parse(registrationDate);
      return '${date.day.toString().padLeft(2, '0')}/${date.month.toString().padLeft(2, '0')}/${date.year} ${date.hour.toString().padLeft(2, '0')}:${date.minute.toString().padLeft(2, '0')}';
    } catch (e) {
      return registrationDate;
    }
  }

  // Edit family member
  void _editFamilyMember(Map<String, dynamic> member) {
    print('🏠 Editing family member: $member');
    
    // Pre-fill controllers with current data
    _editNameController.text = member['name'] ?? member['fullName'] ?? member['patientName'] ?? '';
    _editPhoneController.text = member['phone'] ?? '';
    _editEmailController.text = member['email'] ?? '';
    _editAddressController.text = member['address'] ?? '';
    _editCccdController.text = member['cccd'] ?? '';
    _editSelectedGender = member['gender'] ?? 'NAM';
    _editSelectedRelationship = member['relationship'] ?? 'CON';
    _editBirthController.text = member['birth'] ?? '';
    _editBloodTypeController.text = member['bloodType'] ?? '';
    _editWeightController.text = member['weight']?.toString() ?? '';
    _editHeightNumberController.text = member['height']?.toString() ?? '';
    
    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Chỉnh sửa thành viên'),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: _editNameController,
                decoration: const InputDecoration(
                  labelText: 'Họ và tên',
                  border: OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 16),
              TextField(
                controller: _editPhoneController,
                decoration: const InputDecoration(
                  labelText: 'Số điện thoại',
                  border: OutlineInputBorder(),
                ),
                keyboardType: TextInputType.phone,
              ),
              const SizedBox(height: 16),
              TextField(
                controller: _editEmailController,
                decoration: const InputDecoration(
                  labelText: 'Email',
                  border: OutlineInputBorder(),
                ),
                keyboardType: TextInputType.emailAddress,
              ),
              const SizedBox(height: 16),
              TextField(
                controller: _editAddressController,
                decoration: const InputDecoration(
                  labelText: 'Địa chỉ',
                  border: OutlineInputBorder(),
                ),
                maxLines: 2,
              ),
              const SizedBox(height: 16),
              TextField(
                controller: _editBirthController,
                decoration: const InputDecoration(
                  labelText: 'Ngày sinh (yyyy-MM-dd)',
                  border: OutlineInputBorder(),
                ),
                keyboardType: TextInputType.datetime,
              ),
              const SizedBox(height: 16),
              TextField(
                controller: _editCccdController,
                decoration: const InputDecoration(
                  labelText: 'CCCD/CMND',
                  border: OutlineInputBorder(),
                ),
                keyboardType: TextInputType.number,
              ),
              const SizedBox(height: 16),
              TextField(
                controller: _editBloodTypeController,
                decoration: const InputDecoration(
                  labelText: 'Nhóm máu (ví dụ: A, B, AB, O)',
                  border: OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 16),
              Row(
                children: [
                  Expanded(
                    child: TextField(
                      controller: _editWeightController,
                      decoration: const InputDecoration(
                        labelText: 'Cân nặng (kg)',
                        border: OutlineInputBorder(),
                      ),
                      keyboardType: const TextInputType.numberWithOptions(decimal: true),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: TextField(
                      controller: _editHeightNumberController,
                      decoration: const InputDecoration(
                        labelText: 'Chiều cao (cm)',
                        border: OutlineInputBorder(),
                      ),
                      keyboardType: const TextInputType.numberWithOptions(decimal: true),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 16),
              DropdownButtonFormField<String>(
                value: _editSelectedGender,
                decoration: const InputDecoration(
                  labelText: 'Giới tính',
                  border: OutlineInputBorder(),
                ),
                items: const [
                  DropdownMenuItem(value: 'NAM', child: Text('Nam')),
                  DropdownMenuItem(value: 'NU', child: Text('Nữ')),
                ],
                onChanged: (value) {
                  setState(() {
                    _editSelectedGender = value ?? 'NAM';
                  });
                },
              ),
              const SizedBox(height: 16),
              DropdownButtonFormField<String>(
                value: _editSelectedRelationship,
                decoration: const InputDecoration(
                  labelText: 'Mối quan hệ',
                  border: OutlineInputBorder(),
                ),
                items: const [
                  DropdownMenuItem(value: 'CON', child: Text('Con')),
                  DropdownMenuItem(value: 'VO', child: Text('Vợ')),
                  DropdownMenuItem(value: 'CHONG', child: Text('Chồng')),
                  DropdownMenuItem(value: 'CHA', child: Text('Cha')),
                  DropdownMenuItem(value: 'ME', child: Text('Mẹ')),
                  DropdownMenuItem(value: 'ANH', child: Text('Anh')),
                  DropdownMenuItem(value: 'CHI', child: Text('Chị')),
                  DropdownMenuItem(value: 'EM', child: Text('Em')),
                  DropdownMenuItem(value: 'KHAC', child: Text('Khác')),
                ],
                onChanged: (value) {
                  setState(() {
                    _editSelectedRelationship = value ?? 'CON';
                  });
                },
              ),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Hủy'),
          ),
          ElevatedButton(
            onPressed: () => _saveEditedMember(member['id']),
            child: const Text('Lưu'),
          ),
        ],
      ),
    );
  }

  // Save edited member via PUT /api/patients
  Future<void> _saveEditedMember(int memberId) async {
    try {
      final payload = {
        'id': memberId,
        'fullName': _editNameController.text.trim(),
        // 'phone': _editPhoneController.text.trim(),
        'address': _editAddressController.text.trim(),
        // 'email': _editEmailController.text.trim(),
        'birth': _editBirthController.text.trim(), // yyyy-MM-dd
        'cccd': _editCccdController.text.trim(),
        'gender': _editSelectedGender, // NAM/NU
        if (_editBloodTypeController.text.trim().isNotEmpty)
          'bloodType': _editBloodTypeController.text.trim(),
        if (_editWeightController.text.trim().isNotEmpty)
          'weight': double.tryParse(_editWeightController.text.trim()),
        if (_editHeightNumberController.text.trim().isNotEmpty)
          'height': double.tryParse(_editHeightNumberController.text.trim()),
      };

      final result = await PatientService.updatePatient(payload);

      if (result['success'] == true) {
        Navigator.pop(context);
        Get.snackbar(
          'Thành công',
          'Cập nhật thông tin thành viên thành công',
          snackPosition: SnackPosition.BOTTOM,
        );
        _loadFamilyMembers();
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể cập nhật thông tin thành viên',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      print('Error updating family member: $e');
      Get.snackbar(
        'Lỗi',
        'Không thể cập nhật thông tin thành viên',
        snackPosition: SnackPosition.BOTTOM,
        backgroundColor: AppColors.error,
        colorText: Colors.white,
      );
    }
  }
}
