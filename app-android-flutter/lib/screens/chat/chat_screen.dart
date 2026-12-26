import 'package:flutter/material.dart';
import '../../utils/app_colors.dart';
import '../../utils/app_message.dart';
import '../../services/stomp_hub.dart';
import '../../services/api_endpoints.dart';
import '../../models/message_model.dart';
import '../../models/conversation_model.dart';
import '../../services/chat_service.dart';
import '../../services/stomp_chat_service.dart';
import '../../services/auth_service.dart';
import 'package:shared_preferences/shared_preferences.dart';
// Đã loại bỏ FileService và luồng upload ảnh

class ChatScreen extends StatefulWidget {
  const ChatScreen({super.key});

  @override
  State<ChatScreen> createState() => _ChatScreenState();
}

class _ChatScreenState extends State<ChatScreen> {
  final TextEditingController _messageController = TextEditingController();
  final ScrollController _scrollController = ScrollController();

  List<MessageModel> _messages = [];
  ConversationModel? _currentConversation;
  bool _isLoading = true;
  bool _isSending = false;
  String? _error;
  int? _currentUserId;
  // MOBILE-SYNC-4: đăng ký 'phong' của màn này (một phòng đang mở) + phiên STOMP lúc mở màn.
  VoidCallback? _cancelRoom;
  int? _roomId;
  late final int _session;
  VoidCallback? _cancelSessionEnd;
  bool _wasConnected = false;

  @override
  void initState() {
    super.initState();
    _session = StompHub.session;
    _wasConnected = StompHub.connected;
    StompHub.status.addListener(_onStatus);
    // Đăng xuất/đổi tài khoản khi màn còn mở: bỏ dữ liệu của phiên cũ ngay.
    _cancelSessionEnd = StompHub.onSessionEnd(() {
      if (!mounted) return;
      setState(() {
        _messages = [];
        _currentConversation = null;
        _cancelRoom = null;
        _roomId = null;
        _error = 'Phiên đăng nhập đã kết thúc.';
      });
    });
    _markChatOpen(true);
    _initializeChat();
  }

  bool get _sameSession => mounted && _session == StompHub.session;

  /// Mất kết nối rồi nối lại: hub đã đăng ký lại phòng; nạp lại tin để bù tin đến trong lúc mất kết nối.
  void _onStatus() {
    final now = StompHub.connected;
    if (!mounted) return;
    if (now && !_wasConnected && _roomId != null) {
      _loadMessages(_roomId!);
    }
    _wasConnected = now;
    setState(() {});
  }

  Future<void> _initializeChat() async {
    if (!_sameSession) return;
    setState(() {
      _isLoading = true;
      _error = null;
    });
    try {
      _currentUserId = await AuthService.getCurrentUserId();
      if (!_sameSession) return;
      final result = await ChatService.getConversations();
      if (!_sameSession) return;
      if (result['success'] != true) {
        setState(() => _error = result['message']?.toString() ?? 'Không tải được cuộc trò chuyện');
        return;
      }
      final list = List<ConversationModel>.from(result['data'] as List);
      if (list.isEmpty) {
        setState(() => _error = 'Chưa có cuộc trò chuyện với lễ tân.');
        return;
      }
      _currentConversation = list.first;
      final roomId = int.parse(_currentConversation!.id);
      _listenRoom(roomId);
      await _loadMessages(roomId);
      // Kết nối (nếu chưa); hub tự đăng ký phòng khi onConnect.
      final ok = await StompChatService.connect();
      if (!_sameSession) return;
      if (!ok) {
        setState(() => _error = StompHub.lastErrorCode != null
            ? 'Không kết nối được máy chủ chat (${StompHub.lastErrorCode}).'
            : 'Không kết nối được máy chủ chat. Ứng dụng sẽ tự thử lại.');
      }
    } catch (_) {
      if (_sameSession) setState(() => _error = 'Không tải được cuộc trò chuyện. Vui lòng thử lại.');
    } finally {
      if (_sameSession) setState(() => _isLoading = false);
    }
  }

  void _listenRoom(int roomId) {
    if (_roomId == roomId && _cancelRoom != null) return;
    _cancelRoom?.call();
    _roomId = roomId;
    _cancelRoom = StompChatService.listenChat(roomId, 'phong', (data) {
      if (!_sameSession || _roomId != roomId) return;
      MessageModel message;
      try {
        message = MessageModel.fromJson(data);
      } catch (_) {
        return;
      }
      if (message.conversationId != roomId) return;
      if (message.id != null && _messages.any((m) => m.id == message.id)) return;
      setState(() => _messages.add(message));
      _scrollToBottom();
    });
  }

  @override
  void dispose() {
    StompHub.status.removeListener(_onStatus);
    _cancelSessionEnd?.call();
    // Chỉ gỡ đăng ký 'phong' của màn này; đăng ký nền ('nen', 'badge') giữ nguyên.
    _cancelRoom?.call();
    _cancelRoom = null;
    _messageController.dispose();
    _scrollController.dispose();
    _markChatOpen(false);
    super.dispose();
  }

  Future<void> _markChatOpen(bool isOpen) async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setBool('is_chat_open', isOpen);
      if (isOpen) {
        await prefs.setBool('has_new_chat_badge', false);
      }
    } catch (_) {}
  }

  Future<void> _loadMessages(int conversationId) async {
    try {
      final result = await ChatService.getMessages(conversationId);
      if (!_sameSession || _roomId != conversationId) return;
      if (result['success'] == true) {
        final loaded = List<MessageModel>.from(result['data']['messages'] as List);
        // Giữ tin realtime đến trong lúc đang tải (chưa có trong kết quả)
        final ids = loaded.map((m) => m.id).whereType<int>().toSet();
        final extra = _messages.where((m) => m.id != null && !ids.contains(m.id) && m.conversationId == conversationId);
        setState(() => _messages = [...loaded, ...extra]);
        _scrollToBottom();
      } else {
        setState(() => _error = result['message']?.toString());
      }
    } catch (_) {
      if (_sameSession) setState(() => _error = 'Không tải được tin nhắn.');
    }
  }

  Future<void> _sendMessage() async {
    final text = _messageController.text.trim();
    if (text.isEmpty || _currentConversation == null || _roomId == null) return;
    setState(() => _isSending = true);
    try {
      // Tin của mình hiện khi máy chủ phát lại qua /topic/chat/{id} (đã lưu DB), không thêm trước để tránh trùng.
      final payload = MessageModel(
        conversationId: _roomId!,
        senderId: _currentUserId ?? 0,
        message: text,
        sentTime: DateTime.now(),
      ).toJson();
      await StompChatService.sendChatMessage(payload);
      _messageController.clear();
    } catch (_) {
      if (mounted) {
        showAppMessage(context, 'Lỗi', StompHub.connected
            ? 'Không gửi được tin nhắn. Vui lòng thử lại.'
            : 'Chưa kết nối máy chủ chat. Ứng dụng đang thử kết nối lại, vui lòng gửi lại sau.');
      }
    } finally {
      if (mounted) setState(() => _isSending = false);
    }
  }

  void _scrollToBottom() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_scrollController.hasClients) {
        _scrollController.animateTo(
          _scrollController.position.maxScrollExtent,
          duration: const Duration(milliseconds: 300),
          curve: Curves.easeOut,
        );
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      appBar: AppBar(
        title: Text(
          _currentConversation?.patientName ?? 'Chat hỗ trợ',
          style: const TextStyle(
            color: Colors.white,
            fontWeight: FontWeight.w600,
          ),
        ),
        backgroundColor: AppColors.primary,
        elevation: 0,
        actions: [
          IconButton(
            onPressed: _initializeChat,
            icon: const Icon(Icons.refresh, color: Colors.white),
          ),
        ],
      ),
      body: _isLoading
          ? const Center(child: CircularProgressIndicator())
          : _error != null
              ? Center(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      Icon(
                        Icons.error_outline,
                        size: 64,
                        color: AppColors.error,
                      ),
                      const SizedBox(height: 16),
                      Text(
                        _error!,
                        key: const Key('chat-error'),
                        style: TextStyle(
                          fontSize: 16,
                          color: AppColors.grey,
                        ),
                        textAlign: TextAlign.center,
                      ),
                      const SizedBox(height: 16),
                      ElevatedButton(
                        onPressed: _initializeChat,
                        child: const Text('Thử lại'),
                      ),
                    ],
                  ),
                )
              : Column(
                  children: [
                    if (!StompHub.connected)
                      Container(
                        key: const Key('chat-reconnecting'),
                        width: double.infinity,
                        color: AppColors.lightGrey,
                        padding: const EdgeInsets.symmetric(vertical: 6, horizontal: 16),
                        child: const Text('Đang kết nối lại máy chủ chat…', style: TextStyle(fontSize: 13, color: AppColors.grey)),
                      ),
                    // Messages list
                    Expanded(
                      child: _messages.isEmpty
                          ? const Center(
                              child: Text(
                                'Chưa có tin nhắn nào.\nHãy bắt đầu cuộc trò chuyện!',
                                textAlign: TextAlign.center,
                                style: TextStyle(
                                  fontSize: 16,
                                  color: AppColors.grey,
                                ),
                              ),
                            )
                          : ListView.builder(
                              controller: _scrollController,
                              padding: const EdgeInsets.all(16),
                              itemCount: _messages.length,
                              itemBuilder: (context, index) {
                                final message = _messages[index];
                                // ✅ So sánh senderId với current user ID
                                final isMe = message.senderId == _currentUserId;
                                
                                return _buildMessageBubble(message, isMe);
                              },
                            ),
                    ),
                    
                    // Message input
                    Container(
                      padding: const EdgeInsets.all(16),
                      decoration: BoxDecoration(
                        color: Colors.white,
                        boxShadow: [
                          BoxShadow(
                            color: Colors.black.withOpacity(0.1),
                            blurRadius: 4,
                            offset: const Offset(0, -2),
                          ),
                        ],
                      ),
                      child: Row(
                        children: [
                          // Attach button
                          IconButton(
                            onPressed: _isSending
                                ? null
                                : () => showAppMessage(context, 'Tính năng tạm tắt', 'Gửi ảnh đã được vô hiệu hóa'),
                            icon: const Icon(Icons.attach_file, color: Colors.grey),
                          ),
                          Expanded(
                            child: TextField(
                              key: const Key('chat-input'),
                              controller: _messageController,
                              decoration: InputDecoration(
                                hintText: 'Nhập tin nhắn...',
                                border: OutlineInputBorder(
                                  borderRadius: BorderRadius.circular(24),
                                  borderSide: BorderSide.none,
                                ),
                                filled: true,
                                fillColor: AppColors.lightGrey,
                                contentPadding: const EdgeInsets.symmetric(
                                  horizontal: 16,
                                  vertical: 12,
                                ),
                              ),
                              maxLines: null,
                              textCapitalization: TextCapitalization.sentences,
                            ),
                          ),
                          const SizedBox(width: 8),
                          GestureDetector(
                            key: const Key('chat-send'),
                            onTap: _isSending ? null : _sendMessage,
                            child: Container(
                              width: 48,
                              height: 48,
                              decoration: BoxDecoration(
                                color: _isSending 
                                    ? AppColors.grey 
                                    : AppColors.primary,
                                shape: BoxShape.circle,
                              ),
                              child: _isSending
                                  ? const SizedBox(
                                      width: 20,
                                      height: 20,
                                      child: CircularProgressIndicator(
                                        strokeWidth: 2,
                                        valueColor: AlwaysStoppedAnimation<Color>(Colors.white),
                                      ),
                                    )
                                  : const Icon(
                                      Icons.send,
                                      color: Colors.white,
                                      size: 20,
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

  Widget _buildMessageBubble(MessageModel message, bool isMe) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Row(
        key: ValueKey('message_${message.sentTime.millisecondsSinceEpoch}'),
        mainAxisAlignment: isMe ? MainAxisAlignment.end : MainAxisAlignment.start,
        children: [
          if (!isMe) ...[
            CircleAvatar(
              key: ValueKey('avatar_doctor_${message.sentTime.millisecondsSinceEpoch}'),
              radius: 16,
              backgroundColor: AppColors.secondary,
              child: const Icon(
                Icons.support_agent,
                color: Colors.white,
                size: 16,
              ),
            ),
            const SizedBox(width: 8),
          ],
          Flexible(
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
              decoration: BoxDecoration(
                color: isMe ? AppColors.primary : Colors.grey[200],
                borderRadius: BorderRadius.circular(20).copyWith(
                  bottomRight: isMe ? const Radius.circular(4) : null,
                  bottomLeft: !isMe ? const Radius.circular(4) : null,
                ),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (!isMe) ...[
                    Text(
                      'Nhân viên Hỗ trợ',
                      style: TextStyle(
                        color: AppColors.black,
                        fontWeight: FontWeight.w600,
                        fontSize: 12,
                      ),
                    ),
                    const SizedBox(height: 4),
                  ],
                  Text(
                    message.message,
                    style: TextStyle(
                      color: isMe ? Colors.white : AppColors.black,
                      fontSize: 14,
                    ),
                  ),
                  if (message.urls.isNotEmpty) ...[
                    const SizedBox(height: 8),
                    _buildMessageImages(message.urls, isMe),
                  ],
                  const SizedBox(height: 4),
                  Text(
                    _formatTime(message.sentTime),
                    style: TextStyle(
                      color: isMe 
                          ? Colors.white.withOpacity(0.7)
                          : AppColors.grey,
                      fontSize: 12,
                    ),
                  ),
                ],
              ),
            ),
          ),
          if (isMe) ...[
            const SizedBox(width: 8),
            CircleAvatar(
              key: ValueKey('avatar_patient_${message.sentTime.millisecondsSinceEpoch}'),
              radius: 16,
              backgroundColor: AppColors.primary,
              child: const Icon(
                Icons.person,
                color: Colors.white,
                size: 16,
              ),
            ),
          ],
        ],
      ),
    );
  }

  String _formatTime(DateTime time) {
    final now = DateTime.now();
    final today = DateTime(now.year, now.month, now.day);
    final messageDate = DateTime(time.year, time.month, time.day);
    
    if (messageDate == today) {
      return '${time.hour.toString().padLeft(2, '0')}:${time.minute.toString().padLeft(2, '0')}';
    } else {
      return '${time.day}/${time.month} ${time.hour.toString().padLeft(2, '0')}:${time.minute.toString().padLeft(2, '0')}';
    }
  }

  // Đã loại bỏ hàm _pickAndSendImages do không còn dùng FileService

  String _resolveImageUrl(String url) {
    // Nếu đã là URL đầy đủ, trả thẳng
    if (url.startsWith('http://') || url.startsWith('https://')) return url;
    // Nếu là đường dẫn bắt đầu bằng '/', nối với baseUrl
    if (url.startsWith('/')) return '${ApiEndpoints.baseUrl}$url';
    // Còn lại, thêm '/'
    return '${ApiEndpoints.baseUrl}/$url';
  }

  Widget _buildMessageImages(List<String> urls, bool isMe) {
    return Wrap(
      spacing: 8,
      runSpacing: 8,
      children: urls.map((u) {
        final resolvedUrl = _resolveImageUrl(u);
        return GestureDetector(
          onTap: () => _showImageViewer(urls, urls.indexOf(u)),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(10),
            child: Container(
              color: isMe ? Colors.white.withOpacity(0.15) : Colors.black12,
              child: Image.network(
                resolvedUrl,
                width: 120,
                height: 120,
                fit: BoxFit.cover,
                errorBuilder: (context, error, stack) => Container(
                  width: 120,
                  height: 120,
                  color: Colors.black12,
                  alignment: Alignment.center,
                  child: const Icon(Icons.broken_image, size: 24, color: Colors.grey),
                ),
              ),
            ),
          ),
        );
      }).toList(),
    );
  }

  void _showImageViewer(List<String> urls, int initialIndex) {
    showDialog(
      context: context,
      barrierColor: Colors.black.withOpacity(0.9),
      builder: (_) {
        final controller = PageController(initialPage: initialIndex);
        return GestureDetector(
          onTap: () => Navigator.of(context).pop(),
          child: Stack(
            children: [
              PageView.builder(
                controller: controller,
                itemCount: urls.length,
                itemBuilder: (_, i) => InteractiveViewer(
                  child: Center(
                    child: Image.network(
                      _resolveImageUrl(urls[i]),
                      fit: BoxFit.contain,
                      errorBuilder: (context, error, stack) => const Icon(
                        Icons.broken_image,
                        color: Colors.white,
                        size: 48,
                      ),
                    ),
                  ),
                ),
              ),
              Positioned(
                top: 40,
                right: 20,
                child: IconButton(
                  icon: const Icon(Icons.close, color: Colors.white),
                  onPressed: () => Navigator.of(context).pop(),
                ),
              )
            ],
          ),
        );
      },
    );
  }
}
