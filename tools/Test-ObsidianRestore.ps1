$ErrorActionPreference = 'Stop'
$scratch = Join-Path $PSScriptRoot ('../build/restore-test-' + [guid]::NewGuid().ToString('N'))
$plugin = Join-Path $scratch '.obsidian/plugins/supernote'
$backup = Join-Path $scratch '.obsidian/linkbridge-backups/supernote-test'
New-Item -ItemType Directory -Path $plugin, $backup | Out-Null
$files = @('main.js', 'manifest.json', 'styles.css')
foreach ($name in $files) {
    [IO.File]::WriteAllText((Join-Path $plugin $name), "new-$name")
    [IO.File]::WriteAllText((Join-Path $backup $name), "old-$name")
}
[IO.File]::WriteAllText((Join-Path $plugin 'data.json'), '{"current":true}')
[IO.File]::WriteAllText((Join-Path $backup 'data.json'), '{"old":true}')
$restore = Join-Path $PSScriptRoot 'obsidian-compatibility/Restore-PreviousObsidianPlugin.ps1'
& $restore -VaultPath $scratch
foreach ($name in $files) {
    if ((Get-Content -LiteralPath (Join-Path $plugin $name) -Raw) -ne "old-$name") { throw 'Code was not restored.' }
}
if ((Get-Content -LiteralPath (Join-Path $plugin 'data.json') -Raw) -ne '{"current":true}') { throw 'Settings were overwritten.' }
# Move one known test-fixture file aside, leaving an incomplete backup.
Move-Item -LiteralPath (Join-Path $backup 'styles.css') -Destination (Join-Path $backup 'styles.missing')
[IO.File]::WriteAllText((Join-Path $plugin 'main.js'), 'must-stay')
$failed = $false
try { & $restore -VaultPath $scratch } catch { $failed = $true }
if (-not $failed -or (Get-Content -LiteralPath (Join-Path $plugin 'main.js') -Raw) -ne 'must-stay') {
    throw 'Incomplete restore changed live code.'
}
Write-Host 'PASS: restore preserves settings and incomplete backups do not alter live code.'
