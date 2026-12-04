$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot '../apps/supernote/scripts/Packaging.psm1') -Force
$scratch = Join-Path $PSScriptRoot ('../build/packaging-test-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $scratch | Out-Null
$output = Join-Path $scratch 'must-not-exist.snplg'
$failed = $false
try {
    Invoke-CheckedCommand (Get-Process -Id $PID).Path @('-NoProfile', '-Command', 'exit 19')
    New-PluginArchive $scratch $output
} catch {
    if ($_ -notmatch 'Required command failed \(19\)') { throw }
    $failed = $true
}
if (-not $failed -or (Test-Path -LiteralPath $output)) { throw 'Failed build reached packaging.' }
$failed = $false
try { New-PluginArchive $scratch $output } catch { $failed = $true }
if (-not $failed -or (Test-Path -LiteralPath $output)) { throw 'Incomplete stage was packaged.' }
Write-Host 'PASS: command failure and incomplete package cannot produce a plugin.'
