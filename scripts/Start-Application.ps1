$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Start-LocalDatabase.ps1')
Push-Location ([IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')))
try {
    mvn spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw 'Application exited with an error' }
} finally { Pop-Location }
