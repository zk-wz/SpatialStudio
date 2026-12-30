# Chinese input method

Pin and prepare the Fcitx Pinyin sidecar for the ordinary guest UID. `packages.json` records the upstream versions, URLs, package hashes, Arch Linux ARM signatures and licenses. `prepare.py` selects only the engine, plugins, dictionaries and their licenses for new components. Leave published component archives intact. Do not change host or Guest package databases.

The Rust [spatial-ime-helper](../../native/crates/guest-ime) owns the public D-Bus input context and `ClientSideInputPanel` protocols. The APK supplies this executable separately from the frozen component. Its default mode talks to Fcitx on a private bus; `--qt` serves the GUI bus without starting an engine. Both use the same-UID v1 interface with a 64 KiB frame limit. Never print keystrokes, composition text, candidates, committed text or surrounding text.

`spatial-window-host` owns window and caret positioning. `runtime-supervisor` owns SRT and process management. Do not start a second Linux session or a desktop here.
