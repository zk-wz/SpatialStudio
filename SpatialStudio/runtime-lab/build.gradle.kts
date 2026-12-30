import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    alias(libs.plugins.kotlin.android)
}

// Only the compositor bridge is used here; the lab does not include SpatialUI.
dependencies { implementation(project(path = ":compositor-host")) { isTransitive = false } }

val versions = (JsonSlurper().parse(rootProject.file("../versions/manifest.json")) as Map<*, *>)["android"] as Map<*, *>
android {
    namespace = "com.zkwz.spatialstudio.runtimelab"
    compileSdk = (versions["compileSdk"] as Number).toInt()
    defaultConfig {
        applicationId = "com.zkwz.spatialstudio.runtimelab"
        minSdk = (versions["minSdk"] as Number).toInt()
        targetSdk = (versions["targetSdk"] as Number).toInt()
        versionCode = 1
        versionName = "1"
        ndk { abiFilters += "arm64-v8a" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { it.enable = false }

val appCases = providers.gradleProperty("runtimeLabApps").orNull == "true"
val binaries = layout.buildDirectory.dir(if (appCases) "lab-apps" else "lab")
val buildLab by tasks.registering(Exec::class) {
    dependsOn(":app:cargoBuildNative", ":app:buildGuestClient", ":app:prepareInitialBuildSysroot", ":app:buildXkbCommon", ":app:buildSpatialRuntime")
    val runtime = rootProject.file("app/build/nativeBinaries/arm64-v8a/libspatial_runtime.so")
    val checker = rootProject.file("app/guest-bin-asset/guest-bin/guest-shm-client")
    inputs.dir("src/main/c")
    inputs.files(runtime, checker, rootProject.file("../native/target/aarch64-linux-android/release/libspatial_native.so"), rootProject.file("../tools/xkbcommon-android/lib/libxkbcommon.so"))
    val libs = rootProject.file("../tools/arch-arm-sysroot/usr/lib")
    inputs.files(listOf("ld-linux-aarch64.so.1", "libc.so.6", "libgcc_s.so.1").map { libs.resolve(it) })
    inputs.files(rootProject.file("../versions/rootfs-download.json"), rootProject.file("../scripts/lib/artifact.py"))
    inputs.file("build.sh")
    outputs.dir(binaries)
    commandLine("bash", "build.sh", runtime, checker, binaries.get().asFile)
    if (appCases) {
        // prepare-desktop.sh stages the Vulkan and EGL clients from the app's Guest assets.
        dependsOn(":app:buildGpuClients")
        // The initial image supplies the tools; subsequent deltas need not contain a guest base.
        val selection = JsonSlurper().parse(rootProject.file("../versions/environment-patches.json")) as Map<*, *>
        val patch = (selection["selectedPatches"] as List<*>).first()
        val payload = rootProject.file("../environment-patches/$patch/workspace/output/payload/guest-base.tar.zst")
        val rg = rootProject.file("../AppCenterServer/apps/vscode/workspace/1.140.0-8/stage/usr/share/code/resources/app/node_modules.asar.unpacked/@vscode/ripgrep-universal/bin/linux-arm64/rg")
        inputs.files(payload, rg, libs.resolve("libm.so.6"))
        args(payload, rg)
    }
}
android {
    sourceSets["main"].jniLibs.srcDir(binaries)
    packaging.jniLibs.useLegacyPackaging = true
    packaging.jniLibs.keepDebugSymbols += "**/*.so"
}
tasks.named("preBuild") { dependsOn(buildLab) }

// Share the exact image service and JNI symbols without pulling in the product application.
dependencies { implementation(project(":image-decoder")) }
val imageSources by tasks.registering(Sync::class) {
    from(rootProject.file("app/src/main/java")) {
        include("com/zkwz/spatialstudio/NativeBridge.kt", "com/zkwz/spatialstudio/platform/HostImageDecodeService.kt")
    }
    into(layout.buildDirectory.dir("lab-image"))
}
android.sourceSets["main"].java.srcDir(layout.buildDirectory.dir("lab-image"))
tasks.named("preBuild") { dependsOn(imageSources) }
