$ErrorActionPreference = 'Stop'

$projectRoot = $PSScriptRoot
$workDir = Join-Path $projectRoot 'work'
$postgresData = Join-Path $workDir 'pgdata-local'
$postgresPort = 55432
$appPort = 8080
$java = (Get-Command java.exe -ErrorAction Stop).Source
$jar = Join-Path $projectRoot 'target\fincore-1.0.0.jar'
$mavenRepo = Join-Path $workDir 'm2-repository'
$appLog = Join-Path $workDir 'app-local.log'
$appErr = Join-Path $workDir 'app-local.err'

New-Item -ItemType Directory -Path $workDir -Force | Out-Null

try {
    $existing = Invoke-RestMethod "http://127.0.0.1:$appPort/api/v1/health" -TimeoutSec 2
    if ($existing.status -eq 'UP') {
        Write-Host "FinCore is already running at http://localhost:$appPort/"
        exit 0
    }
} catch { }

$postgresRoot = 'C:\Program Files\PostgreSQL'
$postgresInstall = Get-ChildItem -LiteralPath $postgresRoot -Directory -ErrorAction SilentlyContinue |
    Sort-Object { [int]$_.Name } -Descending | Select-Object -First 1
if (-not $postgresInstall) {
    throw 'PostgreSQL was not found. Install PostgreSQL, or run docker compose up --build if Docker is available.'
}

$postgresBin = Join-Path $postgresInstall.FullName 'bin'
$initdb = Join-Path $postgresBin 'initdb.exe'
$postgres = Join-Path $postgresBin 'postgres.exe'
$pgIsReady = Join-Path $postgresBin 'pg_isready.exe'
$pgCtl = Join-Path $postgresBin 'pg_ctl.exe'
$createdb = Join-Path $postgresBin 'createdb.exe'
$psql = Join-Path $postgresBin 'psql.exe'
foreach ($required in @($initdb, $postgres, $pgIsReady, $pgCtl, $createdb, $psql)) {
    if (-not (Test-Path -LiteralPath $required)) { throw "PostgreSQL tool is missing: $required" }
}

if (-not (Test-Path -LiteralPath (Join-Path $postgresData 'PG_VERSION'))) {
    New-Item -ItemType Directory -Path $postgresData -Force | Out-Null
    & $initdb -D $postgresData -U fincore -A trust --no-locale -E UTF8
    if ($LASTEXITCODE -ne 0) { throw 'Could not initialize the local development database.' }
}

& $pgIsReady -h 127.0.0.1 -p $postgresPort -q
if ($LASTEXITCODE -ne 0) {
    $postgresArgs = "-D `"$postgresData`" -p $postgresPort -h 127.0.0.1"
    Start-Process -FilePath $postgres -ArgumentList $postgresArgs -WindowStyle Hidden `
        -RedirectStandardOutput (Join-Path $workDir 'postgres-local.log') `
        -RedirectStandardError (Join-Path $workDir 'postgres-local.err') | Out-Null

    $ready = $false
    for ($attempt = 0; $attempt -lt 30; $attempt++) {
        & $pgIsReady -h 127.0.0.1 -p $postgresPort -q
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw "Local PostgreSQL did not start. Check $(Join-Path $workDir 'postgres-local.err')." }
}

& $psql -h 127.0.0.1 -p $postgresPort -U fincore -d fincore -t -A -c 'SELECT 1' *> $null
if ($LASTEXITCODE -ne 0) {
    & $createdb -h 127.0.0.1 -p $postgresPort -U fincore fincore
    if ($LASTEXITCODE -ne 0) { throw 'Could not create the local FinCore database.' }
}

$maven = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
if (-not $maven) {
    $ideaRoots = Get-ChildItem 'C:\Program Files\JetBrains' -Directory -Filter 'IntelliJ IDEA*' -ErrorAction SilentlyContinue
    $maven = $ideaRoots | ForEach-Object { Join-Path $_.FullName 'plugins\maven-plugin\lib\maven3\bin\mvn.cmd' } |
        Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
}
if (-not $maven) { throw 'Maven was not found. Install Maven or run this from the IntelliJ terminal.' }
$mavenSettings = Join-Path $workDir 'maven-local-settings.xml'
$repositoryPath = $mavenRepo -replace '\\', '/'
$repositoryXml = [System.Security.SecurityElement]::Escape($repositoryPath)
@"
<settings xmlns="http://maven.apache.org/SETTINGS/1.2.0">
  <localRepository>$repositoryXml</localRepository>
</settings>
"@ | Set-Content -LiteralPath $mavenSettings -Encoding UTF8

& $maven --settings $mavenSettings --batch-mode -DskipTests package
if ($LASTEXITCODE -ne 0) { throw 'Maven package failed. Review the output above.' }

$randomSecret = [byte[]]::new(48)
$randomSource = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$randomSource.GetBytes($randomSecret)
$randomSource.Dispose()
$env:DATABASE_URL = "jdbc:postgresql://127.0.0.1:$postgresPort/fincore"
$env:DATABASE_USERNAME = 'fincore'
$env:DATABASE_PASSWORD = ''
$env:JWT_SECRET = [Convert]::ToBase64String($randomSecret)
$env:PORT = "$appPort"
$appArgs = "-jar `"$jar`""
$appProcess = Start-Process -FilePath $java -ArgumentList $appArgs -WindowStyle Hidden -PassThru `
    -RedirectStandardOutput $appLog -RedirectStandardError $appErr
$appProcess.Id | Set-Content -LiteralPath (Join-Path $workDir 'app-local.pid')

$healthy = $false
for ($attempt = 0; $attempt -lt 45; $attempt++) {
    try {
        $health = Invoke-RestMethod "http://127.0.0.1:$appPort/api/v1/health" -TimeoutSec 2
        if ($health.status -eq 'UP') { $healthy = $true; break }
    } catch { }
    Start-Sleep -Seconds 1
}
if (-not $healthy) {
    Get-Content -LiteralPath $appLog -Tail 50 -ErrorAction SilentlyContinue
    Get-Content -LiteralPath $appErr -Tail 30 -ErrorAction SilentlyContinue
    Stop-Process -Id $appProcess.Id -Force -ErrorAction SilentlyContinue
    throw 'FinCore failed to start. Review the log output above.'
}

Write-Host "FinCore is running at http://localhost:$appPort/"
Write-Host "Swagger UI: http://localhost:$appPort/swagger-ui.html"
Write-Host 'Development PostgreSQL uses local-only trust authentication on port 55432.'
Write-Host 'To stop FinCore, run .\stop-local.ps1.'
