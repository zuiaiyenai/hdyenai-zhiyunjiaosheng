$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'dev-common.ps1')

$envFile = Join-Path $projectRoot 'config\dev-infra.env'
$composeFile = Join-Path $projectRoot 'docker-compose.dev-infra.yml'
if (-not (Test-Path -LiteralPath $envFile)) {
    Write-DevStatus WARN 'config/dev-infra.env is absent; no project Docker infrastructure was stopped.'
    exit 0
}

$docker = Find-DevDocker
if (-not $docker) {
    Write-DevStatus FAILED 'Docker CLI was not found.'
    exit 1
}

& $docker compose --env-file $envFile -f $composeFile stop mysql redis
if ($LASTEXITCODE -ne 0) {
    Write-DevStatus FAILED 'Failed to stop development MySQL/Redis containers.'
    exit $LASTEXITCODE
}
Write-DevStatus OK 'Development MySQL/Redis containers stopped. Persistent volumes were preserved.'
