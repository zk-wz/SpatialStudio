"""Read-only, shell-gated current Debug window metadata (no JSONL title parsing)."""
import json
import shlex
import time
import uuid
from .device_common import PACKAGE, DeviceError


def debug_request(adb, method, window_id="", timeout=15, *, package=PACKAGE, extras=()):
    request = "window-gate-" + uuid.uuid4().hex
    path = "cache/device-debug/" + request + ".json"
    args = ["content", "call", "--uri", "content://" + package + ".device-debug",
            "--method", method, "--extra", "request_id:s:" + request]
    if window_id:
        args += ["--extra", "window_id:s:" + window_id]
    for key, kind, value in extras:
        args += ["--extra", f"{key}:{kind}:{value}"]
    output = adb.shell(shlex.join(args))
    if "accepted=true" not in output:
        raise DeviceError("Debug window request was rejected")
    try:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            raw = adb.shell(shlex.join(["run-as", package, "cat", path]), check=False)
            try:
                result = json.loads(raw)
                if result.get("requestId") == request:
                    return result
            except json.JSONDecodeError:
                pass
            time.sleep(0.1)
        raise DeviceError("Debug window request timed out")
    finally:
        adb.shell(shlex.join(["run-as", package, "rm", path]), check=False)


def debug_windows(adb, *, package=PACKAGE):
    result = debug_request(adb, "list-windows", package=package)
    if result.get("result") != "ok":
        raise DeviceError("Cannot read current Debug windows")
    return result["windows"]
