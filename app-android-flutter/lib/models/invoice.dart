class InvoiceResponse {
  final int id;
  final String code;
  final String paymentMethod;
  final int totalAmount;
  final int paidAmount;
  final String status;
  final int examFee;
  final String date;
  
  InvoiceResponse({
    required this.id,
    required this.code,
    required this.paymentMethod,
    required this.totalAmount,
    required this.paidAmount,
    required this.status,
    required this.examFee,
    required this.date,
  });
  
  factory InvoiceResponse.fromJson(Map<String, dynamic> json) {
    return InvoiceResponse(
      id: json['id'] ?? 0,
      code: json['code'] ?? '',
      paymentMethod: json['paymentMethod'] ?? '',
      totalAmount: json['totalAmount'] ?? 0,
      paidAmount: json['paidAmount'] ?? 0,
      status: json['status'] ?? '',
      examFee: json['examFee'] ?? 0,
      date: json['date'] ?? '',
    );
  }
  
  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'code': code,
      'paymentMethod': paymentMethod,
      'totalAmount': totalAmount,
      'paidAmount': paidAmount,
      'status': status,
      'examFee': examFee,
      'date': date,
    };
  }
  
  @override
  String toString() {
    return 'InvoiceResponse(id: $id, code: $code, totalAmount: $totalAmount, status: $status)';
  }
}
