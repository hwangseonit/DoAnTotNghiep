"""
LLM Provider - Support for both Gemini and OpenAI
Interactive selection at startup
"""

import os
import re
from typing import List
from pydantic import BaseModel

# Gemini dùng SDK `google-genai` (thay `google-generativeai` đã ngừng hỗ trợ); nạp lười trong GeminiProvider để
# triển khai chỉ dùng Azure/OpenAI không cần cài SDK này.

# Models
class Message(BaseModel):
    role: str
    content: str

class GeminiEmptyResponse(Exception):
    """Gemini trả về không có văn bản (bị chặn/cắt); thông báo chỉ có finish_reason, không có nội dung."""


class LLMProviderError(Exception):
    """Lỗi gọi LLM đã phân loại. Chỉ có tên provider, mã HTTP và loại lỗi — KHÔNG có prompt hay nội dung phản hồi."""
    def __init__(self, provider: str, kind: str, status=None, detail: str = ""):
        self.provider, self.kind, self.status = provider, kind, status
        super().__init__(f"{provider} error: {kind}" + (f" (mã {status})" if status else "") + (f" — {detail}" if detail else ""))


# Nhãn nguyên nhân do MÌNH định nghĩa (từ vựng cố định) suy ra từ thông điệp lỗi của Google; thông điệp gốc không bao giờ được ghi.
_CATEGORY_RULES = (
    (r"api key not valid|api_key_invalid|invalid api key|api key expired|api key.*(?:revoked|disabled)", "api_key_invalid"),
    (r"pass a valid api key|api key (?:is )?(?:missing|required)|no api key", "api_key_missing"),
    (r"user location is not supported", "location_unsupported"),
    (r"billing", "billing"),
    (r"quota|rate limit|resource has been exhausted|resource_exhausted", "quota"),
    (r"unknown name|invalid json payload|invalid value at|cannot find field", "bad_request_field"),
    (r"input token count|exceeds the maximum|token limit|too long", "input_too_long"),
    (r"developer instruction|system instruction", "system_instruction_unsupported"),
    (r"thinking", "thinking_config"),
    (r"models?/[\w.\-]+ is not found|model.*not found|not supported for generatecontent|is not found for api version", "model_not_found"),
    (r"safety|blocked", "safety_block"),
    (r"permission|denied|forbidden", "permission"),
    (r"unsupported|not supported", "feature_unsupported"),
)
# Tên trường trong YÊU CẦU CỦA MÌNH có thể được Google nhắc tới ("Unknown name \"thinkingConfig\""): chỉ ghi lại nếu nằm trong danh sách này.
_REQUEST_FIELDS = ("temperature", "maxOutputTokens", "max_output_tokens", "contents", "generationConfig", "thinkingConfig",
                   "systemInstruction", "tools", "safetySettings", "topP", "topK", "candidateCount", "responseMimeType")


def gemini_error_detail(e: BaseException) -> str:
    """Mã nguyên nhân ĐÃ LỌC của một lỗi google-genai, để ghi log mà không lộ thân phản hồi/prompt/khóa.

    Gồm (chỉ phần nào khớp mẫu an toàn): trạng thái gRPC dạng hằng số (INVALID_ARGUMENT, NOT_FOUND...) hoặc cụm HTTP chuẩn
    chuẩn hóa (Bad Request → BAD_REQUEST); `reason=` từ ErrorInfo trong error.details (API_KEY_INVALID...); `category=` nhãn của
    mình suy từ thông điệp; `field=` tên trường yêu cầu nằm trong danh sách cho phép. Thông điệp gốc KHÔNG được ghi.
    """
    import re as _re
    parts = []
    status = getattr(e, "status", None)
    if isinstance(status, str):
        st = status.strip()
        if _re.fullmatch(r"[A-Z][A-Z_]{2,40}", st):
            parts.append(st)
        elif _re.fullmatch(r"[A-Za-z][A-Za-z ]{2,40}", st):
            parts.append(st.upper().replace(" ", "_"))
    reasons = []
    try:
        d = getattr(e, "details", None)
        d = d[0] if isinstance(d, list) and d else d
        err = d.get("error", d) if isinstance(d, dict) else {}
        for item in (err.get("details") or []) if isinstance(err, dict) else []:
            r = item.get("reason") if isinstance(item, dict) else None
            if isinstance(r, str) and _re.fullmatch(r"[A-Z][A-Z0-9_]{2,60}", r) and r not in reasons:
                reasons.append(r)
    except Exception:  # noqa: BLE001
        pass
    if reasons:
        parts.append("reason=" + ",".join(reasons))
    msg = getattr(e, "message", None)
    if isinstance(msg, str):
        low = msg.lower()
        for pat, label in _CATEGORY_RULES:
            if _re.search(pat, low):
                parts.append("category=" + label)
                if label == "bad_request_field":
                    for f in _REQUEST_FIELDS:
                        if f.lower() in low:
                            parts.append("field=" + f)
                            break
                break
    return ", ".join(parts)


class LLMProvider:
    """Base class for LLM providers.

    `calls` ghi lại số liệu từng lượt gọi để báo cáo chi phí/độ trễ: {latency_ms, prompt_tokens, completion_tokens,
    total_tokens (None nếu API không trả)}. Không lưu prompt hay phản hồi.
    """
    name = "llm"

    def __init__(self):
        self.calls = []

    def _record(self, started: float, prompt_tokens=None, completion_tokens=None, total_tokens=None):
        import time
        if not hasattr(self, "calls"):
            self.calls = []
        self.calls.append({"latency_ms": round((time.perf_counter() - started) * 1000, 1), "prompt_tokens": prompt_tokens,
                           "completion_tokens": completion_tokens, "total_tokens": total_tokens})

    def usage_summary(self, since: int = 0) -> dict:
        """Tổng hợp các lượt gọi từ chỉ số `since` (số lượt, độ trễ, token; token None nếu API không trả số liệu)."""
        calls = getattr(self, "calls", [])[since:]
        def tot(k):
            vals = [c[k] for c in calls if c[k] is not None]
            return sum(vals) if vals else None
        return {"calls": len(calls), "latency_ms_total": round(sum(c["latency_ms"] for c in calls), 1),
                "latency_ms_each": [c["latency_ms"] for c in calls], "prompt_tokens": tot("prompt_tokens"),
                "completion_tokens": tot("completion_tokens"), "total_tokens": tot("total_tokens")}

    def generate(self, prompt: str, conversation_history: List[Message] = []) -> str:
        raise NotImplementedError

class GeminiProvider(LLMProvider):
    """Google Gemini Provider"""
    name = "gemini"
    def __init__(self, model_name: str, temperature: float, max_tokens: int, api_key: str = None, client=None):
        """client: đối tượng giống `genai.Client` (dùng cho test); mặc định tạo client thật từ GOOGLE_API_KEY."""
        self.model_name = model_name
        self.temperature = temperature
        self.max_tokens = max_tokens
        if client is None:
            from google import genai
            key = api_key or os.getenv("GOOGLE_API_KEY")
            if not key:
                raise ValueError("GOOGLE_API_KEY chưa được đặt")
            client = genai.Client(api_key=key)
        self.client = client
        self.calls = []
        print(f"✅ Gemini initialized: {model_name}")

    def generate(self, prompt: str, conversation_history: List[Message] = []) -> str:
        # Giữ hợp đồng cũ: trả về str; mọi lỗi (mạng, khóa sai, bị chặn, rỗng) → Exception("Gemini error: ...").
        # Thông báo lỗi chỉ chứa loại lỗi/mã, KHÔNG chứa prompt hay nội dung phản hồi.
        import time
        started = time.perf_counter()
        try:
            from google.genai import types
            response = self.client.models.generate_content(
                model=self.model_name,
                contents=prompt,
                config=types.GenerateContentConfig(
                    temperature=self.temperature,
                    max_output_tokens=self.max_tokens,
                ),
            )
            u = getattr(response, "usage_metadata", None)
            self._record(started, getattr(u, "prompt_token_count", None), getattr(u, "candidates_token_count", None),
                         getattr(u, "total_token_count", None))
            text = response.text
            if not text:
                reason = None
                try:
                    reason = response.candidates[0].finish_reason
                except Exception:  # noqa: BLE001
                    pass
                raise GeminiEmptyResponse(f"phản hồi rỗng (finish_reason={reason})")
            return text
        except Exception as e:  # noqa: BLE001
            # Giữ LẠI loại lỗi, mã HTTP và trạng thái dạng hằng số (NOT_FOUND, RESOURCE_EXHAUSTED...) để biết nguyên nhân;
            # KHÔNG đưa thông điệp/thân phản hồi/prompt/khóa vào (str(e) của SDK chứa thân phản hồi lỗi).
            if isinstance(e, GeminiEmptyResponse):
                raise LLMProviderError("Gemini", "empty_response", None, str(e)) from None
            code = getattr(e, "code", None) or getattr(e, "status_code", None)
            raise LLMProviderError("Gemini", type(e).__name__, code if isinstance(code, int) else None,
                                   gemini_error_detail(e)) from None

class OpenAIProvider(LLMProvider):
    """OpenAI Provider"""
    def __init__(self, api_key: str, model_name: str, temperature: float, max_tokens: int):
        try:
            from openai import OpenAI
        except ImportError:
            raise ImportError(
                "OpenAI package not installed. Please run: pip install openai>=1.0.0"
            )
        
        self.client = OpenAI(api_key=api_key)
        self.model_name = model_name
        self.temperature = temperature
        self.max_tokens = max_tokens
        print(f"✅ OpenAI initialized: {model_name}")
    
    def generate(self, prompt: str, conversation_history: List[Message] = []) -> str:
        try:
            # Build messages array
            messages = []
            
            # Add conversation history
            for msg in conversation_history[-7:]:  # Last 7 messages
                messages.append({
                    "role": "assistant" if msg.role == "assistant" else "user",
                    "content": msg.content
                })
            
            # Add current prompt as user message
            messages.append({
                "role": "user",
                "content": prompt
            })
            
            response = self.client.chat.completions.create(
                model=self.model_name,
                messages=messages,
                temperature=self.temperature,
                max_tokens=self.max_tokens
            )
            
            return response.choices[0].message.content
        except Exception as e:
            raise Exception(f"OpenAI error: {e}")

DEEPSEEK_BASE_URL = "https://api.deepseek.com"
DEEPSEEK_DEFAULT_MODEL = "deepseek-flash"
# Giải thích bằng tiếng Việt, hiện cho người vận hành (không chứa nội dung phản hồi)
_DEEPSEEK_HTTP_HINTS = {
    401: ("auth", "khóa DEEPSEEK_API_KEY sai hoặc đã bị thu hồi"),
    402: ("insufficient_balance", "tài khoản DeepSeek hết số dư, cần nạp tiền"),
    429: ("rate_limit", "vượt giới hạn tốc độ/đồng thời, hãy giãn yêu cầu rồi thử lại"),
}


class DeepSeekProvider(LLMProvider):
    """DeepSeek qua API tương thích OpenAI (https://api.deepseek.com).

    Lượt thử đầu TẮT thinking (DEEPSEEK_THINKING=disabled, mặc định) bằng `thinking: {"type": "disabled"}`; đặt `enabled`
    để bật. Khóa đọc từ biến môi trường DEEPSEEK_API_KEY của backend; model từ DEEPSEEK_MODEL (mặc định deepseek-flash).
    Lỗi 401/402/429 được phân loại thành LLMProviderError, KHÔNG tự thử lại (tránh tốn tiền/đồng thời); hợp đồng với
    backend vẫn là Exception("... error: ...").
    """
    name = "deepseek"

    def __init__(self, model_name: str, temperature: float, max_tokens: int, api_key: str = None, client=None,
                 thinking: str = None, base_url: str = None):
        super().__init__()
        self.model_name = model_name
        self.temperature = temperature
        self.max_tokens = max_tokens
        self.thinking = (thinking or os.getenv("DEEPSEEK_THINKING", "disabled")).strip().lower()
        if self.thinking not in ("disabled", "enabled"):
            raise ValueError("DEEPSEEK_THINKING phải là disabled hoặc enabled")
        if client is None:
            from openai import OpenAI
            key = api_key or os.getenv("DEEPSEEK_API_KEY")
            if not key:
                raise ValueError("DEEPSEEK_API_KEY chưa được đặt")
            client = OpenAI(api_key=key, base_url=base_url or os.getenv("DEEPSEEK_BASE_URL", DEEPSEEK_BASE_URL),
                            max_retries=0, timeout=60)
        self.client = client
        print(f"✅ DeepSeek initialized: {model_name} (thinking={self.thinking})")

    def generate(self, prompt: str, conversation_history: List[Message] = []) -> str:
        import time
        started = time.perf_counter()
        messages = [{"role": "assistant" if m.role == "assistant" else "user", "content": m.content}
                    for m in conversation_history[-7:]]
        messages.append({"role": "user", "content": prompt})
        try:
            resp = self.client.chat.completions.create(
                model=self.model_name, messages=messages, temperature=self.temperature, max_tokens=self.max_tokens,
                extra_body={"thinking": {"type": self.thinking}})
        except Exception as e:  # noqa: BLE001
            status = getattr(e, "status_code", None) or getattr(getattr(e, "response", None), "status_code", None)
            if status in _DEEPSEEK_HTTP_HINTS:
                kind, hint = _DEEPSEEK_HTTP_HINTS[status]
                raise LLMProviderError("DeepSeek", kind, status, hint) from None
            raise LLMProviderError("DeepSeek", type(e).__name__, status) from None
        u = getattr(resp, "usage", None)
        self._record(started, getattr(u, "prompt_tokens", None), getattr(u, "completion_tokens", None),
                     getattr(u, "total_tokens", None))
        try:
            text = resp.choices[0].message.content
            reason = resp.choices[0].finish_reason
        except Exception:  # noqa: BLE001
            text, reason = None, None
        if not text:
            raise LLMProviderError("DeepSeek", "empty_response", None, f"finish_reason={reason}")
        return text


class AzureOpenAIProvider(LLMProvider):
    """Azure OpenAI Provider (More stable than OpenAI)"""
    def __init__(self, endpoint: str, deployment: str, api_key: str, temperature: float, max_tokens: int):
        try:
            from openai import OpenAI
        except ImportError:
            raise ImportError(
                "OpenAI package not installed. Please run: pip install openai>=1.0.0"
            )
        
        self.client = OpenAI(base_url=endpoint, api_key=api_key)
        self.deployment = deployment
        self.temperature = temperature
        self.max_tokens = max_tokens
        self.endpoint = endpoint
        print(f"✅ Azure OpenAI initialized: {deployment}")
        print(f"   Endpoint: {endpoint}")
    
    def generate(self, prompt: str, conversation_history: List[Message] = []) -> str:
        try:
            # Build messages array
            messages = []
            
            # Add conversation history
            for msg in conversation_history[-7:]:  # Last 7 messages
                messages.append({
                    "role": "assistant" if msg.role == "assistant" else "user",
                    "content": msg.content
                })
            
            # Add current prompt as user message
            messages.append({
                "role": "user",
                "content": prompt
            })
            
            response = self.client.chat.completions.create(
                model=self.deployment,
                messages=messages,
                temperature=self.temperature,
                max_tokens=self.max_tokens
            )
            
            return response.choices[0].message.content
        except Exception as e:
            raise Exception(f"Azure OpenAI error: {e}")

def select_llm_provider(
    gemini_model: str,
    temperature: float,
    max_tokens: int
) -> LLMProvider:
    """
    Interactive LLM provider selection at startup
    
    Returns:
        LLMProvider instance (Gemini, OpenAI, or Azure OpenAI)
    """
    # Nhà cung cấp mặc định là GEMINI khi AUTO_SELECT_LLM không đặt (CHATBOT-DEFAULT-GEMINI-1). Đặt azure | deepseek | openai để
    # đổi; "none" = bỏ tự chọn (chọn tay/theo khóa như trước, dùng cho test).
    auto_select = os.getenv("AUTO_SELECT_LLM", "").strip().lower() or "gemini"
    
    print("\n" + "="*70)
    print("🤖 CHỌN AI RESPONSE PROVIDER")
    print("="*70)
    
    # Check available providers
    has_gemini = bool(os.getenv("GOOGLE_API_KEY"))
    has_openai = bool(os.getenv("OPENAI_API_KEY"))
    has_azure = bool(os.getenv("AZURE_CHAT_API_KEY"))
    has_deepseek = bool(os.getenv("DEEPSEEK_API_KEY"))
    
    if not has_gemini and not has_openai and not has_azure and not has_deepseek:
        raise ValueError(
            "❌ Không tìm thấy API key nào!\n"
            "Vui lòng thêm GOOGLE_API_KEY, DEEPSEEK_API_KEY, OPENAI_API_KEY, hoặc AZURE_CHAT_API_KEY vào file .env"
        )
    
    # Đã chọn một nhà cung cấp (kể cả mặc định) mà thiếu khóa của nó → BÁO LỖI, không âm thầm chuyển sang nhà cung cấp khác
    # (tránh vô tình gọi Azure/OpenAI bằng khóa kế thừa trong .env).
    wanted = {"gemini": ("GOOGLE_API_KEY", has_gemini), "azure": ("AZURE_CHAT_API_KEY", has_azure),
              "deepseek": ("DEEPSEEK_API_KEY", has_deepseek), "openai": ("OPENAI_API_KEY", has_openai)}
    if auto_select in wanted and not wanted[auto_select][1]:
        raise ValueError(
            f"Nhà cung cấp LLM được chọn là '{auto_select}' nhưng chưa có {wanted[auto_select][0]} trong biến môi trường. "
            "Đặt khóa đó, hoặc đặt AUTO_SELECT_LLM sang nhà cung cấp khác (gemini | azure | deepseek | openai).")

    # Auto-select (mặc định gemini, hoặc theo AUTO_SELECT_LLM)
    if auto_select == "azure" and has_azure:
        azure_deployment = os.getenv("AZURE_CHAT_DEPLOYMENT", "gpt-oss-120b")
        print(f"⚡ Auto-selected from .env: Azure OpenAI ({azure_deployment})")
        print("="*70 + "\n")
        return _create_llm_provider("azure", gemini_model, temperature, max_tokens)
    
    elif auto_select == "gemini" and has_gemini:
        print(f"⚡ Auto-selected (AUTO_SELECT_LLM={auto_select}, mặc định gemini): Google Gemini ({gemini_model})")
        print("="*70 + "\n")
        return _create_llm_provider("gemini", gemini_model, temperature, max_tokens)
    
    elif auto_select == "deepseek" and has_deepseek:
        print(f"⚡ Auto-selected from .env: DeepSeek ({os.getenv('DEEPSEEK_MODEL', DEEPSEEK_DEFAULT_MODEL)})")
        print("="*70 + "\n")
        return _create_llm_provider("deepseek", gemini_model, temperature, max_tokens)

    elif auto_select == "openai" and has_openai:
        openai_model = os.getenv("OPENAI_MODEL", "gpt-3.5-turbo")
        print(f"⚡ Auto-selected from .env: OpenAI ({openai_model})")
        print("="*70 + "\n")
        return _create_llm_provider("openai", gemini_model, temperature, max_tokens)
    
    providers = []
    
    print("\nAPI Keys có sẵn:")
    if has_gemini:
        providers.append(("gemini", f"Google Gemini ({gemini_model}) - FREE"))
        print(f"  1️⃣  Google Gemini ({gemini_model}) - FREE")
    
    if has_deepseek:
        providers.append(("deepseek", f"DeepSeek ({os.getenv('DEEPSEEK_MODEL', DEEPSEEK_DEFAULT_MODEL)}) - PAID"))
        print(f"  4️⃣  DeepSeek ({os.getenv('DEEPSEEK_MODEL', DEEPSEEK_DEFAULT_MODEL)}) - PAID")

    if has_azure:
        azure_deployment = os.getenv("AZURE_CHAT_DEPLOYMENT", "gpt-oss-120b")
        providers.append(("azure", f"Azure OpenAI ({azure_deployment}) - PAID ⭐"))
        print(f"  2️⃣  Azure OpenAI ({azure_deployment}) - PAID, stable ⭐ RECOMMENDED")
    
    if has_openai:
        openai_model = os.getenv("OPENAI_MODEL", "gpt-3.5-turbo")
        providers.append(("openai", f"OpenAI ({openai_model}) - PAID"))
        print(f"  3️⃣  OpenAI ({openai_model}) - PAID")
    
    # Auto-select if only one available
    if len(providers) == 1:
        provider_type = providers[0][0]
        print(f"\n⚡ Auto-selecting {providers[0][1]}")
        return _create_llm_provider(provider_type, gemini_model, temperature, max_tokens)
    
    # Check if running in non-interactive mode (Docker, no TTY)
    import sys
    if not sys.stdin.isatty():
        # Non-interactive mode: auto-select Azure (preferred) or first available
        if has_azure:
            print("\n⚡ Non-interactive mode: Auto-selecting Azure OpenAI")
            return _create_llm_provider("azure", gemini_model, temperature, max_tokens)
        else:
            provider_type = providers[0][0]
            print(f"\n⚡ Non-interactive mode: Auto-selecting {providers[0][1]}")
            return _create_llm_provider(provider_type, gemini_model, temperature, max_tokens)
    
    # Interactive mode - ask user
    try:
        while True:
            choice = input("\n👉 Chọn AI provider (1/2/3/4): ").strip()
            
            if choice == "1" and has_gemini:
                print("✅ Đã chọn: Google Gemini")
                return _create_llm_provider("gemini", gemini_model, temperature, max_tokens)
            
            elif choice == "2" and has_azure:
                print("✅ Đã chọn: Azure OpenAI")
                return _create_llm_provider("azure", gemini_model, temperature, max_tokens)
            
            elif choice == "4" and has_deepseek:
                print("✅ Đã chọn: DeepSeek")
                return _create_llm_provider("deepseek", gemini_model, temperature, max_tokens)

            elif choice == "3" and has_openai:
                print("✅ Đã chọn: OpenAI")
                return _create_llm_provider("openai", gemini_model, temperature, max_tokens)
            
            else:
                print("❌ Lựa chọn không hợp lệ. Vui lòng chọn lại.")
    except EOFError:
        # EOF error (e.g., in Docker) - fallback to Azure or first available
        if has_azure:
            print("\n⚡ EOF detected: Auto-selecting Azure OpenAI")
            return _create_llm_provider("azure", gemini_model, temperature, max_tokens)
        else:
            provider_type = providers[0][0]
            print(f"\n⚡ EOF detected: Auto-selecting {providers[0][1]}")
            return _create_llm_provider(provider_type, gemini_model, temperature, max_tokens)
    
    print("="*70 + "\n")

def _create_llm_provider(
    provider_type: str,
    gemini_model: str,
    temperature: float,
    max_tokens: int
) -> LLMProvider:
    """Create LLM provider instance"""
    if provider_type == "gemini":
        return GeminiProvider(gemini_model, temperature, max_tokens)
    
    elif provider_type == "deepseek":
        return DeepSeekProvider(os.getenv("DEEPSEEK_MODEL", DEEPSEEK_DEFAULT_MODEL), temperature, max_tokens)

    elif provider_type == "azure":
        return AzureOpenAIProvider(
            endpoint=os.getenv("AZURE_CHAT_ENDPOINT"),
            deployment=os.getenv("AZURE_CHAT_DEPLOYMENT"),
            api_key=os.getenv("AZURE_CHAT_API_KEY"),
            temperature=temperature,
            max_tokens=max_tokens
        )
    
    elif provider_type == "openai":
        openai_model = os.getenv("OPENAI_MODEL", "gpt-3.5-turbo")
        return OpenAIProvider(
            os.getenv("OPENAI_API_KEY"),
            openai_model,
            temperature,
            max_tokens
        )
    
    else:
        raise ValueError(f"Unknown provider type: {provider_type}")
