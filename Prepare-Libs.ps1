param([Parameter(Mandatory=$true)][string]$EtchedJar)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$sourcePath = (Resolve-Path -LiteralPath $EtchedJar).Path
$archive = [IO.Compression.ZipFile]::OpenRead($sourcePath)
try {
    $reader = [IO.StreamReader]::new($archive.GetEntry('META-INF/neoforge.mods.toml').Open())
    try { $metadata = $reader.ReadToEnd() } finally { $reader.Dispose() }
    if ($metadata -notmatch '(?m)^version\s*=\s*"5\.1\.0"\s*$' -or $metadata -notmatch 'modId\s*=\s*"etched"') {
        throw 'This patch requires the original Etched 5.1.0 JAR.'
    }
    $libDir = Join-Path $PSScriptRoot 'libs'
    New-Item -ItemType Directory -Force -Path $libDir | Out-Null
    Copy-Item -LiteralPath $sourcePath -Destination (Join-Path $libDir 'etched-5.1.0.jar')
    [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry('META-INF/jarjar/jlayer-1.0.3.jar'), (Join-Path $libDir 'jlayer-1.0.3.jar'), $true)
} finally { $archive.Dispose() }
Write-Output 'Copied compile/test dependencies only. The supplied Etched JAR was not changed.'
