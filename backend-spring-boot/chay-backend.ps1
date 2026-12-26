# Load .env into this process, then start the backend.  Usage: .\chay-backend.ps1
Set-Location -LiteralPath $PSScriptRoot
if (Test-Path .env) {
    Get-Content .env | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith('#') -and $line.Contains('=')) {
            $i = $line.IndexOf('=')
            $name = $line.Substring(0, $i).Trim()
            $value = $line.Substring($i + 1).Trim().Trim('"').Trim("'")
            [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        }
    }
} else {
    Write-Warning '.env not found. Copy .env.example to .env and fill in values.'
}
& .\mvnw.cmd spring-boot:run
