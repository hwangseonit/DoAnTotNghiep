import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import '../../services/api_endpoints.dart'; // Import API endpoints
import '../../services/api_constants.dart'; // Import API constants
import '../../services/patient_service.dart'; // Import PatientService
import '../../services/medical_record_service.dart'; // Import MedicalRecordService
import '../../services/lab_result_service.dart'; // Import LabResultService
import '../../services/prescription_service.dart'; // Import PrescriptionService
import 'medical_record_detail_screen.dart';
import 'testresult_screen.dart';

class PatientProfileScreen extends StatefulWidget {
  final String patientId;
  final int initialTabIndex;
  
  const PatientProfileScreen({
    super.key,
    required this.patientId,
    this.initialTabIndex = 1,
  });

  @override
  State<PatientProfileScreen> createState() => _PatientProfileScreenState();
}

class _PatientProfileScreenState extends State<PatientProfileScreen>
    with SingleTickerProviderStateMixin {
  late TabController _tabController;
  
  // Loading states
  bool _isLoadingPatientInfo = false;
  bool _isLoadingMedicalHistory = false;
  bool _isLoadingVitalSigns = false;
  
  // Data holders
  Map<String, dynamic>? _patientInfo;
  List<Map<String, dynamic>> _medicalHistory = [];
  List<Map<String, dynamic>> _allMedicalHistory = []; // Store all records for filtering
  List<Map<String, dynamic>> _vitalSigns = [];
  
  // Filter states
  String _selectedFilter = 'all'; // 'all', 'month', 'year'
  DateTime? _selectedMonth;
  int? _selectedYear;
  
  @override
  void initState() {
    super.initState();
    _tabController = TabController(
      length: 3, 
      vsync: this, 
      initialIndex: widget.initialTabIndex,
    );
    
    // Load data when screen initializes
    _loadPatientData();
  }

  @override
  void dispose() {
    _tabController.dispose();
    super.dispose();
  }

  // Load all patient data
  Future<void> _loadPatientData() async {
    await Future.wait([
      _loadPatientInfo(),
      _loadMedicalHistory(),
      _loadVitalSigns(),
    ]);
  }

  // Load patient information
  Future<void> _loadPatientInfo() async {
    setState(() => _isLoadingPatientInfo = true);
    
    try {
      // Call API to get patient info by ID
      final result = await PatientService.getPatientById(int.parse(widget.patientId));
      
      if (result['success'] == true && result['data'] != null) {
        final patient = result['data'];
        
        // Format birth date
        String? birthFormatted;
        if (patient['birth'] != null) {
          try {
            final birthDate = DateTime.parse(patient['birth']);
            birthFormatted = DateFormat('dd/MM/yyyy').format(birthDate);
          } catch (e) {
            birthFormatted = patient['birth'];
          }
        }
        
        // Format gender
        String genderDisplay = '';
        if (patient['gender'] != null) {
          switch (patient['gender'].toString().toUpperCase()) {
            case 'NAM':
            case 'MALE':
              genderDisplay = 'Nam';
              break;
            case 'NU':
            case 'FEMALE':
              genderDisplay = 'Nữ';
              break;
            case 'KHAC':
            case 'OTHER':
              genderDisplay = 'Khác';
              break;
            default:
              genderDisplay = patient['gender'];
          }
        }
        
      setState(() {
        _patientInfo = {
            'id': patient['id'],
            'name': patient['fullName'] ?? 'Chưa cập nhật',
            'dob': birthFormatted ?? 'Chưa cập nhật',
            'dobRaw': patient['birth'], // Keep raw for editing
            'gender': genderDisplay,
            'genderRaw': patient['gender'], // Keep raw for editing
            'phone': patient['phone'] ?? 'Chưa cập nhật',
            'address': patient['address'] ?? 'Chưa cập nhật',
            'email': patient['email'] ?? 'Chưa cập nhật',
            'id_number': patient['cccd'] ?? 'Chưa cập nhật',
            'bloodType': patient['bloodType'] ?? 'Chưa cập nhật',
            'weight': patient['weight']?.toString() ?? 'Chưa cập nhật',
            'height': patient['height']?.toString() ?? 'Chưa cập nhật',
            'profileImage': patient['profileImage'],
        };
      });
      } else {
        Get.snackbar(
          'Lỗi',
          result['message'] ?? 'Không thể tải thông tin bệnh nhân',
          snackPosition: SnackPosition.BOTTOM,
        );
      }
    } catch (e) {
      Get.snackbar(
        'Lỗi',
        'Đã xảy ra lỗi khi tải thông tin',
        snackPosition: SnackPosition.BOTTOM,
      );
    } finally {
      setState(() => _isLoadingPatientInfo = false);
    }
  }

  // Load medical history
  Future<void> _loadMedicalHistory() async {
    setState(() => _isLoadingMedicalHistory = true);
    
    try {
      // Call API to get medical history by patient ID
      final result = await MedicalRecordService.getMedicalRecordsByPatientId(int.parse(widget.patientId));
      
      if (result['success'] == true && result['data'] != null) {
        final records = result['data'] as List?;
        
        if (records != null) {
          final mappedRecords = records.map((record) {
              // Format date - Backend trả về field 'date' không phải 'createdAt'
              String? dateFormatted;
              String? dateRaw;
              if (record['date'] != null) {
                try {
                  final date = DateTime.parse(record['date']);
                  dateFormatted = DateFormat('dd/MM/yyyy HH:mm').format(date);
                  dateRaw = record['date'];
                } catch (e) {
                  dateFormatted = record['date'];
                  dateRaw = record['date'];
                }
              }
              
              // Format status - Backend trả về field 'status' không phải 'recordStatus'
              String status = 'Pending';
              bool hasResults = false;
              if (record['status'] != null) {
                switch (record['status'].toString().toUpperCase()) {
                  case 'COMPLETED':
                  case 'HOAN_THANH':
                    status = 'Hoàn thành';
                    hasResults = true;
                    break;
                  case 'PENDING':
                  case 'CHO_KHAM':
                    status = 'Chờ khám';
                    break;
                  case 'IN_PROGRESS':
                  case 'DANG_KHAM':
                    status = 'Đang khám';
                    break;
                  case 'CHO_XET_NGHIEM':
                    status = 'Chờ xét nghiệm';
                    break;
                  case 'CANCELLED':
                  case 'HUY':
                    status = 'Đã hủy';
                    break;
                  default:
                    status = record['status'];
                }
              }
              
              return {
                'id': record['id'],
                'code': record['code'], // Mã phiếu khám (PK...)
                'date': dateFormatted ?? 'Chưa cập nhật',
                'sid': record['code'] ?? record['id']?.toString() ?? 'N/A', // Dùng code thay vì id
                'status': status,
                'hasResults': hasResults,
                'diagnosis': record['diagnosis'],
                'symptoms': record['symptoms'],
                'clinicalExamination': record['clinicalExamination'],
                'treatmentPlan': record['treatmentPlan'],
                'note': record['note'],
                'doctorName': record['doctorName'],
                'healthPlanId': record['healthPlanId'],
                'healthPlanName': record['healthPlanName'],
                'total': record['total'],
                'paid': record['paid'],
                'patientId': record['patientId'],
                'patientName': record['patientName'],
                'patientPhone': record['patientPhone'],
                'patientAddress': record['patientAddress'],
                'patientGender': record['patientGender'],
                'invoiceDetailsResponse': record['invoiceDetailsResponse'], // Chi tiết hóa đơn & lab orders
                'dateRaw': dateRaw, // Keep raw date for filtering
              };
            }).toList();
          
      setState(() {
            _allMedicalHistory = mappedRecords;
            _medicalHistory = mappedRecords; // Initially show all
          });
        } else {
          setState(() {
            _allMedicalHistory = [];
            _medicalHistory = [];
          });
        }
      } else {
        Get.snackbar(
          'Thông báo',
          result['message'] ?? 'Không thể tải lịch sử khám',
          snackPosition: SnackPosition.BOTTOM,
        );
        setState(() {
          _medicalHistory = [];
        });
      }
    } catch (e) {
      Get.snackbar(
        'Lỗi',
        'Đã xảy ra lỗi khi tải lịch sử khám',
        snackPosition: SnackPosition.BOTTOM,
      );
      setState(() {
        _medicalHistory = [];
      });
    } finally {
      setState(() => _isLoadingMedicalHistory = false);
    }
  }

  // Load vital signs from patient info
  Future<void> _loadVitalSigns() async {
    setState(() => _isLoadingVitalSigns = true);
    
    try {
      // Get patient info from API by ID
      final result = await PatientService.getPatientById(int.parse(widget.patientId));
      
      if (result['success'] == true && result['data'] != null) {
        final patient = result['data'];
        
        // Extract vital signs from patient data
        final weight = patient['weight'];
        final height = patient['height'];
        final bloodType = patient['bloodType'];
        
        List<Map<String, dynamic>> vitalsList = [];
        
        // Blood Type
        if (bloodType != null && bloodType.toString().isNotEmpty) {
          vitalsList.add({
            'type': 'blood_type',
            'label': 'Nhóm máu',
            'value': bloodType.toString(),
            'status': '---',
            'isNormal': true,
          });
        }
        
        // Weight
        if (weight != null) {
          vitalsList.add({
            'type': 'weight',
            'label': 'Cân nặng',
            'value': '${weight} kg',
            'status': _getWeightStatus(weight),
            'isNormal': _isWeightNormal(weight),
          });
        }
        
        // Height
        if (height != null) {
          vitalsList.add({
            'type': 'height',
            'label': 'Chiều cao',
            'value': '${height} cm',
            'status': '---',
            'isNormal': true,
          });
        }
        
        // BMI (if both weight and height available)
        if (weight != null && height != null) {
          final bmi = _calculateBMI(weight, height);
          if (bmi != null) {
            vitalsList.add({
            'type': 'bmi',
            'label': 'BMI',
              'value': bmi.toStringAsFixed(1),
              'status': _getBMIStatus(bmi),
              'isNormal': _isBMINormal(bmi),
            });
          }
        }
        
        setState(() {
          _vitalSigns = vitalsList;
        });
      } else {
        // No patient data available
        setState(() {
          _vitalSigns = [];
        });
      }
    } catch (e) {
      setState(() {
        _vitalSigns = [];
      });
    } finally {
      setState(() => _isLoadingVitalSigns = false);
    }
  }
  
  // Calculate BMI: weight (kg) / (height (m))^2
  double? _calculateBMI(dynamic weight, dynamic height) {
    try {
      final w = double.parse(weight.toString());
      final h = double.parse(height.toString());
      
      if (h <= 0) return null;
      
      // Convert height from cm to m
      final heightInMeters = h / 100;
      return w / (heightInMeters * heightInMeters);
    } catch (e) {
      return null;
    }
  }
  
  String _getBMIStatus(double bmi) {
    if (bmi < 18.5) return 'Thiếu cân';
    if (bmi < 25) return 'Bình thường';
    if (bmi < 30) return 'Thừa cân';
    return 'Béo phì';
  }
  
  bool _isBMINormal(double bmi) {
    return bmi >= 18.5 && bmi < 25;
  }
  
  String _getWeightStatus(dynamic weight) {
    // This is a simplified check - proper check needs height for BMI
    return '---';
  }
  
  bool _isWeightNormal(dynamic weight) {
    // Cannot determine without height
    return true;
  }
  
  // Parse ID từ dynamic sang int
  int _parseId(dynamic id) {
    if (id == null) return 0;
    if (id is int) return id;
    if (id is String) return int.tryParse(id) ?? 0;
    return 0;
  }
  
  // Format currency với dấu phẩy ngăn cách hàng nghìn
  String _formatCurrency(dynamic amount) {
    if (amount == null) return '0';
    
    // Convert to int first to handle both String and int
    int value;
    if (amount is int) {
      value = amount;
    } else if (amount is String) {
      value = int.tryParse(amount) ?? 0;
    } else if (amount is double) {
      value = amount.toInt();
    } else {
      return '0';
    }
    
    return value.toString().replaceAllMapped(
      RegExp(r'(\d{1,3})(?=(\d{3})+(?!\d))'), 
      (Match m) => '${m[1]},'
    );
  }

  // Filter medical history by time period
  Future<void> _showFilterDialog() async {
    final result = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Lọc lịch sử khám'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ListTile(
              leading: Icon(
                Icons.calendar_view_month,
                color: AppColors.primary,
              ),
              title: const Text('Theo tháng'),
              subtitle: _selectedMonth != null 
                  ? Text(
                      DateFormat('MM/yyyy').format(_selectedMonth!),
                      style: TextStyle(
                        color: AppColors.primary,
                        fontWeight: FontWeight.w500,
                      ),
                    )
                  : null,
              onTap: () {
                Navigator.pop(context, 'month');
              },
            ),
            ListTile(
              leading: Icon(
                Icons.calendar_today,
                color: AppColors.primary,
              ),
              title: const Text('Theo năm'),
              subtitle: _selectedYear != null 
                  ? Text(
                      _selectedYear.toString(),
                      style: TextStyle(
                        color: AppColors.primary,
                        fontWeight: FontWeight.w500,
                      ),
                    )
                  : null,
              onTap: () {
                Navigator.pop(context, 'year');
              },
            ),
            if (_selectedMonth != null || _selectedYear != null)
              ListTile(
                leading: Icon(
                  Icons.clear_all,
                  color: Colors.grey[600],
                ),
                title: const Text('Xóa bộ lọc'),
                onTap: () {
                  Navigator.pop(context, 'all');
                },
              ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Đóng'),
          ),
        ],
      ),
    );

    if (result != null) {
      await _filterMedicalHistory(result);
    }
  }

  Future<void> _filterMedicalHistory(String period) async {
    setState(() {
      _selectedFilter = period;
    });

    if (period == 'all') {
      // Show all records
      setState(() {
        _medicalHistory = _allMedicalHistory;
        _selectedMonth = null;
        _selectedYear = null;
      });
    } else if (period == 'month') {
      // Show month picker
      await _showMonthPicker();
      } else if (period == 'year') {
      // Show year picker
      await _showYearPicker();
    }
  }

  Future<void> _showMonthPicker() async {
    // First select year
    final currentYear = DateTime.now().year;
    final years = List.generate(10, (index) => currentYear - index);

    final selectedYearForMonth = await showDialog<int>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Chọn năm'),
        content: SizedBox(
          width: double.minPositive,
          child: ListView.builder(
            shrinkWrap: true,
            itemCount: years.length,
            itemBuilder: (context, index) {
              final year = years[index];
              final isCurrentSelection = _selectedMonth != null && _selectedMonth!.year == year;
              return ListTile(
                title: Text(
                  year.toString(),
                  style: TextStyle(
                    fontWeight: isCurrentSelection 
                        ? FontWeight.bold 
                        : FontWeight.normal,
                    color: isCurrentSelection 
                        ? AppColors.primary 
                        : Colors.black87,
                  ),
                ),
                onTap: () => Navigator.pop(context, year),
              );
            },
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Hủy'),
          ),
        ],
      ),
    );

    if (selectedYearForMonth == null) return;

    // Then select month (1-12)
    final months = [
      'Tháng 1', 'Tháng 2', 'Tháng 3', 'Tháng 4',
      'Tháng 5', 'Tháng 6', 'Tháng 7', 'Tháng 8',
      'Tháng 9', 'Tháng 10', 'Tháng 11', 'Tháng 12',
    ];

    final selectedMonthNumber = await showDialog<int>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('Chọn tháng - Năm $selectedYearForMonth'),
        content: SizedBox(
          width: double.minPositive,
          child: ListView.builder(
            shrinkWrap: true,
            itemCount: 12,
            itemBuilder: (context, index) {
              final monthNumber = index + 1;
              final isCurrentSelection = _selectedMonth != null && 
                                        _selectedMonth!.year == selectedYearForMonth &&
                                        _selectedMonth!.month == monthNumber;
              
              // Check if month is in the future
              final now = DateTime.now();
              final isFuture = selectedYearForMonth > now.year || 
                             (selectedYearForMonth == now.year && monthNumber > now.month);
              
              return ListTile(
                title: Text(
                  months[index],
                  style: TextStyle(
                    fontWeight: isCurrentSelection 
                        ? FontWeight.bold 
                        : FontWeight.normal,
                    color: isFuture
                        ? Colors.grey[400]
                        : (isCurrentSelection 
                            ? AppColors.primary 
                            : Colors.black87),
                  ),
                ),
                enabled: !isFuture,
                onTap: isFuture ? null : () => Navigator.pop(context, monthNumber),
              );
            },
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Hủy'),
          ),
        ],
      ),
    );

    if (selectedMonthNumber != null) {
      setState(() {
        _selectedMonth = DateTime(selectedYearForMonth, selectedMonthNumber);
        _selectedYear = null; // Clear year filter when month is selected
      });
      _applyFilter();
    }
  }

  Future<void> _showYearPicker() async {
    final currentYear = DateTime.now().year;
    final years = List.generate(10, (index) => currentYear - index);

    final selectedYear = await showDialog<int>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Chọn năm'),
        content: SizedBox(
          width: double.minPositive,
          child: ListView.builder(
            shrinkWrap: true,
            itemCount: years.length,
            itemBuilder: (context, index) {
              final year = years[index];
              return ListTile(
                title: Text(
                  year.toString(),
                  style: TextStyle(
                    fontWeight: _selectedYear == year 
                        ? FontWeight.bold 
                        : FontWeight.normal,
                    color: _selectedYear == year 
                        ? AppColors.primary 
                        : Colors.black87,
                  ),
                ),
                onTap: () => Navigator.pop(context, year),
              );
            },
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Hủy'),
          ),
        ],
      ),
    );

    if (selectedYear != null) {
      setState(() {
        _selectedYear = selectedYear;
        _selectedMonth = null;
      });
      _applyFilter();
    }
  }

  void _applyFilter() {
    List<Map<String, dynamic>> filtered = [];

    if (_selectedMonth != null) {
      // Filter by month and year
      filtered = _allMedicalHistory.where((record) {
        if (record['dateRaw'] == null) return false;
        try {
          final date = DateTime.parse(record['dateRaw']);
          return date.year == _selectedMonth!.year && 
                 date.month == _selectedMonth!.month;
    } catch (e) {
          return false;
        }
      }).toList();
    } else if (_selectedYear != null) {
      // Filter by year only
      filtered = _allMedicalHistory.where((record) {
        if (record['dateRaw'] == null) return false;
        try {
          final date = DateTime.parse(record['dateRaw']);
          return date.year == _selectedYear!;
        } catch (e) {
          return false;
        }
      }).toList();
    } else {
      // Show all
      filtered = _allMedicalHistory;
    }

    setState(() {
      _medicalHistory = filtered;
    });
  }

  String _getFilterTitle() {
    if (_selectedMonth != null) {
      return 'Tháng ${DateFormat('MM/yyyy').format(_selectedMonth!)}';
    } else if (_selectedYear != null) {
      return 'Năm $_selectedYear';
    } else {
      return 'Tất cả';
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.grey[50],
      appBar: AppBar(
        backgroundColor: Colors.white,
        elevation: 0,
        leading: IconButton(
          icon: Icon(Icons.arrow_back_ios, color: AppColors.primary),
          onPressed: () => Navigator.pop(context),
        ),
        title: const Text(
          'Thông tin cá nhân',
          style: TextStyle(
            color: Colors.black87,
            fontSize: 18,
            fontWeight: FontWeight.w600,
          ),
        ),
        centerTitle: true,
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh, color: Colors.grey),
            onPressed: _loadPatientData, // Refresh data
          ),
        ],
      ),
      body: Column(
        children: [
          // Tab Bar
          Container(
            color: Colors.white,
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
            child: Container(
              decoration: BoxDecoration(
                color: Colors.grey[100],
                borderRadius: BorderRadius.circular(8),
              ),
              child: TabBar(
                controller: _tabController,
                labelColor: Colors.white,
                unselectedLabelColor: Colors.grey[600],
                indicatorSize: TabBarIndicatorSize.tab,
                dividerColor: Colors.transparent,
                indicator: BoxDecoration(
                  color: AppColors.primary,
                  borderRadius: BorderRadius.circular(8),
                ),
                labelStyle: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                ),
                unselectedLabelStyle: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w400,
                ),
                tabs: const [
                  Tab(text: 'Thông tin'),
                  Tab(text: 'Lịch sử khám'),
                  Tab(text: 'Chi số theo dõi'),
                ],
              ),
            ),
          ),
          Expanded(
            child: TabBarView(
              controller: _tabController,
              children: [
                _buildPatientInfoTab(),
                _buildMedicalHistoryTab(),
                _buildVitalSignsTab(),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildPatientInfoTab() {
    if (_isLoadingPatientInfo) {
      return const Center(
        child: CircularProgressIndicator(),
      );
    }

    return Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        children: [
          _buildInfoCard(
            icon: Icons.person_outline,
            title: 'Thông tin người khám',
            showEditButton: true,
            onEdit: _showEditDialog,
            children: [
              _buildInfoRow('Khách hàng:', _patientInfo?['name'] ?? '---'),
              _buildInfoRow('Ngày sinh:', _patientInfo?['dob'] ?? '---'),
              _buildInfoRow('Giới tính:', _patientInfo?['gender'] ?? '---'),
              _buildInfoRow('Số điện thoại:', _patientInfo?['phone'] ?? '---'),
              _buildInfoRow('Địa chỉ:', _patientInfo?['address'] ?? '---'),
              _buildInfoRow('Email:', _patientInfo?['email'] ?? '---'),
              _buildInfoRow('CCCD/CMND:', _patientInfo?['id_number'] ?? '---'),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildMedicalHistoryTab() {
    return Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // Header with Filter button
          Row(
            children: [
              Expanded(
                child: Container(
                  padding: const EdgeInsets.all(16),
                  decoration: BoxDecoration(
                    color: Colors.white,
                    borderRadius: BorderRadius.circular(12),
                    boxShadow: [
                      BoxShadow(
                        color: Colors.black.withOpacity(0.05),
                        blurRadius: 8,
                        offset: const Offset(0, 2),
                      ),
                    ],
                  ),
                  child: Row(
                    children: [
                      Container(
                        padding: const EdgeInsets.all(8),
                        decoration: BoxDecoration(
                          color: AppColors.primary.withOpacity(0.1),
                          borderRadius: BorderRadius.circular(8),
                        ),
                        child: Icon(
                          Icons.history,
                          color: AppColors.primary,
                          size: 20,
                        ),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'Lịch sử khám bệnh',
            style: TextStyle(
              fontSize: 16,
              fontWeight: FontWeight.w600,
                                color: Colors.grey[800],
                              ),
                            ),
                            const SizedBox(height: 2),
                            Text(
                              '${_medicalHistory.length} hồ sơ',
                              style: TextStyle(
                                fontSize: 12,
                                color: Colors.grey[600],
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(width: 8),
              // Filter button
              Container(
                decoration: BoxDecoration(
                  color: Colors.white,
                  borderRadius: BorderRadius.circular(12),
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
                    onTap: _showFilterDialog,
                    borderRadius: BorderRadius.circular(12),
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: Icon(
                        Icons.filter_list,
                        color: (_selectedMonth != null || _selectedYear != null)
                            ? AppColors.primary
                            : Colors.grey[600],
                        size: 24,
                      ),
                    ),
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 16),
          
          // Show selected filter
          if (_selectedMonth != null || _selectedYear != null)
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              decoration: BoxDecoration(
                color: AppColors.primary.withOpacity(0.1),
                borderRadius: BorderRadius.circular(8),
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(
                    Icons.filter_alt,
                    size: 16,
                    color: AppColors.primary,
                  ),
                  const SizedBox(width: 8),
                  Text(
                    _getFilterTitle(),
                    style: TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w600,
                      color: AppColors.primary,
                    ),
                  ),
                  const SizedBox(width: 8),
                  GestureDetector(
                    onTap: () => _filterMedicalHistory('all'),
                    child: Icon(
                      Icons.close,
                      size: 16,
                      color: AppColors.primary,
                    ),
                  ),
                ],
              ),
            ),
          if (_selectedMonth != null || _selectedYear != null)
          const SizedBox(height: 12),
          
          // Medical History List
          Expanded(
            child: _isLoadingMedicalHistory 
              ? const Center(child: CircularProgressIndicator())
              : _medicalHistory.isEmpty
                ? Center(
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Container(
                          padding: const EdgeInsets.all(24),
                          decoration: BoxDecoration(
                            color: Colors.grey[50],
                            shape: BoxShape.circle,
                          ),
                          child: Icon(
                            Icons.medical_services_outlined,
                            size: 48,
                            color: Colors.grey[400],
                          ),
                        ),
                        const SizedBox(height: 16),
                        Text(
                      'Chưa có lịch sử khám bệnh',
                      style: TextStyle(
                            fontSize: 18,
                            fontWeight: FontWeight.w600,
                            color: Colors.grey[600],
                          ),
                        ),
                        const SizedBox(height: 8),
                        Text(
                          'Lịch sử khám bệnh của bạn sẽ hiển thị tại đây',
                          style: TextStyle(
                            fontSize: 14,
                            color: Colors.grey[500],
                          ),
                          textAlign: TextAlign.center,
                        ),
                      ],
                    ),
                  )
                : RefreshIndicator(
                    onRefresh: _loadMedicalHistory,
                    child: ListView.builder(
                      itemCount: _medicalHistory.length,
                      itemBuilder: (context, index) {
                        final record = _medicalHistory[index];
                        return _buildMedicalRecordItem(
                          date: record['date'] ?? '',
                          sid: record['sid'] ?? '',
                          status: record['status'] ?? '',
                          hasResults: record['hasResults'] ?? false,
                          doctorName: record['doctorName'],
                          diagnosis: record['diagnosis'],
                          symptoms: record['symptoms'],
                          healthPlanName: record['healthPlanName'],
                          total: record['total'],
                          paid: record['paid'],
                          onTap: () => _navigateToMedicalRecordDetail(
                            record['id'],
                          ),
                        );
                      },
                    ),
                  ),
          ),
        ],
      ),
    );
  }

  Widget _buildVitalSignsTab() {
    if (_isLoadingVitalSigns) {
      return const Center(
        child: CircularProgressIndicator(),
      );
    }

    if (_vitalSigns.isEmpty) {
      return Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(
              Icons.monitor_heart_outlined,
              size: 64,
              color: Colors.grey[400],
            ),
            const SizedBox(height: 16),
            Text(
              'Chưa có chỉ số theo dõi',
              style: TextStyle(
                fontSize: 16,
                color: Colors.grey[600],
                fontWeight: FontWeight.w500,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              'Vui lòng cập nhật thông tin cá nhân',
              style: TextStyle(
                fontSize: 14,
                color: Colors.grey[500],
              ),
            ),
          ],
        ),
      );
    }

    return RefreshIndicator(
      onRefresh: _loadVitalSigns,
      child: SingleChildScrollView(
        physics: const AlwaysScrollableScrollPhysics(),
      padding: const EdgeInsets.all(16),
      child: Column(
        children: [
          _buildInfoCard(
            icon: Icons.monitor_heart_outlined,
              title: 'Chỉ số theo dõi',
            children: _vitalSigns.map((vital) => 
              _buildVitalSignItem(
                vital['label'] ?? '',
                vital['value'] ?? '---',
                vital['status'] ?? '---',
                vital['isNormal'] ?? false,
              )
            ).toList(),
          ),
          const SizedBox(height: 16),
            // Info note
          Container(
              padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
                color: Colors.blue[50],
                borderRadius: BorderRadius.circular(8),
                border: Border.all(
                  color: Colors.blue[200]!,
                  width: 1,
                ),
              ),
              child: Row(
                children: [
                  Icon(
                    Icons.info_outline,
                    size: 20,
                    color: Colors.blue[700],
                  ),
                  const SizedBox(width: 8),
                  Expanded(
              child: Text(
                      'Cập nhật cân nặng, chiều cao trong mục "Thông tin cá nhân" để hiển thị BMI',
                style: TextStyle(
                        fontSize: 13,
                        color: Colors.blue[900],
                ),
              ),
                  ),
                ],
            ),
          ),
        ],
        ),
      ),
    );
  }

  Widget _buildInfoCard({
    required IconData icon,
    required String title,
    required List<Widget> children,
    bool showEditButton = false,
    VoidCallback? onEdit,
  }) {
    return Container(
      width: double.infinity,
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(12),
        boxShadow: [
          BoxShadow(
            color: Colors.grey.withOpacity(0.1),
            blurRadius: 10,
            offset: const Offset(0, 2),
          ),
        ],
      ),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(icon, color: AppColors.primary, size: 24),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                  title,
                  style: const TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w600,
                    color: Colors.black87,
                  ),
                ),
                ),
                if (showEditButton && onEdit != null)
                  IconButton(
                    icon: Icon(Icons.edit, color: AppColors.primary, size: 20),
                    onPressed: onEdit,
                    padding: EdgeInsets.zero,
                    constraints: const BoxConstraints(),
                ),
              ],
            ),
            if (children.isNotEmpty) ...[
              const SizedBox(height: 16),
              ...children,
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildInfoRow(String label, String value) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: 120,
            child: Text(
              label,
              style: const TextStyle(
                fontSize: 14,
                color: Colors.grey,
                fontWeight: FontWeight.w500,
              ),
            ),
          ),
          Expanded(
            child: value == '---' 
              ? Container(
                  height: 16,
                  decoration: BoxDecoration(
                    color: Colors.grey[200],
                    borderRadius: BorderRadius.circular(4),
                  ),
                )
              : Text(
                  value,
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w500,
                    color: Colors.black87,
                  ),
                ),
          ),
        ],
      ),
    );
  }

  Widget _buildVitalSignItem(String label, String value, String status, bool isNormal) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Row(
        children: [
          SizedBox(
            width: 100,
            child: Text(
              label,
              style: const TextStyle(
                fontSize: 14,
                color: Colors.grey,
                fontWeight: FontWeight.w500,
              ),
            ),
          ),
          Expanded(
            child: Text(
              value,
              style: const TextStyle(
                fontSize: 14,
                fontWeight: FontWeight.w600,
                color: Colors.black87,
              ),
            ),
          ),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
            decoration: BoxDecoration(
              color: isNormal 
                ? Colors.green.withOpacity(0.1)
                : Colors.orange.withOpacity(0.1),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Text(
              status,
              style: TextStyle(
                fontSize: 12,
                color: isNormal ? Colors.green : Colors.orange,
                fontWeight: FontWeight.w500,
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildMedicalRecordItem({
    required String date,
    required String sid,
    required String status,
    required bool hasResults,
    String? doctorName,
    String? diagnosis,
    String? symptoms,
    String? healthPlanName,
    int? total,
    int? paid,
    required VoidCallback onTap,
  }) {
    return Container(
      margin: const EdgeInsets.only(bottom: 16),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
        boxShadow: [
          BoxShadow(
            color: Colors.grey.withOpacity(0.08),
            blurRadius: 12,
            offset: const Offset(0, 4),
          ),
        ],
        border: Border.all(
          color: hasResults ? AppColors.success.withOpacity(0.2) : Colors.grey.withOpacity(0.1),
          width: 1,
        ),
      ),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Padding(
          padding: const EdgeInsets.all(20),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Header: Date and Status
              Row(
                children: [
                  Container(
          width: 12,
          height: 12,
          decoration: BoxDecoration(
                      color: hasResults ? AppColors.success : Colors.orange,
            shape: BoxShape.circle,
          ),
        ),
                  const SizedBox(width: 12),
                  Icon(
                    Icons.medical_services, 
                    color: AppColors.primary, 
                    size: 22,
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              date,
              style: const TextStyle(
                fontSize: 16,
                            fontWeight: FontWeight.w700,
                            color: Colors.black87,
                          ),
                        ),
                        if (doctorName != null && doctorName.isNotEmpty)
                          Text(
                            'BS. $doctorName',
                            style: TextStyle(
                              fontSize: 13,
                              color: AppColors.primary,
                              fontWeight: FontWeight.w500,
                            ),
                          ),
                      ],
                    ),
                  ),
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                    decoration: BoxDecoration(
                      color: hasResults 
                          ? AppColors.success.withOpacity(0.1)
                          : Colors.orange.withOpacity(0.1),
                      borderRadius: BorderRadius.circular(20),
                      border: Border.all(
                        color: hasResults ? AppColors.success : Colors.orange,
                        width: 1,
                      ),
                    ),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(
                          hasResults ? Icons.check_circle : Icons.schedule,
                          size: 14,
                          color: hasResults ? AppColors.success : Colors.orange,
                        ),
                        const SizedBox(width: 4),
                        Text(
                          status,
                          style: TextStyle(
                            color: hasResults ? AppColors.success : Colors.orange,
                            fontSize: 12,
                fontWeight: FontWeight.w600,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              
              const SizedBox(height: 16),
              
              // Record ID and additional info
              Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: Colors.grey[50],
                  borderRadius: BorderRadius.circular(8),
                ),
                child: Column(
                  children: [
                    Row(
                      children: [
                        Icon(Icons.fingerprint, size: 16, color: Colors.grey[600]),
                        const SizedBox(width: 8),
                        const Text(
                          'Mã hồ sơ: ',
                          style: TextStyle(
                            fontSize: 13,
                            color: Colors.grey,
                            fontWeight: FontWeight.w500,
                          ),
                        ),
                        Text(
                          '#$sid',
                          style: const TextStyle(
                            fontSize: 13,
                color: Colors.black87,
                            fontWeight: FontWeight.w600,
              ),
            ),
          ],
        ),
                    
                    if (diagnosis != null && diagnosis.isNotEmpty) ...[
                      const SizedBox(height: 8),
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Icon(Icons.medical_information, size: 16, color: Colors.grey[600]),
                          const SizedBox(width: 8),
                          Expanded(
          child: Text(
                              diagnosis,
                              style: const TextStyle(
                                fontSize: 13,
                                color: Colors.black87,
                                fontStyle: FontStyle.italic,
                              ),
                              maxLines: 2,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                        ],
                      ),
                    ],
                    
                    if (symptoms != null && symptoms.isNotEmpty) ...[
                      const SizedBox(height: 8),
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Icon(Icons.sick, size: 16, color: Colors.grey[600]),
                          const SizedBox(width: 8),
                          Expanded(
                            child: Text(
                              'Triệu chứng: $symptoms',
            style: const TextStyle(
              fontSize: 12,
              color: Colors.grey,
            ),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                        ],
                      ),
                    ],
                    
                    if (healthPlanName != null && healthPlanName.isNotEmpty) ...[
                      const SizedBox(height: 8),
                      Row(
                        children: [
                          Icon(Icons.medical_services, size: 16, color: Colors.grey[600]),
                          const SizedBox(width: 8),
                          Expanded(
                            child: Text(
                              'Gói khám: $healthPlanName',
                              style: const TextStyle(
                                fontSize: 12,
                                color: Colors.grey,
                              ),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                        ],
                      ),
                    ],
                    
                    if (total != null) ...[
                      const SizedBox(height: 8),
                      Row(
                        children: [
                          Icon(Icons.payment, size: 16, color: Colors.grey[600]),
                          const SizedBox(width: 8),
                          Text(
                            'Tổng tiền: ${_formatCurrency(total)} VNĐ',
                            style: const TextStyle(
                              fontSize: 12,
                              color: Colors.grey,
                            ),
                          ),
                          if (paid != null && paid < total) ...[
                            const SizedBox(width: 8),
                            Container(
                              padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
          decoration: BoxDecoration(
                                color: Colors.orange.withOpacity(0.1),
                                borderRadius: BorderRadius.circular(4),
          ),
          child: Text(
                                'Còn nợ: ${_formatCurrency(total - paid)} VNĐ',
            style: const TextStyle(
                                  fontSize: 10,
                                  color: Colors.orange,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ),
                          ],
                        ],
                      ),
                    ],
                  ],
                ),
              ),
              
              // Action indicator
              const SizedBox(height: 12),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                decoration: BoxDecoration(
                  color: AppColors.primary.withOpacity(0.05),
                  borderRadius: BorderRadius.circular(8),
                  border: Border.all(
                    color: AppColors.primary.withOpacity(0.2),
                    width: 1,
                  ),
                ),
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Icon(
                      Icons.visibility,
                      size: 14,
                      color: AppColors.primary,
                    ),
                    const SizedBox(width: 6),
                    Text(
                      'Xem chi tiết hồ sơ',
                      style: TextStyle(
              fontSize: 12,
                        color: AppColors.primary,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(width: 4),
                    Icon(
                      Icons.arrow_forward_ios,
                      size: 10,
                      color: AppColors.primary,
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

  void _navigateToMedicalRecordDetail(dynamic recordId) async {
    
    if (recordId == null) {
      Get.snackbar(
        'Lỗi',
        'Không tìm thấy mã hồ sơ',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    // Convert to int if it's a String
    int? id;
    if (recordId is int) {
      id = recordId;
    } else if (recordId is String) {
      id = int.tryParse(recordId);
    }
    
    if (id == null) {
      Get.snackbar(
        'Lỗi',
        'Mã hồ sơ không hợp lệ: $recordId',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    // MOBILE-SYNC-3: mở màn chi tiết hồ sơ theo web (hồ sơ, chỉ định + kết quả xét nghiệm, đơn thuốc; có trạng thái
    // đang tải / chưa có / lỗi API). Quyền xem do Java quyết định theo người đang đăng nhập.
    if (!mounted) return;
    Navigator.of(context).push(MaterialPageRoute(builder: (_) => MedicalRecordDetailScreen(recordId: id!)));
  }

  // MOBILE-SYNC-3: thay bằng MedicalRecordDetailScreen (giữ lại để đối chiếu; không còn được gọi)
  // ignore: unused_element
  void _showMedicalRecordDetailDialog(Map<String, dynamic> record) {
    // Format date
    String? dateFormatted;
    if (record['date'] != null) {
      try {
        final date = DateTime.parse(record['date']);
        dateFormatted = DateFormat('dd/MM/yyyy HH:mm').format(date);
      } catch (e) {
        dateFormatted = record['date'];
      }
    }

    final invoiceDetails = record['invoiceDetailsResponse'] as List?;
    final total = record['total'];
    final paid = record['paid'];

    showDialog(
      context: context,
      builder: (context) => Dialog(
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
            child: Container(
          constraints: const BoxConstraints(maxWidth: 500, maxHeight: 700),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              // Header
              Container(
                padding: const EdgeInsets.all(20),
              decoration: BoxDecoration(
                color: AppColors.primary,
                  borderRadius: const BorderRadius.only(
                    topLeft: Radius.circular(16),
                    topRight: Radius.circular(16),
                  ),
                ),
                child: Row(
                  children: [
                    const Icon(Icons.medical_services, color: Colors.white, size: 24),
                    const SizedBox(width: 12),
                    Expanded(
                child: Text(
                        'Hồ sơ khám bệnh #${record['id'] ?? record['code']}',
                        style: const TextStyle(
                          fontSize: 18,
                          fontWeight: FontWeight.bold,
                    color: Colors.white,
                        ),
                      ),
                    ),
                    IconButton(
                      icon: const Icon(Icons.close, color: Colors.white),
                      onPressed: () => Navigator.pop(context),
                    ),
                  ],
                ),
              ),
              
              // Content
              Flexible(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.all(20),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      // Basic Info
                      _buildSectionTitle('Thông tin chung'),
                      _buildDetailRow('Mã phiếu:', record['code'] ?? record['id']?.toString() ?? 'N/A'),
                      _buildDetailRow('Ngày khám:', dateFormatted ?? 'N/A'),
                      _buildDetailRow('Bệnh nhân:', record['patientName'] ?? 'N/A'),
                      _buildDetailRow('Bác sĩ:', record['doctorName'] ?? 'N/A'),
                      _buildDetailRow('Gói khám:', record['healthPlanName'] ?? 'N/A'),
                      _buildDetailRow('Trạng thái:', _formatRecordStatus(record['status']?.toString())),
                      
                      const SizedBox(height: 20),
                      
                      // Clinical Info
                      _buildSectionTitle('Thông tin lâm sàng'),
                      _buildDetailRow('Triệu chứng:', record['symptoms'] ?? 'Chưa cập nhật'),
                      _buildDetailRow('Khám lâm sàng:', record['clinicalExamination'] ?? 'Chưa cập nhật'),
                      _buildDetailRow('Chẩn đoán:', record['diagnosis'] ?? 'Chưa cập nhật'),
                      _buildDetailRow('Phương án điều trị:', record['treatmentPlan'] ?? 'Chưa cập nhật'),
                      if (record['note'] != null && record['note'].toString().isNotEmpty)
                        _buildDetailRow('Ghi chú:', record['note']),
                      
                      // Prescription Section
                      const SizedBox(height: 20),
                      _buildSectionTitle('Đơn thuốc'),
                      FutureBuilder<Map<String, dynamic>>(
                        future: PrescriptionService.getPrescriptionByMedicalRecordId(_parseId(record['id'])),
                        builder: (context, snapshot) {
                          if (snapshot.connectionState == ConnectionState.waiting) {
                            return const Center(child: Padding(
                              padding: EdgeInsets.all(16.0),
                              child: CircularProgressIndicator(),
                            ));
                          }
                          
                          if (!snapshot.hasData || snapshot.data?['success'] != true || snapshot.data?['data'] == null) {
                            return Container(
                              padding: const EdgeInsets.all(12),
                              decoration: BoxDecoration(
                                color: Colors.grey[100],
                                borderRadius: BorderRadius.circular(8),
                              ),
                              child: Row(
                                children: [
                                  Icon(Icons.medical_services_outlined, color: Colors.grey[600], size: 20),
                                  const SizedBox(width: 8),
                                  Expanded(
                                    child: Text(
                                      'Chưa có đơn thuốc',
                                      style: TextStyle(fontSize: 13, color: Colors.grey[600]),
                                    ),
                                  ),
                                ],
                              ),
                            );
                          }
                          
                          final prescription = snapshot.data!['data'];
                          final details = prescription['detailResponses'] as List?;
                          
                          return Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Container(
                                padding: const EdgeInsets.all(12),
                                decoration: BoxDecoration(
                                  color: Colors.green[50],
                                  borderRadius: BorderRadius.circular(8),
                                  border: Border.all(color: Colors.green[200]!),
                                ),
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    Row(
                                      children: [
                                        Icon(Icons.medication, color: Colors.green[700], size: 20),
                                        const SizedBox(width: 8),
                                        Text(
                                          'Mã đơn: ${prescription['code'] ?? 'N/A'}',
                                          style: TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: Colors.green[700]),
                                        ),
                                      ],
                                    ),
                                    if (prescription['doctorCreated'] != null) ...[
                                      const SizedBox(height: 4),
                                      Text('BS kê đơn: ${prescription['doctorCreated']}', style: const TextStyle(fontSize: 12, color: Colors.black87)),
                                    ],
                                    if (prescription['generalInstructions'] != null && prescription['generalInstructions'].toString().isNotEmpty) ...[
                                      const SizedBox(height: 8),
                                      const Text('Hướng dẫn chung:', style: TextStyle(fontSize: 12, fontWeight: FontWeight.w500)),
                                      Text(prescription['generalInstructions'], style: const TextStyle(fontSize: 12, color: Colors.black87, fontStyle: FontStyle.italic)),
                                    ],
                                  ],
                                ),
                              ),
                              const SizedBox(height: 12),
                              if (details != null && details.isNotEmpty) ...[
                                const Text('Danh sách thuốc:', style: TextStyle(fontSize: 13, fontWeight: FontWeight.w600)),
                                const SizedBox(height: 8),
                                ...details.map((detail) => _buildMedicineDetailCard(detail)),
                              ] else
                                Text('Chưa có thuốc trong đơn', style: TextStyle(fontSize: 12, color: Colors.grey[600])),
                            ],
                          );
                        },
                      ),
                      
                      // Lab Tests / Services
                      if (invoiceDetails != null && invoiceDetails.isNotEmpty) ...[
                        const SizedBox(height: 20),
                        _buildSectionTitle('Chi tiết dịch vụ & xét nghiệm'),
                        ...invoiceDetails.map((detail) => _buildInvoiceDetailCard(detail)),
                      ],
                      
                      // Payment Info
                      if (total != null || paid != null) ...[
                        const SizedBox(height: 20),
                        _buildSectionTitle('Thông tin thanh toán'),
                        Container(
                          padding: const EdgeInsets.all(16),
                          decoration: BoxDecoration(
                            color: Colors.grey[50],
                            borderRadius: BorderRadius.circular(12),
                            border: Border.all(color: Colors.grey[200]!),
                          ),
                          child: Column(
                            children: [
                              Row(
                                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                                children: [
                                  const Text(
                                    'Tổng tiền:',
                                    style: TextStyle(
                                      fontSize: 14,
                                      color: Colors.black87,
                                    ),
                                  ),
                                  Text(
                                    '${_formatCurrency(total)} VNĐ',
                                    style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                                      color: Colors.black87,
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 8),
                              Row(
                                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                                children: [
                                  const Text(
                                    'Đã thanh toán:',
                                    style: TextStyle(
                                      fontSize: 14,
                                      color: Colors.black87,
                                    ),
                                  ),
                                  Text(
                                    '${_formatCurrency(paid)} VNĐ',
                                    style: TextStyle(
                                      fontSize: 14,
                                      fontWeight: FontWeight.w600,
                                      color: AppColors.success,
                                    ),
                                  ),
                                ],
                              ),
                              if ((total ?? 0) > (paid ?? 0)) ...[
                                const Divider(height: 24),
                                Row(
                                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                                  children: [
                                    const Text(
                                      'Còn lại:',
                                      style: TextStyle(
                                        fontSize: 15,
                                        fontWeight: FontWeight.bold,
                                        color: Colors.black87,
                                      ),
                                    ),
                                    Text(
                                      '${_formatCurrency((total ?? 0) - (paid ?? 0))} VNĐ',
                                      style: const TextStyle(
                                        fontSize: 15,
                                        fontWeight: FontWeight.bold,
                                        color: Colors.red,
                                      ),
                                    ),
                                  ],
                                ),
                              ],
                            ],
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
  
  Widget _buildSectionTitle(String title) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Text(
        title,
        style: TextStyle(
          fontSize: 16,
          fontWeight: FontWeight.bold,
          color: AppColors.primary,
        ),
      ),
    );
  }
  
  Widget _buildInvoiceDetailCard(Map<String, dynamic> detail) {
    final typeService = detail['typeService'];
    final singleLab = detail['singleLab'];
    final multipleLab = detail['multipleLab'] as List?;
    
    return Container(
      margin: const EdgeInsets.only(bottom: 12),
      padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
        color: Colors.white,
                borderRadius: BorderRadius.circular(8),
        border: Border.all(color: Colors.grey[300]!),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // Service Info Header - General service information
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: Colors.blue[50],
              borderRadius: BorderRadius.circular(8),
              border: Border.all(color: Colors.blue[200]!),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Icon(
                      typeService == 'SINGLE' ? Icons.science : Icons.medical_services,
                      size: 18,
                      color: AppColors.primary,
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        detail['healthPlanName'] ?? 'Dịch vụ',
                        style: const TextStyle(
                          fontSize: 15,
                          fontWeight: FontWeight.bold,
                          color: Colors.black87,
                        ),
                      ),
                    ),
                    if (detail['status'] != null)
                      Container(
                        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                        decoration: BoxDecoration(
                          color: _getStatusColor(detail['status']).withOpacity(0.1),
                          borderRadius: BorderRadius.circular(6),
                        ),
                        child: Text(
                          _formatPaymentStatus(detail['status']),
                          style: TextStyle(
                            fontSize: 11,
                            fontWeight: FontWeight.w600,
                            color: _getStatusColor(detail['status']),
                          ),
                        ),
                      ),
                  ],
                ),
                
                if (detail['healthPlanPrice'] != null) ...[
                  const SizedBox(height: 8),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text(
                        'Giá dịch vụ:',
                        style: TextStyle(
                          fontSize: 13,
                          color: Colors.black87,
                        ),
                      ),
                      Text(
                        '${_formatCurrency(detail['healthPlanPrice'])} VNĐ',
                        style: const TextStyle(
                          fontSize: 13,
                          fontWeight: FontWeight.w600,
                          color: Colors.black87,
                        ),
                      ),
                    ],
                  ),
                ],
                
                if (detail['paid'] != null) ...[
                  const SizedBox(height: 4),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text(
                        'Đã thanh toán:',
                        style: TextStyle(
                          fontSize: 13,
                          color: Colors.black87,
                        ),
                      ),
                      Text(
                        '${_formatCurrency(detail['paid'])} VNĐ',
                        style: TextStyle(
                          fontSize: 13,
                          fontWeight: FontWeight.w600,
                          color: AppColors.success,
                        ),
                      ),
                    ],
                  ),
                ],
              ],
            ),
          ),
          
          // Lab Details Section
          if (typeService == 'SINGLE' && singleLab != null) ...[
            const SizedBox(height: 12),
            const Text(
              'Chi tiết xét nghiệm:',
              style: TextStyle(
                fontSize: 13,
                fontWeight: FontWeight.w600,
                color: Colors.black87,
              ),
            ),
            const SizedBox(height: 8),
            _buildLabDetail(singleLab),
          ],
          
          if (typeService == 'MULTIPLE' && multipleLab != null && multipleLab.isNotEmpty) ...[
            const SizedBox(height: 12),
            const Text(
              'Danh sách xét nghiệm:',
              style: TextStyle(
                fontSize: 13,
                fontWeight: FontWeight.w600,
                color: Colors.black87,
              ),
            ),
            const SizedBox(height: 8),
            ...multipleLab.map((lab) => Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: _buildLabDetail(lab),
            )),
          ],
        ],
      ),
    );
  }
  
  // View lab result detail
  void _viewLabResultDetail(dynamic labOrderId) async {
    
    if (labOrderId == null) {
      Get.snackbar(
        'Lỗi',
        'Không tìm thấy mã xét nghiệm',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    // Convert to int
    int? id;
    if (labOrderId is int) {
      id = labOrderId;
    } else if (labOrderId is String) {
      id = int.tryParse(labOrderId);
    }
    
    if (id == null) {
      Get.snackbar(
        'Lỗi',
        'Mã xét nghiệm không hợp lệ',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    // Show loading
    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (BuildContext context) {
        return const Center(
          child: CircularProgressIndicator(),
        );
      },
    );

    // Get lab order detail (includes results and images)
    final result = await LabResultService.getLabOrderDetail(id);
    

    // Hide loading
    if (mounted) Navigator.of(context).pop();

    if (result['success'] == true && result['data'] != null) {
      final labOrderData = result['data'];
      
      // Always show dialog, even if no result yet
      // The dialog will handle displaying appropriate message
      _showLabResultDetailDialog(labOrderData);
    } else {
      Get.snackbar(
        'Thông báo',
        result['message'] ?? 'Không thể tải chi tiết xét nghiệm',
        snackPosition: SnackPosition.BOTTOM,
      );
    }
  }

  // Show lab result detail dialog
  void _showLabResultDetailDialog(Map<String, dynamic> labOrderData) {
    // Extract lab order info
    final labResult = labOrderData['labResultResponse'];
    final hasResult = labResult != null;
    
    // Format dates
    String? orderDateFormatted;
    if (labOrderData['orderDate'] != null) {
      try {
        final date = DateTime.parse(labOrderData['orderDate']);
        orderDateFormatted = DateFormat('dd/MM/yyyy HH:mm').format(date);
      } catch (e) {
        orderDateFormatted = labOrderData['orderDate'];
      }
    }
    
    String? resultDateFormatted;
    if (labResult?['date'] != null) {
      try {
        final date = DateTime.parse(labResult['date']);
        resultDateFormatted = DateFormat('dd/MM/yyyy HH:mm').format(date);
      } catch (e) {
        resultDateFormatted = labResult['date'];
      }
    }

    showDialog(
      context: context,
      builder: (context) => Dialog(
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
        ),
        child: Container(
          constraints: const BoxConstraints(maxWidth: 500, maxHeight: 700),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              // Header
              Container(
                padding: const EdgeInsets.all(20),
                decoration: BoxDecoration(
                  color: AppColors.primary,
                  borderRadius: const BorderRadius.only(
                    topLeft: Radius.circular(16),
                    topRight: Radius.circular(16),
                  ),
                ),
                child: Row(
                  children: [
                    const Icon(Icons.science, color: Colors.white, size: 24),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        labOrderData['healthPlanName'] ?? 'Xét nghiệm',
                        style: const TextStyle(
                          fontSize: 18,
                          fontWeight: FontWeight.bold,
                          color: Colors.white,
                        ),
                      ),
                    ),
                    IconButton(
                      onPressed: () => Navigator.pop(context),
                      icon: const Icon(Icons.close, color: Colors.white),
                    ),
                  ],
                ),
              ),
              
              // Content
              Flexible(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.all(20),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      // Lab Order Info
                      _buildSectionTitle('Thông tin xét nghiệm'),
                      _buildDetailRow('Mã xét nghiệm:', labOrderData['code'] ?? 'N/A'),
                      _buildDetailRow('Ngày yêu cầu:', orderDateFormatted ?? 'N/A'),
                      if (labOrderData['doctorPerformed'] != null)
                        _buildDetailRow('Bác sĩ thực hiện:', labOrderData['doctorPerformed']),
                      if (labOrderData['room'] != null)
                        _buildDetailRow('Phòng:', labOrderData['room']),
                      if (labOrderData['status'] != null)
                        _buildDetailRow('Trạng thái:', _formatLabStatus(labOrderData['status'])),
                      if (resultDateFormatted != null)
                        _buildDetailRow('Ngày có kết quả:', resultDateFormatted),
                      
                      const SizedBox(height: 20),
                      
                      // If no result yet, show message
                      if (!hasResult) ...[
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.all(16),
                          decoration: BoxDecoration(
                            color: Colors.orange[50],
                            borderRadius: BorderRadius.circular(12),
                            border: Border.all(color: Colors.orange[200]!),
                          ),
                          child: Column(
                            children: [
                              Icon(
                                Icons.schedule,
                                size: 48,
                                color: Colors.orange[700],
                              ),
                              const SizedBox(height: 12),
                              Text(
                                'Chưa có kết quả xét nghiệm',
                                style: TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.w600,
                                  color: Colors.orange[900],
                                ),
                                textAlign: TextAlign.center,
                              ),
                              const SizedBox(height: 8),
                              Text(
                                'Kết quả xét nghiệm sẽ được cập nhật sau khi hoàn thành',
                                style: TextStyle(
                                  fontSize: 13,
                                  color: Colors.orange[800],
                                ),
                                textAlign: TextAlign.center,
                              ),
                            ],
                          ),
                        ),
                      ],
                      
                      // Result Details (Parameters)
                      if (labResult?['paramResults'] != null && (labResult['paramResults'] as List).isNotEmpty) ...[
                        _buildSectionTitle('Chi tiết các chỉ số'),
                        ...(labResult['paramResults'] as List).map((param) {
                          return _buildParamDetailCard(param);
                        }),
                        const SizedBox(height: 16),
                      ],
                      
                      // Result Details Text
                      if (labResult?['resultDetails'] != null && labResult['resultDetails'].toString().isNotEmpty) ...[
                        _buildSectionTitle('Kết quả chi tiết'),
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.all(12),
                          decoration: BoxDecoration(
                            color: Colors.grey[50],
                            borderRadius: BorderRadius.circular(8),
                            border: Border.all(color: Colors.grey[300]!),
                          ),
                          child: Text(
                            labResult['resultDetails'],
                            style: const TextStyle(fontSize: 14, height: 1.5),
                          ),
                        ),
                        const SizedBox(height: 16),
                      ],
                      
                      // Note
                      if (labResult?['note'] != null && labResult['note'].toString().isNotEmpty) ...[
                        _buildSectionTitle('Ghi chú'),
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.all(12),
                          decoration: BoxDecoration(
                            color: Colors.blue[50],
                            borderRadius: BorderRadius.circular(8),
                            border: Border.all(color: Colors.blue[200]!),
                          ),
                          child: Row(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Icon(Icons.note, size: 20, color: Colors.blue[700]),
                              const SizedBox(width: 8),
                              Expanded(
                                child: Text(
                                  labResult['note'],
                                  style: TextStyle(fontSize: 14, color: Colors.blue[900], height: 1.5),
                                ),
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 16),
                      ],
                      
                      // Explanation
                      if (labResult?['explanation'] != null && labResult['explanation'].toString().isNotEmpty) ...[
                        _buildSectionTitle('Giải thích'),
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.all(12),
                          decoration: BoxDecoration(
                            color: Colors.green[50],
                            borderRadius: BorderRadius.circular(8),
                            border: Border.all(color: Colors.green[200]!),
                          ),
                          child: Row(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Icon(Icons.info_outline, size: 20, color: Colors.green[700]),
                              const SizedBox(width: 8),
                              Expanded(
                                child: Text(
                                  labResult['explanation'],
                                  style: TextStyle(fontSize: 14, color: Colors.green[900], height: 1.5),
                                ),
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 16),
                      ],
                      
                      // Images section - Always show if has result
                      if (hasResult) ...[
                        _buildSectionTitle('Hình ảnh xét nghiệm'),
                        if (labResult['urls'] != null && (labResult['urls'] as List).isNotEmpty) ...[
                          ...(labResult['urls'] as List).map((url) {
                            return _buildImageCard({'url': url});
                          }),
                        ] else ...[
                          // No images available
                          Container(
                            width: double.infinity,
                            padding: const EdgeInsets.all(16),
                            decoration: BoxDecoration(
                              color: Colors.grey[100],
                              borderRadius: BorderRadius.circular(8),
                              border: Border.all(color: Colors.grey[300]!),
                            ),
                            child: Column(
                              children: [
                                Icon(
                                  Icons.image_not_supported,
                                  size: 40,
                                  color: Colors.grey[400],
                                ),
                                const SizedBox(height: 8),
                                Text(
                                  'Xét nghiệm không có hình ảnh',
                                  style: TextStyle(
                                    fontSize: 14,
                                    color: Colors.grey[600],
                                    fontStyle: FontStyle.italic,
                                  ),
                                  textAlign: TextAlign.center,
                                ),
                              ],
                            ),
                          ),
                        ],
                      ],
                      
                      // Close button at bottom
                      const SizedBox(height: 20),
                      SizedBox(
                        width: double.infinity,
                        child: ElevatedButton(
                          onPressed: () => Navigator.pop(context),
                          style: ElevatedButton.styleFrom(
                            backgroundColor: AppColors.primary,
                            padding: const EdgeInsets.symmetric(vertical: 14),
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(8),
                            ),
                          ),
                          child: const Text(
                            'Đóng',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w600,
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
        ),
      ),
    );
  }

  // Build parameter detail card
  Widget _buildParamDetailCard(Map<String, dynamic> param) {
    final rangeStatus = param['rangeStatus']?.toString().toUpperCase() ?? 'CHUA_XAC_DINH';
    Color statusColor = Colors.grey;
    IconData statusIcon = Icons.info;
    
    switch (rangeStatus) {
      case 'CAO':
        statusColor = Colors.red;
        statusIcon = Icons.arrow_upward;
        break;
      case 'THAP':
        statusColor = Colors.orange;
        statusIcon = Icons.arrow_downward;
        break;
      case 'TRUNG_BINH':
        statusColor = Colors.green;
        statusIcon = Icons.check_circle;
        break;
    }
    
    return Container(
      margin: const EdgeInsets.only(bottom: 12),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: statusColor.withOpacity(0.3)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  param['name'] ?? 'N/A',
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
              Icon(statusIcon, size: 16, color: statusColor),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Giá trị thực tế',
                      style: TextStyle(fontSize: 11, color: Colors.grey),
                    ),
                    Text(
                      '${param['value'] ?? 'N/A'} ${param['unit'] ?? ''}',
                      style: TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w600,
                        color: statusColor,
                      ),
                    ),
                  ],
                ),
              ),
              if (param['range'] != null) ...[
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const Text(
                        'Khoảng tham chiếu',
                        style: TextStyle(fontSize: 11, color: Colors.grey),
                      ),
                      Text(
                        param['range'],
                        style: const TextStyle(
                          fontSize: 12,
                          color: Colors.black87,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ],
          ),
        ],
      ),
    );
  }

  // Build image card
  Widget _buildImageCard(Map<String, dynamic> image) {
    final imageUrl = image['url'] as String?;
    
    // Validate URL
    if (imageUrl == null || imageUrl.isEmpty) {
      return Container(
        margin: const EdgeInsets.only(bottom: 12),
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: Colors.red[50],
          borderRadius: BorderRadius.circular(8),
          border: Border.all(color: Colors.red[200]!),
        ),
        child: Row(
          children: [
            Icon(Icons.error_outline, color: Colors.red[400], size: 20),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                'URL hình ảnh không hợp lệ',
                style: TextStyle(
                  fontSize: 12,
                  color: Colors.red[700],
                ),
              ),
            ),
          ],
        ),
      );
    }
    
    // Check if URL is valid format
    bool isValidUrl = false;
    try {
      final uri = Uri.parse(imageUrl);
      isValidUrl = uri.hasScheme && (uri.scheme == 'http' || uri.scheme == 'https');
    } catch (e) {
      isValidUrl = false;
    }
    
    if (!isValidUrl) {
      return Container(
        margin: const EdgeInsets.only(bottom: 12),
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: Colors.orange[50],
          borderRadius: BorderRadius.circular(8),
          border: Border.all(color: Colors.orange[200]!),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(Icons.warning_amber, color: Colors.orange[700], size: 20),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    'Định dạng URL không hợp lệ',
                    style: TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                      color: Colors.orange[900],
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              imageUrl,
              style: TextStyle(
                fontSize: 10,
                color: Colors.orange[700],
                fontStyle: FontStyle.italic,
              ),
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
            ),
          ],
        ),
      );
    }
    
    return Container(
      margin: const EdgeInsets.only(bottom: 12),
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: Colors.grey[300]!),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          InkWell(
            onTap: () => _showFullScreenImage(imageUrl),
            borderRadius: const BorderRadius.vertical(top: Radius.circular(8)),
            child: Stack(
              alignment: Alignment.center,
              children: [
                ClipRRect(
                  borderRadius: const BorderRadius.vertical(top: Radius.circular(8)),
                  child: Image.network(
                    imageUrl,
                    width: double.infinity,
                    height: 200,
                    fit: BoxFit.cover,
                    errorBuilder: (context, error, stackTrace) {
                      return Container(
                        height: 200,
                        color: Colors.red[50],
                        child: Center(
                          child: Padding(
                            padding: const EdgeInsets.all(16),
                            child: Column(
                              mainAxisAlignment: MainAxisAlignment.center,
                              children: [
                                Icon(Icons.broken_image, size: 50, color: Colors.red[300]),
                                const SizedBox(height: 8),
                                Text(
                                  'Không thể tải hình ảnh',
                                  style: TextStyle(
                                    color: Colors.red[700],
                                    fontSize: 13,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                                const SizedBox(height: 4),
                                Text(
                                  'URL có thể không tồn tại hoặc không truy cập được',
                                  style: TextStyle(
                                    color: Colors.red[600],
                                    fontSize: 11,
                                  ),
                                  textAlign: TextAlign.center,
                                ),
                              ],
                            ),
                          ),
                        ),
                      );
                    },
                    loadingBuilder: (context, child, loadingProgress) {
                      if (loadingProgress == null) return child;
                      return Container(
                        height: 200,
                        color: Colors.grey[100],
                        child: Center(
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              CircularProgressIndicator(
                                value: loadingProgress.expectedTotalBytes != null
                                    ? loadingProgress.cumulativeBytesLoaded /
                                        loadingProgress.expectedTotalBytes!
                                    : null,
                                color: AppColors.primary,
                              ),
                              const SizedBox(height: 8),
                              Text(
                                loadingProgress.expectedTotalBytes != null
                                    ? '${(loadingProgress.cumulativeBytesLoaded / loadingProgress.expectedTotalBytes! * 100).toStringAsFixed(0)}%'
                                    : 'Đang tải...',
                                style: TextStyle(
                                  fontSize: 12,
                                  color: Colors.grey[600],
                                ),
                              ),
                            ],
                          ),
                        ),
                      );
                    },
                  ),
                ),
                // Zoom icon overlay - only show when image loaded successfully
                Positioned(
                  bottom: 8,
                  right: 8,
                  child: Container(
                    padding: const EdgeInsets.all(8),
                    decoration: BoxDecoration(
                      color: Colors.black.withOpacity(0.6),
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: const Icon(
                      Icons.zoom_in,
                      color: Colors.white,
                      size: 20,
                    ),
                  ),
                ),
              ],
            ),
          ),
          Container(
            padding: const EdgeInsets.all(8),
            decoration: BoxDecoration(
              color: Colors.grey[50],
              borderRadius: const BorderRadius.vertical(bottom: Radius.circular(8)),
            ),
            child: Row(
              children: [
                Icon(Icons.touch_app, size: 14, color: AppColors.primary),
                const SizedBox(width: 6),
                Expanded(
                  child: Text(
                    'Nhấn để xem ảnh phóng to',
                    style: TextStyle(
                      fontSize: 11,
                      color: AppColors.primary,
                      fontWeight: FontWeight.w500,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
  
  // Show full screen image
  void _showFullScreenImage(String imageUrl) {
    showDialog(
      context: context,
      barrierColor: Colors.black87,
      builder: (context) => Dialog(
        backgroundColor: Colors.transparent,
        insetPadding: const EdgeInsets.all(10),
        child: Stack(
          alignment: Alignment.center,
          children: [
            // Image
            InteractiveViewer(
              panEnabled: true,
              boundaryMargin: const EdgeInsets.all(20),
              minScale: 0.5,
              maxScale: 4,
              child: Image.network(
                imageUrl,
                fit: BoxFit.contain,
                errorBuilder: (context, error, stackTrace) {
                  return Container(
                    constraints: const BoxConstraints(
                      maxWidth: 300,
                      minHeight: 200,
                    ),
                    padding: const EdgeInsets.all(32),
                    decoration: BoxDecoration(
                      color: Colors.grey[900],
                      borderRadius: BorderRadius.circular(16),
                      border: Border.all(color: Colors.red[700]!, width: 2),
                    ),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(Icons.broken_image, size: 64, color: Colors.red[300]),
                        const SizedBox(height: 16),
                        const Text(
                          'Không thể tải hình ảnh',
                          style: TextStyle(
                            color: Colors.white,
                            fontSize: 16,
                            fontWeight: FontWeight.bold,
                          ),
                        ),
                        const SizedBox(height: 8),
                        Text(
                          'URL: $imageUrl',
                          style: const TextStyle(
                            color: Colors.white60,
                            fontSize: 11,
                          ),
                          textAlign: TextAlign.center,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                        ),
                        const SizedBox(height: 16),
                        ElevatedButton.icon(
                          onPressed: () => Navigator.pop(context),
                          icon: const Icon(Icons.close, size: 18),
                          label: const Text('Đóng'),
                          style: ElevatedButton.styleFrom(
                            backgroundColor: Colors.red[700],
                            foregroundColor: Colors.white,
                          ),
                        ),
                      ],
                    ),
                  );
                },
                loadingBuilder: (context, child, loadingProgress) {
                  if (loadingProgress == null) return child;
                  return Container(
                    constraints: const BoxConstraints(minHeight: 200),
                    padding: const EdgeInsets.all(40),
                    child: Center(
                      child: Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          CircularProgressIndicator(
                            value: loadingProgress.expectedTotalBytes != null
                                ? loadingProgress.cumulativeBytesLoaded /
                                    loadingProgress.expectedTotalBytes!
                                : null,
                            color: Colors.white,
                            strokeWidth: 3,
                          ),
                          const SizedBox(height: 16),
                          Text(
                            loadingProgress.expectedTotalBytes != null
                                ? '${(loadingProgress.cumulativeBytesLoaded / loadingProgress.expectedTotalBytes! * 100).toStringAsFixed(0)}% - Đang tải hình ảnh...'
                                : 'Đang tải hình ảnh...',
                            style: const TextStyle(
                              color: Colors.white70,
                              fontSize: 14,
                            ),
                          ),
                        ],
                      ),
                    ),
                  );
                },
              ),
            ),
            // Close button
            Positioned(
              top: 0,
              right: 0,
              child: IconButton(
                icon: Container(
                  padding: const EdgeInsets.all(8),
                  decoration: BoxDecoration(
                    color: Colors.black.withOpacity(0.7),
                    shape: BoxShape.circle,
                    border: Border.all(color: Colors.white24, width: 1),
                  ),
                  child: const Icon(Icons.close, color: Colors.white, size: 24),
                ),
                onPressed: () => Navigator.pop(context),
              ),
            ),
            // Hint text
            Positioned(
              bottom: 20,
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 10),
                decoration: BoxDecoration(
                  color: Colors.black.withOpacity(0.7),
                  borderRadius: BorderRadius.circular(25),
                  border: Border.all(color: Colors.white24, width: 1),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(Icons.pinch, color: Colors.white70, size: 16),
                    const SizedBox(width: 8),
                    const Text(
                      'Pinch để zoom • Kéo để di chuyển',
                      style: TextStyle(
                        color: Colors.white70,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildLabDetail(Map<String, dynamic> lab) {
    String? createdAtFormatted;
    if (lab['createdAt'] != null) {
      try {
        final date = DateTime.parse(lab['createdAt']);
        createdAtFormatted = DateFormat('dd/MM/yyyy HH:mm').format(date);
      } catch (e) {
        createdAtFormatted = lab['createdAt'];
      }
    }
    
    final labStatus = lab['status']?.toString().toUpperCase() ?? '';
    final hasResult = labStatus == 'HOAN_THANH' || labStatus == 'COMPLETED';
    
    return Container(
      padding: const EdgeInsets.all(10),
      decoration: BoxDecoration(
        color: Colors.grey[50],
        borderRadius: BorderRadius.circular(6),
        border: Border.all(color: Colors.grey[200]!),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
        Expanded(
                child: Text(
                  lab['name'] ?? 'Xét nghiệm',
                  style: const TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w500,
                    color: Colors.black87,
                  ),
                ),
              ),
              if (lab['status'] != null)
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
              decoration: BoxDecoration(
                    color: _getLabStatusColor(lab['status']).withOpacity(0.1),
                    borderRadius: BorderRadius.circular(4),
              ),
                child: Text(
                    _formatLabStatus(lab['status']),
                  style: TextStyle(
                      fontSize: 10,
                      fontWeight: FontWeight.w600,
                      color: _getLabStatusColor(lab['status']),
                    ),
                  ),
                ),
            ],
          ),
          if (lab['code'] != null) ...[
            const SizedBox(height: 4),
            Text(
              'Mã: ${lab['code']}',
              style: const TextStyle(
                fontSize: 11,
                    color: Colors.grey,
              ),
            ),
          ],
          if (lab['doctorPerforming'] != null) ...[
            const SizedBox(height: 4),
            Text(
              'BS thực hiện: ${lab['doctorPerforming']}',
              style: const TextStyle(
                fontSize: 11,
                color: Colors.grey,
              ),
            ),
          ],
          if (lab['room'] != null) ...[
            const SizedBox(height: 4),
            Text(
              'Phòng: ${lab['room']}',
              style: const TextStyle(
                fontSize: 11,
                color: Colors.grey,
          ),
        ),
      ],
          if (createdAtFormatted != null) ...[
            const SizedBox(height: 4),
            Text(
              'Ngày tạo: $createdAtFormatted',
              style: const TextStyle(
                fontSize: 11,
                color: Colors.grey,
              ),
            ),
          ],
          
          // View Detail Button - Always show if has ID
          if (lab['id'] != null) ...[
            const SizedBox(height: 8),
            SizedBox(
              width: double.infinity,
              child: OutlinedButton.icon(
                onPressed: () => _viewLabResultDetail(lab['id']),
                icon: Icon(
                  hasResult ? Icons.science : Icons.info_outline, 
                  size: 14, 
                  color: AppColors.primary,
                ),
                label: Text(
                  hasResult ? 'Xem kết quả xét nghiệm' : 'Xem chi tiết xét nghiệm',
                  style: TextStyle(
                    fontSize: 11,
                    color: AppColors.primary,
                  ),
                ),
                style: OutlinedButton.styleFrom(
                  padding: const EdgeInsets.symmetric(vertical: 6, horizontal: 8),
                  side: BorderSide(color: AppColors.primary, width: 1),
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(6),
                  ),
                ),
              ),
            ),
          ],
        ],
      ),
    );
  }
  
  Color _getStatusColor(String? status) {
    if (status == null) return Colors.grey;
    switch (status.toUpperCase()) {
      case 'DA_THANH_TOAN':
      case 'PAID':
        return Colors.green;
      case 'CHUA_THANH_TOAN':
      case 'UNPAID':
        return Colors.orange;
      default:
        return Colors.grey;
    }
  }
  
  String _formatPaymentStatus(String? status) {
    if (status == null) return 'N/A';
    switch (status.toUpperCase()) {
      case 'DA_THANH_TOAN':
      case 'PAID':
        return 'Đã thanh toán';
      case 'CHUA_THANH_TOAN':
      case 'UNPAID':
        return 'Chưa thanh toán';
      case 'THANH_TOAN_MOT_PHAN':
        return 'Thanh toán một phần'; // MOBILE-SYNC-3: nhãn theo web
      default:
        return status;
    }
  }
  
  Color _getLabStatusColor(String? status) {
    if (status == null) return Colors.grey;
    switch (status.toUpperCase()) {
      case 'HOAN_THANH':
      case 'COMPLETED':
        return Colors.green;
      case 'DANG_THUC_HIEN':
      case 'CHO_KET_QUA':
      case 'PROCESSING':
        return Colors.blue;
      case 'CHO_THUC_HIEN':
      case 'PENDING':
        return Colors.orange;
      case 'HUY_BO':
      case 'CANCELLED':
        return Colors.red;
      default:
        return Colors.grey;
    }
  }
  
  String _formatLabStatus(String? status) {
    if (status == null) return 'N/A';
    switch (status.toUpperCase()) {
      case 'HOAN_THANH':
      case 'COMPLETED':
        return 'Hoàn thành';
      case 'DANG_THUC_HIEN':
        return 'Đang thực hiện';
      case 'CHO_KET_QUA':
        return 'Chờ kết quả';
      case 'PROCESSING':
        return 'Đang xử lý';
      case 'CHO_THUC_HIEN':
      case 'PENDING':
        return 'Chờ thực hiện';
      case 'HUY_BO':
      case 'CANCELLED':
        return 'Đã hủy';
      default:
        return status;
    }
  }

  Widget _buildDetailRow(String label, String value) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            label,
            style: const TextStyle(
              fontSize: 14,
              fontWeight: FontWeight.w600,
              color: Colors.black87,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            value,
            style: const TextStyle(
              fontSize: 14,
              color: Colors.grey,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildMedicineDetailCard(Map<String, dynamic> detail) {
    final medicine = detail['medicineResponse'];
    final medicineName = medicine?['name'] ?? 'N/A';
    final quantity = detail['quantity'];
    final usageInstructions = detail['usageInstructions'];
    
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: Colors.grey[300]!),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                padding: const EdgeInsets.all(6),
                decoration: BoxDecoration(
                  color: Colors.blue[50],
                  borderRadius: BorderRadius.circular(6),
                ),
                child: Icon(Icons.medication_liquid, color: Colors.blue[700], size: 18),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      medicineName,
                      style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: Colors.black87),
                    ),
                    if (quantity != null)
                      Text(
                        'Số lượng: $quantity',
                        style: TextStyle(fontSize: 12, color: Colors.grey[600]),
                      ),
                  ],
                ),
              ),
            ],
          ),
          if (usageInstructions != null && usageInstructions.toString().isNotEmpty) ...[
            const SizedBox(height: 8),
            Container(
              padding: const EdgeInsets.all(8),
              decoration: BoxDecoration(
                color: Colors.amber[50],
                borderRadius: BorderRadius.circular(6),
              ),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Icon(Icons.info_outline, size: 16, color: Colors.amber[700]),
                  const SizedBox(width: 6),
                  Expanded(
                    child: Text(
                      usageInstructions,
                      style: TextStyle(fontSize: 11, color: Colors.grey[800]),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }

  String _formatRecordStatus(String? status) {
    if (status == null) return 'N/A';
    
    switch (status.toUpperCase()) {
      case 'COMPLETED':
      case 'HOAN_THANH':
        return 'Hoàn thành';
      case 'PENDING':
      case 'CHO_KHAM':
        return 'Chờ khám';
      case 'IN_PROGRESS':
      case 'DANG_KHAM':
        return 'Đang khám';
      case 'CANCELLED':
      case 'HUY':
        return 'Đã hủy';
      default:
        return status;
    }
  }

  // Show edit dialog
  void _showEditDialog() {
    if (_patientInfo == null) return;

    // Controllers for editing
    final nameController = TextEditingController(text: _patientInfo!['name']);
    final phoneController = TextEditingController(text: _patientInfo!['phone']);
    final emailController = TextEditingController(text: _patientInfo!['email'] == 'Chưa cập nhật' ? '' : _patientInfo!['email']);
    final addressController = TextEditingController(text: _patientInfo!['address'] == 'Chưa cập nhật' ? '' : _patientInfo!['address']);
    final cccdController = TextEditingController(text: _patientInfo!['id_number'] == 'Chưa cập nhật' ? '' : _patientInfo!['id_number']);
    final weightController = TextEditingController(text: _patientInfo!['weight'] == 'Chưa cập nhật' ? '' : _patientInfo!['weight']);
    final heightController = TextEditingController(text: _patientInfo!['height'] == 'Chưa cập nhật' ? '' : _patientInfo!['height']);
    final bloodTypeController = TextEditingController(text: _patientInfo!['bloodType'] == 'Chưa cập nhật' ? '' : _patientInfo!['bloodType']);
    
    DateTime? selectedDate;
    if (_patientInfo!['dobRaw'] != null) {
      try {
        selectedDate = DateTime.parse(_patientInfo!['dobRaw']);
      } catch (e) {
        selectedDate = null;
      }
    }
    
    String? selectedGender = _patientInfo!['genderRaw'];

    showDialog(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, setDialogState) {
          return AlertDialog(
            title: const Text('Chỉnh sửa thông tin'),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  // Name
                  TextField(
                    controller: nameController,
                    decoration: const InputDecoration(
                      labelText: 'Họ và tên',
                      border: OutlineInputBorder(),
                    ),
                  ),
                  const SizedBox(height: 16),
                  
                  // Date of birth
                  InkWell(
                    onTap: () async {
                      final picked = await showDatePicker(
                        context: context,
                        initialDate: selectedDate ?? DateTime.now(),
                        firstDate: DateTime(1900),
                        lastDate: DateTime.now(),
                      );
                      if (picked != null) {
                        setDialogState(() {
                          selectedDate = picked;
                        });
                      }
                    },
                    child: InputDecorator(
                      decoration: const InputDecoration(
                        labelText: 'Ngày sinh',
                        border: OutlineInputBorder(),
                      ),
                      child: Text(
                        selectedDate != null
                            ? DateFormat('dd/MM/yyyy').format(selectedDate!)
                            : 'Chọn ngày sinh',
                      ),
                    ),
                  ),
                  const SizedBox(height: 16),
                  
                  // Gender
                  DropdownButtonFormField<String>(
                    value: selectedGender,
                    decoration: const InputDecoration(
                      labelText: 'Giới tính',
                      border: OutlineInputBorder(),
                    ),
                    items: const [
                      DropdownMenuItem(value: 'NAM', child: Text('Nam')),
                      DropdownMenuItem(value: 'NU', child: Text('Nữ')),
                      DropdownMenuItem(value: 'KHAC', child: Text('Khác')),
                    ],
                    onChanged: (value) {
                      setDialogState(() {
                        selectedGender = value;
                      });
                    },
                  ),
                  const SizedBox(height: 16),
                  
                  // Phone (read-only)
                  TextField(
                    controller: phoneController,
                    decoration: const InputDecoration(
                      labelText: 'Số điện thoại',
                      border: OutlineInputBorder(),
                    ),
                    enabled: false,
                  ),
                  const SizedBox(height: 16),
                  
                  // Email
                  TextField(
                    controller: emailController,
                    decoration: const InputDecoration(
                      labelText: 'Email',
                      border: OutlineInputBorder(),
                    ),
                    keyboardType: TextInputType.emailAddress,
                  ),
                  const SizedBox(height: 16),
                  
                  // Address
                  TextField(
                    controller: addressController,
                    decoration: const InputDecoration(
                      labelText: 'Địa chỉ',
                      border: OutlineInputBorder(),
                    ),
                    maxLines: 2,
                  ),
                  const SizedBox(height: 16),
                  
                  // CCCD
                  TextField(
                    controller: cccdController,
                    decoration: const InputDecoration(
                      labelText: 'CCCD/CMND',
                      border: OutlineInputBorder(),
                    ),
                    keyboardType: TextInputType.number,
                  ),
                  const SizedBox(height: 16),
                  
                  // Weight
                  TextField(
                    controller: weightController,
                    decoration: const InputDecoration(
                      labelText: 'Cân nặng (kg)',
                      border: OutlineInputBorder(),
                      suffixText: 'kg',
                    ),
                    keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  ),
                  const SizedBox(height: 16),
                  
                  // Height
                  TextField(
                    controller: heightController,
                    decoration: const InputDecoration(
                      labelText: 'Chiều cao (cm)',
                      border: OutlineInputBorder(),
                      suffixText: 'cm',
                    ),
                    keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  ),
                  const SizedBox(height: 16),
                  
                  // Blood Type
                  TextField(
                    controller: bloodTypeController,
                    decoration: const InputDecoration(
                      labelText: 'Nhóm máu',
                      border: OutlineInputBorder(),
                      hintText: 'Ví dụ: O, A, B, AB',
                    ),
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context),
                child: const Text('Hủy'),
              ),
              ElevatedButton(
                onPressed: () => _handleSaveEdit(
      context,
                  nameController.text,
                  selectedDate,
                  selectedGender,
                  phoneController.text,
                  emailController.text,
                  addressController.text,
                  cccdController.text,
                  weightController.text,
                  heightController.text,
                  bloodTypeController.text,
                ),
                style: ElevatedButton.styleFrom(
                  backgroundColor: AppColors.primary,
                ),
                child: const Text('Lưu'),
              ),
            ],
          );
        },
      ),
    );
  }

  // Handle save edit
  Future<void> _handleSaveEdit(
    BuildContext dialogContext,
    String name,
    DateTime? birth,
    String? gender,
    String phone,
    String email,
    String address,
    String cccd,
    String weight,
    String height,
    String bloodType,
  ) async {
    // Validate
    if (name.trim().isEmpty) {
      Get.snackbar('Lỗi', 'Vui lòng nhập họ tên', snackPosition: SnackPosition.BOTTOM);
      return;
    }

    if (birth == null) {
      Get.snackbar('Lỗi', 'Vui lòng chọn ngày sinh', snackPosition: SnackPosition.BOTTOM);
      return;
    }

    if (gender == null) {
      Get.snackbar('Lỗi', 'Vui lòng chọn giới tính', snackPosition: SnackPosition.BOTTOM);
      return;
    }

    // Validate email if provided
    if (email.trim().isNotEmpty) {
      final emailRegex = RegExp(r'^[\w-\.]+@([\w-]+\.)+[\w-]{2,4}$');
      if (!emailRegex.hasMatch(email.trim())) {
        Get.snackbar('Lỗi', 'Email không hợp lệ', snackPosition: SnackPosition.BOTTOM);
        return;
      }
    }

    // Validate weight and height if provided
    double? weightValue;
    if (weight.trim().isNotEmpty) {
      try {
        weightValue = double.parse(weight.trim());
        if (weightValue <= 0) {
          Get.snackbar('Lỗi', 'Cân nặng phải lớn hơn 0', snackPosition: SnackPosition.BOTTOM);
          return;
        }
      } catch (e) {
        Get.snackbar('Lỗi', 'Cân nặng không hợp lệ', snackPosition: SnackPosition.BOTTOM);
        return;
      }
    }

    double? heightValue;
    if (height.trim().isNotEmpty) {
      try {
        heightValue = double.parse(height.trim());
        if (heightValue <= 0) {
          Get.snackbar('Lỗi', 'Chiều cao phải lớn hơn 0', snackPosition: SnackPosition.BOTTOM);
          return;
        }
      } catch (e) {
        Get.snackbar('Lỗi', 'Chiều cao không hợp lệ', snackPosition: SnackPosition.BOTTOM);
        return;
      }
    }

    // Prepare update data
    final updateData = {
      'id': _patientInfo!['id'],
      'fullName': name.trim(),
      'birth': DateFormat('yyyy-MM-dd').format(birth),
      'gender': gender,
      'phone': phone,
      'email': email.trim().isNotEmpty ? email.trim() : null,
      'address': address.trim().isNotEmpty ? address.trim() : null,
      'cccd': cccd.trim().isNotEmpty ? cccd.trim() : null,
      'weight': weightValue,
      'height': heightValue,
      'bloodType': bloodType.trim().isNotEmpty ? bloodType.trim() : null,
    };

    // Show loading
    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (BuildContext context) {
        return const Center(
          child: CircularProgressIndicator(),
        );
      },
    );

    // Call API
    final result = await PatientService.updatePatient(updateData);

    // Hide loading
    if (mounted) Navigator.of(context).pop();

    // Close dialog
    Navigator.pop(dialogContext);

    if (result['success'] == true) {
      Get.snackbar(
        'Thành công',
        'Cập nhật thông tin thành công',
        snackPosition: SnackPosition.BOTTOM,
        backgroundColor: Colors.green.withOpacity(0.8),
        colorText: Colors.white,
      );
      
      // Reload data
      await _loadPatientInfo();
      await _loadVitalSigns(); // Reload vital signs to reflect new BMI if weight/height changed
    } else {
      Get.snackbar(
        'Lỗi',
        result['message'] ?? 'Cập nhật thông tin thất bại',
        snackPosition: SnackPosition.BOTTOM,
        backgroundColor: Colors.red.withOpacity(0.8),
        colorText: Colors.white,
      );
    }
  }

}