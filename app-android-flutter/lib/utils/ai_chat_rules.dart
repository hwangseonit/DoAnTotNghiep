// MOBILE-SYNC-4: quy tắc thuần của trợ lý AI, đối chiếu web phongkham-client-main/src/services/aiService.js
// (splitSources, showNoEvidenceNotice, buildServiceBookingTarget, sourcePdfFilename, buildAiPdfUrl).

/// Nguồn tài liệu chatbot trả về (sources: đoạn được trích [S#]; retrieved: đoạn chỉ được tìm thấy).
class AISource {
  final String? id; // "S1"…
  final String documentName;
  final int page;
  final String? pdfFilename;
  final bool cited;

  const AISource({this.id, required this.documentName, required this.page, this.pdfFilename, this.cited = true});

  factory AISource.fromJson(Map<String, dynamic> j, {bool defaultCited = true}) => AISource(
        id: j['id']?.toString(),
        documentName: j['document_name']?.toString() ?? '',
        page: j['page'] is int ? j['page'] as int : int.tryParse('${j['page']}') ?? 0,
        pdfFilename: j['pdf_filename']?.toString(),
        cited: j['cited'] is bool ? j['cited'] as bool : defaultCited,
      );
}

/// Mục gợi ý đặt lịch (gói khám / dịch vụ khám / xét nghiệm) — chỉ mục đang mở bán.
class AIRecommendedService {
  final int? serviceId;
  final String? code; // mã dịch vụ backend (để lấy ảnh riêng của mục)
  final String serviceName;
  final String? serviceType; // DICH_VU | XET_NGHIEM
  final String? kind; // package | service | lab
  final String? kindLabel;
  final num? price;
  final int? versionId;
  final String? slotsStatus; // ok | closed | error

  const AIRecommendedService({
    this.serviceId,
    this.code,
    required this.serviceName,
    this.serviceType,
    this.kind,
    this.kindLabel,
    this.price,
    this.versionId,
    this.slotsStatus,
  });

  factory AIRecommendedService.fromJson(Map<String, dynamic> j) => AIRecommendedService(
        serviceId: j['service_id'] is int ? j['service_id'] as int : int.tryParse('${j['service_id']}'),
        code: j['code']?.toString(),
        serviceName: j['service_name']?.toString() ?? '',
        serviceType: j['service_type']?.toString(),
        kind: j['kind']?.toString(),
        kindLabel: j['kind_label']?.toString(),
        price: j['price'] is num ? j['price'] as num : null,
        versionId: j['version_id'] is int ? j['version_id'] as int : int.tryParse('${j['version_id'] ?? ''}'),
        slotsStatus: j['slots_status']?.toString(),
      );

  /// Gói khám: kind=package, hoặc backend cũ chưa có kind nhưng có version_id (như web).
  bool get isPackage => kind == 'package' || (kind == null && versionId != null);
  bool get isClosed => slotsStatus == 'closed';
}

/// Đích mở màn đặt lịch (KHÔNG tạo lịch trong khung chat): gói → luồng M1 (chọn người khám → gói chọn sẵn);
/// dịch vụ khám / xét nghiệm → luồng M2 (chọn người khám → dịch vụ chọn sẵn).
class AIBookingTarget {
  final bool package;
  final int? id;
  final bool lab;
  const AIBookingTarget({required this.package, this.id, this.lab = false});
}

AIBookingTarget bookingTargetOf(AIRecommendedService s) {
  final id = (s.serviceId != null && s.serviceId! > 0) ? s.serviceId : null;
  if (s.isPackage) return AIBookingTarget(package: true, id: id);
  return AIBookingTarget(package: false, id: id, lab: s.serviceType == 'XET_NGHIEM' || s.kind == 'lab');
}

/// Tách nguồn: backend mới có `retrieved` → cited = sources có cited != false; related = sources cited=false + retrieved.
/// Backend cũ (không có retrieved) → legacy: mọi sources hiện chung "Nguồn tham khảo".
class SplitSources {
  final bool legacy;
  final List<AISource> cited;
  final List<AISource> related;
  const SplitSources(this.legacy, this.cited, this.related);
}

SplitSources splitSources(List<AISource> sources, List<AISource>? retrieved) {
  if (retrieved == null) return SplitSources(true, sources, const []);
  return SplitSources(false, sources.where((s) => s.cited).toList(),
      [...sources.where((s) => !s.cited), ...retrieved]);
}

/// Dòng "Chưa tìm thấy căn cứ…": chỉ khi grounded=false VÀ câu hỏi cần căn cứ y khoa (evidence_expected != false).
bool showNoEvidenceNotice({required bool isAssistant, bool? grounded, bool? evidenceExpected}) =>
    isAssistant && grounded == false && evidenceExpected != false;

String sourcePdfFilename(AISource s) =>
    (s.pdfFilename != null && s.pdfFilename!.isNotEmpty) ? s.pdfFilename! : '${s.documentName.replaceAll(RegExp(r'_structure$'), '')}.pdf';

String buildAiPdfUrl(String aiBase, String pdfFilename, int page) {
  final base = '$aiBase/api/pdfs/${Uri.encodeComponent(pdfFilename)}';
  return page > 0 ? '$base#page=$page' : base;
}

/// "200.000đ" (+ " (dự kiến)" khi là mục danh mục có nhãn loại, như web).
String aiPriceText(AIRecommendedService s) {
  if (s.price == null) return 'Giá: liên hệ';
  final str = s.price!.round().toString();
  final b = StringBuffer();
  for (var i = 0; i < str.length; i++) {
    if (i > 0 && (str.length - i) % 3 == 0) b.write('.');
    b.write(str[i]);
  }
  return '${b}đ${s.kindLabel != null ? ' (dự kiến)' : ''}';
}
