# Obsidian distribution

Pin the official ARM64 `tar.gz` source and digest. Preserve its resource tree and map it to `usr/lib/obsidian` with the shared vendor package builder. Do not run install scripts.

The device lacks usable namespace and setuid sandboxes. The user accepted `--no-sandbox` for this recipe only. Never disable sandboxing globally. Keep the current release `unverified` pending administrator confirmation of login and full use.
