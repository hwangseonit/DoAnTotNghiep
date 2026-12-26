# 🚀 RAG Medical Chatbot - Multi-Provider Support

## ✨ **ĐẶC ĐIỂM MỚI**

- ✅ **Multi-Provider** - Gemini, OpenAI, Azure OpenAI
- ✅ **Flexible Embedding** - Local (FREE), Azure (High Quality), Gemini (FREE)
- ✅ **AI Doctor Recommendation** - Thông minh hơn keyword matching
- ✅ **FAISS Vector DB** - Nhanh, không cần server
- ✅ **Interactive Selection** - Chọn provider khi chạy
User Query: "Tôi bị đau đầu, nên gặp bác sĩ nào?"
    ↓
┌─────────────────────────────────────────────────────┐
│ Step 1: Vector Search (FAISS)                       │
│ → Tìm tài liệu y khoa liên quan                     │
└─────────────────────────────────────────────────────┘
    ↓
┌─────────────────────────────────────────────────────┐
│ Step 2: AI Symptom Analysis                         │
│ → analyze_symptoms_with_ai()                        │
│ → Phân tích: User có muốn gặp bác sĩ không?         │
│ → Recommend specialties: ["Nội tổng quát"]          │
└─────────────────────────────────────────────────────┘
    ↓
┌─────────────────────────────────────────────────────┐
│ Step 3: Get Doctors by Specialty                    │
│ → analyze_symptoms_for_doctors()                    │
│ → Lấy từ DOCTOR_SPECIALTY_MAP (đã load từ backend) │
│ → Sort by degree_id (GS > PGS > TS > ThS > BSCKI)  │
│ → Take top 2 per specialty                          │
└─────────────────────────────────────────────────────┘
    ↓
┌─────────────────────────────────────────────────────┐
│ Step 4: Generate AI Response                        │
│ → Build prompt với doctor info                      │
│ → AI trả lời + giới thiệu bác sĩ                    │
└─────────────────────────────────────────────────────┘
    ↓
┌─────────────────────────────────────────────────────┐
│ Step 5: Fetch Available Slots (AFTER AI response)   │
│ → get_doctor_available_slots(doctor_id)            │
│ → Call: /api/schedules/available?doctorId=X        │
│ → Attach slots to doctor objects                    │
└─────────────────────────────────────────────────────┘
    ↓
Return: ChatResponse (response, doctors, sources)
---
User Query: "Tôi bị đau đầu"
    ↓
1. Backend nhận query (line 611)
    vector_db.search(query, top_k=TOP_K)
    ↓
2. VectorDB.search() xử lý (line 118):
    query_embedding = self.embedding_provider.encode([query])
    ↓
    → Chuyển "Tôi bị đau đầu" thành vector [768 dimensions]
    → Ví dụ: [0.23, -0.45, 0.67, ..., 0.12]
    ↓
3. FAISS tìm kiếm (line 119):
    distances, indices = self.index.search(query_embedding, top_k)
    ↓
    → So sánh vector của query với ~1234 vectors trong database
    → Tìm top 5 vectors gần nhất (cosine similarity)
    ↓
4. Return kết quả (line 122-130):
    → Trả về top 5 text chunks có liên quan nhất
    → Kèm metadata (tên file, trang, score)
## 📦 **CÀI ĐẶT**

### **Bước 1: Cài dependencies**
```powershell
cd rag-gemini
pip install -r requirements.txt
```

### **Bước 2: Cấu hình .env**
File `.env` đã có sẵn API keys. Xem:
- `AZURE_SETUP.md` - Hướng dẫn Azure OpenAI
- `AI_DOCTOR_RECOMMENDATION.md` - AI recommendation

---

## 🔨 **SỬ DỤNG**

### **Bước 1: Index PDFs (Chọn embedding)**
```powershell
py pdf_indexer.py
```

**Interactive prompt:**
```
🔢 CHỌN EMBEDDING PROVIDER
  1️⃣  Local (FREE, offline)
  2️⃣  Azure OpenAI (High quality) ⭐
  3️⃣  Gemini (FREE, online)
👉 Chọn: _
```

**Khuyến nghị:** Chọn 2 (Azure) cho chất lượng tốt nhất

**Re-index:**
```powershell
py pdf_indexer.py --force
```
**Output:**
- `vector_db/faiss.index` - FAISS vector database
- `vector_db/metadata.json` - Metadata
- `vector_db/chunks.json` - Text chunks
- `vector_db/indexed_pdfs.json` - Tracking file

### **Bước 2: Start Backend (Chọn AI response)**
```powershell
py backend_gemini.py
```

**Interactive prompt:**
```
🤖 CHỌN AI RESPONSE PROVIDER
  1️⃣  Gemini (FREE)
  2️⃣  Azure OpenAI (Stable) ⭐
👉 Chọn: _
```

**Khuyến nghị:** 
- Production: Chọn 2 (Azure)
- Dev/Test: Chọn 1 (Gemini FREE)

**Server**: http://127.0.0.1:8000

### **Bước 3: Test**
Mở `../test-chatbot.html` trong browser

---

## � **SETUP KHUYẾN NGHỊ**

### **Best Quality (Production):**
```
Index:    Azure embedding ($0.50 one-time)
Backend:  Azure response (~$0.003/query)
→ Chất lượng cao nhất
```

### **Best Value (Recommended):** ⭐
```
Index:    Azure embedding ($0.50 one-time)
Backend:  Gemini response (FREE)
→ Chất lượng cao + Tiết kiệm
```

### **Full FREE (Dev/Test):**
```
Index:    Local embedding (FREE)
Backend:  Gemini response (FREE)
→ 100% FREE
```

---

## 🎯 **API ENDPOINTS**

### **GET /**
```json
{
  "message": "RAG Medical Chatbot API",
  "status": "ready",
  "indexed_chunks": 1234
}
```

### **POST /api/chat**
Chat endpoint (compatible with test-chatbot.html)

**Request**:
```json
{
  "message": "Tôi bị đau đầu và sốt, phải làm sao?",
  "conversation_history": []
}
```

**Response**:
```json
{
  "response": "Dựa vào triệu chứng...",
  "sources": [
    {
      "document_name": "HuongDanBenhThuongGap_BYT",
      "page": 5,
      "content": "..."
    }
  ],
  "needs_appointment": true,
  "recommended_doctors": [
    {
      "doctor_name": "TS. Nguyễn Văn A",
      "specialty": "Nội tổng quát",
      "reason": "AI-analyzed: Phù hợp với triệu chứng đau đầu và sốt",
      "confidence": 0.90
    }
  ]
}
```

---

## ⚙️ **CẤU HÌNH**

`.env` - Main config:
```bash
# AI Providers
GOOGLE_API_KEY=your-key
AZURE_EMBEDDING_ENDPOINT=...
AZURE_CHAT_ENDPOINT=...

# Models
GEMINI_MODEL=gemini-2.5-flash
TEMPERATURE=0.9
MAX_TOKENS=2000
MAX_TOKENS=2048
```

**Xem thêm:**
- `AZURE_SETUP.md` - Azure OpenAI setup
- `AI_DOCTOR_RECOMMENDATION.md` - AI recommendation details

---

## 🚨 **TROUBLESHOOTING**

### "OpenAI package not installed"
```powershell
pip install openai>=1.0.0
```

### "FAISS index not found"
```powershell
py pdf_indexer.py
```

### "AI analysis error"
→ Check API keys trong `.env`
→ Fallback: Không recommend doctors

---

## 📝 **ARCHITECTURE**

```
User Query
   ↓
1. Embedding → FAISS Search
   ↓
2. Retrieve Top-K Chunks
   ↓
3. AI Analysis (Symptoms → Specialties)
   ↓
4. Get Doctors from Backend
   ↓
5. Generate Response (AI)
   ↓
Response + Doctors + Sources
```

---

## 💡 **TIPS**

- **Switch providers**: Chỉ cần restart backend và chọn lại
- **Re-index**: `py pdf_indexer.py --force`
- **Add PDFs**: Copy vào `../medical_documents/` và re-index
- **Doctor recommendation**: AI-based, context-aware

---

## 🎉 **SUMMARY**

**Best Setup (Recommended):**
```
Index:    Azure embedding ($0.50 one-time)
Backend:  Gemini response (FREE)
Result:   High-quality search + FREE chat
```

**Features:**
- ✅ Multi-provider support (Gemini/OpenAI/Azure)
- ✅ AI doctor recommendation (context-aware)
- ✅ Interactive provider selection
- ✅ Smart caching & fallback

🚀 **Start:** `py pdf_indexer.py` → `py backend_gemini.py`
- Indexing: $0 (100% local)
- Chat: $0 (Gemini free tier: 60 queries/minute)

**vs OpenAI**:
- Indexing 9 PDFs: $0 vs $0.50
- 1000 queries: $0 vs $3-5

🚀 **Bắt đầu ngay**: `py pdf_indexer.py`

---

## 🐳 Docker

```bash
# 1. Tạo .env
cp .env.example .env
# Sửa .env: thêm GOOGLE_API_KEY

# 2. Chạy
docker-compose up -d --build

# 3. Xem logs
docker-compose logs -f

# API: http://localhost:8000
# Docs: http://localhost:8000/docs
```

**Dừng:**
```bash
docker-compose down
```

