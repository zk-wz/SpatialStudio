# osu! Linux ARM64

Upstream provides no ARM64 package. Build a self-contained program from the [source recipe](versions/2026.1005.json). [Revision 3](versions/2026.1005-3.json) reuses it and adds `osu` protocol, beatmap, skin and replay associations. Only explicit `--reuse-publish` may import a verified same-version publish directory from this app's workspace. Record its origin in the build receipt. Keep `LD_LIBRARY_PATH` private to the program for adjacent BASS/FFmpeg dependencies. Never replace shared GPU or audio libraries.

BASS, not SDL, mixes game audio. In published 2026.1005-2, `libbass.so` loads `libasound.so.2` and calls `snd_pcm_open`. The shared session's PipeWire PCM handles the default ALSA device. Retain Pulse dependencies from old archives as original package metadata only, not for playback. Do not rewrite published packages or transactions.

The packaged launcher creates windowed defaults only when `framework.ini` is absent. Preserve existing settings and game data. Reuse the desktop ID. Before formal installation, move only the locally managed trial shortcut to a backup directory. Do not overwrite user-created entries or delete game data.
