Set-StrictMode -Version Latest

function Write-DevStatus {
    param(
        [ValidateSet('OK', 'FAILED', 'WARN', 'INFO')]
        [string]$Status,
        [string]$Message
    )
    $color = switch ($Status) {
        'OK' { 'Green' }
        'FAILED' { 'Red' }
        'WARN' { 'Yellow' }
        default { 'Cyan' }
    }
    Write-Host "[$Status] $Message" -ForegroundColor $color
}

function Test-DevTcp {
    param(
        [string]$Address,
        [int]$Port,
        [int]$TimeoutMilliseconds = 1000
    )
    $client = [System.Net.Sockets.TcpClient]::new()
    try {
        $task = $client.ConnectAsync($Address, $Port)
        return $task.Wait($TimeoutMilliseconds) -and $client.Connected
    } catch {
        return $false
    } finally {
        $client.Dispose()
    }
}

function Test-DevLoopbackOnly {
    param([int]$Port)
    $listeners = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue
    if (-not $listeners) {
        return $false
    }
    return $null -eq ($listeners | Where-Object { $_.LocalAddress -notin @('127.0.0.1', '::1') } | Select-Object -First 1)
}

function Get-DevHttpStatus {
    param(
        [string]$Uri,
        [int]$TimeoutSeconds = 3,
        [hashtable]$Headers = @{}
    )
    try {
        $response = Invoke-WebRequest -Uri $Uri -Headers $Headers -TimeoutSec $TimeoutSeconds -SkipHttpErrorCheck
        return [int]$response.StatusCode
    } catch {
        return 0
    }
}

function Find-DevNginx {
    param([string]$ProjectRoot)
    $candidates = @()
    if ($env:NGINX_EXE) {
        $candidates += $env:NGINX_EXE
    }
    $command = Get-Command nginx.exe -ErrorAction SilentlyContinue
    if ($command) {
        $candidates += $command.Source
    }
    $candidates += @(
        (Join-Path $ProjectRoot 'tools\nginx\nginx.exe'),
        'D:\code\webaicode\nginx-1.22.0-web\nginx.exe',
        'D:\code\cangqiong\nginx-1.20.2\nginx.exe',
        'D:\quarkdownload\nginx-1.20.2\nginx.exe',
        'D:\code\heimadianping\nginx-1.18.0\nginx.exe',
        'D:\BaiduNetdiskDownload\heimadianping\nginx-1.18.0\nginx.exe',
        'D:\phpstudy_pro\Extensions\Nginx1.15.11\nginx.exe'
    )
    return $candidates | Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -First 1
}

function Find-DevDocker {
    $candidates = @()
    $command = Get-Command docker.exe -ErrorAction SilentlyContinue
    if ($command) {
        $candidates += $command.Source
    }
    $candidates += @(
        (Join-Path $env:LOCALAPPDATA 'Programs\DockerDesktop\resources\bin\docker.exe'),
        (Join-Path $env:ProgramFiles 'Docker\Docker\resources\bin\docker.exe')
    )
    return $candidates | Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -First 1
}
