"""Truy xuất lai: BM25 (từ khóa) + FAISS dense (BGE-M3), gộp bằng Reciprocal Rank Fusion (RRF).

Dùng chung cho backend_gemini.VectorDB và eval/run_eval.py để số đo phản ánh đúng mã chạy thật.

- BM25 Okapi tự cài (không thêm thư viện), dựng trong bộ nhớ từ chunks.json khi khởi động (không ghi file chỉ mục).
  Token tiếng Việt: chữ thường, chuẩn NFC, tách theo \\w+ (giữ dấu), thêm cặp âm tiết liền kề (bigram) để khớp từ ghép
  như "huyết áp", "đái tháo đường"; viết tắt/số (HbA1c, THA, KSDP, 6,5) giữ nguyên dạng token.
- RRF: điểm = Σ 1/(k + hạng) trên hai danh sách ứng viên (mặc định mỗi bên 20, k=60 theo Cormack và cộng sự 2009).
- Mỗi kết quả vẫn mang `score` = cosine dense của chính đoạn đó (tính lại cho đoạn chỉ BM25 tìm ra), và `dense_top1` =
  cosine cao nhất của câu hỏi trên toàn chỉ mục — để cổng "đủ căn cứ" (RAG_MIN_SCORE) giữ nguyên nghĩa của bản dense.
"""
import math
import re
import unicodedata
from collections import defaultdict
from typing import Dict, List, Optional, Sequence

import numpy as np

_TOKEN_RE = re.compile(r"\w+", re.UNICODE)


def tokenize(text: str, bigrams: bool = True) -> List[str]:
    words = _TOKEN_RE.findall(unicodedata.normalize("NFC", text or "").lower())
    if not bigrams:
        return words
    return words + [f"{a}_{b}" for a, b in zip(words, words[1:])]


class BM25Index:
    """BM25 Okapi trên danh sách văn bản; chỉ mục ngược token → (mảng id đoạn, mảng tần suất)."""

    def __init__(self, texts: Sequence[str], k1: float = 1.5, b: float = 0.75, bigrams: bool = True):
        self.k1, self.b, self.bigrams = k1, b, bigrams
        self.n = len(texts)
        postings: Dict[str, Dict[int, int]] = defaultdict(dict)
        lengths = np.zeros(self.n, dtype=np.float32)
        for i, t in enumerate(texts):
            toks = tokenize(t, bigrams)
            lengths[i] = len(toks)
            d = postings
            for tok in toks:
                row = d[tok]
                row[i] = row.get(i, 0) + 1
        self.avgdl = float(lengths.mean()) if self.n else 0.0
        # chuẩn hóa độ dài theo BM25: k1 * (1 - b + b * dl / avgdl)
        self._norm = (self.k1 * (1 - self.b + self.b * lengths / (self.avgdl or 1.0))).astype(np.float32)
        self._post = {}
        for tok, row in postings.items():
            ids = np.fromiter(row.keys(), dtype=np.int32, count=len(row))
            tfs = np.fromiter(row.values(), dtype=np.float32, count=len(row))
            df = len(row)
            idf = math.log(1 + (self.n - df + 0.5) / (df + 0.5))
            self._post[tok] = (ids, tfs, idf)

    def scores(self, query: str) -> np.ndarray:
        s = np.zeros(self.n, dtype=np.float32)
        for tok in set(tokenize(query, self.bigrams)):
            p = self._post.get(tok)
            if p is None:
                continue
            ids, tfs, idf = p
            s[ids] += idf * tfs * (self.k1 + 1) / (tfs + self._norm[ids])
        return s

    def search(self, query: str, top_n: int):
        s = self.scores(query)
        nz = np.flatnonzero(s)
        if nz.size == 0:
            return []
        top = nz[np.argsort(-s[nz], kind="stable")[:top_n]]
        return [(int(i), float(s[i])) for i in top]


def rrf_fuse(rank_lists: Sequence[Sequence[int]], k: int = 60) -> List[tuple]:
    """Gộp nhiều danh sách id (đã xếp hạng) bằng RRF; hòa điểm thì giữ thứ tự xuất hiện đầu tiên (danh sách đầu ưu tiên)."""
    fused: Dict[int, float] = {}
    order: Dict[int, int] = {}
    for lst in rank_lists:
        for r, idx in enumerate(lst, 1):
            fused[idx] = fused.get(idx, 0.0) + 1.0 / (k + r)
            order.setdefault(idx, len(order))
    return sorted(fused.items(), key=lambda kv: (-kv[1], order[kv[0]]))


class HybridRetriever:
    """Tìm đoạn theo chế độ 'dense' (chỉ FAISS, hành vi cũ) hoặc 'hybrid' (FAISS + BM25, gộp RRF)."""

    def __init__(self, index, chunks: Sequence[str], encoder, mode: str = "hybrid", candidates: int = 20,
                 rrf_k: int = 60, metric_ip: bool = True, bm25: Optional[BM25Index] = None):
        if mode not in ("dense", "hybrid"):
            raise ValueError(f"RETRIEVAL_MODE không hợp lệ: {mode} (dense | hybrid)")
        self.index, self.chunks, self.encoder = index, chunks, encoder
        self.mode, self.candidates, self.rrf_k, self.metric_ip = mode, int(candidates), int(rrf_k), metric_ip
        self.bm25 = bm25 if bm25 is not None else (BM25Index(chunks) if mode == "hybrid" else None)

    def _cos(self, value: float) -> float:
        return float(value) if self.metric_ip else 1.0 - float(value) / 2.0

    def search(self, query: str, top_k: int = 5, query_vec: Optional[np.ndarray] = None) -> List[dict]:
        qv = query_vec if query_vec is not None else self.encoder.encode([query])
        n_dense = top_k if self.mode == "dense" else max(top_k, self.candidates)
        vals, ids = self.index.search(qv, n_dense)
        dense = [(int(i), self._cos(v)) for i, v in zip(ids[0], vals[0]) if 0 <= i < len(self.chunks)]
        dense_top1 = dense[0][1] if dense else 0.0
        if self.mode == "dense":
            return [{"idx": i, "score": s, "dense_rank": r, "bm25_rank": None, "rrf": None, "dense_top1": dense_top1}
                    for r, (i, s) in enumerate(dense[:top_k], 1)]

        bm = self.bm25.search(query, max(top_k, self.candidates))
        dense_rank = {i: r for r, (i, _) in enumerate(dense, 1)}
        bm_rank = {i: r for r, (i, _) in enumerate(bm, 1)}
        cos = dict(dense)
        fused = rrf_fuse([[i for i, _ in dense], [i for i, _ in bm]], k=self.rrf_k)[:top_k]
        q = np.asarray(qv[0], dtype=np.float32)
        out = []
        for idx, f in fused:
            if idx not in cos:  # đoạn chỉ BM25 tìm ra: tính cosine dense của chính đoạn đó
                v = self.index.reconstruct(int(idx))
                cos[idx] = self._cos(float(np.dot(q, v))) if self.metric_ip else self._cos(float(np.sum((q - v) ** 2)))
            out.append({"idx": idx, "score": cos[idx], "dense_rank": dense_rank.get(idx), "bm25_rank": bm_rank.get(idx),
                        "rrf": round(f, 6), "dense_top1": dense_top1})
        return out
