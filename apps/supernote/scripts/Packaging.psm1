Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Invoke-CheckedCommand {
    param([string]$Command, [string[]]$Arguments)
    & $Command @Arguments | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Required command failed ($LASTEXITCODE): $Command" }
}

function Assert-PluginStage {
    param([string]$Stage)
    foreach ($name in @('PluginConfig.json', 'LinkBridgeSupernote.bundle', 'app.npk')) {
        $path = Join-Path $Stage $name
        if (-not (Test-Path -LiteralPath $path -PathType Leaf) -or (Get-Item -LiteralPath $path).Length -eq 0) {
            throw "Required plugin artifact missing or empty: $name"
        }
    }
    $config = Get-Content -LiteralPath (Join-Path $Stage 'PluginConfig.json') -Raw | ConvertFrom-Json
    if ($config.pluginID -ne 'hooccid5k0pjx9ls' -or $config.pluginKey -ne 'LinkBridgeSupernote' -or
        $config.nativeCodePackage -ne '/app.npk' -or
        $config.reactPackages -notcontains 'com.linkbridgesupernote.LinkBridgeProbePackage') {
        throw 'Plugin configuration does not identify the required LinkBridge native module.'
    }
    $apk = [IO.Compression.ZipFile]::OpenRead((Join-Path $Stage 'app.npk'))
    try {
        if (-not $apk.GetEntry('AndroidManifest.xml') -or -not $apk.GetEntry('classes.dex')) {
            throw 'Native package is not an Android APK with compiled classes.'
        }
        $hasModule = $false
        $hasSecurity = $false
        foreach ($dex in $apk.Entries | Where-Object FullName -Match '^classes\d*\.dex$') {
            $reader = [IO.StreamReader]::new($dex.Open(), [Text.Encoding]::GetEncoding(28591))
            try { $contents = $reader.ReadToEnd() } finally { $reader.Dispose() }
            $hasModule = $hasModule -or $contents.Contains('Lcom/linkbridgesupernote/LinkBridgeProbeModule;')
            $hasSecurity = $hasSecurity -or $contents.Contains('Lcom/linkbridge/protocol/SecureChannel;')
        }
        if (-not $hasModule -or -not $hasSecurity) { throw 'Native package lacks the receiver or secure protocol classes.' }
    } finally { $apk.Dispose() }
}

function New-PluginArchive {
    param([string]$Stage, [string]$Destination)
    Assert-PluginStage $Stage
    if (Test-Path -LiteralPath $Destination) { throw 'Refusing to overwrite an existing artifact.' }
    $parent = Split-Path -Parent $Destination
    New-Item -ItemType Directory -Path $parent -Force | Out-Null
    $temporary = Join-Path $parent ([guid]::NewGuid().ToString('N') + '.zip')
    [IO.Compression.ZipFile]::CreateFromDirectory($Stage, $temporary)
    $archive = [IO.Compression.ZipFile]::OpenRead($temporary)
    try {
        foreach ($name in @('PluginConfig.json', 'LinkBridgeSupernote.bundle', 'app.npk')) {
            $entry = $archive.GetEntry($name)
            if ($null -eq $entry -or $entry.Length -ne (Get-Item -LiteralPath (Join-Path $Stage $name)).Length) {
                throw "Plugin archive failed validation: $name"
            }
        }
    } finally { $archive.Dispose() }
    Move-Item -LiteralPath $temporary -Destination $Destination
}
Export-ModuleMember -Function Invoke-CheckedCommand, Assert-PluginStage, New-PluginArchive
