# Environment patch maintenance and publication

## Artifact policy

Do not sign distributed apps or verify their signatures. After download or cache reuse and before extraction, compare the complete app archive and each part with the SHA-256 values the service supplies alongside the direct links. Stop on mismatch. Do not verify individual members or installed files against hashes. Check general and Wine patches against APK-pinned digests. Do not require digest matches for the rootfs, fonts, spatial scenes or built-in components. Do not rebuild or re-upload legacy GitCode apps. Keep their old signature files without verifying them. Preserve Android APK signing and all format, path, size, dependency and version checks.

## Recipes

This directory owns production methods, installation plans, progress declarations, final release manifests and coverage evidence. See [Patch production and APK builds](../docs/guides/PATCH-AND-APK-BUILD.md) for the full contract.

- General directory names, patch IDs and target environment versions use `YYMMDD` or `YYMMDD-N`. Select them in `versions/environment-patches.json`.
- Wine directories and patch IDs use `wine-YYMMDD[-N]`, but version fields remain date versions. Select them separately in `versions/wine-patches.json`. Never install Wine during initial setup. Use its separate path only when the user explicitly confirms the optional capability.
- Both tracks have a single baseline, `260815`. Declare supported upgrade sources separately. Before publication, maintain just one current full recipe per track. Keep production inputs in that recipe's own `workspace/`, independent of old patch directories.
- Create new patches with `scripts/new-environment-patch.py`, selecting `templates/local-script-v1` or `templates/offline-initialization`, then implement the operations and post-install checks. Both executors use `scripts/initial-software/contract.py` for metadata, offline and retention rules, and step mapping. Production and APK assembly must not implement separate, looser checks.
- A full patch must declare an execution mode for every supported source. For each initial target, install and verify it, write its upgrade exclusions, then independently read them back and verify them before moving on. Do not defer the list until all apps finish. On an existing full environment, protect only packages actually installed.
- The shared APK executor owns session reuse, maintenance admission, stage logs and per-patch version commits. Patch scripts must not start a second Linux session or write versions themselves. Verify behavior independently; passing template checks is not runtime evidence.

## Production and publication

Produce each patch locally. Keep downloads, sources, compiler caches and finished artifacts in the ignored `workspace/`. Check production scripts, operating instructions, change scope, licenses and installation checks into Git for maintainers. Other developers need not rebuild patches or reproduce identical bytes. Do not publish intermediate components, sysroots, package snapshots or other static inputs for reconstruction, or retain GitCode direct links to them.

Publish only final patch artifacts or their parts from this directory to GitCode. Commit each recipe's `artifact.json` with immutable public HTTPS direct links, sizes and SHA-256 values for the whole artifact and every part. The project also permits the pinned original rootfs as the final fallback image. Follow [Artifact management](../docs/guides/GITCODE.md) for publishing, splitting, anonymous verification and cleanup. Maintain production methods separately from release records.

To replace an uploaded artifact, assign a new identity and verify the public download before switching manifests and removing the superseded local recipe. Do not delete old remote artifacts.

## APK and device behavior

APK builds read only the selected patch metadata and release manifests. Embed complete direct links as supplied. Do not run `build.sh`, download or repack patches, or require local production inputs. If a manifest is missing or incomplete, name the patch and stop until the maintainer explicitly produces and publishes it. Never bundle the rootfs, patch archives or patch payloads in the APK.

The device selects patches by the actual environment version and installs them serially after full download and verification. Each artifact supplies its scripts, components, packages and all dependencies. Execution uses verified local content only. Do not download patches during the first rootfs download. Downloads may overlap rootfs extraction or installation of the previous patch, but guest writes must never run concurrently. Distinguish download, verification, assembly and installation in progress reports.

Commit each environment version only after all post-install checks for that patch pass. On failure, stop and preserve the last successful version, user `HOME`, configuration and unmanaged content. Never roll back, downgrade or compensate automatically. Follow the patch guide for version-file conditions that preclude updates and for accepting full patches that cover multiple starting versions. Runtime verification requires [current-session authorization](../AGENTS.md#testing-and-installation).

Both tracks share final artifact verification, a cache, a single transfer queue, one Spatial Runtime (SRT) session and one serial local executor. Read and replace only the relevant version line: line three for the general environment and `wine=` for Wine. Preserve every other line. Keep separate host continuity records and `pending` transactions. Create the uninstalled Wine baseline only on first explicit confirmation, when both the Wine line and host record are absent. Never reconstruct a previously established line or record if it is missing or invalid.
