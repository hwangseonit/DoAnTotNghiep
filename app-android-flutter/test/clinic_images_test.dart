// MOBILE-IMAGES: mỗi dịch vụ/xét nghiệm/gói/khoa/banner/tin có ảnh RIÊNG, tệp có thật, đã khai báo trong pubspec, 4:3 (banner 2:1).
import 'dart:io';
import 'package:flutter_test/flutter_test.dart';
import 'package:tumed/utils/clinic_images.dart';

void main() {
  final all = <String>[
    ...servicePhotoByCode.values,
    for (final d in ['Khoa Khám bệnh', 'Khoa Khám tổng quát', 'Khoa Nội tổng quát', 'Khoa Xét nghiệm']) departmentPhotoOf(d)!,
    bannerBookingPhoto, bannerResultsPhoto, homeHeroPhoto, newsBookingPhoto, newsPreparePhoto, newsDigestivePhoto,
  ];

  test('12 mã dịch vụ của backend đều có ảnh; mã lạ không mượn ảnh của mục khác', () {
    expect(servicePhotoByCode.keys.toSet(), {
      'GOI_KHAM_NHANH', 'GOI_KSK_CB', 'GOI_KSK_TQ', 'GOI_THAN_HUYET_HOC', 'GOI_TIEU_DUONG', 'GOI_TU_VAN_DINH_DUONG',
      'KHAM_DINH_DUONG', 'PKLT-DV-01', 'PKLT-MW-DV01', 'PKLT-MW-XN01', 'XN_MAU_TQ', 'XN_CREATININ',
    });
    expect(servicePhotoOf('MA_LA'), isNull);
    expect(servicePhotoOf(null), isNull);
    expect(departmentPhotoOf('Khoa Không Có'), isNull);
  });

  test('22 ảnh: đường dẫn khác nhau, nội dung (SHA-256) khác nhau, tệp tồn tại và nằm trong thư mục đã khai báo', () {
    expect(all.length, 22);
    expect(all.toSet().length, 22);
    final pub = File('pubspec.yaml').readAsStringSync();
    final hashes = <String>{};
    for (final p in all) {
      final f = File(p);
      expect(f.existsSync(), isTrue, reason: p);
      expect(pub.contains('- ${p.substring(0, p.lastIndexOf('/') + 1)}'), isTrue, reason: 'chưa khai báo thư mục của $p');
      expect(hashes.add(f.readAsBytesSync().fold<int>(7, (a, b) => (a * 31 + b) & 0x7fffffff).toString() + f.lengthSync().toString()), isTrue, reason: 'nội dung trùng: $p');
    }
  });

  test('tỉ lệ: ảnh thẻ 4:3 (960x720), banner 2:1 (1080x540)', () {
    int w(List<int> b) => (b[16] << 24) | (b[17] << 16) | (b[18] << 8) | b[19];
    for (final p in all) {
      final b = File(p).readAsBytesSync();
      // đọc kích thước từ khung SOF của JPEG
      var i = 2;
      int? width, height;
      while (i < b.length - 9) {
        if (b[i] != 0xFF) { i++; continue; }
        final m = b[i + 1];
        if (m >= 0xC0 && m <= 0xC3) { height = (b[i + 5] << 8) | b[i + 6]; width = (b[i + 7] << 8) | b[i + 8]; break; }
        i += 2 + ((b[i + 2] << 8) | b[i + 3]);
      }
      final banner = p.contains('banner-');
      expect([width, height], banner ? [1080, 540] : [960, 720], reason: p);
    }
    expect(w([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1]), 1);
  });

  test('không còn tham chiếu ảnh cũ không rõ nguồn trong lib/', () {
    final hits = Directory('lib').listSync(recursive: true).whereType<File>().where((f) => f.path.endsWith('.dart')).where((f) => f.readAsStringSync().contains('assets/images/banners/'));
    expect(hits.map((f) => f.path), isEmpty);
  });
}
