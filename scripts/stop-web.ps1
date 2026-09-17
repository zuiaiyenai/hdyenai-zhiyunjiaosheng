$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$nginxPrefix = Join-Path $projectRoot 'deploy\nginx'
$nginxConfig = 'conf/nginx-dev.conf'
. (Join-Path $PSScriptRoot 'dev-common.ps1')

$pidFile = Join-Path $nginxPrefix 'logs\nginx-dev.pid'
if (-not (Test-Path -LiteralPath $pidFile)) {
    Write-DevStatus INFO 'The project development nginx instance is not running.'
    exit 0
}

$nginx = Find-DevNginx -ProjectRoot $projectRoot
if (-not $nginx) {
    Write-DevStatus FAILED 'nginx.exe was not found.'
    exit 1
}

$nginxPid = [int](Get-Content -LiteralPath $pidFile -Raw)
$process = Get-Process -Id $nginxPid -ErrorAction SilentlyContinue
if (-not $process -or $process.ProcessName -ne 'nginx') {
    Write-DevStatus WARN 'The nginx PID file is stale; no process was stopped.'
    exit 0
}

& $nginx -p "$nginxPrefix/" -c $nginxConfig -s quit
if ($LASTEXITCODE -ne 0) {
    Write-DevStatus FAILED 'Failed to stop the project development nginx instance.'
    exit $LASTEXITCODE
}

for ($attempt = 0; $attempt -lt 20; $attempt++) {
    if (-not (Get-Process -Id $nginxPid -ErrorAction SilentlyContinue)) {
        Write-DevStatus OK 'Project development nginx stopped.'
        exit 0
    }
    Start-Sleep -Milliseconds 250
}
Write-DevStatus WARN 'Nginx received the quit signal but is still shutting down.'
