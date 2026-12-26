import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import '../../services/schedule_service.dart';
import 'appointment_confirm_screen.dart';

class AvailableDoctorListScreen extends StatefulWidget {
  final int departmentId;
  final String departmentName;
  final DateTime date;
  final String shift; // SANG, CHIEU, TOI
  final String timeSlot; // VD: 09:00
  
  const AvailableDoctorListScreen({
    super.key,
    required this.departmentId,
    required this.departmentName,
    required this.date,
    required this.shift,
    required this.timeSlot,
  });

  @override
  State<AvailableDoctorListScreen> createState() => _AvailableDoctorListScreenState();
}

class _AvailableDoctorListScreenState extends State<AvailableDoctorListScreen> {
  List<Map<String, dynamic>> _availableDoctors = [];
  bool _isLoading = false;

  @override
  void initState() {
    super.initState();
    _loadAvailableDoctors();
  }

  Future<void> _loadAvailableDoctors() async {
    setState(() => _isLoading = true);
    
    try {
      final dateStr = DateFormat('yyyy-MM-dd').format(widget.date);
      
      // Gọi API với departmentId và shift
      final result = await ScheduleService.getAvailableSchedules(
        startDate: dateStr,
        endDate: dateStr,
        departmentId: widget.departmentId,
        shift: widget.shift,
      );
      
      if (result['success'] == true) {
        final data = result['data'];
        if (data is List && data.isNotEmpty) {
          final slotResponse = data[0];
          final doctors = slotResponse['doctors'] as List?;
          
          if (doctors != null) {
            setState(() {
              _availableDoctors = List<Map<String, dynamic>>.from(
                doctors.map((item) => item is Map<String, dynamic> ? item : {})
              );
            });
          }
        }
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể tải danh sách bác sĩ',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      print('Error loading available doctors: $e');
      Get.snackbar(
        'Lỗi',
        'Không thể tải danh sách bác sĩ',
        snackPosition: SnackPosition.BOTTOM,
      );
    } finally {
      setState(() => _isLoading = false);
    }
  }

  bool _isTimeSlotValid(Map<String, dynamic> doctor) {
    final invalidTimes = (doctor['invalidTimes'] as List?)
        ?.map((t) => t.toString())
        .toList() ?? [];
    
    // Kiểm tra xem khung giờ đã chọn có trong invalidTimes không
    return !invalidTimes.any((invalidTime) {
      String invalidTimeFormatted = invalidTime.split(':').take(2).join(':');
      return invalidTimeFormatted == widget.timeSlot;
    });
  }

  void _onDoctorSelected(Map<String, dynamic> doctor) {
    final isValid = _isTimeSlotValid(doctor);
    final available = doctor['available'] ?? true;
    
    if (!available) {
      Get.snackbar(
        'Bác sĩ không có lịch',
        'Bác sĩ đang nghỉ phép trong ngày này',
        snackPosition: SnackPosition.BOTTOM,
        backgroundColor: Colors.orange,
        colorText: Colors.white,
      );
      return;
    }
    
    if (!isValid) {
      // Hiển thị dialog để chọn lại khung giờ
      _showInvalidTimeDialog(doctor);
      return;
    }
    
    // Khung giờ hợp lệ, tiếp tục đặt lịch
    _proceedToConfirmation(doctor);
  }

  void _showInvalidTimeDialog(Map<String, dynamic> doctor) {
    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
        ),
        title: Row(
          children: [
            Icon(
              Icons.warning_amber_rounded,
              color: AppColors.warning,
              size: 28,
            ),
            const SizedBox(width: 12),
            const Expanded(
              child: Text(
                'Khung giờ không khả dụng',
                style: TextStyle(
                  fontSize: 18,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ],
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              'Khung giờ ${widget.timeSlot} đã được đặt hết cho bác sĩ ${doctor['fullName']}.',
              style: TextStyle(
                fontSize: 14,
                color: AppColors.grey,
                height: 1.5,
              ),
            ),
            const SizedBox(height: 12),
            Text(
              'Vui lòng quay lại và chọn khung giờ khác.',
              style: TextStyle(
                fontSize: 14,
                color: AppColors.grey,
                height: 1.5,
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text(
              'Chọn bác sĩ khác',
              style: TextStyle(
                color: AppColors.grey,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
          ElevatedButton(
            onPressed: () {
              Navigator.pop(context); // Close dialog
              Navigator.pop(context); // Go back to time selection
            },
            style: ElevatedButton.styleFrom(
              backgroundColor: AppColors.primary,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(8),
              ),
            ),
            child: const Text(
              'Chọn lại giờ',
              style: TextStyle(
                color: Colors.white,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
  }

  void _proceedToConfirmation(Map<String, dynamic> doctor) {
    final timeSlotParts = widget.timeSlot.split(':');
    final hour = int.parse(timeSlotParts[0]);
    final minute = int.parse(timeSlotParts[1]);
    final endMinute = minute + 30;
    final endHour = endMinute >= 60 ? hour + 1 : hour;
    final endMin = endMinute >= 60 ? endMinute - 60 : endMinute;
    final endTime = '${endHour.toString().padLeft(2, '0')}:${endMin.toString().padLeft(2, '0')}';
    final timeDisplay = '${widget.timeSlot} - $endTime';
    
    String shiftName = '';
    switch (widget.shift.toUpperCase()) {
      case 'SANG':
        shiftName = 'Buổi sáng';
        break;
      case 'CHIEU':
        shiftName = 'Buổi chiều';
        break;
      case 'TOI':
        shiftName = 'Buổi tối';
        break;
    }
    
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => AppointmentConfirmScreen(
          doctorId: doctor['id'],
          doctorName: doctor['fullName'] ?? '',
          departmentId: widget.departmentId,
          departmentName: widget.departmentName,
          date: DateFormat('dd/MM/yyyy').format(widget.date),
          time: timeDisplay,
          shift: shiftName,
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final shiftName = widget.shift == 'SANG' 
        ? 'Buổi sáng' 
        : widget.shift == 'CHIEU' 
          ? 'Buổi chiều' 
          : 'Buổi tối';
    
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
          'Chọn bác sĩ',
          style: TextStyle(
            color: AppColors.black,
            fontSize: 20,
            fontWeight: FontWeight.w700,
          ),
        ),
        centerTitle: true,
      ),
      body: Column(
        children: [
          // Booking info summary
          Container(
            color: Colors.white,
            padding: const EdgeInsets.all(16),
            child: Column(
              children: [
                _buildInfoRow(
                  Icons.medical_services,
                  'Chuyên khoa',
                  widget.departmentName,
                ),
                const SizedBox(height: 12),
                _buildInfoRow(
                  Icons.calendar_today,
                  'Ngày khám',
                  DateFormat('dd/MM/yyyy').format(widget.date),
                ),
                const SizedBox(height: 12),
                _buildInfoRow(
                  Icons.access_time,
                  'Thời gian',
                  '$shiftName - ${widget.timeSlot}',
                ),
              ],
            ),
          ),
          
          const Divider(height: 1),
          
          // Info message
          Container(
            color: AppColors.primary.withOpacity(0.05),
            padding: const EdgeInsets.all(12),
            child: Row(
              children: [
                Icon(
                  Icons.info_outline,
                  color: AppColors.primary,
                  size: 20,
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                    'Chọn bác sĩ bạn muốn khám. Nếu khung giờ đã đầy, bạn sẽ cần chọn lại.',
                    style: TextStyle(
                      fontSize: 12,
                      color: AppColors.grey,
                    ),
                  ),
                ),
              ],
            ),
          ),
          
          // Doctor list
          Expanded(
            child: _isLoading
              ? const Center(
                  child: CircularProgressIndicator(
                    valueColor: AlwaysStoppedAnimation<Color>(AppColors.primary),
                  ),
                )
              : _availableDoctors.isEmpty
                ? Center(
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Icon(
                          Icons.person_off,
                          size: 64,
                          color: AppColors.grey.withOpacity(0.5),
                        ),
                        const SizedBox(height: 16),
                        Text(
                          'Không có bác sĩ nào trong ca này',
                          style: TextStyle(
                            fontSize: 16,
                            color: AppColors.grey,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                        const SizedBox(height: 8),
                        Text(
                          'Vui lòng chọn thời gian khác',
                          style: TextStyle(
                            fontSize: 14,
                            color: AppColors.grey,
                          ),
                        ),
                      ],
                    ),
                  )
                : RefreshIndicator(
                    onRefresh: _loadAvailableDoctors,
                    child: ListView.separated(
                      padding: const EdgeInsets.all(16),
                      itemCount: _availableDoctors.length,
                      separatorBuilder: (context, index) => const SizedBox(height: 12),
                      itemBuilder: (context, index) {
                        final doctor = _availableDoctors[index];
                        return _buildDoctorCard(doctor);
                      },
                    ),
                  ),
          ),
        ],
      ),
    );
  }

  Widget _buildInfoRow(IconData icon, String label, String value) {
    return Row(
      children: [
        Container(
          width: 40,
          height: 40,
          decoration: BoxDecoration(
            color: AppColors.primary.withOpacity(0.1),
            borderRadius: BorderRadius.circular(8),
          ),
          child: Icon(
            icon,
            size: 20,
            color: AppColors.primary,
          ),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                label,
                style: TextStyle(
                  fontSize: 12,
                  color: AppColors.grey,
                ),
              ),
              const SizedBox(height: 2),
              Text(
                value,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: AppColors.black,
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildDoctorCard(Map<String, dynamic> doctor) {
    final fullName = doctor['fullName'] ?? 'Chưa có tên';
    final position = doctor['position'] ?? 'Bác sĩ';
    final available = doctor['available'] ?? true;
    final isTimeSlotValid = _isTimeSlotValid(doctor);
    final roomName = doctor['roomName'] ?? 'Chưa xác định';
    
    // Kiểm tra trạng thái
    bool canSelect = available && isTimeSlotValid;
    String statusText = '';
    Color statusColor = AppColors.success;
    
    if (!available) {
      statusText = 'Nghỉ phép';
      statusColor = AppColors.grey;
    } else if (!isTimeSlotValid) {
      statusText = 'Khung giờ đã đầy';
      statusColor = AppColors.warning;
    } else {
      statusText = 'Còn chỗ';
      statusColor = AppColors.success;
    }
    
    return GestureDetector(
      onTap: () => _onDoctorSelected(doctor),
      child: Container(
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(12),
          border: Border.all(
            color: canSelect 
              ? AppColors.primary.withOpacity(0.3)
              : AppColors.grey.withOpacity(0.2),
            width: canSelect ? 1.5 : 1,
          ),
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
          child: Column(
            children: [
              Row(
                children: [
                  // Avatar
                  Container(
                    width: 64,
                    height: 64,
                    decoration: BoxDecoration(
                      color: AppColors.primary.withOpacity(0.1),
                      shape: BoxShape.circle,
                    ),
                    child: doctor['profileImage'] != null && doctor['profileImage'].toString().isNotEmpty
                      ? ClipOval(
                          child: Image.network(
                            doctor['profileImage'],
                            width: 64,
                            height: 64,
                            fit: BoxFit.cover,
                            errorBuilder: (context, error, stackTrace) {
                              return Icon(
                                Icons.person,
                                size: 32,
                                color: AppColors.primary,
                              );
                            },
                          ),
                        )
                      : Icon(
                          Icons.person,
                          size: 32,
                          color: AppColors.primary,
                        ),
                  ),
                  
                  const SizedBox(width: 16),
                  
                  // Info
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          position,
                          style: TextStyle(
                            fontSize: 12,
                            color: AppColors.primary,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                        const SizedBox(height: 4),
                        Text(
                          fullName,
                          style: const TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w700,
                            color: AppColors.black,
                          ),
                        ),
                        const SizedBox(height: 4),
                        Row(
                          children: [
                            Icon(
                              Icons.room,
                              size: 14,
                              color: AppColors.grey,
                            ),
                            const SizedBox(width: 4),
                            Text(
                              'Phòng: $roomName',
                              style: TextStyle(
                                fontSize: 14,
                                color: AppColors.grey,
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 4),
                        Text(
                          'Phí khám: ${NumberFormat('#,###', 'vi_VN').format(doctor['examinationFee'] ?? 0)}đ',
                          style: const TextStyle(fontSize: 14, color: AppColors.success, fontWeight: FontWeight.w600),
                        ),
                      ],
                    ),
                  ),
                  
                  const SizedBox(width: 8),
                  
                  // Status badge
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                    decoration: BoxDecoration(
                      color: statusColor.withOpacity(0.1),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Text(
                      statusText,
                      style: TextStyle(
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                        color: statusColor,
                      ),
                    ),
                  ),
                ],
              ),
              
              // Warning message if time slot not valid
              if (!isTimeSlotValid && available) ...[
                const SizedBox(height: 12),
                Container(
                  padding: const EdgeInsets.all(10),
                  decoration: BoxDecoration(
                    color: AppColors.warning.withOpacity(0.1),
                    borderRadius: BorderRadius.circular(8),
                  ),
                  child: Row(
                    children: [
                      Icon(
                        Icons.info_outline,
                        size: 16,
                        color: AppColors.warning,
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          'Khung giờ ${widget.timeSlot} đã đầy. Bạn có thể chọn lại khung giờ khác.',
                          style: TextStyle(
                            fontSize: 11,
                            color: AppColors.grey,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
