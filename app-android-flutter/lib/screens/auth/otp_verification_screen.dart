import 'dart:async';

import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:pin_code_fields/pin_code_fields.dart';

import '../../services/auth_service.dart';
import '../../services/patient_service.dart';
import '../../utils/app_colors.dart';
import '../../utils/app_message.dart';
import '../main/main_navigation_screen.dart';
import 'register_info_screen.dart';

class OtpVerificationScreen extends StatefulWidget {
  final String phoneNumber;
  final bool isLogin; // Always false now (only used for register)
  
  const OtpVerificationScreen({
    super.key,
    required this.phoneNumber,
    this.isLogin = false,
  });

  @override
  State<OtpVerificationScreen> createState() => _OtpVerificationScreenState();
}

class _OtpVerificationScreenState extends State<OtpVerificationScreen> {
  final TextEditingController _otpController = TextEditingController();
  late Timer _timer;
  int _remainingTime = 300; // MOBILE-SYNC-3: 5 phút như web Register.jsx
  bool _canResend = false;
  bool _isVerifying = false;
  
  @override
  void initState() {
    super.initState();
    _startTimer();
  }
  
  void _startTimer() {
    _timer = Timer.periodic(const Duration(seconds: 1), (timer) {
      if (_remainingTime > 0) {
        setState(() {
          _remainingTime--;
        });
      } else {
        setState(() {
          _canResend = true;
        });
        timer.cancel();
      }
    });
  }
  
  String _formatTime(int seconds) {
    int minutes = seconds ~/ 60;
    int remainingSeconds = seconds % 60;
    return '${minutes.toString().padLeft(2, '0')}:${remainingSeconds.toString().padLeft(2, '0')}';
  }
  
  Future<void> _resendOtp() async {
    if (!_canResend) return;

    setState(() {
      _remainingTime = 300;
      _canResend = false;
    });

    // MOBILE-SYNC-3: gửi lại mã ĐĂNG KÝ (POST /auth/register-otp), không dùng OTP đăng nhập
    final result = await AuthService.sendRegisterOtp(widget.phoneNumber);
    if (!mounted) return;
    if (result['success'] != true) {
      showAppMessage(context, 'Gửi lại OTP thất bại', '${result['message'] ?? 'Vui lòng thử lại sau.'}');
    } else {
      _otpController.clear();
      showAppMessage(context, 'Đã gửi mã OTP mới', 'Mã OTP mới đã được gửi đến số điện thoại của bạn');
    }

    _startTimer();
  }
  
  String _formatPhoneNumber(String phone) {
    // Format phone number to show xxx xxxx 104 pattern
    if (phone.length >= 10) {
      final cleaned = phone.replaceAll('+84', '0');
      if (cleaned.length >= 10) {
        final first3 = cleaned.substring(0, 3);
        final middle4 = cleaned.substring(3, 7);
        final last3 = cleaned.substring(7);
        return '$first3 $middle4 $last3';
      }
    }
    return phone;
  }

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
              Text(
                'Mã xác nhận đã được gửi vào số ${_formatPhoneNumber(widget.phoneNumber)}',
                style: TextStyle(
                  fontSize: 16,
                  color: AppColors.grey,
                  fontWeight: FontWeight.w400,
                  height: 1.4,
                ),
              ),
              const SizedBox(height: 20),
              
              // OTP title
              const Text(
                'Xác nhận OTP',
                style: TextStyle(
                  fontSize: 28,
                  fontWeight: FontWeight.w700,
                  color: AppColors.black,
                ),
              ),
              const SizedBox(height: 40),
              
              // OTP input fields
              PinCodeTextField(
                // MOBILE-SYNC-3: màn tự hủy _otpController trong dispose → không để PinCodeTextField hủy lần nữa
                autoDisposeControllers: false,
                appContext: context,
                length: 6,
                controller: _otpController,
                keyboardType: TextInputType.number,
                animationType: AnimationType.fade,
                pinTheme: PinTheme(
                  shape: PinCodeFieldShape.box,
                  borderRadius: BorderRadius.circular(12),
                  fieldHeight: 56,
                  fieldWidth: 48,
                  activeFillColor: Colors.white,
                  inactiveFillColor: Colors.white,
                  selectedFillColor: Colors.white,
                  activeColor: AppColors.primary,
                  inactiveColor: AppColors.divider,
                  selectedColor: AppColors.primary,
                  borderWidth: 1.5,
                ),
                animationDuration: const Duration(milliseconds: 300),
                backgroundColor: Colors.transparent,
                enableActiveFill: true,
                textStyle: const TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w600,
                  color: AppColors.black,
                ),
                onCompleted: (otp) {
                  _verifyOtp(otp);
                },
                onChanged: (value) {
                  setState(() {});
                },
              ),
              const SizedBox(height: 30),
              
              // Timer and resend
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Text(
                    'Có hiệu lực trong  ',
                    style: TextStyle(
                      fontSize: 14,
                      color: AppColors.grey,
                    ),
                  ),
                  Text(
                    _formatTime(_remainingTime),
                    style: const TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w600,
                      color: AppColors.black,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 16),
              
              // Resend option
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Text(
                    'Bạn chưa nhận được mã?  ',
                    style: TextStyle(
                      fontSize: 14,
                      color: AppColors.grey,
                    ),
                  ),
                  GestureDetector(
                    key: const Key('otp-register-resend'),
                    onTap: _canResend ? _resendOtp : null,
                    child: Text(
                      'Gửi lại',
                      style: TextStyle(
                        fontSize: 14,
                        color: _canResend ? AppColors.primary : AppColors.grey,
                        fontWeight: FontWeight.w500,
                        decoration: _canResend ? TextDecoration.underline : null,
                      ),
                    ),
                  ),
                ],
              ),
              const Spacer(),
              
              // Verify button
              Builder(
                builder: (_) {
                  final isEnabled = _otpController.text.length == 6 && !_isVerifying;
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
                      onPressed: isEnabled ? () => _verifyOtp(_otpController.text) : null,
                      style: ElevatedButton.styleFrom(
                        backgroundColor: Colors.transparent,
                        shadowColor: Colors.transparent,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(28),
                        ),
                      ),
                      child: _isVerifying
                          ? const SizedBox(
                              width: 20,
                              height: 20,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                valueColor: AlwaysStoppedAnimation<Color>(Colors.white),
                              ),
                            )
                          : Text(
                              'Xác nhận',
                              style: TextStyle(
                                fontSize: 16,
                                fontWeight: FontWeight.w600,
                                color: isEnabled ? Colors.white : AppColors.grey,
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
  void dispose() {
    _timer.cancel();
    _otpController.dispose();
    super.dispose();
  }

  Future<void> _verifyOtp(String otp) async {
    if (!AuthService.isValidOtp(otp)) {
      showAppMessage(context, 'OTP không hợp lệ', 'Vui lòng kiểm tra lại mã OTP gồm 6 chữ số.');
      return;
    }

    setState(() {
      _isVerifying = true;
    });

    // MOBILE-SYNC-3: xác thực mã với Java (POST /auth/verify-otp {phone, otp}) như web, không tự coi là đúng
    final verify = await AuthService.verifyRegisterOtp(widget.phoneNumber, otp);
    if (!mounted) return;
    setState(() {
      _isVerifying = false;
    });
    if (verify['success'] != true) {
      showAppMessage(context, 'Xác thực OTP thất bại', '${verify['message'] ?? 'Mã OTP không chính xác'}');
      return;
    }

    showAppMessage(context, 'OTP chính xác', 'Vui lòng nhập thông tin để hoàn tất đăng ký', success: true);
    
    await Future.delayed(const Duration(milliseconds: 500));
    Get.to(() => RegisterInfoScreen(phoneNumber: widget.phoneNumber));
  }
}