## 1.0.3 — Performance and download fixes

* Fixed brief client freezes when hosted sounds start or stop while a cached file is being verified.
* Greatly reduced memory use when playing SoundCloud tracks. A long track no longer needs several times its own size in memory.
* Fixed hosted songs failing partway through on slow but working connections. A download now only stops if no data arrives for two minutes.
* Fixed SoundCloud tracks being rejected when the audio ends with extra data or a cut-off final frame.

## 1.0.2 — Audio cleanup crash fix

* Fixed an audio cleanup failure that could cause repeated “Tried to release unknown channel” errors and crash the client when disconnecting.
* Fixed album-jukebox song changes closing audio streams before the sound engine had finished using them.
* Preserved cancellation of pending downloads when a different song is selected.
