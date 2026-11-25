#!/usr/bin/env python3
"""Compare native, PRoot and minimal ptrace calls in the actual Debug app UID."""
from __future__ import annotations

import json
import shlex
import subprocess
import time
import uuid
from pathlib import Path

from device_debug import provider_call, remove_remote, request_id, wait_result, write_json
from lib.device_common import Adb, PACKAGE, REPO_ROOT, RUNTIME_SERVICE


def main() -> None:
    output = REPO_ROOT / "tmp" / "proot-syscall-cost" / uuid.uuid4().hex
    output.mkdir(parents=True)
    binary = output / "guest-cost"
    builder = output / "build.sh"
    relative = binary.relative_to(REPO_ROOT).as_posix()
    builder.write_text(
        '#!/usr/bin/env bash\nset -euo pipefail\ncd "$REPO_DIR"\n'
        'aarch64-linux-gnu-gcc --sysroot="$REPO_DIR/tools/arch-arm-sysroot" '
        '-O2 -Wall -Wextra -Werror -static scripts/tests/proot-syscall-cost.c -o '
        + shlex.quote(relative) + "\n"
    )
    adb = None
    suffix = "spatial-syscall-cost-" + uuid.uuid4().hex
    _, guest_home, private_home = adb.guest_account()
    remote = private_home + "/.cache/" + suffix
    guest = guest_home + "/.cache/" + suffix
    staging = "/data/local/tmp/" + suffix
    try:
        with (output / "build.log").open("w") as log:
            subprocess.run(
                ["bash", "scripts/run-arch-linux.sh", str(builder.relative_to(REPO_ROOT))],
                cwd=REPO_ROOT, stdout=log, stderr=subprocess.STDOUT, check=True,
            )
        driver = output / "driver.py"
        driver.write_text(
            "import json,pathlib,subprocess\n"
            "base=pathlib.Path(__file__).parent\n"
            "p=subprocess.run([str(base/'guest-cost')],capture_output=True,timeout=30)\n"
            "status=pathlib.Path('/proc/self/status').read_text()\n"
            "uids=[int(v) for v in next(s for s in status.splitlines() if s.startswith('Uid:')).split()[1:]]\n"
            "r={'returncode':p.returncode,'kernelUids':uids,'stderrBytes':len(p.stderr)}\n"
            "if p.returncode==0:r['benchmark']=json.loads(p.stdout)\n"
            "(base/'result.json').write_text(json.dumps(r))\n"
        )
        adb = Adb.connect()
        adb.start_app()
        adb.shell(f"run-as {PACKAGE} mkdir -p {remote}")
        for local, name in [(binary, "guest-cost"), (driver, "driver.py")]:
            adb.command(["push", str(local), staging])
            adb.shell(f"run-as {PACKAGE} cp {staging} {remote}/{name}")
            adb.shell(f"rm {staging}")
        adb.shell(f"run-as {PACKAGE} chmod 700 {remote}/guest-cost")
        adb.start_service(RUNTIME_SERVICE, PACKAGE + ".action.service.START_RUNTIME")
        adb.start_service(RUNTIME_SERVICE, PACKAGE + ".action.service.LAUNCH_ARGV",
                          ["--esa", "argv", f"/usr/bin/python3,{guest}/driver.py"])
        deadline = time.monotonic() + 40
        while time.monotonic() < deadline:
            raw = adb.shell(f"run-as {PACKAGE} cat {remote}/result.json", check=False)
            if raw.startswith("{"):
                proot = json.loads(raw)
                break
            time.sleep(0.3)
        else:
            raise RuntimeError("PRoot benchmark timed out; no automatic retry")
        write_json(output / "proot.json", proot)
        if proot["returncode"] != 0 or proot["stderrBytes"] != 0:
            raise RuntimeError("PRoot benchmark failed")
        samples = {}
        for method in ["syscall_cost", "syscall_cost_ptrace"]:
            rid = request_id(method)
            try:
                provider_call(adb, method, rid)
                result = wait_result(adb, rid, timeout=40)
                write_json(output / (method + ".json"), result)
                if result["result"] != "ok":
                    raise RuntimeError(f"{method} failed")
                samples[method] = result
            finally:
                remove_remote(adb, f"cache/device-debug/{rid}.json")
        native = samples["syscall_cost"]
        traced = samples["syscall_cost_ptrace"]
        guest_result = proot["benchmark"]
        control = traced["traceControl"]
        if native["uid"] != proot["kernelUids"][0] or control["uid"] != native["uid"]:
            raise RuntimeError("Real UID mismatch; timing comparison invalid")
        for key in ["selinux", "affinityValid", "affinity", "nice", "cpuGroup", "cpusetGroup"]:
            if not native[key] == guest_result[key] == control[key]:
                raise RuntimeError(f"{key} mismatch; timing comparison invalid")
        if not native["affinityValid"] or native["cpuGroup"] in {"unknown", "unreadable"} or native["cpusetGroup"] in {"unknown", "unreadable"}:
            raise RuntimeError("Scheduling context unavailable; timing comparison invalid")
        if not native["selinux"] or traced["exitCode"] != 0:
            raise RuntimeError("Native control failed")
        rows = []
        for n, p, t in zip(native["cases"], guest_result["cases"], control["cases"], strict=True):
            for key in ["mode", "iterations", "successes", "directories", "errors"]:
                if not n[key] == p[key] == t[key]:
                    raise RuntimeError(f"Result mismatch: {key}; timing comparison invalid")
            rows.append({"mode": n["mode"], "iterations": n["iterations"],
                         "nativeSeconds": n["wallSeconds"], "prootSeconds": p["wallSeconds"],
                         "minimalPtraceSeconds": t["wallSeconds"],
                         "prootSwitches": p["voluntarySwitches"], "controlSwitches": t["voluntarySwitches"]})
        write_json(output / "comparison.json", {"contextsMatch": True, "cases": rows})
        print(json.dumps({"cases": rows, "evidence": str(output.relative_to(REPO_ROOT))}, ensure_ascii=False))
    finally:
        if adb:
            adb.shell(f"run-as {PACKAGE} rm -rf {remote}", check=False)
            adb.shell(f"rm -f {staging}", check=False)
        for name in ["guest-cost", "build.sh", "driver.py"]:
            (output / name).unlink(missing_ok=True)


if __name__ == "__main__":
    main()
