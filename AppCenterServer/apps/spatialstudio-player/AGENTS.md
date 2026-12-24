# SpatialStudio Player recipe

This recipe describes the Host player included by default in the APK. Generate version, display and Host identity through client `builtinApps`. Exclude it from Linux download selection, pacman install/uninstall, shared desktop rules packages and service bundles. The client Host module handles video selection and playback. Do not invent an `Exec`. The client environment supplies standard Linux desktop/MIME entries and the real Guest-to-Host launch bridge without adding a Linux download or pacman identity.

Declare the default `video/` handler role in the client version manifest. Take over only the formats explicitly declared by the player desktop entry and accepted by the product: MP4, M4V, MKV, WebM and MOV. Default player status implies no other container support.
