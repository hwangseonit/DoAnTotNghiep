"""Cách nêu giá của chatbot: luôn "giá dự kiến"; chỉ gọi "ưu đãi" khi dữ liệu có thông tin ưu đãi (CHATBOT-DEFAULT-GEMINI-1).

Dùng chung fixture `be`, `client` và hàm `chat`, `cite_first` của tests/test_chat_flow.py (import từ đó).
"""
import pytest

from test_chat_flow import be, chat, cite_first, client  # noqa: F401  (fixture dùng lại)


class _S:
    def __init__(self, price, promo=None):
        self.price, self.promo_text = price, promo


@pytest.mark.parametrize("raw,expect_in,expect_not", [
    ("Gói có chi phí ưu đãi là 500,000 VNĐ nhé.", ["giá dự kiến"], ["ưu đãi"]),
    ("Giá ưu đãi chỉ còn 500.000đ cho bạn.", ["giá dự kiến"], ["ưu đãi"]),
    ("Đây là gói ưu đãi, giá 500.000 VNĐ.", ["gói, giá 500.000 VNĐ (giá dự kiến)"], ["ưu đãi"]),
    ("Mức giá khuyến mãi là 500,000 đồng.", ["giá dự kiến"], ["khuyến mãi"]),
    ("Chi phí đặc biệt: 500.000 VNĐ.", ["giá dự kiến"], ["đặc biệt"]),
    ("Giá khám là 500.000 VNĐ.", ["500.000 VNĐ (giá dự kiến)"], []),                     # nêu giá không kèm "dự kiến" → thêm
    ("Giá dự kiến là 500.000 VNĐ.", ["Giá dự kiến là 500.000 VNĐ."], ["(giá dự kiến)"]),   # đã có → không lặp
    ("500,000 VNĐ là giá dự kiến của gói.", ["500,000 VNĐ là giá dự kiến của gói."], ["(giá dự kiến)"]),
    ("Có hai mức: 120.000 đ và 500.000 đ.", ["500.000 đ (giá dự kiến)"], []),             # chỉ số tiền trùng giá gói mới gắn nhãn
    ("Bạn đến khám lúc 7:00 sáng nhé.", ["Bạn đến khám lúc 7:00 sáng nhé."], ["dự kiến"]),
])
def test_enforce_price_wording_without_promo_data(be, raw, expect_in, expect_not):
    out = be.enforce_price_wording(raw, [_S(500000)])
    for x in expect_in:
        assert x in out, (raw, out)
    for x in expect_not:
        assert x not in out.lower(), (raw, out)


def test_no_services_means_no_rewrite(be):
    raw = "Chi phí ưu đãi 500.000 VNĐ"
    assert be.enforce_price_wording(raw, []) == raw


def test_promo_words_kept_only_when_data_has_promo(be):
    raw = "Gói đang có ưu đãi, giá ưu đãi 450.000 VNĐ."
    kept = be.enforce_price_wording(raw, [_S(450000, promo="Giảm 10% tháng 11")])
    assert "ưu đãi" in kept and "giá ưu đãi" in kept
    assert "(giá dự kiến)" in kept                       # số tiền vẫn phải kèm nhãn dự kiến
    cleaned = be.enforce_price_wording(raw, [_S(450000)])
    assert "ưu đãi" not in cleaned.lower() and cleaned.startswith("Gói, giá dự kiến 450.000 VNĐ")


@pytest.mark.parametrize("raw", [
    "Gói này đang có ưu đãi hấp dẫn cho bạn.", "Với khuyến mãi tháng này, bạn nên đặt sớm.", "Đang giảm giá nên bạn đặt ngay nhé.",
    "Nhiều ưu đãi đang chờ bạn.",
])
def test_unbacked_promo_words_removed_everywhere(be, raw):
    out = be.enforce_price_wording(raw, [_S(500000)])
    assert not any(w in out.lower() for w in ("ưu đãi", "khuyến mãi", "giảm giá")), (raw, out)
    assert "  " not in out and " ," not in out


def test_medical_phrase_dac_biet_is_not_touched(be):
    raw = "Cần đặc biệt chú ý với trẻ nhỏ; gói giá 500.000 VNĐ."
    out = be.enforce_price_wording(raw, [_S(500000)])
    assert "đặc biệt chú ý" in out


def test_extract_promo_text_only_from_real_fields(be):
    assert be.extract_promo_text({"id": 1, "name": "x", "price": 1, "description": "Ưu đãi lớn"}) is None  # chữ trong mô tả không phải dữ liệu ưu đãi
    assert be.extract_promo_text({"promotion": "Giảm 10%"}) == "Giảm 10%"
    assert be.extract_promo_text({"discountPercent": 15}) == "discountPercent=15"
    assert be.extract_promo_text({"discountPercent": 0, "promotion": ""}) is None


def test_api_catalog_items_have_no_promo(client, be):
    items = be.load_services_from_backend()
    assert items and all(i["promo_text"] is None for i in items)


def test_chat_answer_uses_gia_du_kien_and_drops_unbacked_promo(client):
    client.llm.answer_fn = lambda p: "Gói khám sức khỏe tổng quát giả có chi phí ưu đãi là 500,000 VNĐ, bạn xem giờ trống bên dưới nhé."
    j = chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")
    assert "giá dự kiến" in j["response"] and "ưu đãi" not in j["response"].lower()
    assert j["recommended_services"][0]["promo_text"] is None and j["recommended_services"][0]["price"] == 500000


def test_chat_answer_amount_gets_du_kien_label(client):
    client.llm.answer_fn = lambda p: "Gói khám sức khỏe tổng quát giả giá 500.000 VNĐ."
    assert "500.000 VNĐ (giá dự kiến)" in chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")["response"]


def test_prompt_labels_price_as_du_kien_and_has_rule_and_no_promo_line(client):
    client.llm.answer_fn = cite_first
    chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")
    p = [x for x in client.llm.prompts if "DỊCH VỤ GỢI Ý" in x][-1]
    assert "Giá dự kiến: 500,000 VNĐ" in p and "giá dự kiến 500,000 VNĐ" in p
    assert 'luôn gọi là "giá dự kiến"' in p and "ưu đãi" in p.split("YÊU CẦU:")[1]    # có quy tắc cấm
    assert "Ưu đãi:" not in p.split("YÊU CẦU:")[0]                                  # dữ liệu không có ưu đãi (phần dữ liệu, không tính dòng quy tắc)


def test_prompt_includes_promo_only_when_data_provides_it(client, be, monkeypatch):
    items = [dict(i) for i in be.SERVICE_CACHE]
    for i in items:
        i["promo_text"] = "Giảm 10% đến hết tháng 11" if i["id"] == 7 else None
    monkeypatch.setattr(be, "SERVICE_CACHE", items)
    client.llm.answer_fn = lambda p: "Gói này đang có ưu đãi, giá 500.000 VNĐ."
    j = chat(client, "Cho tôi hỏi gói khám sức khỏe tổng quát")
    p = [x for x in client.llm.prompts if "DỊCH VỤ GỢI Ý" in x][-1]
    assert "Ưu đãi: Giảm 10% đến hết tháng 11" in p
    assert j["recommended_services"][0]["promo_text"] == "Giảm 10% đến hết tháng 11"
    assert "ưu đãi" in j["response"] and "500.000 VNĐ (giá dự kiến)" in j["response"]


def test_root_reports_llm_field(client):
    assert "llm" in client.get("/").json()
