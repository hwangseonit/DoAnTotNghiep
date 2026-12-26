"""Kiểm pdf_indexer với provider GIẢ (vector băm, 16 chiều) và PDF giả sinh tại chỗ — không cần model, không mạng.
Trọng tâm: cập nhật tăng dần không làm mất PDF còn hiệu lực (lỗi của bản cũ), guard chỉ mục cũ, manifest, lọc đoạn rác."""
import hashlib
import json
import sys
from pathlib import Path

import numpy as np
import pymupdf
import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import faiss  # noqa: E402
from pdf_indexer import PDFIndexer  # noqa: E402


class FakeProvider:
    def __init__(self, model="fake-model", rev="r1"):
        self.model, self.rev, self.calls = model, rev, 0

    def encode(self, texts):
        self.calls += len(texts)
        out = []
        for t in texts:
            h = hashlib.sha256(t.encode("utf-8")).digest()
            v = np.frombuffer(h[:16], dtype=np.uint8).astype(np.float32) + 1.0
            out.append(v / np.linalg.norm(v))
        return np.vstack(out).astype(np.float32)

    def get_dimension(self):
        return 16

    def describe(self):
        return {"provider": "fake", "model": self.model, "revision": self.rev, "dimension": 16,
                "normalized": True, "metric": "inner_product"}


def make_pdf(path: Path, pages):
    doc = pymupdf.open()
    for text in pages:
        page = doc.new_page()
        if text:
            page.insert_text((72, 72), text, fontsize=11)
    doc.save(path)
    doc.close()


@pytest.fixture()
def env(tmp_path):
    pdfs = tmp_path / "pdfs"
    pdfs.mkdir()
    make_pdf(pdfs / "a.pdf", ["Tang huyet ap la benh man tinh can theo doi deu dan moi ngay.", "4", ""])
    make_pdf(pdfs / "b.pdf", ["Dai thao duong tip 2 chan doan bang HbA1c tren sau phay nam phan tram."])
    return pdfs, tmp_path / "idx"


def load(out):
    return (json.loads((out / "index_manifest.json").read_text(encoding="utf-8")),
            json.loads((out / "metadata.json").read_text(encoding="utf-8")),
            faiss.read_index(str(out / "faiss.index")))


def test_manifest_and_junk_filter(env):
    pdfs, out = env
    PDFIndexer(str(pdfs), str(out), provider=FakeProvider()).build()
    m, metas, index = load(out)
    assert index.ntotal == len(metas) == m["index"]["ntotal"] == 2 and index.metric_type == faiss.METRIC_INNER_PRODUCT
    a = next(p for p in m["pdfs"] if p["file"] == "a.pdf")
    assert a["pages_total"] == 3 and a["pages_with_text"] == 2 and a["pages_without_text"] == [3]
    assert a["chunks"] == 1 and a["dropped_short_chunks"] == 1  # trang chỉ có số "4" bị loại
    assert len(a["sha256"]) == 64 and m["embedding"]["dimension"] == 16 and m["pdfs_without_chunks"] == []
    assert {x["pdf_filename"] for x in metas} == {"a.pdf", "b.pdf"} and all("chunk_uid" in x for x in metas)


def test_incremental_keeps_unchanged_pdfs_and_reuses_vectors(env):
    pdfs, out = env
    PDFIndexer(str(pdfs), str(out), provider=FakeProvider()).build()
    p2 = FakeProvider()
    make_pdf(pdfs / "b.pdf", ["Dai thao duong tip 2 doi noi dung moi hoan toan khac truoc kia."])  # b đổi
    make_pdf(pdfs / "c.pdf", ["Benh phoi tac nghen man tinh chan doan bang do chuc nang ho hap."])  # c mới
    PDFIndexer(str(pdfs), str(out), provider=p2).build()
    m, metas, index = load(out)
    assert {x["pdf_filename"] for x in metas} == {"a.pdf", "b.pdf", "c.pdf"}  # a không mất (lỗi bản cũ)
    status = {p["file"]: p["status"] for p in m["pdfs"]}
    assert status == {"a.pdf": "reused", "b.pdf": "indexed", "c.pdf": "indexed"}
    assert p2.calls == 2  # chỉ mã hóa lại b và c
    assert index.ntotal == 3 == len(json.loads((out / "chunks.json").read_text(encoding="utf-8")))


def test_removed_pdf_is_dropped(env):
    pdfs, out = env
    PDFIndexer(str(pdfs), str(out), provider=FakeProvider()).build()
    (pdfs / "b.pdf").unlink()
    PDFIndexer(str(pdfs), str(out), provider=FakeProvider()).build()
    m, metas, _ = load(out)
    assert {x["pdf_filename"] for x in metas} == {"a.pdf"} and m["totals"]["pdfs"] == 1


def test_model_change_forces_full_rebuild(env):
    pdfs, out = env
    PDFIndexer(str(pdfs), str(out), provider=FakeProvider(rev="r1")).build()
    p2 = FakeProvider(rev="r2")
    m = PDFIndexer(str(pdfs), str(out), provider=p2).build()
    assert p2.calls == 2 and all(p["status"] == "indexed" for p in m["pdfs"])


def test_legacy_index_is_not_overwritten(env, tmp_path):
    pdfs, _ = env
    legacy = tmp_path / "legacy"
    legacy.mkdir()
    (legacy / "faiss.index").write_bytes(b"legacy")
    with pytest.raises(SystemExit):
        PDFIndexer(str(pdfs), str(legacy), provider=FakeProvider()).build()
    assert (legacy / "faiss.index").read_bytes() == b"legacy"


def test_strict_fails_when_pdf_has_no_text(env):
    pdfs, out = env
    make_pdf(pdfs / "scan.pdf", ["", ""])  # PDF không có lớp chữ
    with pytest.raises(SystemExit):
        PDFIndexer(str(pdfs), str(out), provider=FakeProvider()).build(strict=True)
    m = PDFIndexer(str(pdfs), str(out), provider=FakeProvider()).build()  # không strict: ghi nhận cảnh báo
    assert m["pdfs_without_chunks"] == ["scan.pdf"]
