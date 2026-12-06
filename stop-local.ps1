$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
$workDir = Join-Path $projectRoot 'work'
$pidFile = Join-Path $workDir 'app-local.pid'
$postgresRoot = 'C:\Program Files\PostgreSQL'

if (Test-Path -LiteralPath $pidFile) {
    $appId = [int](Get-Content -LiteralPath $pidFile -Raw)
    Stop-Process -Id $appId -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $pidFile -Force
}

$postgresInstall = Get-ChildItem -LiteralPath $postgresRoot -Directory -ErrorAction SilentlyContinue |
    Sort-Object { [int]$_.Name } -Descending | Select-Object -First 1
if ($postgresInstall) {
    $pgCtl = Join-Path $postgresInstall.FullName 'bin\pg_ctl.exe'
    $postgresData = Join-Path $workDir 'pgdata-local'
    if ((Test-Path -LiteralPath $pgCtl) -and (Test-Path -LiteralPath (Join-Path $postgresData 'PG_VERSION'))) {
        & $pgCtl -D $postgresData -m fast stop 2>$null | Out-Null
    }
}
Write-Host 'FinCore development processes stopped.'
