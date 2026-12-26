# Nghiệm thu trình duyệt một vòng: hỏi gói khám -> bấm sang đúng gói -> kiểm giá và giờ trống -> DỪNG trước "Xác nhận đặt lịch".
# Dữ liệu GIẢ (Java giả :18080), chatbot thật (BGE-M3 + FAISS) :18000, web :15173, Edge headless :9333. Không đụng Java/web đang chạy.
#
#   .\run_browser_flow.ps1 -Llm mock                      # LLM giả (không cần khóa)
#   .\run_browser_flow.ps1 -Llm gemini                    # Gemini THẬT: cần $env:GOOGLE_API_KEY đã đặt trong terminal này
#
# Khóa chỉ đọc từ biến môi trường của tiến trình; script không ghi khóa vào tệp/log. Thiếu khóa -> NOT RUN, thoát mã 2.
param(
    [ValidateSet('mock', 'gemini')][string]$Llm = 'mock',
    [string]$Model = 'gemini-3.5-flash-lite',
    [string]$OutDir = $null,
    [int]$SimulateError = 0   # chỉ với -Llm mock: giả lập lỗi HTTP của Gemini để kiểm đường chẩn đoán
)
$ErrorActionPreference = 'Stop'
# node in UTF-8: đọc đầu ra của node đúng bảng mã (mặc định PowerShell 5.1 đọc theo OEM → chữ Việt thành 'g├│i')
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$rag = (Resolve-Path "$here\..\..").Path
$root = (Resolve-Path "$rag\..\..").Path
$web = "$root\phongkham-client-main"
if (-not $OutDir) { $OutDir = "$here\out-$Llm-$(Get-Date -Format yyyyMMdd-HHmmss)" }
New-Item -ItemType Directory -Force $OutDir | Out-Null

if ($Llm -eq 'gemini' -and -not $env:GOOGLE_API_KEY) {
    Write-Host 'NOT RUN: chưa có GOOGLE_API_KEY trong biến môi trường của terminal này.'
    exit 2
}
$busy = Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue | Where-Object { $_.LocalPort -in 18080, 18000, 15173, 9333 }
if ($busy) { Write-Host "Cổng bận: $($busy.LocalPort -join ',') — dừng tiến trình cũ của bộ nghiệm thu trước."; exit 1 }

$py = "$root\local-dev\ai-env\Scripts\python.exe"
$env:PYTHONUTF8 = '1'; $env:PYTHONUNBUFFERED = '1'; $env:HF_HOME = "$root\local-dev\ai-env\hf-cache"; $env:HF_HUB_OFFLINE = '1'
$procs = @()
function Wait-Http($url, $secs) { for ($i = 0; $i -lt $secs; $i++) { try { if ((Invoke-WebRequest -UseBasicParsing $url -TimeoutSec 3).StatusCode -eq 200) { return $true } } catch { Start-Sleep 1 } }; return $false }
$cfg = "$web\vite.acceptance.config.js"
$code = 1
try {
    $procs += Start-Process $py -ArgumentList 'eval\fake_java_server.py', '--port', '18080' -WorkingDirectory $rag -PassThru -WindowStyle Hidden -RedirectStandardOutput "$OutDir\fake-java.out.log" -RedirectStandardError "$OutDir\fake-java.err.log"
    Start-Sleep 2
    $chatArgs = @('eval\mock_chat_server.py', '--port', '18000', '--java', 'http://127.0.0.1:18080', '--llm', $Llm, '--model', $Model)
    if ($SimulateError -gt 0) { $chatArgs += @('--simulate-error', [string]$SimulateError) }
    $procs += Start-Process $py -ArgumentList $chatArgs -WorkingDirectory $rag -PassThru -WindowStyle Hidden -RedirectStandardOutput "$OutDir\chatbot.out.log" -RedirectStandardError "$OutDir\chatbot.err.log"
    Copy-Item "$here\vite.acceptance.config.js" $cfg -Force
    $procs += Start-Process node -ArgumentList 'node_modules\vite\bin\vite.js', '--config', 'vite.acceptance.config.js', '--host', '127.0.0.1', '--port', '15173', '--strictPort' -WorkingDirectory $web -PassThru -WindowStyle Hidden -RedirectStandardOutput "$OutDir\vite.out.log" -RedirectStandardError "$OutDir\vite.err.log"
    $edge = @('C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe', 'C:\Program Files\Microsoft\Edge\Application\msedge.exe') | Where-Object { Test-Path $_ } | Select-Object -First 1
    $procs += Start-Process $edge -ArgumentList '--headless=new', '--remote-debugging-port=9333', "--user-data-dir=$OutDir\edge-profile", '--no-first-run', '--disable-gpu', '--window-size=1280,1000', 'about:blank' -PassThru -WindowStyle Hidden
    foreach ($u in 'http://127.0.0.1:18080/api/packages', 'http://127.0.0.1:18000/', 'http://127.0.0.1:15173/', 'http://127.0.0.1:9333/json/version') {
        if (-not (Wait-Http $u 150)) { throw "Dịch vụ chưa sẵn sàng: $u (xem log trong $OutDir)" }
    }
    # Ghi log UTF-8 (Tee-Object của PowerShell 5.1 ghi UTF-16) và hiện ngay trên màn hình
    $runLog = "$OutDir\browser-run.log"
    Set-Content -Path $runLog -Value '' -Encoding UTF8
    & node "$here\browser_accept.mjs" "$OutDir\browser" 2>&1 | ForEach-Object { "$_"; Add-Content -Path $runLog -Value "$_" -Encoding UTF8 }
    $code = $LASTEXITCODE
    if ($code -ne 0) {
        # nguyên nhân phía chatbot: chỉ các dòng lỗi đã được làm sạch (loại lỗi, mã HTTP; không khóa/prompt/thân phản hồi)
        Start-Sleep 1
        $why = Select-String -Path "$OutDir\chatbot.out.log", "$OutDir\chatbot.err.log" -Pattern 'AI error|AI analysis error|Gemini error|Traceback' -ErrorAction SilentlyContinue |
            ForEach-Object { $_.Line.Trim() } | Select-Object -Unique
        if ($why) { Write-Host '--- Nguyên nhân phía chatbot (log đã làm sạch):'; $why | ForEach-Object { Write-Host "  $_" } }
    }
} finally {
    foreach ($p in $procs) { if ($p -and -not $p.HasExited) { & cmd.exe /c "taskkill /PID $($p.Id) /T /F >nul 2>&1" } }
    Remove-Item $cfg -Force -ErrorAction SilentlyContinue
    Start-Sleep 2
    Remove-Item "$OutDir\edge-profile" -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host "Kết quả: $OutDir  (mã thoát $code)"
exit $code
