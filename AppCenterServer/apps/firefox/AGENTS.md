# Firefox launch

Within the scope accepted by the user, the [recipe](app.json) disables internal content, RDD, Utility, Socket and GMP sandboxes only for Firefox and its children. Preserve Android host isolation. Do not inject preferences permitting audio decoding outside Utility. This configuration provides neither internal browser process isolation nor missing host namespace permissions. Verify usability of the specified version separately from GPU support, video decoding and the full security boundary.

Keep shared memory sealing and receive checks. Do not set `MOZ_SHM_NO_SEALS`. Use only real kernel capabilities and fail closed per the [patch notes](patches/README.md). SRT must continue delivering real client seccomp signals. Never globally suppress traps or fake kernel success to accommodate Firefox launch changes.

New packages include the shared default browser initialization hook. Fill only missing defaults and preserve valid user choices. Browser settings use upstream GIO to update standard associations for the same user. Do not continually force defaults after installation.

Playback uses cubeb's ALSA backend through the session default PCM to PipeWire. The 261125 initial patch's 157.0.1-5 repackages 157.0.1-4. The latter's actual `libxul.so` contains `cubeb_alsa.c`, `alsa_init` and `cubeb_snd_pcm_open`, not just Pulse support. A system `defaults/pref` file sets an unlocked `alsa` default for `media.cubeb.backend`. Do not modify user profiles, enterprise policy or decode sandbox settings. This is build and configuration evidence, not proof of audible device playback.
