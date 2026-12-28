Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Invoke-CheckedCommand {
    param([string]$Command, [string[]]$Arguments)
    & $Command @Arguments | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Required command failed ($LASTEXITCODE): $Command" }
}

function Assert-PluginStage {
    param([string]$Stage)
    foreach ($name in @('PluginConfig.json', 'InkhopSupernote.bundle', 'app.npk')) {
        $path = Join-Path $Stage $name
        if (-not (Test-Path -LiteralPath $path -PathType Leaf) -or (Get-Item -LiteralPath $path).Length -eq 0) {
            throw "Required plugin artifact missing or empty: $name"
        }
    }
    $config = Get-Content -LiteralPath (Join-Path $Stage 'PluginConfig.json') -Raw | ConvertFrom-Json
    if ($config.pluginID -ne 'hooccid5k0pjx9ls' -or $config.pluginKey -ne 'InkhopSupernote' -or
        $config.nativeCodePackage -ne '/app.npk' -or
        $config.reactPackages -notcontains 'com.linkbridgesupernote.LinkBridgeProbePackage') {
        throw 'Plugin configuration does not identify the required Inkhop native module.'
    }
    foreach ($permission in @('plugin.permission.FILE:READ', 'plugin.permission.FILE:WRITE')) {
        if ($config.'uses-permissions' -notcontains $permission) { throw "Plugin configuration does not declare $permission." }
    }
    $apk = [IO.Compression.ZipFile]::OpenRead((Join-Path $Stage 'app.npk'))
    try {
        if (-not $apk.GetEntry('AndroidManifest.xml') -or -not $apk.GetEntry('classes.dex')) {
            throw 'Native package is not an Android APK with compiled classes.'
        }
        $hasModule = $false
        $hasSecurity = $false
        # The firmware supplies these classes. Current firmware has Title; the
        # preview firmware of spring 2026 had TitleTrail. A package built for the
        # wrong one looks fine until it fails to load on the device.
        $hostClasses = 'Lcom/ratta/supernote/plugincommon/data/common/trail/'
        $usesCurrentHost = $false
        $usesPreviewHost = $false
        foreach ($dex in $apk.Entries | Where-Object FullName -Match '^classes\d*\.dex$') {
            $reader = [IO.StreamReader]::new($dex.Open(), [Text.Encoding]::GetEncoding(28591))
            try { $contents = $reader.ReadToEnd() } finally { $reader.Dispose() }
            $hasModule = $hasModule -or $contents.Contains('Lcom/linkbridgesupernote/LinkBridgeProbeModule;')
            $hasSecurity = $hasSecurity -or $contents.Contains('Lcom/linkbridge/protocol/SecureChannel;')
            $usesCurrentHost = $usesCurrentHost -or $contents.Contains($hostClasses + 'Title;')
            $usesPreviewHost = $usesPreviewHost -or $contents.Contains($hostClasses + 'TitleTrail;')
        }
        if (-not $hasModule -or -not $hasSecurity) { throw 'Native package lacks the receiver or secure protocol classes.' }
        if (-not $usesCurrentHost -or $usesPreviewHost) { throw 'Native package was not built for current Supernote firmware. Run npm ci, then build again.' }
    } finally { $apk.Dispose() }
}

function New-PluginArchive {
    param([string]$Stage, [string]$Destination)
    Assert-PluginStage $Stage
    if (Test-Path -LiteralPath $Destination) { throw 'Refusing to overwrite an existing artifact.' }
    $parent = Split-Path -Parent $Destination
    New-Item -ItemType Directory -Path $parent -Force | Out-Null
    $temporary = Join-Path $parent ([guid]::NewGuid().ToString('N') + '.zip')
    # Entry names are written with forward slashes explicitly. Windows PowerShell 5.1
    # otherwise stores backslashes, which Android unpacks as part of the file name.
    $root = (Resolve-Path -LiteralPath $Stage).Path.TrimEnd('\', '/')
    $writer = [IO.Compression.ZipFile]::Open($temporary, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($file in Get-ChildItem -LiteralPath $root -Recurse -File) {
            $name = $file.FullName.Substring($root.Length + 1).Replace('\', '/')
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($writer, $file.FullName, $name) | Out-Null
        }
    } finally { $writer.Dispose() }
    $archive = [IO.Compression.ZipFile]::OpenRead($temporary)
    try {
        if ($archive.Entries | Where-Object { $_.FullName.Contains('\') }) {
            throw 'Plugin archive contains backslash entry names.'
        }
        foreach ($name in @('PluginConfig.json', 'InkhopSupernote.bundle', 'app.npk')) {
            $entry = $archive.GetEntry($name)
            if ($null -eq $entry -or $entry.Length -ne (Get-Item -LiteralPath (Join-Path $Stage $name)).Length) {
                throw "Plugin archive failed validation: $name"
            }
        }
    } finally { $archive.Dispose() }
    Move-Item -LiteralPath $temporary -Destination $Destination
}
Export-ModuleMember -Function Invoke-CheckedCommand, Assert-PluginStage, New-PluginArchive
