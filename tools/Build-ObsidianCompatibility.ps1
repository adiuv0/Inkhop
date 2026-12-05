[CmdletBinding()]
param([string]$SourcePath, [string]$OutputDirectory)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repo = Split-Path -Parent $PSScriptRoot
Import-Module (Join-Path $repo 'apps/supernote/scripts/Packaging.psm1') -Force
if (-not $SourcePath) { $SourcePath = Join-Path $repo ('build/obsidian-source-' + [guid]::NewGuid().ToString('N')) }
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $repo 'build/compatibility-output' }
$SourcePath = [IO.Path]::GetFullPath($SourcePath)
$OutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
$viewerCommit = 'fb9743944ab08fea951ce96322f9de9d39523162'
$parserCommit = 'b95d1fdf2e7b3b037f0343c948572aa237c422f1'
$fresh = -not (Test-Path -LiteralPath $SourcePath)
$npm = if ([Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT) { 'npm.cmd' } else { 'npm' }
if ($fresh) {
    Invoke-CheckedCommand git @('clone', '--no-checkout', 'https://github.com/philips/supernote-obsidian-plugin.git', $SourcePath)
    Invoke-CheckedCommand git @('-C', $SourcePath, 'checkout', '--detach', $viewerCommit)
    Invoke-CheckedCommand git @('-C', $SourcePath, 'submodule', 'update', '--init')
}
if ((& git -C $SourcePath rev-parse HEAD) -ne $viewerCommit -or
    (& git -C (Join-Path $SourcePath 'supernote-typescript') rev-parse HEAD) -ne $parserCommit) {
    throw 'Compatibility source does not match the pinned upstream commits.'
}
$patches = @(
    @{ file = 'supernote-obsidian-plugin.patch'; target = $SourcePath },
    @{ file = 'obsidian-runtime-dependencies.patch'; target = $SourcePath },
    @{ file = 'supernote-typescript.patch'; target = (Join-Path $SourcePath 'supernote-typescript') },
    @{ file = 'parser-runtime-dependencies.patch'; target = (Join-Path $SourcePath 'supernote-typescript') }
)
foreach ($patch in $patches) {
    $path = Join-Path $repo ('upstream-contributions/' + $patch.file)
    if ($fresh) { Invoke-CheckedCommand git @('-C', $patch.target, 'apply', $path) }
    else { Invoke-CheckedCommand git @('-C', $patch.target, 'apply', '--reverse', '--check', $path) }
}
# Reinstall from exact locks; no floating resolution or unsafe dependency symlinks.
Push-Location $SourcePath
try {
    Invoke-CheckedCommand $npm @('ci', '--ignore-scripts')
    Invoke-CheckedCommand $npm @('--prefix', 'supernote-typescript', 'ci', '--ignore-scripts')
    Invoke-CheckedCommand $npm @('--prefix', 'supernote-typescript', 'test', '--', '--pool=forks', '--maxWorkers=2')
    Invoke-CheckedCommand $npm @('--prefix', 'supernote-typescript', 'run', 'lint')
    Invoke-CheckedCommand $npm @('test', '--', '--maxWorkers=2')
    Invoke-CheckedCommand $npm @('run', 'build')
    Invoke-CheckedCommand $npm @('run', 'lint')
    Invoke-CheckedCommand $npm @('audit', '--omit=dev')
    Invoke-CheckedCommand $npm @('--prefix', 'supernote-typescript', 'audit', '--omit=dev')
} finally { Pop-Location }
$stage = Join-Path $repo ('build/compatibility-package-' + [guid]::NewGuid().ToString('N'))
Invoke-CheckedCommand node @((Join-Path $PSScriptRoot 'package-obsidian-source.mjs'), $SourcePath, $stage)
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::CreateFromDirectory((Join-Path $stage 'source'), (Join-Path $stage 'bundle/corresponding-source.zip'))
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$artifact = Join-Path $OutputDirectory 'LinkBridge-Obsidian-Compatibility-3.1.2-rev2.zip'
if (Test-Path -LiteralPath $artifact) { throw 'Refusing to overwrite an existing compatibility artifact.' }
[IO.Compression.ZipFile]::CreateFromDirectory((Join-Path $stage 'bundle'), $artifact)
$zip = [IO.Compression.ZipFile]::OpenRead($artifact)
try {
    foreach ($entry in @('plugin/main.js', 'plugin/manifest.json', 'plugin/styles.css', 'corresponding-source.zip',
                        'THIRD-PARTY-NOTICES.md', 'BUILD-PROVENANCE.json', 'licenses/parser-GPL-3.0.txt', 'licenses/viewer-MIT.txt')) {
        if (-not $zip.GetEntry($entry)) { throw "Incomplete compatibility artifact: $entry" }
    }
} finally { $zip.Dispose() }
Get-FileHash -LiteralPath $artifact -Algorithm SHA256
