import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import '../../services/schedule_service.dart';
import 'appointment_confirm_screen.dart';

class TimeSlotSelectionScreen extends StatefulWidget {
  final int doctorId;
  final String doctorName;
  final int departmentId;
  final String departmentName;
  
  const TimeSlotSelectionScreen({
    super.key,
    required this.doctorId,
    required this.doctorName,
    required this.departmentId,
    required this.departmentName,
  });

  @override
  State<TimeSlotSelectionScreen> createState() => _TimeSlotSelectionScreenState();
}

class _TimeSlotSelectionScreenState extends State<TimeSlotSelectionScreen> {
  DateTime _selectedDate = DateTime.now();
  List<Map<String, dynamic>> _availableSlots = [];
  bool _isLoading = false;
  String? _selectedTimeSlot;
  String? _selectedShift;

  @override
  void initState() {
    super.initState();
    _loadTimeSlots();
  }

  Future<void> _loadTimeSlots() async {
    setState(() => _isLoading = true);
    
    try {
      final dateStr = DateFormat('yyyy-MM-dd').format(_selectedDate);
      
      // Gọi API với startDate = endDate = ngày được chọn và doctorId
      final result = await ScheduleService.getAvailableSchedules(
        startDate: dateStr,
        endDate: dateStr,
        doctorId: widget.doctorId,
      );
      
      if (result['success'] == true) {
        final data = result['data'];
        if (data is List && data.isNotEmpty) {
          final slotResponse = data[0]; // Lấy SlotResponse đầu tiên (vì chỉ query 1 ngày)
          final doctors = slotResponse['doctors'] as List?;
          
          if (doctors != null && doctors.isNotEmpty) {
            // Lấy thông tin bác sĩ (trong trường hợp này chỉ có 1 bác sĩ vì đã filter theo doctorId)
            final doctorData = doctors[0];
            final shift = doctorData['shift']?.toString() ?? '';
            final available = doctorData['available'] ?? true;
            final invalidTimes = (doctorData['invalidTimes'] as List?)
                ?.map((t) => t.toString())
                .toList() ?? [];
            
            // Tạo danh sách time slots dựa trên shift
            final timeSlots = _generateTimeSlotsForShift(shift, invalidTimes, available);
            
            setState(() {
              _availableSlots = timeSlots;
            });
          } else {
            setState(() {
              _availableSlots = [];
            });
          }
        } else {
          setState(() {
            _availableSlots = [];
          });
        }
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể tải lịch khám',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      print('Error loading time slots: $e');
      Get.snackbar(
        'Lỗi',
        'Không thể tải lịch khám',
        snackPosition: SnackPosition.BOTTOM,
      );
    } finally {
      setState(() => _isLoading = false);
    }
  }

  // Tạo danh sách khung giờ dựa trên shift và invalidTimes
  List<Map<String, dynamic>> _generateTimeSlotsForShift(String shift, List<String> invalidTimes, bool available) {
    List<Map<String, dynamic>> slots = [];
    
    // Nếu bác sĩ không available (nghỉ phép), disable toàn bộ ca
    if (!available) {
      return slots;
    }
    
    List<String> timeSlots = [];
    String shiftName = '';
    
    switch (shift.toUpperCase()) {
      case 'SANG':
        shiftName = 'Buổi sáng';
        // Ca sáng: 7:00 - 12:00 (mỗi slot 30 phút)
        timeSlots = [
          '07:00', '07:30', '08:00', '08:30', '09:00', '09:30',
          '10:00', '10:30', '11:00', '11:30'
        ];
        break;
      case 'CHIEU':
        shiftName = 'Buổi chiều';
        // Ca chiều: 12:00 - 17:00
        timeSlots = [
          '12:00', '12:30', '13:00', '13:30', '14:00', '14:30',
          '15:00', '15:30', '16:00', '16:30'
        ];
        break;
      case 'TOI':
        shiftName = 'Buổi tối';
        // Ca tối: 17:00 - 22:00
        timeSlots = [
          '17:00', '17:30', '18:00', '18:30', '19:00', '19:30',
          '20:00', '20:30', '21:00', '21:30'
        ];
        break;
      default:
        return slots;
    }
    
    for (var timeSlot in timeSlots) {
      // Kiểm tra xem khung giờ có trong invalidTimes không
      // InvalidTimes trả về format HH:mm:ss (VD: 09:00:00)
      // Cần so sánh với timeSlot format HH:mm (VD: 09:00)
      bool isInvalid = invalidTimes.any((invalidTime) {
        // Lấy HH:mm từ HH:mm:ss
        String invalidTimeFormatted = invalidTime.split(':').take(2).join(':');
        return invalidTimeFormatted == timeSlot;
      });
      
      // Tính end time (thêm 30 phút)
      final parts = timeSlot.split(':');
      final hour = int.parse(parts[0]);
      final minute = int.parse(parts[1]);
      final endMinute = minute + 30;
      final endHour = endMinute >= 60 ? hour + 1 : hour;
      final endMin = endMinute >= 60 ? endMinute - 60 : endMinute;
      final endTime = '${endHour.toString().padLeft(2, '0')}:${endMin.toString().padLeft(2, '0')}';
      
      slots.add({
        'time': timeSlot,
        'endTime': endTime,
        'displayTime': '$timeSlot - $endTime',
        'available': !isInvalid,
        'shift': shift,
        'shiftName': shiftName,
      });
    }
    
    return slots;
  }

  void _onTimeSlotSelected(Map<String, dynamic> slot) {
    if (!slot['available']) {
      return;
    }
    
    setState(() {
      _selectedTimeSlot = slot['displayTime'];
      _selectedShift = slot['shiftName'];
    });
  }

  void _confirmBooking() {
    if (_selectedTimeSlot == null) {
      Get.snackbar(
        'Chưa chọn giờ',
        'Vui lòng chọn khung giờ khám',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }
    
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => AppointmentConfirmScreen(
          doctorId: widget.doctorId,
          doctorName: widget.doctorName,
          departmentId: widget.departmentId,
          departmentName: widget.departmentName,
          date: DateFormat('dd/MM/yyyy').format(_selectedDate),
          time: _selectedTimeSlot!,
          shift: _selectedShift ?? '',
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
          'Chọn thời gian khám',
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
                      setState(() {
                        _selectedDate = date;
                        _selectedTimeSlot = null;
                        _selectedShift = null;
                      });
                      _loadTimeSlots();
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
          
          // Time slots list
          Expanded(
            child: Container(
              color: Colors.white,
              child: _isLoading
                ? const Center(
                    child: CircularProgressIndicator(
                      valueColor: AlwaysStoppedAnimation<Color>(AppColors.primary),
                    ),
                  )
                : _availableSlots.isEmpty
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
                            'Bác sĩ không có lịch làm việc',
                            style: TextStyle(
                              fontSize: 16,
                              color: AppColors.grey,
                              fontWeight: FontWeight.w600,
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
                  : ListView(
                      padding: const EdgeInsets.all(16),
                      children: [
                        Text(
                          _availableSlots.isNotEmpty ? _availableSlots[0]['shiftName'] : '',
                          style: const TextStyle(
                            fontSize: 18,
                            fontWeight: FontWeight.w700,
                            color: AppColors.black,
                          ),
                        ),
                        const SizedBox(height: 12),
                        GridView.builder(
                          shrinkWrap: true,
                          physics: const NeverScrollableScrollPhysics(),
                          gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                            crossAxisCount: 3,
                            crossAxisSpacing: 12,
                            mainAxisSpacing: 12,
                            childAspectRatio: 2,
                          ),
                          itemCount: _availableSlots.length,
                          itemBuilder: (context, index) {
                            final slot = _availableSlots[index];
                            return _buildTimeSlotChip(slot);
                          },
                        ),
                        const SizedBox(height: 16),
                        // Legend
                        Row(
                          children: [
                            _buildLegendItem(Colors.white, 'Còn chỗ', AppColors.primary),
                            const SizedBox(width: 16),
                            _buildLegendItem(AppColors.lightGrey, 'Đã đầy', AppColors.grey),
                          ],
                        ),
                      ],
                    ),
            ),
          ),
        ],
      ),
      bottomNavigationBar: Container(
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: Colors.white,
          boxShadow: [
            BoxShadow(
              color: Colors.black.withOpacity(0.05),
              blurRadius: 10,
              offset: const Offset(0, -5),
            ),
          ],
        ),
        child: SafeArea(
          child: SizedBox(
            width: double.infinity,
            height: 50,
            child: ElevatedButton(
              onPressed: _selectedTimeSlot != null ? _confirmBooking : null,
              style: ElevatedButton.styleFrom(
                backgroundColor: AppColors.primary,
                disabledBackgroundColor: AppColors.grey,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
              child: Text(
                _selectedTimeSlot != null 
                  ? 'Tiếp tục với $_selectedTimeSlot'
                  : 'Chọn khung giờ',
                style: const TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                  color: Colors.white,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildTimeSlotChip(Map<String, dynamic> slot) {
    final isSelected = _selectedTimeSlot == slot['displayTime'];
    final isAvailable = slot['available'];
    
    return GestureDetector(
      onTap: () => _onTimeSlotSelected(slot),
      child: Container(
        decoration: BoxDecoration(
          color: !isAvailable 
            ? AppColors.lightGrey 
            : isSelected 
              ? AppColors.primary
              : Colors.white,
          borderRadius: BorderRadius.circular(8),
          border: Border.all(
            color: !isAvailable 
              ? AppColors.grey.withOpacity(0.2)
              : isSelected 
                ? AppColors.primary
                : AppColors.grey.withOpacity(0.3),
            width: isSelected ? 2 : 1,
          ),
        ),
        child: Center(
          child: Text(
            slot['time'],
            style: TextStyle(
              fontSize: 14,
              fontWeight: isSelected ? FontWeight.w700 : FontWeight.w600,
              color: !isAvailable 
                ? AppColors.grey
                : isSelected 
                  ? Colors.white
                  : AppColors.black,
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildLegendItem(Color color, String label, Color borderColor) {
    return Row(
      children: [
        Container(
          width: 16,
          height: 16,
          decoration: BoxDecoration(
            color: color,
            borderRadius: BorderRadius.circular(4),
            border: Border.all(color: borderColor.withOpacity(0.3)),
          ),
        ),
        const SizedBox(width: 6),
        Text(
          label,
          style: TextStyle(
            fontSize: 12,
            color: AppColors.grey,
          ),
        ),
      ],
    );
  }
}
