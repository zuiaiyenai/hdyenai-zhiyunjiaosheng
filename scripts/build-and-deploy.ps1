$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$frontendRoot = Join-Path $projectRoot 'vs'
. (Join-Path $PSScriptRoot 'standalone-nginx-common.ps1')

try {
    $pnpm = Get-Command pnpm.cmd -ErrorAction Stop
    Push-Location $frontendRoot
    try {
        & $pnpm.Source run build
        if ($LASTEXITCODE -ne 0) {
            throw "Frontend build failed with exit code $LASTEXITCODE. Existing nginx/html was not changed."
        }
    } finally {
        Pop-Location
    }

    $dist = Join-Path $frontendRoot 'dist'
    if (-not (Test-Path -LiteralPath (Join-Path $dist 'index.html') -PathType Leaf)) {
        throw 'Frontend build did not produce vs/dist/index.html. Existing nginx/html was not changed.'
    }
    if (-not (Test-Path -LiteralPath (Join-Path $dist 'assets') -PathType Container)) {
        throw 'Frontend build did not produce vs/dist/assets. Existing nginx/html was not changed.'
    }

    $nginxHome = Get-FcttsNginxHome
    $nginxExe = Join-Path $nginxHome 'nginx.exe'
    $html = Join-Path $nginxHome 'html'
    $staging = Join-Path $nginxHome ".fctts-html-staging-$PID"
    $backupRoot = Join-Path $nginxHome 'backups'
    $backup = Join-Path $backupRoot "html-$(Get-Date -Format 'yyyyMMdd-HHmmss')"

    if (Test-Path -LiteralPath $staging) {
        throw "Unexpected staging directory already exists: $staging"
    }
    New-Item -ItemType Directory -Path $staging | Out-Null
    Copy-Item -Path (Join-Path $dist '*') -Destination $staging -Recurse -Force
    if (-not (Test-Path -LiteralPath (Join-Path $staging 'index.html') -PathType Leaf)) {
        throw 'Staged frontend is incomplete. Existing nginx/html was not changed.'
    }

    New-Item -ItemType Directory -Path $backupRoot -Force | Out-Null
    if (Test-Path -LiteralPath $html) {
        Move-Item -LiteralPath $html -Destination $backup
    }
    try {
        Move-Item -LiteralPath $staging -Destination $html
    } catch {
        if (-not (Test-Path -LiteralPath $html) -and (Test-Path -LiteralPath $backup)) {
            Move-Item -LiteralPath $backup -Destination $html
        }
        throw
    }

    Write-Host 'Frontend build success' -ForegroundColor Green
    Write-Host "Frontend deployed to $html" -ForegroundColor Green
    if (Test-Path -LiteralPath $backup) {
        Write-Host "Previous frontend backup: $backup"
    }

    $process = Get-FcttsNginxProcess -NginxHome $nginxHome
    if ($process) {
        & $nginxExe -p "$nginxHome/" -c conf/nginx.conf -s reload
        if ($LASTEXITCODE -ne 0) {
            throw 'Frontend was deployed, but nginx reload failed. Check nginx/logs/error.log.'
        }
        Write-Host 'Nginx reloaded.' -ForegroundColor Green
    } else {
        Write-Host 'Nginx is not running. Run start-nginx.bat or double-click nginx.exe.' -ForegroundColor Yellow
    }
    Write-Host ''
    Write-Host 'Open:'
    Write-Host 'http://127.0.0.1:8080'
} catch {
    Write-Host "[FAILED] $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
