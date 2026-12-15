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

function Get-DevInfraSetting {
    param([string]$ProjectRoot, [string]$Name)
    $value = [Environment]::GetEnvironmentVariable($Name)
    if ($value) { return $value }
    foreach ($config in 'config/.env.mysql-native', 'config/dev-infra.env') {
        $file = Join-Path $ProjectRoot $config
        if (-not (Test-Path -LiteralPath $file)) { continue }
        foreach ($line in (Get-Content -LiteralPath $file)) {
            if ($line -match ('^\s*' + [regex]::Escape($Name) + '\s*=\s*(.*?)\s*$')) {
                return $Matches[1].Trim('"').Trim("'")
            }
        }
    }
}

function Get-DevMySqlPort {
    param([string]$ProjectRoot)
    $port = Get-DevInfraSetting $ProjectRoot 'DB_PORT'
    if ($port) { return [int]$port }
    return 3306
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
    $listeners = ([System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties()).GetActiveTcpListeners() |
        Where-Object { $_.Port -eq $Port }
    if (-not $listeners) {
        return $false
    }
    return $null -eq ($listeners | Where-Object {
        -not [System.Net.IPAddress]::IsLoopback($_.Address)
    } | Select-Object -First 1)
}

function Get-DevHttpStatus {
    param(
        [string]$Uri,
        [int]$TimeoutSeconds = 3,
        [hashtable]$Headers = @{}
    )
    try {
        $response = Invoke-WebRequest -Uri $Uri -Headers $Headers -TimeoutSec $TimeoutSeconds -UseBasicParsing
        return [int]$response.StatusCode
    } catch {
        if ($_.Exception.Response -and $null -ne $_.Exception.Response.StatusCode) {
            return [int]$_.Exception.Response.StatusCode
        }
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
