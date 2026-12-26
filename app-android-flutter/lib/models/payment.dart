class PaymentResponse {
  final int invoiceId;
  final String qrCode;
  final int orderCode;
  final int? amount; // Thêm field amount
  
  PaymentResponse({
    required this.invoiceId,
    required this.qrCode,
    required this.orderCode,
    this.amount,
  });
  
  factory PaymentResponse.fromJson(Map<String, dynamic> json) {
    return PaymentResponse(
      invoiceId: json['invoiceId'] ?? 0,
      qrCode: json['qrCode'] ?? '',
      orderCode: json['orderCode'] ?? 0,
      amount: json['amount'],
    );
  }
  
  Map<String, dynamic> toJson() {
    return {
      'invoiceId': invoiceId,
      'qrCode': qrCode,
      'orderCode': orderCode,
      'amount': amount,
    };
  }
  
  @override
  String toString() {
    return 'PaymentResponse(invoiceId: $invoiceId, qrCode: $qrCode, orderCode: $orderCode, amount: $amount)';
  }
}
