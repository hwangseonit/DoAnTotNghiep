import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import '../../services/schedule_service.dart';
import 'appointment_confirm_screen.dart';

class ScheduleSelectionScreen extends StatefulWidget {
  final int doctorId;
  final String doctorName;
  final String departmentName;

  const ScheduleSelectionScreen({
    super.key,
    required this.doctorId,
    required this.doctorName,
    required this.departmentName,
  });

  @override
  State<ScheduleSelectionScreen> createState() => _ScheduleSelectionScreenState();
}

class _ScheduleSelectionScreenState extends State<ScheduleSelectionScreen> {
  DateTime _selectedDate = DateTime.now();
  List<Map<String, dynamic>> _schedules = [];
  bool _isLoading = false;

  @override
  void initState() {
    super.initState();
    _loadSchedules();
  }

  Future<void> _loadSchedules() async {
    setState(() => _isLoading = true);
    
    try {
      // Get schedules for selected week
      final startDate = _selectedDate;
      final endDate = _selectedDate.add(const Duration(days: 6));
      
      final result = await ScheduleService.getAvailableSchedules(
        startDate: DateFormat('yyyy-MM-dd').format(startDate),
        endDate: DateFormat('yyyy-MM-dd').format(endDate),
        doctorId: widget.doctorId,
      );
      
      if (result['success'] == true) {
        final data = result['data'];
        if (data is List) {
          _schedules = List<Map<String, dynamic>>.from(
            data.map((item) => item is Map<String, dynamic> ? item : {})
          );
        }
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể tải lịch khám',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      print('Error loading schedules: $e');
      Get.snackbar(
        'Lỗi',
        'Không thể tải lịch khám',
        snackPosition: SnackPosition.BOTTOM,
      );
    } finally {
      setState(() => _isLoading = false);
    }
  }

  List<Map<String, dynamic>> get _schedulesForSelectedDate {
    final selectedDateStr = DateFormat('yyyy-MM-dd').format(_selectedDate);
    return _schedules.where((schedule) {
      final scheduleDate = schedule['date']?.toString() ?? '';
      return scheduleDate == selectedDateStr;
    }).toList();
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
          'Chọn lịch khám',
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
          // Doctor info
          Container(
            color: Colors.white,
            padding: const EdgeInsets.all(16),
            child: Row(
              children: [
                Container(
                  width: 50,
                  height: 50,
                  decoration: BoxDecoration(
                    color: AppColors.primary.withOpacity(0.1),
                    shape: BoxShape.circle,
                  ),
                  child: Icon(
                    Icons.person,
                    color: AppColors.primary,
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        widget.doctorName,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w700,
                          color: AppColors.black,
                        ),
                      ),
                      Text(
                        widget.departmentName,
                        style: TextStyle(
                          fontSize: 14,
                          color: AppColors.grey,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
          
          const Divider(height: 1),
          
          // Date selection
          Container(
            color: Colors.white,
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                  'Chọn ngày khám',
                  style: TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w700,
                    color: AppColors.black,
                  ),
                ),
                const SizedBox(height: 12),
                GestureDetector(
                  onTap: () async {
                    final date = await showDatePicker(
                      context: context,
                      initialDate: _selectedDate,
                      firstDate: DateTime.now(),
                      lastDate: DateTime.now().add(const Duration(days: 30)),
                      builder: (context, child) {
                        return Theme(
                          data: Theme.of(context).copyWith(
                            colorScheme: const ColorScheme.light(
                              primary: AppColors.primary,
                              onPrimary: Colors.white,
                              onSurface: AppColors.black,
                            ),
                          ),
                          child: child!,
                        );
                      },
                    );
                    if (date != null) {
                      setState(() => _selectedDate = date);
                      _loadSchedules();
                    }
                  },
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
                    decoration: BoxDecoration(
                      color: AppColors.lightGrey,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Row(
                      children: [
                        Icon(
                          Icons.calendar_today,
                          size: 20,
                          color: AppColors.primary,
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Text(
                            DateFormat('EEEE, dd/MM/yyyy', 'vi').format(_selectedDate),
                            style: const TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w600,
                              color: AppColors.black,
                            ),
                          ),
                        ),
                        Icon(
                          Icons.arrow_drop_down,
                          color: AppColors.grey,
                        ),
                      ],
                    ),
                  ),
                ),
              ],
            ),
          ),
          
          const SizedBox(height: 8),
          
          // Schedule list
          Expanded(
            child: _isLoading
              ? const Center(
                  child: CircularProgressIndicator(
                    valueColor: AlwaysStoppedAnimation<Color>(AppColors.primary),
                  ),
                )
              : _schedulesForSelectedDate.isEmpty
                ? Center(
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Icon(
                          Icons.event_busy,
                          size: 64,
                          color: AppColors.grey.withOpacity(0.5),
                        ),
                        const SizedBox(height: 16),
                        Text(
                          'Không có lịch trống',
                          style: TextStyle(
                            fontSize: 16,
                            color: AppColors.grey,
                          ),
                        ),
                        const SizedBox(height: 8),
                        Text(
                          'Vui lòng chọn ngày khác',
                          style: TextStyle(
                            fontSize: 14,
                            color: AppColors.grey,
                          ),
                        ),
                      ],
                    ),
                  )
                : Container(
                    color: Colors.white,
                    child: ListView.separated(
                      padding: const EdgeInsets.all(16),
                      itemCount: _schedulesForSelectedDate.length,
                      separatorBuilder: (context, index) => const SizedBox(height: 12),
                      itemBuilder: (context, index) {
                        final schedule = _schedulesForSelectedDate[index];
                        return _buildScheduleCard(schedule);
                      },
                    ),
                  ),
          ),
        ],
      ),
    );
  }

  Widget _buildScheduleCard(Map<String, dynamic> schedule) {
    final shift = schedule['shift']?.toString() ?? '';
    final startTime = schedule['startTime']?.toString() ?? '';
    final endTime = schedule['endTime']?.toString() ?? '';
    final isAvailable = schedule['status']?.toString().toUpperCase() != 'UNAVAILABLE';
    
    String shiftText = '';
    Color shiftColor = AppColors.primary;
    
    switch (shift.toUpperCase()) {
      case 'SANG':
        shiftText = 'Buổi sáng';
        shiftColor = const Color(0xFFFF9800);
        break;
      case 'CHIEU':
        shiftText = 'Buổi chiều';
        shiftColor = const Color(0xFF2196F3);
        break;
      case 'TOI':
        shiftText = 'Buổi tối';
        shiftColor = const Color(0xFF9C27B0);
        break;
      default:
        shiftText = shift;
    }
    
    return GestureDetector(
      onTap: isAvailable ? () {
        Navigator.push(
          context,
          MaterialPageRoute(
            builder: (context) => AppointmentConfirmScreen(
              doctorId: widget.doctorId,
              doctorName: widget.doctorName,
              departmentName: widget.departmentName,
              date: DateFormat('dd/MM/yyyy').format(_selectedDate),
              shift: shiftText,
              time: '$startTime - $endTime',
            ),
          ),
        );
      } : null,
      child: Container(
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: isAvailable ? Colors.white : AppColors.lightGrey,
          borderRadius: BorderRadius.circular(12),
          border: Border.all(
            color: isAvailable 
              ? shiftColor.withOpacity(0.3) 
              : AppColors.grey.withOpacity(0.2),
            width: 2,
          ),
        ),
        child: Row(
          children: [
            // Time icon
            Container(
              width: 48,
              height: 48,
              decoration: BoxDecoration(
                color: isAvailable 
                  ? shiftColor.withOpacity(0.1) 
                  : AppColors.grey.withOpacity(0.1),
                borderRadius: BorderRadius.circular(12),
              ),
              child: Icon(
                Icons.access_time,
                color: isAvailable ? shiftColor : AppColors.grey,
              ),
            ),
            
            const SizedBox(width: 16),
            
            // Time info
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    shiftText,
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w700,
                      color: isAvailable ? AppColors.black : AppColors.grey,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    '$startTime - $endTime',
                    style: TextStyle(
                      fontSize: 14,
                      color: AppColors.grey,
                    ),
                  ),
                ],
              ),
            ),
            
            // Status
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
              decoration: BoxDecoration(
                color: isAvailable 
                  ? AppColors.success.withOpacity(0.1) 
                  : AppColors.error.withOpacity(0.1),
                borderRadius: BorderRadius.circular(20),
              ),
              child: Text(
                isAvailable ? 'Còn chỗ' : 'Hết chỗ',
                style: TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                  color: isAvailable ? AppColors.success : AppColors.error,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

