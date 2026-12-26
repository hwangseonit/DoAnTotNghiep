"""
Backend API - Medical Chatbot with AI
Support: Gemini, OpenAI, Azure OpenAI
"""

import os
import json
import re
from pathlib import Path
from typing import List, Dict, Optional
from datetime import datetime, timedelta
import threading
import time
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from pydantic import BaseModel
import faiss
import numpy as np
from dotenv import load_dotenv
import requests
from llm_provider import LLMProviderError, select_llm_provider
from embedding_provider import create_embedding_provider
from hybrid_retrieval import HybridRetriever
load_dotenv()

HERE = Path(__file__).resolve().parent


def _safe_err(e: BaseException) -> str:
    """Mô tả lỗi để ghi log mà KHÔNG lộ nội dung: chỉ loại lỗi (+ mã HTTP nếu có). Thông điệp của exception có thể chứa
    URL kèm tham số (tên cuộc hội thoại sinh từ câu hỏi), một đoạn phản hồi hoặc prompt nên không được in nguyên."""
    if isinstance(e, LLMProviderError):
        return str(e)  # đã được llm_provider làm sạch: chỉ provider, loại lỗi, mã HTTP, trạng thái dạng hằng số
    code = getattr(e, "code", None) or getattr(e, "status_code", None)
    if code is None:
        code = getattr(getattr(e, "response", None), "status_code", None)
    return type(e).__name__ + (f" (mã {code})" if code else "")


def _summarize_java_result(result) -> str:
    """Tóm tắt phản hồi lưu tin nhắn của Java: chỉ id/cờ, không in nội dung tin nhắn."""
    if not isinstance(result, dict):
        return "None" if result is None else type(result).__name__
    return f"conversationId={result.get('conversationId')}, createNewAIConversation={result.get('createNewAIConversation')}"


def _resolve_path(value: Optional[str], default: Path) -> Path:
    """Đường dẫn tương đối tính từ thư mục chứa backend_gemini.py (không phụ thuộc cwd)."""
    p = Path(value) if value else default
    return p if p.is_absolute() else (HERE / p)


# Gemini dùng SDK `google-genai`; khóa GOOGLE_API_KEY do llm_provider.GeminiProvider đọc khi khởi tạo
# (không còn cấu hình toàn cục `genai.configure` của SDK cũ).

# Settings
VECTOR_DB_PATH = _resolve_path(os.getenv("VECTOR_DB_PATH"), HERE / "vector_db_bge_m3")
PDF_FOLDER = _resolve_path(os.getenv("PDF_FOLDER"), HERE.parent / "medical_documents").resolve()
# Ngưỡng điểm (cosine với chỉ mục BGE-M3) tối thiểu để một đoạn được coi là căn cứ. Hiệu chỉnh bằng
# eval/run_eval.py trên câu ngoài kho; 0 = không lọc.
RAG_MIN_SCORE = float(os.getenv("RAG_MIN_SCORE", "0.58"))
# Truy xuất: dense = chỉ FAISS (MẶC ĐỊNH trong lúc đánh giá); hybrid = BM25 + FAISS, RRF chỉ để xếp hạng.
# Cả hai chế độ đều lọc từng đoạn theo cosine >= RAG_MIN_SCORE trước khi đưa vào Gemini (select_evidence).
RETRIEVAL_MODE = os.getenv("RETRIEVAL_MODE", "dense").strip().lower()
RRF_CANDIDATES = int(os.getenv("RRF_CANDIDATES", 20))
RRF_K = int(os.getenv("RRF_K", 60))
# Model embedding do index_manifest.json của chỉ mục quyết định (VectorDB), không đọc ở đây.
GEMINI_MODEL = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite")  # trùng .env.example; chạy thử bằng gói miễn phí
TOP_K = int(os.getenv("TOP_K_RESULTS", 5))
TEMPERATURE = float(os.getenv("TEMPERATURE", 0.7))
MAX_TOKENS = int(os.getenv("MAX_TOKENS", 2000))
BACKEND_API_URL = os.getenv("BACKEND_API_URL", "http://localhost:8080")
# Tên phòng khám dùng chung cho lời chào và prompt chính (đúng tên trên web bệnh nhân); đổi bằng biến CLINIC_NAME nếu cần
CLINIC_NAME = os.getenv("CLINIC_NAME", "Phòng Khám Đa Khoa Thông Minh").strip() or "Phòng Khám Đa Khoa Thông Minh"

# Load follow-up questions library
FOLLOW_UP_QUESTIONS = {}
follow_up_path = Path(__file__).parent / "follow_up_questions.json"
if follow_up_path.exists():
    with open(follow_up_path, "r", encoding="utf-8") as f:
        FOLLOW_UP_QUESTIONS = json.load(f)

app = FastAPI(title="RAG-Gemini Medical Chatbot", version="1.0")

# CORS - Allow all origins
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],  # Allow all origins
    allow_credentials=False,  # Set to False when using "*" for origins
    allow_methods=["*"],  # Allow all HTTP methods
    allow_headers=["*"],  # Allow all headers
    expose_headers=["*"],  # Expose all headers to client
)

# ============================================
# Pydantic Models (Compatible with frontend)
# ============================================
class Message(BaseModel):
    role: str
    content: str

class ChatRequest(BaseModel):
    message: str
    conversation_history: List[Message] = []
    conversation_id: Optional[int] = None  # ID của cuộc hội thoại (null nếu tin nhắn đầu tiên)
    user_id: Optional[int] = None  # ID của người dùng (senderId)
    token: Optional[str] = None  # JWT token từ frontend để gọi API Java

class Source(BaseModel):
    document_name: str
    page: int
    content: str
    pdf_filename: Optional[str] = None  # Tên file PDF thật
    id: Optional[str] = None  # Mã nguồn gắn trong câu trả lời, ví dụ "S1"
    score: Optional[float] = None  # Điểm tương đồng (cosine) của đoạn
    cited: bool = False  # True nếu câu trả lời thật sự ghi mã nguồn này

class Doctor(BaseModel):
    doctor_name: str  # Changed from "name" to match frontend expectations
    specialty: str
    reason: str
    confidence: float = 0.85  # Confidence score for UI display
    doctor_id: Optional[int] = None  # ID from backend
    available_slots: Optional[List[Dict]] = []  # Available appointment slot objects from backend
    position: Optional[str] = None  # Chức danh: PGS.TS, GS.TS, TS, ThS, BSCKI
    examination_fee: Optional[int] = None  # Phí khám

class Service(BaseModel):
    service_name: str  # Tên dịch vụ/gói khám
    service_type: str  # Loại trong danh mục: DICH_VU | XET_NGHIEM
    reason: str  # Lý do gợi ý
    confidence: float = 0.85  # Confidence score
    service_id: Optional[int] = None  # ID from backend
    available_slots: Optional[List[Dict]] = []  # Giờ đến còn chỗ (service-availability), CHỈ để tham khảo
    price: Optional[int] = None  # Giá dịch vụ (dự kiến; giá chính thức do màn đặt lịch/POST trả)
    description: Optional[str] = None  # Mô tả dịch vụ
    # CHATBOT-RETRIEVAL-FIX-1: chỉ gợi ý mục salesOpen=true; web mở màn đặt theo booking_path, KHÔNG POST từ khung chat
    kind: Optional[str] = None  # package | service | lab
    kind_label: Optional[str] = None  # "Gói khám sức khỏe" | "Dịch vụ khám" | "Xét nghiệm"
    code: Optional[str] = None
    version_id: Optional[int] = None  # có = gói khám
    sales_open: Optional[bool] = None
    booking_path: Optional[str] = None  # /goi-kham (gói) | /dat-lich (dịch vụ khám, xét nghiệm)
    slots_status: Optional[str] = None  # ok | closed | error (kết quả lấy giờ trống)
    promo_text: Optional[str] = None  # thông tin ưu đãi do DỮ LIỆU cung cấp; None = không có ưu đãi → không được gọi là "ưu đãi"

class ChatResponse(BaseModel):
    response: str
    sources: List[Source]  # CHỈ nguồn được câu trả lời trích mã [S#] (cited=True)
    # Đoạn tìm thấy (đạt ngưỡng) nhưng KHÔNG được trích, kể cả khi LLM lỗi hoặc không ghi mã nào (cited=False, tối đa 3).
    # Web cũ không đọc trường này; web mới hiện riêng dưới nhãn "Tài liệu liên quan".
    retrieved: List[Source] = []
    needs_appointment: bool
    recommended_doctors: List[Doctor]
    recommended_services: Optional[List[Service]] = []  # Danh sách dịch vụ gợi ý
    conversation_id: Optional[int] = None  # ID cuộc hội thoại (trả về từ Java backend)
    conversation_name: Optional[str] = None  # Tên cuộc hội thoại (tự động generate từ tin nhắn đầu)
    grounded: bool = True  # False nếu kho tài liệu không có đoạn nào đủ liên quan (thiếu căn cứ)
    # False khi câu hỏi không cần căn cứ y khoa (hỏi bác sĩ, dịch vụ, gói khám, đặt lịch, chào hỏi/cảm ơn):
    # giao diện chỉ báo "chưa tìm thấy căn cứ" khi grounded=False VÀ evidence_expected=True
    evidence_expected: bool = True
    invalid_citations: List[str] = []  # Mã nguồn LLM ghi nhưng không có trong các đoạn đã cấp (đã gỡ khỏi câu trả lời)

# ============================================
# Load Vector DB
# ============================================
class VectorDB:
    """Chỉ mục FAISS + bộ mã hóa truy vấn.

    Chỉ mục mới (có index_manifest.json) dùng đúng provider đã lập chỉ mục (BGE-M3), kiểm số chiều.
    Chỉ mục cũ (không có manifest) giữ hành vi kế thừa: Azure OpenAI, khoảng cách L2.
    """
    def __init__(self, db_path=None):
        self.db_path = Path(db_path) if db_path else VECTOR_DB_PATH

        manifest_file = self.db_path / "index_manifest.json"
        self.manifest = None
        if manifest_file.exists():
            with open(manifest_file, "r", encoding="utf-8") as f:
                self.manifest = json.load(f)

        print("🗄️  Loading FAISS index...")
        self.index = faiss.read_index(str(self.db_path / "faiss.index"))
        # IndexFlatIP + vector chuẩn hóa → điểm là cosine. Chỉ mục cũ (L2): đổi sang cosine.
        self.metric_ip = (self.index.metric_type == faiss.METRIC_INNER_PRODUCT)

        print("🔢 Loading embedding model for search...")
        if self.manifest:
            emb = self.manifest.get("embedding", {})
            self.embedding_provider = create_embedding_provider(emb.get("provider"))
            built_rev, run_rev = emb.get("revision"), getattr(self.embedding_provider, "revision", None)
            if built_rev and run_rev and built_rev != run_rev:
                print(f"⚠️  Revision model truy vấn ({run_rev}) khác lúc lập chỉ mục ({built_rev})")
        else:
            from embedding_provider import AzureEmbeddingProvider
            self.embedding_provider = AzureEmbeddingProvider(
                endpoint=os.getenv("AZURE_EMBEDDING_ENDPOINT"),
                deployment=os.getenv("AZURE_EMBEDDING_DEPLOYMENT"),
                api_key=os.getenv("AZURE_EMBEDDING_API_KEY"),
                batch_size=1,
                skip_test=True
            )
        if self.embedding_provider.get_dimension() != self.index.d:
            raise ValueError(
                f"Số chiều embedding truy vấn ({self.embedding_provider.get_dimension()}) "
                f"khác chỉ mục ({self.index.d}) — sai model hoặc sai đường dẫn chỉ mục")

        print("📄 Loading metadata...")
        with open(self.db_path / "metadata.json", "r", encoding="utf-8") as f:
            self.metadata = json.load(f)
        with open(self.db_path / "chunks.json", "r", encoding="utf-8") as f:
            self.chunks = json.load(f)
        if not (self.index.ntotal == len(self.chunks) == len(self.metadata)):
            raise ValueError("Chỉ mục, chunks.json và metadata.json không cùng số phần tử")

        print(f"✅ Loaded {self.index.ntotal} vectors from {self.db_path}")

        # RETRIEVAL_MODE=dense (mặc định, chỉ FAISS) hoặc hybrid (BM25 + FAISS, RRF xếp hạng)
        t0 = time.time()
        self.retriever = HybridRetriever(self.index, self.chunks, self.embedding_provider, mode=RETRIEVAL_MODE,
                                         candidates=RRF_CANDIDATES, rrf_k=RRF_K, metric_ip=self.metric_ip)
        print(f"🔎 Retrieval mode: {RETRIEVAL_MODE}"
              + (f" (BM25 dựng {time.time() - t0:.1f}s, ứng viên {RRF_CANDIDATES}/bên, k={RRF_K})"
                 if RETRIEVAL_MODE == "hybrid" else ""))

    def search(self, query: str, top_k: int = TOP_K):
        """Trả về top_k đoạn. Mỗi kết quả: score = cosine dense của đoạn; dense_top1 = cosine cao nhất của câu hỏi."""
        results = []
        for h in self.retriever.search(query, top_k):
            results.append({
                "chunk": self.chunks[h["idx"]],
                "metadata": self.metadata[h["idx"]],
                "score": h["score"],
                "dense_top1": h["dense_top1"],
                "dense_rank": h["dense_rank"],
                "bm25_rank": h["bm25_rank"],
            })
        return results


def select_evidence(results: List[Dict], min_score: float) -> List[Dict]:
    """Chọn đoạn làm căn cứ đưa cho LLM — MỌI chế độ truy xuất dùng cùng một quy tắc.

    RRF (hybrid) chỉ dùng để XẾP HẠNG. Điểm quyết định một đoạn có được đưa cho Gemini hay không luôn là cosine dense
    của chính đoạn đó (`score`) so với RAG_MIN_SCORE; đoạn BM25 tìm ra nhưng cosine thấp bị loại như đoạn nhiễu.
    (Bản trước CHATBOT-RETRIEVAL-FIX-1B cho hybrid đưa cả top-k khi top-1 dense đạt ngưỡng, nên đoạn cosine thấp lọt vào
    prompt; đã bỏ.)
    """
    return [r for r in results if r["score"] >= min_score]

# Initialize
print("\n" + "="*70)
print("🚀 INITIALIZING RAG-GEMINI BACKEND")
print("="*70)

vector_db = None
ai_model = None
INIT_ERRORS = {}

try:
    vector_db = VectorDB(db_path=VECTOR_DB_PATH)
except Exception as e:
    print(f"❌ Error loading vector DB ({VECTOR_DB_PATH}): {e}")
    INIT_ERRORS["vector_db"] = str(e)

try:
    # AI model selection (Gemini/Azure/OpenAI theo khóa có trong .env)
    ai_model = select_llm_provider(GEMINI_MODEL, TEMPERATURE, MAX_TOKENS)
except Exception as e:
    print(f"❌ Error initializing LLM: {e}")
    INIT_ERRORS["llm"] = str(e)

# ============================================
# Doctor & Schedule Management
# ============================================

# Global caches
DOCTOR_SPECIALTY_MAP = {}  # {specialty: [doctor_info]}
SERVICE_CACHE = []  # List of available services/packages
schedule_cache = {}  # {doctor_id: {slots, expires_at}}
_current_booking_intent = False  # ý định đặt lịch của câu đang xử lý (do analyze_symptoms_for_doctors đặt)

# ============================================
# Chat History Management
# ============================================

def save_message_to_backend(conversation_id: Optional[int], sender_id: Optional[int], message: str, token: Optional[str] = None):
    """
    Gửi tin nhắn đến Java backend để lưu vào database
    
    Args:
        conversation_id: ID của cuộc hội thoại (None nếu là tin nhắn đầu tiên)
        sender_id: ID của người gửi (user_id), None nếu là AI trả lời
        message: Nội dung tin nhắn
        token: JWT token để authenticate với Java backend
    
    Returns:
        Dict với conversationId và createNewAIConversation flag nếu thành công
        None nếu thất bại
    """
    try:
        payload = {
            "conversationId": conversation_id,  # None cho tin nhắn đầu tiên
            "senderId": sender_id,  # None khi AI trả lời
            "message": message,
            "sentTime": datetime.now().isoformat()
        }
        
        # Thêm Authorization header nếu có token
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        
        response = requests.post(
            f"{BACKEND_API_URL}/api/chat",
            json=payload,
            headers=headers,
            timeout=5
        )
        
        print(f"   📡 Response status: {response.status_code}")
        
        if response.status_code in [200, 201]:
            result = response.json()
            conv_id = result.get("conversationId")
            create_new = result.get("createNewAIConversation", False)
            
            print(f"✅ Message saved (conversationId: {conv_id}, senderId: {sender_id}, createNew: {create_new})")
            return result
        else:
            # Không in nội dung phản hồi lỗi của Java (có thể lặp lại tin nhắn của bệnh nhân)
            print(f"⚠️  Failed to save message: Status {response.status_code}")
            return None
            
    except Exception as e:
        print(f"❌ Error saving message to backend: {_safe_err(e)}")
        return None

def update_conversation_name(conversation_id: int, name: str, token: Optional[str] = None):
    """
    Cập nhật tên cuộc hội thoại (gọi sau khi AI response)
    
    Args:
        conversation_id: ID của cuộc hội thoại
        name: Tên mới cho cuộc hội thoại
        token: JWT token để authenticate với Java backend
    
    Returns:
        True nếu thành công, False nếu thất bại
    """
    try:
        # Thêm Authorization header nếu có token
        headers = {}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        
        response = requests.put(
            f"{BACKEND_API_URL}/api/conversations/{conversation_id}",
            params={"name": name},
            headers=headers,
            timeout=5
        )
        
        if response.status_code == 200:
            print(f"✅ Conversation name updated ({len(name)} ký tự)")
            return True
        else:
            print(f"⚠️  Failed to update conversation name: Status {response.status_code}")
            return False
            
    except Exception as e:
        print(f"❌ Error updating conversation name: {_safe_err(e)}")
        return False

def generate_conversation_name(message: str, response: str) -> str:
    """
    Tự động tạo tên cuộc hội thoại từ tin nhắn đầu tiên
    
    Args:
        message: Tin nhắn của user
        response: Câu trả lời của AI
    
    Returns:
        Tên cuộc hội thoại (tối đa 50 ký tự)
    """
    # Lấy 50 ký tự đầu của message, cắt ở từ cuối cùng
    name = message.strip()[:50]
    if len(message) > 50:
        # Cắt ở từ cuối cùng để không bị cắt giữa chừng
        last_space = name.rfind(' ')
        if last_space > 0:
            name = name[:last_space]
        name += "..."
    
    return name

def load_doctors_from_backend():
    """
    Load doctors from Java backend and build specialty map
    Returns: dict {specialty: [doctor_info]}
    """
    print("👨‍⚕️ Loading doctors from backend...")
    try:
        response = requests.get(
            f"{BACKEND_API_URL}/api/doctors",
            timeout=3
        )
        
        if response.status_code != 200:
            raise Exception(f"Backend returned status {response.status_code}")
        
        data = response.json()
        doctors = data.get("data", [])
        
        # Build specialty map
        # Database uses "id_khoa" which maps to "ten_khoa" in khoa_bac_si table
        specialty_map = {}
        for doc in doctors:
            # Get department name from departmentResponse.name
            dept_response = doc.get("departmentResponse", {})
            department = dept_response.get("name", "General")
            
            # Normalize department name (remove "Khoa " prefix)
            specialty = department.replace("Khoa ", "").strip()
            
            if specialty not in specialty_map:
                specialty_map[specialty] = []
            
            specialty_map[specialty].append({
                "doctor_id": doc.get("id"),
                "doctor_name": doc.get("fullName", "Unknown"),  # Changed from "name"/"ho_ten"
                "specialty": specialty,
                "position": doc.get("position", "BS"),  # Chức danh: PGS.TS, GS.TS, TS, ThS, BSCKI
                "degree_id": doc.get("degreeResponse", {}).get("degreeId", 1),  # ID bằng cấp để sắp xếp
                "examination_fee": doc.get("examinationFee", 0)
            })
        
        print(f"✅ Loaded {len(doctors)} doctors across {len(specialty_map)} specialties")
        return specialty_map
        
    except Exception as e:
        print(f"⚠️  Failed to load doctors from backend: {e}")
        print("📋 Using fallback doctor map...")
        return get_fallback_doctor_map()

def get_fallback_doctor_map():
    """Fallback static doctor map if backend is unavailable"""
    # Map theo tên khoa trong database (đã bỏ prefix "Khoa ")
    return {
        "Nội tổng quát": [{
            "doctor_id": None,
            "doctor_name": "Nguyễn Văn A",
            "specialty": "Nội tổng quát",
            "position": "TS. Nguyễn Văn A",
            "degree_id": 4,
            "examination_fee": 6000
        }],
        "Tim mạch": [{
            "doctor_id": None,
            "doctor_name": "Trần Thị B",
            "specialty": "Tim mạch",
            "position": "PGS.TS. Trần Thị B",
            "degree_id": 5,
            "examination_fee": 6000
        }],
        "Tai Mũi Họng": [{
            "doctor_id": None,
            "doctor_name": "Lê Văn C",
            "specialty": "Tai Mũi Họng",
            "position": "ThS. Lê Văn C",
            "degree_id": 2,
            "examination_fee": 4000
        }],
        "Nhi": [{
            "doctor_id": None,
            "doctor_name": "Phạm Thị D",
            "specialty": "Nhi",
            "position": "TS. Phạm Thị D",
            "degree_id": 4,
            "examination_fee": 6000
        }],
        "Da liễu": [{
            "doctor_id": None,
            "doctor_name": "Hoàng Văn E",
            "specialty": "Da liễu",
            "position": "ThS. Hoàng Văn E",
            "degree_id": 2,
            "examination_fee": 4000
        }],
        "Răng Hàm Mặt": [{
            "doctor_id": None,
            "doctor_name": "Võ Thị F",
            "specialty": "Răng Hàm Mặt",
            "position": "TS. Võ Thị F",
            "degree_id": 4,
            "examination_fee": 6000
        }],
        "Ngoại tổng quát": [{
            "doctor_id": None,
            "doctor_name": "Đỗ Văn G",
            "specialty": "Ngoại tổng quát",
            "position": "BSCKI. Đỗ Văn G",
            "degree_id": 1,
            "examination_fee": 3000
        }],
        "Sản": [{
            "doctor_id": None,
            "doctor_name": "Bùi Thị H",
            "specialty": "Sản",
            "position": "TS. Bùi Thị H",
            "degree_id": 4,
            "examination_fee": 6000
        }],
        "Mắt": [{
            "doctor_id": None,
            "doctor_name": "Hoàng Văn I",
            "specialty": "Mắt",
            "position": "ThS. Hoàng Văn I",
            "degree_id": 2,
            "examination_fee": 4000
        }]
    }

# Loại mục đặt lịch trong danh mục chatbot (CHATBOT-RETRIEVAL-FIX-1, hợp đồng BAN_GIAO mục CHATBOT-BGE-M3-FIX)
KIND_PACKAGE, KIND_SERVICE, KIND_LAB = "package", "service", "lab"
KIND_LABELS = {KIND_PACKAGE: "Gói khám sức khỏe", KIND_SERVICE: "Dịch vụ khám", KIND_LAB: "Xét nghiệm"}
BOOKING_PATHS = {KIND_PACKAGE: "/goi-kham", KIND_SERVICE: "/dat-lich", KIND_LAB: "/dat-lich"}


# Trường ưu đãi có thể có trong dữ liệu danh mục. API hiện hành (/api/packages, /api/specialty-services) KHÔNG có trường nào trong số này,
# nên chatbot không được nói "ưu đãi"; khi sau này API thêm trường, dữ liệu sẽ được chuyển vào prompt (mục "Ưu đãi:").
PROMO_KEYS = ("promotion", "promotionName", "promotionText", "discountPrice", "discountPercent", "discount", "originalPrice")


def extract_promo_text(row: dict):
    """Trả về chuỗi mô tả ưu đãi do dữ liệu cung cấp, hoặc None nếu không có thông tin ưu đãi."""
    for k in PROMO_KEYS:
        v = row.get(k)
        if v in (None, "", 0, False, [], {}):
            continue
        return (v.strip()[:120] if isinstance(v, str) else f"{k}={v}")
    return None


def _to_int_price(value):
    try:
        return None if value is None else int(round(float(value)))
    except (TypeError, ValueError):
        return None


def _get_catalog(path: str):
    """GET danh mục công khai của Java; trả list hoặc None nếu lỗi/không có (ví dụ D8-PKG tắt → 404)."""
    try:
        r = requests.get(f"{BACKEND_API_URL}{path}", timeout=3)
        if r.status_code != 200:
            print(f"⚠️  {path}: HTTP {r.status_code}")
            return None
        data = r.json().get("data")
        return data if isinstance(data, list) else None
    except Exception as e:  # noqa: BLE001
        print(f"⚠️  {path}: {e}")
        return None


def load_services_from_backend():
    """Danh mục có thể đặt trực tuyến để chatbot gợi ý — CHỈ mục salesOpen=true.

    - Gói khám: GET /api/packages (có versionId) → kind=package, mở trang /goi-kham.
    - Dịch vụ khám / xét nghiệm: GET /api/specialty-services (type DICH_VU | XET_NGHIEM) → kind=service | lab, mở /dat-lich.
    Không dùng /api/services/optional (có cả mục không đặt trực tuyến được). Cả hai lỗi → danh sách rỗng (không gợi ý).
    """
    print("🏥 Loading bookable catalog (packages + specialty services) from backend...")
    items, seen = [], set()
    for path in ("/api/packages", "/api/specialty-services"):
        rows = _get_catalog(path) or []
        for row in rows:
            if not isinstance(row, dict) or row.get("salesOpen") is not True or row.get("id") is None:
                continue
            if path == "/api/packages" or row.get("versionId") is not None:
                kind = KIND_PACKAGE
            else:
                kind = KIND_LAB if row.get("type") == "XET_NGHIEM" else KIND_SERVICE
            if row["id"] in seen:
                continue
            seen.add(row["id"])
            items.append({
                "id": row["id"], "code": row.get("code"), "name": row.get("name") or "", "type": row.get("type") or "",
                "price": _to_int_price(row.get("price")), "description": row.get("description") or "",
                "versionId": row.get("versionId"), "salesOpen": True, "kind": kind,
                "promo_text": extract_promo_text(row),
            })
    print(f"✅ Loaded {len(items)} bookable items (salesOpen=true): "
          + ", ".join(f"{k}={sum(1 for i in items if i['kind'] == k)}" for k in KIND_LABELS))
    return items

def refresh_doctors_periodically():
    """Background thread to refresh doctor map and services every hour"""
    while True:
        time.sleep(3600)  # 1 hour
        global DOCTOR_SPECIALTY_MAP, SERVICE_CACHE
        print("🔄 Refreshing data...")
        DOCTOR_SPECIALTY_MAP = load_doctors_from_backend()
        SERVICE_CACHE = load_services_from_backend()

def get_time_slots_for_shift(shift: str) -> List[str]:
    """Generate all 30-minute time slots for a shift"""
    if shift == "SANG":
        # 7:00 - 12:00 (10 slots of 30 mins)
        return ["07:00", "07:30", "08:00", "08:30", "09:00", "09:30", "10:00", "10:30", "11:00", "11:30"]
    elif shift == "CHIEU":
        # 12:00 - 17:00 (10 slots of 30 mins)
        return ["12:00", "12:30", "13:00", "13:30", "14:00", "14:30", "15:00", "15:30", "16:00", "16:30"]
    elif shift == "TOI":
        # 17:00 - 22:00 (10 slots of 30 mins)
        return ["17:00", "17:30", "18:00", "18:30", "19:00", "19:30", "20:00", "20:30", "21:00", "21:30"]
    return []

def get_doctor_available_slots(doctor_id: int, limit: int = 3) -> List[Dict]:
    """
    Get available appointment slots for a doctor (with cache)
    
    Args:
        doctor_id: Doctor ID from backend
        limit: Number of slots to return
    
    Returns:
        List of slot dictionaries with date, shift, available_times
    """
    if doctor_id is None:
        return []
    
    cache_key = f"doctor_{doctor_id}"
    
    # Check cache
    if cache_key in schedule_cache:
        cached = schedule_cache[cache_key]
        if datetime.now() < cached["expires_at"]:
            return cached["slots"][:limit]  # Cache hit!
    
    # Cache miss → Call backend API
    try:
        # Get slots for next 7 days
        start_date = datetime.now().date()
        end_date = start_date + timedelta(days=7)
        
        response = requests.get(
            f"{BACKEND_API_URL}/api/schedules/available",
            params={
                "doctorId": doctor_id,
                "startDate": start_date.isoformat(),
                "endDate": end_date.isoformat()
            },
            timeout=2  # 2s timeout
        )
        
        if response.status_code == 200:
            data = response.json()
            raw_slots = data.get("data", [])
            
            # Process slots: calculate available times based on 'available' and 'invalidTimes'
            processed_slots = []
            for slot in raw_slots:
                date = slot.get("date")
                doctors = slot.get("doctors", [])
                
                # Find this doctor in the slot
                for doc in doctors:
                    # Only process if doctor is available
                    if doc.get("id") == doctor_id and doc.get("available", False):
                        shift = doc.get("shift")
                        invalid_times_raw = doc.get("invalidTimes", [])
                        
                        # Normalize invalidTimes format (remove seconds if present)
                        # Backend Java returns "09:00:00", we need "09:00"
                        invalid_times = []
                        for time_str in invalid_times_raw:
                            if isinstance(time_str, str):
                                # Remove seconds: "09:00:00" -> "09:00"
                                normalized = ":".join(time_str.split(":")[:2])
                                invalid_times.append(normalized)
                        
                        # Get all possible times for shift
                        all_times = get_time_slots_for_shift(shift)
                        
                        # Filter out invalid times to get available times
                        available_times = [t for t in all_times if t not in invalid_times]
                        
                        # Only add slot if there are available times
                        if available_times:
                            processed_slots.append({
                                "date": date,
                                "shift": shift,
                                "available_times": available_times,
                                "total_slots": len(available_times)
                                # Note: 'available' and 'invalidTimes' are processed and removed
                            })
            
            # Cache for 5 minutes
            schedule_cache[cache_key] = {
                "slots": processed_slots,
                "expires_at": datetime.now() + timedelta(minutes=5)
            }
            
            return processed_slots[:limit]
        else:
            print(f"⚠️  Backend returned status {response.status_code} for doctor {doctor_id}")
            return []
            
    except requests.Timeout:
        print(f"⏱️  Timeout fetching slots for doctor {doctor_id}")
        return []
    except Exception as e:
        print(f"⚠️  Error fetching slots for doctor {doctor_id}: {e}")
        return []

NOT_ON_SALE_CODES = {"APPT_409_SERVICE_NOT_ON_SALE", "APPT_409_PACKAGE_NOT_ON_SALE"}
_TIME_RE = re.compile(r"^([01]\d|2[0-3]):([0-5]\d)(:[0-5]\d)?$")


def parse_service_availability(payload, service_id: int, date: str):
    """Kiểm response GET /api/appointments/service-availability của ĐÚNG dịch vụ và ĐÚNG ngày (cùng quy tắc với web,
    serviceBooking.extractServiceAvailability). Trả list nhóm [{"shift", "available_times": ["HH:MM", ...]}] hoặc None
    nếu sai định dạng. availableTimes là nguồn giờ duy nhất; nhóm rỗng hợp lệ (hết chỗ/ngày ngoài khoảng)."""
    if not isinstance(payload, dict) or not isinstance(payload.get("data"), dict):
        return None
    d = payload["data"]
    if d.get("serviceId") is None or str(d.get("serviceId")) != str(service_id) or d.get("date") != date:
        return None
    if not isinstance(d.get("groups"), list):
        return None
    groups, seen = [], set()
    for g in d["groups"]:
        if not isinstance(g, dict) or not isinstance(g.get("shift"), str) or not isinstance(g.get("availableTimes"), list):
            return None
        times = []
        for t in g["availableTimes"]:
            if not isinstance(t, str) or not _TIME_RE.match(t):
                return None
            hhmm = t[:5]
            if hhmm not in seen:
                seen.add(hhmm)
                times.append(hhmm)
        if times:
            groups.append({"shift": g["shift"], "available_times": sorted(times)})
    return groups


def get_service_available_slots(service_id: int, limit_days: int = 7):
    """Giờ đến tiếp nhận còn chỗ của dịch vụ/gói trong limit_days ngày tới (cache 5 phút).

    Nguồn: GET /api/appointments/service-availability?serviceId=&date= (cùng nguồn với form đặt lịch; GET không giữ chỗ,
    không kiểm lịch riêng của bệnh nhân). Không dùng /api/appointments/invalid-services.
    Trả (slots, status): status = "ok" | "closed" (mục đang đóng: 409 *_NOT_ON_SALE) | "error".
    """
    if service_id is None:
        return [], "error"
    cache_key = f"service_{service_id}"
    cached = schedule_cache.get(cache_key)
    if cached and datetime.now() < cached["expires_at"]:
        return cached["slots"], cached.get("status", "ok")

    slots, status = [], "ok"
    start_date = datetime.now().date()
    for day_offset in range(limit_days):
        day = (start_date + timedelta(days=day_offset)).isoformat()
        try:
            r = requests.get(f"{BACKEND_API_URL}/api/appointments/service-availability",
                             params={"serviceId": service_id, "date": day}, timeout=2)
        except Exception as e:  # noqa: BLE001
            print(f"⚠️  Error fetching availability for service {service_id} {day}: {e}")
            status = "error"
            break
        if r.status_code == 409:
            try:
                code = (r.json() or {}).get("data")
            except Exception:  # noqa: BLE001
                code = None
            status = "closed" if code in NOT_ON_SALE_CODES else "error"
            print(f"⚠️  Service {service_id} availability 409 ({code}) → {status}")
            slots = []
            break
        if r.status_code != 200:
            print(f"⚠️  Service {service_id} availability {day}: HTTP {r.status_code}")
            status = "error"
            break
        try:
            groups = parse_service_availability(r.json(), service_id, day)
        except Exception:  # noqa: BLE001
            groups = None
        if groups is None:
            print(f"⚠️  Service {service_id} availability {day}: phản hồi không đúng hợp đồng")
            status = "error"
            break
        times = [t for g in groups for t in g["available_times"]]
        if times:
            slots.append({"date": day, "groups": groups, "available_times": sorted(set(times)),
                          "total_slots": len(set(times))})
    if status != "error":  # không lưu lỗi tạm thời vào cache
        schedule_cache[cache_key] = {"slots": slots, "status": status,
                                     "expires_at": datetime.now() + timedelta(minutes=5)}
    return slots, status

# Load doctors and services on startup
DOCTOR_SPECIALTY_MAP = load_doctors_from_backend()
SERVICE_CACHE = load_services_from_backend()

# Start background refresh thread
threading.Thread(target=refresh_doctors_periodically, daemon=True).start()

# ============================================
# Helper Functions
# ============================================
def get_pdf_filename(pdf_name: str) -> str:
    """
    Get actual PDF filename from metadata pdf_name
    Check if file exists in PDF_FOLDER (mặc định ../medical_documents/)
    """
    if (PDF_FOLDER / pdf_name).is_file():
        return pdf_name

    if not pdf_name.endswith('.pdf') and (PDF_FOLDER / f"{pdf_name}.pdf").is_file():
        return f"{pdf_name}.pdf"

    return None


_PROMO_WORDS = r"(?:ưu đãi|khuyến mãi|khuyến mại|giảm giá|giá sốc|siêu rẻ|đặc biệt)"
_PROMO_STRICT = r"(?:ưu đãi|khuyến mãi|khuyến mại|giảm giá|giá sốc|siêu rẻ)"  # từ quảng cáo bị bỏ hẳn khi dữ liệu không có ưu đãi
_AMOUNT_RE = re.compile(r"(\d{1,3}(?:[.,]\d{3})+|\d{4,})\s*(?:VNĐ|VND|vnđ|vnd|đồng|đ)(?!\w)")


def enforce_price_wording(answer: str, services) -> str:
    """Hậu kiểm lời giá của LLM (xác định, không phụ thuộc LLM tuân thủ prompt).

    1) Khi dữ liệu KHÔNG có thông tin ưu đãi cho các dịch vụ đang gợi ý: "giá/chi phí ưu đãi|khuyến mãi|đặc biệt…" → "giá dự kiến";
       "gói/dịch vụ ưu đãi…" → bỏ từ ưu đãi. Có `promo_text` (dữ liệu có ưu đãi) thì giữ nguyên.
    2) Số tiền trùng giá một dịch vụ đang gợi ý mà chưa kèm "dự kiến" ở gần → thêm " (giá dự kiến)" ngay sau số tiền.
    """
    if not answer or not services:
        return answer
    promo_ok = any(getattr(s, "promo_text", None) for s in services)
    out = answer
    if not promo_ok:
        out = re.sub(rf"(?i)\b(?:giá|chi phí|mức giá|mức phí|phí)\s+(?:chỉ\s+)?{_PROMO_WORDS}(?:\s+chỉ\s+còn)?", "giá dự kiến", out)
        out = re.sub(rf"(?i)\b(gói(?:\s+khám)?|dịch vụ)\s+{_PROMO_WORDS}", r"\1", out)
        # còn sót (câu nói về ưu đãi không đi kèm giá): bỏ hẳn từ ưu đãi cùng từ đi kèm, rồi sửa dấu câu
        out = re.sub(rf"(?i)(?:\b(?:đang\s+)?(?:có|với|nhiều|rất|kèm)\s+)?\b{_PROMO_STRICT}(?:\s+(?:hấp dẫn|lớn|tốt|đặc biệt))?", "", out)
        out = re.sub(r"[ \t]+([,.;:!?])", r"\1", out)
        out = re.sub(r",\s*,", ",", out)
        out = re.sub(r"[ \t]{2,}", " ", out)
    prices = {int(s.price) for s in services if getattr(s, "price", None)}
    if prices:
        pieces, last = [], 0
        for m in _AMOUNT_RE.finditer(out):
            value = int(re.sub(r"[.,]", "", m.group(1)))
            if value not in prices:
                continue
            ctx = out[max(0, m.start() - 60):m.end() + 40].lower()
            if "dự kiến" in ctx:
                continue
            pieces.append(out[last:m.end()])
            pieces.append(" (giá dự kiến)")
            last = m.end()
        pieces.append(out[last:])
        out = "".join(pieces)
    if out != answer:
        print("✏️  Đã chuẩn hóa cách nêu giá (giá dự kiến / bỏ từ ưu đãi không có trong dữ liệu)")
    return out


CITATION_RE = re.compile(r"\[\s*(S\d+(?:\s*[,;]\s*S\d+)*)\s*\]")


def process_citations(answer: str, valid_ids: List[str], grounded: bool):
    """Kiểm mã nguồn [S#] trong câu trả lời của LLM.

    Trả về (câu trả lời đã làm sạch, danh sách mã hợp lệ theo thứ tự xuất hiện, danh sách mã không hợp lệ).
    Mã không có trong các đoạn đã cấp bị gỡ khỏi văn bản; khi thiếu căn cứ, mọi mã đều bị gỡ.
    """
    cited, invalid = [], []

    def _sub(match):
        kept = []
        for code in re.split(r"\s*[,;]\s*", match.group(1)):
            if grounded and code in valid_ids:
                if code not in cited:
                    cited.append(code)
                kept.append(code)
            elif code not in invalid:
                invalid.append(code)
        return "[" + ", ".join(kept) + "]" if kept else ""

    cleaned = CITATION_RE.sub(_sub, answer)
    cleaned = re.sub(r"[ \t]+([.,;:!?])", r"\1", cleaned)
    cleaned = re.sub(r"[ \t]{2,}", " ", cleaned).strip()
    return cleaned, cited, invalid

def analyze_symptoms_with_ai(query: str, conversation_history: List[Message] = []) -> Dict:
    """
    Use AI to analyze symptoms and recommend specialties
    Returns: {
        "is_asking_for_doctor": bool,
        "recommended_specialties": ["Nhi", "Tai Mũi Họng", ...],
        "reasoning": "Vì bệnh nhân là trẻ em..."
    }
    """
    # Combine query with recent conversation
    full_context = query
    if conversation_history:
        recent_messages = conversation_history[-3:]
        for msg in recent_messages:
            if msg.role == "user":
                full_context = msg.content + "\n" + full_context
    
    # Build available specialties list
    available_specialties = list(DOCTOR_SPECIALTY_MAP.keys())
    specialties_str = ", ".join(available_specialties)
    
    # AI prompt for specialty recommendation
    prompt = f"""Phân tích ý định của user: CHỈ gợi ý bác sĩ khi user YÊU CẦU đặt lịch/gặp bác sĩ/HOẶC TRIỆU CHỨNG CÓ VẺ RẤT NẶNG.

HỘI THOẠI VÀ CÂU HỎI:
{full_context}

CÁC CHUYÊN KHOA CÓ SẴN:
{specialties_str}

PHÂN TÍCH Ý ĐỊNH:

1. User ĐANG HỎI THÔNG TIN (is_asking_for_doctor = FALSE):
   - "Triệu chứng này là gì?"
   - "Làm sao để điều trị?"
   - "Tại sao lại bị...?"
   - "Bệnh này nguy hiểm không?"
   - "Nên làm gì khi bị...?"
   - "Có nên uống thuốc gì không?"
   -..............
   → CHỈ Tư VẤN THÔNG TIN, KHÔNG gợi ý bác sĩ!

2. User YÊU CẦU GẶP BÁC SĨ (is_asking_for_doctor = TRUE):
   - "Tôi muốn đặt lịch khám"
   - "Cho tôi gặp bác sĩ"
   - "Tư vấn cho tôi bác sĩ nào"
   - "Giới thiệu bác sĩ"
   - "Đặt lịch với bác sĩ"
   - "Muốn khám bác sĩ"
   - "Gợi ý bác sĩ"
HOẶC BẤT KỲ CÂU HỎI NÀO CÓ Ý LIÊN QUAN TỚI MUỐN KHÁM BỆNH, HOẶC TRIỆU CHỨNG NGHIÊM TRỌNG
   → Gợi ý bác sĩ phù hợp!

HƯỚNG DẪN CHUYÊN KHOA (khi user yêu cầu):
- TRẺ EM (dưới 15 tuổi, "con tôi", "bé") → "Nhi"
- PHỤ NỮ MANG THAI → "Sản"
- HÔ HẤP (ho, khó thở, viêm phổi, hen) → "Nội tổng quát"
- TAI MŨI HỌNG (viêm họng, viêm tai, viêm xoang, ù tai) → "Tai Mũi Họng"
- TIỀN ĐÌNH (chóng mặt, mất thăng bằng, hoa mắt, quay đầu) → "Tai Mũi Họng"
- TIM MẠCH (đau ngực, huyết áp, tim đập) → "Tim mạch"
- TIÊU HÓA (đau bụng, nôn, tiêu chảy, táo bón) → "Nội tổng quát"
- DA LIỄU (ngứa, nổi mẩn, dị ứng da) → "Da liễu"
- MẮT (mờ mắt, đau mắt, khó nhìn) → "Mắt"
- RĂNG (đau răng, sâu răng, nướu) → "Răng Hàm Mặt"
- NGOẠI KHOA (chấn thương, phẫu thuật, u) → "Ngoại tổng quát"

QUAN TRỌNG:
- Nếu user CHỈ HỎI THÔNG TIN → is_asking_for_doctor = FALSE
- Nếu user YÊU CẦU GỢI Ý BÁC SĨ, HOẶC CÓ Ý MUỐN ĐẶT LỊCH KHÁM → is_asking_for_doctor = TRUE, gợi ý TỐI ĐA 2 chuyên khoa
- Chỉ chọn từ danh sách chuyên khoa có sẵn

TRẢ LỜI (JSON format):
{{
    "is_asking_for_doctor": true/false,
    "recommended_specialties": ["Tên khoa 1", "Tên khoa 2"],
    "reasoning": "Lý do..."
}}"""

    try:
        # Use global ai_model (already initialized)
        response = ai_model.generate(prompt, [])
        
        # Parse JSON response
        json_match = re.search(r'\{.*\}', response, re.DOTALL)
        if json_match:
            result = json.loads(json_match.group())
            return result
        else:
            # Fallback: no doctor recommendation
            return {
                "is_asking_for_doctor": False,
                "recommended_specialties": [],
                "reasoning": ""
            }
    
    except Exception as e:
        print(f"⚠️  AI analysis error: {_safe_err(e)}")
        # Fallback: no doctor recommendation
        return {
            "is_asking_for_doctor": False,
            "recommended_specialties": [],
            "reasoning": ""
        }

def analyze_symptoms_for_doctors(query: str, conversation_history: List[Message] = []) -> List[Doctor]:
    """Analyze và recommend doctors using AI (more accurate than keyword matching)"""
    
    # Use AI to analyze symptoms and recommend specialties
    ai_analysis = analyze_symptoms_with_ai(query, conversation_history)
    
    # Store booking intent for prompt customization
    global _current_booking_intent
    _current_booking_intent = ai_analysis.get("is_asking_for_doctor", False)
    
    # If not asking for doctor, return empty
    if not _current_booking_intent:
        return []
    
    recommended_specialties = ai_analysis.get("recommended_specialties", [])
    reasoning = ai_analysis.get("reasoning", "Phù hợp với triệu chứng của bạn")
    
    print(f"🤖 AI recommended {len(recommended_specialties)} specialties (lý do dài {len(str(reasoning))} ký tự, không ghi log)")
    
    doctors = []
    
    # Get doctors for each recommended specialty
    for specialty in recommended_specialties:
        # Get doctors from loaded map
        doctors_in_specialty = DOCTOR_SPECIALTY_MAP.get(specialty, [])
        
        if doctors_in_specialty:
            # Sort by degree (higher degree first): 6=GS, 5=PGS, 4=TS, 3=BSCKII, 2=ThS, 1=BSCKI
            sorted_doctors = sorted(doctors_in_specialty, key=lambda x: x.get("degree_id", 1), reverse=True)
            
            # Take top 2 doctors per specialty (max 4 doctors total for 2 specialties)
            for doc_info in sorted_doctors[:2]:
                doctors.append(Doctor(
                    doctor_name=doc_info["doctor_name"],
                    specialty=specialty,
                    reason=reasoning,  # Use AI's reasoning
                    confidence=0.90,  # Higher confidence from AI
                    doctor_id=doc_info.get("doctor_id"),
                    position=doc_info.get("position"),
                    examination_fee=doc_info.get("examination_fee")
                ))
    
    return doctors  # Max 4 doctors (2 specialties x 2 doctors)

def _service_from_item(item: Dict, reason: str, confidence: float) -> Service:
    kind = item.get("kind") or KIND_SERVICE
    return Service(
        service_name=item.get("name", "Unknown"), service_type=item.get("type", ""), reason=reason,
        confidence=confidence, service_id=item.get("id"), price=item.get("price"), description=item.get("description"),
        kind=kind, kind_label=KIND_LABELS.get(kind), code=item.get("code"), version_id=item.get("versionId"),
        sales_open=item.get("salesOpen"), booking_path=BOOKING_PATHS.get(kind, "/dat-lich"),
        promo_text=item.get("promo_text"),
    )


def analyze_for_service_recommendation(query: str, conversation_history: List[Message] = []) -> tuple[List[Service], bool]:
    """
    Analyze user query and recommend services/packages
    Returns: (list of Service objects, is_asking_for_service_only)
    - is_asking_for_service_only: True nếu user chỉ hỏi về dịch vụ, không cần gợi ý bác sĩ
    """
    if not SERVICE_CACHE:
        return [], False
    
    # Combine query with recent conversation for context
    # CHATBOT-INTENT-1: chỉ xét CÂU HIỆN TẠI. Trước đây ghép 3 câu gần nhất nên một câu hỏi "gói khám" làm 3 câu sau
    # (kể cả câu hỏi triệu chứng/thuốc) vẫn bị gợi ý gói. Chỉ mượn câu trước khi câu hiện tại là câu nối NGẮN về danh mục/giá.
    full_context = query.lower()
    if conversation_history and is_short_catalog_followup(query):
        last_user = next((m.content.lower() for m in reversed(conversation_history) if m.role == "user"), "")
        full_context = last_user + " " + full_context

    recommended_services = []
    
    # Từ khóa cho thấy user CHẮC CHẮN hỏi về dịch vụ (không phải triệu chứng)
    explicit_service_keywords = [
        "gói khám", "dịch vụ", "package", "xét nghiệm", "chụp", "siêu âm", 
        "tiền hôn nhân", "tiền sản", "doanh nghiệp", "định kỳ",
        "khám tổng quát", "khám sức khỏe", "check up"
    ]
    
    # Check if user is explicitly asking for services (not symptoms)
    is_asking_for_service_explicitly = any(kw in full_context for kw in explicit_service_keywords)
    
    if not is_asking_for_service_explicitly:
        return [], False
    
    # STRATEGY 1: Exact/Partial Name Matching (Ưu tiên cao nhất)
    # Tìm service có tên khớp với query
    print(f"   🔍 Looking for exact/partial match in service names...")
    
    # Danh sách để lưu (service, match_score, has_special) để sort sau
    matched_services = []
    
    for service in SERVICE_CACHE:
        service_name = service.get("name", "").lower()
        service_desc = service.get("description", "").lower()
        
        # Tách các từ khóa quan trọng từ service name
        # VD: "Gói khám sức khỏe tiền hôn nhân" -> ["tiền", "hôn", "nhân"]
        service_words = [w for w in service_name.split() if len(w) > 3]
        query_words = [w for w in full_context.split() if len(w) > 3]
        
        # Đếm số từ khớp
        matching_words = [w for w in service_words if w in query_words]
        match_score = len(matching_words)
        
        # Nếu có >= 2 từ khớp hoặc có từ đặc biệt khớp
        special_words = ["tiền hôn nhân", "tiền sản", "doanh nghiệp", "tổng quát", "định kỳ"]
        has_special_match = any(special in service_name and special in full_context for special in special_words)
        
        if match_score >= 2 or has_special_match:
            print(f"      ✅ Exact match: id={service.get('id')} (score: {match_score}, special: {has_special_match})")
            
            # Tính priority: special match = +100, mỗi từ khớp = +10
            priority = (100 if has_special_match else 0) + (match_score * 10)
            
            matched_services.append({
                "service": service,
                "match_score": match_score,
                "has_special": has_special_match,
                "priority": priority
            })
    
    # Sắp xếp theo priority (cao -> thấp)
    matched_services.sort(key=lambda x: x["priority"], reverse=True)
    
    # Chuyển đổi sang Service objects
    for item in matched_services:
        service = item["service"]
        # Confidence cao hơn cho special match
        confidence = 0.95 if item["has_special"] else 0.85
        
        recommended_services.append(_service_from_item(service, "Phù hợp với yêu cầu của bạn", confidence))
    
    # Nếu đã tìm được exact match → Return ngay, không cần tìm thêm
    if recommended_services:
        print(f"   ✅ Found {len(recommended_services)} services via exact match")
        print(f"   📊 Order: {[s.service_id for s in recommended_services[:3]]}")
        return recommended_services[:3], is_asking_for_service_explicitly  # Max 3
    
    # STRATEGY 2: Category-based Matching (Nếu không có exact match)
    print(f"   🔍 No exact match, trying category-based matching...")
    
    service_keywords = {
        "health_checkup": ["khám tổng quát", "khám sức khỏe", "kiểm tra sức khỏe", "khám định kỳ", "gói khám"],
        "xet_nghiem": ["xét nghiệm", "test", "kiểm tra máu", "nước tiểu", "sinh hóa", "huyết học"],
        "chuan_doan": ["chụp", "siêu âm", "x-quang", "ct", "mri", "nội soi", "điện tim"],
    }
    
    # Nhóm theo loại mục của danh mục đặt trực tuyến (gói / xét nghiệm); danh mục không có chẩn đoán hình ảnh
    for service in SERVICE_CACHE:
        kind = service.get("kind")
        matched = False
        if any(kw in full_context for kw in service_keywords.get("health_checkup", [])):
            matched = kind == KIND_PACKAGE
        elif any(kw in full_context for kw in service_keywords.get("xet_nghiem", [])):
            matched = kind == KIND_LAB

        if matched:
            recommended_services.append(_service_from_item(
                service, f"{KIND_LABELS.get(kind, 'Dịch vụ')} của phòng khám", 0.75))  # category match: độ tin thấp hơn
            
            # Limit to top 3 services
            if len(recommended_services) >= 3:
                break
    
    if recommended_services:
        print(f"   ✅ Found {len(recommended_services)} services via category match")
    else:
        print(f"   ⚠️  No services found")
    
    # Return services và flag cho biết có phải chỉ hỏi về dịch vụ không
    return recommended_services[:3], is_asking_for_service_explicitly

_FOLLOWUP_RE = re.compile(r"(?<!\w)(?:khác|rẻ hơn|đắt hơn|nữa|loại nào|cái nào|gói nào|còn gói|còn dịch vụ|bao gồm|gồm gì)(?!\w)")


def is_short_catalog_followup(query: str) -> bool:
    """Câu nối NGẮN hỏi tiếp về gói/dịch vụ/giá ("còn gói nào rẻ hơn không", "gói đó giá bao nhiêu"), không có phần y khoa."""
    q = _norm(query)
    if not q or len(q.split()) > 8:
        return False
    if has_medical_question(query, True):
        return False
    return bool(_FOLLOWUP_RE.search(q) or _CATALOG_CTX_RE.search(q))


_SALES_SENT_RE = re.compile(
    r"giá dự kiến|vnđ|(?<!\w)vnd(?!\w)|màn đặt lịch|giờ còn trống|gói khám|khám sức khỏe tổng quát|khám bệnh ban đầu"
    r"|xét nghiệm máu tổng quát|\d[\d.,]*\s*(?:đ|đồng)(?!\w)", re.I)
_STOCK_CLAIM_RE = re.compile(
    r"(?:phòng khám|chúng tôi|bên tôi)[^.!?\n]{0,40}(?<!\w)(?:có|cung cấp|bán|sẵn)(?!\w)[^.!?\n]{0,60}"
    r"(?:thuốc|paracetamol|ibuprofen|dược|viên)", re.I)


def _drop_sentences(text: str, pattern) -> str:
    """Bỏ các CÂU khớp pattern (giữ nguyên xuống dòng); nếu bỏ hết thì trả lại văn bản gốc."""
    out_lines = []
    for line in text.split("\n"):
        parts = re.split(r"(?<=[.!?])\s+", line)
        kept = [x for x in parts if not pattern.search(x)]
        out_lines.append(" ".join(kept))
    out = re.sub(r"\n{3,}", "\n\n", "\n".join(out_lines)).strip()
    return out if out else text


def strip_unrequested_sales(answer: str) -> str:
    """Câu hỏi KHÔNG hỏi về gói/dịch vụ/giá: gỡ các câu mời gói/báo giá/"mở màn đặt lịch" do LLM tự thêm (hậu kiểm xác định)."""
    return _drop_sentences(answer, _SALES_SENT_RE)


def strip_unfounded_stock_claims(answer: str) -> str:
    """Gỡ câu khẳng định "phòng khám có (bán/cung cấp) thuốc…": không có dữ liệu thuốc của phòng khám nên không được khẳng định."""
    return _drop_sentences(answer, _STOCK_CLAIM_RE)


def get_follow_up_questions(query: str) -> str:
    """Get relevant follow-up questions based on symptom category"""
    if not FOLLOW_UP_QUESTIONS:
        return ""
    
    query_lower = query.lower()
    categories = FOLLOW_UP_QUESTIONS.get("symptom_categories", {})
    
    # Find matching category
    for category, data in categories.items():
        if category == "general":
            continue
        keywords = data.get("keywords", [])
        if any(kw in query_lower for kw in keywords):
            follow_ups = data.get("follow_ups", [])
            if follow_ups:
                # Pick 2-3 most relevant questions
                selected = follow_ups[:3]
                return "\n\nĐể tư vấn chính xác hơn, bạn có thể cho tôi biết thêm:\n" + "\n".join(f"- {q}" for q in selected)
    
    # Fallback to general questions
    general = categories.get("general", {}).get("follow_ups", [])
    if general:
        return "\n\n" + general[0]
    
    return ""

def get_ending_action(has_doctors: bool, has_sources: bool) -> str:
    """Get actionable ending based on context"""
    if not FOLLOW_UP_QUESTIONS:
        return ""
    
    endings = FOLLOW_UP_QUESTIONS.get("ending_actions", [])
    if not endings:
        return ""
    
    if has_doctors:
        return "\n\n" + endings[1]  # "chọn bác sĩ bên phải"
    elif has_sources:
        return "\n\n" + endings[2]  # "xem tài liệu tham khảo"
    else:
        return "\n\n" + endings[0]  # "mô tả thêm"

_SMALL_TALK = (
    "xin chào", "chào", "chào bạn", "chào bác sĩ", "hello", "hi", "alo", "cảm ơn", "cám ơn", "cảm ơn bạn",
    "thank", "thanks", "thank you", "ok", "oke", "okay", "vâng", "dạ", "được rồi", "tạm biệt", "bye",
)
_SMALL_TALK_TAIL = {"ạ", "nhé", "nha", "nhe", "bạn", "bác", "sĩ", "nhiều", "lắm", "em", "anh", "chị", "shop", "ad"}


def is_small_talk(query: str) -> bool:
    """Câu chào hỏi/cảm ơn ngắn: không phải câu hỏi y khoa nên không cần căn cứ tài liệu."""
    words = re.sub(r"[^\w\s]", " ", (query or "").lower()).split()
    # Bỏ từ đệm/xưng hô ở cuối ("ạ", "nhé", "bác sĩ"...). Còn lại phải TRÙNG KHỚP một câu chào/cảm ơn, để câu như
    # "chào bác sĩ tôi bị đau ngực" vẫn được coi là câu hỏi y khoa.
    while words and words[-1] in _SMALL_TALK_TAIL:
        words.pop()
    if len(words) > 1 and words[0] in ("xin", "rất"):  # "xin cảm ơn", "rất cảm ơn"
        words = words[1:]
    return bool(words) and " ".join(words) in _SMALL_TALK


# Dấu hiệu câu có phần HỎI/MÔ TẢ Y KHOA (CHATBOT-RETRIEVAL-FIX-1B/1C). Chỉ dùng để quyết định có báo "chưa tìm thấy căn cứ"
# hay không; so khớp cụm từ trọn từ (ranh giới từ) trên câu chữ thường. Bốn nhóm:
#
# 1) GIẢI THÍCH: câu hỏi ý nghĩa/nguyên nhân/xử trí → luôn là câu y khoa, kể cả kèm xin đặt lịch hay hỏi giá.
_EXPLAIN_MARKERS = (
    "nghĩa là", "có nghĩa", "ý nghĩa", "có sao không", "có nguy hiểm", "nguy hiểm không", "tại sao", "vì sao", "do đâu",
    "nguyên nhân", "triệu chứng", "dấu hiệu", "biểu hiện", "biến chứng", "uống gì", "ăn gì", "kiêng", "cao không",
    "thấp không", "bao nhiêu là cao", "bao nhiêu là thấp", "bao nhiêu là bình thường", "nên làm gì", "phải làm sao",
    "làm thế nào để hết", "có tự khỏi", "có lây",
)
# 2) TRIỆU CHỨNG: tên triệu chứng. Là câu y khoa khi người bệnh mô tả mình đang gặp (nhóm 3, hoặc đứng riêng không có giá),
#    nhưng KHÔNG khi câu chỉ hỏi giá một dịch vụ khám có tên triệu chứng ("Khám đau lưng giá bao nhiêu?").
_SYMPTOM_MARKERS = (
    "đau", "nhức", "mỏi", "mệt", "tê", "tê bì", "sốt", "ho", "sổ mũi", "nghẹt mũi", "ngạt mũi", "khó thở", "thở gấp",
    "thở khò khè", "tức ngực", "nặng ngực", "hồi hộp", "đánh trống ngực", "tim đập", "chóng mặt", "hoa mắt", "choáng",
    "ngất", "buồn nôn", "nôn", "tiêu chảy", "táo bón", "đầy bụng", "đầy hơi", "ợ chua", "ợ hơi", "ợ nóng", "ngứa",
    "nổi mẩn", "mẩn đỏ", "phát ban", "sưng", "phù chân", "phù nề", "chảy máu", "ra máu", "mất ngủ", "khó ngủ", "sụt cân",
    "sút cân", "chán ăn", "ăn không ngon", "khát", "khát nước", "khô miệng", "tiểu nhiều", "đi tiểu", "tiểu đêm",
    "đái nhiều", "đổ mồ hôi", "ra mồ hôi", "rụng tóc", "vàng da", "khó nuốt", "khàn tiếng", "ù tai", "mờ mắt", "run tay",
    "co giật", "dị ứng", "vết thương", "bỏng", "gãy", "kéo dài", "không khỏi", "tái phát",
)
# 4) YẾU: chủ đề/tên xét nghiệm/bệnh — chỉ tính là câu y khoa khi KHÔNG nằm trong ngữ cảnh danh mục/giá/gói/đặt lịch
#    (ví dụ "Gói khám có đo huyết áp và đường huyết không, giá thế nào?" là câu hỏi gói).
_WEAK_MARKERS = (
    "là gì", "là bệnh gì", "kết quả", "chỉ số", "bình thường", "huyết áp", "đường huyết", "tiểu đường", "đái tháo đường",
    "hba1c", "cholesterol", "mỡ máu", "nhịp tim", "điện tim", "cúm", "viêm", "nhiễm", "lây", "vắc xin", "vaccine", "tiêm",
    "mang thai", "có thai", "thuốc", "liều", "điều trị", "chữa", "chẩn đoán", "phòng ngừa", "phòng bệnh",
)
# Dấu hiệu câu HỎI DANH MỤC / ĐẶT LỊCH (bác sĩ, dịch vụ, gói, giá dịch vụ, giờ trống).
_BOOKING_MARKERS = (
    "đặt lịch", "đặt khám", "đặt hẹn", "hẹn khám", "lịch khám", "giờ khám", "giờ trống", "còn trống", "còn chỗ",
    "gặp bác sĩ", "bác sĩ nào", "giới thiệu bác sĩ", "gợi ý bác sĩ", "muốn khám", "đi khám", "gói khám", "dịch vụ",
    "bảng giá", "giá khám", "phí khám", "có những gói", "nhận khám", "nhận đặt", "lịch làm việc",
)
# Từ về giá/gói: nhận ra NGỮ CẢNH danh mục (làm yếu nhóm 4), không tự biến câu thành "đặt lịch".
_CATALOG_CONTEXT_MARKERS = (
    "giá", "chi phí", "bao nhiêu tiền", "phí", "gói", "bảng giá", "bao gồm", "gồm những", "gồm có", "có những", "hạng mục",
)
# Chỉ riêng GIÁ (dùng để nhận câu "hỏi giá dịch vụ khám", miễn trừ nhóm 2).
_PRICE_MARKERS = ("giá", "chi phí", "bao nhiêu tiền", "phí", "bảng giá", "mức giá", "tốn bao nhiêu", "mất bao nhiêu tiền")
_SERVICE_NOUNS = ("khám", "xét nghiệm", "siêu âm", "chụp", "nội soi", "tầm soát", "dịch vụ", "gói", "check up", "x-quang")
_SUBJECT = r"(?:tôi|mình|em|con|bé|cháu|mẹ|bố|ba|ông|bà|chồng|vợ|anh|chị)"
_SUBJ = _SUBJECT + r"(?:\s+(?:tôi|mình|em))?"
_VITAL = r"(?:huyết áp|đường huyết|mỡ máu|cholesterol|nhịp tim|cân nặng)"
# trạng từ người bệnh hay dùng khi tả tình trạng: "tôi hay/thường xuyên/dạo này/đang ... <triệu chứng>"
_ADV = r"(?:(?:hay|thường xuyên|thường|luôn luôn|luôn|hay bị|thỉnh thoảng|đang|vừa|mới|hơi|rất|cảm thấy|thấy|bị|dạo này|gần đây)\s+)"
# động từ/ý định đặt lịch: "tôi hay muốn…", "mình thường đi khám…" KHÔNG phải mô tả triệu chứng
_NOT_STATE = (r"(?:muốn|cần|định|hỏi|đi|xem|đặt|tìm|mua|làm|được|phải|nên|có|là|đến|ghé|tới|dùng|nhờ|gọi|liên hệ|đăng ký|"
              r"tham khảo|khám|lấy|biết|chọn|so sánh)")


def _marker_re(markers):
    return re.compile(r"(?<!\w)(?:" + "|".join(re.escape(m) for m in sorted(markers, key=len, reverse=True)) + r")(?!\w)")


_EXPLAIN_RE = _marker_re(_EXPLAIN_MARKERS)
_SYMPTOM_RE = _marker_re(_SYMPTOM_MARKERS)
_WEAK_RE = _marker_re(_WEAK_MARKERS)
# "bác sĩ nào", "bác sĩ tim mạch nào", "bác sĩ nhi khoa nào đang khám"...: hỏi danh sách bác sĩ
_BOOKING_RE = re.compile(_marker_re(_BOOKING_MARKERS).pattern + r"|(?<!\w)bác sĩ(?:\s+\w+){0,4}\s+nào(?!\w)")
_CATALOG_CTX_RE = _marker_re(_CATALOG_CONTEXT_MARKERS)
_PRICE_RE = _marker_re(_PRICE_MARKERS)
_SERVICE_NOUN_RE = _marker_re(_SERVICE_NOUNS)
_SYMP_ALT = "|".join(re.escape(m) for m in sorted(_SYMPTOM_MARKERS, key=len, reverse=True))
# 3) NGƯỜI BỆNH TỰ MÔ TẢ (luôn là câu y khoa, kể cả khi có giá/gói/đặt lịch):
#    - "tôi/con tôi/mẹ tôi (hay) bị …", "huyết áp (của tôi) cao/tăng/bất thường"
#    - "<chủ ngữ> (trạng từ)* <triệu chứng>": "tôi hay khát nước", "bố tôi đang chóng mặt", "em đau lưng"
#    - "bị (trạng từ)* <triệu chứng>", "hay/thường <triệu chứng>"
#    - thói quen/tình trạng tả chung: "tôi hay quên", "mình thường xuyên cáu gắt" (loại trừ ý định đặt lịch qua _NOT_STATE)
_STATE_RE = re.compile(
    r"(?<!\w)" + _SUBJ + r"\s+(?:hay\s+|thường\s+|đang\s+|mới\s+|vừa\s+)?bị(?!\w)"
    r"|(?<!\w)" + _VITAL + r"(?:\s+của)?(?:\s+" + _SUBJECT + r")?\s+(?:hay\s+|đang\s+|hơi\s+|rất\s+)?"
    r"(?:cao|thấp|tăng|giảm|không ổn định|bất thường|dao động)(?!\w)"
    r"|(?<!\w)" + _VITAL + r"\s+của\s+" + _SUBJECT + r"(?!\w)"
    r"|(?<!\w)" + _SUBJ + r"\s+" + _ADV + r"*(?:" + _SYMP_ALT + r")(?!\w)"
    r"|(?<!\w)bị\s+" + _ADV + r"*(?:" + _SYMP_ALT + r")(?!\w)"
    r"|(?<!\w)(?:hay|thường xuyên|thường)\s+(?:" + _SYMP_ALT + r")(?!\w)"
    r"|(?<!\w)" + _SUBJ + r"\s+(?:hay|thường xuyên|thường|luôn luôn|luôn|dạo này hay|gần đây hay)\s+(?!" + _NOT_STATE + r"(?!\w))\w+"
)


def _norm(query: str) -> str:
    return " ".join((query or "").lower().split())


def is_price_question_about_service(query: str) -> bool:
    """Câu hỏi GIÁ một dịch vụ/gói khám ("Khám đau lưng giá bao nhiêu?", "Chi phí khám ho kéo dài?")."""
    q = _norm(query)
    return bool(_PRICE_RE.search(q) and _SERVICE_NOUN_RE.search(q))


def has_medical_question(query: str, catalog_context: bool = False) -> bool:
    """Câu có phần hỏi/mô tả y khoa không (kể cả khi kèm ý đặt lịch).

    - Giải thích (nhóm 1) và người bệnh tự mô tả (nhóm 3) → luôn đúng, dù có đặt lịch/giá/gói.
    - Từ triệu chứng đứng riêng (nhóm 2) → đúng, TRỪ khi câu chỉ hỏi giá dịch vụ khám ("Khám đau lưng giá bao nhiêu?").
    - Tên xét nghiệm/bệnh (nhóm 4) → chỉ đúng khi câu KHÔNG ở ngữ cảnh danh mục/giá/gói/đặt lịch.
    Giới hạn đã biết: nhận diện theo từ khóa nên có thể sót cách diễn đạt lạ; câu vừa hỏi giá vừa nêu triệu chứng theo kiểu
    không có chủ ngữ ("khám đau lưng, nhức mỏi lâu ngày giá bao nhiêu") bị coi là hỏi giá.
    """
    q = _norm(query)
    if _EXPLAIN_RE.search(q) or _STATE_RE.search(q):
        return True
    if _SYMPTOM_RE.search(q):
        return not is_price_question_about_service(query)
    return (not catalog_context) and bool(_WEAK_RE.search(q))


def is_booking_or_catalog_request(query: str, is_service_only_request: bool, booking_intent: bool) -> bool:
    """Câu xin đặt lịch / hỏi danh mục bác sĩ, dịch vụ, gói, giá dịch vụ, giờ trống."""
    return bool(is_service_only_request or booking_intent or _BOOKING_RE.search(_norm(query)))


def evidence_expected_for(query: str, is_service_only_request: bool, booking_intent: bool) -> bool:
    """Câu hỏi có cần căn cứ y khoa không (CHATBOT-RETRIEVAL-FIX-1 / 1B / 1C).

    Chỉ KHÔNG cần căn cứ khi: câu chào hỏi/cảm ơn, hoặc câu THUẦN hỏi danh mục/giá/đặt lịch không có phần hỏi/mô tả y khoa.
    Có phần y khoa (mô tả triệu chứng, hỏi ý nghĩa kết quả...) thì vẫn cần căn cứ, dù kèm ý đặt lịch. Việc hệ thống gợi ý
    bác sĩ/dịch vụ hay cờ "cần đặt lịch gấp" chỉ là phần thêm sau câu trả lời, KHÔNG dùng làm tín hiệu "không cần căn cứ".
    Câu chỉ hỏi giá/nội dung gói, dù nhắc tên xét nghiệm hay tên triệu chứng trong tên dịch vụ, KHÔNG bị coi là câu y khoa.
    """
    if is_small_talk(query):
        return False
    q = _norm(query)
    # giá/gói/bao gồm + tên dịch vụ (khám, xét nghiệm, siêu âm...) = hỏi danh mục dù không có chữ "đặt lịch"
    priced_service = bool(_CATALOG_CTX_RE.search(q) and _SERVICE_NOUN_RE.search(q))
    booking = is_booking_or_catalog_request(query, is_service_only_request, booking_intent) or priced_service
    catalog_context = booking or bool(_CATALOG_CTX_RE.search(q))
    if has_medical_question(query, catalog_context):
        return True
    return not booking


def check_needs_appointment(query: str) -> bool:
    """Check if needs appointment"""
    urgent_keywords = [
        "đau nhiều", "đau dữ dội", "sốt cao", "khó thở", "chảy máu",
        "cấp cứu", "nguy hiểm", "trầm trọng", "nặng", "khẩn"
    ]
    return any(kw in query.lower() for kw in urgent_keywords)

# ============================================
# API Endpoints
# ============================================
@app.get("/")
async def root():
    return {
        "message": "RAG-Gemini Medical Chatbot API",
        "version": "1.0",
        "status": "ready" if vector_db and ai_model else "error",
        "indexed_chunks": vector_db.index.ntotal if vector_db else 0,
        "index_path": str(VECTOR_DB_PATH),
        "embedding": (vector_db.manifest or {}).get("embedding") if vector_db else None,
        "min_score": RAG_MIN_SCORE,
        "llm": ({"provider": getattr(ai_model, "name", type(ai_model).__name__),
                 "model": getattr(ai_model, "model_name", None) or getattr(ai_model, "deployment", None)}
                if ai_model else None),
        "retrieval_mode": RETRIEVAL_MODE,
        "rrf": {"candidates": RRF_CANDIDATES, "k": RRF_K} if RETRIEVAL_MODE == "hybrid" else None,
        "errors": INIT_ERRORS,
    }

@app.post("/api/chat")
async def chat(request: ChatRequest):
    """
    Main chat endpoint with optional streaming
    - stream=false (default): Return full JSON response
    - stream=true: Return Server-Sent Events stream
    
    Tự động lưu lịch sử trò chuyện vào backend Java nếu có user_id
    Token từ frontend sẽ được forward đến Java backend
    """
    
    if not vector_db or not ai_model:
        raise HTTPException(status_code=500, detail=f"System not initialized: {INIT_ERRORS or 'unknown'}")
    
    query = request.message
    conversation_id = request.conversation_id
    user_id = request.user_id
    token = request.token
    is_first_message = conversation_id is None
    
    print(f"\n{'='*70}")
    print(f"💬 Query: {len(query)} ký tự (nội dung không ghi log)")
    if conversation_id:
        print(f"📝 Conversation ID: {conversation_id}")
    else:
        print(f"📝 First message - will create new conversation")
    if user_id:
        print(f"👤 User ID: {user_id}")
    else:
        print(f"⚠️  WARNING: No user_id provided - chat history will NOT be saved!")
        print(f"   Please include 'user_id' in request to save conversation history")
    # Không in bất kỳ phần nào của JWT (chỉ báo có token và độ dài)
    print(f"🔑 Token: {'có' if token else 'không có'}" + (f" (độ dài {len(token)})" if token else ""))
    print(f"{'='*70}")
    
    # Lưu tin nhắn của người dùng vào backend
    user_message_result = None
    if user_id:
        print("💾 Saving user message to backend...")
        user_message_result = save_message_to_backend(conversation_id, user_id, query, token)
        print(f"   📥 User message result: {_summarize_java_result(user_message_result)}")
        
        # Nếu là tin nhắn đầu tiên, lấy conversationId mới từ response
        if user_message_result and is_first_message:
            conversation_id = user_message_result.get("conversationId")
            print(f"✨ New conversation created with ID: {conversation_id}")
        elif not user_message_result:
            print(f"⚠️  WARNING: Failed to save user message - user_message_result is None!")
        elif not is_first_message:
            print(f"   ℹ️  Continuing conversation {conversation_id}")
    
    # Build conversation context from history
    conversation_context = ""
    if request.conversation_history:
        print(f"💭 Processing {len(request.conversation_history)} previous messages...")
        # Lấy 7 messages gần nhất để giữ context đầy đủ cho medical conversations
        recent_history = request.conversation_history[-7:]
        for msg in recent_history:
            role = "Bệnh nhân" if msg.role == "user" else "Trợ lý"
            conversation_context += f"{role}: {msg.content}\n"
        conversation_context += "\n"
    
    # Step 1: Search relevant chunks
    print("🔍 Searching vector database...")
    search_results = vector_db.search(query, top_k=TOP_K)
    # Chỉ khi đạt ngưỡng mới có căn cứ; không đạt → báo thiếu căn cứ (không đưa tài liệu cho LLM). Xem select_evidence.
    evidence_results = select_evidence(search_results, RAG_MIN_SCORE)
    grounded = bool(evidence_results)

    # Step 2: Build context — mỗi đoạn gắn mã nguồn [S1], [S2]... để LLM trích dẫn và để kiểm lại sau
    context_parts = []
    sources = []

    for n, result in enumerate(evidence_results, 1):
        meta = result["metadata"]
        sid = f"S{n}"
        pdf_filename = meta.get("pdf_filename") or get_pdf_filename(meta["pdf_name"])
        context_parts.append(f"[{sid}] {meta['pdf_name']} – trang {meta['page']}\n{result['chunk']}")
        sources.append(Source(
            id=sid,
            document_name=meta["pdf_name"],
            page=meta["page"],
            content=result["chunk"][:150] + "...",
            pdf_filename=pdf_filename,
            score=round(result["score"], 4),
        ))

    context = "\n\n".join(context_parts)
    print(f"📚 Found {len(sources)} relevant sources (grounded={grounded}, min_score={RAG_MIN_SCORE})")
    
    # Step 3: Analyze for service recommendations FIRST
    print("🏥 Analyzing for service recommendations...")
    recommended_services, is_service_only_request = analyze_for_service_recommendation(query, request.conversation_history)
    
    if recommended_services:
        print(f"   ✅ Found {len(recommended_services)} recommended services:")
        for svc in recommended_services:
            print(f"      - {svc.service_type} [ID: {svc.service_id}]")
    else:
        print(f"   ⚠️  No services recommended for this query")
    
    # Step 4: Analyze symptoms for doctors (ONLY if NOT asking for service exclusively)
    recommended_doctors = []
    global _current_booking_intent
    _current_booking_intent = False  # không mang ý định đặt lịch của câu trước sang câu này
    if not is_service_only_request:
        print("👨‍⚕️ Analyzing symptoms for doctor recommendations...")
        recommended_doctors = analyze_symptoms_for_doctors(query, request.conversation_history)
        
        if recommended_doctors:
            print(f"   ✅ Found {len(recommended_doctors)} recommended doctors:")
            for doc in recommended_doctors:
                print(f"      - [ID: {doc.doctor_id}]")
        else:
            print(f"   ⚠️  No doctors recommended for this query")
    else:
        print("   ⚠️  Skipping doctor recommendation (user asking for service only)")
    
    needs_appointment = check_needs_appointment(query)
    booking_intent = bool(_current_booking_intent) if not is_service_only_request else False
    # Gợi ý bác sĩ/dịch vụ và cờ cần đặt lịch gấp KHÔNG làm mất cảnh báo thiếu căn cứ cho phần hỏi y khoa
    evidence_expected = evidence_expected_for(query, is_service_only_request, booking_intent)
    
    # Step 4: Generate answer with Gemini (including doctor info if available)
    print("🤖 Generating answer with Gemini...")
    
    # Check if this is the first message in conversation
    is_first_message = len(request.conversation_history) == 0
    
    greeting_instruction = ""
    if is_first_message:
        greeting_instruction = f" Đây là câu hỏi đầu tiên, hãy chào hỏi thân thiện (ví dụ: 'Chào bạn! Tôi là trợ lý y tế AI của {CLINIC_NAME}. Tôi có thể giúp gì cho bạn?')\n"
    else:
        greeting_instruction = "- Đây KHÔNG phải câu hỏi đầu tiên, ĐỪNG chào lại nữa. Trả lời trực tiếp và tự nhiên như đang tiếp tục cuộc trò chuyện.\n"
    
    # Build doctor recommendation text if available
    doctor_info = ""
    booking_intent_instruction = ""
    
    if recommended_doctors:
        doctor_info = "\n\nCÁC BÁC SĨ GỢI Ý:\n"
        for doc in recommended_doctors:
            doctor_info += f"- {doc.position or doc.doctor_name} (Chuyên khoa {doc.specialty})"
            if doc.examination_fee:
                doctor_info += f" - Phí khám: {doc.examination_fee:,} VNĐ"
            doctor_info += f"\n  → {doc.reason}\n"
        
        # Customize instruction based on booking intent
        if _current_booking_intent:
            booking_intent_instruction = "\n⚠️ QUAN TRỌNG: User muốn ĐẶT LỊCH KHÁM. Hãy:\n- Trả lời NGẮN GỌN, tổng hợp từ các triệu chứng của bệnh nhân (nếu có) (2-3 câu)\n- Giới thiệu bác sĩ NGAY.\n- Kết thúc bằng: 'Bạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'\n"
        else:
            doctor_info += "\nHãy NHẮC ĐẾN các bác sĩ này trong câu trả lời một cách tự nhiên.\n"
    
    # Build recommended services text if available
    recommended_services_info = ""
    if recommended_services:
        recommended_services_info = "\n\nDỊCH VỤ GỢI Ý:\n"
        for svc in recommended_services:
            recommended_services_info += f"- {svc.service_name} ({svc.kind_label or 'Dịch vụ'})"
            if svc.price:
                recommended_services_info += f" - Giá dự kiến: {svc.price:,} VNĐ"
            if svc.promo_text:
                recommended_services_info += f"\n  Ưu đãi: {svc.promo_text}"
            if svc.description:
                recommended_services_info += f"\n  Mô tả: {svc.description}"
            recommended_services_info += f"\n  → {svc.reason}\n"
        recommended_services_info += "\nHãy NHẮC ĐẾN các dịch vụ này trong câu trả lời một cách tự nhiên.\n"
        
        # If services are recommended, also add booking instruction
        if not booking_intent_instruction:
            booking_intent_instruction = (
                "\n⚠️ User quan tâm đến dịch vụ. Hãy giới thiệu dịch vụ (giá là giá dự kiến) và hướng dẫn: "
                "'Bạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt nhé!'. "
                "KHÔNG nói là đã đặt lịch hay đã giữ chỗ.\n")

    # Build service/package info if available
    service_info = ""
    # CHATBOT-INTENT-1: chỉ đưa danh mục dịch vụ/giá vào prompt khi câu hỏi liên quan dịch vụ/gói/giá/đặt lịch
    catalog_allowed = bool(recommended_services) or is_booking_or_catalog_request(query, is_service_only_request, booking_intent)
    if SERVICE_CACHE and catalog_allowed:
        service_info = "\n\nDỊCH VỤ & GÓI KHÁM CÓ SẴN:\n"
        
        # Nhóm theo loại mục: gói khám (có phiên bản gói) / dịch vụ khám / xét nghiệm — CHỈ mục đang nhận đặt
        # (trước đây mọi DICH_VU bị gọi là "Gói khám sức khỏe", sai với "Khám bệnh ban đầu", "Khám tư vấn dinh dưỡng")
        services_by_type = {}
        for svc in SERVICE_CACHE:
            services_by_type.setdefault(svc.get('kind', KIND_SERVICE), []).append(svc)

        for svc_type, services in services_by_type.items():
            if svc_type in KIND_LABELS:
                service_info += f"\n[{KIND_LABELS[svc_type]} — đang nhận đặt trực tuyến]:\n"
                for svc in services[:5]:  # Limit 5 per type to avoid too long
                    price = f"{svc.get('price', 0):,.0f}" if svc.get('price') else "Liên hệ"
                    service_info += f"- {svc.get('name')}: giá dự kiến {price} VNĐ" if svc.get('price') else f"- {svc.get('name')}: giá {price}"
                    if svc.get('promo_text'):
                        service_info += f" [Ưu đãi: {svc.get('promo_text')}]"
                    if svc.get('description'):
                        service_info += f" ({svc.get('description')[:50]}...)"
                    service_info += "\n"
    
    # Get follow-up questions and ending action
    follow_ups = get_follow_up_questions(query) if not recommended_doctors else ""
    ending_action = get_ending_action(bool(recommended_doctors), bool(sources))
    
    guidance = ""
    if follow_ups:
        guidance += follow_ups
    if ending_action:
        guidance += ending_action
    
    if grounded:
        evidence_block = ("THÔNG TIN Y HỌC (mỗi đoạn có mã nguồn [S1], [S2]... đứng đầu đoạn):\n" + context)
        citation_rules = (
            "- Mọi thông tin y học lấy từ đoạn nào thì ghi mã nguồn của đoạn đó ngay sau ý, ví dụ [S1] hoặc [S1][S3]. "
            "CHỈ dùng các mã có trong danh sách trên, KHÔNG tự tạo mã khác, KHÔNG ghi mã cho ý không lấy từ tài liệu\n"
        )
    else:
        evidence_block = ("THÔNG TIN Y HỌC:\n(Không tìm thấy đoạn tài liệu nào đủ liên quan trong kho tài liệu y khoa của phòng khám.)")
        citation_rules = (
            "- KHO TÀI LIỆU KHÔNG CÓ CĂN CỨ cho câu hỏi này. Nếu là câu hỏi về y khoa: nói rõ ngay đầu câu là chưa tìm thấy "
            "thông tin trong tài liệu tham khảo của phòng khám, KHÔNG đưa ra khẳng định y khoa cụ thể (chẩn đoán, liều thuốc, số liệu), "
            "KHÔNG ghi mã nguồn, và khuyên bệnh nhân hỏi bác sĩ. Nếu là câu hỏi về bác sĩ, dịch vụ, gói khám hay đặt lịch: "
            "trả lời theo các danh sách bên dưới. Câu hỏi ngoài lĩnh vực phòng khám: nói nhẹ nhàng đây không phải phạm vi hỗ trợ\n"
        )

    sales_rule = "" if catalog_allowed else (
        "- Câu hỏi này KHÔNG hỏi về gói khám/dịch vụ/giá/đặt lịch: CHỈ trả lời nội dung y khoa hoặc thông tin được hỏi. "
        "TUYỆT ĐỐI KHÔNG giới thiệu gói khám, dịch vụ, xét nghiệm, báo giá hay mời đặt lịch (trừ danh sách bác sĩ gợi ý ở trên nếu có)\n")
    general_rules = (
        "- KHÔNG khẳng định phòng khám có sẵn/bán thuốc, vật tư hay dịch vụ nào nếu không có trong danh sách ở trên. "
        "Câu hỏi về thuốc: chỉ nêu thông tin chung theo tài liệu, nhắc không tự dùng thuốc khi chưa rõ nguyên nhân và nên hỏi bác sĩ/dược sĩ\n")

    prompt = f"""Bạn là trợ lý y tế AI của {CLINIC_NAME}. Dựa vào thông tin y học được cung cấp và lịch sử hội thoại, hãy trả lời câu hỏi của bệnh nhân một cách chuyên nghiệp, dễ hiểu.

LỊCH SỬ HỘI THOẠI:
{conversation_context}

{evidence_block}{doctor_info}{recommended_services_info}{service_info}{booking_intent_instruction}

CÂU HỎI HIỆN TẠI: {query}
{guidance}

YÊU CẦU:
{greeting_instruction}- Trả lời ngắn gọn, dễ hiểu, TỰ NHIÊN như bác sĩ đang tư vấn trực tiếp
- Dựa vào thông tin được cung cấp và lịch sử hội thoại
{citation_rules}{sales_rule}{general_rules}- Nếu câu hỏi liên quan đến cuộc hội thoại trước, hãy tham chiếu đến nó một cách tự nhiên
- Nếu có danh sách bác sĩ gợi ý, hãy giới thiệu họ trong câu trả lời (ví dụ: "Tôi gợi ý bạn gặp PGS. Phạm Tiến hoặc BSCKI. TRAN THI K...")
- Nếu có dịch vụ gợi ý, hãy giới thiệu chúng một cách tự nhiên
- Khi nêu giá dịch vụ/gói khám, luôn gọi là "giá dự kiến" (giá chính thức hiển thị ở màn đặt lịch). KHÔNG dùng các từ "ưu đãi", "khuyến mãi", "giảm giá", "rẻ", "đặc biệt" để nói về giá hay gói, TRỪ khi dữ liệu dịch vụ ở trên có dòng "Ưu đãi:" cho đúng dịch vụ đó
- Nếu có câu hỏi gợi mở được đề xuất, hãy đặt chúng một cách TỰ NHIÊN trong câu trả lời, không liệt kê dưới dạng danh sách
- Nếu có hành động tiếp theo được gợi ý, hãy kết thúc bằng lời khuyên rõ ràng và thân thiện
- Nếu không chắc chắn, khuyên bệnh nhân gặp bác sĩ
- Sử dụng tiếng Việt thân thiện, gần gũi
- TRÁNH lặp lại cụm từ "Chào bạn" ở mỗi câu trả lời

QUAN TRỌNG - Khi nào khuyên gặp bác sĩ:
- CHỈ khuyên gặp bác sĩ khi: User hỏi "có nên gặp bác sĩ không?" HOẶC triệu chứng nghiêm trọng (sốt cao kéo dài, đau dữ dội, chảy máu...)
- KHÔNG tự động khuyên gặp bác sĩ cho mọi câu hỏi
- Nếu user chỉ hỏi thông tin → Chỉ trả lời thông tin, KHÔNG nhắc đến bác sĩ
- Nếu user yêu cầu gặp bác sĩ, hoặc có ý định khám → Giới thiệu bác sĩ trong danh sách gợi ý

TRẢ LỜI:"""

    llm_failed = False
    try:
        answer = ai_model.generate(prompt, request.conversation_history) # trả về dưới dạng text
    except Exception as e:
        print(f"❌ AI error: {_safe_err(e)}")
        answer = "Xin lỗi, tôi gặp sự cố khi xử lý câu hỏi. Vui lòng thử lại sau."
        llm_failed = True

    # Kiểm mã nguồn LLM trả về: gỡ mã không có trong các đoạn đã cấp.
    # CHATBOT-RETRIEVAL-FIX-1: tách hai loại — `sources` CHỈ gồm nguồn được trích trong câu trả lời (cited=True);
    # `retrieved` là đoạn tìm thấy đạt ngưỡng nhưng KHÔNG được trích (cited=False, tối đa 3). LLM lỗi hoặc không trích mã
    # nào → sources rỗng, các đoạn tìm thấy chỉ nằm ở retrieved. Thiếu căn cứ → cả hai rỗng.
    cited_ids = []
    if llm_failed:
        invalid_citations = []  # chưa có câu trả lời để đối chiếu
    else:
        answer, cited_ids, invalid_citations = process_citations(answer, [s.id for s in sources], grounded)
        answer = enforce_price_wording(answer, recommended_services)
        if not catalog_allowed:
            answer = strip_unrequested_sales(answer)
        answer = strip_unfounded_stock_claims(answer)
        if invalid_citations:
            print(f"⚠️  Mã nguồn không hợp lệ bị gỡ: {invalid_citations}")
    for s in sources:
        s.cited = s.id in cited_ids
    sources_out = [next(s for s in sources if s.id == c) for c in cited_ids]
    retrieved_out = [s for s in sources if not s.cited][:3]

    # Lưu câu trả lời của AI vào backend (nếu có conversationId)
    ai_message_result = None
    should_update_name = False
    
    print(f"🤖 Preparing to save AI response...")
    print(f"   📍 Current conversation_id: {conversation_id}")
    print(f"   📏 Response length: {len(answer)} chars")
    
    if conversation_id:
        print("💾 Saving AI response to backend...")
        ai_message_result = save_message_to_backend(conversation_id, None, answer, token)  # senderId=None cho AI
        print(f"   📥 AI message result: {_summarize_java_result(ai_message_result)}")
        
        # Kiểm tra xem có cần update tên conversation không
        if user_message_result and user_message_result.get("createNewAIConversation", False):
            should_update_name = True
            print("🏷️  New conversation - will update name after response")
    else:
        print(f"⚠️  WARNING: Cannot save AI response - conversation_id is None!")
        print(f"   💡 This might happen if:")
        print(f"      - User message failed to save")
        print(f"      - Java backend didn't return conversationId")
        print(f"      - user_id was not provided")
    
    # Step 5: Fetch available slots if doctors were recommended
    # (If AI recommended doctors, user likely wants to book → always fetch slots)
    if recommended_doctors:
        print("📅 Fetching available appointment slots for doctors...")
        for doctor in recommended_doctors:
            if doctor.doctor_id:
                slots = get_doctor_available_slots(doctor.doctor_id, limit=21)  # Max 7 days × 3 shifts
                doctor.available_slots = slots
                if slots:
                    print(f"   ✅ Found {len(slots)} slots for doctor {doctor.doctor_id}")
                else:
                    print(f"   ⚠️  No slots available for doctor {doctor.doctor_id}")
    
    # Step 5.5: Fetch available slots for recommended services
    if recommended_services:
        print("📅 Fetching available appointment slots for services...")
        for service in recommended_services:
            if service.service_id:
                slots, status = get_service_available_slots(service.service_id, limit_days=7)
                service.available_slots = slots
                service.slots_status = status
                if slots:
                    print(f"   ✅ Found {len(slots)} days with slots for service {service.service_id}")
                else:
                    print(f"   ⚠️  No slots available for service {service.service_id}")
    
    # Step 6: Generate conversation name và update (nếu là tin nhắn đầu tiên)
    conversation_name = None
    if should_update_name and conversation_id:
        conversation_name = generate_conversation_name(query, answer)
        print(f"🏷️  Updating conversation name ({len(conversation_name)} ký tự)")
        update_conversation_name(conversation_id, conversation_name, token)
    
    print(f"✅ Response generated")
    print(f"{'='*70}\n") # 70 là độ rộng của dòng phân cách
    
    return ChatResponse(
        response=answer,
        sources=sources_out,  # CHỈ nguồn được trích trong câu trả lời; rỗng khi không trích/LLM lỗi/thiếu căn cứ
        retrieved=retrieved_out,  # đoạn tìm thấy nhưng không được trích (web hiện nhãn "Tài liệu liên quan")
        needs_appointment=needs_appointment or bool(recommended_doctors) or bool(recommended_services),  # True if doctors or services recommended
        recommended_doctors=recommended_doctors,
        recommended_services=recommended_services,  # Include recommended services
        conversation_id=conversation_id,  # Trả về conversationId cho frontend
        conversation_name=conversation_name,  # Trả về tên conversation (nếu mới tạo)
        grounded=grounded,
        evidence_expected=evidence_expected,
        invalid_citations=invalid_citations,
    )

# ============================================
# 📄 PDF ENDPOINT - Serve PDF Files
# ============================================
@app.get("/api/pdfs/{filename}")
async def get_pdf(filename: str):
    """
    Endpoint để serve PDF files cho frontend
    URL: http://localhost:8000/api/pdfs/benh-ho-hap-20124235-qd-byt-281362.pdf
    """
    # Chỉ phục vụ file .pdf nằm trực tiếp trong PDF_FOLDER (chặn ../ và \ ra ngoài thư mục)
    pdf_path = (PDF_FOLDER / filename).resolve()
    if pdf_path.parent != PDF_FOLDER or pdf_path.suffix.lower() != ".pdf" or not pdf_path.is_file():
        raise HTTPException(status_code=404, detail="PDF file not found")

    # inline để trình duyệt mở trong tab, hỗ trợ #page=N ở phía FE
    return FileResponse(
        path=str(pdf_path),
        media_type="application/pdf",
        filename=pdf_path.name,
        content_disposition_type="inline"
    )

@app.post("/api/clear-schedule-cache/{doctor_id}")
async def clear_schedule_cache(doctor_id: int):
    """
    Clear schedule cache for a specific doctor
    Call this after booking an appointment to refresh available slots
    """
    cache_key = f"doctor_{doctor_id}"
    if cache_key in schedule_cache:
        del schedule_cache[cache_key]
        return {"message": f"Cache cleared for doctor {doctor_id}", "success": True}
    return {"message": f"No cache found for doctor {doctor_id}", "success": False}

@app.post("/api/clear-service-cache/{service_id}")
async def clear_service_cache(service_id: int):
    """
    Clear schedule cache for a specific service
    Call this after booking a service to refresh available slots
    """
    cache_key = f"service_{service_id}"
    if cache_key in schedule_cache:
        del schedule_cache[cache_key]
        return {"message": f"Cache cleared for service {service_id}", "success": True}
    return {"message": f"No cache found for service {service_id}", "success": False}

@app.post("/api/clear-all-schedule-cache")
async def clear_all_schedule_cache():
    """
    Clear all schedule cache (doctors and services)
    Call this after any booking to refresh all schedules
    """
    global schedule_cache
    cleared_count = len(schedule_cache)
    schedule_cache = {}
    return {
        "message": f"Cleared cache for {cleared_count} items (doctors and services)",
        "success": True,
        "cleared_count": cleared_count
    }

# ============================================
# Main
# ============================================
if __name__ == "__main__":
    import uvicorn
    
    host = os.getenv("HOST", "0.0.0.0")  # 0.0.0.0 cho Docker, có thể override bằng .env
    port = int(os.getenv("PORT", 8000))
    
    print("\n" + "="*70)
    print(f"🚀 Starting server at http://{host}:{port}")
    print("="*70)
    print(f"📊 Model: {GEMINI_MODEL}")
    print(f"📊 Indexed vectors: {vector_db.index.ntotal if vector_db else 0}")
    print(f"📊 API Endpoint: /api/chat")
    print("="*70 + "\n")
    
    uvicorn.run(app, host=host, port=port)
