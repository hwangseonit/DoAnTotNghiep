import 'package:flutter/material.dart';
import '../../utils/app_colors.dart';
import 'department_selection_screen.dart';
import 'service_booking_screen.dart';
import '../../utils/clinic_booking_rules.dart' show ServiceKind;
import 'package_booking_screen.dart';
import '../patient/patient_selection_screen.dart';

class BookingTypeSelectionScreen extends StatelessWidget {
  final int? patientId;
  final String? patientName;

  const BookingTypeSelectionScreen({
    super.key,
    this.patientId,
    this.patientName,
  });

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
          'Đặt lịch khám',
          style: TextStyle(
            color: AppColors.black,
            fontSize: 20,
            fontWeight: FontWeight.w700,
          ),
        ),
        centerTitle: true,
      ),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(20),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Header
              const Text(
                'Chọn loại khám',
                style: TextStyle(
                  fontSize: 24,
                  fontWeight: FontWeight.w700,
                  color: AppColors.black,
                ),
              ),
              const SizedBox(height: 8),
              Text(
                'Vui lòng chọn loại dịch vụ bạn muốn đặt lịch',
                style: TextStyle(
                  fontSize: 16,
                  color: AppColors.grey,
                ),
              ),
              
              const SizedBox(height: 32),
              
              // Option 1: Khám chuyên khoa
              _buildBookingOption(
                context: context,
                icon: Icons.medical_services,
                iconColor: const Color(0xFF2196F3),
                title: 'Khám chuyên khoa',
                subtitle: 'Khám bệnh với bác sĩ chuyên khoa',
                description: 'Chọn chuyên khoa → Chọn bác sĩ → Chọn ngày và giờ khám',
                onTap: () {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (context) => DepartmentSelectionScreen(
                        bookingType: BookingType.specialist,
                        patientId: patientId,
                        patientName: patientName,
                      ),
                    ),
                  );
                },
              ),
              
              const SizedBox(height: 16),
              
              // MOBILE-SYNC-2: Khám theo dịch vụ (không chọn bác sĩ) — danh mục /specialty-services, giờ từ service-availability
              _buildBookingOption(
                context: context,
                icon: Icons.assignment_turned_in,
                iconColor: const Color(0xFF9C27B0),
                title: 'Khám theo dịch vụ',
                subtitle: 'Đặt khám theo dịch vụ, không chọn bác sĩ',
                description: 'Chọn dịch vụ khám → Chọn ngày và giờ đến',
                onTap: () => _openService(context, ServiceKind.specialty),
              ),

              const SizedBox(height: 16),

              // MOBILE-SYNC-2: Xét nghiệm lẻ — cùng danh mục /specialty-services (loại XET_NGHIEM)
              _buildBookingOption(
                context: context,
                icon: Icons.science,
                iconColor: const Color(0xFFFF9800),
                title: 'Xét nghiệm',
                subtitle: 'Đặt lịch xét nghiệm y tế',
                description: 'Chọn xét nghiệm → Chọn ngày và giờ đến',
                onTap: () => _openService(context, ServiceKind.lab),
              ),

              const SizedBox(height: 16),

              // Option 3: Gói khám
              _buildBookingOption(
                context: context,
                icon: Icons.inventory_2,
                iconColor: const Color(0xFF4CAF50),
                title: 'Gói khám',
                subtitle: 'Đặt lịch khám theo gói dịch vụ',
                description: 'Chọn gói khám → Chọn ngày thực hiện',
                onTap: () {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      // MOBILE-SYNC-1: gói khám dùng màn đặt gói theo hợp đồng web; chưa có hồ sơ → chọn hồ sơ đã xác thực.
                      builder: (context) => patientId == null
                          ? const PatientSelectionScreen()
                          : PackageBookingScreen(
                              patientId: patientId!,
                              patientName: patientName ?? 'Hồ sơ #$patientId',
                            ),
                    ),
                  );
                },
              ),
              
              const SizedBox(height: 24),
              
              // Info card
              Container(
                padding: const EdgeInsets.all(16),
                decoration: BoxDecoration(
                  color: AppColors.primary.withOpacity(0.1),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(
                    color: AppColors.primary.withOpacity(0.3),
                  ),
                ),
                child: Row(
                  children: [
                    Icon(
                      Icons.info_outline,
                      color: AppColors.primary,
                      size: 24,
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        'Lịch hẹn sẽ được xác nhận trong vòng 24 giờ làm việc',
                        style: TextStyle(
                          fontSize: 14,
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
    );
  }

  /// Chưa có hồ sơ → chọn hồ sơ đã xác thực trước, rồi vào đúng luồng dịch vụ/xét nghiệm.
  void _openService(BuildContext context, ServiceKind kind) {
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => patientId == null
            ? PatientSelectionScreen(
                nextScreen: (id, name) => ServiceBookingScreen(kind: kind, patientId: id, patientName: name),
              )
            : ServiceBookingScreen(kind: kind, patientId: patientId!, patientName: patientName ?? 'Hồ sơ #$patientId'),
      ),
    );
  }

  Widget _buildBookingOption({
    required BuildContext context,
    required IconData icon,
    required Color iconColor,
    required String title,
    required String subtitle,
    required String description,
    required VoidCallback onTap,
  }) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.all(20),
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(16),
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
              width: 64,
              height: 64,
              decoration: BoxDecoration(
                color: iconColor.withOpacity(0.1),
                borderRadius: BorderRadius.circular(16),
              ),
              child: Icon(
                icon,
                color: iconColor,
                size: 32,
              ),
            ),
            
            const SizedBox(width: 16),
            
            // Content
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    title,
                    style: const TextStyle(
                      fontSize: 18,
                      fontWeight: FontWeight.w700,
                      color: AppColors.black,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    subtitle,
                    style: TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w500,
                      color: AppColors.grey,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    description,
                    style: TextStyle(
                      fontSize: 12,
                      color: AppColors.grey.withOpacity(0.8),
                      height: 1.4,
                    ),
                  ),
                ],
              ),
            ),
            
            const SizedBox(width: 8),
            
            // Arrow
            Icon(
              Icons.arrow_forward_ios,
              color: AppColors.grey,
              size: 20,
            ),
          ],
        ),
      ),
    );
  }
}

// Enum để xác định loại đặt lịch
enum BookingType {
  specialist,  // Khám chuyên khoa
  labTest,     // Xét nghiệm
  package,     // Gói khám
}

// Enum cho service type (khớp với backend)
enum ServiceType {
  labTest,     // XET_NGHIEM
  package,     // DICH_VU (gói khám)
}
