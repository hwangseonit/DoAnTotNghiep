class Patient {
  final int? id;
  final String name;
  final String phone;
  final String? email;
  final String? address;
  final String? idCard;
  final String? insuranceNumber;
  final String? dateOfBirth;
  final String? gender;
  final int? userId;
  final DateTime? createdAt;
  final DateTime? updatedAt;

  Patient({
    this.id,
    required this.name,
    required this.phone,
    this.email,
    this.address,
    this.idCard,
    this.insuranceNumber,
    this.dateOfBirth,
    this.gender,
    this.userId,
    this.createdAt,
    this.updatedAt,
    this.verified = false,
  });

  /// Liên kết hồ sơ đã xác thực (PatientResponse.isVerified → JSON "verified"). Backend chỉ cho đặt lịch cho hồ sơ đã xác thực.
  final bool verified;

  factory Patient.fromJson(Map<String, dynamic> json) {
    return Patient(
      id: json['id'],
      name: json['fullName'] ?? json['name'] ?? '',
      phone: json['phone'] ?? '',
      email: json['email'],
      address: json['address'],
      idCard: json['cccd'] ?? json['idCard'],
      insuranceNumber: json['insuranceNumber'],
      dateOfBirth: json['birth'] ?? json['dateOfBirth'],
      gender: json['gender'],
      userId: json['userId'],
      createdAt: json['registrationDate'] != null 
          ? DateTime.parse(json['registrationDate']) 
          : (json['createdAt'] != null ? DateTime.parse(json['createdAt']) : null),
      updatedAt: json['updatedAt'] != null
          ? DateTime.parse(json['updatedAt'])
          : null,
      verified: (json['verified'] ?? json['isVerified']) == true,
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'name': name,
      'phone': phone,
      'email': email,
      'address': address,
      'idCard': idCard,
      'insuranceNumber': insuranceNumber,
      'dateOfBirth': dateOfBirth,
      'gender': gender,
      'userId': userId,
      'createdAt': createdAt?.toIso8601String(),
      'updatedAt': updatedAt?.toIso8601String(),
    };
  }

  Patient copyWith({
    int? id,
    String? name,
    String? phone,
    String? email,
    String? address,
    String? idCard,
    String? insuranceNumber,
    String? dateOfBirth,
    String? gender,
    int? userId,
    DateTime? createdAt,
    DateTime? updatedAt,
  }) {
    return Patient(
      id: id ?? this.id,
      name: name ?? this.name,
      phone: phone ?? this.phone,
      email: email ?? this.email,
      address: address ?? this.address,
      idCard: idCard ?? this.idCard,
      insuranceNumber: insuranceNumber ?? this.insuranceNumber,
      dateOfBirth: dateOfBirth ?? this.dateOfBirth,
      gender: gender ?? this.gender,
      userId: userId ?? this.userId,
      createdAt: createdAt ?? this.createdAt,
      updatedAt: updatedAt ?? this.updatedAt,
      verified: verified,
    );
  }

  @override
  String toString() {
    return 'Patient(id: $id, name: $name, phone: $phone, email: $email)';
  }

  @override
  bool operator ==(Object other) {
    if (identical(this, other)) return true;
    return other is Patient && other.id == id;
  }

  @override
  int get hashCode => id.hashCode;
}
