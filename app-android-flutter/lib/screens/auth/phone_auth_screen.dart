import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:country_code_picker/country_code_picker.dart';

import '../../services/auth_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/app_message.dart';
import 'otp_verification_screen.dart';

class PhoneAuthScreen extends StatefulWidget {
  const PhoneAuthScreen({super.key});

  @override
  State<PhoneAuthScreen> createState() => _PhoneAuthScreenState();
}

class _PhoneAuthScreenState extends State<PhoneAuthScreen> {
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
              
              // Greeting
              Text(
                'Chào bạn',
                style: TextStyle(
                  fontSize: 16,
                  color: AppColors.grey,
                  fontWeight: FontWeight.w400,
                ),
              ),
              const SizedBox(height: 12),
              
              // Title
              const Text(
                'Đăng ký tài khoản',
                style: TextStyle(
                  fontSize: 28,
                  fontWeight: FontWeight.w700,
                  color: AppColors.black,
                  height: 1.2,
                ),
              ),
              const SizedBox(height: 8),
              Text(
                'Nhập số điện thoại để nhận OTP',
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
                    child: Container(
                      height: 56,
                      decoration: BoxDecoration(
                        border: Border.all(color: AppColors.divider),
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Row(
                        children: [
                          const SizedBox(width: 16),
                          Icon(
                            Icons.phone_outlined,
                            color: AppColors.grey,
                            size: 20,
                          ),
                          const SizedBox(width: 12),
                          Expanded(
                            child: TextField(
                              controller: _phoneController,
                              keyboardType: TextInputType.phone,
                              style: const TextStyle(
                                fontSize: 16,
                                fontWeight: FontWeight.w500,
                                color: AppColors.black,
                              ),
                              decoration: const InputDecoration(
                                hintText: '0xxx-xxx-xxx',
                                hintStyle: TextStyle(
                                  color: AppColors.grey,
                                  fontWeight: FontWeight.w400,
                                ),
                                border: InputBorder.none,
                                contentPadding: EdgeInsets.zero,
                              ),
                            ),
                          ),
                          // Clear button
                          if (_phoneController.text.isNotEmpty)
                            GestureDetector(
                              onTap: () {
                                setState(() {
                                  _phoneController.clear();
                                });
                              },
                              child: Container(
                                padding: const EdgeInsets.all(8),
                                child: Text(
                                  'Xoá',
                                  style: TextStyle(
                                    color: AppColors.primary,
                                    fontSize: 14,
                                    fontWeight: FontWeight.w500,
                                  ),
                                ),
                              ),
                            ),
                          const SizedBox(width: 8),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
              
              const Spacer(),
              
              // Continue button
              Builder(
                builder: (_) {
                  final isEnabled = _phoneController.text.isNotEmpty && !_isSubmitting;
                  return Container(
                    width: double.infinity,
                    height: 56,
                    decoration: BoxDecoration(
                      gradient: isEnabled
                          ? LinearGradient(
                              colors: AppColors.blueGradient,
                              begin: Alignment.centerLeft,
                              end: Alignment.centerRight,
                            )
                          : null,
                      color: isEnabled ? null : AppColors.lightGrey,
                      borderRadius: BorderRadius.circular(28),
                    ),
                    child: ElevatedButton(
                      onPressed: isEnabled ? _handleSubmit : null,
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
                              'Xác nhận',
                              style: TextStyle(
                                fontSize: 16,
                                fontWeight: FontWeight.w600,
                                color: Colors.white,
                              ),
                            ),
                    ),
                  );
                },
              ),
              const SizedBox(height: 40),
            ],
          ),
        ),
      ),
    );
  }
  
  @override
  void initState() {
    super.initState();
    _phoneController.addListener(() {
      setState(() {});
    });
  }
  
  @override
  void dispose() {
    _phoneController.dispose();
    super.dispose();
  }

  Future<void> _handleSubmit() async {
    final rawPhone = _phoneController.text.trim();
    if (rawPhone.isEmpty) {
      return;
    }
    // Handle if user enters phone with leading 0 (Vietnamese format)
    String phoneToValidate = rawPhone;
    if (rawPhone.startsWith('0') && _countryCode == '+84') {
      // User entered 0901234567, convert to +84901234567
      phoneToValidate = '+84${rawPhone.substring(1)}';
    } else {
      // User entered 901234567, convert to +84901234567
      phoneToValidate = '$_countryCode$rawPhone';
    }

    if (!AuthService.isValidPhoneNumber(phoneToValidate)) {
      showAppMessage(context, 'Số điện thoại không hợp lệ', 'Vui lòng kiểm tra lại số điện thoại.');
      return;
    }

    setState(() {
      _isSubmitting = true;
    });

    // Send OTP for registration
    final result = await AuthService.sendRegisterOtp(phoneToValidate);

    setState(() {
      _isSubmitting = false;
    });

    if (result['success'] == true) {
      final normalizedPhone = result['normalizedPhone'] as String? ?? phoneToValidate;
      
      // Navigate to OTP screen for registration
      Get.to(() => OtpVerificationScreen(
        phoneNumber: normalizedPhone,
        isLogin: false,
      ));
    } else {
      showAppMessage(context, 'Gửi OTP thất bại', '${result['message'] ?? 'Vui lòng thử lại sau.'}');
    }
  }
}