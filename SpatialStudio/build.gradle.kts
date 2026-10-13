// Top-level build file where you can add configuration options common to all sub-projects/modules.
import org.gradle.api.artifacts.ProjectDependency
import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// The public bootstrap manifest owns the default development batch; explicit selections override it.
val appCenterSelection = providers.gradleProperty("appCenterSelection").orElse(
    providers.fileContents(layout.projectDirectory.file("../AppCenterServer/bootstrap/gitcode-app.json")).asText.map {
        (JsonSlurper().parseText(it) as Map<*, *>)["selection"] as String
    }
)
extra["appCenterSelection"] = appCenterSelection.get()

// Software builds are separate; APK builds consume only checked-in recipe metadata.
val generateAppCenterClient by tasks.registering(Exec::class) {
    val recipes = rootProject.file("../AppCenterServer/apps")
    val selection = appCenterSelection
    inputs.files(fileTree(recipes) { exclude("**/workspace/**", "**/__pycache__/**") })
    inputs.property("selection", selection)
    inputs.file(rootProject.file("../${selection.get()}"))
    outputs.dir(layout.buildDirectory.dir("generated/appcenter-client"))
    commandLine("python3", File(recipes, "tools/generate_client.py"),
        "--selection", selection.get(), "--output", "SpatialStudio/build/generated/appcenter-client")
    workingDir(rootProject.file(".."))
}

// Module boundary enforcement: compile-time dependency DAG allow-list.
// A project dependency that is not listed here fails the build. Direction:
//   :app -> :spatial-window-host, :diagnostics, :runtime-supervisor-api,
//           :rootfs-manager, :runtime-supervisor, :benchmark-kit, :media-bridge
//   :spatial-window-host -> :diagnostics, :runtime-supervisor-api, :media-bridge
//   :media-bridge -> (Android framework only)
//   :runtime-supervisor -> :runtime-supervisor-api, :diagnostics, :rootfs-manager
//   :rootfs-manager -> :runtime-supervisor-api, :diagnostics
//   :diagnostics -> :runtime-supervisor-api
//   :runtime-supervisor-api -> (none)
val allowedModuleDeps = mapOf(
    "app" to setOf("spatial-window-host", "diagnostics", "runtime-supervisor-api", "rootfs-manager", "runtime-supervisor", "compositor-host", "app-catalog", "package-manager", "benchmark-kit", "media-bridge", "image-decoder", "codec-bridge"),
    "spatial-window-host" to setOf("diagnostics", "runtime-supervisor-api", "media-bridge"),
    "runtime-supervisor" to setOf("runtime-supervisor-api", "diagnostics", "rootfs-manager"),
    "rootfs-manager" to setOf("runtime-supervisor-api", "diagnostics"),
    "diagnostics" to setOf("runtime-supervisor-api"),
    "runtime-supervisor-api" to emptySet(),
    "compositor-host" to setOf("spatial-window-host", "runtime-supervisor-api", "diagnostics"),
    "app-catalog" to setOf("runtime-supervisor-api"),
    "package-manager" to setOf("runtime-supervisor-api", "diagnostics"),
    "benchmark-kit" to emptySet(),
    "media-bridge" to emptySet(),
    "image-decoder" to emptySet(),
    "codec-bridge" to emptySet(),
)

tasks.register("checkModuleBoundaries") {
    group = "verification"
    description = "Fails if any module dependency is outside the allow-list DAG"
    doLast {
        val violations = mutableListOf<String>()
        subprojects.forEach { sub ->
            val allowed = allowedModuleDeps[sub.name]
                ?: throw GradleException("module ${sub.name} missing from the allow-list DAG")
            sub.configurations.forEach { config ->
                config.dependencies.forEach { dep ->
                    if (dep is ProjectDependency && dep.dependencyProject != sub && dep.dependencyProject.name !in allowed) {
                        violations += "${sub.path} -> ${dep.path}"
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Module boundary violations:\n  " + violations.joinToString("\n  ")
            )
        }
    }
}

tasks.register("check") {
    group = "verification"
    dependsOn("checkModuleBoundaries")
}
