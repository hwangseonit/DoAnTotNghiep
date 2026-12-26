import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import '../../utils/app_colors.dart';
import '../../services/notification_service.dart';

class NotificationsScreen extends StatefulWidget {
  const NotificationsScreen({Key? key}) : super(key: key);

  @override
  State<NotificationsScreen> createState() => _NotificationsScreenState();
}

class _NotificationsScreenState extends State<NotificationsScreen>
    with SingleTickerProviderStateMixin {
  late TabController _tabController;
  int _unreadCount = 0;
  
  // Data lists
  List<Map<String, dynamic>> _myNotifications = [];
  List<Map<String, dynamic>> _systemNotifications = [];
  
  // Loading states
  bool _isLoadingMy = false;
  bool _isLoadingSystem = false;

  @override
  void initState() {
    super.initState();
    _tabController = TabController(length: 2, vsync: this);
    _loadNotifications();
  }

  @override
  void dispose() {
    _tabController.dispose();
    super.dispose();
  }
  
  // Load notifications from API
  Future<void> _loadNotifications() async {
    await Future.wait([
      _loadMyNotifications(),
      _loadSystemNotifications(),
    ]);
  }
  
  Future<void> _loadMyNotifications() async {
    setState(() => _isLoadingMy = true);
    
    try {
      final result = await NotificationService.getUserNotifications();
      
      if (result['success'] == true && result['data'] != null) {
        final data = result['data'] as Map<String, dynamic>;
        final notifications = data['notifications'] as List;
        final unreadCount = data['unreadCount'] ?? 0;
        
        setState(() {
          _myNotifications = notifications.cast<Map<String, dynamic>>();
          _unreadCount = unreadCount;
        });
      }
    } catch (e) {
      print('Error loading my notifications: $e');
    } finally {
      setState(() => _isLoadingMy = false);
    }
  }
  
  Future<void> _loadSystemNotifications() async {
    setState(() => _isLoadingSystem = true);
    
    try {
      final result = await NotificationService.getSystemNotifications();
      
      if (result['success'] == true && result['data'] != null) {
        // Backend trả về dạng Page response với content array
        final data = result['data'] as Map<String, dynamic>;
        final notifications = data['content'] as List;
        
        setState(() {
          _systemNotifications = notifications.cast<Map<String, dynamic>>();
        });
      }
    } catch (e) {
      print('Error loading system notifications: $e');
    } finally {
      setState(() => _isLoadingSystem = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        elevation: 0,
        flexibleSpace: Container(
          decoration: const BoxDecoration(
            gradient: LinearGradient(
              colors: AppColors.blueGradient,
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
            ),
          ),
        ),
        leading: IconButton(
          icon: const Icon(Icons.arrow_back, color: Colors.white),
          onPressed: () => Navigator.of(context).pop(),
        ),
        title: const Text(
          'Thông báo',
          style: TextStyle(
            color: Color(0xFFF8FAFC), // Off-white for better contrast
            fontSize: 20,
            fontWeight: FontWeight.bold,
            shadows: [
              Shadow(
                color: Colors.black38,
                blurRadius: 3,
                offset: Offset(0, 1),
              ),
            ],
          ),
        ),
        centerTitle: true,
        bottom: TabBar(
          controller: _tabController,
          indicatorColor: Colors.white,
          indicatorWeight: 3,
          labelColor: Colors.white,
          unselectedLabelColor: Colors.white70,
          labelStyle: const TextStyle(
            fontSize: 16,
            fontWeight: FontWeight.w600,
          ),
          unselectedLabelStyle: const TextStyle(
            fontSize: 16,
            fontWeight: FontWeight.w400,
          ),
          tabs: [
            Tab(
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  const Text('Của tôi'),
                  if (_unreadCount > 0) ...[
                    const SizedBox(width: 8),
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                      decoration: BoxDecoration(
                        color: Colors.red,
                        borderRadius: BorderRadius.circular(10),
                      ),
                      child: Text(
                        '$_unreadCount',
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 12,
                          fontWeight: FontWeight.bold,
                        ),
                      ),
                    ),
                  ],
                ],
              ),
            ),
            const Tab(text: 'Chung'),
          ],
        ),
      ),
      body: TabBarView(
        controller: _tabController,
        children: [
          _buildMyNotifications(),
          _buildGeneralNotifications(),
        ],
      ),
    );
  }

  Widget _buildMyNotifications() {
    if (_isLoadingMy) {
      return const Center(
        child: CircularProgressIndicator(),
      );
    }
    
    if (_myNotifications.isEmpty) {
      return Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(
              Icons.notifications_off_outlined,
              size: 64,
              color: AppColors.grey,
            ),
            const SizedBox(height: 16),
            Text(
              'Chưa có thông báo nào',
              style: TextStyle(
                fontSize: 16,
                color: AppColors.textSecondary,
              ),
            ),
          ],
        ),
      );
    }
    
    return RefreshIndicator(
      onRefresh: _loadMyNotifications,
      child: ListView.builder(
        padding: const EdgeInsets.all(16),
        itemCount: _myNotifications.length,
        itemBuilder: (context, index) {
          final notification = _myNotifications[index];
          return _buildNotificationCardFromData(notification);
        },
      ),
    );
  }

  Widget _buildGeneralNotifications() {
    if (_isLoadingSystem) {
      return const Center(
        child: CircularProgressIndicator(),
      );
    }
    
    if (_systemNotifications.isEmpty) {
      return Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(
              Icons.campaign_outlined,
              size: 64,
              color: AppColors.grey,
            ),
            const SizedBox(height: 16),
            Text(
              'Chưa có thông báo chung nào',
              style: TextStyle(
                fontSize: 16,
                color: AppColors.textSecondary,
              ),
            ),
          ],
        ),
      );
    }
    
    return RefreshIndicator(
      onRefresh: _loadSystemNotifications,
      child: ListView.builder(
        padding: const EdgeInsets.all(16),
        itemCount: _systemNotifications.length,
        itemBuilder: (context, index) {
          final notification = _systemNotifications[index];
          return _buildNotificationCardFromData(notification, isSystem: true);
        },
      ),
    );
  }

  // Format time từ timestamp
  String _formatTime(String? timeString) {
    if (timeString == null) return 'Vừa xong';
    
    try {
      final time = DateTime.parse(timeString);
      final now = DateTime.now();
      final difference = now.difference(time);
      
      if (difference.inMinutes < 60) {
        return '${difference.inMinutes} phút trước';
      } else if (difference.inHours < 24) {
        return '${difference.inHours} giờ trước';
      } else if (difference.inDays < 7) {
        return '${difference.inDays} ngày trước';
      } else if (difference.inDays < 30) {
        return '${(difference.inDays / 7).floor()} tuần trước';
      } else {
        return DateFormat('dd/MM/yyyy').format(time);
      }
    } catch (e) {
      return 'Vừa xong';
    }
  }
  
  // Lấy icon theo loại thông báo
  IconData _getIconByType(String? type) {
    switch (type) {
      case 'DAT_LICH':
        return Icons.medical_services;
      case 'HE_THONG':
        return Icons.campaign;
      default:
        return Icons.notifications;
    }
  }
  
  Widget _buildNotificationCardFromData(Map<String, dynamic> notification, {bool isSystem = false}) {
    final title = notification['title'] ?? 'Thông báo';
    final content = notification['content'] ?? '';
    final time = _formatTime(notification['time']);
    final isRead = isSystem ? true : (notification['isUserRead'] == true);
    final icon = _getIconByType(notification['type']);

    return Container(
      margin: const EdgeInsets.only(bottom: 12),
      decoration: BoxDecoration(
        color: isRead ? AppColors.cardBackground : AppColors.primary.withOpacity(0.05),
        borderRadius: BorderRadius.circular(12),
        border: isRead 
          ? Border.all(color: AppColors.divider, width: 1)
          : Border.all(color: AppColors.primary.withOpacity(0.2), width: 1),
        boxShadow: [
          BoxShadow(
            color: AppColors.shadowLight,
            blurRadius: 8,
            offset: const Offset(0, 2),
          ),
        ],
      ),
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          onTap: () {
            // Mark as read nếu là thông báo cá nhân
            if (!isSystem && !isRead) {
              _markAsRead();
            }
          },
          borderRadius: BorderRadius.circular(12),
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                // Icon with unread indicator
                Stack(
                  children: [
                    Container(
                      padding: const EdgeInsets.all(8),
                      decoration: BoxDecoration(
                        color: AppColors.primary.withOpacity(0.1),
                        borderRadius: BorderRadius.circular(8),
                      ),
                      child: Icon(
                        icon,
                        color: AppColors.primary,
                        size: 20,
                      ),
                    ),
                    if (!isRead)
                      Positioned(
                        right: 0,
                        top: 0,
                        child: Container(
                          width: 8,
                          height: 8,
                          decoration: const BoxDecoration(
                            color: Colors.red,
                            shape: BoxShape.circle,
                          ),
                        ),
                      ),
                  ],
                ),
                const SizedBox(width: 12),
                // Content
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        title,
                        style: TextStyle(
                          fontSize: 15,
                          fontWeight: isRead ? FontWeight.w600 : FontWeight.w700,
                          color: AppColors.textPrimary,
                        ),
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                      ),
                      const SizedBox(height: 4),
                      Text(
                        content,
                        style: TextStyle(
                          fontSize: 13,
                          color: AppColors.textSecondary,
                          height: 1.4,
                        ),
                        maxLines: 3,
                        overflow: TextOverflow.ellipsis,
                      ),
                      const SizedBox(height: 8),
                      Text(
                        time,
                        style: TextStyle(
                          fontSize: 12,
                          color: AppColors.textHint,
                          fontWeight: FontWeight.w500,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  void _markAsRead() async {
    try {
      await NotificationService.markAllAsRead();
      await _loadMyNotifications(); // Reload để cập nhật trạng thái
    } catch (e) {
      print('Error marking as read: $e');
    }
  }
}
