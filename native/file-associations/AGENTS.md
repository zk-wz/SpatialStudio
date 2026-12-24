# Guest file association metadata

Use public GIO/GAppInfo APIs in the existing UID 1000 session to provide MIME, default association and installed entry metadata. Reuse the GAppInfoMonitor process cache. Do not handle host UI, app launch adaptation or package transactions. Never create windows or sessions.

The host creates a single abstract Unix connection. Both ends verify the real Android peer UID. Use a versioned, length-bounded protocol. Never send file contents or log private paths. Exit on disconnect. Write defaults through GIO and read them back. Never report false success or launch a shell command per request.
