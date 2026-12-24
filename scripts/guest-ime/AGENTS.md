# Chinese input method

Pin and prepare the Fcitx Pinyin sidecar for the ordinary guest UID. `packages.json` is the sole source for URLs, exact versions and hashes, original Arch Linux ARM (ALARM) signatures and licenses. `prepare.py` reuses the trusted signature verifier and packages only the required core, plugins, dictionaries and private Python bindings. It must not modify host or guest package databases.

`helper.py` uses the public D-Bus input context and `ClientSideInputPanel` protocols. It communicates with the host through the same-UID v1 interface with a 64 KiB frame limit. Never print keystrokes, composition text, candidates, committed text or surrounding text.

`spatial-window-host` owns window and caret positioning. `runtime-supervisor` owns SRT and process management. Do not start a second Linux session or a desktop here.
