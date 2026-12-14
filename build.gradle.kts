import org.gradle.api.artifacts.ProjectDependency

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val allowedModuleDeps: Map<String, Set<String>> = mapOf(
    "app" to setOf("spatial-window-host", "diagnostics", "runtime-supervisor-api", "artifact-download", "rootfs-manager", "runtime-supervisor", "compositor-host", "app-catalog", "package-manager", "benchmark-kit", "media-bridge", "image-decoder", "codec-bridge"),
    "artifact-download" to setOf(),
    "diagnostics" to setOf("runtime-supervisor-api"),
    "runtime-supervisor-api" to setOf(),
    "spatial-window-host" to setOf("diagnostics", "runtime-supervisor-api", "media-bridge", "file-manager", "translation"),
    "rootfs-manager" to setOf("runtime-supervisor-api", "artifact-download", "diagnostics"),
    "runtime-supervisor" to setOf("runtime-supervisor-api", "diagnostics", "rootfs-manager"),
    "compositor-host" to setOf("spatial-window-host", "runtime-supervisor-api", "diagnostics"),
    "app-catalog" to setOf("runtime-supervisor-api"),
    "package-manager" to setOf("runtime-supervisor-api", "artifact-download", "diagnostics"),
    "benchmark-kit" to setOf(),
    "media-bridge" to setOf("file-manager"),
    "image-decoder" to setOf(),
    "codec-bridge" to setOf(),
    "file-manager" to setOf(),
    "translation" to setOf(),
)

tasks.register("checkModuleBoundaries") {
    group = "verification"
    doLast {
        val violations = mutableListOf<String>()
        subprojects.forEach { sub ->
            val allowed = allowedModuleDeps.getValue(sub.name)
            sub.configurations.forEach { config ->
                config.dependencies.withType<ProjectDependency>().forEach { dep ->
                    if (dep.path != sub.path && dep.path.removePrefix(":") !in allowed) {
                        violations += "${sub.path} -> ${dep.path}"
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Module boundary violations:\n  " + violations.joinToString("\n  "))
        }
    }
}

tasks.register("check") {
    group = "verification"
    dependsOn("checkModuleBoundaries")
}
