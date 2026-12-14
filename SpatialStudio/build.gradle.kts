// Top-level build file where you can add configuration options common to all sub-projects/modules.
import org.gradle.api.artifacts.ProjectDependency
import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Use the installed global Build Tools rather than letting AGP provision its
// historical default alongside a newer complete installation.
val localSdkProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val selectedSdkHome = providers.environmentVariable("ANDROID_HOME").orNull
    ?: providers.environmentVariable("ANDROID_SDK_ROOT").orNull
    ?: localSdkProperties.getProperty("sdk.dir")
    ?: throw GradleException("Android SDK not selected; run scripts/bootstrap-linux.sh")
val selectedBuildTools = File(selectedSdkHome, "build-tools").listFiles()
    ?.filter { it.name.matches(Regex("\\d+\\.\\d+\\.\\d+")) && it.resolve("aapt2").isFile }
    ?.maxWithOrNull(compareBy<File> { it.name.substringBefore('.').toInt() }
        .thenBy { it.name.split('.')[1].toInt() }
        .thenBy { it.name.substringAfterLast('.').toInt() })
    ?.name
    ?: throw GradleException("No complete Build Tools installation in $selectedSdkHome")
val selectedNdkHome = file(
    providers.environmentVariable("ANDROID_NDK_HOME").orNull
        ?: localSdkProperties.getProperty("spatial.ndk.path")
        ?: throw GradleException("Android NDK not selected; run scripts/bootstrap-linux.sh"),
).canonicalFile
val selectedNdkVersion = Properties().apply {
    selectedNdkHome.resolve("source.properties").inputStream().use { load(it) }
}.getProperty("Pkg.Revision")
extra["selectedNdkHome"] = selectedNdkHome
subprojects {
    for (plugin in listOf("com.android.application", "com.android.library")) {
        plugins.withId(plugin) {
            extensions.configure<com.android.build.gradle.BaseExtension> {
                buildToolsVersion = selectedBuildTools
                ndkPath = selectedNdkHome.absolutePath
                ndkVersion = selectedNdkVersion
            }
        }
    }
}

// APK builds prepare their own installed base; no developer-local snapshots.
val desktopDefaults = providers.fileContents(layout.projectDirectory.file("../AppCenterServer/apps/defaults.json")).asText.map {
    (JsonSlurper().parseText(it) as Map<*, *>).also { value ->
        require(value["schemaVersion"] == 1)
    }
}
val appCenterSelection = providers.gradleProperty("appCenterSelection").orElse(desktopDefaults.map { it["selection"] as String })
extra["appCenterSelection"] = appCenterSelection.get()

// Software builds are separate; APK builds consume only checked-in recipe metadata.
val generateAppCenterClient by tasks.registering(Exec::class) {
    val recipes = rootProject.file("../AppCenterServer/apps")
    val selection = appCenterSelection
    inputs.files(fileTree(recipes) { exclude("**/workspace/**", "**/__pycache__/**") })
    inputs.property("selection", selection)
    inputs.file(rootProject.file("../${selection.get()}"))
    inputs.file(rootProject.file("../AppCenterServer/bootstrap/gitcode-app.json"))
    outputs.dir(layout.buildDirectory.dir("generated/appcenter-client"))
    commandLine("python3", File(recipes, "tools/generate_client.py"),
        "--selection", selection.get(), "--output", "SpatialStudio/build/generated/appcenter-client")
    workingDir(rootProject.file(".."))
}

// Produce Release inputs in a clean Linux checkout, without assembling or signing a local APK.
tasks.register("prepareVibeLabRelease") {
    group = "build"
    dependsOn(generateAppCenterClient, "checkModuleBoundaries", ":app:preBuild", ":app:preReleaseBuild",
        ":app:verifyReleaseEnvironmentCoverage", ":app:verifyNativeJniExports",
        ":codec-bridge:preBuild", ":runtime-supervisor:preBuild")
}

// Module boundary enforcement: compile-time dependency DAG allow-list.
// A project dependency that is not listed here fails the build. Direction:
//   :app -> :spatial-window-host, :diagnostics, :runtime-supervisor-api,
//           :rootfs-manager, :runtime-supervisor, :benchmark-kit, :media-bridge
//   :spatial-window-host -> :diagnostics, :runtime-supervisor-api, :media-bridge, :file-manager, :translation
//   :media-bridge -> :file-manager
//   :file-manager, :translation -> (no project dependencies)
//   :runtime-supervisor -> :runtime-supervisor-api, :diagnostics, :rootfs-manager
//   :rootfs-manager -> :runtime-supervisor-api, :diagnostics
//   :diagnostics -> :runtime-supervisor-api
//   :runtime-supervisor-api -> (none)
val allowedModuleDeps = mapOf(
    "artifact-download" to emptySet(),
    "debug-artifact-cache" to emptySet(),
    "runtime-lab" to setOf("compositor-host", "image-decoder"),
    "app" to setOf("artifact-download", "spatial-window-host", "diagnostics", "runtime-supervisor-api", "rootfs-manager", "runtime-supervisor", "compositor-host", "app-catalog", "package-manager", "benchmark-kit", "media-bridge", "image-decoder", "codec-bridge"),
    "spatial-window-host" to setOf("diagnostics", "runtime-supervisor-api", "media-bridge", "file-manager", "translation"),
    "runtime-supervisor" to setOf("runtime-supervisor-api", "diagnostics", "rootfs-manager"),
    "rootfs-manager" to setOf("runtime-supervisor-api", "diagnostics", "artifact-download"),
    "diagnostics" to setOf("runtime-supervisor-api"),
    "runtime-supervisor-api" to emptySet(),
    "compositor-host" to setOf("spatial-window-host", "runtime-supervisor-api", "diagnostics"),
    "app-catalog" to setOf("runtime-supervisor-api"),
    "package-manager" to setOf("runtime-supervisor-api", "diagnostics", "artifact-download"),
    "benchmark-kit" to emptySet(),
    "media-bridge" to setOf("file-manager"),
    "file-manager" to emptySet(),
    "translation" to emptySet(),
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
