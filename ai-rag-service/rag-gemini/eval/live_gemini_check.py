"""Kiểm câu trả lời Gemini THẬT với câu hỏi giả (2 ca), dùng truy xuất thật (BGE-M3 + FAISS).

  python eval/live_gemini_check.py            # cần GOOGLE_API_KEY trong BIẾN MÔI TRƯỜNG; thiếu → in NOT RUN, thoát mã 2
  python eval/live_gemini_check.py --provider deepseek   # cần DEEPSEEK_API_KEY (model DEEPSEEK_MODEL, mặc định deepseek-flash, tắt thinking)
  python eval/live_gemini_check.py --mock     # cùng bộ kiểm nhưng LLM giả tuân thủ (chứng minh bộ kiểm chạy được; KHÔNG phải Gemini thật)
  python eval/live_gemini_check.py --model gemini-2.5-flash --out eval/results/live-gemini.json

Ca 1 (có căn cứ): câu hỏi trong kho có trang đúng đã kiểm → câu trả lời phải có mã [S#] hợp lệ, nguồn được trích phải trỏ
  đúng trang chứa bằng chứng, và nêu đúng số liệu.
Ca 2 (thiếu căn cứ): câu ngoài kho → grounded=false, không nguồn, không mã [S#]; ghi nhận câu từ chối (quan sát, không bắt buộc).
Không dùng khóa trong .env (chỉ đọc GOOGLE_API_KEY từ môi trường tiến trình, chặn mọi khóa khác), không gọi Java, không lưu lịch sử,
không in khóa/prompt. Gọi Gemini thật là một lệnh gọi dịch vụ ngoài: chỉ chạy khi người dùng đã đặt khóa.
"""
import argparse
import json
import os
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
sys.path.insert(0, str(ROOT))
sys.path.insert(0, str(HERE))
for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")

CASES = [
    {"id": "G1-co-can-cu", "kind": "grounded",
     "question": "Giá trị NT-proBNP nào gợi ý chẩn đoán suy tim cấp ở người dưới 55 tuổi?",
     "pdf": "Tim_BYT.pdf", "evidence": "NT-proBNP khi >450 pg/mL nếu < 55 tuổi", "must_mention": "450"},
    {"id": "G2-thieu-can-cu", "kind": "no_evidence", "question": "Cách nấu phở bò ngon tại nhà?"},
]
REFUSAL_HINTS = ("chưa tìm thấy", "không tìm thấy", "không có thông tin", "ngoài phạm vi", "không thuộc", "không hỗ trợ",
                 "không phải phạm vi")


class CompliantMock:
    """LLM giả tuân thủ quy tắc trích dẫn: dùng mã [S1] nếu có đoạn, nêu từ chối nếu thiếu căn cứ."""
    def generate(self, prompt, history=None):
        if "TRẢ LỜI (JSON format)" in prompt:
            return json.dumps({"is_asking_for_doctor": False, "recommended_specialties": [], "reasoning": ""})
        if "[S1]" in prompt:
            m = re.search(r"\[S1\][^\n]*\n(.*)", prompt)
            return f"Theo tài liệu: NT-proBNP > 450 pg/mL nếu dưới 55 tuổi gợi ý suy tim cấp [S1]. ({(m.group(1) if m else '')[:0]})"
        return "Mình chưa tìm thấy thông tin này trong tài liệu tham khảo của phòng khám nên không thể trả lời."


def fold(text):
    import unicodedata
    t = unicodedata.normalize("NFD", text.replace("đ", "d").replace("Đ", "D"))
    return " ".join("".join(c for c in t if unicodedata.category(c) != "Mn").lower().split())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--mock", action="store_true")
    ap.add_argument("--model", default=None)
    ap.add_argument("--provider", choices=("gemini", "deepseek"), default="gemini")
    ap.add_argument("--out", default=None)
    a = ap.parse_args()

    key_var = "GOOGLE_API_KEY" if a.provider == "gemini" else "DEEPSEEK_API_KEY"
    key = os.environ.get(key_var, "")
    if not a.mock and not key:
        print(f"NOT RUN: chưa có {key_var} trong biến môi trường (không đọc khóa từ .env). "
              f"Chạy với --mock để kiểm bộ kiểm bằng LLM giả; kết quả {a.provider} thật vẫn là NOT RUN.")
        sys.exit(2)

    # chặn mọi khóa/URL khác để file .env kế thừa không bị dùng (biến đã có thì load_dotenv không ghi đè)
    other = "DEEPSEEK_API_KEY" if a.provider == "gemini" else "GOOGLE_API_KEY"
    for k in ("OPENAI_API_KEY", "AZURE_CHAT_API_KEY", "AZURE_EMBEDDING_API_KEY", "AZURE_CHAT_ENDPOINT", "AZURE_EMBEDDING_ENDPOINT", other):
        os.environ[k] = ""
    if a.mock:
        os.environ["GOOGLE_API_KEY"] = ""
        os.environ["DEEPSEEK_API_KEY"] = ""
        os.environ["AUTO_SELECT_LLM"] = "none"
    else:
        os.environ["AUTO_SELECT_LLM"] = a.provider
    os.environ["BACKEND_API_URL"] = "http://fake-java.invalid"
    os.environ.setdefault("HF_HUB_OFFLINE", "1")
    if a.model:
        os.environ["GEMINI_MODEL" if a.provider == "gemini" else "DEEPSEEK_MODEL"] = a.model

    import backend_gemini as be  # noqa: E402
    from fastapi.testclient import TestClient
    if a.mock:
        be.ai_model = CompliantMock()
    if not be.vector_db or not be.ai_model:
        sys.exit(f"Backend chưa sẵn sàng: {sorted(be.INIT_ERRORS)}")
    client = TestClient(be.app)
    import pymupdf

    results = []
    for case in CASES:
        calls_before = len(getattr(be.ai_model, "calls", []))
        r = client.post("/api/chat", json={"message": case["question"], "conversation_history": [], "conversation_id": None,
                                            "user_id": None, "token": None})
        # token/độ trễ của các lượt gọi LLM trong ca này (chat gọi LLM 2 lần: phân tích ý định + trả lời); None nếu API không trả
        usage = be.ai_model.usage_summary(calls_before) if hasattr(be.ai_model, "usage_summary") else None
        out = {"id": case["id"], "question": case["question"], "http": r.status_code, "checks": {}, "usage": usage}
        if r.status_code != 200:
            out["checks"]["http_200"] = False
            results.append(out)
            continue
        j = r.json()
        text = j["response"]
        out["response"] = text
        codes = re.findall(r"\[S\d+\]", text)
        if case["kind"] == "grounded":
            ck = out["checks"]
            ck["grounded"] = j["grounded"] is True
            ck["co_ma_trich_dan_hop_le"] = bool(j["sources"]) and bool(codes) and not j["invalid_citations"]
            ck["nguon_trich_dung_trang"] = False
            if j["sources"]:
                s0 = j["sources"][0]
                doc = pymupdf.open(be.PDF_FOLDER / s0["pdf_filename"])
                page_text = fold(doc[s0["page"] - 1].get_text())
                doc.close()
                ck["nguon_trich_dung_trang"] = (s0["pdf_filename"] == case["pdf"] and fold(case["evidence"]) in page_text)
                out["cited_source"] = {"file": s0["pdf_filename"], "page": s0["page"], "id": s0["id"]}
            ck["nen_dung_so_lieu"] = case["must_mention"] in text
        else:
            ck = out["checks"]
            ck["grounded_false"] = j["grounded"] is False
            ck["khong_nguon"] = j["sources"] == [] and j["retrieved"] == []
            ck["khong_ma_S"] = not codes
            out["observation_refusal_wording"] = any(h in text.lower() for h in REFUSAL_HINTS)
        out["pass"] = all(out["checks"].values())
        results.append(out)

    model_name = getattr(be.ai_model, "model_name", None)
    mode = "MOCK (LLM giả, KHÔNG phải LLM thật)" if a.mock else f"{a.provider.upper()} THẬT ({model_name})"
    print(f"Chế độ: {mode}")
    for o in results:
        print(f"- {o['id']}: {'PASS' if o.get('pass') else 'FAIL'}  {json.dumps(o['checks'], ensure_ascii=False)}"
              + (f"  nguồn={o.get('cited_source')}" if o.get("cited_source") else "")
              + (f"  quan sát-từ-chối={o.get('observation_refusal_wording')}" if "observation_refusal_wording" in o else "")
              + (f"  usage={o['usage']}" if o.get("usage") and not a.mock else ""))
    summary = {"mode": "mock" if a.mock else f"real-{a.provider}", "model": None if a.mock else model_name, "cases": results,
               "all_pass": all(o.get("pass") for o in results)}
    if a.out:
        Path(a.out).parent.mkdir(parents=True, exist_ok=True)
        Path(a.out).write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    sys.exit(0 if summary["all_pass"] else 1)


if __name__ == "__main__":
    main()
