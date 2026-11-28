param([string]$PostgresBin = $env:POSTGRES_BIN)
$ErrorActionPreference = 'Stop'
if (-not $PostgresBin) {
    $localInstalled = Get-ChildItem 'C:/Program Files/PostgreSQL' -Directory |
        Where-Object Name -Match '^\d+$' | Sort-Object { [int]$_.Name } -Descending | Select-Object -First 1
    $PostgresBin = Join-Path $localInstalled.FullName 'bin'
}
$localData = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../.local/postgres/data'))
if (-not (Test-Path -LiteralPath (Join-Path $localData 'PG_VERSION'))) { return }
& (Join-Path $PostgresBin 'pg_ctl.exe') -D $localData status *> $null
if ($LASTEXITCODE -eq 0) {
    & (Join-Path $PostgresBin 'pg_ctl.exe') -D $localData -m fast -w stop
    if ($LASTEXITCODE -ne 0) { throw 'Stopping local PostgreSQL failed' }
}
