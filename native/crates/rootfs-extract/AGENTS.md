# rootfs-extract

Stream the original rootfs tar.gz, component tar.zst files and final patch tar from a borrowed fd/reader. Never take ownership of the input fd. Return `ExtractStats`.

## Extraction invariants

- Reject absolute paths or `..` components in entry paths and hardlink targets with hard errors `ExtractError::UnsafePath` and `UnsafeLink`, respectively.
- Never extract below a symlink ancestor. Check each component with `symlink_metadata`; create real directories only for missing intermediate components.
- Symlink targets are data. Absolute paths and `..` are valid rootfs contents. Resolve them only at guest runtime, never during extraction.
- When a regular entry ends at an existing regular file or symlink, unlink and recreate it. Never truncate the old inode or follow links. This permits overlay upgrades of 0555 files without changing old hardlink aliases. Restore permissions from the new archive. Still reject a symlink as the last component of a directory entry.
- Every hardlink target component must already exist and be a non-symlink; the final component must be a regular file. Fall back to copying only when same-device `hard_link` fails. Restore tar mode on the copy, stripping setuid/setgid. Record copy failures in `problems`.
- Nonempty `problems` means installation failure. `RootfsManager.verify` treats it as fatal.
- Check cancellation every chunk. Strip setuid/setgid. Skip and count FIFOs and devices.

`tests/extract.rs` constructs malicious archives with `tar::Builder` and hand-built GNU headers. Malicious tars must take the hard-error path.
