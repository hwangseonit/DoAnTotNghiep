# Luồng gói khám đầy đủ trên môi trường THỬ CÔ LẬP:
#   Java thử 127.0.0.1:18080 (pk_d8pkg_trial, Redis DB 9) + chatbot thật 127.0.0.1:18000 (Gemini THẬT hoặc LLM giả) + web 127.0.0.1:15173 + Edge headless.
#   Đăng nhập (giao diện, tài khoản bệnh nhân thử) → hỏi gói trong chat → mở đúng gói → giá dự kiến + chọn giờ → DỪNG trước "Xác nhận đặt lịch".
#   Kiểm 0 yêu cầu tạo lịch (mạng trình duyệt + đếm dat_lich_kham trong DB thử trước/sau), rồi dọn mọi tiến trình do lượt chạy tạo.
# KHÔNG đụng Java 8080/pk_local, web 5173/5174. Lịch sử chat CÓ THỂ ghi vào DB thử (cô lập). Không in khóa/mật khẩu/token.
#   -Llm gemini : cần GOOGLE_API_KEY trong BIẾN MÔI TRƯỜNG (nếu chưa có và đang chạy tương tác, script hỏi ẩn ký tự)
#   -Llm mock   : LLM giả (kiểm toàn bộ phần còn lại, không cần khóa)
param(
    [ValidateSet('gemini', 'mock')][string]$Llm = 'gemini',
    [string]$Model = 'gemini-3.5-flash-lite',
    [string]$OutDir = $null
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$rag = (Resolve-Path "$here\..\..").Path
$root = (Resolve-Path "$rag\..\..").Path
$web = Join-Path $root 'phongkham-client-main'
if (-not $OutDir) { $OutDir = Join-Path $here ("out-full-$Llm-" + (Get-Date -Format yyyyMMdd-HHmmss)) }
New-Item -ItemType Directory -Force $OutDir | Out-Null

# ---- đích môi trường thử (theo run-backend-d8pkg-trial.ps1): JAR hiện hành + config thử đã ghim SHA ----
$TrialDir  = Join-Path $root 'local-dev\d8pkg-trial'
$Jar       = Join-Path $root 'phongkham-be-main\target\demo-0.0.1-SNAPSHOT.jar'
$JarSha    = '04f7ddf05596d14d7840e63fd8fa9c349dbc365fecdf833bdc82880bfc7ac0bc'
$Config    = Join-Path $TrialDir 'config\application-local.yml'
$ConfigSha = 'bdf9ee84e9b0942502c70e5974eb05af808ddaec037d5ae54d5d5d05c7f368c5'
$TrialEnv  = Join-Path $TrialDir 'd8pkg-trial.env'
$LocalEnv  = Join-Path $root 'local-dev\local.env'
$Accounts  = Join-Path $TrialDir 'trial-accounts.local.txt'
$Jdk       = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot'
$JavaExe   = Join-Path $Jdk 'bin\java.exe'
$PyExe     = Join-Path $root 'local-dev\ai-env\Scripts\python.exe'
$Ports     = 18080, 18000, 15173, 9333
function Fail([string]$m) { throw "[full-flow] $m" }
function Say([string]$m) { Write-Host $m; Add-Content -Path (Join-Path $OutDir 'runner.log') -Value $m -Encoding UTF8 }

function Read-EnvFile([string]$path, [string[]]$keys) {
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { Fail "Thiếu tệp $(Split-Path -Leaf $path)" }
    $found = @{}
    foreach ($line in [IO.File]::ReadAllLines($path)) {
        if ($line.Trim().Length -eq 0 -or $line.TrimStart().StartsWith('#')) { continue }
        $eq = $line.IndexOf('='); if ($eq -lt 1) { continue }
        $k = $line.Substring(0, $eq); if ($keys -ccontains $k) { $found[$k] = $line.Substring($eq + 1) }
    }
    foreach ($k in $keys) { if (-not $found.ContainsKey($k) -or $found[$k].Length -eq 0) { Fail "Thiếu biến $k trong $(Split-Path -Leaf $path)" } }
    return $found
}
function Wait-Http($url, $secs) { for ($i = 0; $i -lt $secs; $i++) { try { if ((Invoke-WebRequest -UseBasicParsing $url -TimeoutSec 3).StatusCode -eq 200) { return $true } } catch { Start-Sleep 1 } }; return $false }
function Get-Listeners([int]$port) { return ,@(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) }
function Invoke-TrialSql([string]$sql) {   # chỉ ĐỌC; mật khẩu root lấy từ biến của container, không qua máy chủ
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = 'docker'; $psi.UseShellExecute = $false
    $psi.Arguments = 'exec -i pk-local-mysql sh -c "MYSQL_PWD=\"$MYSQL_ROOT_PASSWORD\" exec mysql -uroot -N -B --default-character-set=utf8mb4 pk_d8pkg_trial"'
    $psi.RedirectStandardInput = $true; $psi.RedirectStandardOutput = $true; $psi.RedirectStandardError = $true
    $p = [System.Diagnostics.Process]::Start($psi)
    $p.StandardInput.WriteLine($sql); $p.StandardInput.Close()
    $o = $p.StandardOutput.ReadToEndAsync(); $e = $p.StandardError.ReadToEndAsync()
    if (-not $p.WaitForExit(60000)) { $p.Kill(); Fail 'Truy vấn DB thử quá 60 giây.' }
    if ($p.ExitCode -ne 0) { Fail "Truy vấn DB thử lỗi (exit $($p.ExitCode))." }
    return ($o.Result.Trim())
}

$procs = [ordered]@{}
$code = 1
$configBackupCreated = $false
$viteCfg = Join-Path $web 'vite.acceptance.config.js'
try {
    # ================= 0) KIỂM ĐÚNG ĐÍCH TRƯỚC KHI CHẠY =================
    Say '== 0) Kiểm đúng đích (môi trường thử cô lập)'
    foreach ($pair in @(@($Jar, $JarSha, 'JAR'), @($Config, $ConfigSha, 'application-local.yml thử'))) {
        if (-not (Test-Path -LiteralPath $pair[0] -PathType Leaf)) { Fail "Thiếu $($pair[2])." }
        if ((Get-FileHash -LiteralPath $pair[0] -Algorithm SHA256).Hash.ToLowerInvariant() -ne $pair[1]) { Fail "$($pair[2]) có SHA-256 khác giá trị đã ghim." }
    }
    # chỉ xét các dòng cấu hình đang hoạt động (bỏ chú thích)
    $cfgActive = (([IO.File]::ReadAllLines($Config) | ForEach-Object { $_ -replace '\s#.*$', '' } | Where-Object { $_.TrimStart() -notmatch '^#' }) -join "`n")
    if ($cfgActive -notmatch 'jdbc:mysql://127\.0\.0\.1:13306/pk_d8pkg_trial\?' -or $cfgActive -notmatch 'trial-target:\s*d8pkg-trial' -or $cfgActive -notmatch '(?m)^\s*database:\s*9\s*$') { Fail 'Config thử không trỏ pk_d8pkg_trial (jdbc 13306) / trial-target / Redis DB 9.' }
    # tên DB/schema pk_local (chữ thường); biến ${PK_LOCAL_*} viết hoa là cơ chế cấp bí mật của launcher nên không tính
    if ($cfgActive -cmatch 'pk_local') { Fail 'Dòng cấu hình đang hoạt động có nhắc pk_local.' }
    if (-not (Test-Path -LiteralPath $JavaExe)) { Fail 'Không thấy JDK 17.' }
    foreach ($c in @('pk-local-mysql', 'pk-local-redis')) { if ((& docker inspect -f '{{.State.Health.Status}}' $c 2>$null) -ne 'healthy') { Fail "Container $c chưa healthy." } }
    $busy = $Ports | Where-Object { (Get-Listeners $_).Count }
    if ($busy) { Fail "Cổng bận: $($busy -join ', ') — dừng tiến trình cũ của bộ nghiệm thu trước." }
    $dbName = Invoke-TrialSql 'SELECT DATABASE();'
    if ($dbName -ne 'pk_d8pkg_trial') { Fail "DB đích không phải pk_d8pkg_trial ($dbName)." }
    $apptBefore = [int](Invoke-TrialSql 'SELECT COUNT(*) FROM dat_lich_kham;')
    $msgBefore = [int](Invoke-TrialSql 'SELECT COUNT(*) FROM tin_nhan;')
    Say "   DB đích = pk_d8pkg_trial; dat_lich_kham = $apptBefore; tin_nhan = $msgBefore"

    # khóa Gemini: từ biến môi trường; nếu chưa có và chạy tương tác thì hỏi ẩn ký tự
    if ($Llm -eq 'gemini') {
        if (-not $env:GOOGLE_API_KEY) {
            if ([Environment]::UserInteractive -and -not [Console]::IsInputRedirected) {
                $sec = Read-Host 'Nhập khóa Gemini (ẩn ký tự)' -AsSecureString
                $env:GOOGLE_API_KEY = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
            }
        }
        if (-not $env:GOOGLE_API_KEY) { Say 'NOT RUN: chưa có GOOGLE_API_KEY (đặt biến môi trường hoặc chạy tương tác).'; exit 2 }
    }
    # tài khoản bệnh nhân thử: biến môi trường, hoặc tệp tài khoản thử cục bộ (đọc trong bộ nhớ, không in)
    if (-not $env:PK_PATIENT_USER) { $env:PK_PATIENT_USER = '0900000001' }
    if (-not $env:PK_PATIENT_PASS) {
        $line = [IO.File]::ReadAllLines($Accounts) | Where-Object { $_ -match '^password=' } | Select-Object -First 1
        if (-not $line) { Fail 'Không tìm thấy mật khẩu tài khoản thử.' }
        $env:PK_PATIENT_PASS = $line.Substring('password='.Length).Trim()
    }

    # ================= 1) JAVA THỬ 127.0.0.1:18080 =================
    Say '== 1) Khởi động Java thử (pk_d8pkg_trial, Redis DB 9) trên 127.0.0.1:18080'
    $trial = Read-EnvFile $TrialEnv @('PK_D8PKG_TRIAL_DB_PASSWORD', 'PK_D8PKG_TRIAL_JWT_SECRET_B64', 'PK_D8PKG_TRIAL_DAEAD_KEY_B64')
    $redis = Read-EnvFile $LocalEnv @('PK_LOCAL_REDIS_PASSWORD')
    $javaArgs = @('-jar', $Jar, ('--spring.config.location=file:' + ($Config -replace '\\', '/')), '--spring.profiles.active=local',
        '--server.address=127.0.0.1', '--server.port=18080', '--spring.jpa.hibernate.ddl-auto=validate',
        '--spring.sql.init.mode=never', '--pk.local.allow-schema-create=false', '--pk.d8pkg.enabled=true')
    $argString = ($javaArgs | ForEach-Object { if ($_ -match '\s') { '"' + $_ + '"' } else { $_ } }) -join ' '
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $JavaExe; $psi.Arguments = $argString; $psi.WorkingDirectory = $TrialDir; $psi.UseShellExecute = $false
    foreach ($name in @($psi.EnvironmentVariables.Keys)) {
        if ($name -imatch '^(SPRING_.*|JAVA_TOOL_OPTIONS|_JAVA_OPTIONS|JDK_JAVA_OPTIONS|MAVEN_.*|PK_LOCAL_.*|PK_D8PKG_.*)$') { $psi.EnvironmentVariables.Remove($name) }
    }
    $psi.EnvironmentVariables['PK_LOCAL_MYSQL_PASSWORD'] = $trial['PK_D8PKG_TRIAL_DB_PASSWORD']
    $psi.EnvironmentVariables['PK_LOCAL_REDIS_PASSWORD'] = $redis['PK_LOCAL_REDIS_PASSWORD']
    $psi.EnvironmentVariables['PK_LOCAL_JWT_SECRET_B64'] = $trial['PK_D8PKG_TRIAL_JWT_SECRET_B64']
    $psi.EnvironmentVariables['PK_LOCAL_DAEAD_KEY_B64'] = $trial['PK_D8PKG_TRIAL_DAEAD_KEY_B64']
    $trial.Clear(); $redis.Clear()
    $psi.RedirectStandardOutput = $true; $psi.RedirectStandardError = $true
    $java = [System.Diagnostics.Process]::Start($psi)
    foreach ($n in @('PK_LOCAL_MYSQL_PASSWORD', 'PK_LOCAL_REDIS_PASSWORD', 'PK_LOCAL_JWT_SECRET_B64', 'PK_LOCAL_DAEAD_KEY_B64')) { $psi.EnvironmentVariables.Remove($n) }
    $procs['java'] = $java
    $javaOut = $java.StandardOutput.ReadToEndAsync(); $javaErr = $java.StandardError.ReadToEndAsync()
    $ok = $false; $end = [DateTime]::UtcNow.AddSeconds(120)
    do {
        if ($java.HasExited) { Fail "Java thử thoát sớm (mã $($java.ExitCode))." }
        try { $ok = @((Invoke-RestMethod -Uri 'http://127.0.0.1:18080/api/services' -TimeoutSec 3)).Count -gt 0 } catch {}
        if (-not $ok) { Start-Sleep 2 }
    } while (-not $ok -and [DateTime]::UtcNow -lt $end)
    if (-not $ok) { Fail 'Java thử không sẵn sàng sau 120 giây.' }
    $lst = Get-Listeners 18080
    if ($lst.Count -ne 1 -or $lst[0].OwningProcess -ne $java.Id -or $lst[0].LocalAddress -ne '127.0.0.1') { Fail 'Listener 18080 không phải JVM do lượt này tạo.' }
    $items = @((Invoke-RestMethod -Uri 'http://127.0.0.1:18080/api/packages' -TimeoutSec 5).data)
    if ($items.Count -ne 6) { Fail "Môi trường thử phải có 6 gói; nhận $($items.Count)." }
    Say "   Java thử sẵn sàng (PID $($java.Id)); $($items.Count) gói, $(@($items | Where-Object { $_.salesOpen }).Count) đang bán"

    # ================= 2) CHATBOT 127.0.0.1:18000 =================
    Say "== 2) Khởi động chatbot ($Llm) trên 127.0.0.1:18000, Java = 18080"
    $env:PYTHONUTF8 = '1'; $env:PYTHONUNBUFFERED = '1'; $env:HF_HOME = Join-Path $root 'local-dev\ai-env\hf-cache'; $env:HF_HUB_OFFLINE = '1'
    $chatArgs = @('eval\mock_chat_server.py', '--port', '18000', '--java', 'http://127.0.0.1:18080', '--llm', $Llm, '--model', $Model)
    $procs['chatbot'] = Start-Process $PyExe -ArgumentList $chatArgs -WorkingDirectory $rag -PassThru -WindowStyle Hidden -RedirectStandardOutput "$OutDir\chatbot.out.log" -RedirectStandardError "$OutDir\chatbot.err.log"

    # ================= 3) WEB 127.0.0.1:15173 + EDGE =================
    Say '== 3) Khởi động web (cấu hình nghiệm thu: API 18080, AI 18000) và Edge headless'
    Copy-Item (Join-Path $here 'vite.acceptance.config.js') $viteCfg -Force
    $procs['vite'] = Start-Process node -ArgumentList 'node_modules\vite\bin\vite.js', '--config', 'vite.acceptance.config.js', '--host', '127.0.0.1', '--port', '15173', '--strictPort' -WorkingDirectory $web -PassThru -WindowStyle Hidden -RedirectStandardOutput "$OutDir\vite.out.log" -RedirectStandardError "$OutDir\vite.err.log"
    $edge = @('C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe', 'C:\Program Files\Microsoft\Edge\Application\msedge.exe') | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $edge) { Fail 'Không thấy Microsoft Edge.' }
    $procs['edge'] = Start-Process $edge -ArgumentList '--headless=new', '--remote-debugging-port=9333', "--user-data-dir=$OutDir\edge-profile", '--no-first-run', '--disable-gpu', '--window-size=1280,1000', 'about:blank' -PassThru -WindowStyle Hidden
    foreach ($u in 'http://127.0.0.1:18000/', 'http://127.0.0.1:15173/', 'http://127.0.0.1:9333/json/version') {
        if (-not (Wait-Http $u 180)) { Fail "Chưa sẵn sàng: $u (xem log trong $OutDir)" }
    }
    $rootInfo = Invoke-RestMethod -Uri 'http://127.0.0.1:18000/' -TimeoutSec 10
    if ($rootInfo.status -ne 'ready') { Fail "Chatbot chưa sẵn sàng: $($rootInfo | ConvertTo-Json -Compress -Depth 3)" }
    $label = if ($Llm -eq 'gemini') { "GEMINI THẬT $($rootInfo.llm.model)" } else { 'LLM giả' }
    if ($Llm -eq 'gemini' -and ($rootInfo.llm.provider -ne 'gemini' -or $rootInfo.llm.model -ne $Model)) { Fail "Chatbot không dùng Gemini $Model (llm=$($rootInfo.llm | ConvertTo-Json -Compress))." }
    Say "   Chatbot sẵn sàng: $label; chế độ truy xuất $($rootInfo.retrieval_mode)"

    # ================= 4) TRÌNH DUYỆT =================
    Say '== 4) Chạy luồng trình duyệt (dừng trước Xác nhận đặt lịch)'
    $runLog = Join-Path $OutDir 'browser-run.log'
    Set-Content -Path $runLog -Value '' -Encoding UTF8
    & node (Join-Path $here 'browser_full_flow.mjs') (Join-Path $OutDir 'browser') $label 2>&1 | ForEach-Object { "$_"; Add-Content -Path $runLog -Value "$_" -Encoding UTF8 }
    $code = $LASTEXITCODE

    # ================= 5) ĐỐI CHIẾU DB THỬ =================
    $apptAfter = [int](Invoke-TrialSql 'SELECT COUNT(*) FROM dat_lich_kham;')
    $msgAfter = [int](Invoke-TrialSql 'SELECT COUNT(*) FROM tin_nhan;')
    $dbOk = ($apptAfter -eq $apptBefore)
    Say ("DB thử: dat_lich_kham {0} → {1} ({2}); tin_nhan {3} → {4} (lịch sử chat ghi vào DB thử)" -f $apptBefore, $apptAfter, $(if ($dbOk) { 'PASS: không có lịch mới' } else { 'FAIL: có lịch mới' }), $msgBefore, $msgAfter)
    if (-not $dbOk) { $code = 1 }
    if ($msgAfter -eq $msgBefore) { Say '   (ghi chú: lịch sử chat chưa ghi được vào DB thử — Java trả lỗi khi lưu tin nhắn, xem java-error-lines.txt; lỗi có sẵn của backend, không ảnh hưởng luồng gói khám)' }
    @{ appointmentsBefore = $apptBefore; appointmentsAfter = $apptAfter; messagesBefore = $msgBefore; messagesAfter = $msgAfter; noNewAppointment = $dbOk } | ConvertTo-Json | Set-Content (Join-Path $OutDir 'db-check.json') -Encoding UTF8

    if ($code -ne 0) {
        Start-Sleep 1
        $why = Select-String -Path "$OutDir\chatbot.out.log", "$OutDir\chatbot.err.log" -Pattern 'AI error|AI analysis error|Gemini error|Traceback' -ErrorAction SilentlyContinue | ForEach-Object { $_.Line.Trim() } | Select-Object -Unique
        if ($why) { Say '--- Nguyên nhân phía chatbot (log đã làm sạch):'; $why | ForEach-Object { Say "  $_" } }
    }
} finally {
    Say '== Dọn các tiến trình do lượt chạy tạo'
    foreach ($k in @($procs.Keys)) {
        $p = $procs[$k]
        if ($p -and -not $p.HasExited) { & cmd.exe /c "taskkill /PID $($p.Id) /T /F >nul 2>&1"; Say "   đã dừng $k (PID $($p.Id))" }
    }
    Start-Sleep 3
    if ($procs.Contains('java')) {
        try { $safe = @($javaOut.Result -split "\r?\n" | Where-Object { $_ -match 'Started DemoApplication|APPLICATION FAILED TO START' }); Set-Content (Join-Path $OutDir 'java-startup-markers.txt') $safe -Encoding UTF8 } catch {}
        # dòng lỗi của Java (chỉ để chẩn đoán; cắt ngắn, che mật khẩu/token nếu có)
        try {
            $errLines = @($javaOut.Result -split "\r?\n" | Where-Object { $_ -match ' ERROR |Exception|Caused by' } | Select-Object -First 40 |
                ForEach-Object { ($_ -replace '(?i)(password|secret|token|authorization)[=:]\s*\S+', '$1=<ẩn>'); } | ForEach-Object { if ($_.Length -gt 300) { $_.Substring(0, 300) } else { $_ } })
            Set-Content (Join-Path $OutDir 'java-error-lines.txt') $errLines -Encoding UTF8
        } catch {}
    }
    Remove-Item $viteCfg -Force -ErrorAction SilentlyContinue
    # hồ sơ Edge có đường dẫn rất dài: dùng tiền tố \\?\ (không thì còn sót thư mục)
    $prof = Join-Path $OutDir 'edge-profile'
    if (Test-Path -LiteralPath $prof) { try { Remove-Item -LiteralPath ('\\?\' + $prof) -Recurse -Force -ErrorAction Stop } catch { Say "   (không xóa hết hồ sơ Edge tạm: $prof)" } }
    $env:PK_PATIENT_PASS = $null; $env:PK_PATIENT_USER = $null
    $left = $Ports | Where-Object { (Get-Listeners $_).Count }
    Say $(if ($left) { "CẢNH BÁO: cổng còn bận sau khi dọn: $($left -join ', ')" } else { '   các cổng 18080/18000/15173/9333 đã trống' })
}
Say "Kết quả: $OutDir (mã thoát $code)"
exit $code
