# Nguồn ảnh DATN_Mobile (18/11/2026) — 22 ảnh, mỗi ô một ảnh nguồn riêng

Ảnh đã tạo bằng `xu-ly-anh.ps1` (chỉ cắt đúng tỉ lệ khung + nén JPEG, không đổi màu/ghép). Kiểm trùng: `kiem-trung-anh.ps1` → 22 ảnh, 0 cặp trùng/gần trùng (cặp gần nhất 16 bit, ngưỡng 10).

Ảnh lấy lại từ web bệnh nhân (đã có CREDITS riêng trong `phongkham-client-main/src/assets/images/*/CREDITS.txt`): Pexels License (miễn phí, không bắt buộc ghi nguồn), trừ KHAM_DINH_DUONG (CC0, James Sutton, Unsplash qua Wikimedia Commons).

| Ô | Tệp mobile | Nguồn |
|---|---|---|
| GOI_KHAM_NHANH | services/ | Pexels 7108344 |
| GOI_KSK_CB | services/ | Pexels 5215000 |
| GOI_KSK_TQ | services/ | Pexels 8460100 |
| GOI_THAN_HUYET_HOC | services/ | Pexels 8460346 |
| GOI_TIEU_DUONG | services/ | Pexels 6941101 |
| GOI_TU_VAN_DINH_DUONG | services/ | Pexels 15319040 |
| KHAM_DINH_DUONG | services/ | CC0, James Sutton (Wikimedia Commons) |
| PKLT-DV-01 | services/ | Pexels 5215013 |
| PKLT-MW-DV01 | services/ | Pexels 4269203 |
| PKLT-MW-XN01 | services/ | Pexels 6629391 |
| XN_MAU_TQ | services/ | Pexels 33105678 |
| **XN_CREATININ (mới)** | services/ | Wikimedia Commons, "374 MDG enhances operational readiness at Yokota (9003485).jpg", Public domain, U.S. Air Force photo by Airman 1st Class David S. Calcote |
| Khoa Khám bệnh | departments/kham-benh | Pexels 5215022 |
| Khoa Khám tổng quát | departments/kham-tong-quat | Pexels 7579831 |
| **Khoa Nội tổng quát (mới)** | departments/noi-tong-quat | Wikimedia Commons, "Doctor examines patient with stethoscope.jpg", Public domain (National Cancer Institute, NIH) |
| Khoa Xét nghiệm | departments/xet-nghiem | Pexels 9574519 |
| Banner 1 | home/banner-dat-lich | Pexels 6129507 |
| Banner 2 | home/banner-ket-qua | Pexels 6129206 |
| Khối hero trang chủ | home/app-hero | Pexels 4266944 |
| Tin 1 | news/dat-lich-truc-tuyen | Pexels 6809657 |
| Tin 2 | news/chuan-bi-truoc-khi-kham | Pexels 12599544 |
| **Tin 3 (mới)** | news/cham-soc-tieu-hoa | Wikimedia Commons, "20120106-OC-AMW-0752 (7943576876).jpg", Public domain, U.S. Department of Agriculture / Ken Hammond |

Metadata giấy phép lấy từ API Wikimedia Commons: `commons-metadata.json`. Ảnh người mẫu nước ngoài, chỉ minh họa chủ đề. Trang Pexels chặn truy cập tự động nên chưa đối chiếu được tên tác giả từng ảnh (như ghi chú của web).

## Kiểm trùng
`local-dev/backup/MOBILE-IMAGES-20261118/kiem-trung-anh.ps1`: SHA-256 + dHash 64-bit, ngưỡng 14 bit. 22 ảnh thật: cặp gần nhất cách nhau 16 bit (đạt). Đối chứng âm: bản cắt 12% + đổi màu của một ảnh cách ảnh gốc 12 bit → bị bắt.
