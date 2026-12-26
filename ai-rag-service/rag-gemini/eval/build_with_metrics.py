"""Chạy pdf_indexer.build() và đo thời gian + RAM đỉnh (RSS) của tiến trình.
Dùng: python eval/build_with_metrics.py [--force] [--output DIR] (tham số như pdf_indexer)."""
import argparse, json, sys, threading, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import psutil
from pdf_indexer import PDFIndexer, DEFAULT_OUTPUT, DEFAULT_PDF_FOLDER

for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")
ap = argparse.ArgumentParser()
ap.add_argument("--pdf-folder", default=DEFAULT_PDF_FOLDER)
ap.add_argument("--output", default=DEFAULT_OUTPUT)
ap.add_argument("--provider", default="bge-m3")
ap.add_argument("--force", action="store_true")
ap.add_argument("--strict", action="store_true")
a = ap.parse_args()

proc, peak, stop = psutil.Process(), [0], threading.Event()
def sample():
    while not stop.is_set():
        peak[0] = max(peak[0], proc.memory_info().rss); time.sleep(0.25)
threading.Thread(target=sample, daemon=True).start()
t0 = time.time()
t_load = time.time()
from embedding_provider import create_embedding_provider
provider = create_embedding_provider(a.provider)
load_s = time.time() - t_load
m = PDFIndexer(a.pdf_folder, a.output, provider=provider).build(force=a.force, strict=a.strict)
stop.set()
print(json.dumps({"model_load_seconds": round(load_s, 1), "total_seconds": round(time.time() - t0, 1),
                  "peak_rss_mb": round(peak[0] / 1048576), "ntotal": m["index"]["ntotal"],
                  "dimension": m["index"]["dimension"]}, ensure_ascii=False))
