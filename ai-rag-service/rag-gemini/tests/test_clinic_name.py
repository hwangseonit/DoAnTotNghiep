"""Tên phòng khám trong lời chào và prompt chính: một giá trị chung (CLINIC_NAME), đúng tên trên web bệnh nhân."""
import pytest

from test_chat_flow import be, chat, client  # noqa: F401  (fixture dùng lại)

NAME = "Phòng Khám Đa Khoa Thông Minh"


def test_default_clinic_name_matches_web(be):
    assert be.CLINIC_NAME == NAME


def test_no_old_clinic_name_left_in_source():
    from pathlib import Path
    src = (Path(__file__).resolve().parents[1] / "backend_gemini.py").read_text(encoding="utf-8")
    assert "Thái Hà" not in src


def test_two_questions_in_a_new_conversation_use_the_shared_name(client):
    # câu 1 (cuộc trò chuyện mới, chưa có lịch sử): lời chào ví dụ trong prompt có đúng tên
    chat(client, "Chào bạn")
    p1 = client.llm.prompts[-1]
    assert f"Bạn là trợ lý y tế AI của {NAME}." in p1
    assert f"Tôi là trợ lý y tế AI của {NAME}." in p1
    assert "{CLINIC_NAME}" not in p1 and "Thái Hà" not in p1
    # câu 2 (cùng cuộc trò chuyện, có lịch sử): prompt chính vẫn có đúng tên
    hist = [{"role": "user", "content": "Chào bạn"}, {"role": "assistant", "content": f"Chào bạn! Tôi là trợ lý của {NAME}."}]
    chat(client, "Bạn là trợ lý của phòng khám nào?", conversation_history=hist, conversation_id=555)
    p2 = client.llm.prompts[-1]
    assert f"Bạn là trợ lý y tế AI của {NAME}." in p2 and "Thái Hà" not in p2


def test_clinic_name_can_be_overridden_by_env(be, client, monkeypatch):
    monkeypatch.setattr(be, "CLINIC_NAME", "Phòng Khám Thử")
    chat(client, "Chào bạn")
    p = client.llm.prompts[-1]
    assert "trợ lý y tế AI của Phòng Khám Thử." in p and NAME not in p
