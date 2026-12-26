# 📋 CHANGELOG - DATN Mobile App

## [1.1.0] - 2024-01-15

### ✨ New Features

#### 🔐 User Registration Flow
- ✅ Added `RegisterInfoScreen` for new user registration
- ✅ Collect patient information: name, DOB, gender, CCCD, email, address
- ✅ Automatic routing based on user status (new/existing)
- ✅ Beautiful date picker for birthdate selection
- ✅ Gender selection with visual feedback
- ✅ Form validation for required fields

#### 📱 API Integration Complete
Created **8 new service files** with full backend API integration:

1. **AppointmentService** (`appointment_service.dart`)
   - Book appointment
   - Get appointments by phone
   - Confirm/cancel appointment

2. **DoctorService** (`doctor_service.dart`)
   - Get all doctors
   - Get doctor by ID

3. **DepartmentService** (`department_service.dart`)
   - Get all departments
   - Get doctors by department

4. **ScheduleService** (`schedule_service.dart`)
   - Get available schedules with filters
   - Support department, doctor, date range, shift filters

5. **HealthPlanService** (`health_plan_service.dart`)
   - Get all health services/packages

6. **PatientService** (enhanced)
   - Create patient profile
   - Get patients by phone

7. **UserService** (enhanced)
   - Get current user
   - Get user by ID

8. **AuthService** (enhanced)
   - Send OTP
   - Login with OTP
   - Token management
   - Auto-login

#### 🔧 API Endpoints Updated
- ✅ Added 15+ new API endpoints to `api_endpoints.dart`
- ✅ Complete mapping from backend controllers to Flutter services
- ✅ Helper methods for URL building with ID and query params

### 🐛 Bug Fixes

#### Phone Number Input
- ✅ Fixed phone input to accept leading zero (Vietnamese format)
- ✅ Support both formats: `0901234567` and `901234567`
- ✅ Auto-convert to international format `+84` when sending to API
- ✅ Updated placeholder to show example with leading zero

#### OTP Verification
- ✅ Added check for existing patient profile
- ✅ Route to registration screen for new users
- ✅ Route to main screen for existing users
- ✅ Prevent role mismatch (only BENH_NHAN allowed)

### 📦 Dependencies
- ✅ Added `intl: ^0.19.0` for date formatting

### 📚 Documentation
- ✅ Created `API_INTEGRATION_COMPLETE.md` - Complete API integration summary
- ✅ Created `HOW_TO_USE_SERVICES.md` - Service usage guide with examples
- ✅ Updated `QUICK_START.md` - Added registration flow testing
- ✅ Created `CHANGELOG.md` - This file

### 🎯 Completion Status
- ✅ **8/10 API groups** integrated
- ✅ Authentication ✅
- ✅ User ✅
- ✅ Patient ✅
- ✅ Appointment ✅
- ✅ Doctor ✅
- ✅ Department ✅
- ✅ Schedule ✅
- ✅ Health Plan/Services ✅
- ⚠️ Medical Record (API ready, service pending)
- ⚠️ Lab Results (API ready, service pending)

---

## [1.0.0] - 2024-01-01

### 🎉 Initial Release

#### Core Features
- 📱 Phone authentication with OTP
- 👤 User profile management
- 🏠 Home screen with navigation
- 📅 Schedule screen (UI only)
- 📋 History screen (UI only)
- 🩺 Services screen (UI only)
- 👤 Profile screen with logout

#### Services
- `AuthService` - Basic authentication
- `UserService` - User operations
- `PatientService` - Basic patient operations

#### UI Components
- Material Design 3 theme
- Custom color palette
- Responsive layouts
- Bottom navigation bar

#### Technical
- Flutter SDK 3.8+
- GetX for state management & navigation
- SharedPreferences for local storage
- HTTP client for API calls

---

## 🚀 Next Release Plan

### [1.2.0] - Upcoming

#### Planned Features
- 🏥 Medical Record Service implementation
- 🧪 Lab Results Service implementation
- 📅 Complete booking appointment UI
- 👨‍⚕️ Doctor detail screen
- 🏢 Department list screen
- 🗓️ Calendar view for schedules
- 🔔 Push notifications
- 📷 Image upload (avatar, CCCD)
- 💳 Payment integration

#### UI Improvements
- Better loading states
- Skeleton screens
- Pull-to-refresh
- Infinite scroll
- Empty states
- Error states

#### Performance
- Offline caching with Hive
- Image caching
- Lazy loading
- Pagination

---

## 📝 Notes

### Migration Guide
If upgrading from 1.0.0 to 1.1.0:

1. Run `flutter pub get` to get new dependencies
2. No breaking changes in existing code
3. New features are additive only

### Known Issues
- Medical Record and Lab Results services not yet implemented
- Some UI screens are placeholders
- No offline support yet

### Breaking Changes
- None

---

**For detailed API documentation, see:**
- `API_INTEGRATION_COMPLETE.md` - API overview
- `HOW_TO_USE_SERVICES.md` - Usage examples
- `QUICK_START.md` - Setup & testing guide






