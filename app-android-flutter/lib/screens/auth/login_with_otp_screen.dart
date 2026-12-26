import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:country_code_picker/country_code_picker.dart';

import '../../services/auth_service.dart';
import '../../utils/auth_rules.dart';
import '../../utils/app_colors.dart';
import '../../utils/app_message.dart';
import 'otp_verification_login_screen.dart';

class LoginWithOtpScreen extends StatefulWidget {
  const LoginWithOtpScreen({super.key});

  @override
  State<LoginWithOtpScreen> createState() => _LoginWithOtpScreenState();
}

class _LoginWithOtpScreenState extends State<LoginWithOtpScreen> {
  final TextEditingController _phoneController = TextEditingController();
  bool _isSubmitting = false;
  String _countryCode = '+84';

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.white,
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(24.0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Back button
              GestureDetector(
                onTap: () => Get.back(),
                child: Container(
                  padding: const EdgeInsets.all(8),
                  child: Icon(
                    Icons.arrow_back_ios,
                    color: AppColors.primary,
                    size: 20,
                  ),
                ),
              ),
              const SizedBox(height: 20),
              
              // Title
              const Text(
                'Đăng nhập bằng OTP',
                style: TextStyle(
                  fontSize: 28,
                  fontWeight: FontWeight.w700,
                  color: AppColors.black,
                  height: 1.2,
                ),
              ),
              const SizedBox(height: 8),
              Text(
                'Nhập số điện thoại để nhận mã OTP',
                style: TextStyle(
                  fontSize: 14,
                  color: AppColors.grey,
                ),
              ),
              const SizedBox(height: 40),
              
              // Phone input
              Row(
                children: [
                  // Country code picker
                  Container(
                    height: 56,
                    decoration: BoxDecoration(
                      border: Border.all(color: AppColors.divider),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: CountryCodePicker(
                      onChanged: (country) {
                        _countryCode = country.dialCode!;
                      },
                      initialSelection: 'VN',
                      favorite: const ['+84', 'VN'],
                      showCountryOnly: false,
                      showOnlyCountryWhenClosed: false,
                      alignLeft: false,
                      padding: const EdgeInsets.symmetric(horizontal: 12),
                      textStyle: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w500,
                        color: AppColors.black,
                      ),
                      flagWidth: 24,
                    ),
                  ),
                  const SizedBox(width: 12),
                  
                  // Phone number input
                  Expanded(
                    child: TextField(
                      controller: _phoneController,
                      keyboardType: TextInputType.phone,
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w500,
                        color: AppColors.black,
                      ),
                      decoration: InputDecoration(
                        hintText: '901234567',
                        hintStyle: TextStyle(
                          fontSize: 16,
                          color: AppColors.grey.withOpacity(0.5),
                          fontWeight: FontWeight.w400,
                        ),
                        border: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(12),
                          borderSide: BorderSide(color: AppColors.divider),
                        ),
                        enabledBorder: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(12),
                          borderSide: BorderSide(color: AppColors.divider),
                        ),
                        focusedBorder: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(12),
                          borderSide: BorderSide(color: AppColors.primary, width: 2),
                        ),
                        contentPadding: const EdgeInsets.symmetric(
                          horizontal: 16,
                          vertical: 16,
                        ),
                      ),
                    ),
                  ),
                ],
              ),
              
              const Spacer(),
              
              // Send OTP button
              Container(
                width: double.infinity,
                height: 56,
                decoration: BoxDecoration(
                  gradient: LinearGradient(
                    colors: AppColors.blueGradient,
                    begin: Alignment.centerLeft,
                    end: Alignment.centerRight,
                  ),
                  borderRadius: BorderRadius.circular(28),
                ),
                child: ElevatedButton(
                  onPressed: _isSubmitting ? null : _handleSendOtp,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: Colors.transparent,
                    shadowColor: Colors.transparent,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(28),
                    ),
                  ),
                  child: _isSubmitting
                      ? const SizedBox(
                          width: 20,
                          height: 20,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            valueColor: AlwaysStoppedAnimation<Color>(Colors.white),
                          ),
                        )
                      : const Text(
                          'Gửi mã OTP',
                          style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w600,
                            color: Colors.white,
                          ),
                        ),
                ),
              ),
              const SizedBox(height: 40),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _handleSendOtp() async {
    final rawPhone = _phoneController.text.trim();

    if (rawPhone.isEmpty) {
      showAppMessage(context, 'Thiếu thông tin', 'Vui lòng nhập số điện thoại.');
      return;
    }

    // Handle if user enters phone with leading 0 (Vietnamese format)
    String phoneToValidate = rawPhone;
    if (rawPhone.startsWith('0') && _countryCode == '+84') {
      phoneToValidate = '+84${rawPhone.substring(1)}';
    } else {
      phoneToValidate = '$_countryCode$rawPhone';
    }

    if (!AuthService.isValidPhoneNumber(phoneToValidate)) {
      showAppMessage(context, 'Số điện thoại không hợp lệ', 'Vui lòng kiểm tra lại số điện thoại.');
      return;
    }

    setState(() {
      _isSubmitting = true;
    });

    final result = await AuthService.sendOtp(phoneToValidate);

    setState(() {
      _isSubmitting = false;
    });

    // MOBILE-SYNC-3: không log kết quả (có SĐT); chuyển sang nhập mã kèm challenge của lần xin mã này
    if (result['success'] == true && result['challenge'] is OtpChallenge) {
      Get.to(() => OtpVerificationLoginScreen(
        phoneNumber: result['normalizedPhone'] ?? phoneToValidate,
        challenge: result['challenge'] as OtpChallenge,
      ));
    } else {
      showAppMessage(context, 'Gửi OTP thất bại', '${result['message'] ?? 'Không thể gửi mã OTP. Vui lòng thử lại.'}');
    }
  }

  @override
  void dispose() {
    _phoneController.dispose();
    super.dispose();
  }
}

