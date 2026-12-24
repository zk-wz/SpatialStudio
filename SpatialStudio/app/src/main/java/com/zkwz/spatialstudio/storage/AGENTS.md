# Local file access

- Inject the Application-scoped FileAccessController through AppGraph. System Environment permission is the sole authority. Never persist a preference that claims access was granted.
- Show the [first-use permission prompt](../../../../../../../../../docs/design/platform/GUEST-IDENTITY.md#%E9%A6%96%E6%AC%A1%E4%BD%BF%E7%94%A8) on the home page after initialization. On confirmation, open the same Android permission page as the settings entry. Recheck actual access when the Activity resumes. Users can install and use the private Linux environment without granting access.
- This directory owns only permission handling and feedback. `runtime-supervisor` provides SRT's `/mnt/android` and `/mnt/shared`. All guests share the real APK UID. Mappings do not elevate DAC or SELinux permissions.
- Never scan, log or copy user files. Fail explicitly if there is no permission Activity. Do not silently grant access via adb or root.
- JVM coverage addresses permission changes and failures to open settings. Paths, operations and revocation under the real product UID require a Debug build on physical hardware. Release and headset acceptance belong to the user.
- File access does not enable a public cache. Read complete legacy resources only when needed and already authorized. Downloads and cleanup always use the [private resource cache](../resourcecache/AGENTS.md).
