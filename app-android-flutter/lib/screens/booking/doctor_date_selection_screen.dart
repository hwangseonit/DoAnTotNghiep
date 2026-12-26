import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import '../../services/schedule_service.dart';
import '../../widgets/custom_date_picker.dart';
import 'appointment_confirm_screen.dart';

// Enum for selection order
enum SelectionOrder { doctorFirst, dateFirst }

class DoctorDateSelectionScreen extends StatefulWidget {
  final int departmentId;
  final String departmentName;
  final int? patientId;
  final String? patientName;
  
  const DoctorDateSelectionScreen({
    super.key,
    required this.departmentId,
    required this.departmentName,
    this.patientId,
    this.patientName,
  });

  @override
  State<DoctorDateSelectionScreen> createState() => _DoctorDateSelectionScreenState();
}

class _DoctorDateSelectionScreenState extends State<DoctorDateSelectionScreen> {
  DateTime _selectedDate = DateTime.now();
  String? _selectedShift;
  bool _isLoading = false;
  List<Map<String, dynamic>> _availableDoctors = [];
  Map<String, dynamic>? _selectedDoctor;
  String? _selectedTimeSlot;
  
  // New state management for improved UX
  SelectionOrder _selectionOrder = SelectionOrder.doctorFirst;
  String? _selectedTimeSlotBeforeDoctor;
  bool _isTimeSlotValid = true;
  List<String> _availableTimeSlots = [];
  List<String> _invalidTimeSlots = [];

  final Map<String, String> _shiftNames = {
    'SANG': 'Buổi sáng (7:00 - 11:30)',
    'CHIEU': 'Buổi chiều (12:00 - 16:30)',
    'TOI': 'Buổi tối (17:00 - 21:30)',
  };

  @override
  void initState() {
    super.initState();
    _loadSchedules();
  }

  Future<void> _loadSchedules() async {
    setState(() => _isLoading = true);
    
    try {
      final dateStr = DateFormat('yyyy-MM-dd').format(_selectedDate);
      
      // Determine API call based on selection order
      Map<String, dynamic> result;
      if (_selectionOrder == SelectionOrder.doctorFirst && _selectedDoctor != null) {
        // Case 1: Doctor selected first - get available time slots for specific doctor
        result = await ScheduleService.getAvailableSchedules(
          startDate: dateStr,
          endDate: dateStr,
          doctorId: _selectedDoctor!['id'],
          shift: _selectedShift,
        );
      } else if (_selectionOrder == SelectionOrder.dateFirst && _selectedTimeSlot != null) {
        // Case 2: Date/time selected first - get available doctors for specific time
        result = await ScheduleService.getAvailableSchedules(
          startDate: dateStr,
          endDate: dateStr,
          departmentId: widget.departmentId,
          shift: _selectedShift,
        );
      } else {
        // Default: Get all available doctors for department and date
        result = await ScheduleService.getAvailableSchedules(
          startDate: dateStr,
          endDate: dateStr,
          departmentId: widget.departmentId,
          shift: _selectedShift,
        );
      }
      
      if (result['success'] == true) {
        final data = result['data'];
        if (data is List && data.isNotEmpty) {
          final slotResponse = data[0];
          final doctors = slotResponse['doctors'] as List?;
          final invalidTimes = slotResponse['invalidTimes'] as List?;
          final available = slotResponse['available'] as bool?;
          
          // Handle time validation
          if (_selectionOrder == SelectionOrder.doctorFirst && _selectedDoctor != null) {
            // Case 1: Doctor selected first - validate time slots
            _validateTimeSlotsForDoctor(invalidTimes, available);
          } else if (_selectionOrder == SelectionOrder.dateFirst && _selectedTimeSlot != null) {
            // Case 2: Date/time selected first - validate with selected doctor
            _validateTimeSlotWithDoctor(invalidTimes, available);
          }
          
          if (doctors != null) {
            setState(() {
              _availableDoctors = doctors.map((d) => d as Map<String, dynamic>).toList();
              // Reset selected doctor and time if shift changed
              if (_selectedDoctor != null) {
                final stillAvailable = _availableDoctors.any((d) => d['id'] == _selectedDoctor!['id']);
                if (!stillAvailable) {
                  _selectedDoctor = null;
                  _selectedTimeSlot = null;
                }
              }
            });
          } else {
            setState(() {
              _availableDoctors = [];
              _selectedDoctor = null;
              _selectedTimeSlot = null;
            });
          }
        } else {
          setState(() {
            _availableDoctors = [];
            _selectedDoctor = null;
            _selectedTimeSlot = null;
          });
        }
      } else {
        // Error handling: Show empty state
      }
    } catch (e) {
      print('Error loading schedules: $e');
      // Error handling: Show empty state
    } finally {
      setState(() => _isLoading = false);
    }
  }

  // New validation methods for improved UX
  void _validateTimeSlotsForDoctor(List<dynamic>? invalidTimes, bool? available) {
    if (available == false) {
      // Doctor not available for this shift
      setState(() {
        _isTimeSlotValid = false;
        _availableTimeSlots = [];
        _invalidTimeSlots = _generateTimeSlots(_selectedShift ?? 'SANG', invalidTimes);
      });
      
      // Visual feedback: Show empty time slots list
    } else {
      // Doctor available - show valid time slots
      setState(() {
        _isTimeSlotValid = true;
        _availableTimeSlots = _generateTimeSlots(_selectedShift ?? 'SANG', invalidTimes);
        _invalidTimeSlots = [];
      });
    }
  }

  void _validateTimeSlotWithDoctor(List<dynamic>? invalidTimes, bool? available) {
    if (_selectedTimeSlot != null) {
      final timeStr = _selectedTimeSlot!.split(' - ')[0];
      final isTimeInvalid = invalidTimes?.any((t) => t.toString().startsWith(timeStr)) ?? false;
      
      if (isTimeInvalid || available == false) {
        setState(() {
          _isTimeSlotValid = false;
          _selectedTimeSlot = null;
        });
        
        // Visual feedback: Reset time slot selection
      } else {
        setState(() {
          _isTimeSlotValid = true;
        });
      }
    }
  }

  List<String> _generateTimeSlots(String shift, List<dynamic>? invalidTimes) {
    final List<String> slots = [];
    final Set<String> invalidSet = (invalidTimes ?? [])
        .map((t) => t.toString().substring(0, 5)) // Get HH:mm from HH:mm:ss
        .toSet();
    
    int startHour, endHour;
    switch (shift) {
      case 'SANG':
        startHour = 7;
        endHour = 11;
        break;
      case 'CHIEU':
        startHour = 12;
        endHour = 16;
        break;
      case 'TOI':
        startHour = 17;
        endHour = 21;
        break;
      default:
        return slots;
    }
    
    for (int hour = startHour; hour <= endHour; hour++) {
      for (int minute = 0; minute < 60; minute += 30) {
        final timeStr = '${hour.toString().padLeft(2, '0')}:${minute.toString().padLeft(2, '0')}';
        if (!invalidSet.contains(timeStr)) {
          final endMinute = minute + 30;
          final endHourAdjusted = hour + (endMinute ~/ 60);
          final endMinuteAdjusted = endMinute % 60;
          slots.add('$timeStr - ${endHourAdjusted.toString().padLeft(2, '0')}:${endMinuteAdjusted.toString().padLeft(2, '0')}');
        }
      }
    }
    
    return slots;
  }

  void _onDateSelected(DateTime date) {
    if (date != _selectedDate) {
      setState(() {
        _selectedDate = date;
        _selectedShift = null;
        _selectedDoctor = null;
        _selectedTimeSlot = null;
      });
      _loadSchedules();
    }
  }

  // Enhanced selection methods with better UX
  void _onDoctorSelected(Map<String, dynamic> doctor) {
    setState(() {
      _selectedDoctor = doctor;
      _selectionOrder = SelectionOrder.doctorFirst;
      _selectedTimeSlot = null; // Reset time slot when doctor changes
    });
    
    // Visual feedback is handled by UI state changes
    
    // Only load schedules if no time slot is selected yet (doctor-first flow)
    if (_selectedTimeSlot == null) {
      _loadSchedules();
    }
    // If time slot is already selected, no need to reload - just validate locally
  }

  void _onTimeSlotSelected(String timeSlot) {
    setState(() {
      _selectedTimeSlot = timeSlot;
      _selectionOrder = SelectionOrder.dateFirst;
    });
    
    // Visual feedback is handled by UI state changes
    
    // Only load schedules if no doctor is selected yet (date-first flow)
    if (_selectedDoctor == null) {
      _loadSchedules();
    }
    // If doctor is already selected, no need to reload - just validate locally
  }

  void _onShiftSelected(String shift) {
    setState(() {
      _selectedShift = shift;
      _selectedTimeSlot = null; // Reset time slot when shift changes
    });
    
    // Visual feedback is handled by UI state changes
    
    _loadSchedules();
  }

  void _confirmBooking() {
    if (_selectedDoctor == null) {
      // Visual feedback: Highlight doctor selection
      return;
    }
    
    if (_selectedTimeSlot == null) {
      Get.snackbar(
        'Thông báo',
        'Vui lòng chọn giờ khám',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    final dateStr = DateFormat('dd/MM/yyyy').format(_selectedDate);

    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => AppointmentConfirmScreen(
          doctorId: _selectedDoctor!['id'],
          doctorName: _selectedDoctor!['fullName'] ?? _selectedDoctor!['position'] ?? '',
          departmentId: widget.departmentId,
          departmentName: widget.departmentName,
          date: dateStr,
          time: _selectedTimeSlot!,
          shift: _selectedShift ?? 'SANG',
          patientId: widget.patientId,
          patientName: widget.patientName,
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
              'Đặt lịch khám',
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
                fontSize: 14,
                fontWeight: FontWeight.w400,
              ),
            ),
            if (_selectionOrder == SelectionOrder.doctorFirst && _selectedDoctor != null)
              Text(
                'Bác sĩ: ${_selectedDoctor!['fullName'] ?? _selectedDoctor!['name'] ?? ''}',
                style: const TextStyle(
                  color: AppColors.primary,
                  fontSize: 12,
                  fontWeight: FontWeight.w500,
                ),
              ),
            if (_selectionOrder == SelectionOrder.dateFirst && _selectedTimeSlot != null)
              Text(
                'Khung giờ: $_selectedTimeSlot',
                style: const TextStyle(
                  color: AppColors.primary,
                  fontSize: 12,
                  fontWeight: FontWeight.w500,
                ),
              ),
          ],
        ),
        centerTitle: true,
      ),
      body: Column(
        children: [
          // Custom Date Picker
          Padding(
            padding: const EdgeInsets.all(16),
            child: CustomDatePicker(
              initialDate: _selectedDate,
              firstDate: DateTime.now(),
              lastDate: DateTime.now().add(const Duration(days: 90)),
              onDateSelected: _onDateSelected,
            ),
          ),

          // Shift selection
          Container(
            color: Colors.white,
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                  'Chọn ca khám',
                  style: TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w600,
                  ),
                ),
                const SizedBox(height: 12),
                Row(
                  children: _shiftNames.keys.map((shift) {
                    final isSelected = _selectedShift == shift;
                    return Expanded(
                      child: GestureDetector(
                        onTap: () => _onShiftSelected(shift),
                        child: Container(
                          margin: const EdgeInsets.only(right: 8),
                          padding: const EdgeInsets.symmetric(vertical: 12),
                          decoration: BoxDecoration(
                            color: isSelected ? AppColors.primary : AppColors.background,
                            borderRadius: BorderRadius.circular(12),
                            border: Border.all(
                              color: isSelected ? AppColors.primary : Colors.transparent,
                            ),
                          ),
                          child: Text(
                            shift == 'SANG' ? 'Sáng' : (shift == 'CHIEU' ? 'Chiều' : 'Tối'),
                            textAlign: TextAlign.center,
                            style: TextStyle(
                              fontSize: 14,
                              fontWeight: FontWeight.w600,
                              color: isSelected ? Colors.white : AppColors.black,
                            ),
                          ),
                        ),
                      ),
                    );
                  }).toList(),
                ),
              ],
            ),
          ),

          // Content
          Expanded(
            child: _isLoading
                ? const Center(child: CircularProgressIndicator())
                : _selectedShift == null
                    ? Center(
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            Icon(
                              Icons.access_time,
                              size: 80,
                              color: AppColors.grey.withOpacity(0.3),
                            ),
                            const SizedBox(height: 16),
                            Text(
                              'Vui lòng chọn ca khám',
                              style: TextStyle(
                                fontSize: 16,
                                color: AppColors.grey,
                              ),
                            ),
                          ],
                        ),
                      )
                    : _availableDoctors.isEmpty
                        ? Center(
                            child: Column(
                              mainAxisAlignment: MainAxisAlignment.center,
                              children: [
                                Icon(
                                  Icons.event_busy,
                                  size: 80,
                                  color: AppColors.grey.withOpacity(0.3),
                                ),
                                const SizedBox(height: 16),
                                Text(
                                  'Không có bác sĩ làm việc',
                                  style: TextStyle(
                                    fontSize: 16,
                                    color: AppColors.grey,
                                  ),
                                ),
                              ],
                            ),
                          )
                        : SingleChildScrollView(
                            padding: const EdgeInsets.all(16),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                // Doctors list
                                const Text(
                                  'Chọn bác sĩ',
                                  style: TextStyle(
                                    fontSize: 18,
                                    fontWeight: FontWeight.w700,
                                  ),
                                ),
                                const SizedBox(height: 12),
                                ..._availableDoctors.map((doctor) {
                                  final isSelected = _selectedDoctor?['id'] == doctor['id'];
                                  final available = doctor['available'] ?? true;
                                  
                                  return GestureDetector(
                                    onTap: available ? () => _onDoctorSelected(doctor) : null,
                                    child: Container(
                                      margin: const EdgeInsets.only(bottom: 12),
                                      padding: const EdgeInsets.all(16),
                                      decoration: BoxDecoration(
                                        color: Colors.white,
                                        borderRadius: BorderRadius.circular(12),
                                        border: Border.all(
                                          color: isSelected 
                                              ? AppColors.primary 
                                              : Colors.transparent,
                                          width: 2,
                                        ),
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
                                          CircleAvatar(
                                            radius: 30,
                                            backgroundColor: AppColors.primary.withOpacity(0.1),
                                            child: const Icon(
                                              Icons.person,
                                              color: AppColors.primary,
                                              size: 32,
                                            ),
                                          ),
                                          const SizedBox(width: 12),
                                          Expanded(
                                            child: Column(
                                              crossAxisAlignment: CrossAxisAlignment.start,
                                              children: [
                                                Text(
                                                  doctor['position'] ?? doctor['fullName'] ?? '',
                                                  style: TextStyle(
                                                    fontSize: 16,
                                                    fontWeight: FontWeight.w600,
                                                    color: isSelected 
                                                        ? AppColors.primary 
                                                        : AppColors.black,
                                                  ),
                                                ),
                                                if (doctor['roomName'] != null) ...[
                                                  const SizedBox(height: 4),
                                                  Text(
                                                    doctor['roomName'],
                                                    style: TextStyle(
                                                      fontSize: 14,
                                                      color: AppColors.grey,
                                                    ),
                                                  ),
                                                ],
                                                if (doctor['examinationFee'] != null) ...[
                                                  const SizedBox(height: 4),
                                                  Text(
                                                    NumberFormat.currency(
                                                      locale: 'vi_VN',
                                                      symbol: 'đ',
                                                      decimalDigits: 0,
                                                    ).format(doctor['examinationFee']),
                                                    style: const TextStyle(
                                                      fontSize: 14,
                                                      fontWeight: FontWeight.w600,
                                                      color: AppColors.primary,
                                                    ),
                                                  ),
                                                ],
                                              ],
                                            ),
                                          ),
                                          if (isSelected)
                                            Container(
                                              width: 24,
                                              height: 24,
                                              decoration: const BoxDecoration(
                                                shape: BoxShape.circle,
                                                color: AppColors.primary,
                                              ),
                                              child: const Icon(
                                                Icons.check,
                                                size: 16,
                                                color: Colors.white,
                                              ),
                                            ),
                                        ],
                                      ),
                                    ),
                                  );
                                }).toList(),

                                // Time slots
                                if (_selectedDoctor != null) ...[
                                  const SizedBox(height: 24),
                                  const Text(
                                    'Chọn giờ khám',
                                    style: TextStyle(
                                      fontSize: 18,
                                      fontWeight: FontWeight.w700,
                                    ),
                                  ),
                                  const SizedBox(height: 12),
                                  Builder(
                                    builder: (context) {
                                      final timeSlots = _generateTimeSlots(
                                        _selectedShift!,
                                        _selectedDoctor!['invalidTimes'],
                                      );
                                      
                                      if (timeSlots.isEmpty) {
                                        return Container(
                                          padding: const EdgeInsets.all(16),
                                          decoration: BoxDecoration(
                                            color: Colors.white,
                                            borderRadius: BorderRadius.circular(12),
                                          ),
                                          child: Text(
                                            'Không có giờ khám khả dụng',
                                            style: TextStyle(
                                              fontSize: 14,
                                              color: AppColors.grey,
                                            ),
                                          ),
                                        );
                                      }
                                      
                                      return Wrap(
                                        spacing: 8,
                                        runSpacing: 8,
                                        children: timeSlots.map((slot) {
                                          final isSelected = _selectedTimeSlot == slot;
                                          return GestureDetector(
                                            onTap: () => _onTimeSlotSelected(slot),
                                            child: Container(
                                              padding: const EdgeInsets.symmetric(
                                                horizontal: 16,
                                                vertical: 12,
                                              ),
                                              decoration: BoxDecoration(
                                                color: isSelected 
                                                    ? AppColors.primary 
                                                    : Colors.white,
                                                borderRadius: BorderRadius.circular(8),
                                                border: Border.all(
                                                  color: isSelected 
                                                      ? AppColors.primary 
                                                      : AppColors.grey.withOpacity(0.3),
                                                ),
                                              ),
                                              child: Text(
                                                slot,
                                                style: TextStyle(
                                                  fontSize: 14,
                                                  fontWeight: FontWeight.w600,
                                                  color: isSelected 
                                                      ? Colors.white 
                                                      : AppColors.black,
                                                ),
                                              ),
                                            ),
                                          );
                                        }).toList(),
                                      );
                                    },
                                  ),
                                ],
                              ],
                            ),
                          ),
          ),

          // Confirm button
          if (_selectedDoctor != null && _selectedTimeSlot != null)
            Container(
              color: Colors.white,
              padding: const EdgeInsets.all(16),
              child: SizedBox(
                width: double.infinity,
                child: ElevatedButton(
                  onPressed: _confirmBooking,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: AppColors.primary,
                    padding: const EdgeInsets.symmetric(vertical: 16),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(12),
                    ),
                  ),
                  child: const Text(
                    'Tiếp tục',
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w700,
                      color: Colors.white,
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}
