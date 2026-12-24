# :rootfs-manager

## Scope and artifact policy

Own rootfs manifest checks, sequential install, cancellation, post-extraction setup, and patches. Layout: `RootfsPaths` only. Errors: 4001-4005, 4012. Publish `rootfs-state.json` via temp file and `ATOMIC_MOVE`. `:app` supplies the `NativeBridge` JNI extractor.

No long-running processes, guest execution, or `android.*`. Inject lambdas for pure JVM tests. `runtime-supervisor` coordinates package transactions via the fixed local installer.

No app signing or signature checks. After download or cache reuse, check full app archives and each volume against SHA-256 supplied with direct URLs. Stop before extraction on mismatch. Do not verify members or installed files. Common/Wine patches use APK-pinned digests. No digest gate for rootfs, fonts, spatial scenes, or built-ins. Never rebuild or re-upload legacy GitCode apps. Keep old signatures unchecked. Preserve Android APK signing and format, path, size, dependency, and version checks.

## Ownership and installation

- `RootfsManager` alone owns in-process tree access. Sessions and host provisioning hold the idempotently closeable `tryAcquireUse` lease throughout use. Install and startup recovery require exclusivity before snapshot or file changes. Shared leases allow writes; retain existing module locks.
- Leases cannot replace permissions, interprocess locks, package write locks, or stop/reinstall UX gates. The idempotent `ensureIdentityDefaults` helper and font changes require a lease or install exclusivity.
- Serialize installs with exclusive permit and `Mutex`. Busy tree, concurrent install, or stale `INSTALLING`: return 4012, never queue reinstallation.
- Nonempty extractor `problems` fail installation. Hard-link fallback copies are benign `degradedCopies`.
- After extraction and checks, delete the target, move staging into place, then record `READY`. Stop on failure. No backup or rollback. Replace rootfs only on explicit user reinstall, never persistent HOME.
- On startup after interrupted `INSTALLING`, clear unpublished staging and record `FAILED`. No automatic restore or overlay replay.
- JVM `FakeExtractor` tests: install failures, 4012 exclusion, no rollback or automatic recovery after interruption, snapshot updates, valid and invalid manifests.

## Accounts and fonts

Follow the [guest identity design](../../docs/design/platform/GUEST-IDENTITY.md). First install takes a one-time salted password hash, creates the unique custom UID 1000 account, sets the initial root password, and initializes device groups and persistent `/home`. On session start, `ensureIdentityDefaults` reads `/etc/passwd` for UID 1000 alone and uses its actual HOME. Reject links and malformed entries. Never rewrite accounts or passwords. Keep PAM sha512, su links, fonts, and existing Chromium/GIMP/foot/mpv and other app defaults. Respect user overrides.

Run `ensureFontEnvironment` before `READY` and each session. `SharedFontProvisioner` checks and atomically installs APK-pinned Noto Color Emoji, Noto Sans CJK SC, and Noto Sans Symbols 2 under `usr/local/share/fonts/spatialstudio/` without reinstalling rootfs. Bundle individual licenses. Reject redirected links. No digest checks or changes to package or user fonts or standard fallback. Download at build time; initialize offline. Failure blocks install or session success.

`FontconfigDefaults` repairs missed offline rule hooks once. From upstream `usr/share/fontconfig/conf.default`, create only missing guest-absolute links. Preserve existing settings. Fail on source/directory redirection or missing rules. Atomically record `etc/fonts/.spatialstudio-defaults-v1`. Never restore rules users later remove. Leave updates to package hooks. Keep the frozen legacy base and hash intact; no app-specific rules.

## Application provisioning

- The product guest-base overlay carries no sync database. Clear old sync databases after extraction. Never replay the overlay or modify package databases at startup.
- `InitialApplications` verifies and stages only the APK-pinned local repository and signed sync database. Copy by actual length; reject redirection. No remote mirrors, payload extraction, ordinary sync database publication, or ALPM installed-record edits. Mark each initial selection revision complete only after real transactions and desktop checks pass. Never auto-reinstall after user removal.
- After managed installation, `verifyTarget` checks the actual desktop entry for `runtime-supervisor` between install and upgrade-exclusion steps. Never write exclusions here or mark the group complete early. In full environment bundles the guest must write and verify each target's protection before proceeding.
- Before `READY` and each existing session, `HostApplications` supplies APK-owned host desktop entries, matching MIME cache, and the real `spatial-host-open` to `guest-init` route. Use separate XDG data, not user `mimeapps.list` or pacman app directories. Reject redirection and unknown same-name programs. Skip identical files. Launch protocol and file grants belong to `runtime-supervisor`, `app`, and `media-bridge`.
- `DesktopIntegration` matches APK-pinned desktop environment and default handler declarations to actual ALPM identity and exact version. Generate standard desktop overrides and target environment launchers in the existing managed XDG directory; merge MIME caches. Keep original desktop files, all Actions and file placeholders. Pass assignments only as separate launcher argv entries: quoted inline env arguments diverge between generic xdg-utils and GIO. No source-app exceptions or broader protection downgrades.
- Fill only gaps in `/etc/xdg/mimeapps.list`. Sole migration: replace an exact Thunar directory default with the built-in file manager only under our management marker. Reject malformed input. HOME wins. MIME declarations do not prove full decoding. On app or declaration removal, delete only our overrides and launchers.
- At install and session/app preparation, `TerminalDefaults` registers built-in foot's Xfce helper. Fill only missing terminal preferences, including HOME even if foot is the system default: exo 4.20 without settings reads only HOME. Keep explicit user/system choices, other preferred apps, and custom helpers. Reject config/directory redirection. No full desktop or second SRT session.
- App Center supports only normal uninstall via the fixed package service. No app data clearing, reset, or extra HOME deletion. Keep this cleanup out of recipes, generated config, product UI, and Debug actions.

## GIMP defaults

Run `ensureApplicationDefaults` under lease at session start and post-install GUI setup. First-run defaults belong here, not in window model name/size exceptions. Only atomically edit stock GIMP 3.2.6 system files matching their digests. Preserve system customizations and personal overrides.

- System `sessionrc`: first single-window size 1720x976 for new profiles without personal `sessionrc`. Reinstall preserves HOME and does not prove a reset. On request, fix only the existing size and verify in use.
- System `gimprc`: upstream `(dock-window-hint keep-above)` lets the dialog factory declare known parents before display, including floating tools. Normal creation no longer relies on GTK parentless-dialog focus compensation. Keep binaries and protections. The shared platform handles real protocol events and late relationships, never guessing parents by app name.

## Fixed image and updates

Rootfs stays at `20260815`. Original SHA-256 in `versions/manifest.json` records provenance only. The APK carries fixed direct mirror URLs in China, not the archive. Check state first. Reuse valid installs without download or extraction. If absent, try mirrors in order via the injected downloader. Check full length before staged extraction and atomic publication. Never auto-overwrite failed or interrupted installs. APK upgrades and patches never rebuild the base.

Prefetch patches only after rootfs transfer and checks, alongside local extraction and copying. Install only complete, verified patches. Show actual download progress if waiting. Readiness requires the entire selected chain. Invalid version files block updates. Download resume is not install replay. See [patch preparation and APK builds](../../docs/guides/PATCH-AND-APK-BUILD.md).

Anchor bounded `NOFOLLOW_LINKS` reads of the version file and host records at the canonical trusted app root. Reject redirection at every guest path component, not system-managed aliases above the app directory. Give fixed rejection reasons. Never backfill or update missing, malformed, unknown, inconsistent, or interrupted state. Reread the new baseline immediately. Only the matching source/target transaction owner may commit. Initialization requires the APK target version.

`EnvironmentLedger` interprets and atomically replaces only the requested `EnvironmentCapability` line (third for common, `wine=` for Wine). Preserve all other bytes. Separate host and pending records by chain; share a commit file lock. On first confirmation Wine may append its uninstalled baseline to a legacy three-line file. This does not install Wine. Reject invalid records without rebuild or replay.
