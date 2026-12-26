"""DeepSeek làm lựa chọn qua cấu hình + chọn provider + số liệu token/độ trễ (CHATBOT-LLM-PROVIDERS-1).

Không gọi dịch vụ thật, không cần khóa thật: SDK `openai` THẬT chạy trên httpx.MockTransport (kiểm đúng yêu cầu gửi đi, cách đọc
phản hồi, xử lý 401/402/429). Ca DeepSeek thật là NOT RUN cho tới khi tài khoản được nạp tiền.
"""
import json
import re
import sys
from pathlib import Path
from types import SimpleNamespace

import httpx
import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import llm_provider as lp  # noqa: E402
from llm_provider import DeepSeekProvider, GeminiProvider, LLMProviderError, Message  # noqa: E402

SENT_PROMPT = "SENTINEL-PROMPT-DEEPSEEK-123"
SENT_BODY = "SENTINEL-THAN-PHAN-HOI-456"
DUMMY_KEY = "dummy-khong-phai-khoa-that"


def make(handler, thinking=None, **kw):
    from openai import OpenAI
    client = OpenAI(api_key=DUMMY_KEY, base_url="https://api.deepseek.com", max_retries=0,
                    http_client=httpx.Client(transport=httpx.MockTransport(handler)))
    return DeepSeekProvider("deepseek-flash", 0.4, 777, client=client, thinking=thinking, **kw)


def ok_response(text="Trả lời [S1]", usage=True):
    body = {"id": "x", "object": "chat.completion", "created": 1, "model": "deepseek-flash",
            "choices": [{"index": 0, "message": {"role": "assistant", "content": text}, "finish_reason": "stop"}]}
    if usage:
        body["usage"] = {"prompt_tokens": 120, "completion_tokens": 30, "total_tokens": 150}
    return httpx.Response(200, json=body)


# ---------------------------------------------------------------- yêu cầu và phản hồi
def test_request_shape_thinking_disabled_by_default_and_response_parsed():
    seen = []

    def handler(req):
        seen.append(req)
        return ok_response("Đáp án [S2]")
    p = make(handler)
    hist = [Message(role="user", content="câu trước"), Message(role="assistant", content="trả lời trước")]
    assert p.generate("Huyết áp bao nhiêu là cao?", hist) == "Đáp án [S2]"
    r = seen[0]
    assert r.method == "POST" and r.url.path == "/chat/completions"
    assert r.headers["authorization"] == f"Bearer {DUMMY_KEY}"
    body = json.loads(r.content)
    assert body["model"] == "deepseek-flash" and body["max_tokens"] == 777 and body["temperature"] == pytest.approx(0.4)
    assert body["thinking"] == {"type": "disabled"}                       # tắt thinking cho lượt thử đầu
    assert [m["role"] for m in body["messages"]] == ["user", "assistant", "user"]
    assert body["messages"][-1]["content"] == "Huyết áp bao nhiêu là cao?"


def test_thinking_can_be_enabled_by_config(monkeypatch):
    seen = []
    monkeypatch.setenv("DEEPSEEK_THINKING", "enabled")
    p = make(lambda req: (seen.append(req), ok_response())[1])
    p.generate("x")
    assert json.loads(seen[0].content)["thinking"] == {"type": "enabled"}


def test_invalid_thinking_value_rejected():
    with pytest.raises(ValueError):
        DeepSeekProvider("deepseek-flash", 0.4, 10, client=SimpleNamespace(), thinking="maybe")


def test_usage_and_latency_recorded_when_api_returns_them():
    p = make(lambda req: ok_response())
    p.generate("a")
    p.generate("b")
    s = p.usage_summary()
    assert s["calls"] == 2 and s["prompt_tokens"] == 240 and s["completion_tokens"] == 60 and s["total_tokens"] == 300
    assert len(s["latency_ms_each"]) == 2 and s["latency_ms_total"] >= 0
    assert p.usage_summary(since=1)["calls"] == 1


def test_usage_is_none_when_api_does_not_return_numbers():
    p = make(lambda req: ok_response(usage=False))
    p.generate("a")
    s = p.usage_summary()
    assert s["calls"] == 1 and s["total_tokens"] is None and s["latency_ms_total"] >= 0


def test_empty_content_raises_without_leaking():
    def handler(req):
        return httpx.Response(200, json={"id": "x", "object": "chat.completion", "created": 1, "model": "m", "choices": [
            {"index": 0, "message": {"role": "assistant", "content": ""}, "finish_reason": "length"}]})
    with pytest.raises(LLMProviderError) as ei:
        make(handler).generate(SENT_PROMPT)
    assert ei.value.kind == "empty_response" and "length" in str(ei.value) and SENT_PROMPT not in str(ei.value)


# ---------------------------------------------------------------- lỗi 401 / 402 / 429
@pytest.mark.parametrize("status,kind,hint", [
    (401, "auth", "khóa"), (402, "insufficient_balance", "nạp tiền"), (429, "rate_limit", "giới hạn"),
])
def test_http_errors_are_classified_and_not_retried_and_do_not_leak(status, kind, hint):
    calls = []

    def handler(req):
        calls.append(req)
        return httpx.Response(status, json={"error": {"message": f"{SENT_BODY} {SENT_PROMPT}", "type": "x"}})
    p = make(handler)
    with pytest.raises(LLMProviderError) as ei:
        p.generate(SENT_PROMPT)
    e = ei.value
    assert (e.provider, e.kind, e.status) == ("DeepSeek", kind, status)
    assert str(e).startswith("DeepSeek error:") and hint in str(e) and f"mã {status}" in str(e)
    assert SENT_BODY not in str(e) and SENT_PROMPT not in str(e) and DUMMY_KEY not in str(e)
    assert len(calls) == 1, "không được tự thử lại"
    assert p.usage_summary()["calls"] == 0   # lượt lỗi không tính token


def test_other_http_error_reports_type_and_code_only():
    p = make(lambda req: httpx.Response(500, json={"error": {"message": SENT_BODY}}))
    with pytest.raises(LLMProviderError) as ei:
        p.generate("x")
    assert ei.value.status == 500 and SENT_BODY not in str(ei.value)


def test_network_error_is_wrapped():
    def handler(req):
        raise httpx.ConnectError(f"không kết nối được {SENT_BODY}")
    with pytest.raises(LLMProviderError) as ei:
        make(handler).generate("x")
    assert SENT_BODY not in str(ei.value) and str(ei.value).startswith("DeepSeek error:")


def test_backend_contract_error_is_a_plain_exception():
    """backend_gemini bắt `Exception`; LLMProviderError phải là Exception để luồng 'LLM lỗi' hiện tại hoạt động."""
    assert issubclass(LLMProviderError, Exception)


# ---------------------------------------------------------------- khóa và chọn provider
def test_missing_key_is_reported(monkeypatch):
    monkeypatch.delenv("DEEPSEEK_API_KEY", raising=False)
    with pytest.raises(ValueError):
        DeepSeekProvider("deepseek-flash", 0.4, 10)


def _env(monkeypatch, **kw):
    for k in ("GOOGLE_API_KEY", "DEEPSEEK_API_KEY", "OPENAI_API_KEY", "AZURE_CHAT_API_KEY", "AUTO_SELECT_LLM",
              "DEEPSEEK_MODEL", "DEEPSEEK_THINKING"):
        monkeypatch.delenv(k, raising=False)
    for k, v in kw.items():
        monkeypatch.setenv(k, v)


def test_select_deepseek_by_config(monkeypatch):
    _env(monkeypatch, AUTO_SELECT_LLM="deepseek", DEEPSEEK_API_KEY=DUMMY_KEY, GOOGLE_API_KEY=DUMMY_KEY)
    p = lp.select_llm_provider("gemini-3.5-flash-lite", 0.3, 100)
    assert isinstance(p, DeepSeekProvider) and p.model_name == "deepseek-flash" and p.thinking == "disabled"
    assert p.client.base_url.host == "api.deepseek.com"


def test_select_gemini_by_config_even_when_deepseek_key_present(monkeypatch):
    _env(monkeypatch, AUTO_SELECT_LLM="gemini", DEEPSEEK_API_KEY=DUMMY_KEY, GOOGLE_API_KEY=DUMMY_KEY)
    p = lp.select_llm_provider("gemini-3.5-flash-lite", 0.3, 100)
    assert isinstance(p, GeminiProvider) and p.model_name == "gemini-3.5-flash-lite"


def test_deepseek_model_from_env(monkeypatch):
    _env(monkeypatch, AUTO_SELECT_LLM="deepseek", DEEPSEEK_API_KEY=DUMMY_KEY, DEEPSEEK_MODEL="deepseek-v4-pro")
    assert lp.select_llm_provider("x", 0.3, 100).model_name == "deepseek-v4-pro"


def test_default_provider_is_gemini_when_auto_select_unset(monkeypatch):
    _env(monkeypatch, GOOGLE_API_KEY=DUMMY_KEY, DEEPSEEK_API_KEY=DUMMY_KEY, AZURE_CHAT_API_KEY=DUMMY_KEY, OPENAI_API_KEY=DUMMY_KEY)
    p = lp.select_llm_provider("gemini-3.5-flash-lite", 0.3, 100)
    assert isinstance(p, GeminiProvider) and p.model_name == "gemini-3.5-flash-lite"   # không còn ưu tiên Azure


@pytest.mark.parametrize("keys,wanted", [
    ({"DEEPSEEK_API_KEY": DUMMY_KEY}, None),                                  # mặc định gemini nhưng chỉ có khóa DeepSeek
    ({"AZURE_CHAT_API_KEY": DUMMY_KEY, "OPENAI_API_KEY": DUMMY_KEY}, None),   # khóa kế thừa của Azure/OpenAI không được dùng ngầm
    ({"GOOGLE_API_KEY": DUMMY_KEY}, "deepseek"),
    ({"GOOGLE_API_KEY": DUMMY_KEY}, "azure"),
])
def test_missing_key_of_chosen_provider_is_an_error_not_a_silent_fallback(monkeypatch, keys, wanted):
    env = dict(keys)
    if wanted:
        env["AUTO_SELECT_LLM"] = wanted
    _env(monkeypatch, **env)
    with pytest.raises(ValueError) as ei:
        lp.select_llm_provider("x", 0.3, 100)
    assert "API_KEY" in str(ei.value) and DUMMY_KEY not in str(ei.value)


def test_deepseek_selected_only_when_chosen_explicitly(monkeypatch):
    _env(monkeypatch, DEEPSEEK_API_KEY=DUMMY_KEY, AUTO_SELECT_LLM="deepseek")
    assert isinstance(lp.select_llm_provider("x", 0.3, 100), DeepSeekProvider)


def test_auto_select_none_keeps_legacy_behaviour_without_error(monkeypatch):
    _env(monkeypatch, AUTO_SELECT_LLM="none", GOOGLE_API_KEY=DUMMY_KEY)
    assert isinstance(lp.select_llm_provider("x", 0.3, 100), GeminiProvider)   # một khóa duy nhất → tự chọn như trước


# ---------------------------------------------------------------- Gemini: model mặc định và số liệu
def test_default_gemini_model_is_flash_lite():
    src = (ROOT / "backend_gemini.py").read_text(encoding="utf-8")
    assert re.search(r'GEMINI_MODEL = os.getenv\("GEMINI_MODEL", "gemini-3.5-flash-lite"\)', src)
    assert "GEMINI_MODEL=gemini-3.5-flash-lite" in (ROOT / ".env.example").read_text(encoding="utf-8")


def test_gemini_usage_and_latency_recorded_from_real_sdk_response():
    from google import genai
    from google.genai import types

    def handler(req):
        return httpx.Response(200, json={
            "candidates": [{"content": {"role": "model", "parts": [{"text": "Xin chào [S1]"}]}, "finishReason": "STOP"}],
            "usageMetadata": {"promptTokenCount": 200, "candidatesTokenCount": 25, "totalTokenCount": 225}})
    client = genai.Client(api_key=DUMMY_KEY, http_options=types.HttpOptions(
        httpx_client=httpx.Client(transport=httpx.MockTransport(handler))))
    p = GeminiProvider("gemini-3.5-flash-lite", 0.3, 100, client=client)
    assert p.generate("x") == "Xin chào [S1]"
    s = p.usage_summary()
    assert (s["calls"], s["prompt_tokens"], s["completion_tokens"], s["total_tokens"]) == (1, 200, 25, 225)
