"""GeminiProvider trên SDK `google-genai` (CHATBOT-LIVE-FLOW-1).

Không gọi dịch vụ thật và không cần khóa: (1) client giả để kiểm cách gọi; (2) SDK THẬT được cài đặt nhưng chuyển HTTP vào
httpx.MockTransport để kiểm đúng yêu cầu SDK gửi đi (đường dẫn, khóa, nội dung, cấu hình sinh) và cách đọc phản hồi.
Việc gọi Gemini thật là NOT RUN (chưa có khóa).
"""
import json
import sys
from pathlib import Path
from types import SimpleNamespace

import httpx
import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from llm_provider import GeminiProvider  # noqa: E402

SECRET_PROMPT = "SENTINEL-PROMPT-KHONG-DUOC-LO-123"


class FakeModels:
    def __init__(self, text="Xin chào [S1]", raises=None):
        self.calls, self.text, self.raises = [], text, raises

    def generate_content(self, **kw):
        self.calls.append(kw)
        if self.raises:
            raise self.raises
        return SimpleNamespace(text=self.text, candidates=[SimpleNamespace(finish_reason="STOP")])


def provider(models):
    return GeminiProvider("gemini-2.5-flash", 0.3, 321, client=SimpleNamespace(models=models))


def test_generate_passes_model_prompt_and_config_and_returns_text():
    m = FakeModels("Trả lời [S1]")
    out = provider(m).generate("Câu hỏi thử", [])
    assert out == "Trả lời [S1]"
    kw = m.calls[0]
    assert kw["model"] == "gemini-2.5-flash" and kw["contents"] == "Câu hỏi thử"
    assert kw["config"].temperature == pytest.approx(0.3) and kw["config"].max_output_tokens == 321


def test_empty_response_raises_without_content():
    with pytest.raises(Exception) as ei:
        provider(FakeModels(text=None)).generate(SECRET_PROMPT)
    msg = str(ei.value)
    assert msg.startswith("Gemini error:") and "finish_reason" in msg and SECRET_PROMPT not in msg


def test_sdk_error_message_does_not_leak_prompt_or_error_text():
    class Boom(Exception):
        code = 429
    with pytest.raises(Exception) as ei:
        provider(FakeModels(raises=Boom(f"quota exceeded for prompt {SECRET_PROMPT}"))).generate(SECRET_PROMPT)
    msg = str(ei.value)
    assert msg.startswith("Gemini error: Boom") and "429" in msg
    assert SECRET_PROMPT not in msg and "quota" not in msg


def test_missing_key_is_reported(monkeypatch):
    monkeypatch.delenv("GOOGLE_API_KEY", raising=False)
    with pytest.raises(ValueError):
        GeminiProvider("gemini-2.5-flash", 0.3, 100)


def _real_sdk_client(handler):
    from google import genai
    from google.genai import types
    http = httpx.Client(transport=httpx.MockTransport(handler))
    return genai.Client(api_key="DUMMY-KHONG-PHAI-KHOA-THAT", http_options=types.HttpOptions(httpx_client=http))


def test_real_sdk_request_shape_and_response_parsing():
    seen = []

    def handler(request: httpx.Request):
        seen.append(request)
        return httpx.Response(200, json={"candidates": [{"content": {"role": "model", "parts": [{"text": "Đáp án [S2]"}]},
                                                         "finishReason": "STOP"}]})

    p = GeminiProvider("gemini-2.5-flash", 0.25, 640, client=_real_sdk_client(handler))
    assert p.generate("Huyết áp bao nhiêu là cao?") == "Đáp án [S2]"
    req = seen[0]
    assert req.method == "POST" and req.url.path.endswith("/models/gemini-2.5-flash:generateContent")
    assert req.headers.get("x-goog-api-key") == "DUMMY-KHONG-PHAI-KHOA-THAT"
    body = json.loads(req.content)
    assert body["contents"][0]["parts"][0]["text"] == "Huyết áp bao nhiêu là cao?"
    assert body["generationConfig"]["temperature"] == pytest.approx(0.25) and body["generationConfig"]["maxOutputTokens"] == 640


def test_real_sdk_blocked_or_empty_candidate_raises():
    def handler(request):
        return httpx.Response(200, json={"candidates": [{"finishReason": "SAFETY"}],
                                         "promptFeedback": {"blockReason": "SAFETY"}})
    with pytest.raises(Exception) as ei:
        GeminiProvider("gemini-2.5-flash", 0.3, 100, client=_real_sdk_client(handler)).generate(SECRET_PROMPT)
    assert str(ei.value).startswith("Gemini error:") and SECRET_PROMPT not in str(ei.value)


def test_real_sdk_http_error_is_wrapped_without_body_or_prompt():
    def handler(request):
        return httpx.Response(400, json={"error": {"code": 400, "message": f"API key not valid {SECRET_PROMPT}", "status": "INVALID_ARGUMENT"}})
    with pytest.raises(Exception) as ei:
        GeminiProvider("gemini-2.5-flash", 0.3, 100, client=_real_sdk_client(handler)).generate(SECRET_PROMPT)
    msg = str(ei.value)
    assert msg.startswith("Gemini error: ClientError") and "400" in msg and SECRET_PROMPT not in msg


def test_gemini_embedding_provider_uses_new_sdk_client():
    from embedding_provider import GeminiEmbeddingProvider

    class FakeEmbModels:
        def embed_content(self, model, contents, config):
            assert config.task_type == "RETRIEVAL_DOCUMENT"
            return SimpleNamespace(embeddings=[SimpleNamespace(values=[0.1, 0.2, 0.3])])

    e = GeminiEmbeddingProvider(client=SimpleNamespace(models=FakeEmbModels()))
    v = e.encode(["a", "b"])
    assert v.shape == (2, 3) and v.dtype.name == "float32"


def test_no_legacy_sdk_imported_in_source():
    bad = []
    for f in ROOT.glob("*.py"):
        text = f.read_text(encoding="utf-8")
        if "import google.generativeai" in text or "from google.generativeai" in text:
            bad.append(f.name)
    assert bad == [], bad
    assert "google.generativeai" not in sys.modules


# ---------------------------------------------------------------- CHATBOT-GEMINI-ERRORS-1: giữ loại lỗi + mã, không lộ khóa/prompt/thân phản hồi
@pytest.mark.parametrize("http,status_name,cls", [
    (404, "NOT_FOUND", "ClientError"), (429, "RESOURCE_EXHAUSTED", "ClientError"), (403, "PERMISSION_DENIED", "ClientError"),
    (400, "INVALID_ARGUMENT", "ClientError"), (500, "INTERNAL", "ServerError"), (503, "UNAVAILABLE", "ServerError"),
])
def test_real_sdk_error_keeps_kind_http_code_and_status_without_leaking(http, status_name, cls):
    key = "DUMMY-KHONG-PHAI-KHOA-THAT"

    def handler(request):
        return httpx.Response(http, json={"error": {"code": http, "status": status_name,
                                                    "message": f"loi tuy y; key={key}; {SECRET_PROMPT}; SENTINEL-THAN-PHAN-HOI"}})
    with pytest.raises(Exception) as ei:
        GeminiProvider("gemini-3.5-flash-lite", 0.3, 100, client=_real_sdk_client(handler)).generate(SECRET_PROMPT)
    msg = str(ei.value)
    assert msg == f"Gemini error: {cls} (mã {http}) — {status_name}", msg
    for bad in (key, SECRET_PROMPT, "SENTINEL-THAN-PHAN-HOI", "loi tuy y"):
        assert bad not in msg
    from llm_provider import LLMProviderError
    assert isinstance(ei.value, LLMProviderError) and ei.value.status == http and ei.value.provider == "Gemini"


def test_error_with_unsafe_status_text_drops_it():
    class Weird(Exception):
        code = 418
        status = "tôi là ấm trà có chứa nội dung tùy ý"
    with pytest.raises(Exception) as ei:
        provider(FakeModels(raises=Weird("x"))).generate("p")
    assert str(ei.value) == "Gemini error: Weird (mã 418)"


def test_empty_response_is_classified_as_empty_response():
    from llm_provider import LLMProviderError
    with pytest.raises(LLMProviderError) as ei:
        provider(FakeModels(text=None)).generate("p")
    assert ei.value.kind == "empty_response" and "finish_reason" in str(ei.value)


# ---------------------------------------------------------------- CHATBOT-GEMINI-QUICKCHECK-1: mã nguyên nhân đã lọc của Google
def _err_via_real_sdk(http, *, json_body=None, text_body=None):
    def handler(request):
        if text_body is not None:
            return httpx.Response(http, text=text_body)
        return httpx.Response(http, json=json_body)
    with pytest.raises(Exception) as ei:
        GeminiProvider("gemini-3.5-flash-lite", 0.9, 2048, client=_real_sdk_client(handler)).generate(SECRET_PROMPT)
    return str(ei.value)


def test_api_key_invalid_reason_is_kept_from_error_details():
    body = {"error": {"code": 400, "message": "API key not valid. Please pass a valid API key.", "status": "INVALID_ARGUMENT",
                      "details": [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "API_KEY_INVALID",
                                   "domain": "googleapis.com", "metadata": {"service": "generativelanguage.googleapis.com"}}]}}
    msg = _err_via_real_sdk(400, json_body=body)
    assert msg == "Gemini error: ClientError (mã 400) — INVALID_ARGUMENT, reason=API_KEY_INVALID, category=api_key_invalid", msg
    for bad in ("Please pass", "googleapis", "metadata", SECRET_PROMPT):
        assert bad not in msg


def test_list_wrapped_error_body_is_handled():
    body = [{"error": {"code": 400, "message": "API key not valid.", "status": "INVALID_ARGUMENT",
                       "details": [{"reason": "API_KEY_INVALID"}]}}]
    assert "reason=API_KEY_INVALID" in _err_via_real_sdk(400, json_body=body)


def test_invalid_argument_unknown_field_keeps_category_and_known_field_only():
    body = {"error": {"code": 400, "status": "INVALID_ARGUMENT",
                      "message": 'Invalid JSON payload received. Unknown name "thinkingConfig" at \'generation_config\': Cannot find field. SENTINEL-X'}}
    msg = _err_via_real_sdk(400, json_body=body)
    assert msg == "Gemini error: ClientError (mã 400) — INVALID_ARGUMENT, category=bad_request_field, field=thinkingConfig", msg
    assert "SENTINEL-X" not in msg and "generation_config" not in msg


def test_non_json_error_body_uses_normalized_http_phrase():
    msg = _err_via_real_sdk(400, text_body=f"<html>Bad Request {SECRET_PROMPT}</html>")
    assert msg == "Gemini error: ClientError (mã 400) — BAD_REQUEST", msg
    assert SECRET_PROMPT not in msg


@pytest.mark.parametrize("message,label", [
    ("models/gemini-9 is not found for API version v1beta, or is not supported for generateContent", "model_not_found"),
    ("User location is not supported for the API use.", "location_unsupported"),
    ("Resource has been exhausted (e.g. check quota).", "quota"),
    ("The input token count exceeds the maximum number of tokens allowed", "input_too_long"),
    ("Developer instruction is not enabled for models/x", "system_instruction_unsupported"),
    ("Thinking budget is not supported for this model", "thinking_config"),
    ("Please enable billing on your project", "billing"),
])
def test_message_is_classified_into_fixed_vocabulary_and_never_logged(message, label):
    from llm_provider import gemini_error_detail
    e = SimpleNamespace(status="INVALID_ARGUMENT", message=message + " SENTINEL-NOI-DUNG", details=None)
    d = gemini_error_detail(e)
    assert f"category={label}" in d and "SENTINEL-NOI-DUNG" not in d and message not in d


def test_unsafe_reason_and_status_are_dropped():
    from llm_provider import gemini_error_detail
    e = SimpleNamespace(status="tôi là chuỗi lạ, có SENTINEL", message=None,
                        details={"error": {"details": [{"reason": "chứa khoảng trắng SENTINEL"}, {"reason": "RATE_LIMIT_EXCEEDED"}]}})
    assert gemini_error_detail(e) == "reason=RATE_LIMIT_EXCEEDED"
