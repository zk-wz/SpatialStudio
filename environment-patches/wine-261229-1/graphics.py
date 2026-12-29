import json
from pathlib import Path
import shutil

from inputs import HERE, WORK, RUNTIME, run


_DLLS = {
    "dxvk": ("d3d8", "d3d9", "d3d10core", "d3d11", "dxgi"),
    "vkd3d-proton": ("d3d12", "d3d12core"),
}


def _cross_file(arch: str, project: str) -> Path:
    target = f"{arch}-w64-mingw32"
    if arch == "arm64ec":
        cpu = "aarch64"
        flags = ["-march=armv8.2-a", "-mtune=cortex-x3", "-marm64x"]
        link_flags = ["-marm64x"]
    else:
        cpu = "x86"
        flags = ["-mstackrealign", "-march=nocona", "-mtune=core-avx2", "-mfpmath=sse"]
        link_flags = []

    flags += [
        "-O2", "-fwrapv", "-fno-strict-aliasing", "-ffunction-sections",
        "-fdata-sections", "-fno-omit-frame-pointer", f"-ffile-prefix-map={WORK}=.",
    ]
    # libc++ does not expose these headers transitively like libstdc++.
    headers = ("new", "algorithm") if project == "dxvk" else ("new", "algorithm", "exception")
    cpp_flags = flags + [arg for header in headers for arg in ("-include", header)]
    cross = WORK / f"graphics-{project}-{arch}.ini"
    cross.write_text(f"""[binaries]
c = '{target}-clang'
cpp = '{target}-clang++'
ar = '{target}-ar'
strip = '{target}-strip'
windres = '{target}-windres'
widl = '{target}-widl'

[properties]
needs_exe_wrapper = true

[host_machine]
system = 'windows'
cpu_family = '{cpu}'
cpu = '{cpu}'
endian = 'little'

[built-in options]
c_args = {flags}
cpp_args = {cpp_flags}
c_link_args = {link_flags}
cpp_link_args = {link_flags}
""", encoding="utf-8")
    return cross


def _stamp_versions(sources: dict) -> None:
    # Archive builds must not pick up git describe from the enclosing repository.
    for project, templates in (
        ("dxvk", ("version.h.in",)),
        ("vkd3d-proton", ("vkd3d_build.h.in", "vkd3d_version.h.in")),
    ):
        revision = sources[project][1][:15]
        for template in templates:
            path = WORK / "src" / project / template
            text = path.read_text(encoding="utf-8")
            if "@VCS_TAG@" in text:
                path.write_text(text.replace("@VCS_TAG@", revision), encoding="utf-8")


def _install_licenses(sources: dict) -> None:
    for root in (*sources, "dxvk/include/openvr"):
        dest = RUNTIME / "licenses" / root
        dest.mkdir(parents=True, exist_ok=True)
        for notice in (WORK / "src" / root).iterdir():
            if notice.name == "LICENSES":
                shutil.copytree(notice, dest / notice.name, dirs_exist_ok=True)
            elif notice.name.startswith(("LICENSE", "COPYING", "NOTICE", "AUTHORS")):
                shutil.copy2(notice, dest)


def build(jobs: int) -> None:
    sources = json.loads((HERE / "graphics.json").read_text(encoding="utf-8"))
    _stamp_versions(sources)
    for arch, bindir in (("arm64ec", "x64"), ("i686", "x32")):
        for project, dlls in _DLLS.items():
            cross = _cross_file(arch, project)
            out = WORK / f"build-{project}-{arch}"
            run(
                "meson", "setup", "--reconfigure", out, WORK / "src" / project,
                "--cross-file", cross, "--wrap-mode", "nodownload",
                "--force-fallback-for=libdisplay-info,dxbc-spirv",
                "--buildtype", "plain", "-Db_ndebug=true", "--strip",
                "--prefix", RUNTIME / project, "--bindir", bindir,
            )
            run("meson", "compile", "-C", out, "-j", str(jobs), *dlls)
            # Import libraries are tagged devel; only install the stripped DLLs.
            run("meson", "install", "-C", out, "--no-rebuild", "--tags", "runtime", "--skip-subprojects")
    _install_licenses(sources)
