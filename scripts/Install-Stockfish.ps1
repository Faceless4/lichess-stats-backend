param()
$ErrorActionPreference = 'Stop'
$stockfishRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../.local/stockfish'))
$stockfishVersion = '19'
$stockfishArch = [Runtime.InteropServices.RuntimeInformation]::OSArchitecture.ToString()
$stockfishAssets = @{
    X64 = @{ Name = 'stockfish-windows-x86-64-universal.zip'; Hash = '3c8bf1f9ea66a09350a40df4f632288285ac206d99f33ab5842c408fc30b48a7' }
    Arm64 = @{ Name = 'stockfish-windows-arm64-universal.zip'; Hash = '8372ad3f0d7276deb2c70f801f541ec7db463219fc6d9c7592864e542aa4f401' }
}
if (-not $IsWindows -or -not $stockfishAssets.ContainsKey($stockfishArch)) { throw 'This installer supports Windows x64 and ARM64.' }
$stockfishAsset = $stockfishAssets[$stockfishArch]
$null = New-Item -ItemType Directory -Path $stockfishRoot -Force
$stockfishArchive = Join-Path $stockfishRoot $stockfishAsset.Name
if (-not (Test-Path -LiteralPath $stockfishArchive) -or
    (Get-FileHash -LiteralPath $stockfishArchive -Algorithm SHA256).Hash -ne $stockfishAsset.Hash) {
    Invoke-WebRequest -Uri "https://github.com/official-stockfish/Stockfish/releases/download/sf_$stockfishVersion/$($stockfishAsset.Name)" `
        -OutFile $stockfishArchive -TimeoutSec 180
}
if ((Get-FileHash -LiteralPath $stockfishArchive -Algorithm SHA256).Hash -ne $stockfishAsset.Hash) {
    throw 'Stockfish archive checksum does not match the pinned official release.'
}
$stockfishDestination = Join-Path $stockfishRoot $stockfishVersion
Expand-Archive -LiteralPath $stockfishArchive -DestinationPath $stockfishDestination -Force
$stockfishExecutables = @(Get-ChildItem -LiteralPath $stockfishDestination -Filter '*.exe' -File -Recurse)
if ($stockfishExecutables.Count -ne 1) { throw 'Expected exactly one Stockfish executable in the official archive.' }
$stockfishPath = $stockfishExecutables[0].FullName
@{ version = $stockfishVersion; path = $stockfishPath; sha256 = (Get-FileHash -LiteralPath $stockfishPath -Algorithm SHA256).Hash.ToLowerInvariant() } |
    ConvertTo-Json | Set-Content -LiteralPath (Join-Path $stockfishRoot 'runtime.json')
$env:STOCKFISH_PATH = $stockfishPath
Write-Output "Stockfish $stockfishVersion installed: $stockfishPath"
