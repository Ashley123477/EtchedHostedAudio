# Rebuild the supplied, unchanged decoder sources with JDK 21; no external libraries needed.
$ErrorActionPreference = 'Stop'
$workspace = Split-Path $PSScriptRoot -Parent
$target = Join-Path $workspace 'build/jaad-rebuild'
New-Item -ItemType Directory -Force -Path $target | Out-Null
Push-Location $target
try {
    & jar xf (Join-Path $PSScriptRoot 'jaad-0.9.4-sources.jar')
    if ($LASTEXITCODE -ne 0) { throw 'Source extraction failed' }
    $files = Get-ChildItem -LiteralPath (Join-Path $target 'net') -Recurse -Filter '*.java'
    $files | ForEach-Object { '"' + $_.FullName.Replace('\','/') + '"' } | Set-Content -Encoding utf8 'sources.txt'
    & javac --release 21 -encoding UTF-8 -d classes '@sources.txt'
    if ($LASTEXITCODE -ne 0) { throw 'Decoder compilation failed' }
    & jar cf jaad-rebuilt.jar -C classes .
    if ($LASTEXITCODE -ne 0) { throw 'Decoder JAR creation failed' }
} finally { Pop-Location }
Write-Output "Rebuilt decoder: $target/jaad-rebuilt.jar"
Write-Output 'Rebuild the patch with: gradlew.bat build -PdecoderJar=build/jaad-rebuild/jaad-rebuilt.jar'
