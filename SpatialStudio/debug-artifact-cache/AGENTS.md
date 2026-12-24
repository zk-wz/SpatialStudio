# Shared debug artifact cache

## Artifact policy

Application distribution neither signs nor verifies signatures. For complete application archives and their individual volumes, compare SHA-256 against the value the service supplies with the direct URL after download or cache reuse and before extraction. Stop on mismatch. Do not verify archive members or installed files. Common and Wine patches still use APK-pinned digests. Do not require digests for rootfs, fonts, spatial scenes, or built-in components. Do not rebuild or re-upload legacy GitCode applications. Keep their old signature files without verifying them. Preserve Android APK signing and all format, path, size, dependency, and version checks.

## Packaging and access

This independent Debug resource package has the fixed name `com.zkwz.spatialstudio.debugcache`. Its base contains no executable code, Activity, Service, or Provider. The public rootfs, environment patches, and spatial scenes each use a separate uncompressed asset split. Keep each APK within ZIP32 limits. The package runs no process, requests no storage permissions, uses no network, and does not operate the guest, manage user files, or install rootfs.

The main APK build generates only the small base for this package. The deployment entry point reads the fixed artifact manifest, packages the splits with the global Android build-tools, signs them with the same standard Debug certificate, checks archive sizes and SHA-256, APK signatures, and full digests, then installs them together. Never download inputs or use Release keys. Cache locally packaged splits in `downloads/debug-artifact-splits`.

The client explicitly queries the fixed package name and obtains its `AssetManager` through `PackageManager.getResourcesForApplication`. Read `archives/<SHA-256>.artifact` in the caller's own process and fully verify it before importing it into the caller's private cache. Never launch components, change system settings, grant permissions via ADB, or access private files across UIDs to read these assets. Clearing the app under test's data or uninstalling it leaves the separately installed resource package intact. Release must not consume these Debug resources.
