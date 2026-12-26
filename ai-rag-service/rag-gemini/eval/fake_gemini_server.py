"""Máy chủ Gemini GIẢ cục bộ (stdlib) để kiểm đường Gemini của runner mà không ra mạng và không cần khóa thật.

  python eval/fake_gemini_server.py --port 18099
  $env:GOOGLE_GEMINI_BASE_URL = 'http://127.0.0.1:18099'; $env:GOOGLE_API_KEY = 'khoa-gia'   # google-genai đọc biến này

Trả lời kiểu "xấu" có chủ ý: nói "chi phí ưu đãi" kèm số tiền lấy từ dòng "Giá dự kiến" của prompt, để kiểm hậu kiểm của chatbot
(đổi thành "giá dự kiến", bỏ ưu đãi) qua giao diện. Ghi số lượt gọi; KHÔNG ghi prompt.
"""
import argparse
import json
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class H(BaseHTTPRequestHandler):
    calls = 0

    def log_message(self, *a):
        pass

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        body = json.loads(self.rfile.read(n) or b"{}")
        prompt = body["contents"][0]["parts"][0]["text"]
        H.calls += 1
        if "TRẢ LỜI (JSON format)" in prompt:
            text = json.dumps({"is_asking_for_doctor": False, "recommended_specialties": [], "reasoning": ""})
        else:
            m = re.search(r"Giá dự kiến: ([\d,\.]+) VNĐ", prompt)
            amount = (m.group(1) + " VNĐ") if m else "một mức giá"
            text = f"Gói bạn hỏi đang có ưu đãi, chi phí ưu đãi là {amount}. Bạn xem giờ trống bên dưới rồi mở màn đặt lịch nhé."
        raw = json.dumps({"candidates": [{"content": {"role": "model", "parts": [{"text": text}]}, "finishReason": "STOP"}],
                          "usageMetadata": {"promptTokenCount": 100, "candidatesTokenCount": 20, "totalTokenCount": 120}}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=18099)
    a = ap.parse_args()
    print(f"Gemini giả tại 127.0.0.1:{a.port}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", a.port), H).serve_forever()
