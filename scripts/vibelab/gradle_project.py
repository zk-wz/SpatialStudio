"""生成独立 Android Release 工程；生产任务、签名和本机 SDK 配置不进入发布仓库。"""

import json
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Module:
    # namespace 为空表示 Java/Kotlin 库，:app 单独使用应用模板。
    namespace: str = ""
    projects: tuple[str, ...] = ()
    api_projects: tuple[str, ...] = ()
    libraries: tuple[str, ...] = ()
    compile_json: bool = False


SPATIAL = ("platform(libs.spatial.bom)", "libs.core", "libs.platform", "libs.foundation",
           "libs.design", "libs.sense", "libs.tracking")
COROUTINES = "libs.kotlinx.coroutines.core"
MODULES = {
    "app": Module(
        projects=("spatial-window-host", "diagnostics", "runtime-supervisor-api", "artifact-download",
                  "rootfs-manager", "runtime-supervisor", "compositor-host", "app-catalog", "package-manager",
                  "benchmark-kit", "media-bridge", "image-decoder", "codec-bridge"),
        libraries=('"com.microsoft.onnxruntime:onnxruntime-android:1.22.0"', "libs.androidx.core.ktx",
                   *SPATIAL, "libs.androidx.annotation", "libs.androidx.appcompat", COROUTINES),
    ),
    "artifact-download": Module(compile_json=True),
    "diagnostics": Module("diagnostics", ("runtime-supervisor-api",), libraries=(COROUTINES,)),
    "runtime-supervisor-api": Module(compile_json=True),
    "spatial-window-host": Module(
        "windowhost", ("diagnostics", "runtime-supervisor-api", "media-bridge"), ("file-manager", "translation"),
        (*SPATIAL, "libs.androidx.appcompat", COROUTINES, "libs.photoeditor", "libs.opencv"),
    ),
    "rootfs-manager": Module(
        "rootfs", ("runtime-supervisor-api", "artifact-download", "diagnostics"),
        libraries=('"commons-codec:commons-codec:1.11"', COROUTINES), compile_json=True,
    ),
    "runtime-supervisor": Module("supervisor", ("runtime-supervisor-api", "diagnostics", "rootfs-manager"),
                                 libraries=(COROUTINES,)),
    "compositor-host": Module("compositor", ("spatial-window-host", "runtime-supervisor-api", "diagnostics"),
                              libraries=(COROUTINES,)),
    "app-catalog": Module(projects=("runtime-supervisor-api",), compile_json=True,
                          libraries=(COROUTINES, "libs.stax.api", "libs.stax2.api", "libs.woodstox.core")),
    "package-manager": Module("pkgman", ("runtime-supervisor-api", "artifact-download", "diagnostics"),
                              libraries=(COROUTINES,)),
    "benchmark-kit": Module(),
    "media-bridge": Module("media", ("file-manager",)),
    "image-decoder": Module("image"),
    "codec-bridge": Module("codec"),
    "file-manager": Module("files"),
    "translation": Module("translation", libraries=(COROUTINES, "libs.mlkit.text.chinese")),
}


def _dependencies(name: str, module: Module) -> str:
    lines = [f'api(project(":{p}"))' for p in module.api_projects]
    lines.extend(f'implementation(project(":{p}"))' for p in module.projects)
    lines.extend(f'implementation({lib})' for lib in module.libraries)
    if name == "runtime-supervisor-api":
        lines.append(f"api({COROUTINES})")
    if module.compile_json:
        lines.append("compileOnly(libs.orgjson)")
    return "\n".join(f"    {line}" for line in lines)


def emit(root: Path, put: Callable[[str, bytes, str], None]) -> None:
    source = "scripts/vibelab/templates"
    versions = json.loads((root / "versions/manifest.json").read_text(encoding="utf-8"))["android"]

    def render(target: str, template: str, **values: str) -> None:
        path = f"{source}/{template}"
        text = (root / path).read_text(encoding="utf-8")
        for key, value in values.items():
            text = text.replace(f"@{key}@", value)
        put(target, text.encode(), path)

    includes = "\n".join(f'include(":{name}")' for name in MODULES)
    edges = []
    for name, module in MODULES.items():
        allowed = ", ".join(f'"{p}"' for p in module.projects + module.api_projects)
        edges.append(f'    "{name}" to setOf({allowed}),')
    render("settings.gradle.kts", "settings.gradle.kts", includes=includes)
    render("build.gradle.kts", "build.gradle.kts", boundaries="\n".join(edges))
    render("gradle.properties", "gradle.properties")
    render("app/proguard-rules.pro", "proguard-rules.pro")

    for name, module in MODULES.items():
        target = f"{name}/build.gradle.kts"
        deps = _dependencies(name, module)
        if name == "app":
            render(target, "application.gradle.kts", dependencies=deps,
                   versionCode=str(versions["versionCode"]), versionName=json.dumps(versions["versionName"]))
        elif module.namespace:
            window = name == "spatial-window-host"
            media = name == "media-bridge"
            render(target, "android-library.gradle.kts", namespace=module.namespace, dependencies=deps,
                   composePlugin="\n    alias(libs.plugins.kotlin.compose)" if window else "",
                   mediaFlag='\n        buildConfigField("boolean", "ENABLE_HOST_LIBMPV", "false")' if media else "",
                   features="\n    buildFeatures { buildConfig = true; compose = true }" if window else
                            "\n    buildFeatures { buildConfig = true }" if media else "")
        else:
            render(target, "jvm-library.gradle.kts", dependencies=deps)
