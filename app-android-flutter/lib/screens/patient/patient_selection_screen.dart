import 'package:flutter/material.dart';
import '../../utils/app_colors.dart';
import '../../services/patient_service.dart';
import '../../models/patient.dart';
import 'add_patient_screen.dart';
import '../booking/booking_type_selection_screen.dart';
import '../booking/package_booking_screen.dart';

class PatientSelectionScreen extends StatefulWidget {
  /// Mở từ gói khám (tab Dịch vụ): sau khi chọn hồ sơ đã xác thực thì vào thẳng luồng đặt gói với gói này được chọn sẵn.
  final int? preselectPackageId;

  /// MOBILE-SYNC-2: màn tiếp theo sau khi chọn hồ sơ đã xác thực (luồng bác sĩ / dịch vụ / xét nghiệm đã chọn sẵn).
  final Widget Function(int patientId, String patientName)? nextScreen;

  const PatientSelectionScreen({super.key, this.preselectPackageId, this.nextScreen});

  @override
  State<PatientSelectionScreen> createState() => _PatientSelectionScreenState();
}

class _PatientSelectionScreenState extends State<PatientSelectionScreen> {
  List<Patient> _patients = [];
  bool _isLoading = false;
  Patient? _selectedPatient;

  @override
  void initState() {
    super.initState();
    _loadPatients();
  }

  Future<void> _loadPatients() async {
    setState(() {
      _isLoading = true;
    });

    try {
      final response = await PatientService.getMyPatients();
      if (response['success'] == true) {
        final List<dynamic> patientsData = response['data'] ?? [];
        setState(() {
          _patients = patientsData.map((data) => Patient.fromJson(data)).toList();
        });
      } else {
        _showErrorSnackBar('Không thể tải danh sách bệnh nhân');
      }
    } catch (e) {
      _showErrorSnackBar('Lỗi: ${e.toString()}');
    } finally {
      setState(() {
        _isLoading = false;
      });
    }
  }

  void _showErrorSnackBar(String message) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(message),
        backgroundColor: Colors.red,
      ),
    );
  }

  void _navigateToAddPatient() async {
    final result = await Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => const AddPatientScreen(),
      ),
    );

    if (result == true) {
      _loadPatients(); // Reload patients after adding new one
    }
  }

  void _navigateToBooking(Patient patient) {
    // MOBILE-SYNC-1: backend chỉ cho đặt lịch cho hồ sơ đã xác thực (BookingPatientAccess → APPT_403).
    if (!patient.verified) {
      _showErrorSnackBar('Hồ sơ này chưa xác thực nên chưa đặt lịch được. Vui lòng xác thực liên kết hồ sơ trước.');
      return;
    }
    final packageId = widget.preselectPackageId;
    final next = widget.nextScreen;
    if (next != null && patient.id != null) {
      Navigator.push(context, MaterialPageRoute(builder: (context) => next(patient.id!, patient.name)));
      return;
    }
    Navigator.push(
      context,
      MaterialPageRoute(
        builder: (context) => packageId != null && patient.id != null
            ? PackageBookingScreen(
                patientId: patient.id!,
                patientName: patient.name,
                preselectPackageId: packageId,
              )
            : BookingTypeSelectionScreen(
                patientId: patient.id,
                patientName: patient.name,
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
          'Chọn bệnh nhân',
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
          padding: const EdgeInsets.all(16.0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Header
              const Text(
                'Chọn bệnh nhân để đặt lịch',
                style: TextStyle(
                  fontSize: 24,
                  fontWeight: FontWeight.w700,
                  color: AppColors.black,
                ),
              ),
              const SizedBox(height: 8),
              Text(
                'Vui lòng chọn bệnh nhân hoặc thêm bệnh nhân mới',
                style: TextStyle(
                  fontSize: 16,
                  color: AppColors.grey,
                ),
              ),
              const SizedBox(height: 24),

              // Add Patient Button
              Container(
                width: double.infinity,
                decoration: BoxDecoration(
                  color: AppColors.primary,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Material(
                  color: Colors.transparent,
                  child: InkWell(
                    onTap: _navigateToAddPatient,
                    borderRadius: BorderRadius.circular(12),
                    child: Padding(
                      padding: const EdgeInsets.all(16.0),
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.center,
                        children: [
                          const Icon(
                            Icons.person_add,
                            color: Colors.white,
                            size: 24,
                          ),
                          const SizedBox(width: 12),
                          const Text(
                            'Thêm bệnh nhân mới',
                            style: TextStyle(
                              color: Colors.white,
                              fontSize: 16,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),

              const SizedBox(height: 24),

              // Patients List
              _isLoading
                  ? const Center(
                      child: CircularProgressIndicator(
                        color: AppColors.primary,
                      ),
                    )
                  : _patients.isEmpty
                      ? _buildEmptyState()
                      : _buildPatientsList(),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildEmptyState() {
    return Center(
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          Icon(
            Icons.people_outline,
            size: 80,
            color: AppColors.grey.withOpacity(0.5),
          ),
          const SizedBox(height: 16),
          Text(
            'Chưa có bệnh nhân nào',
            style: TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.w600,
              color: AppColors.grey,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            'Hãy thêm bệnh nhân đầu tiên',
            style: TextStyle(
              fontSize: 14,
              color: AppColors.grey,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildPatientsList() {
    return Column(
      children: _patients.map((patient) {
        final isSelected = _selectedPatient?.id == patient.id;
        return _buildPatientCard(patient, isSelected);
      }).toList(),
    );
  }

  Widget _buildPatientCard(Patient patient, bool isSelected) {
    return Container(
      key: Key('patient-card-${patient.id}'),
      margin: const EdgeInsets.only(bottom: 12),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(
          color: isSelected ? AppColors.primary : Colors.grey.withOpacity(0.2),
          width: isSelected ? 2 : 1,
        ),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withOpacity(0.05),
            blurRadius: 8,
            offset: const Offset(0, 2),
          ),
        ],
      ),
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          onTap: () {
            setState(() {
              _selectedPatient = patient;
            });
            _navigateToBooking(patient);
          },
          borderRadius: BorderRadius.circular(12),
          child: Padding(
            padding: const EdgeInsets.all(16.0),
            child: Row(
              children: [
                // Avatar
                Container(
                  width: 50,
                  height: 50,
                  decoration: BoxDecoration(
                    color: AppColors.primary.withOpacity(0.1),
                    borderRadius: BorderRadius.circular(25),
                  ),
                  child: Icon(
                    Icons.person,
                    color: AppColors.primary,
                    size: 24,
                  ),
                ),
                const SizedBox(width: 16),

                // Patient Info
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        patient.name,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w600,
                          color: AppColors.black,
                        ),
                      ),
                      if (!patient.verified) ...[
                        const SizedBox(height: 4),
                        Container(
                          key: Key('patient-unverified-${patient.id}'),
                          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
                          decoration: BoxDecoration(
                            color: AppColors.warning.withValues(alpha: 0.15),
                            borderRadius: BorderRadius.circular(8),
                          ),
                          child: const Text('Chưa xác thực',
                              style: TextStyle(fontSize: 12, color: AppColors.warning, fontWeight: FontWeight.w600)),
                        ),
                      ],
                      const SizedBox(height: 4),
                      Text(
                        'SĐT: ${patient.phone}',
                        style: TextStyle(
                          fontSize: 14,
                          color: AppColors.grey,
                        ),
                      ),
                      if (patient.dateOfBirth != null) ...[
                        const SizedBox(height: 2),
                        Text(
                          'Ngày sinh: ${patient.dateOfBirth}',
                          style: TextStyle(
                            fontSize: 14,
                            color: AppColors.grey,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),

                // Selection Indicator
                if (isSelected)
                  Icon(
                    Icons.check_circle,
                    color: AppColors.primary,
                    size: 24,
                  )
                else
                  Icon(
                    Icons.arrow_forward_ios,
                    color: AppColors.grey,
                    size: 16,
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
