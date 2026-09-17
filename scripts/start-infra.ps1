$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'dev-common.ps1')

Write-Host 'FCTTS Development Infrastructure'

$mysqlReady = Test-DevTcp -Address '127.0.0.1' -Port 3306
$redisReady = Test-DevTcp -Address '127.0.0.1' -Port 6379

if ($mysqlReady) {
    if (-not (Test-DevLoopbackOnly -Port 3306)) {
        Write-DevStatus FAILED 'MySQL port 3306 is listening beyond loopback. Rebind or stop that service before using the development infrastructure.'
        exit 1
    }
    Write-DevStatus OK 'MySQL reachable on loopback at 127.0.0.1:3306; start skipped.'
}
if ($redisReady) {
    if (-not (Test-DevLoopbackOnly -Port 6379)) {
        Write-DevStatus FAILED 'Redis port 6379 is listening beyond loopback. Rebind or stop that service before using the development infrastructure.'
        exit 1
    }
    Write-DevStatus OK 'Redis reachable on loopback at 127.0.0.1:6379; start skipped.'
}
if ($mysqlReady -and $redisReady) {
    exit 0
}

$docker = Find-DevDocker
if (-not $docker) {
    Write-DevStatus FAILED 'Docker CLI was not found.'
    exit 1
}

& $docker info --format '{{.ServerVersion}}' *> $null
if ($LASTEXITCODE -ne 0) {
    Write-DevStatus FAILED 'Docker daemon is not running. Start Docker Desktop and retry.'
    exit 1
}

$envFile = Join-Path $projectRoot 'config\dev-infra.env'
$envExample = Join-Path $projectRoot 'config\dev-infra.env.example'
if (-not (Test-Path -LiteralPath $envFile)) {
    Write-DevStatus FAILED "Missing $envFile. Copy $envExample and replace every placeholder."
    exit 1
}

$services = @()
if (-not $mysqlReady) { $services += 'mysql' }
if (-not $redisReady) { $services += 'redis' }
$composeFile = Join-Path $projectRoot 'docker-compose.dev-infra.yml'

& $docker compose --env-file $envFile -f $composeFile up -d --wait @services
if ($LASTEXITCODE -ne 0) {
    Write-DevStatus FAILED 'Docker Compose failed to start development infrastructure.'
    exit $LASTEXITCODE
}

$mysqlReady = Test-DevTcp -Address '127.0.0.1' -Port 3306
$redisReady = Test-DevTcp -Address '127.0.0.1' -Port 6379
$mysqlSafe = $mysqlReady -and (Test-DevLoopbackOnly -Port 3306)
$redisSafe = $redisReady -and (Test-DevLoopbackOnly -Port 6379)
Write-DevStatus $(if ($mysqlSafe) { 'OK' } else { 'FAILED' }) 'MySQL loopback 127.0.0.1:3306'
Write-DevStatus $(if ($redisSafe) { 'OK' } else { 'FAILED' }) 'Redis loopback 127.0.0.1:6379'
if (-not ($mysqlSafe -and $redisSafe)) { exit 1 }
