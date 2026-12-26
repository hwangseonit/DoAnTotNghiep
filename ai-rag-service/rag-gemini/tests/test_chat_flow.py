"""Kiểm luồng /api/chat của backend_gemini với:
  * truy xuất THẬT (BGE-M3 + chỉ mục vector_db_bge_m3) — cần chỉ mục đã dựng;
  * Gemini GIẢ (MockLLM, không gọi dịch vụ ngoài), backend Java GIẢ (requests bị thay), dữ liệu bác sĩ/dịch vụ giả.

Chạy: python -m pytest tests -q   (trong thư mục rag-gemini). Không dùng khóa, không kết nối mạng ngoài.
Không kiểm chất lượng câu trả lời của Gemini thật.
"""
import json
import os
import re
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

# Chặn mọi khóa/URL thật trước khi import backend (load_dotenv không ghi đè biến đã có)
for k in ("GOOGLE_API_KEY", "OPENAI_API_KEY", "AZURE_CHAT_API_KEY", "AZURE_EMBEDDING_API_KEY",
          "AZURE_CHAT_ENDPOINT", "AZURE_EMBEDDING_ENDPOINT"):
    os.environ[k] = ""
os.environ["AUTO_SELECT_LLM"] = "none"
os.environ["BACKEND_API_URL"] = "http://fake-java.invalid"
os.environ.setdefault("RAG_MIN_SCORE", "0.0")

FAKE_DOCTORS = {"data": [
    {"id": 101, "fullName": "BS Giả Một", "position": "TS", "examinationFee": 150000,
     "departmentResponse": {"name": "Khoa Tim mạch"}, "degreeResponse": {"degreeId": 4}},
    {"id": 102, "fullName": "BS Giả Hai", "position": "ThS", "examinationFee": 120000,
     "departmentResponse": {"name": "Khoa Nội tổng quát"}, "degreeResponse": {"degreeId": 2}},
]}
# Danh mục cũ (/api/services/optional): có cả mục không đặt trực tuyến được → chatbot KHÔNG được dùng nữa
FAKE_SERVICES = {"data": [
    {"id": 99, "name": "Gói khám sức khỏe tổng quát danh mục cũ", "type": "DICH_VU", "price": 1, "description": "x"},
]}
# Danh mục đặt trực tuyến (dữ liệu giả): gói (có versionId) và dịch vụ khám / xét nghiệm, mỗi loại có mục đang đóng
FAKE_PACKAGES = {"data": [
    {"id": 7, "code": "G-GIA-1", "name": "Gói khám sức khỏe tổng quát giả", "type": "DICH_VU", "price": 500000.0,
     "description": "Mô tả giả", "salesOpen": True, "versionId": 70},
    {"id": 8, "code": "G-GIA-2", "name": "Gói khám sức khỏe tổng quát nâng cao giả (đang đóng)", "type": "DICH_VU",
     "price": 900000.0, "description": "Mô tả giả", "salesOpen": False, "versionId": 80},
]}
FAKE_SPECIALTY = {"data": [
    {"id": 3, "code": "DV-GIA-3", "name": "Khám tư vấn dinh dưỡng giả", "type": "DICH_VU", "price": 200000.0,
     "description": "Dịch vụ khám giả", "salesOpen": True},
    {"id": 4, "code": "XN-GIA-4", "name": "Xét nghiệm Glucose máu giả", "type": "XET_NGHIEM", "price": 50000.0,
     "description": "Xét nghiệm giả", "salesOpen": True},
    {"id": 5, "code": "XN-GIA-5", "name": "Xét nghiệm công thức máu giả (đang đóng)", "type": "XET_NGHIEM",
     "price": 80000.0, "description": "Xét nghiệm giả", "salesOpen": False},
]}


def fake_availability(params):
    """service-availability giả: 2 nhóm ca, có giờ trùng giữa ca để kiểm loại trùng."""
    return FakeResp({"data": {"serviceId": params["serviceId"], "date": params["date"], "price": 500000,
                              "slotMinutes": 30, "capacity": 5,
                              "groups": [{"shift": "SANG", "availableTimes": ["07:00:00", "07:30:00"]},
                                         {"shift": "CHIEU", "availableTimes": ["13:00:00", "07:30:00"]}]},
                     "message": "success"})


class FakeResp:
    def __init__(self, payload, status=200):
        self._p, self.status_code, self.text = payload, status, json.dumps(payload)

    def json(self):
        return self._p


class JavaRecorder:
    def __init__(self):
        self.posts, self.puts, self.gets = [], [], []

    def get(self, url, params=None, headers=None, timeout=None):
        self.gets.append((url, params))
        if url.endswith("/api/doctors"):
            return FakeResp(FAKE_DOCTORS)
        if url.endswith("/api/services/optional"):
            return FakeResp(FAKE_SERVICES)
        if url.endswith("/api/packages"):
            return FakeResp(FAKE_PACKAGES)
        if url.endswith("/api/specialty-services"):
            return FakeResp(FAKE_SPECIALTY)
        if url.endswith("/api/schedules/available"):
            return FakeResp({"data": []})
        if url.endswith("/api/appointments/service-availability"):
            return fake_availability(params)
        if url.endswith("/api/appointments/invalid-services"):
            return FakeResp({"data": {"invalidTimes": []}})
        return FakeResp({}, 404)

    def post(self, url, json=None, headers=None, timeout=None):
        self.posts.append((url, json, headers))
        return FakeResp({"conversationId": 555, "createNewAIConversation": json.get("conversationId") is None})

    def put(self, url, params=None, headers=None, timeout=None):
        self.puts.append((url, params))
        return FakeResp({})


class MockLLM:
    """Gemini giả. Trả JSON cho prompt phân tích ý định; còn lại trả lời theo kịch bản của từng test."""
    def __init__(self):
        self.answer_fn = lambda prompt: "Câu trả lời giả."
        self.prompts = []

    def generate(self, prompt, history=None):
        self.prompts.append(prompt)
        if "TRẢ LỜI (JSON format)" in prompt:
            user_part = prompt.split("HỘI THOẠI VÀ CÂU HỎI:")[1].split("CÁC CHUYÊN KHOA CÓ SẴN")[0].lower()
            asking = "đặt lịch" in user_part or "gặp bác sĩ" in user_part
            return json.dumps({"is_asking_for_doctor": asking, "recommended_specialties": ["Tim mạch"] if asking else [],
                               "reasoning": "Phù hợp triệu chứng (giả)"})
        return self.answer_fn(prompt)


@pytest.fixture(scope="session")
def be():
    java = JavaRecorder()
    import requests
    requests_get, requests_post, requests_put = requests.get, requests.post, requests.put
    requests.get, requests.post, requests.put = java.get, java.post, java.put
    try:
        import backend_gemini as b
    finally:
        pass
    b._java = java
    yield b
    requests.get, requests.post, requests.put = requests_get, requests_post, requests_put


@pytest.fixture()
def client(be):
    from fastapi.testclient import TestClient
    llm = MockLLM()
    be.ai_model = llm
    be._java.posts.clear(); be._java.puts.clear(); be._java.gets.clear()
    be.schedule_cache.clear()
    # dữ liệu bác sĩ/dịch vụ giả như đã nạp từ Java giả
    be.DOCTOR_SPECIALTY_MAP = be.load_doctors_from_backend()
    be.SERVICE_CACHE = be.load_services_from_backend()
    c = TestClient(be.app)
    c.llm = llm
    return c


def chat(client, message, **kw):
    body = {"message": message, "conversation_history": [], "conversation_id": None, "user_id": 9, "token": "TEST"}
    body.update(kw)
    r = client.post("/api/chat", json=body)
    assert r.status_code == 200, r.text
    return r.json()


def cite_first(prompt):
    """Mock LLM tuân thủ: trích [S1] nếu prompt có đoạn S1."""
    return "Theo tài liệu, đây là thông tin cần thiết [S1]." if "[S1]" in prompt else "Chưa tìm thấy thông tin trong tài liệu."


# ---------------------------------------------------------------- khởi tạo / chỉ mục
def test_index_loaded_with_manifest(be):
    assert be.vector_db is not None, be.INIT_ERRORS
    m = be.vector_db.manifest
    assert m["embedding"]["provider"] == "bge-m3" and m["embedding"]["dimension"] == be.vector_db.index.d == 1024
    assert be.vector_db.metric_ip
    assert m["totals"]["pdfs"] == 13 and not m["pdfs_without_chunks"]


def test_root_reports_index(client):
    j = client.get("/").json()
    assert j["status"] == "ready" and j["embedding"]["model"] and j["indexed_chunks"] > 5000


# ---------------------------------------------------------------- hỏi đáp, dẫn nguồn, kiểm mã nguồn
def test_grounded_answer_cites_valid_source_with_page(client):
    client.llm.answer_fn = cite_first
    j = chat(client, "Chẩn đoán đái tháo đường theo chỉ số HbA1c là bao nhiêu?")
    assert j["grounded"] is True
    assert "[S1]" in j["response"]
    assert [s["id"] for s in j["sources"]] == ["S1"] and j["sources"][0]["cited"] is True
    s = j["sources"][0]
    assert s["pdf_filename"] and s["pdf_filename"].endswith(".pdf") and s["page"] >= 1
    assert (Path(__import__("backend_gemini").PDF_FOLDER) / s["pdf_filename"]).is_file()
    # prompt đưa cho LLM có nhãn mã nguồn kèm tên tài liệu + trang
    p = [x for x in client.llm.prompts if "THÔNG TIN Y HỌC" in x][-1]
    assert "[S1] " in p and "trang" in p


def test_invalid_and_extra_citations_are_stripped(client):
    client.llm.answer_fn = lambda p: "A [S1]. B [S9]. C [S2, S8]."
    j = chat(client, "Huyết áp mục tiêu cần đạt khi điều trị tăng huyết áp là bao nhiêu?")
    assert "[S9]" not in j["response"] and "S8" not in j["response"]
    assert set(j["invalid_citations"]) == {"S9", "S8"}
    assert [s["id"] for s in j["sources"]] == ["S1", "S2"] and all(s["cited"] for s in j["sources"])


# CHATBOT-RETRIEVAL-FIX-1: sources = CHỈ nguồn được trích; retrieved = đoạn tìm thấy nhưng không được trích
def test_valid_citation_splits_cited_and_retrieved(client):
    client.llm.answer_fn = cite_first
    j = chat(client, "Huyết áp mục tiêu cần đạt khi điều trị tăng huyết áp là bao nhiêu?")
    assert j["grounded"] is True
    assert [s["id"] for s in j["sources"]] == ["S1"] and all(s["cited"] for s in j["sources"])
    assert 1 <= len(j["retrieved"]) <= 3 and not any(s["cited"] for s in j["retrieved"])
    assert "S1" not in [s["id"] for s in j["retrieved"]]


def test_uncited_answer_has_no_sources_only_retrieved(client):
    client.llm.answer_fn = lambda p: "Trả lời không ghi mã nguồn."
    j = chat(client, "Huyết áp mục tiêu cần đạt khi điều trị tăng huyết áp là bao nhiêu?")
    assert j["grounded"] is True
    assert j["sources"] == []  # không trích mã nào → không có "nguồn được trích"
    assert 1 <= len(j["retrieved"]) <= 3 and not any(s["cited"] for s in j["retrieved"])


def test_llm_failure_has_no_sources_only_retrieved(client):
    def boom(p):
        if "THÔNG TIN Y HỌC" in p:
            raise RuntimeError("giả lập lỗi LLM")
        return "{}"
    client.llm.answer_fn = boom
    j = chat(client, "Huyết áp mục tiêu cần đạt khi điều trị tăng huyết áp là bao nhiêu?")
    assert "sự cố" in j["response"] and j["grounded"] is True
    assert j["sources"] == []
    assert 1 <= len(j["retrieved"]) <= 3 and not any(s["cited"] for s in j["retrieved"])


def test_no_evidence_has_neither_sources_nor_retrieved(client, be, monkeypatch):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    client.llm.answer_fn = cite_first
    j = chat(client, "Cách nấu phở bò ngon tại nhà?")
    assert j["sources"] == [] and j["retrieved"] == []


# ---------------------------------------------------------------- thiếu căn cứ
def test_no_evidence_when_below_min_score(client, be, monkeypatch):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)  # không đoạn nào đạt
    client.llm.answer_fn = lambda p: "Chưa tìm thấy trong tài liệu [S1]."  # LLM lỡ ghi mã → phải bị gỡ
    j = chat(client, "Cách nấu phở bò ngon tại nhà?")
    assert j["grounded"] is False and j["sources"] == []
    assert "[S1]" not in j["response"] and j["invalid_citations"] == ["S1"]
    p = [x for x in client.llm.prompts if "KHO TÀI LIỆU KHÔNG CÓ CĂN CỨ" in x]
    assert p and "[S1]" not in p[-1].split("THÔNG TIN Y HỌC:")[1].split("CÂU HỎI HIỆN TẠI")[0]


# ---------------------------------------------------------------- lịch sử hội thoại
def test_history_saved_for_user_and_ai(client, be):
    client.llm.answer_fn = cite_first
    j = chat(client, "Cúm mùa lây truyền qua đường nào?")
    assert j["conversation_id"] == 555 and j["conversation_name"].startswith("Cúm mùa")
    posts = [p for p in be._java.posts if p[0].endswith("/api/chat")]
    assert len(posts) == 2
    assert posts[0][1]["senderId"] == 9 and posts[1][1]["senderId"] is None
    assert posts[0][2]["Authorization"] == "Bearer TEST"
    assert "[S" in posts[1][1]["message"] or "tài liệu" in posts[1][1]["message"]  # lưu câu trả lời đã làm sạch
    assert be._java.puts and be._java.puts[0][1]["name"].startswith("Cúm mùa")


def test_followup_history_in_prompt(client):
    client.llm.answer_fn = cite_first
    hist = [{"role": "user", "content": "Cúm mùa là gì?"}, {"role": "assistant", "content": "Là bệnh hô hấp cấp."}]
    chat(client, "Nó lây qua đường nào?", conversation_history=hist, conversation_id=555)
    p = [x for x in client.llm.prompts if "LỊCH SỬ HỘI THOẠI" in x][-1]
    assert "Bệnh nhân: Cúm mùa là gì?" in p and "Trợ lý: Là bệnh hô hấp cấp." in p


# ---------------------------------------------------------------- bác sĩ, dịch vụ, đặt lịch (dữ liệu giả)
def test_doctor_recommendation_and_slots_still_work(client, be, monkeypatch):
    slots = {"data": [{"date": "2099-01-05", "doctors": [{"id": 101, "available": True, "shift": "SANG", "invalidTimes": ["07:30:00"]}]}]}
    import requests
    orig = requests.get
    monkeypatch.setattr(requests, "get", lambda url, params=None, headers=None, timeout=None:
                        FakeResp(slots) if url.endswith("/api/schedules/available") else orig(url, params=params, headers=headers, timeout=timeout))
    client.llm.answer_fn = cite_first
    j = chat(client, "Tôi muốn đặt lịch khám tim, cho tôi gặp bác sĩ")
    assert j["needs_appointment"] is True
    assert j["recommended_doctors"] and j["recommended_doctors"][0]["doctor_id"] == 101
    d = j["recommended_doctors"][0]
    assert d["examination_fee"] == 150000 and d["available_slots"], d
    assert "07:30" not in d["available_slots"][0]["available_times"]


def test_service_recommendation_still_works(client):
    client.llm.answer_fn = cite_first
    j = chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")
    assert j["recommended_services"] and j["recommended_services"][0]["service_id"] == 7
    assert j["recommended_doctors"] == []  # hỏi dịch vụ → không gợi ý bác sĩ (hành vi cũ)


def test_follow_up_questions_still_in_prompt(client):
    client.llm.answer_fn = cite_first
    chat(client, "Tôi bị đau đầu và chóng mặt")
    assert any("Để tư vấn chính xác hơn" in p for p in client.llm.prompts)


def test_llm_failure_is_reported_not_500(client):
    def boom(p):
        raise RuntimeError("giả lập lỗi LLM")
    client.llm.answer_fn = boom
    j = chat(client, "Cúm mùa lây truyền qua đường nào?")
    assert "sự cố" in j["response"] and j["invalid_citations"] == []


# ---------------------------------------------------------------- PDF
def test_pdf_endpoint_serves_inline_and_blocks_traversal(client, be):
    f = sorted(be.PDF_FOLDER.glob("*.pdf"))[0].name
    r = client.get(f"/api/pdfs/{f}")
    assert r.status_code == 200 and r.headers["content-type"] == "application/pdf"
    assert r.headers["content-disposition"].startswith("inline")
    for bad in ("..%2F.env", "..%5C.env", "%2e%2e%2frag-gemini%2f.env", "README.md", "nonexistent.pdf"):
        assert client.get(f"/api/pdfs/{bad}").status_code == 404, bad


# ---------------------------------------------------------------- ngưỡng căn cứ mặc định (truy xuất thật)
@pytest.mark.parametrize("question,expect_grounded", [
    ("Chẩn đoán đái tháo đường theo chỉ số HbA1c là bao nhiêu?", True),
    ("Ho lâu ngày không khỏi thường là do đâu?", True),
    ("Cách nấu phở bò ngon tại nhà?", False),
    ("Giá vàng hôm nay là bao nhiêu?", False),
    ("Thời tiết Hà Nội ngày mai có mưa không?", False),
])
def test_default_threshold_separates_in_and_out_of_corpus(client, be, monkeypatch, question, expect_grounded):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.58)
    client.llm.answer_fn = cite_first
    j = chat(client, question)
    assert j["grounded"] is expect_grounded
    assert bool(j["sources"]) is expect_grounded


# ---------------------------------------------------------------- dòng "chưa tìm thấy căn cứ" chỉ cho câu hỏi cần căn cứ y khoa
# CHATBOT-BGE-M3-FIX (15/11/2026): grounded giữ nguyên nghĩa (có đoạn đạt ngưỡng hay không); evidence_expected cho biết
# câu hỏi có cần căn cứ y khoa không. Giao diện chỉ báo thiếu căn cứ khi grounded=False VÀ evidence_expected=True.
@pytest.mark.parametrize("text,expected", [
    ("Xin chào", True), ("chào bác sĩ ạ", True), ("Cảm ơn bác sĩ nhiều nhé!", True), ("ok", True), ("Tạm biệt", True),
    ("Xin cảm ơn bác sĩ", True), ("Rất cảm ơn ạ", True), ("xin tư vấn giúp tôi", False),
    ("chào bác sĩ tôi bị đau ngực", False), ("Huyết áp bao nhiêu là cao?", False), ("", False),
])
def test_small_talk_detection(be, text, expected):
    assert be.is_small_talk(text) is expected


def test_evidence_expected_rules(be):
    # CHATBOT-RETRIEVAL-FIX-1: câu có phần hỏi y khoa LUÔN cần căn cứ, dù kèm ý đặt lịch/hỏi dịch vụ.
    # Gợi ý bác sĩ/dịch vụ không còn là tham số của quy tắc (kỳ vọng cũ "ẩn cảnh báo khi có gợi ý bác sĩ" là sai).
    medical = "Huyết áp bao nhiêu là cao?"
    assert be.evidence_expected_for(medical, False, False) is True
    assert be.evidence_expected_for(medical, False, True) is True    # kèm ý đặt lịch vẫn cần căn cứ
    assert be.evidence_expected_for(medical, True, False) is True    # kèm từ khóa dịch vụ vẫn cần căn cứ
    mixed = "Kết quả xét nghiệm này nghĩa là gì, cho tôi đặt khám"
    assert be.evidence_expected_for(mixed, True, True) is True
    # thuần danh mục / đặt lịch / chào hỏi: không cần căn cứ
    assert be.evidence_expected_for("Xin chào", False, False) is False
    assert be.evidence_expected_for("Tôi muốn đặt lịch gặp bác sĩ tim mạch", False, True) is False
    assert be.evidence_expected_for("Phòng khám có những gói khám nào?", True, False) is False
    assert be.evidence_expected_for("Cho tôi xem giờ trống tuần này", False, False) is False
    assert be.evidence_expected_for("Bác sĩ nào khám nhi?", False, False) is False
    # câu ngoài lĩnh vực, không đặt lịch: vẫn báo thiếu căn cứ
    assert be.evidence_expected_for("Giá vàng hôm nay là bao nhiêu?", False, False) is True


@pytest.mark.parametrize("text,expected", [
    ("Kết quả xét nghiệm này nghĩa là gì?", True), ("Tôi bị đau ngực, muốn đặt lịch", True),
    ("Con tôi sốt cao thì nên làm gì, cho tôi gặp bác sĩ", True), ("Cho tôi đặt lịch", False),
    ("Cho tôi gặp bác sĩ", False), ("Gói khám tổng quát giá bao nhiêu", False),
])
def test_medical_part_detection(be, text, expected):
    assert be.has_medical_question(text) is expected


def test_medical_plus_booking_without_evidence_is_flagged(client, be, monkeypatch):
    """Câu vừa hỏi y khoa vừa xin đặt khám, kho không có căn cứ → vẫn báo thiếu căn cứ (lỗi Codex nêu)."""
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    j = chat(client, "Kết quả xét nghiệm này nghĩa là gì, cho tôi đặt khám")
    assert j["grounded"] is False and j["sources"] == []
    assert j["evidence_expected"] is True


def test_medical_question_with_doctor_suggestion_is_flagged(client, be, monkeypatch):
    """Có gợi ý bác sĩ (ý đặt lịch) nhưng câu có phần hỏi y khoa → evidence_expected vẫn True."""
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    j = chat(client, "Huyết áp bao nhiêu là cao? Tôi muốn đặt lịch gặp bác sĩ")
    assert j["recommended_doctors"], "MockLLM phải gợi ý bác sĩ cho câu có 'đặt lịch'"
    assert j["grounded"] is False and j["evidence_expected"] is True


@pytest.mark.parametrize("text", ["Xin chào", "Tôi muốn đặt lịch gặp bác sĩ tim mạch",
                                  "Cho tôi hỏi gói khám sức khỏe tổng quát", "Cho tôi đặt lịch"])
def test_non_medical_requests_not_flagged(client, be, monkeypatch, text):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    j = chat(client, text)
    assert j["grounded"] is False and j["evidence_expected"] is False


def test_booking_question_without_evidence_is_not_flagged(client, be, monkeypatch):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)  # không đoạn nào đạt
    j = chat(client, "Tôi muốn đặt lịch gặp bác sĩ tim mạch")
    assert j["grounded"] is False and j["sources"] == []
    assert j["evidence_expected"] is False  # câu hỏi đặt lịch: không báo "chưa tìm thấy căn cứ"


def test_out_of_corpus_question_is_still_flagged(client, be, monkeypatch):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    j = chat(client, "Cách nấu phở bò ngon tại nhà?")
    assert j["grounded"] is False and j["evidence_expected"] is True


def test_grounded_medical_answer_keeps_evidence_expected(client):
    client.llm.answer_fn = cite_first
    j = chat(client, "Huyết áp mục tiêu cần đạt khi điều trị tăng huyết áp là bao nhiêu?")
    assert j["grounded"] is True and j["evidence_expected"] is True


# ---------------------------------------------------------------- không in JWT ra log (CHATBOT-RETRIEVAL-FIX-1)
def test_token_not_printed_in_logs(client, capsys):
    fake_jwt = "eyJhbGciOiJIUzI1NiJ9.GIA-LAP-PAYLOAD-KHONG-PHAI-TOKEN-THAT.chu-ky-gia"
    client.llm.answer_fn = cite_first
    capsys.readouterr()
    chat(client, "Cúm mùa lây truyền qua đường nào?", token=fake_jwt)
    out = capsys.readouterr()
    logs = out.out + out.err
    assert "có (độ dài" in logs
    for part in (fake_jwt[:8], fake_jwt[:20], "GIA-LAP-PAYLOAD", "Bearer"):
        assert part not in logs, part


# ---------------------------------------------------------------- gói khám → giờ trống → màn đặt (CHATBOT-RETRIEVAL-FIX-1)
# Hợp đồng BAN_GIAO (mục CHATBOT-BGE-M3-FIX): chỉ gợi ý salesOpen=true; giờ từ service-availability; KHÔNG POST lịch hẹn.
def test_catalog_only_sales_open_from_packages_and_specialty(be):
    items = be.load_services_from_backend()
    ids = {i["id"]: i for i in items}
    assert set(ids) == {7, 3, 4}  # 8 (gói đóng), 5 (xét nghiệm đóng), 99 (danh mục cũ) không có
    assert ids[7]["kind"] == "package" and ids[3]["kind"] == "service" and ids[4]["kind"] == "lab"
    assert ids[7]["price"] == 500000 and isinstance(ids[7]["price"], int)


def test_package_question_suggests_open_package_with_availability_and_booking_path(client, be):
    client.llm.answer_fn = cite_first
    j = chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")
    svcs = j["recommended_services"]
    assert [s["service_id"] for s in svcs] == [7], svcs  # gói đóng id 8 không được gợi ý dù tên khớp hơn
    s = svcs[0]
    assert s["kind"] == "package" and s["kind_label"] == "Gói khám sức khỏe" and s["version_id"] == 70
    assert s["booking_path"] == "/goi-kham" and s["sales_open"] is True and s["slots_status"] == "ok"
    # giờ trống lấy từ service-availability, chuẩn HH:MM, loại trùng giữa ca
    assert s["available_slots"] and s["available_slots"][0]["available_times"] == ["07:00", "07:30", "13:00"]
    urls = [u for u, _ in be._java.gets]
    assert any(u.endswith("/api/appointments/service-availability") for u in urls)
    assert not any(u.endswith("/api/appointments/invalid-services") for u in urls)
    # không tạo lịch hẹn từ khung chat
    assert not any("/api/appointments" in p[0] for p in be._java.posts)


def test_lab_question_suggests_open_lab_with_dat_lich_path(client):
    client.llm.answer_fn = cite_first
    j = chat(client, "Tôi muốn làm xét nghiệm máu")
    svcs = j["recommended_services"]
    assert svcs and all(s["sales_open"] for s in svcs)
    assert {s["service_id"] for s in svcs} == {4}  # xét nghiệm đóng id 5 không có
    assert svcs[0]["kind"] == "lab" and svcs[0]["booking_path"] == "/dat-lich" and svcs[0]["code"] == "XN-GIA-4"


def test_prompt_labels_package_vs_service(client):
    client.llm.answer_fn = cite_first
    chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")
    p = [x for x in client.llm.prompts if "DỊCH VỤ & GÓI KHÁM CÓ SẴN" in x][-1]
    block = p.split("DỊCH VỤ & GÓI KHÁM CÓ SẴN")[1].split("CÂU HỎI HIỆN TẠI")[0]
    assert "[Gói khám sức khỏe — đang nhận đặt trực tuyến]" in block
    assert "[Dịch vụ khám — đang nhận đặt trực tuyến]" in block
    svc_part = block.split("[Dịch vụ khám — đang nhận đặt trực tuyến]")[1].split("[")[0]
    assert "Khám tư vấn dinh dưỡng giả" in svc_part  # dịch vụ khám KHÔNG bị gọi là gói khám
    assert "đang đóng" not in block and "danh mục cũ" not in block


def test_closed_on_availability_409_reports_closed(client, be, monkeypatch):
    import requests
    orig = requests.get

    def get(url, params=None, headers=None, timeout=None):
        if url.endswith("/api/appointments/service-availability"):
            return FakeResp({"data": "APPT_409_PACKAGE_NOT_ON_SALE", "message": "Gói đang tạm ngừng"}, 409)
        return orig(url, params=params, headers=headers, timeout=timeout)
    monkeypatch.setattr(requests, "get", get)
    client.llm.answer_fn = cite_first
    j = chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")
    s = j["recommended_services"][0]
    assert s["slots_status"] == "closed" and s["available_slots"] == []


@pytest.mark.parametrize("payload", [
    {"data": {"serviceId": 7, "date": "2099-01-01", "groups": None}},
    {"data": {"serviceId": 8, "date": "2099-01-01", "groups": []}},          # sai dịch vụ
    {"data": {"serviceId": 7, "date": "2099-01-02", "groups": []}},          # sai ngày
    {"data": {"serviceId": 7, "date": "2099-01-01", "groups": [{"shift": "SANG", "availableTimes": ["7h"]}]}},
    {"message": "x"},
])
def test_parse_availability_rejects_bad_payload(be, payload):
    assert be.parse_service_availability(payload, 7, "2099-01-01") is None


def test_parse_availability_empty_groups_is_valid(be):
    payload = {"data": {"serviceId": 7, "date": "2099-01-01", "groups": []}}
    assert be.parse_service_availability(payload, 7, "2099-01-01") == []


# ---------------------------------------------------------------- chọn đoạn căn cứ (CHATBOT-RETRIEVAL-FIX-1B)
# RRF chỉ để xếp hạng; mọi chế độ lọc TỪNG ĐOẠN theo cosine trước khi đưa vào Gemini.
def test_select_evidence_filters_each_chunk_by_cosine(be):
    res = [{"score": 0.50, "dense_top1": 0.61}, {"score": 0.62, "dense_top1": 0.61}, {"score": 0.58, "dense_top1": 0.61}]
    assert be.select_evidence(res, 0.58) == [res[1], res[2]]  # đoạn 0.50 bị loại dù top-1 dense của câu đạt ngưỡng
    assert be.select_evidence(res, 0.70) == []
    assert be.select_evidence(res, 0.0) == res
    assert be.select_evidence([], 0.0) == []


def test_default_retrieval_mode_is_dense(be, client):
    assert be.RETRIEVAL_MODE == "dense" and be.vector_db.retriever.mode == "dense"
    j = client.get("/").json()
    assert j["retrieval_mode"] == "dense" and j["rrf"] is None


@pytest.fixture()
def hybrid_mode(be, monkeypatch):
    from hybrid_retrieval import HybridRetriever
    db = be.vector_db
    hyb = HybridRetriever(db.index, db.chunks, db.embedding_provider, mode="hybrid", candidates=20, rrf_k=60,
                          metric_ip=db.metric_ip)
    monkeypatch.setattr(db, "retriever", hyb)
    monkeypatch.setattr(be, "RETRIEVAL_MODE", "hybrid")
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.58)
    return hyb


def test_hybrid_mode_sends_only_chunks_above_cosine_threshold(client, be, hybrid_mode):
    """T02: hybrid kéo vào đoạn BM25 có cosine thấp (≈0.46) nhưng đoạn đó KHÔNG được đưa vào Gemini."""
    q = "Người tăng huyết áp nên ăn bao nhiêu muối mỗi ngày?"
    raw = be.vector_db.search(q, top_k=5)
    assert any(r["score"] < 0.58 for r in raw), "ca kiểm cần top-5 hybrid có đoạn cosine thấp"
    client.llm.answer_fn = cite_first
    j = chat(client, q)
    shown = j["sources"] + j["retrieved"]
    assert shown and all(s["score"] >= 0.58 for s in shown)
    prompt = [p for p in client.llm.prompts if "THÔNG TIN Y HỌC" in p][-1]
    n_in_prompt = len(re.findall(r"^\[S\d+\] ", prompt, flags=re.M))
    assert n_in_prompt == sum(1 for r in raw if r["score"] >= 0.58)


def test_hybrid_mode_no_evidence_when_no_chunk_passes(client, be, hybrid_mode, monkeypatch):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    j = chat(client, "Người tăng huyết áp nên ăn bao nhiêu muối mỗi ngày?")
    assert j["grounded"] is False and j["sources"] == [] and j["retrieved"] == []


# ---------------------------------------------------------------- cảnh báo thiếu căn cứ: kiểm HAI CHIỀU, nhiều cách diễn đạt
# (CHATBOT-RETRIEVAL-FIX-1B). Chiều 1: câu chỉ hỏi giá/gói/giờ/bác sĩ dù nhắc tên xét nghiệm → KHÔNG cần căn cứ.
# Chiều 2: câu có mô tả triệu chứng/hỏi ý nghĩa kết quả, kèm xin đặt lịch hay hỏi gói → VẪN cần căn cứ.
CATALOG_ONLY = [
    "Gói khám tổng quát giá bao nhiêu?",
    "Gói khám có đo huyết áp và xét nghiệm đường huyết không, giá thế nào?",
    "Phòng khám có xét nghiệm mỡ máu không, chi phí bao nhiêu?",
    "Cho tôi xem giờ trống của gói khám tiền hôn nhân tuần sau",
    "Bác sĩ tim mạch nào đang nhận khám?",
    "Đặt lịch khám giúp tôi vào sáng mai",
    "Gói khám tiền hôn nhân là gì?",
    "Gói nào phù hợp với người đi làm văn phòng?",
    "Tôi muốn đặt khám định kỳ cho cả nhà, gói nào rẻ nhất?",
    "Có gói tầm soát tiểu đường không, giá bao nhiêu?",
    "Xét nghiệm công thức máu giá bao nhiêu và lấy kết quả sau bao lâu?",
    # CHATBOT-RETRIEVAL-FIX-1C: tên triệu chứng nằm trong TÊN dịch vụ khám, câu chỉ hỏi giá
    "Khám đau lưng giá bao nhiêu?",
    "Chi phí khám đau đầu là bao nhiêu?",
    "Khám đau dạ dày bao nhiêu tiền?",
    "Giá khám đau khớp gối",
    "Phí khám ho kéo dài thế nào?",
    "Khám tê tay giá bao nhiêu?",
    "Cho tôi biết khám đau lưng giá bao nhiêu",
    "Cho tôi hỏi giá khám đau đầu với",
    "Bảng giá khám mất ngủ",
    "Tôi muốn đặt lịch khám đau lưng, giá bao nhiêu?",
    "Tôi hay đi khám định kỳ, gói nào rẻ nhất?",
    "Tôi thường muốn đặt lịch buổi sáng",
    "Xin cảm ơn bác sĩ",
]
MEDICAL_PLUS_BOOKING = [
    "Mấy hôm nay tôi hay mệt và tê tay, muốn đặt lịch khám",
    "Con tôi ho kéo dài, cho hỏi đặt lịch bác sĩ nhi",
    "Tôi thấy hồi hộp, đánh trống ngực, đặt lịch giúp tôi",
    "Huyết áp của tôi hay cao, đặt lịch khám tim mạch giúp",
    "Kết quả xét nghiệm này nghĩa là gì, cho tôi đặt khám",
    "Em bị chóng mặt mấy ngày nay, có gói khám nào phù hợp không?",
    "Bụng đau âm ỉ từ tối qua nên muốn đặt lịch",
    "Mẹ tôi bị tiểu đường, gói khám nào phù hợp và giá bao nhiêu?",
    "Tôi bị đau ngực, muốn đặt lịch gặp bác sĩ tim mạch",
    "Sụt cân nhanh hai tháng nay, nên khám gói nào?",
    # CHATBOT-RETRIEVAL-FIX-1C: người bệnh tự mô tả bằng từ triệu chứng ít gặp / không có chủ ngữ / có hỏi giá
    "Tôi hay khát nước, cho tôi đặt lịch",
    "Dạo này tôi hay khát nước và đi tiểu nhiều, đặt lịch khám giúp",
    "Mình thường xuyên khát nước, muốn đặt khám",
    "Hay khát nước, tiểu nhiều, cho tôi đặt hẹn",
    "Tôi hay quên và mất tập trung, đặt lịch giúp tôi",
    "Bố tôi hay bị chóng mặt, đặt lịch khám",
    "Tôi đau lưng, khám giá bao nhiêu?",
    "Em hay đau đầu, phí khám bao nhiêu?",
]
NOT_BOOKING_NOT_MEDICAL_KEYWORD = [
    "Bệnh zona là gì?", "Giá vàng hôm nay là bao nhiêu?", "Cách nấu phở bò ngon tại nhà?",
]


@pytest.mark.parametrize("text", CATALOG_ONLY)
def test_catalog_only_questions_do_not_need_evidence(be, text):
    # cờ is_service_only / booking_intent đặt theo cả hai khả năng: kết quả không được phụ thuộc vào gợi ý của hệ thống
    for svc_only in (False, True):
        for bk in (False, True):
            assert be.evidence_expected_for(text, svc_only, bk) is False, (text, svc_only, bk)


@pytest.mark.parametrize("text", MEDICAL_PLUS_BOOKING)
def test_medical_plus_booking_needs_evidence_whatever_the_flags(be, text):
    # kể cả khi hệ thống đã gợi ý bác sĩ/dịch vụ (cờ True) hay không (cờ False)
    for svc_only in (False, True):
        for bk in (False, True):
            assert be.evidence_expected_for(text, svc_only, bk) is True, (text, svc_only, bk)


@pytest.mark.parametrize("text", NOT_BOOKING_NOT_MEDICAL_KEYWORD)
def test_general_questions_without_booking_need_evidence(be, text):
    assert be.evidence_expected_for(text, False, False) is True


@pytest.mark.parametrize("text", CATALOG_ONLY[:-1])
def test_catalog_only_endpoint_not_flagged(client, be, monkeypatch, text):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    j = chat(client, text)
    assert j["grounded"] is False and j["evidence_expected"] is False, text


@pytest.mark.parametrize("text", MEDICAL_PLUS_BOOKING)
def test_medical_plus_booking_endpoint_flagged(client, be, monkeypatch, text):
    monkeypatch.setattr(be, "RAG_MIN_SCORE", 0.99)
    j = chat(client, text)
    assert j["grounded"] is False and j["evidence_expected"] is True, text


# ---------------------------------------------------------------- log không lộ nội dung (CHATBOT-LIVE-FLOW-1)
# Cầu hỏi, lịch sử hội thoại, câu trả lời thô, thân phản hồi lỗi của Java và thông điệp lỗi của LLM/HTTP không được vào log.
Q_SENT, H_SENT, A_SENT = "SENTINEL-CAU-HOI-ABC123", "SENTINEL-LICH-SU-DEF456", "SENTINEL-TRA-LOI-GHI789"
ERR_SENT, BODY_SENT = "SENTINEL-LOI-JKL012", "SENTINEL-THAN-LOI-MNO345"


def _all_logs(capsys):
    out = capsys.readouterr()
    return out.out + out.err


def _assert_no_sentinel(logs):
    for s in (Q_SENT, H_SENT, A_SENT, ERR_SENT, BODY_SENT):
        assert s not in logs, f"log lộ {s}"


def test_logs_do_not_contain_query_history_or_answer(client, capsys):
    client.llm.answer_fn = lambda p: f"{A_SENT} theo tài liệu [S1]." if "[S1]" in p else A_SENT
    hist = [{"role": "user", "content": H_SENT}, {"role": "assistant", "content": H_SENT}]
    capsys.readouterr()
    chat(client, f"{Q_SENT} huyết áp bao nhiêu là cao?", conversation_history=hist, conversation_id=None)
    logs = _all_logs(capsys)
    _assert_no_sentinel(logs)
    assert "Query:" in logs  # vẫn có log vận hành (độ dài), chỉ không có nội dung


def test_logs_do_not_contain_java_error_body_or_exception_text(client, be, monkeypatch, capsys):
    import requests

    def post(url, json=None, headers=None, timeout=None):
        return FakeResp({"error": BODY_SENT, "echo": json.get("message")}, 500)

    def put(url, params=None, headers=None, timeout=None):
        raise RuntimeError(f"{ERR_SENT} {url} {params}")
    monkeypatch.setattr(requests, "post", post)
    monkeypatch.setattr(requests, "put", put)
    client.llm.answer_fn = cite_first
    capsys.readouterr()
    chat(client, f"{Q_SENT} cúm mùa lây qua đường nào?")
    _assert_no_sentinel(_all_logs(capsys))


def test_logs_do_not_contain_exception_text_when_saving_or_naming_fails(client, be, monkeypatch, capsys):
    import requests

    def post(url, json=None, headers=None, timeout=None):
        if json.get("senderId") is None:  # tin nhắn của AI lưu thành công để đi tới bước đặt tên
            return FakeResp({"conversationId": 555, "createNewAIConversation": True})
        return FakeResp({"conversationId": 555, "createNewAIConversation": True})

    def put(url, params=None, headers=None, timeout=None):
        raise requests.ConnectionError(f"{ERR_SENT} {url}?name={params['name']}")
    monkeypatch.setattr(requests, "post", post)
    monkeypatch.setattr(requests, "put", put)
    client.llm.answer_fn = cite_first
    capsys.readouterr()
    chat(client, f"{Q_SENT} cúm mùa lây qua đường nào?")
    logs = _all_logs(capsys)
    _assert_no_sentinel(logs)
    assert "Error updating conversation name: ConnectionError" in logs


def test_logs_do_not_contain_llm_exception_text(client, capsys):
    def boom(p):
        if "THÔNG TIN Y HỌC" in p:
            raise RuntimeError(f"Gemini error: {ERR_SENT} prompt={p[:400]}")
        return "{}"
    client.llm.answer_fn = boom
    capsys.readouterr()
    j = chat(client, f"{Q_SENT} huyết áp bao nhiêu là cao?")
    logs = _all_logs(capsys)
    assert "sự cố" in j["response"]
    _assert_no_sentinel(logs)
    assert "AI error: RuntimeError" in logs


def test_log_keeps_gemini_error_kind_and_http_code_but_not_body(client, be, capsys):
    """Nguyên nhân lỗi Gemini (loại lỗi + mã HTTP + trạng thái) phải còn trong log; thân phản hồi/prompt/khóa thì không."""
    from llm_provider import LLMProviderError

    def boom(p):
        if "THÔNG TIN Y HỌC" in p:
            raise LLMProviderError("Gemini", "ClientError", 404, "NOT_FOUND")
        return "{}"
    client.llm.answer_fn = boom
    capsys.readouterr()
    j = chat(client, f"{Q_SENT} huyết áp bao nhiêu là cao?")
    logs = _all_logs(capsys)
    assert "sự cố" in j["response"]
    assert "AI error: Gemini error: ClientError (mã 404) — NOT_FOUND" in logs
    _assert_no_sentinel(logs)


def test_log_of_intent_analysis_failure_keeps_kind_and_code(client, be, capsys):
    from llm_provider import LLMProviderError
    orig = client.llm.generate

    def gen(prompt, history=None):
        if "TRẢ LỜI (JSON format)" in prompt:
            raise LLMProviderError("Gemini", "ClientError", 429, "RESOURCE_EXHAUSTED")
        return orig(prompt, history)
    client.llm.generate = gen
    client.llm.answer_fn = cite_first
    capsys.readouterr()
    chat(client, f"{Q_SENT} tôi muốn đặt lịch gặp bác sĩ tim mạch")
    logs = _all_logs(capsys)
    assert "AI analysis error: Gemini error: ClientError (mã 429) — RESOURCE_EXHAUSTED" in logs
    _assert_no_sentinel(logs)


def test_logs_do_not_contain_llm_intent_analysis_text(client, be, capsys):
    """Phân tích ý định (JSON của LLM, có 'reasoning') và lỗi phân tích không được vào log."""
    orig = client.llm.generate

    def gen(prompt, history=None):
        if "TRẢ LỜI (JSON format)" in prompt:
            return json.dumps({"is_asking_for_doctor": True, "recommended_specialties": ["Tim mạch"], "reasoning": A_SENT})
        return orig(prompt, history)
    client.llm.generate = gen
    client.llm.answer_fn = cite_first
    capsys.readouterr()
    chat(client, f"{Q_SENT} tôi muốn đặt lịch gặp bác sĩ tim mạch")
    _assert_no_sentinel(_all_logs(capsys))
