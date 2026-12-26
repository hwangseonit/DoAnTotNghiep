import 'package:flutter/material.dart';
import 'package:get/get.dart';
import '../../utils/app_colors.dart';

class BMICalculatorScreen extends StatefulWidget {
  const BMICalculatorScreen({super.key});

  @override
  State<BMICalculatorScreen> createState() => _BMICalculatorScreenState();
}

class _BMICalculatorScreenState extends State<BMICalculatorScreen> {
  final TextEditingController _heightController = TextEditingController();
  final TextEditingController _weightController = TextEditingController();
  
  double? _bmiResult;
  String _bmiCategory = '';
  String _bmiAdvice = '';
  Color _categoryColor = AppColors.grey;

  @override
  void dispose() {
    _heightController.dispose();
    _weightController.dispose();
    super.dispose();
  }

  void _calculateBMI() {
    final height = double.tryParse(_heightController.text);
    final weight = double.tryParse(_weightController.text);

    if (height == null || weight == null || height <= 0 || weight <= 0) {
      Get.snackbar(
        'Lỗi',
        'Vui lòng nhập chiều cao và cân nặng hợp lệ',
        snackPosition: SnackPosition.BOTTOM,
      );
      return;
    }

    // Convert height from cm to meters
    final heightInMeters = height / 100;
    
    // Calculate BMI: weight (kg) / height² (m²)
    final bmi = weight / (heightInMeters * heightInMeters);

    setState(() {
      _bmiResult = bmi;
      _categorizeBMI(bmi);
    });
  }

  void _categorizeBMI(double bmi) {
    if (bmi < 16.0) {
      _bmiCategory = 'Gầy độ III (Gầy nghiêm trọng)';
      _bmiAdvice = 'Bạn cần tăng cân ngay lập tức. Hãy tham khảo ý kiến bác sĩ hoặc chuyên gia dinh dưỡng.';
      _categoryColor = const Color(0xFFDC2626); // Red
    } else if (bmi < 17.0) {
      _bmiCategory = 'Gầy độ II (Gầy vừa)';
      _bmiAdvice = 'Bạn đang thiếu cân. Nên tăng cường dinh dưỡng và tham khảo ý kiến bác sĩ.';
      _categoryColor = const Color(0xFFF97316); // Orange
    } else if (bmi < 18.5) {
      _bmiCategory = 'Gầy độ I (Gầy nhẹ)';
      _bmiAdvice = 'Bạn hơi gầy. Hãy ăn uống đầy đủ dinh dưỡng và tập luyện để tăng cơ.';
      _categoryColor = const Color(0xFFF59E0B); // Amber
    } else if (bmi < 25.0) {
      _bmiCategory = 'Bình thường';
      _bmiAdvice = 'Chúc mừng! Cân nặng của bạn đang ở mức lý tưởng. Hãy duy trì lối sống lành mạnh.';
      _categoryColor = const Color(0xFF10B981); // Green
    } else if (bmi < 30.0) {
      _bmiCategory = 'Thừa cân';
      _bmiAdvice = 'Bạn đang thừa cân. Nên tăng cường vận động và điều chỉnh chế độ ăn uống.';
      _categoryColor = const Color(0xFFF59E0B); // Amber
    } else if (bmi < 35.0) {
      _bmiCategory = 'Béo phì độ I';
      _bmiAdvice = 'Bạn đang béo phì. Cần giảm cân và tham khảo ý kiến bác sĩ để có chế độ phù hợp.';
      _categoryColor = const Color(0xFFF97316); // Orange
    } else if (bmi < 40.0) {
      _bmiCategory = 'Béo phì độ II';
      _bmiAdvice = 'Tình trạng béo phì nghiêm trọng. Hãy tham khảo ý kiến bác sĩ ngay.';
      _categoryColor = const Color(0xFFDC2626); // Red
    } else {
      _bmiCategory = 'Béo phì độ III';
      _bmiAdvice = 'Tình trạng béo phì rất nghiêm trọng. Cần can thiệp y tế ngay lập tức.';
      _categoryColor = const Color(0xFF991B1B); // Dark Red
    }
  }

  void _resetForm() {
    setState(() {
      _heightController.clear();
      _weightController.clear();
      _bmiResult = null;
      _bmiCategory = '';
      _bmiAdvice = '';
      _categoryColor = AppColors.grey;
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        title: const Text(
          'Tính chỉ số BMI',
          style: TextStyle(
            fontWeight: FontWeight.w600,
            color: Colors.white,
          ),
        ),
        backgroundColor: AppColors.primary,
        elevation: 0,
        iconTheme: const IconThemeData(color: Colors.white),
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            // Info card
            Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: AppColors.primary.withOpacity(0.1),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(
                  color: AppColors.primary.withOpacity(0.3),
                  width: 1,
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
                      'BMI (Body Mass Index) là chỉ số khối cơ thể, giúp đánh giá tình trạng cân nặng của bạn.',
                      style: TextStyle(
                        fontSize: 14,
                        color: AppColors.primary,
                        height: 1.4,
                      ),
                    ),
                  ),
                ],
              ),
            ),
            
            const SizedBox(height: 24),
            
            // Input fields
            _buildInputCard(),
            
            const SizedBox(height: 20),
            
            // Calculate button
            ElevatedButton(
              onPressed: _calculateBMI,
              style: ElevatedButton.styleFrom(
                backgroundColor: AppColors.primary,
                foregroundColor: Colors.white,
                padding: const EdgeInsets.symmetric(vertical: 16),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
                elevation: 2,
              ),
              child: const Text(
                'Tính BMI',
                style: TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
            
            const SizedBox(height: 12),
            
            // Reset button
            OutlinedButton(
              onPressed: _resetForm,
              style: OutlinedButton.styleFrom(
                foregroundColor: AppColors.primary,
                side: BorderSide(color: AppColors.primary),
                padding: const EdgeInsets.symmetric(vertical: 16),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
              child: const Text(
                'Nhập lại',
                style: TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
            
            // Result section
            if (_bmiResult != null) ...[
              const SizedBox(height: 32),
              _buildResultCard(),
            ],
            
            const SizedBox(height: 32),
            
            // BMI reference table
            _buildBMITable(),
          ],
        ),
      ),
    );
  }

  Widget _buildInputCard() {
    return Container(
      padding: const EdgeInsets.all(20),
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
          const Text(
            'Nhập thông tin của bạn',
            style: TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.w600,
              color: AppColors.black,
            ),
          ),
          const SizedBox(height: 20),
          
          // Height input
          TextField(
            controller: _heightController,
            keyboardType: TextInputType.number,
            decoration: InputDecoration(
              labelText: 'Chiều cao (cm)',
              hintText: 'Ví dụ: 170',
              prefixIcon: const Icon(Icons.height),
              border: OutlineInputBorder(
                borderRadius: BorderRadius.circular(12),
              ),
              filled: true,
              fillColor: AppColors.lightGrey,
            ),
          ),
          
          const SizedBox(height: 16),
          
          // Weight input
          TextField(
            controller: _weightController,
            keyboardType: TextInputType.number,
            decoration: InputDecoration(
              labelText: 'Cân nặng (kg)',
              hintText: 'Ví dụ: 65',
              prefixIcon: const Icon(Icons.monitor_weight_outlined),
              border: OutlineInputBorder(
                borderRadius: BorderRadius.circular(12),
              ),
              filled: true,
              fillColor: AppColors.lightGrey,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildResultCard() {
    return Container(
      padding: const EdgeInsets.all(24),
      decoration: BoxDecoration(
        gradient: LinearGradient(
          colors: [
            _categoryColor.withOpacity(0.1),
            _categoryColor.withOpacity(0.05),
          ],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(
          color: _categoryColor.withOpacity(0.3),
          width: 2,
        ),
        boxShadow: [
          BoxShadow(
            color: _categoryColor.withOpacity(0.2),
            blurRadius: 20,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: Column(
        children: [
          const Text(
            'Kết quả BMI của bạn',
            style: TextStyle(
              fontSize: 16,
              fontWeight: FontWeight.w500,
              color: AppColors.grey,
            ),
          ),
          
          const SizedBox(height: 12),
          
          // BMI value
          Text(
            _bmiResult!.toStringAsFixed(1),
            style: TextStyle(
              fontSize: 56,
              fontWeight: FontWeight.w700,
              color: _categoryColor,
              height: 1.2,
            ),
          ),
          
          const SizedBox(height: 8),
          
          // Category
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 8),
            decoration: BoxDecoration(
              color: _categoryColor,
              borderRadius: BorderRadius.circular(20),
            ),
            child: Text(
              _bmiCategory,
              style: const TextStyle(
                fontSize: 16,
                fontWeight: FontWeight.w600,
                color: Colors.white,
              ),
            ),
          ),
          
          const SizedBox(height: 20),
          
          // Advice
          Container(
            padding: const EdgeInsets.all(16),
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(
                  Icons.lightbulb_outline,
                  color: _categoryColor,
                  size: 24,
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                    _bmiAdvice,
                    style: TextStyle(
                      fontSize: 14,
                      color: AppColors.black,
                      height: 1.5,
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

  Widget _buildBMITable() {
    return Container(
      padding: const EdgeInsets.all(20),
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
          const Text(
            'Bảng phân loại BMI',
            style: TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.w600,
              color: AppColors.black,
            ),
          ),
          const SizedBox(height: 16),
          
          _buildTableRow('< 16.0', 'Gầy độ III', const Color(0xFFDC2626)),
          _buildTableRow('16.0 - 16.9', 'Gầy độ II', const Color(0xFFF97316)),
          _buildTableRow('17.0 - 18.4', 'Gầy độ I', const Color(0xFFF59E0B)),
          _buildTableRow('18.5 - 24.9', 'Bình thường', const Color(0xFF10B981)),
          _buildTableRow('25.0 - 29.9', 'Thừa cân', const Color(0xFFF59E0B)),
          _buildTableRow('30.0 - 34.9', 'Béo phì độ I', const Color(0xFFF97316)),
          _buildTableRow('35.0 - 39.9', 'Béo phì độ II', const Color(0xFFDC2626)),
          _buildTableRow('≥ 40.0', 'Béo phì độ III', const Color(0xFF991B1B)),
        ],
      ),
    );
  }

  Widget _buildTableRow(String range, String category, Color color) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Row(
        children: [
          Container(
            width: 12,
            height: 12,
            decoration: BoxDecoration(
              color: color,
              shape: BoxShape.circle,
            ),
          ),
          const SizedBox(width: 12),
          
          Expanded(
            flex: 2,
            child: Text(
              range,
              style: const TextStyle(
                fontSize: 14,
                fontWeight: FontWeight.w500,
                color: AppColors.black,
              ),
            ),
          ),
          
          Expanded(
            flex: 3,
            child: Text(
              category,
              style: TextStyle(
                fontSize: 14,
                color: AppColors.grey,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
