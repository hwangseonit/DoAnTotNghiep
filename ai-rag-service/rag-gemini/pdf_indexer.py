"""
PDF Indexer - Trích văn bản, chia đoạn, mã hóa (BGE-M3 mặc định) và dựng chỉ mục FAISS.

Điểm khác bản cũ:
  * Đường dẫn PDF và chỉ mục cấu hình được (--pdf-folder / --output hoặc PDF_FOLDER / VECTOR_DB_PATH).
    Mặc định ghi vào vector_db_bge_m3/, KHÔNG đụng vector_db/ cũ (chỉ mục Azure 1536 chiều).
  * Ghi index_manifest.json: model, revision, số chiều, metric, tham số chia đoạn, từng PDF (SHA-256,
    số trang, số trang có chữ, số đoạn).
  * Cập nhật tăng dần đúng: PDF không đổi (cùng SHA-256) giữ lại vector cũ, PDF mới/đổi được mã hóa lại,
    PDF đã xóa khỏi thư mục bị bỏ. Chỉ mục luôn chứa đầy đủ mọi PDF hiện có (bản cũ chỉ giữ PDF vừa đổi).
  * Mỗi đoạn có chunk_uid, pdf_filename, page; đoạn quá ngắn/chỉ số trang bị loại và được đếm.
  * Ghi nguyên tử (file tạm rồi thay thế) để không để lại chỉ mục dở dang.
"""

import argparse
import hashlib
import json
import os
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Dict, List, Optional

import faiss
import numpy as np
import pymupdf  # PyMuPDF
from dotenv import load_dotenv
from langchain_text_splitters import RecursiveCharacterTextSplitter
from tqdm import tqdm

from embedding_provider import create_embedding_provider, select_embedding_provider

load_dotenv()

HERE = Path(__file__).resolve().parent

# Settings
CHUNK_SIZE = int(os.getenv("CHUNK_SIZE", 500))
CHUNK_OVERLAP = int(os.getenv("CHUNK_OVERLAP", 50))
MIN_CHUNK_ALNUM = int(os.getenv("MIN_CHUNK_ALNUM", 20))  # đoạn ít hơn số ký tự chữ/số này bị loại
DEFAULT_PDF_FOLDER = os.getenv("PDF_FOLDER") or str(HERE.parent / "medical_documents")
DEFAULT_OUTPUT = os.getenv("VECTOR_DB_PATH") or str(HERE / "vector_db_bge_m3")
SCHEMA_VERSION = 1

SEPARATORS = ["\n\n", "\n", ". ", "! ", "? ", "; ", ", ", " ", ""]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def _atomic_write_text(path: Path, text: str):
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(text, encoding="utf-8")
    os.replace(tmp, path)


class PDFIndexer:
    def __init__(self, pdf_folder: str = DEFAULT_PDF_FOLDER, output_folder: str = DEFAULT_OUTPUT,
                 provider=None, provider_name: Optional[str] = None,
                 allow_legacy_overwrite: bool = False):
        self.pdf_folder = Path(pdf_folder)
        self.output_folder = Path(output_folder)
        self.provider = provider
        self.provider_name = provider_name
        self.allow_legacy_overwrite = allow_legacy_overwrite
        self.splitter = RecursiveCharacterTextSplitter(
            chunk_size=CHUNK_SIZE, chunk_overlap=CHUNK_OVERLAP,
            length_function=len, separators=SEPARATORS)

    # ---------- trích và chia đoạn ----------
    def extract_pages(self, pdf_path: Path):
        """Trả về (danh sách {page, text} có chữ, tổng số trang)."""
        doc = pymupdf.open(pdf_path)
        try:
            total = len(doc)
            pages = []
            for i in range(total):
                text = doc[i].get_text()
                if text.strip():
                    pages.append({"page": i + 1, "text": text})
            return pages, total
        finally:
            doc.close()

    def chunk_text(self, text: str) -> List[str]:
        return [c for c in self.splitter.split_text(text) if c.strip()]

    @staticmethod
    def _is_junk(chunk: str) -> bool:
        return sum(1 for ch in chunk if ch.isalnum()) < MIN_CHUNK_ALNUM

    def process_pdf(self, pdf_path: Path):
        """Trả về (chunks, metadata, thống kê PDF) — chưa mã hóa."""
        pages, total_pages = self.extract_pages(pdf_path)
        stem = pdf_path.stem
        chunks, metas, dropped, chars = [], [], 0, 0
        for page in pages:
            kept = 0
            for raw in self.chunk_text(page["text"]):
                if self._is_junk(raw):
                    dropped += 1
                    continue
                chars += len(raw)
                chunks.append(raw)
                metas.append({
                    "pdf_name": stem,
                    "pdf_filename": pdf_path.name,
                    "page": page["page"],
                    "chunk_id": kept,
                    "chunk_uid": f"{stem}#p{page['page']}#c{kept}",
                    "text": raw[:200] + "..." if len(raw) > 200 else raw,
                })
                kept += 1
        stats = {
            "file": pdf_path.name,
            "stem": stem,
            "size_bytes": pdf_path.stat().st_size,
            "pages_total": total_pages,
            "pages_with_text": len(pages),
            "pages_without_text": sorted(set(range(1, total_pages + 1)) - {p["page"] for p in pages}),
            "chunks": len(chunks),
            "chars": chars,
            "dropped_short_chunks": dropped,
        }
        return chunks, metas, stats

    # ---------- trạng thái cũ ----------
    def _load_previous(self, describe: dict):
        """Đọc chỉ mục trong output nếu tương thích (cùng model/số chiều/tham số chia đoạn)."""
        out = self.output_folder
        mpath = out / "index_manifest.json"
        if not mpath.exists():
            return None, "chưa có index_manifest.json"
        try:
            manifest = json.loads(mpath.read_text(encoding="utf-8"))
            emb = manifest.get("embedding", {})
            chunking = manifest.get("chunking", {})
            if emb.get("model") != describe.get("model") or emb.get("dimension") != describe.get("dimension"):
                return None, "model/số chiều khác bản cũ"
            if emb.get("revision") != describe.get("revision"):
                return None, "revision model khác bản cũ"
            if (chunking.get("size"), chunking.get("overlap"), chunking.get("min_alnum")) != \
                    (CHUNK_SIZE, CHUNK_OVERLAP, MIN_CHUNK_ALNUM):
                return None, "tham số chia đoạn khác bản cũ"
            index = faiss.read_index(str(out / "faiss.index"))
            chunks = json.loads((out / "chunks.json").read_text(encoding="utf-8"))
            metas = json.loads((out / "metadata.json").read_text(encoding="utf-8"))
            if not (index.ntotal == len(chunks) == len(metas)):
                return None, "chỉ mục cũ không nhất quán"
            vectors = index.reconstruct_n(0, index.ntotal) if index.ntotal else np.zeros((0, index.d), np.float32)
            return {"manifest": manifest, "chunks": chunks, "metas": metas, "vectors": vectors}, None
        except Exception as e:  # noqa: BLE001
            return None, f"không đọc được chỉ mục cũ: {e}"

    def _guard_output(self):
        out = self.output_folder
        out.mkdir(parents=True, exist_ok=True)
        if (out / "faiss.index").exists() and not (out / "index_manifest.json").exists() \
                and not self.allow_legacy_overwrite:
            raise SystemExit(
                f"❌ {out} chứa chỉ mục kiểu cũ (không có index_manifest.json). Từ chối ghi đè. "
                f"Chọn --output khác hoặc thêm --allow-legacy-overwrite.")

    # ---------- dựng chỉ mục ----------
    def build(self, force: bool = False, dry_run: bool = False, strict: bool = False) -> dict:
        pdf_files = sorted(self.pdf_folder.glob("*.pdf"), key=lambda p: p.name.lower())
        if not pdf_files:
            raise SystemExit(f"❌ Không có PDF trong {self.pdf_folder}")
        print(f"📄 {len(pdf_files)} PDF trong {self.pdf_folder}")
        hashes = {p.name: sha256_file(p) for p in pdf_files}

        if dry_run:
            for p in pdf_files:
                _, _, st = self.process_pdf(p)
                print(f"   {st['file']}: {st['pages_with_text']}/{st['pages_total']} trang có chữ, "
                      f"{st['chunks']} đoạn, loại {st['dropped_short_chunks']}")
            return {}

        self._guard_output()
        if self.provider is None:
            self.provider = (create_embedding_provider(self.provider_name)
                             if self.provider_name else select_embedding_provider())
        describe = self.provider.describe()
        dim = describe["dimension"]

        previous, reason = (None, "force") if force else self._load_previous(describe)
        if previous:
            print(f"♻️  Dùng lại chỉ mục cũ trong {self.output_folder} (cập nhật tăng dần)")
        else:
            print(f"🆕 Dựng toàn bộ ({reason})")

        prev_by_file: Dict[str, List[int]] = {}
        prev_stats: Dict[str, dict] = {}
        if previous:
            for i, m in enumerate(previous["metas"]):
                prev_by_file.setdefault(m["pdf_filename"], []).append(i)
            prev_stats = {s["file"]: s for s in previous["manifest"].get("pdfs", [])}

        all_chunks, all_metas, vector_parts, pdf_stats = [], [], [], []
        reused = rebuilt = 0
        t0 = time.time()
        for pdf in tqdm(pdf_files, desc="📖 PDF"):
            name = pdf.name
            sha = hashes[name]
            if previous and name in prev_by_file and prev_stats.get(name, {}).get("sha256") == sha:
                idx = prev_by_file[name]
                all_chunks.extend(previous["chunks"][i] for i in idx)
                all_metas.extend(previous["metas"][i] for i in idx)
                vector_parts.append(previous["vectors"][idx])
                st = dict(prev_stats[name])
                st["status"] = "reused"
                reused += 1
            else:
                chunks, metas, st = self.process_pdf(pdf)
                st["sha256"] = sha
                st["status"] = "indexed"
                if chunks:
                    vector_parts.append(self.provider.encode(chunks))
                    all_chunks.extend(chunks)
                    all_metas.extend(metas)
                rebuilt += 1
            pdf_stats.append(st)

        vectors = np.vstack(vector_parts).astype(np.float32) if vector_parts else np.zeros((0, dim), np.float32)
        if vectors.shape[0] != len(all_chunks) or (vectors.shape[0] and vectors.shape[1] != dim):
            raise SystemExit("❌ Số vector/chiều không khớp số đoạn — dừng, không ghi chỉ mục.")

        index = faiss.IndexFlatIP(dim)  # vector đã chuẩn hóa L2 → tích vô hướng = cosine
        index.add(vectors)

        # Kiểm: mọi PDF hiện có đều có mặt trong chỉ mục
        missing = [s["file"] for s in pdf_stats if s["chunks"] == 0]
        present = {m["pdf_filename"] for m in all_metas}
        absent = [p.name for p in pdf_files if p.name not in present]
        if absent:
            print(f"⚠️  PDF không có đoạn nào trong chỉ mục: {absent}")
            if strict:
                raise SystemExit("❌ --strict: có PDF không vào được chỉ mục — dừng.")

        now = datetime.now(timezone.utc).isoformat(timespec="seconds")
        manifest = {
            "schema_version": SCHEMA_VERSION,
            "created_at": (previous["manifest"].get("created_at") if previous else now),
            "updated_at": now,
            "embedding": describe,
            "index": {"type": "IndexFlatIP", "ntotal": int(index.ntotal), "dimension": dim},
            "chunking": {"size": CHUNK_SIZE, "overlap": CHUNK_OVERLAP, "min_alnum": MIN_CHUNK_ALNUM,
                         "splitter": "RecursiveCharacterTextSplitter"},
            "pdf_folder": self.pdf_folder.name,
            "pdfs": pdf_stats,
            "totals": {"pdfs": len(pdf_stats), "pages_total": sum(s["pages_total"] for s in pdf_stats),
                       "pages_with_text": sum(s["pages_with_text"] for s in pdf_stats),
                       "chunks": len(all_chunks)},
            "pdfs_without_chunks": absent,
            "build": {"reused_pdfs": reused, "indexed_pdfs": rebuilt, "seconds": round(time.time() - t0, 1),
                      "python": sys.version.split()[0]},
        }
        self._save(index, all_chunks, all_metas, manifest)
        print(f"✅ {index.ntotal} vector, {len(pdf_stats)} PDF (tái dùng {reused}, mới {rebuilt}) → {self.output_folder}")
        return manifest

    def _save(self, index, chunks, metas, manifest):
        out = self.output_folder
        tmp_index = out / "faiss.index.tmp"
        faiss.write_index(index, str(tmp_index))
        os.replace(tmp_index, out / "faiss.index")
        _atomic_write_text(out / "chunks.json", json.dumps(chunks, ensure_ascii=False))
        _atomic_write_text(out / "metadata.json", json.dumps(metas, ensure_ascii=False))
        # index_manifest.json ghi cuối cùng: có nó nghĩa là bộ file đã đầy đủ
        _atomic_write_text(out / "index_manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2))


def main():
    for stream in (sys.stdout, sys.stderr):  # console Windows cp1252 không in được tiếng Việt/emoji
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except Exception:  # noqa: BLE001
            pass
    parser =argparse.ArgumentParser(description="Dựng chỉ mục FAISS từ PDF (mặc định BGE-M3 local)")
    parser.add_argument("--pdf-folder", default=DEFAULT_PDF_FOLDER)
    parser.add_argument("--output", default=DEFAULT_OUTPUT, help="Thư mục chỉ mục (mặc định vector_db_bge_m3)")
    parser.add_argument("--provider", default=os.getenv("EMBEDDING_PROVIDER", "bge-m3"),
                        help="bge-m3 | local | azure | gemini | ask (hỏi tương tác)")
    parser.add_argument("--force", "-f", action="store_true", help="Dựng lại toàn bộ, bỏ qua chỉ mục cũ")
    parser.add_argument("--dry-run", action="store_true", help="Chỉ trích/chia đoạn và in thống kê, không mã hóa, không ghi")
    parser.add_argument("--strict", action="store_true", help="Lỗi nếu có PDF không vào được chỉ mục")
    parser.add_argument("--allow-legacy-overwrite", action="store_true")
    args = parser.parse_args()

    indexer = PDFIndexer(args.pdf_folder, args.output,
                         provider_name=None if args.provider == "ask" else args.provider,
                         allow_legacy_overwrite=args.allow_legacy_overwrite)
    indexer.build(force=args.force, dry_run=args.dry_run, strict=args.strict)


if __name__ == "__main__":
    main()
