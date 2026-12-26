import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'dart:async';
import '../../utils/app_colors.dart';
import '../payment/appointment_payment_screen.dart';
import '../../controllers/schedule_screen_controller.dart';
import '../booking/booking_type_selection_screen.dart';
import '../patient/patient_selection_screen.dart';
import '../schedule/my_package_appointments_screen.dart';
import '../../services/clinic_booking_service.dart';
import '../../services/package_booking_service.dart';
import '../../utils/clinic_booking_rules.dart';
import '../../utils/package_booking_rules.dart' show dayText;

class ScheduleScreen extends StatefulWidget {
  const ScheduleScreen({super.key});

  @override
  State<ScheduleScreen> createState() => _ScheduleScreenState();
}

class _ScheduleScreenState extends State<ScheduleScreen> with SingleTickerProviderStateMixin {
  late TabController _tabController;
  bool _isLoading = false;
  
  // Appointments data
  List<dynamic> _confirmedAppointments = [];
  List<dynamic> _completedAppointments = [];
  List<dynamic> _noShowAppointments = [];
  List<dynamic> _cancelledAppointments = [];
  
  // WebSocket and Controller
  late ScheduleScreenController _controller;
  
  @override
  void initState() {
    super.initState();
    // Bỏ tab "Chờ thanh toán" khỏi giao diện → còn 4 tab
    _tabController = TabController(length: 4, vsync: this);
    
    // Initialize controller
    _controller = Get.put(ScheduleScreenController());
    
    // Listen to controller changes
    _controller.currentTabIndex.listen((index) {
      if (_tabController.index != index) {
        _tabController.animateTo(index);
      }
    });
    
    // Listen to auto refresh flag
    _controller.shouldAutoRefresh.listen((shouldRefresh) {
      if (shouldRefresh) {
        _loadAppointments();
        _controller.resetAutoRefresh();
      }
    });
    
    _loadAppointments();
  }
  
  // MOBILE-SYNC-4: bỏ đăng ký /topic/appointments chung (Java không phát tới đích này). Sự kiện thanh toán của từng lịch
  // được nghe ở màn chi tiết (AppointmentPaymentScreen, /topic/appointments.{id}) như web PaymentPage.

  // MOBILE-SYNC-2: "Lịch của tôi" = GET /appointments/me (hồ sơ chính) + GET /appointments/packages (lịch gói của mọi hồ sơ
  // liên kết), gộp và bỏ trùng lịch gói (mergeMyAppointments). Danh mục /specialty-services chỉ để biết lịch dịch vụ nào hủy được.
  String? _loadError;

  Future<void> _loadAppointments() async {
    setState(() => _isLoading = true);
    try {
      final results = await Future.wait([
        ClinicBookingService.getMyAppointments(),
        PackageBookingService.getMyPackageAppointments(),
        ClinicBookingService.getSpecialtyServices(),
      ]);
      final me = results[0];
      final pk = results[1];
      final catalog = results[2];
      final specialtyIds = {for (final c in catalog.data ?? const <Map<String, dynamic>>[]) if (c['id'] is int) c['id'] as int};
      final merged = mergeMyAppointments(me.data ?? const [], pk.data ?? const [], specialtyIds);
      final rows = merged.map(_toRow).toList();
      if (!mounted) return;
      setState(() {
        _loadError = !me.ok && !pk.ok
            ? (me.error ?? 'Không tải được lịch hẹn')
            : (!me.ok || !pk.ok ? 'Một phần lịch hẹn chưa tải được. Kéo xuống để tải lại.' : null);
        _confirmedAppointments = rows.where((r) => r['status'] == 'DA_XAC_NHAN').toList();
        _completedAppointments = rows.where((r) => r['status'] == 'HOAN_THANH').toList();
        _noShowAppointments = rows.where((r) => r['status'] == 'KHONG_DEN').toList();
        _cancelledAppointments = rows.where((r) => r['status'] == 'HUY').toList();
      });
    } finally {
      if (mounted) setState(() => _isLoading = false);
    }
  }

  /// Dòng hiển thị: giữ dạng map cũ của thẻ lịch, kèm bản ghi đã chuẩn hóa ở khóa '_m'.
  Map<String, dynamic> _toRow(MyAppointment m) => {
        'id': m.id,
        'status': m.status,
        'date': m.date,
        'time': m.time,
        'symptoms': m.raw['symptoms'],
        'patientResponse': {'fullName': m.patientName},
        '_m': m,
      };

  Future<void> _cancel(MyAppointment m) async {
    final reason = await showDialog<String>(
      context: context,
      builder: (_) => CancelReasonDialog(summary: '${m.title} · ${dayText(m.date)} lúc ${m.time}'),
    );
    if (reason == null || !mounted) return;
    final r = await PackageBookingService.cancel(m.id, reason: reason);
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(
      content: Text(r.ok ? 'Đã hủy lịch.' : (r.error ?? 'Không hủy được lịch.')),
      backgroundColor: r.ok ? AppColors.success : AppColors.error,
    ));
    await _loadAppointments();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      body: Container(
        decoration: BoxDecoration(
          gradient: LinearGradient(
            colors: AppColors.blueGradient,
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
          ),
        ),
        child: SafeArea(
          child: Column(
            children: [
              // Header
              Padding(
                padding: const EdgeInsets.all(20),
                child: Center(
                  child: const Text(
                    'Lịch hẹn',
                    style: TextStyle(
                      fontSize: 24,
                      fontWeight: FontWeight.w700,
                      color: Colors.white,
                    ),
                  ),
                ),
              ),
              // MOBILE-SYNC-1: lối vào lịch gói khám (GET /appointments/packages, có hủy lịch)
              Padding(
                padding: const EdgeInsets.fromLTRB(12, 0, 12, 10),
                child: SizedBox(
                  width: double.infinity,
                  child: ElevatedButton.icon(
                    key: const Key('open-my-package-appointments'),
                    style: ElevatedButton.styleFrom(
                      backgroundColor: Colors.white,
                      foregroundColor: AppColors.primary,
                    ),
                    icon: const Icon(Icons.inventory_2),
                    label: const Text('Lịch gói của tôi'),
                    onPressed: () => Navigator.push(
                      context,
                      MaterialPageRoute(builder: (_) => const MyPackageAppointmentsScreen()),
                    ),
                  ),
                ),
              ),
              
              // Tab bar
              Container(
                margin: const EdgeInsets.symmetric(horizontal: 12),
                height: 44,
                decoration: BoxDecoration(
                  color: Colors.white.withOpacity(0.15),
                  borderRadius: BorderRadius.circular(22),
                ),
                child: TabBar(
                  controller: _tabController,
                  isScrollable: false, // 4 tab giãn đều trong khung
                  // Bỏ tabAlignment để tránh cảnh báo khi isScrollable=false
                  labelPadding: EdgeInsets.zero,
                  indicatorPadding: const EdgeInsets.symmetric(horizontal: 6),
                  indicatorSize: TabBarIndicatorSize.tab, // Indicator rộng bằng tab
                  indicator: BoxDecoration(
                    color: Colors.white,
                    borderRadius: BorderRadius.circular(22),
                  ),
                  labelColor: AppColors.primary,
                  unselectedLabelColor: Colors.white,
                  labelStyle: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                  ),
                  unselectedLabelStyle: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w500,
                  ),
                  tabs: [
                    Tab(
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.center,
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          const Flexible(
                            child: Text(
                              'Đã xác nhận',
                              style: TextStyle(fontSize: 13),
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                          if (_confirmedAppointments.isNotEmpty) ...[
                            const SizedBox(width: 4),
                            Container(
                              width: 20,
                              height: 20,
                              decoration: const BoxDecoration(
                                color: AppColors.success,
                                shape: BoxShape.circle,
                              ),
                              child: Center(
                                child: Text(
                                  '${_confirmedAppointments.length}',
                                  style: const TextStyle(
                                    fontSize: 12,
                                    fontWeight: FontWeight.w600,
                                    color: Colors.white,
                                  ),
                                ),
                              ),
                            ),
                          ],
                        ],
                      ),
                    ),
                    Tab(
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.center,
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          const Flexible(
                            child: Text(
                              'Đã tiếp nhận', // MOBILE-SYNC-2: nhãn HOAN_THANH theo web
                              style: TextStyle(fontSize: 13),
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                          if (_completedAppointments.isNotEmpty) ...[
                            const SizedBox(width: 4),
                            Container(
                              width: 20,
                              height: 20,
                              decoration: BoxDecoration(
                                color: AppColors.grey,
                                shape: BoxShape.circle,
                              ),
                              child: Center(
                                child: Text(
                                  '${_completedAppointments.length}',
                                  style: const TextStyle(
                                    fontSize: 12,
                                    fontWeight: FontWeight.w600,
                                    color: Colors.white,
                                  ),
                                ),
                              ),
                            ),
                          ],
                        ],
                      ),
                    ),
                    Tab(
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.center,
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          const Flexible(
                            child: Text(
                              'Không đến',
                              style: TextStyle(fontSize: 13),
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                          if (_noShowAppointments.isNotEmpty) ...[
                            const SizedBox(width: 4),
                            Container(
                              width: 20,
                              height: 20,
                              decoration: const BoxDecoration(
                                color: AppColors.error,
                                shape: BoxShape.circle,
                              ),
                              child: Center(
                                child: Text(
                                  '${_noShowAppointments.length}',
                                  style: const TextStyle(
                                    fontSize: 12,
                                    fontWeight: FontWeight.w600,
                                    color: Colors.white,
                                  ),
                                ),
                              ),
                            ),
                          ],
                        ],
                      ),
                    ),
                    Tab(
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.center,
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          const Flexible(
                            child: Text(
                              'Đã hủy',
                              style: TextStyle(fontSize: 13),
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                          if (_cancelledAppointments.isNotEmpty) ...[
                            const SizedBox(width: 4),
                            Container(
                              width: 20,
                              height: 20,
                              decoration: const BoxDecoration(
                                color: AppColors.grey,
                                shape: BoxShape.circle,
                              ),
                              child: Center(
                                child: Text(
                                  '${_cancelledAppointments.length}',
                                  style: const TextStyle(
                                    fontSize: 12,
                                    fontWeight: FontWeight.w600,
                                    color: Colors.white,
                                  ),
                                ),
                              ),
                            ),
                          ],
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              
              const SizedBox(height: 20),
              
              if (_loadError != null)
                Padding(
                  padding: const EdgeInsets.fromLTRB(20, 0, 20, 12),
                  child: Text(_loadError!, key: const Key('my-load-error'), style: const TextStyle(color: Colors.white)),
                ),

              // Tab content
              Expanded(
                child: Container(
                  decoration: const BoxDecoration(
                    color: Colors.white,
                    borderRadius: BorderRadius.only(
                      topLeft: Radius.circular(24),
                      topRight: Radius.circular(24),
                    ),
                  ),
                  child: _isLoading
                    ? const Center(
                        child: CircularProgressIndicator(),
                      )
                    : TabBarView(
                        controller: _tabController,
                        children: [
                          _buildAppointmentList(_confirmedAppointments, 'DA_XAC_NHAN'),
                          _buildAppointmentList(_completedAppointments, 'HOAN_THANH'),
                          _buildAppointmentList(_noShowAppointments, 'KHONG_DEN'),
                          _buildAppointmentList(_cancelledAppointments, 'HUY'),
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

  Widget _buildAppointmentList(List<dynamic> appointments, String status) {
    if (appointments.isEmpty) {
      return _buildEmptyState(status);
    }
    
    return RefreshIndicator(
      onRefresh: _loadAppointments,
      child: ListView.builder(
        padding: const EdgeInsets.all(20),
        itemCount: appointments.length,
        itemBuilder: (context, index) {
          final appointment = appointments[index];
          return _buildAppointmentCard(appointment);
        },
      ),
    );
  }
  
  Widget _buildAppointmentCard(Map<String, dynamic> appointment) {
    // MOBILE-SYNC-2: dữ liệu đã chuẩn hóa (mergeMyAppointments); nhãn trạng thái theo web.
    final MyAppointment m = appointment['_m'] as MyAppointment;
    final String doctorName = m.kind == AppointmentKind.package ? 'Gói: ${m.title}' : m.title;
    final patientName = m.patientName.isEmpty ? 'Bệnh nhân' : m.patientName;
    final appointmentDate = m.date;
    final timeSlot = m.time;
    final reason = m.cancelReason != null ? 'Lý do hủy: ${m.cancelReason}' : (appointment['symptoms'] ?? 'Không có ghi chú');
    final status = m.status;

    // Format date
    String formattedDate = appointmentDate.isEmpty ? '' : dayText(appointmentDate);

    Color statusColor = AppColors.grey;
    final String statusText = appointmentStatusText(status);
    if (status == 'DA_XAC_NHAN') {
      statusColor = AppColors.success;
    } else if (status == 'HOAN_THANH') {
      statusColor = AppColors.primary;
    } else if (status == 'KHONG_DEN') {
      statusColor = AppColors.error;
    }

    return InkWell(
      onTap: () => _openAppointmentDetail(appointment),
      borderRadius: BorderRadius.circular(12),
      child: Container(
        key: Key('my-appt-${m.id}'),
        margin: const EdgeInsets.only(bottom: 16),
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(12),
          boxShadow: [
            BoxShadow(
              color: Colors.black.withOpacity(0.05),
              blurRadius: 10,
              offset: const Offset(0, 2),
            ),
          ],
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
          // Header: Patient name + Doctor name + Status badge
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Patient name
              Text(
                patientName,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: AppColors.primary,
                ),
                overflow: TextOverflow.ellipsis,
              ),
              const SizedBox(height: 4),
              // Doctor name and status
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Expanded(
                    child: Text(
                      doctorName,
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                        color: AppColors.black,
                      ),
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                    decoration: BoxDecoration(
                      color: statusColor.withOpacity(0.1),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Text(
                      statusText,
                      style: TextStyle(
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                        color: statusColor,
                      ),
                    ),
                  ),
                ],
              ),
            ],
          ),
          
          const SizedBox(height: 12),
          
          // Date and time
          Row(
            children: [
              Icon(
                Icons.calendar_today,
                size: 16,
                color: AppColors.grey,
              ),
              const SizedBox(width: 8),
              Flexible(
                child: Text(
                  formattedDate,
                  style: TextStyle(
                    fontSize: 14,
                    color: AppColors.grey,
                  ),
                  overflow: TextOverflow.ellipsis,
                ),
              ),
              const SizedBox(width: 16),
              Icon(
                Icons.access_time,
                size: 16,
                color: AppColors.grey,
              ),
              const SizedBox(width: 8),
              Flexible(
                child: Text(
                  timeSlot,
                  style: TextStyle(
                    fontSize: 14,
                    color: AppColors.grey,
                  ),
                  overflow: TextOverflow.ellipsis,
                ),
              ),
            ],
          ),
          
          const SizedBox(height: 8),
          
          // Reason
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                Icons.note_alt_outlined,
                size: 16,
                color: AppColors.grey,
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  reason,
                  style: TextStyle(
                    fontSize: 14,
                    color: AppColors.grey,
                  ),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
            ],
          ),
          // Chỉ lịch gói và lịch dịch vụ chuyên khoa đang "Đã xác nhận" mới hủy được (theo backend); lịch bác sĩ không có nút.
          if (m.canCancel)
            Align(
              alignment: Alignment.centerRight,
              child: OutlinedButton(
                key: Key('my-cancel-${m.id}'),
                onPressed: () => _cancel(m),
                child: const Text('Hủy lịch'),
              ),
            ),
          ],
        ),
      ),
    );
  }

  void _openAppointmentDetail(Map<String, dynamic> appointment) {
    final patientResponse = appointment['patientResponse'];
    final m = appointment['_m'];
    final doctorText = m is MyAppointment ? (m.kind == AppointmentKind.package ? 'Gói: ${m.title}' : m.title) : 'Khám bệnh';

    showModalBottomSheet(
      context: context,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(16)),
      ),
      builder: (context) {
        return Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(
                      'Chi tiết lịch hẹn',
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                        color: AppColors.black,
                      ),
                    ),
                  ),
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                    decoration: BoxDecoration(
                      color: AppColors.primary.withOpacity(0.08),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Text(
                      appointmentStatusText(appointment['status'] as String?),
                      style: const TextStyle(
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                        color: AppColors.primary,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              Row(
                children: [
                  const Icon(Icons.person_outline, size: 18, color: AppColors.grey),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      patientResponse?['fullName'] ?? 'Bệnh nhân',
                      style: const TextStyle(fontSize: 14, color: AppColors.black),
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  const Icon(Icons.medical_services_outlined, size: 18, color: AppColors.grey),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      doctorText,
                      style: const TextStyle(fontSize: 14, color: AppColors.black),
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  const Icon(Icons.calendar_today, size: 18, color: AppColors.grey),
                  const SizedBox(width: 8),
                  Text(
                    appointment['date'] ?? '',
                    style: const TextStyle(fontSize: 14, color: AppColors.black),
                  ),
                  const SizedBox(width: 16),
                  const Icon(Icons.access_time, size: 18, color: AppColors.grey),
                  const SizedBox(width: 8),
                  Text(
                    appointment['time'] ?? '',
                    style: const TextStyle(fontSize: 14, color: AppColors.black),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              if ((appointment['symptoms'] ?? '').toString().isNotEmpty) ...[
                const Text('Triệu chứng', style: TextStyle(fontSize: 12, color: AppColors.grey)),
                const SizedBox(height: 4),
                Text(
                  appointment['symptoms'],
                  style: const TextStyle(fontSize: 14, color: AppColors.black),
                ),
                const SizedBox(height: 12),
              ],
              Row(
                mainAxisAlignment: MainAxisAlignment.end,
                children: [
                  if (!(m is MyAppointment && m.kind == AppointmentKind.package) && appointment['id'] is int)
                    TextButton.icon(
                      key: const Key('appt-payment-detail'),
                      icon: const Icon(Icons.receipt_long_outlined),
                      label: const Text('Chi tiết & thanh toán'),
                      onPressed: () {
                        Navigator.pop(context);
                        Navigator.push(this.context, MaterialPageRoute(
                            builder: (_) => AppointmentPaymentScreen(appointmentId: appointment['id'] as int)));
                      },
                    ),
                  TextButton(
                    onPressed: () => Navigator.pop(context),
                    child: const Text('Đóng'),
                  ),
                ],
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _buildEmptyState(String status) {
    return SingleChildScrollView(
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          mainAxisSize: MainAxisSize.min,
          children: [
            // Illustration
            Container(
              width: 200,
              height: 200,
              decoration: BoxDecoration(
                color: AppColors.lightGrey,
                borderRadius: BorderRadius.circular(100),
              ),
              child: Stack(
                alignment: Alignment.center,
                children: [
                  // Calendar illustration
                  Container(
                    width: 120,
                    height: 120,
                    decoration: BoxDecoration(
                      color: Colors.white,
                      borderRadius: BorderRadius.circular(16),
                      boxShadow: [
                        BoxShadow(
                          color: Colors.black.withOpacity(0.1),
                          blurRadius: 20,
                          offset: const Offset(0, 10),
                        ),
                      ],
                    ),
                    child: Column(
                      children: [
                        // Calendar header
                        Container(
                          height: 30,
                          decoration: BoxDecoration(
                            gradient: LinearGradient(
                              colors: AppColors.orangeGradient,
                            ),
                            borderRadius: const BorderRadius.only(
                              topLeft: Radius.circular(16),
                              topRight: Radius.circular(16),
                            ),
                          ),
                          child: Row(
                            mainAxisSize: MainAxisSize.min,
                            children: List.generate(4, (index) => Expanded(
                              child: Container(
                                margin: const EdgeInsets.symmetric(horizontal: 2, vertical: 8),
                                decoration: BoxDecoration(
                                  color: Colors.white.withOpacity(0.3),
                                  borderRadius: BorderRadius.circular(2),
                                ),
                              ),
                            )),
                          ),
                        ),
                        
                        // Calendar body
                        Expanded(
                          child: Padding(
                            padding: const EdgeInsets.all(8),
                            child: Column(
                              children: List.generate(3, (row) => Expanded(
                                child: Row(
                                  mainAxisSize: MainAxisSize.min,
                                  children: List.generate(4, (col) => Expanded(
                                    child: Container(
                                      margin: const EdgeInsets.all(1),
                                      decoration: BoxDecoration(
                                        color: AppColors.lightGrey,
                                        borderRadius: BorderRadius.circular(2),
                                      ),
                                    ),
                                  )),
                                ),
                              )),
                            ),
                        ),
                      ),
                    ],
                  ),
                ),
                
                // Magnifying glass
                Positioned(
                  bottom: 20,
                  right: 20,
                  child: Container(
                    width: 60,
                    height: 60,
                    decoration: BoxDecoration(
                      color: AppColors.primary,
                      shape: BoxShape.circle,
                      boxShadow: [
                        BoxShadow(
                          color: AppColors.primary.withOpacity(0.3),
                          blurRadius: 15,
                          offset: const Offset(0, 5),
                        ),
                      ],
                    ),
                    child: const Icon(
                      Icons.search,
                      color: Colors.white,
                      size: 28,
                    ),
                  ),
                ),
              ],
            ),
          ),
          
          const SizedBox(height: 32),
          
          // Empty message
          Text(
            _getEmptyMessage(status),
            style: const TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.w600,
              color: AppColors.black,
            ),
            textAlign: TextAlign.center,
          ),
          
          const SizedBox(height: 32),
          
          // Schedule button
          Container(
            width: double.infinity,
            height: 50,
            decoration: BoxDecoration(
              gradient: LinearGradient(
                colors: AppColors.blueGradient,
              ),
              borderRadius: BorderRadius.circular(25),
            ),
            child: ElevatedButton(
              onPressed: () {
                // Navigate to patient selection first
                Navigator.push(
                  context,
                  MaterialPageRoute(
                    builder: (context) => const PatientSelectionScreen(),
                  ),
                );
              },
              style: ElevatedButton.styleFrom(
                backgroundColor: Colors.transparent,
                shadowColor: Colors.transparent,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(25),
                ),
              ),
              child: const Text(
                'Đặt lịch hẹn',
                style: TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                  color: Colors.white,
                ),
              ),
            ),
          ),
          
          const SizedBox(height: 100), // Space for bottom navigation
          ],
        ),
      ),
    );
  }
  
  String _getEmptyMessage(String status) {
    switch (status) {
      case 'CHO_THANH_TOAN':
        return 'Chưa có lịch hẹn chờ thanh toán';
      case 'DA_XAC_NHAN':
        return 'Chưa có lịch hẹn đã xác nhận';
      case 'HOAN_THANH':
        return 'Chưa có lịch hẹn đã hoàn thành';
      case 'KHONG_DEN':
        return 'Chưa có lịch hẹn không đến';
      case 'HUY':
        return 'Chưa có lịch hẹn đã hủy';
      default:
        return 'Không có lịch hẹn nào!';
    }
  }
  
  /// So sánh ngày tháng của 2 lịch hẹn để sắp xếp
  /// Trả về: -1 nếu a < b, 0 nếu a == b, 1 nếu a > b
  
  @override
  void dispose() {
    // Cancel WebSocket subscription
    _tabController.dispose();
    super.dispose();
  }
}