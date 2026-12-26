# Medical Documents Folder

## 📄 Mục Đích
Folder này chứa các file PDF y khoa gốc để index.

## 🚀 Cách Sử Dụng

### 1. Thêm PDF vào folder này:
```bash
copy example.pdf medical_documents/
```

### 2. Index tất cả PDF:
```bash
python index_all_pdfs.py
```

### 3. Output:
- JSON tree structures sẽ được tạo trong `indexed_documents/`
- Backend sẽ đọc từ `indexed_documents/`

## 📋 Danh Sách PDF Nên Thêm

- [ ] Hướng dẫn đặt lịch, thông tin về bệnh viện...
- [ ] Hướng dẫn Tiểu đường
- [ ] Hướng dẫn Huyết áp cao
- [ ] Triệu chứng và xử trí sốt
- [ ] Các bệnh tim mạch phổ biến
- [ ] Thông tin bác sĩ và thế mạnh, kinh nghiệm của bác sĩ

## ⚠️ Lưu Ý

- Chỉ thêm file PDF (không phải Word, Excel, etc.)
- Tên file nên đặt có ý nghĩa (vd: covid-19.pdf, tieu-duong.pdf)
- File nên có text (không phải scan ảnh thuần túy)
- Kích thước: Khuyến nghị < 50MB per file

## 🔄 Sau Khi Thêm PDF Mới

```bash
# Re-index
python index_all_pdfs.py

# Restart backend
python backend_server_v2.py
```
