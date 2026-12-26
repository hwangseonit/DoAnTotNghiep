import 'package:flutter/material.dart';
import '../utils/app_colors.dart';

class CustomDatePicker extends StatefulWidget {
  final DateTime initialDate;
  final DateTime firstDate;
  final DateTime lastDate;
  final ValueChanged<DateTime> onDateSelected;

  const CustomDatePicker({
    super.key,
    required this.initialDate,
    required this.firstDate,
    required this.lastDate,
    required this.onDateSelected,
  });

  @override
  State<CustomDatePicker> createState() => _CustomDatePickerState();
}

class _CustomDatePickerState extends State<CustomDatePicker> {
  late DateTime _selectedDate;
  late DateTime _currentMonth;
  List<DateTime> _visibleDates = [];
  bool _showMonthYearPicker = false;
  ScrollController _scrollController = ScrollController();

  @override
  void initState() {
    super.initState();
    _selectedDate = widget.initialDate;
    _currentMonth = DateTime(_selectedDate.year, _selectedDate.month);
    _generateVisibleDates();
    _scrollToSelectedDate();
  }

  @override
  void dispose() {
    _scrollController.dispose();
    super.dispose();
  }

  void _generateVisibleDates() {
    final firstDayOfMonth = DateTime(_currentMonth.year, _currentMonth.month, 1);
    final lastDayOfMonth = DateTime(_currentMonth.year, _currentMonth.month + 1, 0);
    
    // Get first Monday of the week
    final firstMonday = firstDayOfMonth.subtract(Duration(days: firstDayOfMonth.weekday - 1));
    
    _visibleDates = [];
    // Generate more dates for better scrolling (60 days total)
    for (int i = 0; i < 60; i++) {
      final date = firstMonday.add(Duration(days: i));
      _visibleDates.add(date);
    }
  }

  void _scrollToSelectedDate() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final selectedIndex = _visibleDates.indexWhere((date) => 
        date.day == _selectedDate.day && 
        date.month == _selectedDate.month && 
        date.year == _selectedDate.year
      );
      
      if (selectedIndex != -1 && _scrollController.hasClients) {
        _scrollController.animateTo(
          selectedIndex * 58.0, // 50 width + 8 margin
          duration: const Duration(milliseconds: 300),
          curve: Curves.easeInOut,
        );
      }
    });
  }

  void _selectDate(DateTime date) {
    setState(() {
      _selectedDate = date;
    });
    widget.onDateSelected(date);
  }

  void _showMonthYearModal() {
    setState(() {
      _showMonthYearPicker = true;
    });
  }

  void _hideMonthYearModal() {
    setState(() {
      _showMonthYearPicker = false;
    });
  }

  void _changeMonth(int month, int year) {
    setState(() {
      _currentMonth = DateTime(year, month);
      _generateVisibleDates();
    });
    _hideMonthYearModal();
    _scrollToSelectedDate();
  }

  String _getDayName(DateTime date) {
    const dayNames = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'];
    return dayNames[date.weekday % 7];
  }

  String _getMonthName(int month) {
    const monthNames = [
      'Tháng 1', 'Tháng 2', 'Tháng 3', 'Tháng 4', 'Tháng 5', 'Tháng 6',
      'Tháng 7', 'Tháng 8', 'Tháng 9', 'Tháng 10', 'Tháng 11', 'Tháng 12'
    ];
    return monthNames[month - 1];
  }

  Widget _buildDatePicker() {
    return Container(
      decoration: BoxDecoration(
        color: Colors.grey[100],
        borderRadius: BorderRadius.circular(12),
      ),
      child: Column(
        children: [
          // Header
          Padding(
            padding: const EdgeInsets.all(16),
            child: Row(
              children: [
                const Text(
                  'Chọn ngày',
                  style: TextStyle(
                    fontSize: 18,
                    fontWeight: FontWeight.w600,
                    color: AppColors.black,
                  ),
                ),
                const Spacer(),
                GestureDetector(
                  onTap: _showMonthYearModal,
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                    decoration: BoxDecoration(
                      color: Colors.white,
                      borderRadius: BorderRadius.circular(8),
                      border: Border.all(color: Colors.grey[300]!),
                    ),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(
                          '${_getMonthName(_currentMonth.month)}, ${_currentMonth.year}',
                          style: const TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w500,
                            color: AppColors.black,
                          ),
                        ),
                        const SizedBox(width: 4),
                        const Icon(
                          Icons.keyboard_arrow_down,
                          size: 16,
                          color: AppColors.grey,
                        ),
                      ],
                    ),
                  ),
                ),
              ],
            ),
          ),
          
          // Date row
          Container(
            height: 60,
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: ListView.builder(
              controller: _scrollController,
              scrollDirection: Axis.horizontal,
              physics: const BouncingScrollPhysics(),
              itemCount: _visibleDates.length,
              itemBuilder: (context, index) {
                final date = _visibleDates[index];
                final isSelected = date.day == _selectedDate.day && 
                                 date.month == _selectedDate.month && 
                                 date.year == _selectedDate.year;
                final isCurrentMonth = date.month == _currentMonth.month;
                
                return GestureDetector(
                  onTap: () => _selectDate(date),
                  child: Container(
                    width: 50,
                    margin: const EdgeInsets.only(right: 8),
                    decoration: BoxDecoration(
                      color: isSelected ? AppColors.primary : Colors.white,
                      borderRadius: BorderRadius.circular(8),
                      border: Border.all(
                        color: isSelected ? AppColors.primary : Colors.grey[300]!,
                      ),
                    ),
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Text(
                          '${date.day}',
                          style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w600,
                            color: isSelected ? Colors.white : 
                                   (isCurrentMonth ? AppColors.black : AppColors.grey),
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          _getDayName(date),
                          style: TextStyle(
                            fontSize: 12,
                            color: isSelected ? Colors.white : 
                                   (isCurrentMonth ? AppColors.grey : AppColors.grey.withOpacity(0.5)),
                          ),
                        ),
                      ],
                    ),
                  ),
                );
              },
            ),
          ),
          
          const SizedBox(height: 16),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Stack(
      children: [
        _buildDatePicker(),
        if (_showMonthYearPicker)
          Positioned.fill(
            child: GestureDetector(
              onTap: _hideMonthYearModal,
              child: Container(
                color: Colors.black.withOpacity(0.5),
                child: Center(
                  child: GestureDetector(
                    onTap: () {}, // Prevent tap from closing modal
                    child: _buildMonthYearPicker(),
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }

  Widget _buildMonthYearPicker() {
    if (!_showMonthYearPicker) return const SizedBox.shrink();
    
    return Container(
      height: MediaQuery.of(context).size.height * 0.6,
      decoration: const BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.only(
          topLeft: Radius.circular(20),
          topRight: Radius.circular(20),
        ),
      ),
      child: Column(
        children: [
          // Handle bar
          Container(
            width: 40,
            height: 4,
            margin: const EdgeInsets.symmetric(vertical: 12),
            decoration: BoxDecoration(
              color: Colors.grey[300],
              borderRadius: BorderRadius.circular(2),
            ),
          ),
          
          // Header
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 20),
            child: Row(
              children: [
                const Text(
                  'Chọn tháng và năm',
                  style: TextStyle(
                    fontSize: 18,
                    fontWeight: FontWeight.w600,
                    color: AppColors.black,
                  ),
                ),
                const Spacer(),
                IconButton(
                  onPressed: _hideMonthYearModal,
                  icon: const Icon(Icons.close),
                ),
              ],
            ),
          ),
          
          // Month and Year pickers
          Expanded(
            child: Row(
              children: [
                // Month picker
                Expanded(
                  child: ListView.builder(
                    itemCount: 12,
                    itemBuilder: (context, index) {
                      final month = index + 1;
                      final isSelected = month == _currentMonth.month;
                      
                      return GestureDetector(
                        onTap: () => _changeMonth(month, _currentMonth.year),
                        child: Container(
                          padding: const EdgeInsets.symmetric(vertical: 16, horizontal: 20),
                          decoration: BoxDecoration(
                            color: isSelected ? Colors.grey[100] : Colors.transparent,
                          ),
                          child: Text(
                            _getMonthName(month),
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: isSelected ? FontWeight.w600 : FontWeight.w400,
                              color: isSelected ? AppColors.black : AppColors.grey,
                            ),
                          ),
                        ),
                      );
                    },
                  ),
                ),
                
                // Year picker - SỬA: Tăng phạm vi năm
                Expanded(
                  child: ListView.builder(
                    itemCount: 20, // Tăng từ 10 lên 20 năm
                    itemBuilder: (context, index) {
                      final year = _currentMonth.year - 10 + index; // Từ năm hiện tại -10 đến +10
                      final isSelected = year == _currentMonth.year;
                      
                      return GestureDetector(
                        onTap: () => _changeMonth(_currentMonth.month, year),
                        child: Container(
                          padding: const EdgeInsets.symmetric(vertical: 16, horizontal: 20),
                          decoration: BoxDecoration(
                            color: isSelected ? Colors.grey[100] : Colors.transparent,
                          ),
                          child: Text(
                            '$year',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: isSelected ? FontWeight.w600 : FontWeight.w400,
                              color: isSelected ? AppColors.black : AppColors.grey,
                            ),
                          ),
                        ),
                      );
                    },
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
