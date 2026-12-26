"""CHATBOT-INTENT-1: câu hỏi triệu chứng/thuốc KHÔNG bị chào hàng gói/dịch vụ; từ khóa "gói khám" không "dính" sang câu sau;
không khẳng định phòng khám có thuốc. Dùng chung fixture của tests/test_chat_flow.py (Gemini giả, Java giả)."""
import pytest

from test_chat_flow import be, chat, client  # noqa: F401  (fixture dùng lại)

H = lambda *pairs: [{"role": r, "content": c} for r, c in pairs]  # noqa: E731


def test_catalog_keyword_does_not_leak_to_next_symptom_question(client):
    hist = H(("user", "Phòng khám có những gói khám tổng quát nào?"), ("assistant", "Có gói khám sức khỏe tổng quát."))
    j = chat(client, "bị đau bụng nên uống thuốc gì", conversation_history=hist)
    assert j["recommended_services"] == []


def test_symptom_question_has_no_catalog_in_prompt(client):
    chat(client, "Mình bị đau bụng bên trái rốn")
    p = client.llm.prompts[-1]
    assert "DỊCH VỤ & GÓI KHÁM CÓ SẴN" not in p
    assert "KHÔNG hỏi về gói khám/dịch vụ/giá/đặt lịch" in p


def test_explicit_service_question_still_gets_services_and_catalog(client):
    j = chat(client, "Phòng khám có những gói khám tổng quát nào?")
    assert j["recommended_services"], j
    assert "DỊCH VỤ & GÓI KHÁM CÓ SẴN" in client.llm.prompts[-1]


def test_short_followup_about_catalog_keeps_context(client):
    hist = H(("user", "Phòng khám có những gói khám tổng quát nào?"), ("assistant", "Có gói giả."))
    j = chat(client, "còn gói nào khác không", conversation_history=hist)
    assert j["recommended_services"], j


def test_unrequested_sales_sentences_are_stripped_from_medical_answer(client):
    client.llm.answer_fn = lambda p: ("Đau bụng bên trái rốn có thể do rối loạn tiêu hóa. Bạn nên theo dõi thêm.\n\n"
                                      "Bạn có thể tham khảo Khám bệnh ban đầu với giá dự kiến 120,000 VNĐ. "
                                      "Bạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" nhé!")
    j = chat(client, "Mình bị đau bụng bên trái rốn")
    r = j["response"]
    assert "rối loạn tiêu hóa" in r and "theo dõi" in r
    assert "VNĐ" not in r and "Mở màn đặt lịch" not in r and "giờ còn trống" not in r


def test_sales_sentences_are_kept_when_user_asks_about_services(client):
    client.llm.answer_fn = lambda p: "Gói khám sức khỏe tổng quát giá dự kiến 500,000 VNĐ."
    j = chat(client, "Phòng khám có những gói khám tổng quát nào?")
    assert "giá dự kiến" in j["response"]


def test_clinic_stock_claim_removed(client):
    client.llm.answer_fn = lambda p: ("Phòng khám chúng tôi có các loại thuốc giảm đau như paracetamol hoặc ibuprofen. "
                                      "Bạn không nên tự dùng thuốc khi chưa rõ nguyên nhân.")
    j = chat(client, "Phòng khám của các bạn có thuốc trị đau bụng không")
    assert "paracetamol" not in j["response"]
    assert "không nên tự dùng thuốc" in j["response"]


@pytest.mark.parametrize("raw", ["Chỉ có câu bán hàng giá dự kiến 100,000 VNĐ."])
def test_never_returns_empty_answer(be, raw):
    assert be.strip_unrequested_sales(raw) == raw


def test_urgent_symptom_still_recommends_doctor(client):
    j = chat(client, "Tôi bị đau ngực dữ dội, muốn đặt lịch gặp bác sĩ")
    assert j["recommended_doctors"], j
