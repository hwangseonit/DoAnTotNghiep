# Hệ thống quản lý phòng khám đa khoa thông minh hỗ trợ hành trình người bệnh

Mã nguồn đồ án tốt nghiệp của Nhóm 08, K25CNTTA, Học viện Ngân hàng.

Thư mục này chỉ chứa mã nguồn và cấu hình. Thư viện phụ thuộc và bản build không kèm theo (chỉ mục tìm kiếm của trợ lý AI đã có sẵn); người nhận cài và build theo hướng dẫn dưới đây. Cơ sở dữ liệu và Redis chạy bằng Docker với dữ liệu mẫu có sẵn, nên không cần cài MySQL hay Redis riêng.

## Cấu trúc

| Thư mục | Thành phần | Công nghệ |
|---|---|---|
| `backend-spring-boot` | Máy chủ REST API, WebSocket/STOMP | Java 17, Spring Boot 3.5.5, Maven |
| `web-nguoi-benh` | Website cho người bệnh | React 19, Vite |
| `dashboard-nhan-su` | Cổng nhân sự (lễ tân, bác sĩ, quản trị viên) | React 19, TypeScript, Vite |
| `app-android-flutter` | Ứng dụng Android cho người bệnh | Flutter (Dart SDK ^3.8.1) |
| `ai-rag-service` | Trợ lý AI RAG (mã chính ở `rag-gemini`) | Python 3.11, FastAPI, BGE-M3, FAISS, Gemini |
| `database` | `schema.sql` (cấu trúc 42 bảng), `seed.sql` (dữ liệu mẫu), `du-lieu-demo/` (dữ liệu demo đầy đủ, tùy chọn) | MySQL 8.4 |
| `docker-compose.yml` | MySQL 8.4 và Redis 7, tự nạp `schema.sql` và `seed.sql` | Docker |

## Cần cài trước

- Docker Desktop (đang chạy), JDK 17, Node.js 20 trở lên, Python 3.11
- Flutter SDK, chỉ cần nếu chạy ứng dụng Android

## Thứ tự chạy

### 1. Cơ sở dữ liệu và Redis

Từ thư mục gốc của bản nộp:

```bash
docker compose up -d
```

Lần đầu, MySQL tự tạo cơ sở dữ liệu `datn`, nạp `database/schema.sql` rồi `database/seed.sql` (mất khoảng nửa phút). Muốn nạp lại từ đầu: `docker compose down -v` rồi `docker compose up -d`.

### 2. Backend

File `backend-spring-boot/.env` đã có sẵn cấu hình trỏ tới MySQL và Redis ở bước 1 cùng các khóa dịch vụ của nhóm (`.env.example` giải thích từng biến). Trên Windows:

```powershell
cd backend-spring-boot
.\chay-backend.ps1
```

Trên Linux/macOS:

```bash
cd backend-spring-boot
set -a; . ./.env; set +a
./mvnw spring-boot:run
```

Máy chủ chạy ở `http://localhost:8080`; tài liệu API ở `http://localhost:8080/docs`. Lần đầu Maven tải thư viện nên cần mạng.

### 3. Trợ lý AI

```bash
cd ai-rag-service/rag-gemini
python -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
python backend_gemini.py                              # chạy ở http://localhost:8000
```

File `.env` của dịch vụ AI và chỉ mục FAISS (`vector_db_bge_m3`) đã có sẵn. Lần chạy đầu tải mô hình BGE-M3, cần mạng và vài GB dung lượng. Chỉ khi đổi tài liệu trong `../medical_documents` mới cần chạy lại `python pdf_indexer.py`. Có thể bỏ qua bước này nếu chỉ thử các chức năng không dùng trợ lý AI.

### 4. Website người bệnh và cổng nhân sự

```bash
cd web-nguoi-benh
npm install
npm run dev              # thường chạy ở http://localhost:5173; build: npm run build
```

```bash
cd dashboard-nhan-su
npm install
npm run dev              # cổng kế tiếp (thường 5174); build: npm run build
```

Cả hai mặc định gọi backend ở `http://localhost:8080` và trợ lý AI ở `http://localhost:8000`.

### 5. Ứng dụng Android

```bash
cd app-android-flutter
flutter pub get
flutter run --dart-define=API_BASE_URL=http://10.0.2.2:8080 --dart-define=AI_API_BASE_URL=http://10.0.2.2:8000
```

`10.0.2.2` là địa chỉ máy tính khi chạy trên máy ảo Android; với điện thoại thật dùng địa chỉ IP của máy tính trong cùng mạng. Build APK: `flutter build apk` với cùng các tham số `--dart-define`.

## Tài khoản mẫu

Mật khẩu chung của bốn tài khoản: `Demo@12345`

| Vai trò | Email đăng nhập | Dùng ở |
|---|---|---|
| Quản trị viên | `admin@example.com` | Cổng nhân sự |
| Lễ tân | `letan@example.com` | Cổng nhân sự |
| Bác sĩ | `bacsi@example.com` | Cổng nhân sự |
| Người bệnh | `benhnhan@example.com` | Website người bệnh, ứng dụng Android |

Dữ liệu mẫu gồm một chuyên khoa, một phòng khám, một dịch vụ khám, lịch làm việc buổi sáng thứ Hai đến thứ Sáu của bác sĩ mẫu và hai loại thuốc. Các luồng đặt lịch, tiếp nhận, khám bệnh, thu viện phí tạo thêm dữ liệu khi thử.

## Lưu ý

- Các file `.env` (backend, web người bệnh, trợ lý AI) và `application.yml` chứa khóa của nhóm để chạy được PayOS, gửi thư, lưu trữ R2, Gemini. Chỉ dùng cho việc chấm đồ án, không chia sẻ tiếp.
- Thanh toán, gửi thư, lưu trữ ảnh và trợ lý AI gọi dịch vụ bên ngoài nên cần Internet. Khi dịch vụ ngoài không phản hồi, các chức năng còn lại vẫn chạy.
- Muốn dùng máy chủ MySQL cũ của nhóm thay vì Docker, đổi các dòng `DB_HOST`, `MYSQL_USERNAME`, `MYSQL_PASSWORD` trong `backend-spring-boot/.env` về các dòng `#CU_` tương ứng.
