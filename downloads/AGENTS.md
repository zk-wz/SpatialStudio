# Build download cache

Keep large build inputs and intermediates here so Linux fetch and build scripts can resume downloads and reuse local files.

- Manual downloads are welcome. Place the official package in the matching directory below and check its hash. No fetch script is required first; agents and local builds prefer existing files.
- Do not commit cache contents. Both the root and local `.gitignore` exclude them, except for `AGENTS.md` and `.gitignore` itself.
- Scripts must download large files into fixed `downloads/<name>/` directories, never the repository root or arbitrary locations on the system drive.
- Record SHA-256 for every download and keep final pins in `versions/manifest.json`. Source records do not impose new device-side digest requirements.
- Store derived files such as `.tar.zst` archives and intermediate JSON manifests here too. Scripts stage applicable assets under `SpatialStudio/app/*-asset/`; staging does not mean the APK embeds the rootfs or patch payloads.
- To regenerate deleted cache entries, rerun the corresponding fetch or build script.

## Producers and consumers

| Directory | Script or purpose |
|---|---|
| `archlinuxarm/` | `scripts/fetch-rootfs-linux.sh` for the Arch Linux ARM rootfs |
| `guest-base/` | `scripts/fetch-guest-base-linux.sh` for overlay intermediates |
| `mesa/` | `scripts/build-mesa-linux.sh` fetches the Mesa source tarball if missing |
| `mesa-artifacts/` | Output of `scripts/build-mesa-linux.sh` |
| `xkeyboard-config/` | `scripts/fetch-xkbdata-linux.sh` |
| `xkbcommon/` | `scripts/build-xkbcommon-linux.sh` |
| `tools/` | Project-local tool downloads for `scripts/bootstrap-linux.sh` |
| `appstream/` | Untracked store metadata. The guest-base overlay installs `archlinux-appstream-data` through pacman, not GUI applications. |

## Exclusions

Never store credentials, private keys, APK signing material or source intended for Git here. Use submodules and `upstream/patches/` for Git upstreams.
