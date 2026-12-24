# Chromium Special Edition

The only App Center entry, Chromium Special Edition, uses [153.0.8010.36-8](versions/153.0.8010.36-8.json). It reuses revision 7's program and updates the browser launcher. See the [patch notes](patches/README.md) for patches, pinned inputs and build steps. Keep the official 153.0.8010.36-1 lock as the base for source packaging, without a stock browser card in the current client.

Use native Wayland, ANGLE/GLES and the explicitly accepted `--no-sandbox`. The current UID lacks usable user/PID namespaces. Browser sandboxing is off; Android UID/SELinux isolation remains. Do not describe this as full browser isolation or claim browser GPU compositing by faking DRM/GBM or driver enumeration.

The shared Host Codec bridge provides real Android hardware decoding. The browser media layer handles protocol v2 consumption, backpressure, EOS, seek/generation and CPU VideoFrame output. Keep only the hardware decode consumer contract and necessary build fixes. Leave Skia/Viz/Blink drawing and the spatial window architecture unchanged. This recipe does not establish hardware encoding, generic VA-API/V4L2 devices, zero-copy, sustained 60 fps or Release acceptance.

Linux ARM64 source builds explicitly [select ALSA and disable Pulse](https://chromium.googlesource.com/chromium/src/+/main/media/media_options.gni). Do not rebuild published dual-backend packages. Their [AudioManager](https://chromium.googlesource.com/chromium/src/+/main/media/audio/linux/audio_manager_linux.cc) selects ALSA if Pulse connection fails. In both builds the default PCM plays through the PipeWire plugin. `rtc_use_pipewire` controls desktop capture, not audio output. Do not promise playback in third-party Electron packages built with Pulse only.
