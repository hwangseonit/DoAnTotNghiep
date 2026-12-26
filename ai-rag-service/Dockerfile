FROM python:3.11-slim

WORKDIR /app

# Install system dependencies (bao gồm dependencies cho faiss-cpu)
RUN apt-get update && apt-get install -y \
    gcc \
    g++ \
    curl \
    libopenblas-dev \
    liblapack-dev \
    gfortran \
    && rm -rf /var/lib/apt/lists/*

# Copy ONLY requirements.txt first (for better caching)
# Chỉ khi requirements.txt thay đổi thì mới rebuild layer này
COPY rag-gemini/requirements.txt ./requirements.txt
RUN pip install --no-cache-dir -r requirements.txt

# Copy application files (thay đổi code không ảnh hưởng pip install ở trên)
COPY rag-gemini/ ./rag-gemini/
COPY medical_documents/ ./medical_documents/
COPY indexed_documents/ ./indexed_documents/

# Copy PageIndex if needed for document processing
COPY PageIndex/ ./PageIndex/

# NOTE: vector_db được copy cùng với rag-gemini/ ở trên
# Không cần tạo thư mục rỗng nữa vì đã có data

# Set environment variables
ENV PYTHONUNBUFFERED=1
ENV HOST=0.0.0.0
ENV PORT=8000
ENV AUTO_SELECT_LLM=azure

EXPOSE 8000

# Health check
HEALTHCHECK --interval=30s --timeout=10s --start-period=40s --retries=3 \
    CMD curl -f http://localhost:8000/ || exit 1

CMD ["python", "rag-gemini/backend_gemini.py"]
