[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$Domain,
    [Parameter(Mandatory=$true)][string]$AudioRoot,
    [Parameter(Mandatory=$true)][string]$CaddyExe,
    [string]$ServiceDirectory = 'C:\ProgramData\EtchedHostedAudio\Caddy',
    [switch]$PlanOnly
)
$ErrorActionPreference = 'Stop'
$serviceName = 'EtchedHostedAudioCaddy'
$Domain = $Domain.ToLowerInvariant()
if ($Domain -notmatch '^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$') { throw 'Supply only the public audio hostname, without https:// or a path.' }
foreach ($value in @($AudioRoot,$CaddyExe,$ServiceDirectory)) {
    if ($value -notmatch '^[a-zA-Z]:\\' -or $value.Contains('"') -or $value.Contains("`r") -or $value.Contains("`n")) { throw 'Use absolute local Windows paths without quotes or line breaks.' }
}
$audioPath = [IO.Path]::GetFullPath($AudioRoot).TrimEnd('\')
$binarySource = [IO.Path]::GetFullPath($CaddyExe)
$servicePath = [IO.Path]::GetFullPath($ServiceDirectory).TrimEnd('\')
if ($audioPath.Length -le 3 -or $servicePath.Length -le 3) { throw 'Do not use a drive root as the audio or service directory.' }
$configPath = Join-Path $servicePath 'Caddyfile'
$binaryPath = Join-Path $servicePath 'caddy.exe'
$storagePath = Join-Path $servicePath 'data'
$logPath = Join-Path $servicePath 'logs'
$audioForCaddy = $audioPath.Replace('\','/')
$storageForCaddy = $storagePath.Replace('\','/')
$logForCaddy = (Join-Path $logPath 'caddy.log').Replace('\','/')
$configuration = @"
{
    storage file_system {
        root "$storageForCaddy"
    }
    log {
        output file "$logForCaddy" {
            roll_size 5MiB
            roll_keep 3
        }
    }
}
$Domain {
    @audio path /audio/*.mp3 /audio/*.ogg /audio/*.wav
    handle @audio {
        uri strip_prefix /audio
        root * "$audioForCaddy"
        header Cache-Control "public, max-age=31536000, immutable"
        file_server
    }
    handle {
        respond "Not found" 404
    }
}
"@
$serviceCommand = '"{0}" run --config "{1}" --adapter caddyfile' -f $binaryPath,$configPath
if ($PlanOnly) {
    Write-Output "Service: $serviceName (automatic startup, LocalService account)"
    Write-Output $serviceCommand
    Write-Output $configuration
    return
}
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = [Security.Principal.WindowsPrincipal]::new($identity)
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Run PowerShell as Administrator on the Windows/AMP machine.' }
if (-not (Test-Path -LiteralPath $binarySource -PathType Leaf)) { throw 'Caddy executable not found. Download the official Windows amd64 binary first.' }
if (-not (Test-Path -LiteralPath $audioPath -PathType Container)) { throw 'Audio directory does not exist.' }
if (Get-Service -Name $serviceName -ErrorAction SilentlyContinue) { throw 'This service already exists. Use the documented reload/stop commands; this installer will not overwrite it.' }
if (Test-Path -LiteralPath $servicePath) { throw 'Service directory already exists. Choose a new empty path; this installer does not overwrite existing configuration.' }
$listeners = @(Get-NetTCPConnection -State Listen -ErrorAction Stop | Where-Object { $_.LocalPort -in @(80,443,2019) })
if ($listeners.Count -gt 0) { throw 'Stop the foreground Caddy instance first. Ports 80, 443 or 2019 are occupied; no existing process will be stopped by this installer.' }
New-Item -ItemType Directory -Path $servicePath,$storagePath,$logPath -Force | Out-Null
Copy-Item -LiteralPath $binarySource -Destination $binaryPath
[IO.File]::WriteAllText($configPath,$configuration,[Text.UTF8Encoding]::new($false))
& $binaryPath validate --config $configPath --adapter caddyfile
if ($LASTEXITCODE -ne 0) { throw 'Caddy configuration validation failed. No service was installed.' }
foreach ($path in @($servicePath,$audioPath)) {
    & icacls.exe $path /grant '*S-1-5-19:(OI)(CI)RX' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not grant LocalService read access. No service was installed.' }
}
foreach ($path in @($storagePath,$logPath)) {
    & icacls.exe $path /grant '*S-1-5-19:(OI)(CI)M' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not grant LocalService access to its data/log directories.' }
}
# Certificate private keys must not inherit general user read access.
& icacls.exe $storagePath /inheritance:r /grant '*S-1-5-19:(OI)(CI)M' '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not restrict certificate storage permissions. No service was installed.' }
$credential = [PSCredential]::new('NT AUTHORITY\LocalService',[Security.SecureString]::new())
New-Service -Name $serviceName -DisplayName 'Etched Hosted Audio - Caddy' -BinaryPathName $serviceCommand -StartupType Automatic -Credential $credential -Description 'HTTPS audio file hosting for Etched clients. Separate from the AMP panel.' | Out-Null
& sc.exe failure $serviceName reset= 86400 actions= restart/5000/restart/15000/restart/30000 | Out-Null
if ($LASTEXITCODE -ne 0) { Write-Warning 'Service created, but crash recovery could not be configured. Set it in services.msc.' }
Start-Service -Name $serviceName
Write-Output "Installed and started $serviceName. Config: $configPath. Logs: $logPath. Certificate storage: $storagePath."
Write-Output 'Check the HTTPS audio URL from another network and again after reboot. Do not restart the Downloads copy of Caddy alongside the service.'
