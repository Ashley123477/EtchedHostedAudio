# Windows / AMP audio hosting template

Generic public template for separate Windows/AMP HTTPS audio hosting. The service installer and its generated configuration have been checked locally; the operator must install it and verify startup on the actual hosting machine. See [service setup](SERVICE.md). No production AMP installation is modified by the build.

Caddy can run separately from AMP on the same Windows machine. Use a dedicated audio-only directory outside the AMP panel and Minecraft server files. The directory must contain only audio you have permission to distribute; do not place symlinks or junctions to other directories in it. Directory browsing is not enabled.

Before deployment, determine the public audio hostname, existing web-server/port use and the local audio directory. Set `ETCHED_AUDIO_DOMAIN` to that hostname and `ETCHED_AUDIO_ROOT` to the dedicated folder using forward slashes. For example, `C:/EtchedAudio/files`. Do not overwrite an existing AMP reverse proxy configuration. If another server already owns ports 80/443, integrate the audio hostname into that server instead of starting a conflicting listener.

Obtain Caddy from its official distribution and validate the completed configuration with `caddy validate --config Caddyfile.example --adapter caddyfile`. Caddy provides HTTPS for configured public hostnames when its certificate challenges can reach it. Windows service installation, firewall/router rules and DNS depend on the actual deployment; none have been applied here.

The intended URL for `files/example-v1.mp3` is `https://YOUR-AUDIO-HOST/audio/example-v1.mp3`. Use a new filename for changed audio. Long cache headers are appropriate only for immutable files; this template deliberately uses that model.

Test a generated tone first: verify HTTP 200, the correct audio bytes, Content-Length and Cache-Control, then test Etched playback/cache reuse in an isolated client. Version 1.1.0 implements opt-in progressive persistent client caching. Configure each client as described in INSTALL.md and verify early playback/cache reuse with a generated tone before publishing real audio. Stock Etched by itself downloads cacheable files completely before playback.

References: [Caddy file server](https://caddyserver.com/docs/caddyfile/directives/file_server), [Windows service options](https://caddyserver.com/docs/running), [AMP's internal web interface](https://discourse.cubecoders.com/t/how-to-connect-to-amp-remotely/3731).
