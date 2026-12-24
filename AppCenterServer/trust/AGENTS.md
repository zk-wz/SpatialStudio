# Legacy release public keys

Do not sign or verify signatures on app distributions. After download or cache reuse, compare each part and the whole archive against the SHA-256 values served with their direct links. Stop on mismatch before extraction. Do not check individual members or installed files. General and Wine patches retain APK-pinned digests. Rootfs, fonts, spatial scenes and built-ins have no digest gate. Do not rebuild or reupload old GitCode apps. Keep old signature files unchecked. Retain Android APK signing and format, path, size, dependency and version checks.

- Store only the legacy RSA-3072/SHA-256 catalog public key and repository OpenPGP public key here. Keep private keys in the project's persistent Git-ignored `.secrets` directory, never `tmp/`.
- The historical signature contract pinned verification keys in the APK and did not allow online key selection. Do not restore those keys to current generated APK assets or accept remotely selected keys. The client version manifest's `validation` field governs app review.
