"""BM25 + RRF (hybrid_retrieval.py) — kiểm đơn vị, không cần model/chỉ mục thật."""
import sys
from pathlib import Path

import numpy as np
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from hybrid_retrieval import BM25Index, HybridRetriever, rrf_fuse, tokenize  # noqa: E402


def test_tokenize_vietnamese_keeps_diacritics_abbrev_and_bigrams():
    t = tokenize("Tăng huyết áp: HbA1c ≥ 6,5%")
    assert "huyết" in t and "hba1c" in t and "huyết_áp" in t and "6" in t
    assert tokenize("Huyết Áp", bigrams=False) == ["huyết", "áp"]


def test_bm25_ranks_exact_term_first():
    docs = ["bệnh tim mạch và huyết áp", "chẩn đoán đái tháo đường bằng HbA1c", "viêm phổi cộng đồng"]
    bm = BM25Index(docs)
    assert bm.search("HbA1c", 3)[0][0] == 1
    assert bm.search("huyết áp", 3)[0][0] == 0
    assert bm.search("không khớp gì cả xyz", 3) == []


def test_rrf_fuse_rewards_agreement_and_keeps_order_on_tie():
    fused = rrf_fuse([[1, 2, 3], [3, 1, 4]], k=60)
    assert [i for i, _ in fused][:2] == [1, 3]  # 1: hạng 1 + hạng 2; 3: hạng 3 + hạng 1
    assert rrf_fuse([[5], [6]])[0][0] == 5  # hòa: danh sách đầu (dense) ưu tiên


class _FlatIP:
    """Giả lập faiss.IndexFlatIP nhỏ (search + reconstruct)."""
    def __init__(self, vecs):
        self.v = np.asarray(vecs, dtype=np.float32)

    def search(self, q, k):
        s = self.v @ q[0]
        order = np.argsort(-s, kind="stable")[:k]
        return s[order][None, :], order[None, :]

    def reconstruct(self, i):
        return self.v[i]


class _Enc:
    def __init__(self, vec):
        self.vec = np.asarray([vec], dtype=np.float32)

    def encode(self, texts):
        return self.vec


def test_hybrid_brings_keyword_match_and_reports_true_cosine():
    docs = ["tim mạch huyết áp", "phổi hô hấp", "đái tháo đường hba1c"]
    vecs = [[1, 0, 0], [0.9, 0.1, 0], [0, 0, 1]]
    enc = _Enc([1, 0, 0])
    dense = HybridRetriever(_FlatIP(vecs), docs, enc, mode="dense")
    hyb = HybridRetriever(_FlatIP(vecs), docs, enc, mode="hybrid", candidates=2)
    assert [h["idx"] for h in dense.search("hba1c", 2)] == [0, 1]
    out = hyb.search("hba1c", 2)  # dense top-2 = [0, 1]; BM25 = [2]
    assert [h["idx"] for h in out] == [0, 2]                 # BM25 kéo đoạn khớp từ khóa vào top-2
    h2 = next(h for h in out if h["idx"] == 2)
    assert h2["score"] == pytest.approx(0.0) and h2["dense_rank"] is None and h2["bm25_rank"] == 1
    assert all(h["dense_top1"] == pytest.approx(1.0) for h in out)  # cổng căn cứ theo cosine dense cao nhất


def test_invalid_mode_rejected():
    with pytest.raises(ValueError):
        HybridRetriever(_FlatIP([[1]]), ["a"], _Enc([1]), mode="bm25")
