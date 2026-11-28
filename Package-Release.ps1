param()
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$workspacePath = [IO.Path]::GetFullPath($PSScriptRoot)
$versionLine = Get-Content -LiteralPath (Join-Path $workspacePath 'gradle.properties') | Where-Object { $_ -match '^mod_version=' }
$releaseVersion = ($versionLine -split '=', 2)[1].Trim()
if ($releaseVersion -notmatch '^\d+\.\d+\.\d+$') { throw 'Invalid release version' }
$bundlePath = Join-Path $workspacePath "release/EtchedHostedAudio-$releaseVersion"
New-Item -ItemType Directory -Path $bundlePath -Force | Out-Null
$jarName = "etchedhostedaudio-$releaseVersion.jar"
Copy-Item -LiteralPath (Join-Path $workspacePath "../LATEST BUILT JARS/$jarName") -Destination $bundlePath -Force
foreach ($document in @('README.md','INSTALL.md','CHANGELOG.md','CURSEFORGE.md','SUPPORT.md','LICENSE','THIRD-PARTY-NOTICES.md')) {
    Copy-Item -LiteralPath (Join-Path $workspacePath $document) -Destination $bundlePath -Force
}
foreach ($folder in @('licenses','licensing','reports','branding')) {
    Copy-Item -LiteralPath (Join-Path $workspacePath $folder) -Destination $bundlePath -Recurse -Force
}
$publicHostingPath = Join-Path $bundlePath 'hosting/windows'
New-Item -ItemType Directory -Path $publicHostingPath -Force | Out-Null
foreach ($file in @('README.md','Caddyfile.example','Install-CaddyService.ps1','SERVICE.md')) {
    Copy-Item -LiteralPath (Join-Path $workspacePath "hosting/windows/$file") -Destination $publicHostingPath -Force
}
$sourceZipPath = Join-Path $bundlePath "etchedhostedaudio-$releaseVersion-source.zip"
$temporaryZipPath = Join-Path $bundlePath "source-$([Guid]::NewGuid()).zip"
$archive = [IO.Compression.ZipFile]::Open($temporaryZipPath, [IO.Compression.ZipArchiveMode]::Create)
try {
    $sourceFiles = @()
    foreach ($folder in @('src','gradle','licenses','licensing','reports','hosting','branding','.github')) {
        $sourceFiles += Get-ChildItem -LiteralPath (Join-Path $workspacePath $folder) -File -Recurse | Where-Object Name -ne 'Caddyfile.ckorganizedcrime'
    }
    foreach ($file in @('build.gradle','settings.gradle','gradle.properties','gradlew','gradlew.bat','build.ps1','Prepare-Libs.ps1','Package-Release.ps1','README.md','INSTALL.md','CHANGELOG.md','CURSEFORGE.md','SUPPORT.md','LICENSE','THIRD-PARTY-NOTICES.md','TEMPLATE_LICENSE.txt','.gitignore','.gitattributes')) {
        $sourceFiles += Get-Item -LiteralPath (Join-Path $workspacePath $file)
    }
    foreach ($file in $sourceFiles) {
        $entryName = [IO.Path]::GetRelativePath($workspacePath, $file.FullName).Replace('\','/')
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,$file.FullName,$entryName) | Out-Null
    }
} finally { $archive.Dispose() }
Move-Item -LiteralPath $temporaryZipPath -Destination $sourceZipPath -Force
$checksumLines = Get-ChildItem -LiteralPath $bundlePath -File -Recurse | Where-Object Name -ne 'SHA256SUMS.txt' | Sort-Object FullName | ForEach-Object {
    '{0}  {1}' -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant(), [IO.Path]::GetRelativePath($bundlePath,$_.FullName).Replace('\','/')
}
Set-Content -LiteralPath (Join-Path $bundlePath 'SHA256SUMS.txt') -Value $checksumLines
Compress-Archive -LiteralPath $bundlePath -DestinationPath (Join-Path $workspacePath "release/EtchedHostedAudio-$releaseVersion-release.zip") -Force
Get-FileHash -LiteralPath (Join-Path $bundlePath $jarName) -Algorithm SHA256
