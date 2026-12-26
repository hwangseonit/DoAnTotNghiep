import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import 'available_doctor_list_screen.dart';

class DateTimeSelectionScreen extends StatefulWidget {
  final int departmentId;
  final String departmentName;
  
  const DateTimeSelectionScreen({
    super.key,
    required this.departmentId,
    required this.departmentName,
  });

  @override
  State<DateTimeSelectionScreen> createState() => _DateTimeSelectionScreenState();
}

class _DateTimeSelectionScreenState extends State<DateTimeSelectionScreen> {
  DateTime _selectedDate = DateTime.now();
  String? _selectedShift;
  String? _selectedTimeSlot;

  final List<Map<String, dynamic>> _shifts = [
    {
      'value': 'SANG',
      'label': 'Buổi sáng',
      'time': '07:00 - 11:30',
      'icon': Icons.wb_sunny,
      'color': Color(0xFFFF9800),
    },
    {
      'value': 'CHIEU',
      'label': 'Buổi chiều',
      'time': '12:00 - 16:30',
      'icon': Icons.wb_sunny_outlined,
      'color': Color(0xFF2196F3),
    },
    {
      'value': 'TOI',
      'label': 'Buổi tối',
      'time': '17:00 - 21:30',
      'icon': Icons.nightlight_round,
      'color': Color(0xFF9C27B0),
    },
  ];

  List<Map<String, dynamic>> _getTimeSlotsForShift(String shift) {
    List<Map<String, dynamic>> slots = [];
    List<String> times = [];
    
    switch (shift.toUpperCase()) {
      case 'SANG':
        times = [
          '07:00', '07:30', '08:00', '08:30', '09:00', '09:30',
          '10:00', '10:30', '11:00', '11:30'
        ];
        break;
      case 'CHIEU':
        times = [
          '12:00', '12:30', '13:00', '13:30', '14:00', '14:30',
          '15:00', '15:30', '16:00', '16:30'
        ];
        break;
      case 'TOI':
        times = [
          '17:00', '17:30', '18:00', '18:30', '19:00', '19:30',
          '20:00', '20:30', '21:00', '21:30'
        ];
        break;
    }
    
    for (var time in times) {
      final parts = time.split(':');
      final hour = int.parse(parts[0]);
      final minute = int.parse(parts[1]);
      final endMinute = minute + 30;
      final endHour = endMinute >= 60 ? hour + 1 : hour;
      final endMin = endMinute >= 60 ? endMinute - 60 : endMinute;
      final endTime = '${endHour.toString().padLeft(2, '0')}:${endMin.toString().padLeft(2, '0')}';
      
      slots.add({
        'time': time,
        'endTime': endTime,
        'displayTime': '$time - $endTime',
      });
    }
    
    return slots;
  }

  void _onContinue() {
    if (_selectedDate == null) {
      Get.snackbar(
        'Chưa chọn ngày',
        'Vui lòng chọn ngày khám',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }
    
    if (_selectedShift == null) {
      Get.snackbar(
        'Chưa chọn ca',
        'Vui lòng chọn ca khám',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }
    
    if (_selectedTimeSlot == null) {
      Get.snackbar(
        'Chưa chọn giờ',
        'Vui lòng chọn khung giờ khám',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }
    
    // Chuyển sang màn hình chọn bác sĩ
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => AvailableDoctorListScreen(
          departmentId: widget.departmentId,
          departmentName: widget.departmentName,
          date: _selectedDate,
          shift: _selectedShift!,
          timeSlot: _selectedTimeSlot!,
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
        title: Column(
          children: [
            const Text(
              'Chọn thời gian khám',
              style: TextStyle(
                color: AppColors.black,
                fontSize: 20,
                fontWeight: FontWeight.w700,
              ),
            ),
            Text(
              widget.departmentName,
              style: TextStyle(
                color: AppColors.grey,
                fontSize: 12,
                fontWeight: FontWeight.w500,
              ),
            ),
          ],
        ),
        centerTitle: true,
      ),
      body: SingleChildScrollView(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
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
                      fontSize: 18,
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
                          // Reset selections when date changes
                          _selectedShift = null;
                          _selectedTimeSlot = null;
                        });
                      }
                    },
                    child: Container(
                      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
                      decoration: BoxDecoration(
                        color: AppColors.lightGrey,
                        borderRadius: BorderRadius.circular(12),
                        border: Border.all(
                          color: AppColors.primary.withOpacity(0.3),
                          width: 2,
                        ),
                      ),
                      child: Row(
                        children: [
                          Icon(
                            Icons.calendar_today,
                            size: 24,
                            color: AppColors.primary,
                          ),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  'Ngày khám',
                                  style: TextStyle(
                                    fontSize: 12,
                                    color: AppColors.grey,
                                  ),
                                ),
                                const SizedBox(height: 2),
                                Text(
                                  DateFormat('EEEE, dd/MM/yyyy', 'vi').format(_selectedDate),
                                  style: const TextStyle(
                                    fontSize: 16,
                                    fontWeight: FontWeight.w600,
                                    color: AppColors.black,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          Icon(
                            Icons.arrow_drop_down,
                            color: AppColors.grey,
                            size: 28,
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
            
            const SizedBox(height: 8),
            
            // Shift selection
            Container(
              color: Colors.white,
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    'Chọn ca khám',
                    style: TextStyle(
                      fontSize: 18,
                      fontWeight: FontWeight.w700,
                      color: AppColors.black,
                    ),
                  ),
                  const SizedBox(height: 12),
                  ..._shifts.map((shift) => Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: _buildShiftCard(shift),
                  )),
                ],
              ),
            ),
            
            const SizedBox(height: 8),
            
            // Time slot selection
            if (_selectedShift != null)
              Container(
                color: Colors.white,
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Chọn khung giờ',
                      style: TextStyle(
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
                      itemCount: _getTimeSlotsForShift(_selectedShift!).length,
                      itemBuilder: (context, index) {
                        final slot = _getTimeSlotsForShift(_selectedShift!)[index];
                        return _buildTimeSlotChip(slot);
                      },
                    ),
                  ],
                ),
              ),
            
            const SizedBox(height: 80),
          ],
        ),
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
              onPressed: _selectedDate != null && _selectedShift != null && _selectedTimeSlot != null
                ? _onContinue
                : null,
              style: ElevatedButton.styleFrom(
                backgroundColor: AppColors.primary,
                disabledBackgroundColor: AppColors.grey,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
              child: const Text(
                'Tiếp tục',
                style: TextStyle(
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

  Widget _buildShiftCard(Map<String, dynamic> shift) {
    final isSelected = _selectedShift == shift['value'];
    final color = shift['color'] as Color;
    
    return GestureDetector(
      onTap: () {
        setState(() {
          _selectedShift = shift['value'];
          _selectedTimeSlot = null; // Reset time slot when shift changes
        });
      },
      child: Container(
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: isSelected ? color.withOpacity(0.1) : Colors.white,
          borderRadius: BorderRadius.circular(12),
          border: Border.all(
            color: isSelected ? color : AppColors.grey.withOpacity(0.3),
            width: isSelected ? 2 : 1,
          ),
        ),
        child: Row(
          children: [
            Container(
              width: 48,
              height: 48,
              decoration: BoxDecoration(
                color: color.withOpacity(0.1),
                borderRadius: BorderRadius.circular(12),
              ),
              child: Icon(
                shift['icon'],
                color: color,
                size: 24,
              ),
            ),
            const SizedBox(width: 16),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    shift['label'],
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w700,
                      color: isSelected ? color : AppColors.black,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    shift['time'],
                    style: TextStyle(
                      fontSize: 14,
                      color: AppColors.grey,
                    ),
                  ),
                ],
              ),
            ),
            if (isSelected)
              Container(
                width: 24,
                height: 24,
                decoration: BoxDecoration(
                  color: color,
                  shape: BoxShape.circle,
                ),
                child: const Icon(
                  Icons.check,
                  color: Colors.white,
                  size: 16,
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _buildTimeSlotChip(Map<String, dynamic> slot) {
    final isSelected = _selectedTimeSlot == slot['time'];
    
    return GestureDetector(
      onTap: () {
        setState(() {
          _selectedTimeSlot = slot['time'];
        });
      },
      child: Container(
        decoration: BoxDecoration(
          color: isSelected ? AppColors.primary : Colors.white,
          borderRadius: BorderRadius.circular(8),
          border: Border.all(
            color: isSelected 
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
              color: isSelected ? Colors.white : AppColors.black,
            ),
          ),
        ),
      ),
    );
  }
}
