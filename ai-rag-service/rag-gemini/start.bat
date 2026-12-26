@echo off
REM Quick Start Script for RAG-Gemini

echo ============================================================
echo   RAG-GEMINI MEDICAL CHATBOT - QUICK START
echo ============================================================
echo.

REM Check if vector DB exists
if not exist "vector_db\faiss.index" (
    echo [STEP 1/2] Indexing PDFs...
    echo This will take 2-5 minutes on first run
    echo.
    py pdf_indexer.py
    if errorlevel 1 (
        echo.
        echo ERROR: Indexing failed!
        pause
        exit /b 1
    )
    echo.
    echo ============================================================
    echo.
) else (
    echo [INFO] Vector DB already exists, skipping indexing
    echo        To re-index, delete vector_db folder and run again
    echo.
)

echo [STEP 2/2] Starting backend server...
echo.
echo Server will be available at: http://127.0.0.1:8000
echo Open test-chatbot.html in browser to test
echo.
echo Press Ctrl+C to stop server
echo ============================================================
echo.

py backend_gemini.py
