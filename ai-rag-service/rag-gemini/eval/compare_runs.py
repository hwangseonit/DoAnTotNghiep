"""So sánh hai kết quả của run_eval.py theo TỪNG CÂU: câu nào tốt lên / tụt hạng, và câu nào có trang đúng thực sự
được đưa vào Gemini (đoạn có cosine >= ngưỡng) ở mỗi bên.

  python eval/compare_runs.py eval/results/<dense>.json eval/results/<hybrid>.json [--out file.json]
"""
import argparse
import json
import sys
from pathlib import Path

for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")

HERE = Path(__file__).resolve().parent


def load(path):
    d = json.loads(Path(path).read_text(encoding="utf-8"))
    return d, {r["id"]: r for r in d["rows"]}


def rk(r):
    return r["rank"] if r["rank"] else None  # None = ngoài top-k


def better(a, b):
    """True nếu hạng a tốt hơn b (số nhỏ hơn tốt hơn; None = tệ nhất)."""
    return (a if a else 99) < (b if b else 99)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("base")
    ap.add_argument("other")
    ap.add_argument("--out", default=None)
    a = ap.parse_args()
    db, rb = load(a.base)
    do, ro = load(a.other)
    qs = {q["id"]: q["question"] for q in json.loads((HERE / "questions_vi.json").read_text(encoding="utf-8"))["questions"]}
    ic = [i for i in rb if rb[i]["group"] != "ngoai_kho"]
    ooc = [i for i in rb if rb[i]["group"] == "ngoai_kho"]

    out = {"base": db["label"], "other": do["label"], "rank_improved": [], "rank_dropped": [],
           "evidence_gained": [], "evidence_lost": [], "grounded_lost": [], "grounded_gained": []}
    for i in ic:
        b, o = rk(rb[i]), rk(ro[i])
        if better(o, b):
            out["rank_improved"].append({"id": i, "q": qs[i], "base": b, "other": o})
        elif better(b, o):
            out["rank_dropped"].append({"id": i, "q": qs[i], "base": b, "other": o})
        eb, eo = bool(rb[i]["gold_in_evidence"]), bool(ro[i]["gold_in_evidence"])
        if eo and not eb:
            out["evidence_gained"].append({"id": i, "q": qs[i]})
        if eb and not eo:
            out["evidence_lost"].append({"id": i, "q": qs[i]})
        gb, go = bool(rb[i]["evidence_ranks"]), bool(ro[i]["evidence_ranks"])
        if gb and not go:
            out["grounded_lost"].append({"id": i, "q": qs[i]})
        if go and not gb:
            out["grounded_gained"].append({"id": i, "q": qs[i]})

    def cnt(rows, pred):
        return sum(1 for i in ic if pred(rows[i]))
    n = len(ic)
    summary = {}
    for name, rows in ((db["label"], rb), (do["label"], ro)):
        summary[name] = {
            "n_in_corpus": n,
            "hit@1": cnt(rows, lambda r: r["rank"] == 1), "hit@3": cnt(rows, lambda r: r["rank"] and r["rank"] <= 3),
            "hit@5": cnt(rows, lambda r: r["rank"] and r["rank"] <= 5),
            "gold_page_in_gemini_evidence": cnt(rows, lambda r: r["gold_in_evidence"]),
            "grounded_in_corpus": cnt(rows, lambda r: r["evidence_ranks"]),
            "out_of_corpus_rejected": f"{sum(1 for i in ooc if not rows[i]['evidence_ranks'])}/{len(ooc)}",
            "avg_chunks_into_gemini_in_corpus": round(sum(len(rows[i]["evidence_ranks"]) for i in ic) / n, 2),
        }
    out["summary"] = summary
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    for key, title in (("rank_improved", "Hạng tốt lên"), ("rank_dropped", "Hạng tụt"),
                       ("evidence_gained", "Trang đúng ĐƯỢC đưa vào Gemini (mới)"),
                       ("evidence_lost", "Trang đúng KHÔNG còn được đưa vào Gemini"),
                       ("grounded_lost", "Mất căn cứ (không đoạn nào đạt ngưỡng)"),
                       ("grounded_gained", "Có căn cứ mới")):
        print(f"\n{title} ({len(out[key])}):")
        for x in out[key]:
            extra = f" hạng {x['base']} → {x['other']}" if "base" in x else ""
            print(f"  {x['id']}{extra}  {x['q']}")
    if a.out:
        Path(a.out).parent.mkdir(parents=True, exist_ok=True)
        Path(a.out).write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
