import groovy.json.JsonSlurper
import java.util.Properties

// Only source builds select an NDK and override AGP's default Build Tools.
val localSdkProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val selectedNdkHome = file(
    providers.environmentVariable("ANDROID_NDK_HOME").orNull
        ?: localSdkProperties.getProperty("spatial.ndk.path")
        ?: throw GradleException("Android NDK not selected; run scripts/bootstrap-linux.sh"),
).canonicalFile
val selectedNdkVersion = Properties().apply {
    selectedNdkHome.resolve("source.properties").inputStream().use { load(it) }
}.getProperty("Pkg.Revision")
require(selectedNdkVersion == "30.0.16248370") { "Expected NDK 30.0.16248370, got $selectedNdkVersion" }
extra["selectedNdkHome"] = selectedNdkHome
subprojects {
    for (plugin in listOf("com.android.application", "com.android.library")) {
        plugins.withId(plugin) {
            val android = extensions.getByName("android") as com.android.build.api.dsl.CommonExtension<*, *, *, *, *, *>
            android.apply {
                buildToolsVersion = "36.1.0"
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

