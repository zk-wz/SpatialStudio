# Shared isolated decoding

This recipe maintains the shared Glycin isolation backend and byte-only Guest proxy. It requires a real host isolation service. Do not add GIMP-specific launch bypasses, replace bubblewrap or select `NotSandboxed`. Keep the upstream sandbox for other environments and unconfigured formats.

Maintain `gdk-pixbuf2` as a paired runtime dependency, including its security fixes. Check the actual Arch ARM package and the managed Glycin library together, even when the SONAME does not change. Follow the [release and exclusion criteria](patches/README.md#配套维护-gdk-pixbuf2).

New backends must specify supported formats, FD/sealing rules and timeouts. Admit them to distribution only after protection checks pass. Pin source using official archive and Crates.io checksums. Keep outputs in `workspace/` and never overwrite existing versions.
