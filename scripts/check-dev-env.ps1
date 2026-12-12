$ErrorActionPreference = 'Continue'
$projectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'dev-common.ps1')

$failed = $false
function Report-Command {
    param([string]$Name, [string]$CommandName, [scriptblock]$Version)
    if (-not (Get-Command $CommandName -ErrorAction SilentlyContinue)) {
        Write-DevStatus FAILED "$Name not found"
        $script:failed = $true
        return
    }
    try {
        $value = (& $Version 2>&1 | Select-Object -First 1).ToString().Trim()
        Write-DevStatus OK "$Name $value"
    } catch {
        Write-DevStatus FAILED "$Name version check failed"
        $script:failed = $true
    }
}

function Report-Tcp {
    param([string]$Name, [int]$Port)
    if ((Test-DevTcp -Address '127.0.0.1' -Port $Port) -and (Test-DevLoopbackOnly -Port $Port)) {
        Write-DevStatus OK "$Name 127.0.0.1:$Port"
    } else {
        Write-DevStatus FAILED "$Name is unavailable or is listening beyond loopback on port $Port"
        $script:failed = $true
    }
}

Write-Host 'FCTTS Development Environment'
Write-Host ''
Report-Command 'Node' 'node' { node --version }
Report-Command 'npm' 'npm' { npm --version }
Report-Command 'pnpm' 'pnpm' { pnpm --version }
if (Get-Command java -ErrorAction SilentlyContinue) {
    $javaVersion = (java -version 2>&1 | Select-Object -First 1).ToString().Trim()
    if ($javaVersion -match '"17\.') {
        Write-DevStatus OK "System Java $javaVersion"
    } else {
        Write-DevStatus WARN "System Java is not 17: $javaVersion"
    }
} else {
    Write-DevStatus FAILED 'System Java not found'
    $failed = $true
}
if (Get-Command mvn -ErrorAction SilentlyContinue) {
    $mavenInfo = mvn --version 2>&1
    Write-DevStatus OK ($mavenInfo | Select-Object -First 1).ToString().Trim()
    $mavenJava = $mavenInfo | Where-Object { $_ -match '^Java version:' } | Select-Object -First 1
    if ($mavenJava -match '^Java version: 17\.') {
        Write-DevStatus OK "Maven runtime $mavenJava"
    } else {
        Write-DevStatus FAILED "Maven must run on Java 17; current: $mavenJava"
        $failed = $true
    }
} else {
    Write-DevStatus FAILED 'Maven not found'
    $failed = $true
}

$docker = Find-DevDocker
if ($docker) {
    try {
        & $docker info --format '{{.ServerVersion}}' *> $null
        if ($LASTEXITCODE -eq 0) {
            Write-DevStatus OK 'Docker daemon'
        } else {
            Write-DevStatus WARN 'Docker daemon is unavailable; already-running MySQL/Redis can still be used'
        }
    } catch {
        Write-DevStatus WARN 'Docker CLI could not be executed; already-running MySQL/Redis can still be used'
    }
} else {
    Write-DevStatus WARN 'Docker not found; already-running MySQL/Redis can still be used'
}

Report-Tcp 'MySQL' (Get-DevMySqlPort -ProjectRoot $projectRoot)
Report-Tcp 'Redis' 6379
Report-Tcp 'Backend' 8081

$managementStatus = Get-DevHttpStatus -Uri 'http://127.0.0.1:9091/actuator/health'
if ($managementStatus -eq 200) {
    Write-DevStatus OK 'Management 127.0.0.1:9091/actuator/health'
} else {
    Write-DevStatus FAILED "Management 127.0.0.1:9091 (HTTP $managementStatus)"
    $failed = $true
}

if (Test-DevTcp -Address '127.0.0.1' -Port 9880) {
    Write-DevStatus OK 'GPT-SoVITS 127.0.0.1:9880'
} else {
    Write-DevStatus FAILED 'GPT-SoVITS 127.0.0.1:9880'
    $failed = $true
}

try {
    $asrHealth = Invoke-RestMethod -Uri 'http://127.0.0.1:9977/health' -TimeoutSec 3
    if ($asrHealth.status -eq 'UP') {
        Write-DevStatus OK 'FunASR 127.0.0.1:9977 health=UP'
    } else {
        throw 'health response is not UP'
    }
} catch {
    Write-DevStatus FAILED 'FunASR 127.0.0.1:9977'
    $failed = $true
}

$nginx = Find-DevNginx -ProjectRoot $projectRoot
if ($nginx) {
    Write-DevStatus OK "nginx.exe $nginx"
} else {
    Write-DevStatus FAILED 'nginx.exe not found'
    $failed = $true
}

$distIndex = Join-Path $projectRoot 'vs\dist\index.html'
if (Test-Path -LiteralPath $distIndex) {
    Write-DevStatus OK 'Frontend vs/dist'
} else {
    Write-DevStatus FAILED 'Frontend vs/dist missing'
    $failed = $true
}

$webStatus = Get-DevHttpStatus -Uri 'http://127.0.0.1:8080/'
if ($webStatus -eq 200) {
    Write-DevStatus OK 'Nginx 127.0.0.1:8080'
} else {
    Write-DevStatus FAILED "Nginx 127.0.0.1:8080 (HTTP $webStatus)"
    $failed = $true
}

if ($failed) {
    Write-Host ''
    Write-Host 'NOT READY' -ForegroundColor Red
    exit 1
}
Write-Host ''
Write-Host 'READY' -ForegroundColor Green
