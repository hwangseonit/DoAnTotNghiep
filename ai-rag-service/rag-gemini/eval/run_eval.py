"""Đo truy xuất của chatbot rag-gemini trên bộ câu hỏi tiếng Việt có trang nguồn đã đối chiếu.

  python eval/run_eval.py --verify                       # chỉ kiểm bằng chứng của bộ câu hỏi trên PDF
  python eval/run_eval.py --db vector_db_bge_m3 --label bge-m3-faiss
  python eval/run_eval.py --db vector_db --coverage-only # chỉ mục cũ: không có khóa Azure → chỉ đo độ phủ nội dung
  python eval/run_eval.py --mode hybrid --label bge-m3-hybrid-rrf   # BM25 + FAISS gộp RRF (hybrid_retrieval.py)

Chỉ số: Hit@1/3/5 (trang nguồn đúng nằm trong top-k đoạn), MRR@5, độ trễ mã hóa/tìm kiếm/tổng (p50/p95, sau
khởi động), RAM (RSS) sau khi nạp và đỉnh, điểm top-1 của câu trong kho so với ngoài kho (để chọn RAG_MIN_SCORE).
Không gọi dịch vụ ngoài. Không ghi vào thư mục chỉ mục.
"""
import argparse
import json
import statistics
import sys
import threading
import time
import unicodedata
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent  # rag-gemini
sys.path.insert(0, str(ROOT))
for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")


def fold(text: str) -> str:
    """Không dấu, chữ thường, gộp khoảng trắng (đ→d) để so khớp bằng chứng với văn bản PDF."""
    t = unicodedata.normalize("NFD", text.replace("đ", "d").replace("Đ", "D"))
    t = "".join(c for c in t if unicodedata.category(c) != "Mn")
    return " ".join(t.lower().split())


def load_gold_pages(questions, pdf_folder: Path):
    """Với mỗi câu trong kho, trang đúng = trang của PDF chứa cụm bằng chứng."""
    import pymupdf
    cache = {}
    out = {}
    for q in questions:
        pages = set()
        for g in q["gold"]:
            if g["pdf"] not in cache:
                doc = pymupdf.open(pdf_folder / g["pdf"])
                cache[g["pdf"]] = [fold(p.get_text()) for p in doc]
                doc.close()
            ev = fold(g["evidence"])
            for i, t in enumerate(cache[g["pdf"]]):
                if ev in t:
                    pages.add((g["pdf"], i + 1))
        out[q["id"]] = pages
    return out


def pct(values, p):
    if not values:
        return None
    s = sorted(values)
    k = (len(s) - 1) * p / 100
    f, c = int(k), min(int(k) + 1, len(s) - 1)
    return s[f] + (s[c] - s[f]) * (k - f)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--questions", default=str(HERE / "questions_vi.json"))
    ap.add_argument("--pdf-folder", default=str(ROOT.parent / "medical_documents"))
    ap.add_argument("--db", default=str(ROOT / "vector_db_bge_m3"))
    ap.add_argument("--label", default="run")
    ap.add_argument("--k", type=int, default=5)
    ap.add_argument("--verify", action="store_true")
    ap.add_argument("--coverage-only", action="store_true")
    ap.add_argument("--out", default=None)
    ap.add_argument("--mode", choices=("dense", "hybrid"), default="dense")
    ap.add_argument("--candidates", type=int, default=20, help="số ứng viên mỗi bên trước khi gộp RRF")
    ap.add_argument("--rrf-k", type=int, default=60)
    ap.add_argument("--no-bigrams", action="store_true", help="BM25 chỉ dùng âm tiết đơn")
    ap.add_argument("--min-score", type=float, default=0.58, help="ngưỡng RAG_MIN_SCORE để đo cổng căn cứ")
    a = ap.parse_args()

    qs = json.loads(Path(a.questions).read_text(encoding="utf-8"))["questions"]
    gold = load_gold_pages(qs, Path(a.pdf_folder))
    in_corpus = [q for q in qs if q["gold"]]
    ooc = [q for q in qs if not q["gold"]]

    bad = [q["id"] for q in in_corpus if not gold[q["id"]]]
    print(f"Câu hỏi: {len(qs)} (trong kho {len(in_corpus)}, ngoài kho {len(ooc)}); câu không tìm thấy bằng chứng trong PDF: {bad or 'không'}")
    if a.verify:
        for q in in_corpus:
            print(f"  {q['id']} {sorted(p for _, p in gold[q['id']])} {q['gold'][0]['pdf'][:28]}")
        sys.exit(1 if bad else 0)
    if bad:
        sys.exit("❌ Có câu không có trang đúng — sửa bộ câu hỏi trước khi đo.")

    import faiss
    import numpy as np  # noqa: F401
    import psutil

    db = Path(a.db)
    chunks = json.loads((db / "chunks.json").read_text(encoding="utf-8"))
    metas = json.loads((db / "metadata.json").read_text(encoding="utf-8"))
    manifest_f = db / "index_manifest.json"
    manifest = json.loads(manifest_f.read_text(encoding="utf-8")) if manifest_f.exists() else None

    def meta_file(m):
        return m.get("pdf_filename") or (m["pdf_name"] + ".pdf")

    # --- độ phủ nội dung: bằng chứng có nằm trọn trong một đoạn ở đúng trang không ---
    by_page = {}
    for c, m in zip(chunks, metas):
        by_page.setdefault((meta_file(m), m["page"]), []).append(fold(c))
    cov = []
    for q in in_corpus:
        ok = False
        for g in q["gold"]:
            ev = fold(g["evidence"])
            for (f, p) in gold[q["id"]]:
                if f == g["pdf"] and any(ev in c for c in by_page.get((f, p), [])):
                    ok = True
        cov.append(ok)
    result = {
        "label": a.label, "db": str(db), "ntotal": len(chunks),
        "embedding": manifest["embedding"] if manifest else "chỉ mục cũ (không manifest)",
        "coverage_in_one_chunk": f"{sum(cov)}/{len(cov)}",
        "coverage_missing": [q["id"] for q, ok in zip(in_corpus, cov) if not ok],
    }
    print(f"Độ phủ (bằng chứng nằm trọn trong 1 đoạn ở trang đúng): {result['coverage_in_one_chunk']}; thiếu: {result['coverage_missing']}")
    if a.coverage_only:
        print(json.dumps(result, ensure_ascii=False, indent=2))
        if a.out:
            Path(a.out).parent.mkdir(parents=True, exist_ok=True)
            Path(a.out).write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
        return

    # --- truy xuất thật ---
    from embedding_provider import create_embedding_provider
    proc = psutil.Process()
    peak, stop = [0], threading.Event()

    def sample():
        while not stop.is_set():
            peak[0] = max(peak[0], proc.memory_info().rss)
            time.sleep(0.2)
    threading.Thread(target=sample, daemon=True).start()
    rss0 = proc.memory_info().rss

    t = time.time()
    provider = create_embedding_provider((manifest or {}).get("embedding", {}).get("provider", "bge-m3"))
    index = faiss.read_index(str(db / "faiss.index"))
    if provider.get_dimension() != index.d:
        sys.exit(f"❌ số chiều model {provider.get_dimension()} ≠ chỉ mục {index.d}")
    load_s = time.time() - t
    ip = index.metric_type == faiss.METRIC_INNER_PRODUCT

    from hybrid_retrieval import BM25Index, HybridRetriever
    t = time.time()
    bm25 = BM25Index(chunks, bigrams=not a.no_bigrams) if a.mode == "hybrid" else None
    bm25_build_s = time.time() - t
    retriever = HybridRetriever(index, chunks, provider, mode=a.mode, candidates=a.candidates, rrf_k=a.rrf_k,
                                metric_ip=ip, bm25=bm25)
    rss_loaded = proc.memory_info().rss

    for w in ("khởi động mô hình", "tăng huyết áp", "đái tháo đường"):  # khởi động, không tính vào số đo
        retriever.search(w, a.k)

    rows, enc_ms, srch_ms, tot_ms = [], [], [], []
    for q in qs:
        t0 = time.perf_counter()
        v = provider.encode([q["question"]])
        t1 = time.perf_counter()
        found = retriever.search(q["question"], a.k, query_vec=v)
        t2 = time.perf_counter()
        enc_ms.append((t1 - t0) * 1000); srch_ms.append((t2 - t1) * 1000); tot_ms.append((t2 - t0) * 1000)
        hits = []
        for h in found:
            m = metas[h["idx"]]
            hits.append({"file": meta_file(m), "page": m["page"], "score": round(h["score"], 4),
                         "dense_rank": h["dense_rank"], "bm25_rank": h["bm25_rank"]})
        dense_top1 = found[0]["dense_top1"] if found else None
        rank = None
        g = gold[q["id"]]
        for r, h in enumerate(hits, 1):
            if (h["file"], h["page"]) in g:
                rank = r
                break
        # top1 = cosine dense cao nhất của câu hỏi (cổng căn cứ), giống bản dense cũ (= điểm đoạn hạng 1 của dense)
        ev = [r for r, h in enumerate(hits, 1) if h["score"] >= a.min_score]  # đoạn qua lọc cosine từng đoạn
        gold_ranks = [r for r, h in enumerate(hits, 1) if (h["file"], h["page"]) in g]
        rows.append({"id": q["id"], "group": q["group"], "rank": rank, "top1": round(dense_top1, 4) if found else None,
                     "evidence_ranks": ev, "gold_ranks": gold_ranks, "hits": hits})
    stop.set()

    def agg(sel):
        n = len(sel)
        return {
            "n": n,
            "hit@1": round(sum(1 for r in sel if r["rank"] == 1) / n, 3),
            "hit@3": round(sum(1 for r in sel if r["rank"] and r["rank"] <= 3) / n, 3),
            "hit@5": round(sum(1 for r in sel if r["rank"] and r["rank"] <= 5) / n, 3),
            "mrr@5": round(sum(1 / r["rank"] for r in sel if r["rank"]) / n, 3),
        }
    ic = [r for r in rows if r["group"] != "ngoai_kho"]
    result["config"] = {"mode": a.mode, "k": a.k, "candidates": a.candidates if a.mode == "hybrid" else None,
                        "rrf_k": a.rrf_k if a.mode == "hybrid" else None,
                        "bigrams": (not a.no_bigrams) if a.mode == "hybrid" else None, "min_score": a.min_score}
    result["retrieval"] = {"all_in_corpus": agg(ic)}
    # Chọn đoạn đưa cho LLM ở ngưỡng min_score (đếm câu trong kho có trang đúng trong các đoạn được đưa):
    #  per_chunk  : chỉ đoạn có cosine ≥ ngưỡng — ĐÚNG quy tắc của backend (select_evidence) ở mọi chế độ
    #  gate_top1  : (tham chiếu, ĐÃ BỎ khỏi backend) câu có cosine dense cao nhất ≥ ngưỡng thì đưa cả top-k
    ooc_rows = [r for r in rows if r["group"] == "ngoai_kho"]
    def gold_in(r, ranks):
        return any(x in ranks for x in r["gold_ranks"])
    for r in rows:
        r["gold_in_evidence"] = gold_in(r, r["evidence_ranks"]) if r["group"] != "ngoai_kho" else None
    result["evidence_policy"] = {
        "per_chunk": {
            "in_corpus_gold_in_evidence": f"{sum(1 for r in ic if gold_in(r, r['evidence_ranks']))}/{len(ic)}",
            "in_corpus_grounded": f"{sum(1 for r in ic if r['evidence_ranks'])}/{len(ic)}",
            "out_of_corpus_rejected": f"{sum(1 for r in ooc_rows if not r['evidence_ranks'])}/{len(ooc_rows)}"},
        "gate_top1": {
            "in_corpus_gold_in_evidence": f"{sum(1 for r in ic if r['top1'] >= a.min_score and r['rank'])}/{len(ic)}",
            "in_corpus_grounded": f"{sum(1 for r in ic if r['top1'] >= a.min_score)}/{len(ic)}",
            "out_of_corpus_rejected": f"{sum(1 for r in ooc_rows if r['top1'] < a.min_score)}/{len(ooc_rows)}"},
    }
    for grp in sorted({r["group"] for r in ic}):
        result["retrieval"][grp] = agg([r for r in ic if r["group"] == grp])
    result["misses"] = [{"id": r["id"], "top": r["hits"][:3]} for r in ic if not r["rank"] or r["rank"] > a.k]

    in_s = [r["top1"] for r in ic]
    out_s = [r["top1"] for r in rows if r["group"] == "ngoai_kho"]
    result["top1_score"] = {
        "in_corpus": {"min": min(in_s), "p10": round(pct(in_s, 10), 4), "median": round(statistics.median(in_s), 4)},
        "out_of_corpus": {"max": max(out_s), "median": round(statistics.median(out_s), 4)},
    }
    sweep = []
    lo, hi = int(min(min(in_s), min(out_s)) * 100), int(max(max(in_s), max(out_s)) * 100) + 1
    for th in range(lo, hi + 1, 2):
        t_ = th / 100
        sweep.append({"min_score": t_,
                      "in_corpus_kept": round(sum(1 for s in in_s if s >= t_) / len(in_s), 3),
                      "out_of_corpus_rejected": round(sum(1 for s in out_s if s < t_) / len(out_s), 3)})
    result["threshold_sweep"] = sweep
    result["latency_ms_warm"] = {
        "encode_p50": round(pct(enc_ms, 50), 1), "encode_p95": round(pct(enc_ms, 95), 1),
        "faiss_p50": round(pct(srch_ms, 50), 2), "faiss_p95": round(pct(srch_ms, 95), 2),
        "total_p50": round(pct(tot_ms, 50), 1), "total_p95": round(pct(tot_ms, 95), 1), "queries": len(tot_ms)}
    result["memory_mb"] = {"rss_before_load": round(rss0 / 1048576), "rss_after_load": round(rss_loaded / 1048576),
                           "rss_peak": round(peak[0] / 1048576)}
    result["load_seconds"] = round(load_s, 1)
    if a.mode == "hybrid":
        result["bm25_build_seconds"] = round(bm25_build_s, 2)
    result["rows"] = rows

    out = Path(a.out) if a.out else HERE / "results" / f"{a.label}.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    brief = {k: result[k] for k in ("label", "config", "ntotal", "coverage_in_one_chunk", "retrieval", "evidence_policy", "top1_score", "latency_ms_warm", "memory_mb", "load_seconds", "misses")}
    print(json.dumps(brief, ensure_ascii=False, indent=2))
    print("→", out)


if __name__ == "__main__":
    main()
