param([int]$Port = 55440, [string]$PostgresBin = $env:POSTGRES_BIN)
$ErrorActionPreference = 'Stop'
$localProject = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$localState = Join-Path $localProject '.local/postgres'
$localData = Join-Path $localState 'data'
if (-not $PostgresBin) {
    $localInstalled = Get-ChildItem 'C:/Program Files/PostgreSQL' -Directory -ErrorAction SilentlyContinue |
        Where-Object Name -Match '^\d+$' | Sort-Object { [int]$_.Name } -Descending | Select-Object -First 1
    if ($localInstalled) { $PostgresBin = Join-Path $localInstalled.FullName 'bin' }
}
if (-not $PostgresBin -or -not (Test-Path -LiteralPath (Join-Path $PostgresBin 'pg_ctl.exe'))) {
    throw 'PostgreSQL binaries are required. Set POSTGRES_BIN to their bin directory.'
}
$null = New-Item -ItemType Directory -Path $localState -Force
$localSettingsFile = Join-Path $localState 'settings.json'
if (-not (Test-Path -LiteralPath $localSettingsFile)) {
    $localRandom = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $localPasswordBytes = New-Object byte[] 32
        $localJwtBytes = New-Object byte[] 48
        $localRandom.GetBytes($localPasswordBytes)
        $localRandom.GetBytes($localJwtBytes)
        $localSettings = @{
            port = $Port
            password = [Convert]::ToBase64String($localPasswordBytes)
            jwtSecret = [Convert]::ToBase64String($localJwtBytes)
        }
    } finally { $localRandom.Dispose() }
    $localSettings | ConvertTo-Json | Set-Content -LiteralPath $localSettingsFile
}
$localSettings = Get-Content -LiteralPath $localSettingsFile -Raw | ConvertFrom-Json
$Port = [int]$localSettings.port
if (-not (Test-Path -LiteralPath (Join-Path $localData 'PG_VERSION'))) {
    $localPasswordFile = Join-Path $localState 'init-password.txt'
    try {
        Set-Content -LiteralPath $localPasswordFile -Value $localSettings.password -NoNewline
        & (Join-Path $PostgresBin 'initdb.exe') -D $localData -U lichess --auth=scram-sha-256 `
            --pwfile=$localPasswordFile --encoding=UTF8 --locale=C *> (Join-Path $localState 'init.log')
        if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL initialization failed; see .local/postgres/init.log' }
    } finally {
        Remove-Item -LiteralPath $localPasswordFile -ErrorAction SilentlyContinue
    }
}
& (Join-Path $PostgresBin 'pg_ctl.exe') -D $localData status *> (Join-Path $localState 'status.log')
if ($LASTEXITCODE -ne 0) {
    & (Join-Path $PostgresBin 'pg_isready.exe') -h 127.0.0.1 -p $Port *> (Join-Path $localState 'port.log')
    if ($LASTEXITCODE -ne 2) { throw "Port $Port is already used by another PostgreSQL instance" }
    $localProcess = Start-Process -FilePath (Join-Path $PostgresBin 'postgres.exe') `
        -ArgumentList "-D `"$localData`" -h 127.0.0.1 -p $Port" -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $localState 'server.stdout.log') `
        -RedirectStandardError (Join-Path $localState 'server.stderr.log')
    $localReady = $false
    for ($localAttempt = 0; $localAttempt -lt 40; $localAttempt++) {
        if ($localProcess.HasExited) { throw 'Local PostgreSQL exited; see .local/postgres/server.stderr.log' }
        & (Join-Path $PostgresBin 'pg_isready.exe') -h 127.0.0.1 -p $Port *> (Join-Path $localState 'ready.log')
        if ($LASTEXITCODE -eq 0) { $localReady = $true; break }
        Start-Sleep -Milliseconds 250
    }
    if (-not $localReady) { throw 'Local PostgreSQL startup timed out' }
}
$env:DB_URL = "jdbc:postgresql://127.0.0.1:$Port/lichess"
$env:DB_USERNAME = 'lichess'
$env:DB_PASSWORD = $localSettings.password
$env:JWT_SECRET = $localSettings.jwtSecret
$localPreviousPgPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $localSettings.password
    $localExists = & (Join-Path $PostgresBin 'psql.exe') -h 127.0.0.1 -p $Port -U lichess -d postgres -X -t -A `
        -c "SELECT 1 FROM pg_database WHERE datname='lichess'"
    if ($LASTEXITCODE -ne 0) { throw 'Local PostgreSQL authentication failed' }
    if ($localExists -ne '1') {
        & (Join-Path $PostgresBin 'createdb.exe') -h 127.0.0.1 -p $Port -U lichess -O lichess lichess
        if ($LASTEXITCODE -ne 0) { throw 'Creating the application database failed' }
    }
} finally { $env:PGPASSWORD = $localPreviousPgPassword }
Write-Output "Local PostgreSQL is ready on 127.0.0.1:$Port; data persists in .local/postgres/data."
