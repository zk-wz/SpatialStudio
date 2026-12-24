# Catalog and direct link service

Do not sign or verify signatures on app distributions. After download or cache reuse, compare each part and the whole archive against the SHA-256 values served with their direct links. Stop on mismatch before extraction. Do not check individual members or installed files. General and Wine patches retain APK-pinned digests. Rootfs, fonts, spatial scenes and built-ins have no digest gate. Do not rebuild or reupload old GitCode apps. Keep old signature files unchecked. Retain Android APK signing and format, path, size, dependency and version checks.

- Serve only `catalog`, `install` JSON indexed by `appId` and `version`, and `health`. Legacy signature files may be read but never gate access. Do not read packages or proxy downloads.
- Do not gate loading or distribution on catalog environment version, system version, runtime, freshness, review status, unknown fields or client version. Do not require all install response fields to match the catalog. The install response defines the actual download layout. Retain existing path boundaries, JSON parsing, HTTPS and length handling.
- Local `release_id` selects only the `testing` alias. Preserve historical fixed routes. Release count does not gate startup. Catalogs and files can be added while running. Client updates do not require rebuilding the service catalog or original app bundles in lockstep.
- Allow empty startup without a catalog or selected release. Report process health and device reachability separately. Never hold release private keys, launch apps or run package transactions on devices.
- New checks require user confirmation under the root rules. Keep existing checks outside the explicitly approved removal scope.
