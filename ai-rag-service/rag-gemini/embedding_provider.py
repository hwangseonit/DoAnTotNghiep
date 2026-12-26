"""
Embedding Provider - Support for Local, OpenAI, Gemini, and Azure OpenAI
Interactive selection at indexing time
"""

import os
import numpy as np
from pathlib import Path
from typing import List

class EmbeddingProvider:
    """Base class for embedding providers"""
    def encode(self, texts: List[str]) -> np.ndarray:
        """
        Encode texts into embeddings
        
        Args:
            texts: List of text strings to encode
            
        Returns:
            numpy array of shape (len(texts), embedding_dim)
        """
        raise NotImplementedError
    
    def get_dimension(self) -> int:
        """Get embedding dimension"""
        raise NotImplementedError

    def describe(self) -> dict:
        """Thông tin ghi vào index_manifest.json (provider, model, số chiều...)."""
        return {"provider": type(self).__name__, "dimension": self.get_dimension()}

class LocalEmbeddingProvider(EmbeddingProvider):
    """Local Sentence Transformers (FREE, offline)"""
    def __init__(self, model_name: str = "paraphrase-multilingual-mpnet-base-v2"):
        from sentence_transformers import SentenceTransformer
        self.model = SentenceTransformer(model_name)
        self.model_name = model_name
        print(f"✅ Local embedding initialized: {model_name}")
    
    def encode(self, texts: List[str]) -> np.ndarray:
        return self.model.encode(texts, convert_to_numpy=True)
    
    def get_dimension(self) -> int:
        return self.model.get_sentence_embedding_dimension()

class BgeM3EmbeddingProvider(EmbeddingProvider):
    """BAAI/bge-m3 chạy local (dense, 1024 chiều, vector đã chuẩn hóa L2).

    Dùng chung cho lập chỉ mục và truy vấn: tài liệu và câu hỏi đều không cần tiền tố riêng.
    Cấu hình qua biến môi trường (đều có mặc định):
      BGE_M3_MODEL        tên repo Hugging Face hoặc thư mục model local (mặc định BAAI/bge-m3)
      EMBEDDING_DEVICE    cpu | cuda (mặc định cpu, cho máy demo không có GPU)
      EMBEDDING_BATCH     batch khi mã hóa (mặc định 16)
      EMBEDDING_MAX_LEN   số token tối đa mỗi đoạn (mặc định 512)
    """
    PROVIDER_ID = "bge-m3"
    DEFAULT_MODEL = "BAAI/bge-m3"

    def __init__(self, model_name: str = None, device: str = None,
                 batch_size: int = None, max_seq_length: int = None):
        from sentence_transformers import SentenceTransformer
        self.model_name = model_name or os.getenv("BGE_M3_MODEL", self.DEFAULT_MODEL)
        self.device = device or os.getenv("EMBEDDING_DEVICE", "cpu")
        self.batch_size = int(batch_size or os.getenv("EMBEDDING_BATCH", 16))
        self.max_seq_length = int(max_seq_length or os.getenv("EMBEDDING_MAX_LEN", 512))
        self.model = SentenceTransformer(self.model_name, device=self.device)
        self.model.max_seq_length = self.max_seq_length
        self.revision = self._resolve_revision()
        print(f"✅ BGE-M3 embedding initialized: {self.model_name} "
              f"(device={self.device}, dim={self.get_dimension()}, rev={self.revision})")

    def _resolve_revision(self):
        """Mã commit của model trong cache Hugging Face (tên thư mục snapshots/<commit>); None nếu là đường dẫn local."""
        cfg = getattr(self.model[0].auto_model, "config", None)
        rev = getattr(cfg, "_commit_hash", None)
        if rev:
            return rev
        try:
            from huggingface_hub import snapshot_download
            path = Path(snapshot_download(self.model_name, local_files_only=True))
            return path.name if path.parent.name == "snapshots" else None
        except Exception:  # noqa: BLE001
            return None

    def encode(self, texts: List[str]) -> np.ndarray:
        vectors = self.model.encode(
            list(texts),
            batch_size=self.batch_size,
            normalize_embeddings=True,
            convert_to_numpy=True,
            show_progress_bar=len(texts) > 64,
        )
        return np.ascontiguousarray(vectors, dtype=np.float32)

    def get_dimension(self) -> int:
        return int(self.model.get_sentence_embedding_dimension())

    def describe(self) -> dict:
        import sentence_transformers, torch
        return {
            "provider": self.PROVIDER_ID,
            "model": self.model_name,
            "revision": self.revision,
            "dimension": self.get_dimension(),
            "normalized": True,
            "metric": "inner_product",
            "max_seq_length": self.max_seq_length,
            "device": self.device,
            "sentence_transformers": sentence_transformers.__version__,
            "torch": torch.__version__,
        }


class AzureEmbeddingProvider(EmbeddingProvider):
    """Azure OpenAI Embedding (PAID, high quality)"""
    def __init__(self, endpoint: str, deployment: str, api_key: str, batch_size: int = 50, skip_test: bool = False):
        try:
            from openai import OpenAI
        except ImportError:
            raise ImportError(
                "OpenAI package not installed. Please run: pip install openai>=1.0.0"
            )
        
        self.client = OpenAI(base_url=endpoint, api_key=api_key)
        self.deployment = deployment
        self.endpoint = endpoint
        self.batch_size = batch_size  # Process in smaller batches to avoid rate limits
        
        # Known dimension for text-embedding-3-small and text-embedding-ada-002
        if "text-embedding-3-small" in deployment:
            self._dimension = 1536
        elif "text-embedding-ada-002" in deployment:
            self._dimension = 1536
        elif skip_test:
            self._dimension = 1536  # Default dimension
        else:
            # Test connection and get dimension
            test_embedding = self.encode(["test"])
            self._dimension = len(test_embedding[0])
        
        print(f"✅ Azure OpenAI embedding initialized: {deployment}")
        print(f"   Endpoint: {endpoint}")
        print(f"   Dimension: {self._dimension}")
        print(f"   Batch size: {batch_size} (rate limit protection)")
    
    def encode(self, texts: List[str]) -> np.ndarray:
        import time
        from openai import RateLimitError
        
        all_embeddings = []
        
        # Process in batches to avoid rate limits
        for i in range(0, len(texts), self.batch_size):
            batch = texts[i:i + self.batch_size]
            batch_num = i // self.batch_size + 1
            total_batches = (len(texts) + self.batch_size - 1) // self.batch_size
            
            # Retry logic with exponential backoff
            max_retries = 5
            retry_delay = 1  # Start with 1 second
            
            for attempt in range(max_retries):
                try:
                    if len(texts) > self.batch_size:
                        print(f"   Batch {batch_num}/{total_batches} ({len(batch)} texts)...", end=" ", flush=True)
                    
                    response = self.client.embeddings.create(
                        model=self.deployment,
                        input=batch
                    )
                    
                    batch_embeddings = [item.embedding for item in response.data]
                    all_embeddings.extend(batch_embeddings)
                    
                    if len(texts) > self.batch_size:
                        print("✓")
                    
                    # Small delay between batches to respect rate limits
                    if i + self.batch_size < len(texts):
                        time.sleep(1)  # 1 second delay between batches
                    
                    break  # Success, exit retry loop
                
                except RateLimitError as e:
                    if attempt < max_retries - 1:
                        wait_time = retry_delay * (2 ** attempt)  # Exponential backoff
                        print(f"\n⚠️  Rate limit hit. Waiting {wait_time}s... (attempt {attempt + 1}/{max_retries})")
                        time.sleep(wait_time)
                    else:
                        raise Exception(f"Azure OpenAI rate limit exceeded after {max_retries} attempts: {e}")
                
                except Exception as e:
                    raise Exception(f"Azure OpenAI embedding error: {e}")
        
        return np.array(all_embeddings, dtype=np.float32)
    
    def get_dimension(self) -> int:
        return self._dimension

class GeminiEmbeddingProvider(EmbeddingProvider):
    """Google Gemini Embedding (FREE)"""
    def __init__(self, model_name: str = "models/embedding-001", client=None):
        # SDK `google-genai` (thay `google-generativeai` đã ngừng hỗ trợ). Chưa kiểm với dịch vụ thật; không dùng mặc định
        # (mặc định là BGE-M3 local). `client` cho phép thay bằng đối tượng giả khi test.
        if client is None:
            from google import genai
            api_key = os.getenv("GOOGLE_API_KEY")
            if not api_key:
                raise ValueError("GOOGLE_API_KEY not found in .env")
            client = genai.Client(api_key=api_key)
        self.client = client
        self.model_name = model_name
        self._dimension = 768  # Gemini embedding dimension
        
        print(f"✅ Gemini embedding initialized: {model_name}")
    
    def encode(self, texts: List[str]) -> np.ndarray:
        from google.genai import types

        embeddings = []
        for text in texts:
            result = self.client.models.embed_content(
                model=self.model_name,
                contents=text,
                config=types.EmbedContentConfig(task_type="RETRIEVAL_DOCUMENT"),
            )
            embeddings.append(list(result.embeddings[0].values))

        return np.array(embeddings, dtype=np.float32)
    
    def get_dimension(self) -> int:
        return self._dimension

def select_embedding_provider() -> EmbeddingProvider:
    """
    Interactive embedding provider selection
    
    Returns:
        EmbeddingProvider instance
    """
    print("\n" + "="*70)
    print("🔢 CHỌN EMBEDDING PROVIDER")
    print("="*70)
    
    # Check available providers
    has_local = True  # Always available
    has_azure = bool(os.getenv("AZURE_EMBEDDING_API_KEY"))
    has_gemini = bool(os.getenv("GOOGLE_API_KEY"))
    
    providers = []
    
    print("\nEmbedding providers có sẵn:")
    
    if has_local:
        providers.append(("local", "Local (sentence-transformers) - FREE, offline"))
        print(f"  1️⃣  Local (sentence-transformers) - FREE, offline")
    
    if has_azure:
        deployment = os.getenv("AZURE_EMBEDDING_DEPLOYMENT", "text-embedding-3-small")
        providers.append(("azure", f"Azure OpenAI ({deployment}) - PAID, high quality"))
        print(f"  2️⃣  Azure OpenAI ({deployment}) - PAID, high quality ⭐ RECOMMENDED")
    
    if has_gemini:
        providers.append(("gemini", "Gemini Embedding - FREE, online"))
        print(f"  3️⃣  Gemini Embedding - FREE, online")
    
    # Auto-select if only one available
    if len(providers) == 1:
        provider_type = providers[0][0]
        print(f"\n⚡ Auto-selecting {providers[0][1]}")
        return _create_provider(provider_type)
    
    # Ask user to choose
    while True:
        choice = input("\n👉 Chọn embedding provider (1/2/3): ").strip()
        
        if choice == "1" and has_local:
            print("✅ Đã chọn: Local (sentence-transformers)")
            return _create_provider("local")
        
        elif choice == "2" and has_azure:
            print("✅ Đã chọn: Azure OpenAI Embedding")
            return _create_provider("azure")
        
        elif choice == "3" and has_gemini:
            print("✅ Đã chọn: Gemini Embedding")
            return _create_provider("gemini")
        
        else:
            print("❌ Lựa chọn không hợp lệ. Vui lòng chọn lại.")
    
    print("="*70 + "\n")

def _create_provider(provider_type: str) -> EmbeddingProvider:
    """Create embedding provider instance"""
    if provider_type == "local":
        model_name = os.getenv("EMBEDDING_MODEL", "paraphrase-multilingual-mpnet-base-v2")
        return LocalEmbeddingProvider(model_name)
    
    elif provider_type == "azure":
        batch_size = int(os.getenv("AZURE_EMBEDDING_BATCH_SIZE", 50))
        return AzureEmbeddingProvider(
            endpoint=os.getenv("AZURE_EMBEDDING_ENDPOINT"),
            deployment=os.getenv("AZURE_EMBEDDING_DEPLOYMENT"),
            api_key=os.getenv("AZURE_EMBEDDING_API_KEY"),
            batch_size=batch_size
        )
    
    elif provider_type == "gemini":
        return GeminiEmbeddingProvider()

    elif provider_type == "bge-m3":
        return BgeM3EmbeddingProvider()

    else:
        raise ValueError(f"Unknown provider type: {provider_type}")


def create_embedding_provider(provider_type: str = None) -> EmbeddingProvider:
    """Tạo provider không tương tác. provider_type lấy từ tham số hoặc EMBEDDING_PROVIDER
    (bge-m3 | local | azure | gemini; mặc định bge-m3)."""
    provider_type = (provider_type or os.getenv("EMBEDDING_PROVIDER", "bge-m3")).strip().lower()
    return _create_provider(provider_type)
