# Requires Windows PowerShell or PowerShell 7 on Windows, JDK and Android SDK.
[CmdletBinding()]
param(
    [string]$Apk = "$PSScriptRoot\app\build\outputs\apk\release\app-release-unsigned.apk",
    [string]$Output = "$PSScriptRoot\..\out\CleanTV-Launcher.apk",
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
    [switch]$CreateKey
)
$ErrorActionPreference = 'Stop'
if ([Environment]::OSVersion.Platform -ne 'Win32NT') { throw 'Windows DPAPI required' }
if (!(Test-Path -LiteralPath $Apk -PathType Leaf)) { throw "Missing $Apk" }
$tools = Get-ChildItem "$Sdk\build-tools" -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
    Sort-Object { [Version]$_.Name } -Descending | Select-Object -First 1
if (!$tools) { throw 'Android SDK build tools are missing' }
$signer = Join-Path $tools.FullName 'lib\apksigner.jar'
$folder = Join-Path $env:LOCALAPPDATA 'CleanTV\Signing'
$key = Join-Path $folder 'launcher.p12'
$secret = Join-Path $folder 'launcher.dpapi'
$alias = 'cleantv'
$previous = $env:CLEANTV_KEY_PASSWORD
try {
    if (!(Test-Path -LiteralPath $key)) {
        if (!$CreateKey -or (Test-Path -LiteralPath $secret)) {
            throw 'Missing keystore. Restore it from backup. Use -CreateKey only for first setup.'
        }
        New-Item $folder -ItemType Directory -Force | Out-Null
        $bytes = New-Object byte[] 36
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
        $env:CLEANTV_KEY_PASSWORD = [Convert]::ToBase64String($bytes)
        ConvertTo-SecureString $env:CLEANTV_KEY_PASSWORD -AsPlainText -Force |
            ConvertFrom-SecureString | Set-Content -LiteralPath $secret -Encoding ascii
        & keytool -genkeypair -storetype PKCS12 -keystore $key -alias $alias -keyalg RSA -keysize 3072 -validity 12000 -dname 'CN=CleanTV Launcher' -storepass:env CLEANTV_KEY_PASSWORD
        if ($LASTEXITCODE) { throw 'Could not create keystore' }
    }
    $password = Get-Content -LiteralPath $secret | ConvertTo-SecureString
    $env:CLEANTV_KEY_PASSWORD = [Net.NetworkCredential]::new('', $password).Password
    New-Item (Split-Path -Parent $Output) -ItemType Directory -Force | Out-Null
    & java -jar $signer sign --ks $key --ks-key-alias $alias --ks-pass env:CLEANTV_KEY_PASSWORD --v4-signing-enabled false --out $Output $Apk
    if ($LASTEXITCODE) { throw 'Signing failed' }
    & java -jar $signer verify --verbose --print-certs $Output
    if ($LASTEXITCODE) { throw 'Verification failed' }
    Get-FileHash -LiteralPath $Output -Algorithm SHA256
} finally {
    $env:CLEANTV_KEY_PASSWORD = $previous
}
