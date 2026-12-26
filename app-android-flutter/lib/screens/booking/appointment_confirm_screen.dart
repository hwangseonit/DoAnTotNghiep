import 'package:flutter/material.dart';
import 'package:get/get.dart';
import '../../utils/app_colors.dart';
import '../../services/appointment_service.dart';
import '../../services/patient_service.dart';
import '../main/main_navigation_screen.dart';
import '../../controllers/schedule_screen_controller.dart';
class AppointmentConfirmScreen extends StatefulWidget {
  final int? doctorId;
  final String? doctorName;
  final int? departmentId;
  final String? departmentName;
  final int? healthPlanId;
  final String? healthPlanName;
  final String date; // dd/MM/yyyy
  final String time; // HH:mm - HH:mm
  final String shift; // SANG, CHIEU, TOI
  final int? patientId;
  final String? patientName;

  const AppointmentConfirmScreen({
    super.key,
    this.doctorId,
    this.doctorName,
    this.departmentId,
    this.departmentName,
    this.healthPlanId,
    this.healthPlanName,
    required this.date,
    required this.time,
    required this.shift,
    this.patientId,
    this.patientName,
  });

  @override
  State<AppointmentConfirmScreen> createState() => _AppointmentConfirmScreenState();
}

class _AppointmentConfirmScreenState extends State<AppointmentConfirmScreen> {
  final _formKey = GlobalKey<FormState>();
  final _symptomsController = TextEditingController();
  bool _isSubmitting = false;

  @override
  void dispose() {
    _symptomsController.dispose();
    super.dispose();
  }

  Future<void> _confirmAppointment() async {
    if (!_formKey.currentState!.validate()) {
      return;
    }

    setState(() => _isSubmitting = true);

    try {
      // MOBILE-SYNC-1: dùng hồ sơ đã chọn; không có thì hồ sơ chính qua /patients/me (bỏ tra theo SĐT).
      int? patientId = widget.patientId;
      if (patientId == null) {
        final me = await PatientService.getMyPatient();
        final meData = me['data'];
        if (me['success'] == true && meData is Map && meData['id'] is int) {
          patientId = meData['id'] as int;
        } else {
          Get.snackbar('Lỗi', 'Không tìm thấy hồ sơ bệnh nhân');
          setState(() => _isSubmitting = false);
          return;
        }
      }
      
      // Convert date from dd/MM/yyyy to yyyy-MM-dd
      final dateParts = widget.date.split('/');
      final appointmentDate = '${dateParts[2]}-${dateParts[1]}-${dateParts[0]}';
      
      // Extract start time from time string (HH:mm - HH:mm)
      final startTime = widget.time.split(' - ')[0];

      final appointmentData = {
        'patientId': patientId,
        if (widget.doctorId != null) 'doctorId': widget.doctorId,
        if (widget.healthPlanId != null) 'healthPlanId': widget.healthPlanId,
        'date': appointmentDate,
        'time': '$startTime:00', // Add seconds for LocalTime format
        'symptoms': _symptomsController.text.trim(),
      };

      final result = await AppointmentService.bookAppointment(appointmentData);

      setState(() => _isSubmitting = false);

      if (result['success'] == true) {
        // MOBILE-SYNC-1: lịch tạo ra đã ở DA_XAC_NHAN; bỏ PUT /appointments/confirm thừa.
        {
          Get.snackbar(
            'Thành công',
            'Đặt lịch thành công',
            snackPosition: SnackPosition.BOTTOM,
          );

          // Navigate to Schedule tab and switch to "Đã xác nhận"
          Navigator.pushAndRemoveUntil(
            context,
            MaterialPageRoute(
              builder: (context) => const MainNavigationScreen(initialIndex: 2),
            ),
            (route) => false,
          );

          // Delay slightly then switch to confirmed tab if controller is registered
          Future.delayed(const Duration(milliseconds: 400), () {
            if (Get.isRegistered<ScheduleScreenController>()) {
              Get.find<ScheduleScreenController>().switchToConfirmedTab();
            }
          });
        }
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Đặt lịch thất bại',
          snackPosition: SnackPosition.BOTTOM,
          backgroundColor: Colors.red,
          colorText: Colors.white,
        );
      }
    } catch (e) {
      setState(() => _isSubmitting = false);
      Get.snackbar(
        'Lỗi',
        'Có lỗi xảy ra, vui lòng thử lại',
        snackPosition: SnackPosition.BOTTOM,
        backgroundColor: Colors.red,
        colorText: Colors.white,
      );
    }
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
          'Xác nhận đặt lịch',
          style: TextStyle(
            color: AppColors.black,
            fontSize: 20,
            fontWeight: FontWeight.w700,
          ),
        ),
        centerTitle: true,
      ),
      body: SingleChildScrollView(
        child: Column(
          children: [
            // Appointment summary
            Container(
              color: Colors.white,
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    'Thông tin lịch khám',
                    style: TextStyle(
                      fontSize: 18,
                      fontWeight: FontWeight.w700,
                      color: AppColors.black,
                    ),
                  ),
                  const SizedBox(height: 16),
                  if (widget.doctorName != null)
                    _buildInfoRow(Icons.person, 'Bác sĩ', widget.doctorName!),
                  if (widget.departmentName != null)
                    _buildInfoRow(Icons.local_hospital, 'Khoa', widget.departmentName!),
                  if (widget.healthPlanName != null)
                    _buildInfoRow(Icons.medical_services, 'Dịch vụ', widget.healthPlanName!),
                  _buildInfoRow(Icons.calendar_today, 'Ngày khám', widget.date),
                  _buildInfoRow(Icons.access_time, 'Thời gian', widget.time),
                ],
              ),
            ),
            
            const SizedBox(height: 8),
            
            // Form
            Container(
              color: Colors.white,
              padding: const EdgeInsets.all(16),
              child: Form(
                key: _formKey,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Thông tin khám',
                      style: TextStyle(
                        fontSize: 18,
                        fontWeight: FontWeight.w700,
                        color: AppColors.black,
                      ),
                    ),
                    const SizedBox(height: 16),
                    
                    // Symptoms
                    const Text(
                      'Triệu chứng *',
                      style: TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w600,
                        color: AppColors.black,
                      ),
                    ),
                    const SizedBox(height: 8),
                    TextFormField(
                      controller: _symptomsController,
                      decoration: InputDecoration(
                        hintText: 'Nhập triệu chứng và lý do khám',
                        hintStyle: TextStyle(color: AppColors.grey),
                        filled: true,
                        fillColor: AppColors.lightGrey,
                        border: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(12),
                          borderSide: BorderSide.none,
                        ),
                        contentPadding: const EdgeInsets.all(16),
                      ),
                      maxLines: 4,
                      validator: (value) {
                        if (value == null || value.trim().isEmpty) {
                          return 'Vui lòng nhập triệu chứng';
                        }
                        return null;
                      },
                    ),
                    
                    const SizedBox(height: 24),
                    
                    // Note
                    Container(
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: AppColors.warning.withOpacity(0.1),
                        borderRadius: BorderRadius.circular(12),
                        border: Border.all(
                          color: AppColors.warning.withOpacity(0.3),
                        ),
                      ),
                      child: Row(
                        children: [
                          Icon(
                            Icons.info_outline,
                            color: AppColors.warning,
                            size: 20,
                          ),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Text(
                              'Lịch hẹn sẽ được xác nhận trong vòng 24 giờ',
                              style: TextStyle(
                                fontSize: 12,
                                color: AppColors.grey,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ),
            
            const SizedBox(height: 80), // Space for button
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
              onPressed: _isSubmitting ? null : _confirmAppointment,
              style: ElevatedButton.styleFrom(
                backgroundColor: AppColors.primary,
                disabledBackgroundColor: AppColors.grey,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
              child: _isSubmitting
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(
                      color: Colors.white,
                      strokeWidth: 2,
                    ),
                  )
                : const Text(
                    'Xác nhận đặt lịch',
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

  Widget _buildInfoRow(IconData icon, String label, String value) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Row(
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
      ),
    );
  }
}

