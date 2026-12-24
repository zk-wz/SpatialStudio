# :media-bridge

## Responsibilities

Own compressed media playback on the Android host: the versioned control model, media discovery in the Linux home directory, the libmpv/FFmpeg/MediaCodec and framework `MediaPlayer` state machines, audio focus, and playback metrics. Validate libmpv in Debug. Release keeps the framework backend until the new engine passes its own on-device gate. Do not transfer results from the old engine. Deliver frames directly to the caller's Android `Surface`, never via Wayland or RGBA IPC.

## Ownership and lifecycle

- Do not register or operate a PICO `WindowContainer`. `:spatial-window-host` owns containers and Surface generations.
- Do not retain an Activity or a global static player. Explicitly `release()` each instance.
- A single session `HandlerThread` owns the native handle, event polling, file and font I/O, `MediaPlayer`, and teardown. The UI reads immutable snapshots only and never waits for native teardown. Do not add competing event threads.
- Issue Surface completion callbacks only after the producer stops. With mpv Android EGL, changing `wid` during playback cannot replace rebinding. Preserve session state when recreating the instance. Never switch backends silently.
- On Surface recovery, preserve position, pause state, volume, playback speed, quality, decode mode, audio track, and subtitle state.

## Controls and diagnostics

- Update the control model, automation, and media protocol and validation documentation together with `MediaBridgeProtocol.VERSION`.
- Expose only typed, versioned commands. Do not allow arbitrary mpv options or properties, scripts, plugins, networking, or shell access. Make initialization fallback observable. Never hide runtime failures by switching engines. Menus must reflect actual capabilities.
- Protocol v3 includes decode mode, audio offset, and subtitle toggling. Report capabilities by actual backend. Offer power-saving, standard, and high-quality rendering presets. Report requested decoding separately from actual `decodePath`.
- Debug diagnostics use typed `MediaBenchmarkDecode` to force hardware or software decoding with identical OpenGL output. Hardware mode forbids software fallback. Neither mode may switch engines during initialization. Diagnostic overrides do not change product defaults. Keep the mode across Surface recreation.
- `hwdec-current` identifies an API, not the actual hardware codec. Unknown counters, including frame and drop counts, use `-1`, never zero. Report VO and decoder drops separately. Texture updates, mpv drops, decoded frames, and final PICO presentation are distinct metrics.
- Read vendor `PersistableBundle` values for frames, drops, playing, and errors as `Number`. They can be `Int` or `Long`. A single typed getter can misreport valid values as `-1`.
- Log only stable media IDs, filenames, codecs, dimensions, and frame counts. Never log full media paths or content.

## Sources and browsing

- Never run a guest shell, parse `.desktop` files, or read the rootfs system tree. Scan the media library only under the caller-specified Linux home. Explicitly opened media and subtitles may also come from mounted shared storage. `MediaSourceAccess` checks both the allowed root and actual read access. Directory browsing must not follow symlinks out of bounds.
- Guest file associations and the original library entry point share `MediaSourceAccess`. Both engines must actually open read-only file descriptors. Derive shared storage roots from Android `StorageManager`/`Environment`. Directory existence grants no permissions. Network URIs and arbitrary host-private paths are unsupported.
- Use the selected file's source root for browsing, subtitles, and state save/restore. On failure, never copy the file into home or switch engines silently. Verify shared storage and home separately on hardware.
- `MediaFileBrowser` separates its navigation namespace from authorized roots. `/` lists only accessible source entries and their ancestors. Use the account's `guestHomePath` and corresponding `homeRoot` from `MediaSourceAccess`, never a fixed username. Support `/mnt/shared`, `/sdcard`, and system-mounted paths for shared storage. Use `:file-manager`'s `FileRepository` for bounded directory reads and reject symlinks. Navigating to an ancestor grants no access to the root filesystem or other private host directories. Always validate the final choice through `MediaSourceAccess`; do not restrict the next selection to the previously opened source root.
- Enable subtitles by default, preferring files with the same base name in the video's directory. Load external subtitles only via bounded file browsing and authorized relative paths without symlinks.

## Tests

Host unit tests cover media scan boundaries, extensions, stable IDs, and control protocol constants. On hardware, use `scripts/test-media-player-linux.sh` to verify hardware decoding, audio, controls, Surface recreation, and close.
