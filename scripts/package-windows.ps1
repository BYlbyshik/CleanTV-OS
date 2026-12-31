[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$version = (Get-Content studio/src-tauri/tauri.conf.json -Raw | ConvertFrom-Json).version
if (!(Test-Path out/CleanTV-Launcher.apk)) { throw 'Signed CleanTV-Launcher.apk required in out' }
node scripts/tools.mjs windows
if ($LASTEXITCODE) {throw 'Tools verification failed'}
cargo build --release --locked -p cleantv-cli --features bundled
if ($LASTEXITCODE) {throw 'CLI build failed'}
Copy-Item target/release/cleantv-cli.exe out/cleantv-cli-windows-x86_64.exe
Push-Location studio
try {
    & .\frontend\node_modules\.bin\tauri.cmd build --bundles nsis --features bundled --ci
    if ($LASTEXITCODE) { throw 'Studio build failed' }
} finally { Pop-Location }
$setup = Get-ChildItem target/release/bundle/nsis -Filter "*$version*x64*setup.exe" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (!$setup) {throw 'No NSIS installer'}
Copy-Item -LiteralPath $setup.FullName -Destination "out/CleanTV-Studio-$version-x64-setup.exe"
& .\out\cleantv-cli-windows-x86_64.exe --version
