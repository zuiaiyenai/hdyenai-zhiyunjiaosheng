$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'standalone-nginx-common.ps1')

try {
    $nginxHome = Get-FcttsNginxHome
    $nginxExe = Join-Path $nginxHome 'nginx.exe'
    $index = Join-Path $nginxHome 'html\index.html'
    if (-not (Test-Path -LiteralPath $index -PathType Leaf)) {
        throw 'Frontend not built. Please run build-and-deploy.bat first.'
    }

    $process = Get-FcttsNginxProcess -NginxHome $nginxHome
    if (-not $process) {
        $occupied = Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($occupied) {
            throw "Port 8080 is already occupied by PID $($occupied.OwningProcess)."
        }
    }

    & $nginxExe -t -p "$nginxHome/" -c conf/nginx.conf
    if ($LASTEXITCODE -ne 0) {
        throw 'nginx configuration validation failed.'
    }

    if ($process) {
        & $nginxExe -p "$nginxHome/" -c conf/nginx.conf -s reload
        if ($LASTEXITCODE -ne 0) {
            throw 'nginx reload failed.'
        }
        Write-Host 'Nginx is already running and was reloaded.' -ForegroundColor Green
    } else {
        Start-Process -FilePath $nginxExe -WorkingDirectory $nginxHome -WindowStyle Hidden
        $ready = $false
        for ($attempt = 0; $attempt -lt 20; $attempt++) {
            try {
                $response = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/' -TimeoutSec 2
                if ($response.StatusCode -eq 200) {
                    $ready = $true
                    break
                }
            } catch {}
            Start-Sleep -Milliseconds 500
        }
        if (-not $ready) {
            throw 'nginx did not serve the frontend. Check nginx/logs/error.log.'
        }
        Write-Host 'Nginx started.' -ForegroundColor Green
    }

    Write-Host 'Frontend: http://127.0.0.1:8080'
    Write-Host 'Backend:  http://127.0.0.1:8081'
    Write-Host 'Actuator: http://127.0.0.1:9091'
} catch {
    Write-Host "[FAILED] $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
