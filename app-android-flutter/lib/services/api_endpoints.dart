class ApiEndpoints {
  // Địa chỉ backend Java, đặt khi build/chạy: --dart-define=API_BASE_URL=http://10.0.2.2:18080 (Android emulator → máy host).
  // Mặc định localhost cho Flutter web/desktop chạy cùng máy với backend.
  static const String baseUrl = String.fromEnvironment('API_BASE_URL', defaultValue: 'http://localhost:8080');
  static const String apiVersion = '/api';
  static const String fullBaseUrl = '$baseUrl$apiVersion';

  // Authentication endpoints
  static const String sendOtp = '$fullBaseUrl/auth/send-otp'; // Gửi OTP cho đăng nhập
  static const String sendRegisterOtp = '$fullBaseUrl/auth/register-otp'; // Gửi OTP cho đăng ký
  static const String verifyOtp = '$fullBaseUrl/auth/verify-otp'; // Verify OTP cho đăng ký
  static const String register = '$fullBaseUrl/auth/register'; // Đăng ký (trả về LoginResponse)
  static const String login = '$fullBaseUrl/auth/login'; // Đăng nhập
  static const String resetPassword = '$fullBaseUrl/auth/reset-password'; // Đổi mật khẩu
  static const String testAuth = '$fullBaseUrl/auth/test';
  static const String logout = '$fullBaseUrl/auth/logout'; // Có thể cần thêm
  static const String refreshToken = '$fullBaseUrl/auth/refresh'; // Có thể cần thêm

  // User endpoints
  static const String getCurrentUser = '$fullBaseUrl/users/me';
  static const String getUserById = '$fullBaseUrl/users'; // + /{id}
  static const String updateUserProfile = '$fullBaseUrl/users'; // + /{id}
  static const String uploadAvatar = '$fullBaseUrl/users/avatar';

  // Patient endpoints
  static const String getPatients = '$fullBaseUrl/patients'; // ?phone={phone} or /{id}
  static const String createPatient = '$fullBaseUrl/patients';
  static const String getMyPatient = '$fullBaseUrl/patients/me';
  static const String updatePatient = '$fullBaseUrl/patients';
  
  // Family Member endpoints
  static const String patientRelationships = '$fullBaseUrl/patients/relationships';
  static const String patientRelationshipsVerify = '$fullBaseUrl/patients/relationships/verify';

  // Medical History endpoints
  static const String getMedicalRecord = '$fullBaseUrl/medical-record'; // /{id}
  static const String getMyMedicalRecords = '$fullBaseUrl/medical-record/me';
  static const String getMedicalRecordsByPatientId = '$fullBaseUrl/medical-record/patient'; // /{id}
  static const String createMedicalRecord = '$fullBaseUrl/medical-record';
  static const String updateMedicalRecord = '$fullBaseUrl/medical-record';

  // Lab Orders endpoints
  static const String labOrders = '$fullBaseUrl/lab-orders';
  // labOrders/{id}/params - Get lab order params/results
  
  // Lab Results endpoints
  static const String labResults = '$fullBaseUrl/lab-results';
  static const String getLabResults = '$fullBaseUrl/lab-results';
  static const String createLabResult = '$fullBaseUrl/lab-results';
  // labResults/{id}/details - Get lab result details

  // Appointment endpoints
  static const String bookAppointment = '$fullBaseUrl/appointments';
  static const String getAppointmentsByPhone = '$fullBaseUrl/appointments'; // ?phone={phone}
  static const String getMyAppointments = '$fullBaseUrl/appointments/me'; // ?date={date}&status={status}
  static const String confirmAppointment = '$fullBaseUrl/appointments/confirm';
  static const String getAppointmentById = '$fullBaseUrl/appointments'; // + /{id}

  // Gói khám (MOBILE-SYNC-1, cùng hợp đồng web /goi-kham)
  static const String packages = '$fullBaseUrl/packages';
  static const String serviceAvailability = '$fullBaseUrl/appointments/service-availability'; // ?serviceId=&date=
  static const String myPackageAppointments = '$fullBaseUrl/appointments/packages';
  static String cancelAppointment(int id) => '$fullBaseUrl/appointments/$id/cancel';

  // Doctor endpoints
  static const String getAllDoctors = '$fullBaseUrl/doctors';
  static const String getDoctorById = '$fullBaseUrl/doctors'; // + /{id}

  // Department endpoints
  static const String getAllDepartments = '$fullBaseUrl/departments';
  static const String getDoctorsByDepartment = '$fullBaseUrl/departments'; // + /{id}/doctors

  // Schedule endpoints
  static const String getAvailableSchedules = '$fullBaseUrl/schedules/available';
  static const String createSchedule = '$fullBaseUrl/schedules';

  // Health Plan / Services endpoints
  static const String getAllServices = '$fullBaseUrl/services';

  // Payment endpoints
  static String createPaymentLink(int appointmentId) => '$fullBaseUrl/payments/appointment/$appointmentId';
  static String checkPaymentStatus(int orderCode) => '$fullBaseUrl/payments/status/$orderCode';
  
  // Invoice endpoints
  static String getInvoiceById(int invoiceId) => '$fullBaseUrl/invoices/$invoiceId';

  // Chat endpoints
  static const String conversations = '$fullBaseUrl/conversations';

  // Helper method to build URL with ID
  static String withId(String baseEndpoint, String id) {
    return '$baseEndpoint/$id';
  }

  // Helper method to build URL with query parameters
  static String withQuery(String baseEndpoint, Map<String, String> queryParams) {
    if (queryParams.isEmpty) return baseEndpoint;
    
    final queryString = queryParams.entries
        .map((entry) => '${entry.key}=${entry.value}')
        .join('&');
    
    return '$baseEndpoint?$queryString';
  }
}