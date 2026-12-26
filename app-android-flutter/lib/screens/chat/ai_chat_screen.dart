import 'package:flutter/material.dart';
import 'package:flutter_markdown/flutter_markdown.dart';
import 'package:markdown/markdown.dart' as md;
import '../booking/booking_type_selection_screen.dart';
import '../booking/service_booking_screen.dart';
import '../patient/patient_selection_screen.dart';
import '../../services/stomp_hub.dart';
import '../../utils/ai_chat_rules.dart';
import '../../utils/clinic_images.dart';
import '../../utils/app_message.dart';
import '../../utils/clinic_booking_rules.dart' show ServiceKind;
import '../../utils/app_colors.dart';
import '../../services/ai_chat_service.dart';
import '../../widgets/typing_indicator.dart';

class AIChatScreen extends StatefulWidget {
  /// Cho phép test thay dịch vụ AI (mặc định gọi chatbot theo AI_API_BASE_URL).
  final AIChatService? service;
  const AIChatScreen({super.key, this.service});

  @override
  State<AIChatScreen> createState() => _AIChatScreenState();
}

class _AIChatScreenState extends State<AIChatScreen> {
  final TextEditingController _messageController = TextEditingController();
  final ScrollController _scrollController = ScrollController();
  final List<ChatMessage> _messages = [];
  late final AIChatService _chatService = widget.service ?? AIChatService();
  bool _isTyping = false;
  // MOBILE-SYNC-4: phòng AI của lượt trò chuyện này (Java tạo ở tin đầu, chatbot trả conversation_id) + phiên đăng nhập.
  int? _conversationId;
  late final int _session;
  VoidCallback? _cancelSessionEnd;

  static const String _greeting =
      'Xin chào! Tôi là trợ lý AI y tế của phòng khám. Tôi có thể giúp bạn:\n- Tư vấn về triệu chứng bệnh\n- Cung cấp kiến thức y học\n- Gợi ý gói khám, dịch vụ phù hợp\n\nBạn đang gặp vấn đề gì về sức khỏe?';

  @override
  void initState() {
    super.initState();
    _session = StompHub.session;
    _messages.add(ChatMessage(text: _greeting, isUser: false, timestamp: DateTime.now()));
    // Đổi tài khoản khi màn còn mở: bỏ hội thoại của phiên cũ.
    _cancelSessionEnd = StompHub.onSessionEnd(() {
      if (!mounted) return;
      setState(() {
        _messages
          ..clear()
          ..add(ChatMessage(text: _greeting, isUser: false, timestamp: DateTime.now()));
        _conversationId = null;
        _isTyping = false;
      });
    });
  }

  @override
  void dispose() {
    _cancelSessionEnd?.call();
    _messageController.dispose();
    _scrollController.dispose();
    super.dispose();
  }

  void _sendMessage() async {
    final message = _messageController.text.trim();
    if (message.isEmpty || _isTyping) return;
    final history = _messages
        .where((m) => m.text.isNotEmpty && !m.isError)
        .map((m) => ChatHistoryMessage(role: m.isUser ? 'user' : 'assistant', content: m.text))
        .toList();
    setState(() {
      _messages.add(ChatMessage(text: message, isUser: true, timestamp: DateTime.now()));
      _isTyping = true;
    });
    _messageController.clear();
    _scrollToBottom();

    try {
      final response = await _chatService.sendMessage(
        message: message,
        conversationHistory: history,
        conversationId: _conversationId,
      );
      if (!mounted || _session != StompHub.session) return; // phiên đã đổi: bỏ kết quả
      setState(() {
        _conversationId ??= response.conversationId;
        _messages.add(ChatMessage(
          text: response.response,
          isUser: false,
          timestamp: DateTime.now(),
          sources: response.sources,
          retrieved: response.retrieved,
          grounded: response.grounded,
          evidenceExpected: response.evidenceExpected,
          showAppointmentCta: response.recommendedServices.isEmpty &&
              (response.needsAppointment || response.recommendedDoctors.isNotEmpty),
          recommendedDoctors: response.recommendedDoctors,
          recommendedServices: response.recommendedServices,
        ));
        _isTyping = false;
      });
      _scrollToBottom();
    } catch (e) {
      if (!mounted || _session != StompHub.session) return;
      setState(() {
        _messages.add(ChatMessage(
          text: e is AIChatException ? e.message : 'Không kết nối được trợ lý AI. Vui lòng thử lại sau.',
          isUser: false,
          timestamp: DateTime.now(),
          isError: true,
        ));
        _isTyping = false;
      });
      _scrollToBottom();
    }
  }

  /// Mở màn đặt lịch cho mục chatbot gợi ý (không tạo lịch trong khung chat).
  void _openBooking(AIRecommendedService s) {
    final t = bookingTargetOf(s);
    final Widget screen = t.package
        ? PatientSelectionScreen(preselectPackageId: t.id)
        : PatientSelectionScreen(
            nextScreen: (id, name) => ServiceBookingScreen(
                kind: t.lab ? ServiceKind.lab : ServiceKind.specialty, patientId: id, patientName: name, preselectServiceId: t.id),
          );
    Navigator.push(context, MaterialPageRoute(builder: (_) => screen));
  }

  // Không hiển thị danh sách nguồn/tài liệu trích dẫn (yêu cầu người dùng 18/11); chỉ giữ dòng cảnh báo thiếu căn cứ.
  Widget _buildSources(ChatMessage m) {
    if (!showNoEvidenceNotice(isAssistant: !m.isUser, grounded: m.grounded, evidenceExpected: m.evidenceExpected)) return const SizedBox.shrink();
    return const Padding(
      key: Key('ai-no-evidence'),
      padding: EdgeInsets.only(top: 6),
      child: Text('Chưa tìm thấy căn cứ trong tài liệu tham khảo của phòng khám cho nội dung này.',
          style: TextStyle(fontSize: 12, color: AppColors.grey)),
    );
  }

  Widget _buildServiceCards(List<AIRecommendedService> services) {
    return Column(
      key: const Key('ai-services'),
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (final s in services)
          Container(
            key: Key('ai-service-${s.isPackage ? 'package' : 'service'}-${s.serviceId}'),
            margin: const EdgeInsets.only(top: 8),
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(12),
              border: Border.all(color: AppColors.primary.withOpacity(0.25)),
            ),
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              AspectRatio(
                aspectRatio: 4 / 3,
                child: ClinicPhoto(key: Key('ai-photo-${s.code}'), path: servicePhotoOf(s.code), fallbackIcon: Icons.medical_services),
              ),
              const SizedBox(height: 8),
              Text(s.serviceName, style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 14)),
              if (s.kindLabel != null) Text(s.kindLabel!, style: const TextStyle(fontSize: 12, color: AppColors.grey)),
              Text(aiPriceText(s), style: const TextStyle(fontSize: 13, color: AppColors.primary)),
              if (s.isClosed)
                const Padding(
                  padding: EdgeInsets.only(top: 4),
                  child: Text('Mục này đang tạm ngừng nhận đặt trực tuyến.', style: TextStyle(fontSize: 12, color: AppColors.grey)),
                )
              else
                Align(
                  alignment: Alignment.centerLeft,
                  child: TextButton.icon(
                    key: Key('ai-book-${s.isPackage ? 'package' : 'service'}-${s.serviceId}'),
                    onPressed: () => _openBooking(s),
                    icon: const Icon(Icons.calendar_month, size: 18),
                    label: Text(s.isPackage ? 'Xem gói & đặt lịch' : 'Đặt lịch'),
                  ),
                ),
            ]),
          ),
        const Padding(
          padding: EdgeInsets.only(top: 6),
          child: Text('Giá và giờ hiển thị để tham khảo, chưa giữ chỗ. Chọn giờ và đặt ở màn đặt lịch.',
              style: TextStyle(fontSize: 11, color: AppColors.grey)),
        ),
      ],
    );
  }

  void _scrollToBottom() {
    Future.delayed(const Duration(milliseconds: 100), () {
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
        elevation: 0,
        backgroundColor: Colors.white,
        leading: IconButton(
          icon: const Icon(Icons.arrow_back, color: AppColors.black),
          onPressed: () => Navigator.pop(context),
        ),
        title: Row(
          children: [
            Container(
              width: 40,
              height: 40,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  colors: AppColors.blueGradient,
                ),
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.smart_toy,
                color: Colors.white,
                size: 24,
              ),
            ),
            const SizedBox(width: 12),
            const Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'Trợ lý AI',
                  style: TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w600,
                    color: AppColors.black,
                  ),
                ),
                Text(
                  'Luôn sẵn sàng hỗ trợ',
                  style: TextStyle(
                    fontSize: 12,
                    color: AppColors.grey,
                  ),
                ),
              ],
            ),
          ],
        ),
        actions: [
          IconButton(
            icon: const Icon(Icons.more_vert, color: AppColors.black),
            onPressed: () {
              // Show options menu
              showModalBottomSheet(
                context: context,
                shape: const RoundedRectangleBorder(
                  borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
                ),
                builder: (context) => Container(
                  padding: const EdgeInsets.all(20),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      ListTile(
                        leading: const Icon(Icons.delete_outline),
                        title: const Text('Xóa lịch sử chat'),
                        onTap: () {
                          Navigator.pop(context);
                          setState(() {
                            _messages.clear();
                            _conversationId = null; // cuộc trò chuyện mới → chatbot tạo phòng AI mới
                            _messages.add(ChatMessage(text: _greeting, isUser: false, timestamp: DateTime.now()));
                          });
                        },
                      ),
                      ListTile(
                        leading: const Icon(Icons.info_outline),
                        title: const Text('Về trợ lý AI'),
                        onTap: () {
                          Navigator.pop(context);
                          showDialog(
                            context: context,
                            builder: (context) => AlertDialog(
                              title: const Text('Trợ lý AI'),
                              content: const Text(
                                'Trợ lý AI được phát triển để hỗ trợ bạn:\n\n'
                                '• Tư vấn dịch vụ y tế\n'
                                '• Đặt lịch khám nhanh chóng\n'
                                '• Giải đáp thắc mắc sức khỏe\n'
                                '• Hỗ trợ 24/7\n\n'
                                'Phiên bản: 1.0.0',
                              ),
                              actions: [
                                TextButton(
                                  onPressed: () => Navigator.pop(context),
                                  child: const Text('Đóng'),
                                ),
                              ],
                            ),
                          );
                        },
                      ),
                    ],
                  ),
                ),
              );
            },
          ),
        ],
      ),
      body: Column(
        children: [
          // Messages list
          Expanded(
            child: ListView.builder(
              controller: _scrollController,
              padding: const EdgeInsets.all(16),
              itemCount: _messages.length + (_isTyping ? 1 : 0),
              itemBuilder: (context, index) {
                if (index == _messages.length && _isTyping) {
                  return _buildTypingIndicator();
                }
                return _buildMessageBubble(_messages[index]);
              },
            ),
          ),

          // Suggested questions (only show when no messages)
          if (_messages.length == 1)
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    'Gợi ý câu hỏi:',
                    style: TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w600,
                      color: AppColors.grey,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children: [
                      _buildSuggestedChip('Đặt lịch khám bệnh'),
                      _buildSuggestedChip('Giá dịch vụ khám'),
                      _buildSuggestedChip('Tư vấn triệu chứng'),
                    ],
                  ),
                  const SizedBox(height: 16),
                ],
              ),
            ),

          // Input field
          Container(
            padding: const EdgeInsets.all(16),
            decoration: BoxDecoration(
              color: Colors.white,
              boxShadow: [
                BoxShadow(
                  color: Colors.black.withOpacity(0.05),
                  blurRadius: 10,
                  offset: const Offset(0, -2),
                ),
              ],
            ),
            child: SafeArea(
              child: Row(
                children: [
                  Expanded(
                    child: Container(
                      padding: const EdgeInsets.symmetric(horizontal: 16),
                      decoration: BoxDecoration(
                        color: AppColors.lightGrey,
                        borderRadius: BorderRadius.circular(24),
                      ),
                      child: TextField(
                        key: const Key('ai-input'),
                        controller: _messageController,
                        decoration: const InputDecoration(
                          hintText: 'Nhập tin nhắn...',
                          border: InputBorder.none,
                          hintStyle: TextStyle(
                            color: AppColors.grey,
                            fontSize: 14,
                          ),
                        ),
                        maxLines: null,
                        textInputAction: TextInputAction.send,
                        onSubmitted: (_) => _sendMessage(),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  GestureDetector(
                    key: const Key('ai-send'),
                    onTap: _sendMessage,
                    child: Container(
                      width: 48,
                      height: 48,
                      decoration: BoxDecoration(
                        gradient: LinearGradient(
                          colors: AppColors.blueGradient,
                        ),
                        shape: BoxShape.circle,
                      ),
                      child: const Icon(
                        Icons.send,
                        color: Colors.white,
                        size: 20,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildMessageBubble(ChatMessage message) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: Row(
        mainAxisAlignment:
            message.isUser ? MainAxisAlignment.end : MainAxisAlignment.start,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (!message.isUser) ...[
            Container(
              width: 32,
              height: 32,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  colors: AppColors.blueGradient,
                ),
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.smart_toy,
                color: Colors.white,
                size: 18,
              ),
            ),
            const SizedBox(width: 8),
          ],
          Flexible(
            child: Column(
              crossAxisAlignment: message.isUser
                  ? CrossAxisAlignment.end
                  : CrossAxisAlignment.start,
              children: [
                Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    color: message.isUser
                        ? AppColors.primary
                        : Colors.white,
                    borderRadius: BorderRadius.only(
                      topLeft: const Radius.circular(16),
                      topRight: const Radius.circular(16),
                      bottomLeft: Radius.circular(message.isUser ? 16 : 4),
                      bottomRight: Radius.circular(message.isUser ? 4 : 16),
                    ),
                    boxShadow: [
                      BoxShadow(
                        color: Colors.black.withOpacity(0.05),
                        blurRadius: 5,
                        offset: const Offset(0, 2),
                      ),
                    ],
                  ),
                  child: message.isUser
                      ? Text(
                          message.text,
                          style: const TextStyle(
                            fontSize: 14,
                            color: Colors.white,
                            height: 1.4,
                          ),
                        )
                      : _buildAssistantContent(message.text),
                ),
                if (!message.isUser && !message.isError) _buildSources(message),
                if (!message.isUser && (message.recommendedServices ?? const []).isNotEmpty)
                  _buildServiceCards(message.recommendedServices!),
                if (!message.isUser && (message.showAppointmentCta == true)) ...[
                  const SizedBox(height: 8),
                  if ((message.recommendedDoctors ?? []).isNotEmpty)
                    _buildDoctorChips(message.recommendedDoctors!),
                  const SizedBox(height: 8),
                  Align(
                    alignment: Alignment.centerLeft,
                    child: ElevatedButton.icon(
                      style: ElevatedButton.styleFrom(
                        backgroundColor: AppColors.primary,
                        foregroundColor: Colors.white,
                        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(24),
                        ),
                      ),
                      onPressed: () {
                        Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (context) => const BookingTypeSelectionScreen(),
                          ),
                        );
                      },
                      icon: const Icon(Icons.calendar_month),
                      label: const Text('Đặt lịch ngay'),
                    ),
                  ),
                ],
                const SizedBox(height: 4),
                Text(
                  _formatTime(message.timestamp),
                  style: const TextStyle(
                    fontSize: 12,
                    color: AppColors.grey,
                  ),
                ),
              ],
            ),
          ),
          if (message.isUser) ...[
            const SizedBox(width: 8),
            Container(
              width: 32,
              height: 32,
              decoration: const BoxDecoration(
                color: AppColors.lightGrey,
                shape: BoxShape.circle,
              ),
              child: const Icon(
                Icons.person,
                color: AppColors.grey,
                size: 18,
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _buildTypingIndicator() {
    return Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: Row(
        children: [
          Container(
            width: 32,
            height: 32,
            decoration: BoxDecoration(
              gradient: LinearGradient(
                colors: AppColors.blueGradient,
              ),
              shape: BoxShape.circle,
            ),
            child: const Icon(
              Icons.smart_toy,
              color: Colors.white,
              size: 18,
            ),
          ),
          const SizedBox(width: 8),
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: Colors.white,
              borderRadius: BorderRadius.circular(16),
              boxShadow: [
                BoxShadow(
                  color: Colors.black.withOpacity(0.05),
                  blurRadius: 5,
                  offset: const Offset(0, 2),
                ),
              ],
            ),
            child: const TypingIndicator(
              dotColor: AppColors.primary,
              dotSize: 8.0,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildSuggestedChip(String text) {
    return GestureDetector(
      onTap: () {
        _messageController.text = text;
        _sendMessage();
      },
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(20),
          border: Border.all(
            color: AppColors.primary.withOpacity(0.3),
          ),
        ),
        child: Text(
          text,
          style: const TextStyle(
            fontSize: 13,
            color: AppColors.primary,
          ),
        ),
      ),
    );
  }

  String _formatTime(DateTime time) {
    return '${time.hour.toString().padLeft(2, '0')}:${time.minute.toString().padLeft(2, '0')}';
  }

  // Build rich content for assistant messages using Markdown with basic HTML cleanup
  Widget _buildAssistantContent(String rawText) {
    final data = _cleanMarkdown(rawText);
    return MarkdownBody(
      data: data,
      selectable: true,
      styleSheet: MarkdownStyleSheet.fromTheme(Theme.of(context)).copyWith(
        p: const TextStyle(fontSize: 14, color: AppColors.black, height: 1.4),
        h1: const TextStyle(fontSize: 20, fontWeight: FontWeight.w700),
        h2: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700),
        h3: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
        listBullet: const TextStyle(color: AppColors.black, fontSize: 14),
        tableBody: const TextStyle(fontSize: 13),
        blockquote: const TextStyle(fontSize: 13, color: AppColors.grey),
      ),
      extensionSet: md.ExtensionSet.gitHubWeb,
      softLineBreak: true,
      onTapLink: (_, href, __) async {
        // noop: we avoid adding url_launcher; links will be selectable
      },
    );
  }

  // Hiển thị danh sách bác sĩ gợi ý dạng chip
  Widget _buildDoctorChips(List<RecommendedDoctor> doctors) {
    final items = doctors.take(3).toList();
    return Wrap(
      spacing: 8,
      runSpacing: 8,
      children: items.map((d) {
        final subtitle = d.specialty.isNotEmpty ? ' • ${d.specialty}' : '';
        return Container(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          decoration: BoxDecoration(
            color: AppColors.lightGrey,
            borderRadius: BorderRadius.circular(20),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(Icons.local_hospital, size: 16, color: AppColors.primary),
              const SizedBox(width: 6),
              Text(
                '${d.doctorName}$subtitle',
                style: const TextStyle(fontSize: 12, color: AppColors.black),
              ),
            ],
          ),
        );
      }).toList(),
    );
  }

  // Convert common HTML artifacts from the backend into Markdown-friendly text
  String _cleanMarkdown(String input) {
    var text = input
        .replaceAll('\r', '')
        .replaceAll('<br>', '\n')
        .replaceAll('<br/>', '\n')
        .replaceAll('<br />', '\n')
        .replaceAll('&nbsp;', ' ');

    // Bold/italic simple replacements
    text = text.replaceAllMapped(
      RegExp(r'<b>(.*?)<\/b>', dotAll: true),
      (m) => '**${m.group(1)}**',
    );
    text = text.replaceAllMapped(
      RegExp(r'<strong>(.*?)<\/strong>', dotAll: true),
      (m) => '**${m.group(1)}**',
    );
    text = text.replaceAllMapped(
      RegExp(r'<i>(.*?)<\/i>', dotAll: true),
      (m) => '_${m.group(1)}_',
    );

    // Remove any residual HTML tags conservatively (keep table pipes etc.)
    text = text.replaceAll(RegExp(r'<(?!\/??br\b)[^>]+>'), '');

    // Mã trích dẫn nguồn [S1], [S2]... không hiển thị cho người dùng
    text = text.replaceAll(RegExp(r's*[Sd+]'), '');

    // Trim excessive blank lines
    text = text.replaceAll(RegExp(r'\n{3,}'), '\n\n');

    return text.trim();
  }
}

class ChatMessage {
  final String text;
  final bool isUser;
  final DateTime timestamp;
  final List<AISource>? sources;
  final List<AISource>? retrieved;
  final bool? grounded;
  final bool? evidenceExpected;
  final bool isError;
  final bool? showAppointmentCta;
  final List<RecommendedDoctor>? recommendedDoctors;
  final List<AIRecommendedService>? recommendedServices;

  ChatMessage({
    required this.text,
    required this.isUser,
    required this.timestamp,
    this.sources,
    this.retrieved,
    this.grounded,
    this.evidenceExpected,
    this.isError = false,
    this.showAppointmentCta,
    this.recommendedDoctors,
    this.recommendedServices,
  });
}
