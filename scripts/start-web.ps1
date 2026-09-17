$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$frontendRoot = Join-Path $projectRoot 'vs'
$distIndex = Join-Path $frontendRoot 'dist\index.html'
$nginxPrefix = Join-Path $projectRoot 'deploy\nginx'
$nginxConfig = 'conf/nginx-dev.conf'
. (Join-Path $PSScriptRoot 'dev-common.ps1')

Write-Host 'FCTTS Web Startup'

if (-not (Test-DevTcp -Address '127.0.0.1' -Port 8081)) {
    Write-DevStatus FAILED 'Backend is not listening at 127.0.0.1:8081. Start TtsApplication with the dev profile first.'
    exit 1
}
Write-DevStatus OK 'Backend 127.0.0.1:8081'

if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
    Write-DevStatus FAILED 'Node.js was not found.'
    exit 1
}
if (-not (Get-Command pnpm -ErrorAction SilentlyContinue)) {
    Write-DevStatus FAILED 'pnpm was not found.'
    exit 1
}

$installMarker = Join-Path $frontendRoot 'node_modules\.modules.yaml'
$lockFile = Join-Path $frontendRoot 'pnpm-lock.yaml'
$needsInstall = -not (Test-Path -LiteralPath $installMarker)
if (-not $needsInstall -and (Get-Item $lockFile).LastWriteTimeUtc -gt (Get-Item $installMarker).LastWriteTimeUtc) {
    $needsInstall = $true
}

Push-Location $frontendRoot
try {
    if ($needsInstall) {
        Write-DevStatus INFO 'Installing frontend dependencies with the frozen lockfile...'
        & pnpm install --frozen-lockfile
        if ($LASTEXITCODE -ne 0) { throw "pnpm install failed with exit code $LASTEXITCODE" }
    } else {
        Write-DevStatus OK 'Frontend dependencies are current; install skipped.'
    }

    $needsBuild = -not (Test-Path -LiteralPath $distIndex)
    if (-not $needsBuild) {
        $distTime = (Get-Item $distIndex).LastWriteTimeUtc
        $buildInputs = @(
            (Join-Path $frontendRoot 'package.json'),
            (Join-Path $frontendRoot 'pnpm-lock.yaml'),
            (Join-Path $frontendRoot 'vite.config.js'),
            (Join-Path $frontendRoot '.env.production')
        )
        $buildInputs += Get-ChildItem (Join-Path $frontendRoot 'src') -Recurse -File | Select-Object -ExpandProperty FullName
        $needsBuild = $null -ne ($buildInputs | Where-Object { (Get-Item $_).LastWriteTimeUtc -gt $distTime } | Select-Object -First 1)
    }

    if ($needsBuild) {
        Write-DevStatus INFO 'Building vs for production...'
        & pnpm run build
        if ($LASTEXITCODE -ne 0) { throw "pnpm build failed with exit code $LASTEXITCODE" }
    } else {
        Write-DevStatus OK 'Frontend dist is current; build skipped.'
    }
} catch {
    Write-DevStatus FAILED $_.Exception.Message
    exit 1
} finally {
    Pop-Location
}

if (-not (Test-Path -LiteralPath $distIndex)) {
    Write-DevStatus FAILED 'vs/dist/index.html was not generated.'
    exit 1
}
Write-DevStatus OK 'Frontend vs/dist'

$nginx = Find-DevNginx -ProjectRoot $projectRoot
if (-not $nginx) {
    Write-DevStatus FAILED 'nginx.exe was not found. Set NGINX_EXE or place nginx under tools/nginx.'
    exit 1
}

@('logs', 'temp\client_body_temp', 'temp\proxy_temp') | ForEach-Object {
    New-Item -ItemType Directory -Force -Path (Join-Path $nginxPrefix $_) | Out-Null
}

& $nginx -t -p "$nginxPrefix/" -c $nginxConfig
if ($LASTEXITCODE -ne 0) {
    Write-DevStatus FAILED 'nginx configuration validation failed.'
    exit $LASTEXITCODE
}
Write-DevStatus OK 'Nginx configuration'

$pidFile = Join-Path $nginxPrefix 'logs\nginx-dev.pid'
$running = $false
if (Test-Path -LiteralPath $pidFile) {
    $nginxPid = [int](Get-Content -LiteralPath $pidFile -Raw)
    $process = Get-Process -Id $nginxPid -ErrorAction SilentlyContinue
    $running = $process -and $process.ProcessName -eq 'nginx'
}

if ($running) {
    & $nginx -p "$nginxPrefix/" -c $nginxConfig -s reload
    if ($LASTEXITCODE -ne 0) {
        Write-DevStatus FAILED 'Nginx reload failed.'
        exit $LASTEXITCODE
    }
    Write-DevStatus OK 'Nginx reloaded'
} else {
    if (Test-DevTcp -Address '127.0.0.1' -Port 8080) {
        Write-DevStatus FAILED 'Port 8080 is occupied by another process. Stop the old nginx/service first.'
        exit 1
    }
    Start-Process -FilePath $nginx -ArgumentList @('-p', "$nginxPrefix/", '-c', $nginxConfig) -WindowStyle Hidden
    Write-DevStatus INFO 'Nginx start requested.'
}

$ready = $false
for ($attempt = 0; $attempt -lt 20; $attempt++) {
    if ((Get-DevHttpStatus -Uri 'http://127.0.0.1:8080/') -eq 200) {
        $ready = $true
        break
    }
    Start-Sleep -Milliseconds 500
}
if (-not $ready) {
    Write-DevStatus FAILED 'Nginx did not serve the frontend. Check deploy/nginx/logs/dev-error.log.'
    exit 1
}

$apiStatus = Get-DevHttpStatus -Uri 'http://127.0.0.1:8080/api/voice_library/list'
if ($apiStatus -eq 0 -or $apiStatus -ge 500 -or $apiStatus -eq 404) {
    Write-DevStatus FAILED "API proxy verification failed with HTTP $apiStatus."
    exit 1
}
Write-DevStatus OK "API proxy /api -> 127.0.0.1:8081 (HTTP $apiStatus proves backend routing)"

$spaStatus = Get-DevHttpStatus -Uri 'http://127.0.0.1:8080/demo/history/route'
if ($spaStatus -ne 200) {
    Write-DevStatus FAILED "SPA fallback failed with HTTP $spaStatus."
    exit 1
}
Write-DevStatus OK 'SPA history fallback'
Write-DevStatus OK 'Nginx 127.0.0.1:8080'
Write-Host 'Open http://127.0.0.1:8080'
