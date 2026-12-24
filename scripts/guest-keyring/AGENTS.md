# Offline credential service provisioning

Pin the versions, URLs, hashes, original signatures and licenses of the official Arch Linux ARM `gnome-keyring` and GCR packages. Extract only the headless credential daemon and its private dependencies. Keep outputs in the build directory. Do not change the frozen base, system libraries or package database. Never put host keys or guest user data in assets or logs. `runtime-supervisor` owns session management, key management and initialization.
