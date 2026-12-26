import 'dart:async';

import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:pin_code_fields/pin_code_fields.dart';

import '../../services/auth_service.dart';
import '../../utils/auth_rules.dart';
import '../../utils/app_colors.dart';
import '../../utils/app_message.dart';
import '../main/main_navigation_screen.dart';

class OtpVerificationLoginScreen extends StatefulWidget {
  final String phoneNumber;

  /// MOBILE-SYNC-3: challenge của lần xin mã vừa gửi (POST /auth/send-otp → challengeId, resendAfterSeconds, expiresInSeconds).
  final OtpChallenge challenge;

  const OtpVerificationLoginScreen({
    super.key,
    required this.phoneNumber,
    required this.challenge,
  });

  @override
  State<OtpVerificationLoginScreen> createState() => _OtpVerificationLoginScreenState();
}

class _OtpVerificationLoginScreenState extends State<OtpVerificationLoginScreen> {
  final TextEditingController _otpController = TextEditingController();
  Timer? _timer;
  int _remainingTime = 0; // giây chờ trước khi được xin mã mới (theo resendAfterSeconds / Retry-After của Java)
  bool _canResend = false;
  bool _isVerifying = false;
  bool _isResending = false;

  /// Challenge hiện hành; null = phải xin mã mới (hết hạn, bị khóa, hoặc đã dùng).
  OtpChallenge? _challenge;

  /// Tăng mỗi lần xin mã mới / rời màn: phản hồi của lượt cũ bị bỏ (web otpSession).
  int _session = 0;

  @override
  void initState() {
    super.initState();
    _challenge = widget.challenge;
    _startTimer(widget.challenge.resendAfterSeconds);
  }

  void _startTimer(int seconds) {
    _timer?.cancel();
    setState(() {
      _remainingTime = seconds;
      _canResend = seconds <= 0;
    });
    if (seconds <= 0) return;
    _timer = Timer.periodic(const Duration(seconds: 1), (timer) {
      if (!mounted) return;
      if (_remainingTime > 1) {
        setState(() => _remainingTime--);
      } else {
        setState(() {
          _remainingTime = 0;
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

  /// Gửi lại mã: challenge MỚI thay hẳn challenge cũ (Java chỉ nhận challenge hiện hành). Không tự thử lại khi lỗi.
  Future<void> _resendOtp() async {
    if (!_canResend || _isResending) return;
    final session = ++_session;
    setState(() => _isResending = true);
    final result = await AuthService.sendOtp(widget.phoneNumber);
    if (!mounted || session != _session) return;
    setState(() => _isResending = false);
    if (result['success'] == true && result['challenge'] is OtpChallenge) {
      final c = result['challenge'] as OtpChallenge;
      setState(() => _challenge = c);
      _otpController.clear();
      _startTimer(c.resendAfterSeconds);
      showAppMessage(context, 'Đã yêu cầu mã OTP mới', 'Nếu số điện thoại đã đăng ký, mã sẽ được gửi đến số này.', success: true);
    } else {
      final retry = result['retryAfterSeconds'];
      if (retry is int && retry > 0) _startTimer(retry);
      showAppMessage(context, 'Gửi lại OTP thất bại', '${result['message'] ?? 'Vui lòng thử lại sau.'}');
    }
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
                  _verifyOtpAndLogin(otp);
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
                    key: const Key('otp-resend'),
                    onTap: _canResend && !_isResending ? _resendOtp : null,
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
                  final isEnabled = _otpController.text.length == 6 && !_isVerifying && _challenge != null;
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
                      onPressed: isEnabled ? () => _verifyOtpAndLogin(_otpController.text) : null,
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
                              'Đăng nhập',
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
    _session++;
    _timer?.cancel();
    _otpController.dispose();
    super.dispose();
  }

  Future<void> _verifyOtpAndLogin(String otp) async {
    final challenge = _challenge;
    if (challenge == null) {
      showAppMessage(context, 'Mã OTP không còn hiệu lực', 'Vui lòng gửi lại mã OTP.');
      return;
    }
    if (!otpCodePattern.hasMatch(otp)) {
      showAppMessage(context, 'OTP không hợp lệ', 'Mã OTP gồm đúng 6 chữ số.');
      return;
    }
    if (_isVerifying) return;
    final session = _session;
    setState(() => _isVerifying = true);

    // Đăng nhập OTP với challengeId của lần xin mã hiện hành (Java OTP-1)
    final result = await AuthService.login(challenge.phone, otp, type: "OTP", challengeId: challenge.challengeId);
    if (!mounted || session != _session) return;
    setState(() => _isVerifying = false);

    if (result['success'] == true) {
      showAppMessage(context, 'Đăng nhập thành công', 'Chào mừng bạn quay trở lại!', success: true);
      await Future.delayed(const Duration(milliseconds: 500));
      Get.offAll(() => MainNavigationScreen());
      return;
    }
    if (challengeGoneCodes.contains(result['code'])) {
      // mã hết hạn / bị khóa / đã thay: bỏ challenge, buộc xin mã mới
      setState(() => _challenge = null);
      _otpController.clear();
    }
    showAppMessage(context, 'Đăng nhập thất bại', '${result['message'] ?? 'Mã OTP không chính xác. Vui lòng thử lại.'}');
  }
}
