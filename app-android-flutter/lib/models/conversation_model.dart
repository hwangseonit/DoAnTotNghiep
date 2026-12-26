class ConversationModel {
  final String id;
  final String patientName;
  final String responder;
  final bool isNewMessage;

  ConversationModel({
    required this.id,
    required this.patientName,
    required this.responder,
    this.isNewMessage = false,
  });

  factory ConversationModel.fromJson(Map<String, dynamic> json) {
    return ConversationModel(
      id: json['id'].toString(),
      patientName: json['patientName'] ?? '',
      responder: json['responder'] ?? '',
      isNewMessage: json['isNewMessage'] ?? false,
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'patientName': patientName,
      'responder': responder,
      'isNewMessage': isNewMessage,
    };
  }
}
