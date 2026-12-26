# Vòng CHỈ ĐỌC với Java THẬT đang chạy (:8080) và web thật (:5173): chat (chatbot thật + LLM giả) -> mở đúng gói -> giá/giờ trống từ Java.
# Không đăng nhập, không ghi pk_local. Chỉ dừng các tiến trình do script này tạo (chatbot :18000, Edge :9333).
#   .\run_real_java_readonly.ps1 [-OutDir <thư mục>]
param([string]$OutDir = $null)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$rag = (Resolve-Path "$here\..\..").Path
$root = (Resolve-Path "$rag\..\..").Path
if (-not $OutDir) { $OutDir = "$here\out-real-java-$(Get-Date -Format yyyyMMdd-HHmmss)" }
New-Item -ItemType Directory -Force $OutDir | Out-Null
foreach ($u in 'http://127.0.0.1:8080/api/packages', 'http://127.0.0.1:5173/') {
    try { [void](Invoke-WebRequest -UseBasicParsing $u -TimeoutSec 5) } catch { Write-Host "NOT RUN: $u chưa chạy"; exit 2 }
}
$busy = Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue | Where-Object { $_.LocalPort -in 18000, 9333 }
if ($busy) { Write-Host "Cổng bận: $($busy.LocalPort -join ',')"; exit 1 }
$py = "$root\local-dev\ai-env\Scripts\python.exe"
$env:PYTHONUTF8 = '1'; $env:PYTHONUNBUFFERED = '1'; $env:HF_HOME = "$root\local-dev\ai-env\hf-cache"; $env:HF_HUB_OFFLINE = '1'
$procs = @(); $code = 1
function Wait-Http($url, $secs) { for ($i = 0; $i -lt $secs; $i++) { try { if ((Invoke-WebRequest -UseBasicParsing $url -TimeoutSec 3).StatusCode -eq 200) { return $true } } catch { Start-Sleep 1 } }; return $false }
try {
    $procs += Start-Process $py -ArgumentList @('eval\mock_chat_server.py', '--port', '18000', '--java', 'http://127.0.0.1:8080', '--llm', 'mock') -WorkingDirectory $rag -PassThru -WindowStyle Hidden -RedirectStandardOutput "$OutDir\chatbot.out.log" -RedirectStandardError "$OutDir\chatbot.err.log"
    $edge = @('C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe', 'C:\Program Files\Microsoft\Edge\Application\msedge.exe') | Where-Object { Test-Path $_ } | Select-Object -First 1
    $procs += Start-Process $edge -ArgumentList '--headless=new', '--remote-debugging-port=9333', "--user-data-dir=$OutDir\edge-profile", '--no-first-run', '--disable-gpu', '--window-size=1280,1000', 'about:blank' -PassThru -WindowStyle Hidden
    foreach ($u in 'http://127.0.0.1:18000/', 'http://127.0.0.1:9333/json/version') { if (-not (Wait-Http $u 150)) { throw "Chưa sẵn sàng: $u" } }
    $runLog = "$OutDir\browser-run.log"
    Set-Content -Path $runLog -Value '' -Encoding UTF8
    & node "$here\browser_real_java_readonly.mjs" "$OutDir\browser" 2>&1 | ForEach-Object { "$_"; Add-Content -Path $runLog -Value "$_" -Encoding UTF8 }
    $code = $LASTEXITCODE
} finally {
    foreach ($p in $procs) { if ($p -and -not $p.HasExited) { & cmd.exe /c "taskkill /PID $($p.Id) /T /F >nul 2>&1" } }
    Start-Sleep 2
    Remove-Item "$OutDir\edge-profile" -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host "Kết quả: $OutDir (mã thoát $code)"
exit $code
