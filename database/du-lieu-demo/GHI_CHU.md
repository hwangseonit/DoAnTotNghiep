# Dữ liệu demo đầy đủ (tùy chọn, không tự nạp)

- `du-lieu.sql`: toàn bộ cơ sở dữ liệu demo `pk_local` (cấu trúc và dữ liệu, gồm danh mục dịch vụ và gói khám). Dữ liệu giả.
- `khoa-va-mat-khau.env`: khóa mã hóa của dữ liệu này và mật khẩu các tài khoản demo trong đó.
- `application-local.yml`: cấu hình profile `local` đã dùng khi tạo dữ liệu.

Chạy bình thường chỉ cần `../schema.sql` và `../seed.sql` (Docker Compose tự nạp).

Lưu ý: các trường bệnh nhân và phiếu khám trong `du-lieu.sql` được mã hóa bằng khóa trong `khoa-va-mat-khau.env`,
khác khóa của cấu hình mặc định. Muốn đọc được phải chạy backend ở profile `local` với khóa đó.
Cách này chưa được chạy thử trên bản đóng gói.
