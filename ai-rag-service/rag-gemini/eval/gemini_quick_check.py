"""Kiểm NHANH Gemini thật (vài giây) trước khi chạy cả bộ trình duyệt. Khóa lấy từ GOOGLE_API_KEY của TIẾN TRÌNH.

  $env:GOOGLE_API_KEY = Read-Host "Nhập khóa Gemini"
  python eval/gemini_quick_check.py [--model gemini-3.5-flash-lite] [--out file.json]

Ba bước, đều đi qua đúng đường của backend (backend_gemini.chat → GeminiProvider(GEMINI_MODEL, TEMPERATURE, MAX_TOKENS)),
cùng cấu hình với eval/live_gemini_check.py và với ca B1 của trình duyệt:
  S1 ping            : một câu cực ngắn → khóa và model có dùng được không.
  S2 hình dạng B1     : "Cho tôi hỏi gói khám tổng quát nâng cao" với danh mục gói giả → đúng prompt dài của B1.
  S3 hình dạng live   : câu có căn cứ (NT-proBNP) như live_gemini_check G1 → có [S#] hợp lệ.
Nếu S2 lỗi mà S1 đạt, tự chia nhỏ (cùng prompt nhưng bỏ cấu hình sinh / giới hạn token / cắt ngắn) để biết yếu tố nào gây lỗi.
Chỉ in: mã nguyên nhân ĐÃ LỌC (loại lỗi, mã HTTP, trạng thái, reason=, category=, field=), độ dài, thời gian. KHÔNG in khóa, prompt,
phản hồi hay thân phản hồi lỗi. Dữ liệu giả, không gọi Java, không lưu lịch sử. Thiếu khóa → NOT RUN, mã 2.
"""
import argparse
import json
import os
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")

FAKE_CATALOG = [
    {"id": 10, "code": "G10", "name": "Gói khám tổng quát nâng cao", "type": "DICH_VU", "price": 270000,
     "description": "Gói giả để kiểm thử", "versionId": 100, "salesOpen": True, "kind": "package"},
    {"id": 6, "code": "G6", "name": "Gói khám sức khỏe cơ bản", "type": "DICH_VU", "price": 450000,
     "description": "Gói giả để kiểm thử", "versionId": 60, "salesOpen": True, "kind": "package"},
]
Q_B1 = "Cho tôi hỏi gói khám tổng quát nâng cao"
Q_G1 = "Giá trị NT-proBNP nào gợi ý chẩn đoán suy tim cấp ở người dưới 55 tuổi?"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="gemini-3.5-flash-lite")
    ap.add_argument("--out", default=None)
    a = ap.parse_args()
    if not os.environ.get("GOOGLE_API_KEY"):
        print("NOT RUN: chưa có GOOGLE_API_KEY trong biến môi trường của tiến trình (không đọc khóa từ .env).")
        sys.exit(2)
    for k in ("DEEPSEEK_API_KEY", "OPENAI_API_KEY", "AZURE_CHAT_API_KEY", "AZURE_EMBEDDING_API_KEY", "AZURE_CHAT_ENDPOINT",
              "AZURE_EMBEDDING_ENDPOINT"):
        os.environ[k] = ""
    os.environ.update({"AUTO_SELECT_LLM": "gemini", "GEMINI_MODEL": a.model, "BACKEND_API_URL": "http://fake-java.invalid"})
    os.environ.setdefault("HF_HUB_OFFLINE", "1")
    import backend_gemini as be
    from llm_provider import gemini_error_detail
    from fastapi.testclient import TestClient

    llm = be.ai_model
    if llm is None:
        sys.exit(f"Chưa khởi tạo được Gemini: {be.INIT_ERRORS.get('llm', 'không rõ')}")
    be.SERVICE_CACHE = [dict(x) for x in FAKE_CATALOG]
    be.schedule_cache.clear()

    # bọc generate để biết lỗi đã làm sạch + giữ prompt (chỉ trong bộ nhớ) của lượt lỗi, không in ra
    state = {"last_error": None, "last_prompt": None, "calls": 0}
    orig = llm.generate

    def spy(prompt, history=None):
        state["calls"] += 1
        try:
            return orig(prompt, history or [])
        except Exception as e:  # noqa: BLE001
            state["last_error"], state["last_prompt"] = str(e), prompt
            raise
    llm.generate = spy

    import google.genai as genai_sdk
    out = {"model": llm.model_name, "temperature": llm.temperature, "max_tokens": llm.max_tokens,
           "sdk": getattr(genai_sdk, "__version__", "?"), "key_length": len(os.environ["GOOGLE_API_KEY"]), "steps": []}
    print(f"Cấu hình: model={out['model']} temperature={out['temperature']} max_tokens={out['max_tokens']} "
          f"google-genai={out['sdk']} độ dài khóa={out['key_length']}")
    print("Cấu hình gọi của B1 = của live_gemini_check = của bước này: cùng GeminiProvider(GEMINI_MODEL, TEMPERATURE, MAX_TOKENS), "
          "chỉ khác nội dung prompt.")

    def step(name, fn):
        t0 = time.perf_counter()
        before = len(llm.calls)
        ok, detail = False, ""
        try:
            ok, detail = fn()
        except Exception as e:  # noqa: BLE001
            detail = f"ngoại lệ không mong đợi: {type(e).__name__}"
        ms = round((time.perf_counter() - t0) * 1000)
        u = llm.usage_summary(before)
        rec = {"step": name, "pass": bool(ok), "detail": detail, "ms": ms, "llm_calls": u["calls"], "tokens": u["total_tokens"]}
        out["steps"].append(rec)
        print(f"{'PASS' if ok else 'FAIL'} {name} — {detail} [{ms} ms, token={u['total_tokens']}]")
        return ok

    def s1():
        try:
            r = orig("Trả lời đúng một từ: OK", [])
            return bool(r and r.strip()), f"phản hồi {len(r)} ký tự"
        except Exception as e:  # noqa: BLE001
            return False, str(e)

    client = TestClient(be.app)

    def chat(q):
        return client.post("/api/chat", json={"message": q, "conversation_history": [], "conversation_id": None,
                                               "user_id": None, "token": None}).json()

    def s2():
        j = chat(Q_B1)
        failed = "sự cố khi xử lý" in j["response"]
        return (not failed and len(j["response"]) > 20,
                f"phản hồi {len(j['response'])} ký tự, gợi ý {len(j['recommended_services'])} gói"
                if not failed else f"LLM lỗi: {state['last_error']}")

    def s3():
        j = chat(Q_G1)
        failed = "sự cố khi xử lý" in j["response"]
        ok = (not failed) and j["grounded"] and bool(j["sources"]) and not j["invalid_citations"]
        return ok, (f"grounded={j['grounded']}, nguồn trích={[s['id'] for s in j['sources']]}, mã sai={j['invalid_citations']}"
                    if not failed else f"LLM lỗi: {state['last_error']}")

    r1 = step("S1 ping (khóa + model)", s1)
    r2 = step("S2 hình dạng B1 (hỏi gói khám)", s2) if r1 else False
    if not r1:
        print("→ S1 lỗi: nguyên nhân nằm ở khóa/model/quyền/hạn mức, chưa cần xét prompt. Dừng.")
    r3 = step("S3 hình dạng live_gemini_check (có căn cứ)", s3) if r1 else False

    if r1 and not r2 and state["last_prompt"]:
        print("--- Chia nhỏ ca B1 (cùng prompt, chỉ đổi cấu hình; chỉ in mã đã lọc):")
        from google.genai import types
        prompt = state["last_prompt"]
        variants = {
            "V1 bỏ toàn bộ cấu hình sinh": None,
            "V2 chỉ max_output_tokens": types.GenerateContentConfig(max_output_tokens=llm.max_tokens),
            "V3 chỉ temperature": types.GenerateContentConfig(temperature=llm.temperature),
            "V4 đủ cấu hình như backend": types.GenerateContentConfig(temperature=llm.temperature, max_output_tokens=llm.max_tokens),
        }
        for name, cfg in variants.items():
            def run(cfg=cfg, p=prompt):
                try:
                    kw = {"model": llm.model_name, "contents": p}
                    if cfg is not None:
                        kw["config"] = cfg
                    r = llm.client.models.generate_content(**kw)
                    return bool(r.text), f"phản hồi {len(r.text or '')} ký tự"
                except Exception as e:  # noqa: BLE001
                    code = getattr(e, "code", None)
                    return False, f"{type(e).__name__} (mã {code}) — {gemini_error_detail(e)}"
            step(name, run)
        step("V5 prompt cắt còn 1500 ký tự", lambda: _try_text(llm, prompt[:1500], gemini_error_detail))
        out["prompt_length"] = len(prompt)
        print(f"(độ dài prompt B1: {len(prompt)} ký tự)")

    out["all_pass"] = bool(r1 and r2 and r3)
    print("KẾT QUẢ:", "PASS — có thể chạy lại cả bộ trình duyệt" if out["all_pass"] else "FAIL — xem mã nguyên nhân ở trên, CHƯA chạy cả bộ trình duyệt")
    if a.out:
        Path(a.out).parent.mkdir(parents=True, exist_ok=True)
        Path(a.out).write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
    sys.exit(0 if out["all_pass"] else 1)


def _try_text(llm, p, detail_fn):
    try:
        r = llm.client.models.generate_content(model=llm.model_name, contents=p)
        return bool(r.text), f"phản hồi {len(r.text or '')} ký tự"
    except Exception as e:  # noqa: BLE001
        return False, f"{type(e).__name__} (mã {getattr(e, 'code', None)}) — {detail_fn(e)}"


if __name__ == "__main__":
    main()
