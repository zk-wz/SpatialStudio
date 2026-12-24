# Environment patch production and APK manifests

## Artifact policy

Do not sign distributed apps or verify their signatures. After download or cache reuse and before extraction, compare the whole app archive and each part with the SHA-256 values supplied by the service with the direct links. Stop on mismatch. Do not hash-check members or installed files. General and Wine patches still use APK-pinned digests. The rootfs, fonts, spatial scenes and built-in components have no digest requirement. Do not rebuild or re-upload legacy GitCode apps. Keep old signatures without verifying them. Preserve Android APK signing and all format, path, size, dependency and version checks.

## Separate entry points

Produce patches locally only on explicit invocation. APK download manifest assembly is independent. Production reads scripts and installation plans from `environment-patches/` and writes outputs to the corresponding `workspace/`. Never modify the host package database, require publication of intermediate inputs for others or demand byte-for-byte reproducibility.

- `contract.py` is the shared static recipe check. It enforces a one-to-one mapping between the full initialization stages or incremental operations and bilingual progress steps, plus offline and user-data preservation rules.
- Generate recipes from the shared templates with `../new-environment-patch.py`. For a full patch, derive source modes and each target's installation and protection steps from the manifest. `build-combined.py` checks the final payload and includes the shared protection script. Do not produce artifacts with unimplemented operations. Scripts own neither host sessions nor version commits.
- Include the artifact's `progress` declarations in the APK manifest. The device compares them with the actual verified metadata before execution. Never report `pending` coverage as passed. Debug builds may reference unverified patches. Android Release assembly must use `--require-verified-coverage` to check actual acceptance evidence for every supported starting version of a combined patch.

## Assembly and delivery

APK builds read `versions/environment-patches.json`, `versions/wine-patches.json` and each selected recipe's `artifact.json`. Validate date versions, supported paths, final direct links, byte counts, SHA-256 values, part continuity and coverage evidence to generate the download manifest. Reuse valid release manifests directly. Do not invoke patch production, download archives or package the rootfs or any patch payload into the APK. If a valid manifest is missing, identify the missing item and stop.

Each final artifact includes installation scripts or a fixed execution plan, `progress.json` and all runtime dependencies. Commit production methods, installation scope, licenses and post-install checks to Git. Commit final direct links with the recipe. Publish only finished patches or their parts to GitCode under [Artifact management](../../docs/guides/GITCODE.md).

The base rootfs is `20260815` with its original SHA-256 recorded in `versions/manifest.json`. For the rootfs, the APK carries only the China mirror download manifest. Never replace, rebuild or roll this base image forward when producing patches or updating the APK. See [Patch production and APK builds](../../docs/guides/PATCH-AND-APK-BUILD.md) for download scheduling, serial device execution and version rules.

`wine_manifest.py` only generates separate Wine download and progress manifests. It neither fetches nor installs payloads. Wine reuses the `local-script-v1` template and date comparison rules, with a `wine-` identity prefix. Do not automatically include Wine in the initial system manifest or download queue. Only the explicit production command creates release artifacts.
