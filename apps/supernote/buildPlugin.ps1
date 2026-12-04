[CmdletBinding()]
param([string]$OutputPath)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'scripts/Packaging.psm1') -Force

# No native-code autodetection: Inkhop always requires its Bluetooth module.
$package = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'package.json') -Raw | ConvertFrom-Json
$config = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'PluginConfig.json') -Raw | ConvertFrom-Json
if ($config.versionName -ne $package.version) { throw 'Package/config versions disagree.' }
if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $OutputPath = Join-Path $PSScriptRoot "build/outputs/InkhopSupernote-$($package.version).snplg"
}
$OutputPath = [IO.Path]::GetFullPath($OutputPath)
if (Test-Path -LiteralPath $OutputPath) { throw "Refusing to overwrite an existing artifact: $OutputPath" }
$stage = Join-Path $PSScriptRoot ('build/package-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage | Out-Null
$windowsHost = [Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT
$gradle = if ($windowsHost) { './gradlew.bat' } else { './gradlew' }
$npx = if ($windowsHost) { 'npx.cmd' } else { 'npx' }

Push-Location (Join-Path $PSScriptRoot 'android')
try {
    $buildStarted = [DateTime]::UtcNow
    Invoke-CheckedCommand $gradle @('--no-daemon', ':app:buildCustomApkDebug', '-PreactNativeArchitectures=arm64-v8a')
} finally { Pop-Location }
$apk = Join-Path $PSScriptRoot 'android/app/build/outputs/apk/debug/app-debug-custom.apk'
if (-not (Test-Path -LiteralPath $apk -PathType Leaf) -or
    (Get-Item -LiteralPath $apk).LastWriteTimeUtc -lt $buildStarted.AddSeconds(-2)) {
    throw 'The requested native build did not produce a fresh app-debug-custom.apk.'
}
Copy-Item -LiteralPath $apk -Destination (Join-Path $stage 'app.npk')
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'PluginConfig.json') -Destination $stage
Push-Location $PSScriptRoot
try {
    Invoke-CheckedCommand $npx @('--no-install', 'react-native', 'bundle', '--entry-file', 'index.js',
        '--bundle-output', (Join-Path $stage 'InkhopSupernote.bundle'), '--platform', 'android',
        '--assets-dest', $stage, '--dev', 'false')
} finally { Pop-Location }
New-PluginArchive -Stage $stage -Destination $OutputPath
Write-Host "Validated plugin: $OutputPath"
# Computed directly: Get-FileHash is unavailable when Windows PowerShell is started from PowerShell 7.
$sha = [Security.Cryptography.SHA256]::Create()
$stream = [IO.File]::OpenRead($OutputPath)
try { $digest = [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-', '') }
finally { $stream.Dispose(); $sha.Dispose() }
Write-Host "SHA-256: $digest"
