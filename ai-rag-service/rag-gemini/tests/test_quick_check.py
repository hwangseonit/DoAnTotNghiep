"""eval/gemini_quick_check.py chạy ĐẦU-CUỐI (tiến trình con) với SDK google-genai thật trỏ vào máy chủ HTTP giả cục bộ
(GOOGLE_GEMINI_BASE_URL=http://127.0.0.1:<cổng>). Không ra mạng, khóa là chuỗi giả. Mỗi ca khởi động một tiến trình con (nạp BGE-M3).
"""
import json
import os
import subprocess
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
PY = sys.executable
FAKE_KEY = "KHOA-GIA-KHONG-PHAI-KHOA-THAT-123"


def ok_body(text="OK [S1]"):
    return {"candidates": [{"content": {"role": "model", "parts": [{"text": text}]}, "finishReason": "STOP"}],
            "usageMetadata": {"promptTokenCount": 10, "candidatesTokenCount": 3, "totalTokenCount": 13}}


class Server:
    def __init__(self, behaviour):
        self.behaviour, self.requests = behaviour, []
        outer = self

        class H(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def do_POST(self):
                n = int(self.headers.get("Content-Length") or 0)
                body = json.loads(self.rfile.read(n) or b"{}")
                outer.requests.append(body)
                code, payload = outer.behaviour(body)
                raw = json.dumps(payload).encode()
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), H)
        self.url = f"http://127.0.0.1:{self.httpd.server_address[1]}"
        threading.Thread(target=self.httpd.serve_forever, daemon=True).start()

    def close(self):
        self.httpd.shutdown()


def run_check(server):
    env = dict(os.environ, GOOGLE_API_KEY=FAKE_KEY, GOOGLE_GEMINI_BASE_URL=server.url, HF_HUB_OFFLINE="1", PYTHONUTF8="1")
    p = subprocess.run([PY, "eval/gemini_quick_check.py"], cwd=ROOT, env=env, capture_output=True, text=True, timeout=300,
                       encoding="utf-8")
    return p.returncode, p.stdout + p.stderr


def prompt_text(body):
    return body["contents"][0]["parts"][0]["text"]


def test_all_ok_exits_zero_and_never_prints_key_or_prompt():
    def behave(body):
        t = prompt_text(body)
        return 200, ok_body("Theo tài liệu: NT-proBNP > 450 [S1]" if "[S1]" in t else ("OK" if len(t) < 200 else "Phòng khám có gói bạn hỏi, mời xem giá dự kiến bên dưới."))
    s = Server(behave)
    try:
        code, out = run_check(s)
    finally:
        s.close()
    assert code == 0, out[-1500:]
    assert out.count("PASS S1") == 1 and out.count("PASS S2") == 1 and out.count("PASS S3") == 1
    assert "có thể chạy lại cả bộ trình duyệt" in out
    assert FAKE_KEY not in out and "THÔNG TIN Y HỌC" not in out and "CÂU HỎI HIỆN TẠI" not in out
    # cấu hình gọi gửi đi đúng như backend: temperature/maxOutputTokens từ .env, model ở đường dẫn
    gen = [r for r in s.requests if r.get("generationConfig")]
    assert gen and gen[-1]["generationConfig"]["maxOutputTokens"] > 0 and "temperature" in gen[-1]["generationConfig"]


def test_ping_failure_reports_filtered_api_key_invalid_and_stops():
    def behave(body):
        return 400, {"error": {"code": 400, "message": "API key not valid. Please pass a valid API key.", "status": "INVALID_ARGUMENT",
                               "details": [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "API_KEY_INVALID"}]}}
    s = Server(behave)
    try:
        code, out = run_check(s)
    finally:
        s.close()
    assert code == 1, out[-1500:]
    assert "FAIL S1" in out and "INVALID_ARGUMENT, reason=API_KEY_INVALID, category=api_key_invalid" in out
    assert "S2" not in out.split("S1 lỗi")[0].replace("FAIL S1", "") or "FAIL S2" not in out
    assert "Please pass" not in out and FAKE_KEY not in out and "CHƯA chạy cả bộ trình duyệt" in out


def test_b1_prompt_failure_is_bisected_without_leaking():
    """Ping đạt nhưng prompt dài của B1 bị từ chối 400 (giả lập 'đầu vào quá dài'): script phải chia nhỏ và nêu nguyên nhân."""
    def behave(body):
        t = prompt_text(body)
        if len(t) > 3000:
            return 400, {"error": {"code": 400, "status": "INVALID_ARGUMENT",
                                   "message": "The input token count exceeds the maximum number of tokens allowed SENTINEL-THAN"}}
        return 200, ok_body("Theo tài liệu [S1]" if "[S1]" in t else ("OK" if len(t) < 200 else "Phòng khám có gói bạn hỏi, mời xem giá dự kiến bên dưới."))
    s = Server(behave)
    try:
        code, out = run_check(s)
    finally:
        s.close()
    assert code == 1, out[-1800:]
    assert "PASS S1" in out and "FAIL S2" in out and "category=input_too_long" in out
    assert "Chia nhỏ ca B1" in out and "PASS V5 prompt cắt còn 1500 ký tự" in out
    assert "FAIL V1" in out and "FAIL V4" in out   # prompt dài vẫn lỗi dù đổi cấu hình → không phải do cấu hình sinh
    assert "SENTINEL-THAN" not in out and FAKE_KEY not in out and "THÔNG TIN Y HỌC" not in out
