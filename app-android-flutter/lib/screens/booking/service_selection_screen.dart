import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import '../../services/health_plan_service.dart';
import '../../widgets/custom_date_picker.dart';
import 'booking_type_selection_screen.dart';
import 'appointment_confirm_screen.dart';

class ServiceSelectionScreen extends StatefulWidget {
  final ServiceType serviceType;
  final int? patientId;
  final String? patientName;
  final Map<String, dynamic>? preSelectedService; // Service đã được chọn từ trước
  
  const ServiceSelectionScreen({
    super.key,
    required this.serviceType,
    this.patientId,
    this.patientName,
    this.preSelectedService,
  });

  @override
  State<ServiceSelectionScreen> createState() => _ServiceSelectionScreenState();
}

class _ServiceSelectionScreenState extends State<ServiceSelectionScreen> {
  List<Map<String, dynamic>> _services = [];
  bool _isLoading = false;
  final TextEditingController _searchController = TextEditingController();
  Map<String, dynamic>? _selectedService;
  DateTime _selectedDate = DateTime.now();
  
  // State for service booking (no doctor selection needed)
  String _selectedShift = 'SANG';
  String? _selectedTimeSlot;

  @override
  void initState() {
    super.initState();
    // Nếu có service được chọn trước, set vào state
    if (widget.preSelectedService != null) {
      _selectedService = widget.preSelectedService;
    }
    _loadServices();
  }

  @override
  void dispose() {
    _searchController.dispose();
    super.dispose();
  }

  String _getServiceTypeString() {
    switch (widget.serviceType) {
      case ServiceType.labTest:
        return 'XET_NGHIEM';
      case ServiceType.package:
        return 'DICH_VU';
    }
  }

  String _getTitle() {
    switch (widget.serviceType) {
      case ServiceType.labTest:
        return 'Chọn xét nghiệm';
      case ServiceType.package:
        return 'Chọn gói khám';
    }
  }

  Future<void> _loadServices() async {
    setState(() => _isLoading = true);
    
    try {
      final typeString = _getServiceTypeString();
      final result = await HealthPlanService.getAllServices(
        type: typeString,
      );
      
      if (result['success'] == true) {
        final data = result['data'];
        if (data is List) {
          setState(() {
            _services = List<Map<String, dynamic>>.from(
              data.map((item) => item is Map<String, dynamic> ? item : {})
            );
          });
        }
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể tải danh sách dịch vụ',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      print('Error loading services: $e');
      Get.snackbar(
        'Lỗi',
        'Không thể tải danh sách dịch vụ',
        snackPosition: SnackPosition.BOTTOM,
      );
    } finally {
      setState(() => _isLoading = false);
    }
  }


  List<Map<String, dynamic>> get _filteredServices {
    final searchText = _searchController.text.trim().toLowerCase();
    if (searchText.isEmpty) {
      return _services;
    }
    
    return _services.where((service) {
      final name = (service['name'] ?? '').toString().toLowerCase();
      final description = (service['description'] ?? '').toString().toLowerCase();
      return name.contains(searchText) || description.contains(searchText);
    }).toList();
  }

  void _onDateSelected(DateTime date) {
    setState(() {
      _selectedDate = date;
    });
  }

  List<String> _getTimeSlots() {
    final slots = <String>[];
    final startHour = _selectedShift == 'SANG' ? 8 : 
                     _selectedShift == 'CHIEU' ? 14 : 18;
    final endHour = _selectedShift == 'SANG' ? 12 : 
                   _selectedShift == 'CHIEU' ? 18 : 22;
    
    final now = DateTime.now();
    final isToday = _selectedDate.year == now.year && 
                    _selectedDate.month == now.month && 
                    _selectedDate.day == now.day;
    
    for (int hour = startHour; hour < endHour; hour++) {
      for (int minute = 0; minute < 60; minute += 30) {
        // Nếu là ngày hôm nay, bỏ qua các khung giờ đã trôi qua
        if (isToday) {
          final slotTime = DateTime(now.year, now.month, now.day, hour, minute);
          if (slotTime.isBefore(now)) {
            continue;
          }
        }
        
        final timeStr = '${hour.toString().padLeft(2, '0')}:${minute.toString().padLeft(2, '0')}';
        final endTime = minute + 30 >= 60 
            ? '${(hour + 1).toString().padLeft(2, '0')}:${((minute + 30) % 60).toString().padLeft(2, '0')}'
            : '${hour.toString().padLeft(2, '0')}:${(minute + 30).toString().padLeft(2, '0')}';
        
        slots.add('$timeStr - $endTime');
      }
    }
    
    return slots;
  }


  void _confirmBooking() {
    if (_selectedService == null) {
      Get.snackbar(
        'Thông báo',
        'Vui lòng chọn ${widget.serviceType == ServiceType.labTest ? 'xét nghiệm' : 'gói khám'}',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    if (_selectedTimeSlot == null) {
      Get.snackbar(
        'Thông báo',
        'Vui lòng chọn khung giờ',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    final dateStr = DateFormat('dd/MM/yyyy').format(_selectedDate);

    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => AppointmentConfirmScreen(
          healthPlanId: _selectedService!['id'],
          healthPlanName: _selectedService!['name'] ?? '',
          date: dateStr,
          time: _selectedTimeSlot!,
          shift: _selectedShift,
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
        title: Text(
          _getTitle(),
          style: const TextStyle(
            color: AppColors.black,
            fontSize: 20,
            fontWeight: FontWeight.w700,
          ),
        ),
        centerTitle: true,
      ),
      body: _isLoading
          ? const Center(child: CircularProgressIndicator())
          : Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                // Search bar
                Container(
                  color: Colors.white,
                  padding: const EdgeInsets.all(8),
                  child: TextField(
                    controller: _searchController,
                    onChanged: (value) => setState(() {}),
                    decoration: InputDecoration(
                      hintText: 'Tìm kiếm...',
                      prefixIcon: const Icon(Icons.search, color: AppColors.grey),
                      filled: true,
                      fillColor: AppColors.background,
                      isDense: true,
                      border: OutlineInputBorder(
                        borderRadius: BorderRadius.circular(12),
                        borderSide: BorderSide.none,
                      ),
                      contentPadding: const EdgeInsets.symmetric(
                        horizontal: 8,
                        vertical: 6,
                      ),
                    ),
                  ),
                ),

                // Services list
                Expanded(
                  child: _filteredServices.isEmpty
                      ? Center(
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              Icon(
                                Icons.inbox,
                                size: 80,
                                color: AppColors.grey.withOpacity(0.3),
                              ),
                              const SizedBox(height: 12),
                              Text(
                                'Không tìm thấy dịch vụ',
                                style: TextStyle(
                                  fontSize: 16,
                                  color: AppColors.grey,
                                ),
                              ),
                            ],
                          ),
                        )
                      : ListView.builder(
                          padding: const EdgeInsets.all(12),
                          itemCount: _filteredServices.length,
                          itemBuilder: (context, index) {
                            final service = _filteredServices[index];
                            final isSelected = _selectedService?['id'] == service['id'];
                            
                            return GestureDetector(
                              onTap: () {
                                setState(() {
                                  _selectedService = service;
                                });
                              },
                              child: Container(
                                margin: const EdgeInsets.only(bottom: 12),
                                padding: const EdgeInsets.all(12),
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
                                    // Icon
                                    Container(
                                      width: 48,
                                      height: 48,
                                      decoration: BoxDecoration(
                                        color: (isSelected 
                                            ? AppColors.primary 
                                            : AppColors.grey
                                        ).withOpacity(0.1),
                                        borderRadius: BorderRadius.circular(12),
                                      ),
                                      child: Icon(
                                        widget.serviceType == ServiceType.labTest
                                            ? Icons.science
                                            : Icons.inventory_2,
                                        color: isSelected 
                                            ? AppColors.primary 
                                            : AppColors.grey,
                                      ),
                                    ),
                                    
                                    const SizedBox(width: 12),
                                    
                                    // Content
                                    Expanded(
                                      child: Column(
                                        crossAxisAlignment: CrossAxisAlignment.start,
                                        children: [
                                          Text(
                                            service['name'] ?? '',
                                            style: TextStyle(
                                              fontSize: 16,
                                              fontWeight: FontWeight.w600,
                                              color: isSelected 
                                                  ? AppColors.primary 
                                                  : AppColors.black,
                                            ),
                                          ),
                                          if (service['description'] != null && 
                                              service['description'].toString().isNotEmpty) ...[
                                            const SizedBox(height: 4),
                                            Text(
                                              service['description'],
                                              style: TextStyle(
                                                fontSize: 14,
                                                color: AppColors.grey,
                                              ),
                                              maxLines: 2,
                                              overflow: TextOverflow.ellipsis,
                                            ),
                                          ],
                                          const SizedBox(height: 8),
                                          Text(
                                            NumberFormat.currency(
                                              locale: 'vi_VN',
                                              symbol: 'đ',
                                              decimalDigits: 0,
                                            ).format(service['price'] ?? 0),
                                            style: const TextStyle(
                                              fontSize: 16,
                                              fontWeight: FontWeight.w700,
                                              color: AppColors.primary,
                                            ),
                                          ),
                                        ],
                                      ),
                                    ),
                                    
                                    // Checkbox
                                    Container(
                                      width: 24,
                                      height: 24,
                                      decoration: BoxDecoration(
                                        shape: BoxShape.circle,
                                        border: Border.all(
                                          color: isSelected 
                                              ? AppColors.primary 
                                              : AppColors.grey,
                                          width: 2,
                                        ),
                                        color: isSelected 
                                            ? AppColors.primary 
                                            : Colors.transparent,
                                      ),
                                      child: isSelected
                                          ? const Icon(
                                              Icons.check,
                                              size: 16,
                                              color: Colors.white,
                                            )
                                          : null,
                                    ),
                                  ],
                                ),
                              ),
                            );
                          },
                        ),
                ),

                // Enhanced Booking Flow for Package Services
                if (_selectedService != null)
                  Container(
                    color: Colors.white,
                    padding: const EdgeInsets.all(12),
                    child: SingleChildScrollView(
                      child: Column(
                        children: [
                        // Custom Date Picker
                        CustomDatePicker(
                          initialDate: _selectedDate,
                          firstDate: DateTime.now(),
                          lastDate: DateTime.now().add(const Duration(days: 90)),
                          onDateSelected: _onDateSelected,
                        ),
                        
                        const SizedBox(height: 12),
                        
                        // Shift Selection
                        Container(
                          padding: const EdgeInsets.all(12),
                          decoration: BoxDecoration(
                            color: AppColors.background,
                            borderRadius: BorderRadius.circular(12),
                            border: Border.all(color: AppColors.grey.withOpacity(0.3)),
                          ),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Text(
                                'Chọn ca làm việc',
                                style: TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.w600,
                                  color: AppColors.black,
                                ),
                              ),
                              const SizedBox(height: 12),
                              Row(
                                children: [
                                  _buildShiftButton('SANG', 'Sáng'),
                                  const SizedBox(width: 12),
                                  _buildShiftButton('CHIEU', 'Chiều'),
                                ],
                              ),
                            ],
                          ),
                        ),
                        
                        const SizedBox(height: 12),
                        
                        // Time Slots Selection
                        Container(
                          padding: const EdgeInsets.all(12),
                          decoration: BoxDecoration(
                            color: AppColors.background,
                            borderRadius: BorderRadius.circular(12),
                            border: Border.all(color: AppColors.grey.withOpacity(0.3)),
                          ),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Text(
                                'Chọn khung giờ',
                                style: TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.w600,
                                  color: AppColors.black,
                                ),
                              ),
                              const SizedBox(height: 12),
                              Wrap(
                                spacing: 8,
                                runSpacing: 8,
                                children: _getTimeSlots().map((timeSlot) => 
                                  _buildTimeSlotChip(timeSlot)
                                ).toList(),
                              ),
                            ],
                          ),
                        ),
                        
                        const SizedBox(height: 12),
                        
                        // Confirm button
                        SizedBox(
                          width: double.infinity,
                          child: ElevatedButton(
                            onPressed: _confirmBooking,
                            style: ElevatedButton.styleFrom(
                              backgroundColor: AppColors.primary,
                              padding: const EdgeInsets.symmetric(vertical: 12),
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
                        ],
                      ),
                    ),
                  ),
              ],
            ),
    );
  }

  Widget _buildShiftButton(String shift, String label) {
    final isSelected = _selectedShift == shift;
    return Expanded(
      child: GestureDetector(
        onTap: () {
          setState(() {
            _selectedShift = shift;
            _selectedTimeSlot = null; // Reset time slot when changing shift
          });
        },
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 12),
          decoration: BoxDecoration(
            color: isSelected ? AppColors.primary : Colors.white,
            borderRadius: BorderRadius.circular(8),
            border: Border.all(
              color: isSelected ? AppColors.primary : AppColors.grey,
            ),
          ),
          child: Text(
            label,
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
  }

  Widget _buildTimeSlotChip(String timeSlot) {
    final isSelected = _selectedTimeSlot == timeSlot;
    return GestureDetector(
      onTap: () {
        setState(() {
          _selectedTimeSlot = timeSlot;
        });
      },
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
        decoration: BoxDecoration(
          color: isSelected ? AppColors.primary : Colors.white,
          borderRadius: BorderRadius.circular(20),
          border: Border.all(
            color: isSelected ? AppColors.primary : AppColors.grey,
          ),
        ),
        child: Text(
          timeSlot,
          style: TextStyle(
            fontSize: 12,
            fontWeight: FontWeight.w500,
            color: isSelected ? Colors.white : AppColors.black,
          ),
        ),
      ),
    );
  }

}
