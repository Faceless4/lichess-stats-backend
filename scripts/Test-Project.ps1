param([switch]$Package, [switch]$Clean, [switch]$Offline, [string]$Test)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Start-LocalDatabase.ps1')
$localTestName = 'lichess_test_' + [guid]::NewGuid().ToString('N')
$localPreviousPgPassword = $env:PGPASSWORD
$localOldTestUrl = $env:TEST_DATABASE_URL
$localOldTestUser = $env:TEST_DATABASE_USERNAME
$localOldTestPassword = $env:TEST_DATABASE_PASSWORD
try {
    $env:PGPASSWORD = $env:DB_PASSWORD
    & (Join-Path $PostgresBin 'createdb.exe') -h 127.0.0.1 -p $Port -U lichess -O lichess $localTestName
    if ($LASTEXITCODE -ne 0) { throw 'Creating isolated test database failed' }
    $env:TEST_DATABASE_URL = "jdbc:postgresql://127.0.0.1:$Port/$localTestName"
    $env:TEST_DATABASE_USERNAME = 'lichess'
    $env:TEST_DATABASE_PASSWORD = $env:DB_PASSWORD
    $localMavenArguments = @('--batch-mode')
    if ($Offline) { $localMavenArguments += '-o' }
    if ($Clean) { $localMavenArguments += 'clean' }
    $localMavenArguments += $(if ($Package) { 'verify' } else { 'test' })
    if ($Test) { $localMavenArguments += "-Dtest=$Test" }
    Push-Location ([IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')))
    try {
        & mvn @localMavenArguments
        $localTestExit = $LASTEXITCODE
    } finally { Pop-Location }
} finally {
    if ($localTestName -notmatch '^lichess_test_[a-f0-9]{32}$') { throw 'Refusing to drop a non-test database' }
    & (Join-Path $PostgresBin 'dropdb.exe') -h 127.0.0.1 -p $Port -U lichess --if-exists --force $localTestName
    $env:PGPASSWORD = $localPreviousPgPassword
    $env:TEST_DATABASE_URL = $localOldTestUrl
    $env:TEST_DATABASE_USERNAME = $localOldTestUser
    $env:TEST_DATABASE_PASSWORD = $localOldTestPassword
}
if ($localTestExit -ne 0) { throw 'Project verification failed' }
