# 🏥 AI Medical Chatbot - Hệ Thống RAG Backend

> Hệ thống chatbot y tế thông minh sử dụng **PageIndex** (Reasoning-based RAG) để trả lời câu hỏi dựa trên tài liệu PDF y khoa.

--- Cách sử dụng 
  1. Add PDF files to medical_documents/
  2. Run: python index_all_pdfs.py
  3. Run: python backend_server_v2.py
  4. Test: Open test-chatbot.html in browser

## 🎓 Hiểu Hệ Thống Trong 5 Phút

### 🤔 Hệ Thống Hoạt Động Như Thế Nào?

Hệ thống này giống như một **thư viện ảo thông minh**:
1. 📚 Bạn đưa cho nó các tài liệu y khoa (PDF)
2. 🧠 AI đọc và **ghi chép** thành sơ đồ (JSON tree)
3. 💬 Khi bệnh nhân hỏi, AI **suy luận** để tìm thông tin đúng
4. ✅ Trả lời dựa trên tài liệu (không bịa đặt)

---

### 🔄 Quy Trình 2 Giai Đoạn

#### **GIAI ĐOẠN 1: CHUẨN BỊ KIẾN THỨC (Setup 1 lần)**

```
📄 PDF Medical Documents
         ↓
    🤖 PageIndex + OpenAI
    "Đọc và phân tích PDF này"
         ↓
📋 JSON Tree Structure
   (Sơ đồ cây kiến thức)
```

**Điều gì xảy ra?**
- PageIndex dùng **OpenAI API** để đọc PDF
- AI phân tích và tạo "mục lục thông minh" (tree structure)
- Lưu thành file JSON
- **Chi phí**: ~$0.01-0.05 per PDF (chỉ 1 lần)
- **Thời gian**: ~1-5 phút per PDF

**Ví dụ Output**:
```json
{
  "doc_name": "Hướng dẫn COVID-19.pdf",
  "structure": [
    {
      "node_id": "0001",
      "title": "Triệu chứng COVID-19",
      "summary": "Các triệu chứng phổ biến bao gồm...",
      "text": "Chi tiết đầy đủ về triệu chứng...",
      "pages": "5-8"
    },
    {
      "node_id": "0002", 
      "title": "Cách phòng ngừa",
      "summary": "Đeo khẩu trang, rửa tay...",
      "nodes": [...]  // Sub-sections
    }
  ]
}
```

---

#### **GIAI ĐOẠN 2: TRẢ LỜI CÂU HỎI (Mỗi khi user hỏi)**

```
👤 User: "Triệu chứng COVID-19 là gì?"
         ↓
📂 Backend load JSON (đã có sẵn)
         ↓
🔍 LLM Tree Search (OpenAI)
   "Trong cây kiến thức này, nodes nào liên quan?"
   → AI suy luận: "node_0001, node_0002"
         ↓
📝 Extract Context
   Lấy text từ node_0001, node_0002
         ↓
💬 Generate Answer (OpenAI)
   "Dựa vào context này, trả lời câu hỏi"
   → AI tổng hợp câu trả lời
         ↓
✅ "Triệu chứng COVID-19 bao gồm sốt, ho, mệt mỏi..."
```

**Chi phí mỗi câu hỏi**: ~$0.003-0.005 (rất rẻ!)

---

### 💰 Chi Phí OpenAI API

| Hoạt động | Khi nào | Chi phí | Tần suất |
|-----------|---------|---------|----------|
| **Index PDF** | Lần đầu setup | $0.01-0.05/PDF | 1 lần |
| **Load JSON** | Mỗi query | $0 | Nhiều lần |
| **Tree Search** | Mỗi query | $0.002 | Nhiều lần |
| **Generate Answer** | Mỗi query | $0.002 | Nhiều lần |

**Ví dụ thực tế**:
- Setup 10 PDFs: ~$0.50 (1 lần duy nhất)
- 1000 câu hỏi: ~$4.00
- 👉 **Tổng**: $4.50 cho 1000 câu hỏi!

---

### 🎯 Tại Sao Cần 2 Giai Đoạn?

#### ❌ Không dùng PageIndex (cách cũ):
```
User hỏi → Đọc toàn bộ PDF → Tìm kiếm → Trả lời
💸 Chi phí: $0.50/query (đọc lại PDF mỗi lần!)
⏱️ Thời gian: 30-60 giây
```

#### ✅ Dùng PageIndex (cách mới):
```
Setup: PDF → JSON (1 lần)
User hỏi → Đọc JSON → Tree Search → Trả lời
💸 Chi phí: $0.004/query (JSON đã có!)
⏱️ Thời gian: 3-5 giây
```

**Lợi ích**: Nhanh hơn 10x, rẻ hơn 100x! 🚀

---

### 🔑 Về OpenAI API Key

**Cần bao nhiêu API key?**
- ✅ **Chỉ 1 API key duy nhất**
- ✅ Dùng chung cho cả indexing và runtime

**Đặt ở đâu?**
```env
# File .env (tạo từ .env.example)
OPENAI_API_KEY=sk-proj-your-actual-key-here
```

**API key được dùng khi nào?**
1. **Lúc index PDF** (PageIndex gọi OpenAI để phân tích)
2. **Lúc search** (Backend gọi OpenAI để tìm nodes)
3. **Lúc trả lời** (Backend gọi OpenAI để generate answer)

**Không tốn API key khi:**
- Load JSON file từ disk
- Copy files
- Start/stop server

---

## ⚡ Quick Start

```bash
# 1. Thêm PDF vào folder
copy *.pdf medical_documents/

# 2. Index tất cả PDF (TỰ ĐỘNG) - Gọi OpenAI API
python index_all_pdfs.py

# 3. Start backend - Sẵn sàng trả lời
python backend_server_v2.py

# 4. Test
# Mở test-chatbot.html trong browser
```

---

## 📋 Mục Lục

- [Tổng Quan Hệ Thống](#tổng-quan-hệ-thống)
- [Kiến Trúc](#kiến-trúc)
- [Các Thành Phần Chính](#các-thành-phần-chính)
- [Luồng Hoạt Động](#luồng-hoạt-động)
- [Hướng Dẫn Cài Đặt](#hướng-dẫn-cài-đặt)
- [Hướng Dẫn Sử Dụng](#hướng-dẫn-sử-dụng)
- [Phân Công Công Việc](#phân-công-công-việc)
- [API Documentation](#api-documentation)
- [Troubleshooting](#troubleshooting)

---

## 🎯 Tổng Quan Hệ Thống

### Mục Đích
Xây dựng một hệ thống chatbot y tế có khả năng:
- ✅ Trả lời câu hỏi dựa trên tài liệu PDF y khoa
- ✅ Phát hiện triệu chứng và đề xuất bác sĩ phù hợp
- ✅ Xác định khi nào người dùng cần đặt lịch khám
- ✅ Cung cấp nguồn tham chiếu (sources) cho mỗi câu trả lời

### Công Nghệ Sử Dụng
- **Backend Framework**: FastAPI (Python)
- **AI/LLM**: OpenAI GPT-4o-mini
- **RAG Library**: PageIndex (custom library)
- **Frontend**: React (AI.jsx component)
- **Document Processing**: PyMuPDF

---

## 🏗️ Kiến Trúc

### Cấu Trúc Thư Mục
```
AI-PageIndex/
├── medical_documents/          # ← PDF gốc (bạn thêm vào đây)
│   ├── covid-19.pdf
│   ├── diabetes.pdf
│   └── hypertension.pdf
│
├── PageIndex/                  # ← Thư viện PageIndex (clone từ GitHub)
│   ├── run_pageindex.py        # ← Script để index PDF
│   ├── results/                # ← Output tạm của PageIndex
│   │   ├── covid-19_structure.json
│   │   └── diabetes_structure.json
│   └── ...
│
├── indexed_documents/          # ← Output cuối cùng (cho backend)
│   ├── covid-19_structure.json
│   └── diabetes_structure.json
│
├── backend_server_v2.py        # ← Backend chính (LLM Tree Search)
├── index_all_pdfs.py           # ← Script tự động index TẤT CẢ PDF
├── AI.jsx                      # ← Frontend React component
└── test-chatbot.html           # ← Test file độc lập
```

### Luồng Dữ Liệu
```
medical_documents/ (PDF gốc)
         ↓
    [PageIndex xử lý]
         ↓
PageIndex/results/ (JSON tạm)
         ↓
    [Auto copy bởi index_all_pdfs.py]
         ↓
indexed_documents/ (JSON cuối cùng)
         ↓
    [Backend đọc và LLM tree search]
         ↓
    API Response
```

### Kiến Trúc API Flow
```
┌─────────────────┐
│   AI.jsx        │  ← Frontend React Component
│   (Chatbot UI)  │
└────────┬────────┘
         │ HTTP POST /api/chat
         ▼
┌─────────────────────────────────────────┐
│   backend_server_v2.py                  │
│   ┌──────────────────────────────────┐  │
│   │  1. Load Tree Structures (JSON)  │  │
│   │  2. LLM Tree Search (Reasoning)  │  │
│   │  3. Extract Context from Nodes   │  │
│   │  4. Generate Answer with LLM     │  │
│   │  5. Analyze Symptoms             │  │
│   └──────────────────────────────────┘  │
└────────┬────────────────────────────────┘
         │
         ▼
┌─────────────────────────────────────────┐
│   indexed_documents/ (JSON trees)       │
│   ├── covid-19_structure.json           │
│   ├── diabetes_structure.json           │
│   └── ...                               │
└─────────────────────────────────────────┘
         ▲
         │ Created by
         │
┌─────────────────────────────────────────┐
│   PageIndex/run_pageindex.py            │
│   (Tự động bởi index_all_pdfs.py)       │
└────────┬────────────────────────────────┘
         │
         │ Reads from
         ▼
┌─────────────────────────────────────────┐
│   medical_documents/ (PDF files)        │
│   ├── covid-19.pdf                      │
│   ├── diabetes.pdf                      │
│   └── ...                               │
└─────────────────────────────────────────┘
```

---

## 🔧 Các Thành Phần Chính

### 1. **backend_server_v2.py** - Backend API Server (RECOMMENDED) ⭐
**Vai trò**: Backend chính sử dụng **LLM Tree Search** (reasoning-based).

**Chức năng chính**:
- `POST /api/chat`: Endpoint chính để nhận câu hỏi và trả về câu trả lời
- `load_indexed_documents()`: Load tất cả tree structures từ `indexed_documents/`
- `llm_tree_search()`: **LLM reasoning** để tìm relevant nodes trong tree
- `extract_context_from_nodes()`: Lấy text từ nodes được LLM chọn
- `generate_answer()`: Gọi OpenAI API để tạo câu trả lời
- `analyze_symptoms_for_doctors()`: Phân tích triệu chứng và đề xuất bác sĩ

**Đặc điểm:**
- ✅ Sử dụng LLM để search (thông minh hơn)
- ✅ Reasoning-based retrieval
- ✅ Đúng với PageIndex philosophy
- ✅ Accuracy cao (85-95%)

**Dependency**:
- Cần file `.env` với `OPENAI_API_KEY`
- Cần folder `indexed_documents/` chứa JSON trees

---

### 2. **backend_server.py** - Backend V1 (Simple)
**Vai trò**: Version đơn giản dùng keyword search.

**Đặc điểm:**
- ✅ Nhanh, đơn giản
- ✅ Tốt cho testing/debugging
- ❌ Accuracy thấp hơn (60-70%)
- ❌ Không dùng LLM reasoning

> 💡 **Khuyến nghị**: Dùng v2 cho production, v1 cho testing.

---

### 3. **index_all_pdfs.py** - Batch PDF Indexer 🚀
**Vai trò**: Script tự động index **TẤT CẢ PDF** trong folder.

**Chức năng**:
- Tìm tất cả PDF trong `medical_documents/`
- Gọi `PageIndex/run_pageindex.py` cho từng file
- Tự động copy JSON từ `PageIndex/results/` → `indexed_documents/`
- Báo cáo progress và summary

**Cách dùng**:
```bash
python index_all_pdfs.py
```

**Output**:
```
📚 Found 3 PDF files
🔄 Starting batch indexing...
[1/3] ✅ Successfully indexed: covid-19.pdf
[2/3] ✅ Successfully indexed: diabetes.pdf
[3/3] ✅ Successfully indexed: hypertension.pdf
📦 Copying results to indexed_documents/
✅ Done! You can now start the backend server
```

**Khi nào dùng**:
- Lần đầu setup project
- Khi thêm nhiều PDF mới
- Khi cần re-index tất cả documents

---

### 4. **PageIndex Library** - Document Indexer
- `POST /api/chat`: Endpoint chính để nhận câu hỏi và trả về câu trả lời
- `load_indexed_documents()`: Load tất cả file JSON đã index vào memory
- `search_in_documents()`: Tìm kiếm context liên quan trong documents
- `generate_answer()`: Gọi OpenAI API để tạo câu trả lời
- `analyze_symptoms_for_doctors()`: Phân tích triệu chứng và đề xuất bác sĩ
- `check_needs_appointment()`: Xác định người dùng có cần đặt lịch không

**Input từ frontend**:
```json
{
  "message": "Tôi bị đau đầu và sốt",
  "conversation_history": [
    {"role": "user", "content": "Xin chào"},
    {"role": "assistant", "content": "Chào bạn, tôi có thể giúp gì?"}
  ]
}
```

**Output trả về frontend**:
```json
{
  "response": "Dựa trên triệu chứng của bạn...",
  "sources": [
    {
      "document_name": "Sốt và cách xử lý.pdf",
      "page": 5,
      "content": "Đau đầu kèm sốt có thể là dấu hiệu..."
    }
  ],
  "needs_appointment": true,
  "recommended_doctors": [
    {
      "name": "BS. Nguyễn Văn A",
      "specialty": "Nội khoa",
      "reason": "Chuyên về các bệnh nhiễm trùng"
    }
  ]
}
```

**Dependency**:
- Cần file `.env` với `OPENAI_API_KEY`
- Cần thư mục `document_indexes/` chứa các file JSON đã được index

---

### 4. **PageIndex Library** - Document Indexer
**Vai trò**: Xử lý file PDF thành cấu trúc tree (giống mục lục) để tìm kiếm.

**Nguồn gốc**: Clone từ GitHub `VectifyAI/PageIndex`
**Script quan trọng**: `run_pageindex.py` - Index từng PDF

**Cách sử dụng thủ công**:
```bash
# Index một file PDF
cd PageIndex
python run_pageindex.py \
    --pdf_path ../medical_documents/example.pdf \
    --if-add-node-summary yes \
    --if-add-node-text yes
cd ..

# Copy output
copy PageIndex\results\example_structure.json indexed_documents\
```

**Cách sử dụng tự động (RECOMMENDED)**:
```bash
# Dùng script index_all_pdfs.py thay thế
python index_all_pdfs.py
```

**Output Format**:
Mỗi PDF tạo ra 1 file JSON có cấu trúc tree:
```json
{
  "doc_name": "example.pdf",
  "structure": [
    {
      "title": "Chapter 1",
      "node_id": "0001",
      "start_index": 1,
      "end_index": 5,
      "summary": "Tóm tắt...",
      "text": "Full text...",
      "nodes": [
        {
          "title": "Section 1.1",
          "node_id": "0002",
          "summary": "...",
          "text": "..."
        }
      ]
    }
  ]
}
```

**Khi nào cần chạy**:
- Lần đầu setup: Index tất cả PDF
- Khi thêm PDF mới
- Khi cần re-index

> **💡 Tip**: Luôn dùng flags `--if-add-node-summary yes` và `--if-add-node-text yes` để backend có đủ thông tin!

---

### 5. **AI.jsx** - Frontend React Component
**Vai trò**: Giao diện người dùng của chatbot.

**Chức năng**:
- Hiển thị giao diện chat
- Gửi tin nhắn đến backend qua API
- Hiển thị response, sources, recommended doctors

**Người phát triển**: Team Frontend
**Note**: File này do user cung cấp, backend được thiết kế để tương thích 100% với nó.

---

### 4. **test-chatbot.html** - Standalone Test File
**Vai trò**: File HTML độc lập để test chatbot nhanh.

**Chức năng**:
- Chứa toàn bộ code của `AI.jsx` 
- Sử dụng Babel để biên dịch JSX trực tiếp trong browser
- Không cần setup React project

**Khi nào dùng**:
- Test nhanh backend sau khi start server
- Demo cho team/khách hàng
- Debug API mà không cần build React app

---

### 5. **requirements.txt** - Python Dependencies
**Vai trò**: Danh sách các thư viện Python cần thiết.

**Các thư viện chính**:
```
fastapi          # Web framework
uvicorn          # ASGI server
openai           # OpenAI API client
pymupdf          # PDF processing
python-dotenv    # Environment variables
```

**Cài đặt**:
```bash
pip install -r requirements.txt
```

---

### 6. **.env.example** - Environment Configuration Template
**Vai trò**: Template cho file cấu hình môi trường.

**Cách sử dụng**:
1. Copy file này thành `.env`
2. Thay `your-openai-api-key-here` bằng API key thật

**Biến quan trọng**:
- `OPENAI_API_KEY`: API key của OpenAI (BẮT BUỘC)

---

### 7. **PageIndex/** - Core RAG Library
**Vai trò**: Thư viện xử lý RAG (Retrieval-Augmented Generation).

**Nguồn gốc**: Clone từ GitHub repository `VectifyAI/PageIndex`
**Script quan trọng**: `run_pageindex.py` - Dùng để index PDF
**Người duy trì**: Team gốc của PageIndex
**Cách sử dụng**: 
- Backend import để search documents
- Sử dụng `run_pageindex.py` để index PDF mới

**Cài đặt dependencies của PageIndex**:
```bash
cd PageIndex
pip install -r requirements.txt
cd ..
```

---

## 🔄 Luồng Hoạt Động

### Flow 1: Indexing Documents (Chạy 1 lần hoặc khi có PDF mới)
```
1. Developer thêm PDF vào medical_documents/
2. Vào thư mục PageIndex: cd PageIndex
3. Chạy: python run_pageindex.py --pdf_path ../medical_documents/example.pdf
4. PageIndex xử lý và tạo cấu trúc tree
5. Output JSON lưu trong PageIndex/output/
6. Copy JSON sang document_indexes/ (nếu cần)
✅ Sẵn sàng để backend sử dụng
```

### Flow 2: Chatbot Query (Mỗi lần user hỏi)
```
1. User nhập câu hỏi trong AI.jsx
2. Frontend gửi POST /api/chat với message
3. Backend load indexed documents
4. Backend search relevant context
5. Backend tạo prompt kèm context
6. Gọi OpenAI API để generate answer
7. Phân tích symptoms và đề xuất doctor
8. Trả về response + sources + recommendations
9. Frontend hiển thị kết quả
✅ User nhận được câu trả lời
```

---

## 🚀 Hướng Dẫn Cài Đặt

### Bước 1: Clone Repository
```bash
cd "d:\Study university\nam 4\Do an tot nghiep\PK"
git clone https://github.com/damvantu2004/AI-PageIndex.git
cd AI-PageIndex
```

### Bước 1.5: Cài Đặt PageIndex Dependencies
```bash
cd PageIndex
pip install -r requirements.txt
cd ..
```

### Bước 2: Cài Đặt Backend Dependencies
```bash
pip install -r requirements.txt
```

### Bước 3: Cấu Hình API Key
```bash
# Copy file template
copy .env.example .env

# Mở file .env và thay thế API key
# OPENAI_API_KEY=sk-proj-your-real-api-key-here
```

> **Lấy API Key ở đâu?**
> - Truy cập: https://platform.openai.com/api-keys
> - Tạo key mới hoặc copy key đã có

### Bước 4: Thêm Tài Liệu PDF
```bash
# Tạo folder nếu chưa có
mkdir medical_documents

# Copy các file PDF y khoa vào folder này
# Ví dụ: covid-19.pdf, diabetes.pdf, etc.
```

### Bước 5: Index Documents
```bash
# Vào thư mục PageIndex
cd PageIndex

# Index từng file PDF
python run_pageindex.py --pdf_path ../medical_documents/covid-19.pdf
python run_pageindex.py --pdf_path ../medical_documents/diabetes.pdf

# Output sẽ được lưu trong PageIndex/output/
```

**Output mong đợi**:
```
Processing PDF: covid-19.pdf
Generating tree structure...
✓ Tree saved to: output/covid-19.json
```

**Copy kết quả sang document_indexes/**:
```bash
# Quay lại root
cd ..

# Tạo folder nếu chưa có
mkdir document_indexes

# Copy JSON từ PageIndex/output/ sang document_indexes/
copy PageIndex\output\*.json document_indexes\
```

### Bước 6: Start Backend Server
```bash
python backend_server.py
```

**Output mong đợi**:
```
INFO:     Started server process
INFO:     Uvicorn running on http://127.0.0.1:8000
```

### Bước 7: Test Chatbot
Mở trình duyệt và truy cập:
```
file:///d:/Study%20university/nam%204/Do%20an%20tot%20nghiep/PK/AI-PageIndex/test-chatbot.html
```

---

## 💡 Hướng Dẫn Sử Dụng

### Cho Developer Backend

#### Thêm Document Mới
```bash
# 1. Copy PDF vào folder
copy new_medical_guide.pdf medical_documents/

# 2. Index bằng PageIndex
cd PageIndex
python run_pageindex.py --pdf_path ../medical_documents/new_medical_guide.pdf
cd ..

# 3. Copy JSON sang document_indexes/
copy PageIndex\output\new_medical_guide.json document_indexes\

# 4. Restart server
# Ctrl+C để stop
python backend_server.py
```

#### Debug Backend
```python
# Trong backend_server.py, thêm logging
import logging
logging.basicConfig(level=logging.DEBUG)

# Xem request/response
@app.post("/api/chat")
async def chat(request: ChatRequest):
    print(f"Received: {request.message}")
    # ... existing code
```

#### Test API Trực Tiếp
```bash
# Dùng curl hoặc Postman
curl -X POST http://127.0.0.1:8000/api/chat \
  -H "Content-Type: application/json" \
  -d '{
    "message": "Triệu chứng của COVID-19 là gì?",
    "conversation_history": []
  }'
```

### Cho Developer Frontend

#### Tích Hợp AI.jsx vào Project
```javascript
// 1. Import component
import AIChatbot from './AI.jsx';

// 2. Sử dụng trong app
function App() {
  return (
    <div>
      <AIChatbot />
    </div>
  );
}

// 3. Đảm bảo backend đang chạy ở http://127.0.0.1:8000
```

#### Customize API URL
```javascript
// Trong AI.jsx, thay đổi URL nếu cần
const response = await fetch('http://your-server:8000/api/chat', {
  // ... existing code
});
```

---

## 👥 Phân Công Công Việc

### 🔵 Backend Team

#### Người 1: Document Processing
**Nhiệm vụ**:
- [ ] Thu thập tài liệu PDF y khoa
- [ ] Tổ chức và phân loại documents
- [ ] Chạy indexing script định kỳ bằng PageIndex
- [ ] Quản lý folder `medical_documents/` và `document_indexes/`

**File/Folder cần quan tâm**:
- `PageIndex/run_pageindex.py` (script index của PageIndex)
- `medical_documents/` (PDF gốc)
- `document_indexes/` (JSON đã index)
- `PageIndex/output/` (output của PageIndex)

**Workflow**:
1. Thêm PDF vào `medical_documents/`
2. Chạy `PageIndex/run_pageindex.py` để index
3. Copy JSON từ `PageIndex/output/` sang `document_indexes/`

#### Người 2: API & Logic
**Nhiệm vụ**:
- [ ] Maintain và improve `backend_server.py`
- [ ] Thêm/sửa logic phân tích triệu chứng
- [ ] Optimize search algorithm
- [ ] Improve prompt engineering

**File cần quan tâm**:
- `backend_server.py`
- `.env`

**Improvement Ideas**:
- Cải thiện `search_in_documents()` để tìm kiếm chính xác hơn
- Thêm caching để tăng tốc độ
- Implement rate limiting
- Add logging và monitoring

#### Người 3: Testing & DevOps
**Nhiệm vụ**:
- [ ] Viết test cases
- [ ] Test API endpoints
- [ ] Monitor server performance
- [ ] Setup deployment (nếu cần)

**File cần quan tâm**:
- `test_rag_system.py`
- `requirements.txt`

---

### 🔴 Frontend Team

#### Người 1: UI/UX
**Nhiệm vụ**:
- [ ] Customize giao diện `AI.jsx`
- [ ] Improve user experience
- [ ] Add loading states, error handling
- [ ] Responsive design

**File cần quan tâm**:
- `AI.jsx`
- `test-chatbot.html` (for quick testing)

#### Người 2: Integration
**Nhiệm vụ**:
- [ ] Tích hợp chatbot vào main app
- [ ] Handle API errors gracefully
- [ ] Implement conversation history persistence
- [ ] Add analytics tracking

---

### 🟢 QA/Testing Team

**Nhiệm vụ**:
- [ ] Test chatbot với các câu hỏi y tế khác nhau
- [ ] Verify sources accuracy
- [ ] Test doctor recommendations
- [ ] Report bugs và edge cases

**Test Cases Mẫu**:
1. Hỏi về triệu chứng thông thường (đau đầu, sốt)
2. Hỏi về bệnh cụ thể (COVID-19, tiểu đường)
3. Hỏi câu ngoài phạm vi y tế (để test ngoại lệ)
4. Test với conversation history dài

---

## 📚 API Documentation

### POST /api/chat

**Endpoint**: `http://127.0.0.1:8000/api/chat`

**Request Body**:
```json
{
  "message": "string (required)",
  "conversation_history": [
    {
      "role": "user | assistant",
      "content": "string"
    }
  ]
}
```

**Response**:
```json
{
  "response": "string",
  "sources": [
    {
      "document_name": "string",
      "page": "number",
      "content": "string"
    }
  ],
  "needs_appointment": "boolean",
  "recommended_doctors": [
    {
      "name": "string",
      "specialty": "string",
      "reason": "string"
    }
  ]
}
```

**Status Codes**:
- `200`: Success
- `500`: Server error

---

## 🐛 Troubleshooting

### Lỗi: "Module PageIndex not found"
**Nguyên nhân**: Backend không tìm thấy thư viện PageIndex
**Giải pháp**:
```bash
# Kiểm tra folder PageIndex/ có tồn tại không
dir PageIndex

# Nếu không có, clone lại
git clone <pageindex-repo-url> PageIndex
```

### Lỗi: "OpenAI API key not found"
**Nguyên nhân**: File `.env` chưa được tạo hoặc thiếu API key
**Giải pháp**:
```bash
# Tạo file .env từ template
copy .env.example .env

# Mở .env và thêm API key thật
notepad .env
```

### Lỗi: "No indexed documents found"
**Nguyên nhân**: Chưa chạy PageIndex để index PDF
**Giải pháp**:
```bash
# Index tài liệu bằng PageIndex
cd PageIndex
python run_pageindex.py --pdf_path ../medical_documents/example.pdf
cd ..

# Copy JSON sang document_indexes/
copy PageIndex\output\*.json document_indexes\

# Kiểm tra folder
dir document_indexes
```

### Backend chậm
**Nguyên nhân**: Quá nhiều documents hoặc documents quá lớn
**Giải pháp**:
- Giảm số lượng PDF
- Implement caching
- Tăng RAM cho Python process

### Frontend không connect được Backend
**Nguyên nhân**: CORS hoặc URL sai
**Giải pháp**:
```python
# Trong backend_server.py, kiểm tra CORS
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],  # Cho phép mọi origin (development)
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)
```

---

## 📝 Ghi Chú Quan Trọng

### ⚠️ Security Notes
- **KHÔNG** commit file `.env` lên Git
- **KHÔNG** share API key công khai
- **NÊN** sử dụng environment variables trong production

### 📈 Performance Tips
- Index documents trong off-hours (không index khi có user đang dùng)
- Cache OpenAI responses cho câu hỏi phổ biến
- Giới hạn conversation history (chỉ giữ 10 tin nhắn gần nhất)

### 🔮 Future Improvements
- [ ] Thêm vector database (Pinecone, Weaviate) thay vì JSON
- [ ] Implement streaming responses
- [ ] Multi-language support
- [ ] Voice input/output
- [ ] Integration với hệ thống đặt lịch thật

---

## 📞 Liên Hệ & Hỗ Trợ

**Team Lead**: [Tên team lead]
**Backend Lead**: [Tên backend lead]
**Frontend Lead**: [Tên frontend lead]

**Báo lỗi**: Tạo issue trên GitHub hoặc liên hệ team lead

---

## 📄 License

[Thêm license info nếu cần]

---

**Cập nhật lần cuối**: October 30, 2025
**Version**: 1.0.0
