# Remmina remote desktop client

- The [recipe](app.json) uses the official upstream-signed Remmina package. The selected version lock pins extra install targets. VNC releases include `libvncserver`; RDP releases also include FreeRDP. Do not use newer targets to build clients for old bundles.
- Supply only the remote desktop client. Do not start VNC/RDP servers, install other optional protocol plugins by default or read or log real connection credentials.
