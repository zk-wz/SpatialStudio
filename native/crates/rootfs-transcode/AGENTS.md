# rootfs-transcode

Host build binary for streaming official Arch Linux ARM gzip archives to zstd level 19. Supply installation manifest data (rootfsVersion, entryCount, totalBytes, requiredElfs, requiredSymlinks and SHA-256) through the build pipeline.

- Consume only the official `os.archlinuxarm.org` source tar.gz. The script supplies the input path; this tool does not download content.
- Transcoding and manifest metrics must match `rootfs-extract` accounting for `wrote_bytes` (hardlinks contribute zero bytes).
- `scripts/fetch-rootfs-linux.sh` writes the tar.zst and manifest to `SpatialStudio/app/rootfs-asset/rootfs/` as Git-ignored generated artifacts.
- `tests/roundtrip.rs` checks the transcoding round trip and manifest entry and byte counts.
