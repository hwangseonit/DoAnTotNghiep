"""Kiểm API danh mục / giá / giờ còn chỗ của backend Java ĐANG CHẠY bằng chính hàm của chatbot (CHỈ GET công khai).

  python eval/check_java_catalog.py --java http://127.0.0.1:8080 --jar <đường dẫn JAR> --out evidence.json

Không đăng nhập, không POST/PUT, không ghi pk_local. Đối chiếu: /api/packages, /api/specialty-services,
/api/appointments/service-availability với load_services_from_backend() và get_service_available_slots() của backend_gemini.
Dữ liệu trong pk_local là dữ liệu giả.
"""
import argparse
import hashlib
import json
import os
import sys
from datetime import date, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--java", default="http://127.0.0.1:8080")
    ap.add_argument("--jar", default=None)
    ap.add_argument("--out", default=None)
    a = ap.parse_args()

    for k in ("GOOGLE_API_KEY", "OPENAI_API_KEY", "AZURE_CHAT_API_KEY", "AZURE_EMBEDDING_API_KEY",
              "AZURE_CHAT_ENDPOINT", "AZURE_EMBEDDING_ENDPOINT"):
        os.environ[k] = ""
    os.environ["AUTO_SELECT_LLM"] = "none"
    os.environ["BACKEND_API_URL"] = a.java
    os.environ.setdefault("HF_HUB_OFFLINE", "1")
    import requests
    import backend_gemini as be

    res = {"java": a.java, "checks": []}

    def check(name, ok, detail=None):
        res["checks"].append({"name": name, "pass": bool(ok), "detail": detail})
        print(("PASS " if ok else "FAIL ") + name + (f" — {detail}" if detail else ""))

    if a.jar:
        res["jar_sha256"] = hashlib.sha256(Path(a.jar).read_bytes()).hexdigest()
        print("JAR sha256:", res["jar_sha256"])

    get = lambda path, **p: requests.get(a.java + path, params=p or None, timeout=10)
    r = get("/api/packages")
    pk = r.json().get("data") if r.status_code == 200 else None
    check("GET /api/packages 200 và là danh sách", r.status_code == 200 and isinstance(pk, list), f"HTTP {r.status_code}, {len(pk or [])} gói")
    pk = pk or []
    check("mỗi gói có id, name, price, salesOpen(bool), versionId",
          all(isinstance(g.get("id"), int) and g.get("name") and g.get("price") is not None
              and isinstance(g.get("salesOpen"), bool) and g.get("versionId") is not None for g in pk))
    r = get("/api/specialty-services")
    sp = r.json().get("data") if r.status_code == 200 else None
    check("GET /api/specialty-services 200 và là danh sách", r.status_code == 200 and isinstance(sp, list), f"HTTP {r.status_code}, {len(sp or [])} mục")
    sp = sp or []
    check("mỗi mục có type DICH_VU|XET_NGHIEM và salesOpen(bool)",
          all(x.get("type") in ("DICH_VU", "XET_NGHIEM") and isinstance(x.get("salesOpen"), bool) for x in sp))
    res["packages"] = [{"id": g["id"], "salesOpen": g["salesOpen"], "price": g["price"]} for g in pk]
    res["specialty"] = [{"id": x["id"], "type": x["type"], "salesOpen": x["salesOpen"], "price": x.get("price")} for x in sp]

    # --- hàm tải danh mục của chatbot: chỉ mục salesOpen=true ---
    items = be.load_services_from_backend()
    want = {g["id"] for g in pk if g["salesOpen"]} | {x["id"] for x in sp if x["salesOpen"]}
    got = {i["id"] for i in items}
    check("load_services_from_backend: đúng tập mục salesOpen=true", got == want, f"{len(got)} mục; API mở {len(want)}")
    check("mục đóng bán không lọt vào danh mục chatbot",
          not ({g["id"] for g in pk if not g["salesOpen"]} | {x["id"] for x in sp if not x["salesOpen"]}) & got)
    kinds = {i["id"]: i["kind"] for i in items}
    check("phân loại: gói=package; DICH_VU=service; XET_NGHIEM=lab",
          all(kinds[g["id"]] == "package" for g in pk if g["salesOpen"])
          and all(kinds[x["id"]] == ("lab" if x["type"] == "XET_NGHIEM" else "service") for x in sp if x["salesOpen"]))

    # --- giờ còn chỗ ---
    tomorrow = (date.today() + timedelta(days=1)).isoformat()
    for it in items:
        r = get("/api/appointments/service-availability", serviceId=it["id"], date=tomorrow)
        body = r.json() if r.headers.get("content-type", "").startswith("application/json") else {}
        parsed = be.parse_service_availability(body, it["id"], tomorrow) if r.status_code == 200 else None
        check(f"[{it['kind']} #{it['id']}] service-availability 200 và đúng hợp đồng", r.status_code == 200 and parsed is not None,
              f"HTTP {r.status_code}, {sum(len(g['available_times']) for g in parsed or [])} giờ ngày {tomorrow}")
        if r.status_code == 200 and isinstance(body.get("data"), dict) and it["price"] is not None:
            check(f"[{it['kind']} #{it['id']}] giá trong availability khớp danh mục (giá chỉ là dự kiến)",
                  float(body["data"].get("price", -1)) == float(it["price"]), f"{body['data'].get('price')} vs {it['price']}")
        be.schedule_cache.clear()
        slots, status = be.get_service_available_slots(it["id"], limit_days=7)
        check(f"[{it['kind']} #{it['id']}] chatbot lấy giờ 7 ngày", status == "ok", f"status={status}, {len(slots)} ngày có giờ")
        res.setdefault("slots_days", {})[it["id"]] = [s["date"] for s in slots]

    closed = [g for g in pk if not g["salesOpen"]] + [x for x in sp if not x["salesOpen"]]
    for c in closed:
        r = get("/api/appointments/service-availability", serviceId=c["id"], date=tomorrow)
        code = (r.json() or {}).get("data") if r.headers.get("content-type", "").startswith("application/json") else None
        check(f"[đóng #{c['id']}] service-availability 409 NOT_ON_SALE", r.status_code == 409 and code in be.NOT_ON_SALE_CODES, f"HTTP {r.status_code} {code}")
        be.schedule_cache.clear()
        _, status = be.get_service_available_slots(c["id"], limit_days=7)
        check(f"[đóng #{c['id']}] chatbot báo status=closed", status == "closed", status)

    res["all_pass"] = all(c["pass"] for c in res["checks"])
    print("TỔNG:", "PASS" if res["all_pass"] else "FAIL", f"({sum(c['pass'] for c in res['checks'])}/{len(res['checks'])})")
    if a.out:
        Path(a.out).parent.mkdir(parents=True, exist_ok=True)
        Path(a.out).write_text(json.dumps(res, ensure_ascii=False, indent=2), encoding="utf-8")
    sys.exit(0 if res["all_pass"] else 1)


if __name__ == "__main__":
    main()
