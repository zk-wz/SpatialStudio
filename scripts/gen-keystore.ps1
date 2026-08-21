# Generates the release signing keystore and keystore.properties (idempotent).
# Usage: powershell -File scripts/gen-keystore.ps1
# Output: SpatialStudio/keystore/spatialdesktop.jks + keystore.properties (both gitignored, never committed)

[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$keystoreDir = Join-Path $root "SpatialStudio\keystore"
$keystoreFile = Join-Path $keystoreDir "spatialdesktop.jks"
$propsFile = Join-Path $keystoreDir "keystore.properties"

if ((Test-Path $keystoreFile) -and (Test-Path $propsFile)) {
    Write-Host "Keystore already exists, skipping: $keystoreFile"
    exit 0
}

# Partial state: start clean rather than mixing old/new credentials.
if (Test-Path $keystoreFile) { Remove-Item -Force $keystoreFile }
if (Test-Path $propsFile) { Remove-Item -Force $propsFile }
if (-not (Test-Path $keystoreDir)) { New-Item -ItemType Directory -Path $keystoreDir | Out-Null }

$jbr = if ($env:SD_JAVA_HOME) { $env:SD_JAVA_HOME } else { "D:\WorkTools\Development\AndroidStudio2025\jbr" }
$keytool = Join-Path $jbr "bin\keytool.exe"
if (-not (Test-Path $keytool)) { throw "keytool not found: $keytool" }

$alias = "spatialdesktop"
$bytes = New-Object byte[] 24
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$password = ([Convert]::ToBase64String($bytes) -replace '[^A-Za-z0-9]', '').Substring(0, 24)

& $keytool -genkeypair -v `
    -keystore $keystoreFile `
    -alias $alias `
    -keyalg RSA -keysize 2048 `
    -validity 10000 `
    -storepass $password `
    -keypass $password `
    -dname "CN=SpatialDesktop Dev, OU=Dev, O=SpatialDesktop, L=Local, ST=Local, C=CN"
if ($LASTEXITCODE -ne 0) { throw "keytool failed with exit code $LASTEXITCODE" }

@"
storeFile=keystore/spatialdesktop.jks
storePassword=$password
keyAlias=$alias
keyPassword=$password
"@ | Set-Content -Path $propsFile -Encoding ASCII

Write-Host "Keystore generated: $keystoreFile"
Write-Host "Properties written: $propsFile"
