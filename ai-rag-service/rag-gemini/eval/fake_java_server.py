"""Java GIẢ cho nghiệm thu trình duyệt (dữ liệu giả, không đụng pk_local/Java thật). Chỉ stdlib.

  python eval/fake_java_server.py --port 18080

Có đủ các API mà chatbot và trang Gói Khám gọi: /api/packages, /api/specialty-services, /api/doctors,
/api/appointments/service-availability, /api/patients/relationships, /api/chat (lưu tin nhắn), mọi GET khác trả {"data": []}.
POST /api/appointments bị TỪ CHỐI (500) và ghi nhận "FORBIDDEN" — nghiệm thu dừng trước khi đặt lịch nên không được có request này.
Điều khiển cho kiểm thử: POST /__set {"id":10,"price":300000,"salesOpen":false}; GET /__log; POST /__reset.
"""
import argparse
import copy
import json
import threading
from datetime import date, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

LOCK = threading.Lock()


def pkg(i, name, price, open_):
    return {"id": i, "code": f"G{i}", "name": name, "type": "DICH_VU", "price": price, "description": "Gói giả để nghiệm thu",
            "salesOpen": open_, "version": 1, "versionId": i * 10, "active": True,
            "steps": [{"id": i * 100 + 1, "order": 1, "type": "TIEP_NHAN", "name": "Tiếp nhận (giả)", "roomNumber": "TN02"},
                      {"id": i * 100 + 2, "order": 2, "type": "KHAM", "name": "Khám tổng quát (giả)", "roomNumber": "101A"}],
            "components": []}


DEFAULT = {
    "packages": [pkg(6, "Gói khám sức khỏe cơ bản", 450000, True),
                 pkg(9, "Gói khám sức khỏe nhanh", 350000, False),
                 pkg(10, "Gói khám tổng quát nâng cao", 270000, True)],
    "log": [],
}
STATE = copy.deepcopy(DEFAULT)
DOCTORS = [{"id": 101, "fullName": "BS Giả Một", "position": "TS", "examinationFee": 150000,
            "departmentResponse": {"name": "Khoa Nội tổng quát"}, "degreeResponse": {"degreeId": 4}}]


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):  # im lặng
        pass

    def _send(self, code, body):
        raw = json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "*")
        self.send_header("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        try:
            return json.loads(self.rfile.read(n) or b"{}")
        except Exception:  # noqa: BLE001
            return {}

    def _record(self, tag=""):
        u = urlparse(self.path)
        with LOCK:
            STATE["log"].append({"method": self.command, "path": u.path, "query": u.query, "tag": tag})

    def do_OPTIONS(self):
        self._send(204, {})

    def do_GET(self):
        u = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        if u.path == "/__log":
            with LOCK:
                return self._send(200, STATE["log"])
        self._record()
        if u.path == "/api/packages":
            with LOCK:
                return self._send(200, {"data": STATE["packages"], "message": "success"})
        if u.path == "/api/specialty-services":
            return self._send(200, {"data": [], "message": "success"})
        if u.path == "/api/doctors":
            return self._send(200, {"data": DOCTORS, "message": "success"})
        if u.path == "/api/patients/relationships":
            return self._send(200, {"data": [{"id": 1, "fullName": "Người khám giả"}], "message": "success"})
        if u.path == "/api/appointments/service-availability":
            with LOCK:
                p = next((x for x in STATE["packages"] if str(x["id"]) == q.get("serviceId")), None)
            if p is None:
                return self._send(400, {"data": "APPT_400_SERVICE", "message": "Dịch vụ không hợp lệ"})
            if not p["salesOpen"]:
                return self._send(409, {"data": "APPT_409_PACKAGE_NOT_ON_SALE", "message": "Gói đang tạm ngừng nhận đặt lịch"})
            try:
                d = date.fromisoformat(q.get("date", ""))
            except ValueError:
                return self._send(400, {"data": "APPT_400_DATE", "message": "Ngày không hợp lệ"})
            today = date.today()
            in_window = today + timedelta(days=1) <= d <= today + timedelta(days=8)
            groups = [{"shift": "SANG", "availableTimes": ["07:00:00", "07:30:00", "08:00:00"]},
                      {"shift": "CHIEU", "availableTimes": ["13:00:00", "13:30:00"]}] if in_window else []
            return self._send(200, {"data": {"serviceId": p["id"], "date": d.isoformat(), "price": p["price"], "slotMinutes": 30,
                                             "capacity": 5, "groups": groups}, "message": "success"})
        return self._send(200, {"data": [], "message": "success"})

    def do_POST(self):
        u = urlparse(self.path)
        b = self._body()
        if u.path == "/__set":
            with LOCK:
                p = next(x for x in STATE["packages"] if x["id"] == b["id"])
                for k in ("price", "salesOpen"):
                    if k in b:
                        p[k] = b[k]
            return self._send(200, {"ok": True})
        if u.path == "/__reset":
            with LOCK:
                STATE.clear()
                STATE.update(copy.deepcopy(DEFAULT))
            return self._send(200, {"ok": True})
        if u.path == "/api/appointments":
            self._record("FORBIDDEN-booking-must-not-happen")
            return self._send(500, {"data": "TEST_FORBIDDEN", "message": "Không được đặt lịch trong nghiệm thu"})
        self._record()
        if u.path == "/api/chat":
            return self._send(200, {"conversationId": 555, "createNewAIConversation": b.get("conversationId") is None})
        return self._send(200, {"data": {}, "message": "success"})

    def do_PUT(self):
        self._body()
        self._record()
        self._send(200, {})


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=18080)
    a = ap.parse_args()
    print(f"Java giả (dữ liệu giả) tại 127.0.0.1:{a.port}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", a.port), H).serve_forever()
