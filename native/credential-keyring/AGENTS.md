# Guest credential keyring

Use the pinned GNOME credential service and public libsecret APIs over the existing shared D-Bus in SRT. Receive the host's random key over a bounded, versioned Unix connection with matching real UID. Keep secrets only in memory and encrypted sessions, never in argv, environment, logs or temporary files. Never disable keyring encryption, replace the existing credential service or delete the old keyring.

While the old default keyring is locked, preserve existing behavior. Copy and verify credentials only after normal unlock. Switch the default only after success and retain the original data. `runtime-supervisor` owns Android Keystore and initialization sequencing.
