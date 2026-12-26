import 'package:flutter/material.dart';

class AppColors {
  // Medical/Healthcare Color Palette
  static const Color primary = Color(0xFF2E7D32); // Deep Medical Green
  static const Color primaryLight = Color(0xFF4CAF50); // Light Medical Green
  static const Color primaryDark = Color(0xFF1B5E20); // Dark Medical Green
  
  static const Color secondary = Color(0xFF1976D2); // Professional Blue
  static const Color secondaryLight = Color(0xFF42A5F5); // Light Blue
  static const Color secondaryDark = Color(0xFF0D47A1); // Dark Blue
  
  static const Color accent = Color(0xFFE91E63); // Medical Pink
  static const Color success = Color(0xFF00C853); // Success Green
  static const Color warning = Color(0xFFFF9800); // Warning Orange
  static const Color error = Color(0xFFD32F2F); // Error Red
  static const Color info = Color(0xFF2196F3); // Info Blue
  
  // Neutral colors
  static const Color white = Color(0xFFFFFFFF);
  static const Color black = Color(0xFF212121);
  static const Color grey = Color(0xFF757575);
  static const Color lightGrey = Color(0xFFF5F5F5);
  static const Color darkGrey = Color(0xFF424242);
  static const Color mediumGrey = Color(0xFF9E9E9E);
  
  // Background colors
  static const Color background = Color(0xFFFAFAFA);
  static const Color cardBackground = Color(0xFFFFFFFF);
  static const Color divider = Color(0xFFE0E0E0);
  static const Color surface = Color(0xFFF8F9FA);
  
  // Medical Gradients - LinearGradient objects
  static const LinearGradient primaryGradient = LinearGradient(
    colors: [Color(0xFF2E7D32), Color(0xFF4CAF50)],
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
  );
  
  static const LinearGradient secondaryGradient = LinearGradient(
    colors: [Color(0xFF1976D2), Color(0xFF42A5F5)],
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
  );
  
  static const LinearGradient accentGradient = LinearGradient(
    colors: [Color(0xFFE91E63), Color(0xFFFF4081)],
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
  );
  
  static const LinearGradient successGradient = LinearGradient(
    colors: [Color(0xFF00C853), Color(0xFF4CAF50)],
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
  );
  
  static const LinearGradient warmGradient = LinearGradient(
    colors: [Color(0xFFFF9800), Color(0xFFFFC107)],
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
  );
  
  // Legacy gradients for backward compatibility - Premium Blue
  static const List<Color> blueGradient = [
    Color(0xFF1E3A8A), // Deep Navy Blue
    Color(0xFF3B82F6), // Bright Blue
    Color(0xFF60A5FA), // Light Blue
  ];
  
  static const List<Color> orangeGradient = [
    Color(0xFFFF8A56),
    Color(0xFFFFAD56),
  ];
  
  // Medical specific colors
  static const Color medicalBlue = Color(0xFF2196F3);
  static const Color medicalGreen = Color(0xFF4CAF50);
  static const Color medicalRed = Color(0xFFF44336);
  static const Color medicalPurple = Color(0xFF9C27B0);
  static const Color medicalTeal = Color(0xFF009688);
  
  // Text colors
  static const Color textPrimary = Color(0xFF212121);
  static const Color textSecondary = Color(0xFF757575);
  static const Color textHint = Color(0xFFBDBDBD);
  static const Color textDisabled = Color(0xFFE0E0E0);
  
  // Shadow colors
  static const Color shadowLight = Color(0x1A000000);
  static const Color shadowMedium = Color(0x33000000);
  static const Color shadowDark = Color(0x4D000000);
}