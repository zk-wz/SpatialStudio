# WeChat vendor binary packaging

The [recipe](app.json) and [version lock](versions/4.1.13.26-2.json) use the official ARM64 Deb. The main program bundles Qt Wayland. Require native Wayland at launch. Never copy QQ's Electron arguments or disable protections.

For the command entry normally created by Deb maintainer hooks, the shared packaging tool generates a relative symlink using the pinned main program hash. Do not run maintainer hooks or modify the vendor payload. Keep the embedded browser as a hidden helper entry. Verify post-login audio/video, GPU and isolation capabilities separately.

The vendor's generic download URL changes over time. Prefer the original ARM64 Deb saved in the matching version's workspace for historical rebuilds. Retain package version and architecture checks. Use a new package version and working directory for each upstream update.
