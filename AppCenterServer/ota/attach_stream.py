"""Attach OTA SNI routing to the existing media ingress, preserving its options."""

import sys


def attach(source):
    previous = "    proxy_pass 127.0.0.1:19350;"
    replacement = "    ssl_preread on;\n    proxy_pass $spatialstudio_tls_target;"
    if replacement in source:
        return source
    if source.count(previous) != 1:
        raise ValueError("Cannot identify the existing 443 media route")
    return source.replace(previous, replacement, 1)


if __name__ == "__main__":
    sys.stdout.write(attach(sys.stdin.read()))
