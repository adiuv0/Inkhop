[CmdletBinding()]
param(
    [string]$VaultPath
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($VaultPath)) {
    $VaultPath = Read-Host 'Paste the path to your Obsidian vault'
}

$resolvedVault = (Resolve-Path -LiteralPath $VaultPath).Path
$obsidianDir = Join-Path $resolvedVault '.obsidian'
$pluginDir = Join-Path $obsidianDir 'plugins\supernote'
$backupRoot = Join-Path $obsidianDir 'linkbridge-backups'

if (-not (Test-Path -LiteralPath $pluginDir -PathType Container)) {
    throw 'The Supernote plugin directory was not found in this vault.'
}
if (-not (Test-Path -LiteralPath $backupRoot -PathType Container)) {
    throw 'No LinkBridge plugin backup was found in this vault.'
}

$latest = Get-ChildItem -LiteralPath $backupRoot -Directory |
    Where-Object { $_.Name -like 'supernote-*' } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
if ($null -eq $latest) {
    throw 'No LinkBridge plugin backup was found in this vault.'
}

$requiredFiles = @('main.js', 'manifest.json', 'styles.css')
# Check the entire restore before changing any live file. Never roll back data.json.
foreach ($name in $requiredFiles) {
    if (-not (Test-Path -LiteralPath (Join-Path $latest.FullName $name) -PathType Leaf)) {
        throw "The previous plugin backup is incomplete: $name is missing. Nothing was restored."
    }
}
foreach ($name in $requiredFiles) {
    Copy-Item -LiteralPath (Join-Path $latest.FullName $name) -Destination (Join-Path $pluginDir $name) -Force
}

Write-Host ''
Write-Host 'Previous Supernote plugin code restored. Current settings were preserved.' -ForegroundColor Green
Write-Host "Restored from: $($latest.FullName)"
Write-Host 'Restart Obsidian, or disable and re-enable the Supernote plugin.'
