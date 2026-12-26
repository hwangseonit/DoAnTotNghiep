import 'package:flutter/material.dart';
import 'package:get/get.dart';
import '../../utils/app_colors.dart';
import '../../services/department_service.dart';
import 'booking_type_selection_screen.dart';
import 'doctor_booking_screen.dart';
import '../patient/patient_selection_screen.dart';
import '../../utils/clinic_images.dart';

class DepartmentSelectionScreen extends StatefulWidget {
  final BookingType bookingType;
  final int? patientId;
  final String? patientName;
  
  const DepartmentSelectionScreen({
    super.key,
    required this.bookingType,
    this.patientId,
    this.patientName,
  });

  @override
  State<DepartmentSelectionScreen> createState() => _DepartmentSelectionScreenState();
}

class _DepartmentSelectionScreenState extends State<DepartmentSelectionScreen> {
  List<Map<String, dynamic>> _departments = [];
  bool _isLoading = false;
  final TextEditingController _searchController = TextEditingController();

  @override
  void initState() {
    super.initState();
    _loadDepartments();
  }

  @override
  void dispose() {
    _searchController.dispose();
    super.dispose();
  }

  Future<void> _loadDepartments() async {
    setState(() => _isLoading = true);
    
    try {
      final result = await DepartmentService.getAllDepartments();
      if (result['success'] == true) {
        final data = result['data'];
        if (data is List) {
          setState(() {
            _departments = List<Map<String, dynamic>>.from(
              data.map((item) => item is Map<String, dynamic> ? item : {})
            );
          });
        }
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể tải danh sách khoa',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      print('Error loading departments: $e');
      Get.snackbar(
        'Lỗi',
        'Không thể tải danh sách khoa',
        snackPosition: SnackPosition.BOTTOM,
      );
    } finally {
      setState(() => _isLoading = false);
    }
  }

  List<Map<String, dynamic>> get _filteredDepartments {
    final searchText = _searchController.text.trim().toLowerCase();
    if (searchText.isEmpty) {
      return _departments;
    }
    
    return _departments.where((dept) {
      final name = (dept['name'] ?? '').toString().toLowerCase();
      return name.contains(searchText);
    }).toList();
  }

  void _onDepartmentSelected(Map<String, dynamic> department) {
    final departmentId = department['id'];
    final departmentName = department['name'] ?? '';
    
    // MOBILE-SYNC-2: Chọn khoa → Chọn bác sĩ → Chọn ngày → giờ từ availableTimes của /schedules/available.
    // Chưa có hồ sơ → chọn hồ sơ đã xác thực trước.
    final pid = widget.patientId;
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => pid == null
            ? PatientSelectionScreen(
                nextScreen: (id, name) => DoctorBookingScreen(
                    patientId: id, patientName: name, departmentId: departmentId, departmentName: departmentName),
              )
            : DoctorBookingScreen(
                patientId: pid,
                patientName: widget.patientName ?? 'Hồ sơ #$pid',
                departmentId: departmentId,
                departmentName: departmentName,
              ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        backgroundColor: Colors.white,
        elevation: 0,
        leading: IconButton(
          icon: const Icon(Icons.arrow_back_ios, color: AppColors.primary),
          onPressed: () => Navigator.pop(context),
        ),
        title: const Text(
          'Chọn chuyên khoa',
          style: TextStyle(
            color: AppColors.black,
            fontSize: 20,
            fontWeight: FontWeight.w700,
          ),
        ),
        centerTitle: true,
      ),
      body: _isLoading
        ? const Center(
            child: CircularProgressIndicator(
              valueColor: AlwaysStoppedAnimation<Color>(AppColors.primary),
            ),
          )
        : Column(
            children: [
              // Search bar
              Container(
                color: Colors.white,
                padding: const EdgeInsets.all(16),
                child: TextField(
                  controller: _searchController,
                  onChanged: (value) => setState(() {}),
                  decoration: InputDecoration(
                    hintText: 'Tìm kiếm chuyên khoa...',
                    hintStyle: TextStyle(color: AppColors.grey),
                    prefixIcon: Icon(Icons.search, color: AppColors.grey),
                    suffixIcon: _searchController.text.isNotEmpty
                      ? IconButton(
                          icon: Icon(Icons.clear, color: AppColors.grey),
                          onPressed: () {
                            _searchController.clear();
                            setState(() {});
                          },
                        )
                      : null,
                    filled: true,
                    fillColor: AppColors.lightGrey,
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: BorderSide.none,
                    ),
                    contentPadding: const EdgeInsets.symmetric(
                      horizontal: 16,
                      vertical: 12,
                    ),
                  ),
                ),
              ),
              
              // Results count
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
                color: Colors.white,
                child: Row(
                  children: [
                    Text(
                      'Tìm thấy ${_filteredDepartments.length} chuyên khoa',
                      style: TextStyle(
                        fontSize: 14,
                        color: AppColors.grey,
                        fontWeight: FontWeight.w500,
                      ),
                    ),
                  ],
                ),
              ),
              
              const Divider(height: 1),
              
              // Department list
              Expanded(
                child: _filteredDepartments.isEmpty
                  ? Center(
                      child: Column(
                        mainAxisAlignment: MainAxisAlignment.center,
                        children: [
                          Icon(
                            Icons.medical_services_outlined,
                            size: 64,
                            color: AppColors.grey.withOpacity(0.5),
                          ),
                          const SizedBox(height: 16),
                          Text(
                            'Không tìm thấy chuyên khoa',
                            style: TextStyle(
                              fontSize: 16,
                              color: AppColors.grey,
                            ),
                          ),
                        ],
                      ),
                    )
                  : RefreshIndicator(
                      onRefresh: _loadDepartments,
                      child: ListView.separated(
                        padding: const EdgeInsets.all(16),
                        itemCount: _filteredDepartments.length,
                        separatorBuilder: (context, index) => const SizedBox(height: 12),
                        itemBuilder: (context, index) {
                          final department = _filteredDepartments[index];
                          return _buildDepartmentCard(department);
                        },
                      ),
                    ),
              ),
            ],
          ),
    );
  }

  Widget _buildDepartmentCard(Map<String, dynamic> department) {
    final name = department['name'] ?? 'Chưa có tên';
    final description = department['description'] ?? 'Không có mô tả';
    
    // Icon theo tên khoa
    IconData icon = Icons.medical_services;
    Color iconColor = AppColors.primary;
    
    final nameLower = name.toLowerCase();
    if (nameLower.contains('nhi')) {
      icon = Icons.child_care;
      iconColor = const Color(0xFFFF9800);
    } else if (nameLower.contains('tim') || nameLower.contains('mạch')) {
      icon = Icons.favorite;
      iconColor = const Color(0xFFE91E63);
    } else if (nameLower.contains('da')) {
      icon = Icons.face;
      iconColor = const Color(0xFF9C27B0);
    } else if (nameLower.contains('mắt')) {
      icon = Icons.remove_red_eye;
      iconColor = const Color(0xFF2196F3);
    } else if (nameLower.contains('răng')) {
      icon = Icons.mood;
      iconColor = const Color(0xFF00BCD4);
    } else if (nameLower.contains('tai') || nameLower.contains('mũi') || nameLower.contains('họng')) {
      icon = Icons.hearing;
      iconColor = const Color(0xFF4CAF50);
    } else if (nameLower.contains('xương')) {
      icon = Icons.accessibility_new;
      iconColor = const Color(0xFF795548);
    }
    
    return GestureDetector(
      onTap: () => _onDepartmentSelected(department),
      child: Container(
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
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Row(
            children: [
              // Ảnh chuyên khoa (4:3, ảnh riêng của từng khoa)
              ClinicPhoto(
                key: Key('dept-photo-${department['id']}'),
                path: departmentPhotoOf(name.toString()),
                width: 88,
                height: 66,
                fallbackIcon: icon,
                fallbackColor: iconColor,
              ),
              
              const SizedBox(width: 16),
              
              // Info
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      name,
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                        color: AppColors.black,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      description,
                      style: TextStyle(
                        fontSize: 14,
                        color: AppColors.grey,
                      ),
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                    ),
                  ],
                ),
              ),
              
              const SizedBox(width: 8),
              
              // Arrow
              Icon(
                Icons.arrow_forward_ios,
                size: 16,
                color: AppColors.grey,
              ),
            ],
          ),
        ),
      ),
    );
  }
}
