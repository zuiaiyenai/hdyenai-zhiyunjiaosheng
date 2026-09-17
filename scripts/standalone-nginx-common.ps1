Set-StrictMode -Version Latest

function Get-FcttsNginxHome {
    $candidate = if ($env:NGINX_HOME) {
        $env:NGINX_HOME
    } else {
        'D:\code\webaicode\nginx-1.22.0-web'
    }
    $resolved = Resolve-Path -LiteralPath $candidate -ErrorAction Stop
    $nginxRoot = $resolved.Path.TrimEnd('\', '/')
    if (-not (Test-Path -LiteralPath (Join-Path $nginxRoot 'nginx.exe') -PathType Leaf)) {
        throw "nginx.exe was not found under $nginxRoot"
    }
    if (-not (Test-Path -LiteralPath (Join-Path $nginxRoot 'conf\nginx.conf') -PathType Leaf)) {
        throw "conf/nginx.conf was not found under $nginxRoot"
    }
    return $nginxRoot
}

function Get-FcttsNginxProcess {
    param([string]$NginxHome)
    $pidFile = Join-Path $NginxHome 'logs\nginx.pid'
    if (-not (Test-Path -LiteralPath $pidFile -PathType Leaf)) {
        return $null
    }
    try {
        $nginxPid = [int](Get-Content -LiteralPath $pidFile -Raw)
    } catch {
        return $null
    }
    $process = Get-Process -Id $nginxPid -ErrorAction SilentlyContinue
    if ($process -and $process.ProcessName -eq 'nginx') {
        return $process
    }
    return $null
}
