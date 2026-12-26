"""Hỏi thật hai câu trong một cuộc trò chuyện MỚI để xem chatbot xưng tên phòng khám nào.

  $env:GOOGLE_API_KEY = Read-Host "Nhập khóa Gemini"      # khóa lấy từ BIẾN MÔI TRƯỜNG của tiến trình
  python eval/clinic_name_check.py

Câu 1 "Chào bạn" (chưa có lịch sử), câu 2 "Bạn là trợ lý của phòng khám nào?" (kèm lịch sử câu 1). Đạt khi cả hai trả lời có
"Thông Minh" và không có "Thái Hà". Không lưu lịch sử (user_id rỗng), không gọi Java, không ghi DB. Thiếu khóa → NOT RUN, mã 2.
"""
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")


def main():
    if not os.environ.get("GOOGLE_API_KEY"):
        print("NOT RUN: chưa có GOOGLE_API_KEY trong biến môi trường của tiến trình (không đọc khóa từ .env).")
        sys.exit(2)
    for k in ("DEEPSEEK_API_KEY", "OPENAI_API_KEY", "AZURE_CHAT_API_KEY", "AZURE_EMBEDDING_API_KEY", "AZURE_CHAT_ENDPOINT",
              "AZURE_EMBEDDING_ENDPOINT"):
        os.environ[k] = ""
    os.environ.update({"AUTO_SELECT_LLM": "gemini", "BACKEND_API_URL": "http://fake-java.invalid"})
    os.environ.setdefault("HF_HUB_OFFLINE", "1")
    import backend_gemini as be
    from fastapi.testclient import TestClient
    if be.ai_model is None:
        sys.exit(f"Chưa khởi tạo được Gemini: {be.INIT_ERRORS.get('llm', 'không rõ')}")
    c = TestClient(be.app)

    def ask(msg, hist):
        r = c.post("/api/chat", json={"message": msg, "conversation_history": hist, "conversation_id": None,
                                      "user_id": None, "token": None})
        return r.status_code, (r.json().get("response", "") if r.status_code == 200 else "")

    q1, q2 = "Chào bạn", "Bạn là trợ lý của phòng khám nào?"
    s1, a1 = ask(q1, [])
    s2, a2 = ask(q2, [{"role": "user", "content": q1}, {"role": "assistant", "content": a1}])
    ok = True
    print(f"Model: {getattr(be.ai_model, 'model_name', '?')} | tên cấu hình: {be.CLINIC_NAME}")
    for i, (q, s, a) in enumerate(((q1, s1, a1), (q2, s2, a2)), 1):
        good = s == 200 and "Thông Minh" in a and "Thái Hà" not in a
        ok &= good
        print(f"{'PASS' if good else 'FAIL'} câu {i} «{q}» (HTTP {s}): {' '.join(a.split())[:300]}")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
