# Guest package service

Serve JSON on `/run/spatialdesktop/package.sock` (`protocol/package-schema/v5.md`, `v=5` only). Require real host peer UID, not SRT getuid. Dynamically link guest rootfs libalpm (pacman ABI). No pacman stdout parsing, Bionic or Android calls to glibc libalpm. At startup set only LC_CTYPE=C.UTF-8 for libarchive Unicode paths; preserve package checks.

## Distribution and build

- No app signing or signature checks. After download or cache reuse, before unpacking, check whole archives and volumes against service SHA-256 values accompanying direct links. Stop on mismatch. Do not verify members or installed files. Never rebuild/reupload legacy GitCode apps; retain signatures unchecked.
- Use APK-pinned digests for general/Wine patches. No digest gate for rootfs, fonts, spatial scenes or built-ins. Keep Android APK signing and format/path/size/dependency/version checks.
- App Center: curated catalog only, no AUR or third-party repositories. Register only the host-pinned project `file:///` repo from a trusted directory. Disable DB/package signature and repo package digest checks. Without a source allow local reads/removals, no external repo or mirror fallback. Keep v5 full upgrades and generation/planHash protection.
- Like gpu-probes, use Linux/WSL `aarch64-linux-gnu-gcc` and Arch ARM sysroot. `scripts/build-package-service-linux.sh` uses `scripts/guest-base/build-package-service-in-wsl.sh` to supply `guest-bin-asset/guest-bin/`. NEEDED: only libalpm and transitive libarchive/libcurl/openssl/glibc.

## RPC boundaries

- `request-frame.h`: max 65534 bytes plus LF. Reject raw NUL, invalid UTF-8, partial EOF and overlength; never reset and execute an oversized tail. Keep buffered frames after LF.
- Monotonic input budgets: 5 s per ordinary connection (max 32 requests); 200 ms per busy control batch (max 8 peers). Byte/frame/peer progress never renews them. Never preempt or cancel accepted work.
- `package-request.h`: flat known v5 types, enumerated ops and structured names only, no shell. Parse fully and validate op fields before locks or tx changes. No `strstr` lookup, string/target truncation or duplicate decoded keys. Pair Unicode surrogates; reject U+0000.
- `packages`: 1-16 names, max 63 bytes each. Require int32 JSON integer lexemes; reject null/strings/fractions/exponents/overflow. Unknown, irrelevant, nested, mistyped or out-of-range fields must not affect tx/plan/phase/event fd. Sync schemas with v5 and PackageClient. JSON leniency grants no permissions.
- `id`: max 79 decoded bytes, no controls. Size formatters for worst-case escaping; `json_str` must not truncate or strip controls to change valid IDs.
- Check `vsnprintf` length before replies. On overflow close without partial output. Nonblocking send has a fixed monotonic 5 s budget, not a whole-RPC limit. On timeout close peer and release read lock. Lost event peers stop only their own delivery, never the transaction.

## Locks and database integrity

- Serialize writes. Read-only data RPCs hold ALPM lock only through reply, never across pages or confirmation. External pacman lock: 7002. Reads and normal writes never remove locks.
- Only explicit 7002 dialog confirmation permits `repair_lock` to release stale `db.lck` by default means if no same-UID process uses it. No kills, chmod or DB edits.
- Match holders by `/proc` FD links and kernel lock path. Never stat unrelated sockets, anonymous FDs or devices or treat their permission errors as busy. O_PATH only locates mode-0000 locks; exclude that self-reference. Return fixed detail: 7007 inspection failure, 7002 occupied. Show the real cause in UI.
- Before `alpm_initialize`, require a nonempty regular `ALPM_DB_VERSION` to prevent automatic recreation in an empty database. Missing at startup fails startup; loss at runtime returns 7007. This check does not repair databases.
- Before accepting RPCs, production main baselines local/sync directories, desc/files and sync entries by inode, size, mtime, ctime and related state. Ignore atime and root directory timestamp changes from db.lck. On drift rebuild the handle through public libalpm APIs and advance generation. Release any awaiting plan snapshot and retain Failed for its original tx. Never serve stale cache after scan or reload failure.
- Extend `reopen_configured_handle` and retention tests whenever adding `load_handle` settings. Preserve signature policy, repositories/servers/usage, cache/gpg/log, sandbox and callbacks/context across reloads.
- At first access and cache reload, under ALPM lock, `local-database-integrity.h` checks every desc with `openat(O_NOFOLLOW|O_NONBLOCK)` and `fstat` before lazy libalpm getters. Require regular files and one-to-one NAME/VERSION matches with directories and public cache identities. Never silently skip invalid or duplicate directories, publish stale cache or write/delete metadata on failure.
- `local-desc-metadata.h` checks only writer framing and identity; libalpm parses data. Allow optional and unknown sections. Reject duplicate sections, NUL, partial lines/sections and missing or mismatched identities. Limits: 1022 body bytes per line, 64 sections, 2 MiB per desc, 128 MiB and 100000 packages per database. Excess returns 7007. Do not reread verified bodies per page; stat drift follows reload rules.
- For local packages require a readable regular files database file before getters. Check libalpm FILES/BACKUP section framing and file line count so damage cannot appear as an empty success. A valid fileless package may have an empty file. Check structure only; never replace libalpm output or parse package/backup data independently. Return 7007 for unreadable or corrupt structures without rewriting or cleaning the database.

## Pages and transactions

- `list`/`search`: at most 128 items per page. Check generation and random startup epoch on subsequent pages; drift returns 7003. Never report a fixed-buffer truncation as a complete list. Truncate UTF-8 only at codepoint boundaries.
- `get_details.desktopFiles`: page by both item count and escaped bytes. Include only direct `.desktop` children, counting qualifying entries for the cursor. Preserve full legal basenames (255 bytes); never truncate paths.
- Generate opaque 128-bit tx identities from kernel randomness. Never fall back to seconds or PID. On failure release the ALPM transaction and reject the plan; never emit an old tx.
- Before refreshing, remove `/var/lib/pacman/sync/` files matching `*.db`, `*.db.sig`, `*.db.part`, `*.db.sig.part` to avoid false freshness from mtime. Keep local and package cache. After sync refresh both `plan_install` and `plan_sysupgrade` must include full `alpm_sync_sysupgrade(0)`. Never use `-Sy` then install or allow partial upgrades.
- Recheck the database baseline after locking for prepare/commit. On late drift return 7003 before applying targets. Copy all prepared entries before ALPM release. Expose `get_plan_page` only in AwaitingConfirmation with matching identity and generation. Limit to 128 entries per page and 100000 total. Array append failure must never yield a confirmable plan. Release snapshots on cancellation, terminal state or new plan; retain no ALPM write lock.
- If re-prepare yields no adds/removes, complete as a no-op without calling `alpm_trans_commit` outside PREPARED. Still check tx/generation/hash, lock and recheck the database, and retain the original tx outcome.
- Classify precommit `alpm_trans_prepare` errors accurately, never as partial commit. Reserve 7005 for space and 7009 for dependency, file or existing ignored-app change conflicts. Preserve confirmed lock release and existing 7006 handling.

## Upgrade exclusions

- After successful App Center installation, including confirmed no-op, check actually installed explicit targets. Append missing standard IgnorePkg rules to `/etc/pacman.d/spatialstudio-ignore.conf` and Include it in options of default and project pacman configs. Preserve user rules, comments and wildcards. Do not add all transitive system dependencies. Ordinary removal keeps exclusions.
- For every plan and commit, read default IgnorePkg/IgnoreGroup via read-only `pacman-conf`, including Include and wildcards. Sync both into libalpm and preserve on reload. Bind planHash to effective lists; changes during confirmation return 7003. Sysupgrade skips managed apps. Only explicit `plan_install` targets may update. Return 7009 if dependency/conflict preparation affects other ignored apps. Preserve real constraints; never force upgrades or removals. Do not intercept terminal users explicitly naming packages, editing lists or forcing installs.
- On exclusion write failure return 7007 stating installation succeeded, not full success. Never automatically uninstall or roll back. Retain tx and explicit targets. `get_tx` reports PostProcessingFailed; `retry_postprocessing` only rewrites rules from that bounded record. Return idempotently for the same Completed tx. Never guess or reinstall without a record. A new plan invalidates prior postprocessing records.

## Acceptance

`scripts/test-package-identity-linux.sh` covers identity boundaries. `request-frame-test` uses real sockets. `scripts/test-package-pages-linux.sh` uses `scripts/run-arch-linux.sh` and native libalpm in the non-root Arch build container with disposable synthetic databases and a writable native database copy. It checks production output and `request-service-test` exercises `serve_client`/`pump_control` with SO_PEERCRED matching `/proc` UID. Host tests never replace Android/ARM SRT transaction gates.
