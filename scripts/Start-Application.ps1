$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Start-LocalDatabase.ps1')
if (-not $env:STOCKFISH_PATH) {
    $stockfishRuntimeFile = Join-Path $PSScriptRoot '../.local/stockfish/runtime.json'
    if (Test-Path -LiteralPath $stockfishRuntimeFile) {
        $env:STOCKFISH_PATH = (Get-Content -LiteralPath $stockfishRuntimeFile -Raw | ConvertFrom-Json).path
    }
}
Push-Location ([IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')))
try {
    mvn spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw 'Application exited with an error' }
} finally { Pop-Location }
