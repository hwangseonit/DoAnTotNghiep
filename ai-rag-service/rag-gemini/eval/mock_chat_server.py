"""Chatbot THẬT (BGE-M3 + FAISS, backend_gemini) với LLM GIẢ, để nghiệm thu trình duyệt khi chưa có khóa Gemini.

  python eval/mock_chat_server.py --port 18000 --java http://127.0.0.1:18080            # LLM GIẢ (mặc định)
  python eval/mock_chat_server.py --llm gemini --model gemini-3.5-flash-lite             # Gemini THẬT

Mặc định KHÔNG phải Gemini thật: câu trả lời do mock sinh theo prompt. `--llm gemini` dùng Gemini thật với khóa
GOOGLE_API_KEY lấy từ BIẾN MÔI TRƯỜNG của tiến trình (thiếu → thoát mã 2, không đọc khóa từ .env, không gọi gì).
Chỉ nghe 127.0.0.1. Dùng với eval/fake_java_server.py.
"""
import argparse
import json
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")


class DemoMock:
    """simulate_error: mã HTTP giả lập cho lượt TRẢ LỜI (kiểm đường chẩn đoán lỗi của runner); None = không lỗi."""
    def __init__(self, simulate_error=None):
        self.simulate_error = simulate_error

    def generate(self, prompt, history=None):
        if self.simulate_error and "TRẢ LỜI (JSON format)" not in prompt:
            from llm_provider import LLMProviderError
            names = {404: "NOT_FOUND", 429: "RESOURCE_EXHAUSTED", 403: "PERMISSION_DENIED"}
            raise LLMProviderError("Gemini", "ClientError", self.simulate_error, names.get(self.simulate_error, ""))
        if "TRẢ LỜI (JSON format)" in prompt:
            user = prompt.split("HỘI THOẠI VÀ CÂU HỎI:")[1].split("CÁC CHUYÊN KHOA CÓ SẴN")[0].lower()
            asking = "đặt lịch" in user or "gặp bác sĩ" in user
            return json.dumps({"is_asking_for_doctor": asking, "recommended_specialties": ["Nội tổng quát"] if asking else [],
                               "reasoning": "giả"})
        parts = []
        if "DỊCH VỤ GỢI Ý" in prompt:
            section = prompt.split("DỊCH VỤ GỢI Ý:")[1].split("DỊCH VỤ & GÓI KHÁM CÓ SẴN")[0]
            names = re.findall(r"^- (.+?) \(", section, flags=re.M)
            parts.append("Phòng khám có " + ", ".join(names[:2]) + ". Bạn xem giá dự kiến và giờ còn trống bên dưới, "
                         "rồi bấm mở màn đặt lịch để chọn giờ nhé (mình chưa đặt lịch giúp bạn).")
        if "[S1]" in prompt:
            parts.append("Theo tài liệu tham khảo, thông tin này có trong phần được trích [S1].")
        return " ".join(parts) or "Mình chưa tìm thấy thông tin này trong tài liệu tham khảo của phòng khám."


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=18000)
    ap.add_argument("--java", default="http://127.0.0.1:18080")
    ap.add_argument("--llm", choices=("mock", "gemini"), default="mock")
    ap.add_argument("--model", default="gemini-3.5-flash-lite")
    ap.add_argument("--simulate-error", type=int, default=None, help="chỉ với --llm mock: giả lập lỗi HTTP của Gemini")
    a = ap.parse_args()
    if a.llm == "gemini" and not os.environ.get("GOOGLE_API_KEY"):
        print("NOT RUN: chưa có GOOGLE_API_KEY trong biến môi trường của tiến trình.", flush=True)
        sys.exit(2)
    keep = "GOOGLE_API_KEY" if a.llm == "gemini" else None
    for k in ("GOOGLE_API_KEY", "DEEPSEEK_API_KEY", "OPENAI_API_KEY", "AZURE_CHAT_API_KEY", "AZURE_EMBEDDING_API_KEY",
              "AZURE_CHAT_ENDPOINT", "AZURE_EMBEDDING_ENDPOINT"):
        if k != keep:
            os.environ[k] = ""
    os.environ["AUTO_SELECT_LLM"] = "gemini" if a.llm == "gemini" else "none"
    os.environ["GEMINI_MODEL"] = a.model
    os.environ["BACKEND_API_URL"] = a.java
    os.environ.setdefault("HF_HUB_OFFLINE", "1")
    import backend_gemini as be
    import uvicorn
    if a.llm == "mock":
        be.ai_model = DemoMock(a.simulate_error)
    elif not be.ai_model:
        sys.exit(f"Chưa khởi tạo được Gemini: {be.INIT_ERRORS.get('llm', 'không rõ')}")
    if not be.vector_db:
        sys.exit(f"Chưa nạp được chỉ mục: {be.INIT_ERRORS}")
    label = "LLM GIẢ" if a.llm == "mock" else f"GEMINI THẬT ({getattr(be.ai_model, 'model_name', '?')})"
    print(f"Chatbot ({label}) tại 127.0.0.1:{a.port}, Java={a.java}, mode={be.RETRIEVAL_MODE}", flush=True)
    uvicorn.run(be.app, host="127.0.0.1", port=a.port, log_level="warning")


if __name__ == "__main__":
    main()
