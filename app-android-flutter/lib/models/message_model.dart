class MessageModel {
  final int? id;
  final int conversationId;
  final int senderId;
  final String message;
  final DateTime sentTime;
  final List<String> urls;
  final int? lastMessageConversation;

  MessageModel({
    this.id,
    required this.conversationId,
    required this.senderId,
    required this.message,
    required this.sentTime,
    this.urls = const [],
    this.lastMessageConversation,
  });

  factory MessageModel.fromJson(Map<String, dynamic> json) {
    return MessageModel(
      id: json['id'],
      conversationId: json['conversationId'],
      senderId: json['senderId'],
      message: json['message'] ?? '',
      sentTime: DateTime.parse(json['sentTime']),
      urls: json['urls'] != null ? List<String>.from(json['urls']) : [],
      lastMessageConversation: json['lastMessageConversation'],
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'conversationId': conversationId,
      'senderId': senderId,
      'message': message,
      'sentTime': sentTime.toIso8601String(),
      'urls': urls,
      'lastMessageConversation': lastMessageConversation,
    };
  }
}
