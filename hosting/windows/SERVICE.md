# Keep Caddy running after Windows restarts

This installer is for the separate Windows/AMP machine, not the Minecraft clients. It copies your existing official Caddy binary into `C:\ProgramData\EtchedHostedAudio\Caddy`, creates a dedicated configuration and installs the `EtchedHostedAudioCaddy` Windows service. Automatic startup and restart-on-crash are configured. It uses the built-in LocalService account: read access to the audio directory and write access to its own certificate/log storage. AMP itself is not modified.

The script refuses an existing service directory/service or occupied ports. It does not stop processes, overwrite an AMP proxy, change router/firewall/DNS rules, download executables, delete files or modify audio contents. Installation applies directory permissions needed by the service. New audio files should inherit those permissions; files moved from other directories may need their permissions corrected.

## Install once

Copy `Install-CaddyService.ps1` to the AMP machine. Stop the foreground Caddy in its existing CMD window with Ctrl+C. Then open PowerShell **as Administrator**. For the current operator's setup, use this one command (replace the hostname and paths for any other installation):

```powershell
& "$env:USERPROFILE\Downloads\Install-CaddyService.ps1" -Domain 'audio.your-domain.example' -AudioRoot 'C:\EtchedAudio\files' -CaddyExe "$env:USERPROFILE\Downloads\caddy_windows_amd64.exe"
```

Use your actual hostname, audio folder and executable path. Append `-PlanOnly` to print the proposed configuration without applying anything. If Windows blocks downloaded scripts, inspect the script and use `Unblock-File -LiteralPath` on that downloaded file; do not change the machine-wide execution policy.

The service uses its own stable certificate storage. It may obtain a new certificate once when replacing the foreground instance; do not repeatedly reinstall it. Existing music files remain where they are. Do not put links/junctions to other folders in the served audio directory.

Check that the service is running, an existing track works over HTTPS from mobile data, and the same URL still works after reboot. File additions require neither a service reload nor a modpack update. Replacing audio requires a new filename to avoid stale client caches.

## Manage

```powershell
Get-Service EtchedHostedAudioCaddy
```

```powershell
Stop-Service EtchedHostedAudioCaddy
```

```powershell
Start-Service EtchedHostedAudioCaddy
```

If you edit its Caddyfile, validate and reload using separate commands:

```powershell
& 'C:\ProgramData\EtchedHostedAudio\Caddy\caddy.exe' validate --config 'C:\ProgramData\EtchedHostedAudio\Caddy\Caddyfile' --adapter caddyfile
```

```powershell
& 'C:\ProgramData\EtchedHostedAudio\Caddy\caddy.exe' reload --config 'C:\ProgramData\EtchedHostedAudio\Caddy\Caddyfile' --adapter caddyfile
```

Logs rotate under `C:\ProgramData\EtchedHostedAudio\Caddy\logs`; certificates live in its `data` folder. Keep backups of the configuration and certificate storage private. A Windows reboot/actual service installation cannot be tested from this workspace on the user's separate AMP machine; the script's parser, plan and generated configuration are checked locally. Follow [Caddy's official Windows service guidance](https://caddyserver.com/docs/running).
