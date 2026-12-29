import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import java.util.Properties

val spatialEnvironmentAssets = layout.buildDirectory.dir("generated/spatial-environments")
val prepareSpatialEnvironments by tasks.registering(Sync::class) {
    from(rootProject.files("../versions/spatial-environments.json", "../versions/environment-samples.json", "../versions/photo-depth-model.json"))
    into(spatialEnvironmentAssets)
}
tasks.named("preBuild") { dependsOn(prepareSpatialEnvironments) }


val imeBridgeAssets = layout.buildDirectory.dir("generated/ime-bridge-assets")
val prepareImeBridge by tasks.registering(Sync::class) {
    from(rootProject.file("../scripts/guest-ime/helper.py")) { into("guest-bin"); rename { "spatial-ime-helper.py" } }
    from(rootProject.file("../scripts/guest-ime/qt_frontend.py")) { into("guest-bin") }
    into(imeBridgeAssets)
}
tasks.named("preBuild") { dependsOn(prepareImeBridge) }

// CI may inject CARGO_TARGET_DIR outside the repository. Every copy
// task below reads native/target, so pin the producer and consumer to the same
// project-local directory instead of silently packaging a stale .so.
val nativeTargetDir = rootProject.file("../native/target")
val spatialNativeSo =
    nativeTargetDir.resolve("aarch64-linux-android/release/libspatial_native.so")
val selectedNdkHome = rootProject.extra["selectedNdkHome"] as File
val selectedNdkProperties = selectedNdkHome.resolve("source.properties")
if (!selectedNdkProperties.isFile) {
    throw GradleException("Selected Android NDK is missing source.properties: $selectedNdkHome")
}
val nativeBinariesDir = layout.buildDirectory.dir("nativeBinaries")
val buildSpatialRuntime by tasks.registering(Exec::class) {
    val runtime = rootProject.file("spatial-runtime")
    val binary = nativeBinariesDir.get().file("arm64-v8a/libspatial_runtime.so").asFile
    inputs.dir(runtime.resolve("src"))
    inputs.file(runtime.resolve("build.sh"))
    outputs.file(binary)
    doFirst { binary.parentFile.mkdirs() }
    commandLine("bash", runtime.resolve("build.sh"), binary)
}
val initializationGate = providers.gradleProperty("initializationGate").orElse("false").get().let {
    it.toBooleanStrictOrNull() ?: throw GradleException("initializationGate must be true or false")
}
val fullStageEnvironmentDemo = providers.gradleProperty("fullStageEnvironmentDemo").orElse("false").get().let {
    it.toBooleanStrictOrNull() ?: throw GradleException("fullStageEnvironmentDemo must be true or false")
}
require(!fullStageEnvironmentDemo || !initializationGate) { "environment demo and initialization gate are separate APKs" }
if (fullStageEnvironmentDemo) layout.buildDirectory.set(layout.projectDirectory.dir("build/environment-demo"))
val initializationGateId = providers.gradleProperty("initializationGateId").orElse("initialization").get().also {
    require(it.matches(Regex("initialization(?:\\.[a-z][a-z0-9]{0,19})?"))) { "invalid initializationGateId" }
    require(initializationGate || it == "initialization") { "initializationGateId requires initializationGate=true" }
}
val initializationGateLabel = providers.gradleProperty("initializationGateLabel").orElse("SpatialStudio 初始化验证").get()
if (initializationGate) tasks.matching { it.name == "assembleDebug" }.configureEach {
    outputs.upToDateWhen { false }
    doLast {
        // Stage under the Gradle project lock before another package identity can replace the standard output.
        copy {
            from(layout.buildDirectory.file("outputs/apk/debug/app-debug.apk"))
            into(layout.projectDirectory.dir("build/initialization-apks/$initializationGateId"))
        }
    }
}
tasks.matching { it.name == "assembleDebug" }.configureEach { dependsOn(":debug-artifact-cache:assembleDebug") }

fun Exec.linuxScript(
    script: String,
    vararg args: String,
) {
    commandLine(
        "bash",
        rootProject.file(script).absolutePath,
        *args,
    )
}

val prepareInitialSoftware = tasks.register<Exec>("prepareInitialSoftware") {
    workingDir = rootProject.file("..")
    commandLine("python3", "scripts/initial-software/prepare.py")
    if (gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) })
        args("--require-verified-coverage")
    inputs.files(rootProject.file("../versions/environment-patches.json"), rootProject.file("../versions/wine-patches.json"), rootProject.file("../versions/manifest.json"), rootProject.file("../versions/rootfs-download.json"))
    inputs.dir(rootProject.file("../scripts/initial-software"))
    inputs.files(fileTree(rootProject.file("../environment-patches")) {
        include("*/artifact.json", "*/patch.json", "*/install-plan.json", "*/progress.json")
        exclude("*/workspace/**")
    })
    outputs.upToDateWhen { false }
}
val verifyReleaseEnvironmentCoverage = tasks.register<Exec>("verifyReleaseEnvironmentCoverage") {
    dependsOn(prepareInitialSoftware)
    workingDir = rootProject.file("..")
    commandLine("python3", "scripts/initial-software/prepare.py", "--require-verified-coverage")
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(verifyReleaseEnvironmentCoverage) }
val prepareInitialBuildSysroot = tasks.register<Exec>("prepareInitialBuildSysroot") {
    workingDir = rootProject.file("..")
    commandLine("python3", "scripts/initial-software/prepare.py", "--group", "sysroot")
    inputs.files(fileTree(rootProject.file("../environment-patches")) { include("*/artifact.json"); exclude("*/workspace/**") })
    outputs.dir(rootProject.file("../tools/arch-arm-sysroot"))
}
val prepareGuestIme = tasks.register("prepareGuestIme") { dependsOn(prepareInitialSoftware) }
tasks.named("preBuild") { dependsOn(prepareGuestIme) }

val usvgSource = rootProject.file("../upstream/build/usvg-0.51.0")
val prepareUsvg = tasks.register<Exec>("prepareUsvg") {
    workingDir = rootProject.file("..")
    linuxScript("../scripts/prepare-usvg-linux.sh")
    inputs.files(rootProject.file("../scripts/prepare-usvg-linux.sh"), rootProject.file("../scripts/lib/apply-patch.sh"), rootProject.file("../versions/manifest.json"), rootProject.file("../upstream/patches/usvg"))
    outputs.dir(usvgSource)
}

val cargoBuildNative = tasks.register<Exec>("cargoBuildNative") {
    group = "build"
    description = "Cross-compiles native/crates/native-bridge to arm64-v8a via cargo-ndk"
    dependsOn("buildXkbCommon", prepareUsvg)
    workingDir = rootProject.file("../native")
    environment("ANDROID_NDK_HOME", selectedNdkHome.absolutePath)
    inputs.file(selectedNdkProperties)
    inputs.property("ndkHome", selectedNdkHome.absolutePath)
    val ndkStamp = nativeTargetDir.resolve("aarch64-linux-android/.spatial-ndk")
    val ndkIdentity = selectedNdkHome.absolutePath + "\n" + selectedNdkProperties.readText()
    doFirst {
        // Cargo does not track in-place NDK updates. Invalidate only the Android
        // target on toolchain changes, not every incremental Gradle build.
        if (!ndkStamp.isFile || ndkStamp.readText() != ndkIdentity) {
            delete(nativeTargetDir.resolve("aarch64-linux-android"))
        }
    }
    doLast {
        ndkStamp.parentFile.mkdirs()
        ndkStamp.writeText(ndkIdentity)
    }
    environment("CARGO_TARGET_DIR", nativeTargetDir.absolutePath)
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "-P", "35", "build", "--release", "--locked",
        "--manifest-path", "crates/native-bridge/Cargo.toml")
    val cargoRoot = rootProject.file("../native")
    inputs.files(
        cargoRoot.resolve("Cargo.toml"),
        cargoRoot.resolve("Cargo.lock"),
        cargoRoot.resolve("rust-toolchain.toml"),
        cargoRoot.resolve("crates"),
        rootProject.file("../upstream/smithay/src"),
        rootProject.file("../upstream/smithay/Cargo.toml"),
        rootProject.file("../upstream/patches/smithay"),
        usvgSource.resolve("src"),
        usvgSource.resolve("Cargo.toml"),
        rootProject.file("../upstream/patches/usvg"),
        rootProject.file("../tools/xkbcommon-android/lib/libxkbcommon.so"),
    )
    outputs.file(spatialNativeSo)
}

val buildGuestInit = tasks.register<Exec>("buildGuestInit") {
    dependsOn(prepareUsvg)
    group = "build"
    description = "Builds guest-init (static musl) with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript(
        "../scripts/build-guest-rust.sh",
        "guest-init",
    )
    inputs.files(
        rootProject.file("../scripts/build-guest-rust.sh"),
        rootProject.file("../native/crates/guest-init/Cargo.toml"),
        rootProject.file("../native/crates/guest-init/src"),
        rootProject.file("../native/Cargo.toml"),
        rootProject.file("../native/Cargo.lock"),
    )
    outputs.file(layout.buildDirectory.file("nativeBinaries/arm64-v8a/libspatial_guestinit.so"))
}
val buildXkbCommon = tasks.register<Exec>("buildXkbCommon") {
    group = "build"
    description = "Cross-compiles the pinned libxkbcommon with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-xkbcommon-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-xkbcommon-linux.sh"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.file(rootProject.file("../tools/xkbcommon-android/lib/libxkbcommon.so"))
    outputs.file(rootProject.file("../tools/xkbcommon-android/LICENSE"))
}

val libmpvOutputDir = rootProject.file("../tools/libmpv-android/arm64-v8a")
val mediaJniDir = layout.buildDirectory.dir("mediaJniLibs")
val mediaNoticesDir = rootProject.file("../tools/libmpv-android/notices")
val libmpvLibraries = listOf(
    "libspatial_media.so",
    "libmpv.so",
    "libavcodec.so",
    "libavfilter.so",
    "libavformat.so",
    "libavutil.so",
    "libswresample.so",
    "libswscale.so",
    "libc++_shared.so",
).map(libmpvOutputDir::resolve)
val buildLibmpvAndroid = tasks.register<Exec>("buildLibmpvAndroid") {
    group = "build"
    description = "Cross-builds the Host libmpv MediaCodec/FFmpeg engine for arm64-v8a"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-libmpv-android-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-libmpv-android-linux.sh"),
        rootProject.file("../scripts/lib/build_state.py"),
        rootProject.file("../scripts/lib/linux-common.sh"),
        rootProject.file("../versions/manifest.json"),
        project(":media-bridge").file("src/main/cpp/spatial_media_jni.cpp"),
    )
    outputs.files(libmpvLibraries)
    outputs.dir(mediaNoticesDir)
}

tasks.register<Sync>("syncLibmpvJni") {
    group = "build"
    description = "Copies the Host libmpv engine into its exclusive mediaJniLibs directory"
    dependsOn(buildLibmpvAndroid)
    from(libmpvOutputDir)
    include("*.so")
    into(mediaJniDir.map { it.dir("arm64-v8a") })
    inputs.files(buildLibmpvAndroid.map { it.outputs.files })
    outputs.dir(mediaJniDir)
}

// nativeBinaries also contains probes and can retain outputs from older builds.
val runtimeJniDir = layout.buildDirectory.dir("runtimeJniLibs")
val syncRuntimeJni by tasks.registering(Sync::class) {
    group = "build"
    from(buildSpatialRuntime, buildGuestInit, buildXkbCommon)
    into(runtimeJniDir.map { it.dir("arm64-v8a") })
}

val buildGuestClient = tasks.register<Exec>("buildGuestClient") {
    dependsOn(prepareUsvg)
    group = "build"
    description = "Builds guest test clients (static musl) with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript(
        "../scripts/build-guest-rust.sh",
        "guest-clients",
    )
    inputs.files(
        rootProject.file("../scripts/build-guest-rust.sh"),
        rootProject.file("../native/crates/guest-shm-client/Cargo.toml"),
        rootProject.file("../native/crates/guest-shm-client/src"),
        rootProject.file("../native/crates/guest-window-probe/Cargo.toml"),
        rootProject.file("../native/crates/guest-window-probe/src"),
        rootProject.file("../native/crates/guest-window-probe/wl_subcompositor.xml"),
        rootProject.file("../native/Cargo.toml"),
        rootProject.file("../native/Cargo.lock"),
    )
    outputs.files(
        layout.buildDirectory.file("nativeBinaries/arm64-v8a/guest-shm-client"),
        file("guest-bin-asset/guest-bin/guest-shm-client"),
        layout.buildDirectory.file("nativeBinaries/arm64-v8a/guest-window-probe"),
        file("guest-bin-asset/guest-bin/guest-window-probe"),
    )
}

// Debug and the release producer share these outputs. Keep Rust source
// locations portable even if Gradle reuses an earlier Debug build.
val rustRemaps = listOf(
    "--remap-path-prefix=${rootProject.file("..").canonicalPath}=/src",
    "--remap-path-prefix=${System.getenv("CARGO_HOME") ?: "${System.getProperty("user.home")}/.cargo"}=/cargo",
    "--remap-path-prefix=${System.getenv("RUSTUP_HOME") ?: "${System.getProperty("user.home")}/.rustup"}=/rustup",
).joinToString("\u001f")
listOf(cargoBuildNative, buildGuestInit, buildGuestClient).forEach { producer ->
    producer.configure {
        inputs.property("rustRemaps", rustRemaps)
        environment("CARGO_ENCODED_RUSTFLAGS", rustRemaps)
    }
}

// Shell builders and AGP must use the same explicitly selected host NDK.
tasks.withType<Exec>().configureEach {
    environment("ANDROID_NDK_HOME", selectedNdkHome.absolutePath)
    if (name in setOf("buildXkbCommon", "buildLibmpvAndroid")) {
        inputs.file(selectedNdkProperties)
        inputs.property("ndkHome", selectedNdkHome.absolutePath)
    }
}


val buildMesa = tasks.register("buildMesa") { dependsOn(prepareInitialSoftware, prepareInitialBuildSysroot) }

val fetchRootfs = tasks.register<Exec>("fetchRootfs") {
    group = "build"
    description = "Fetches and transcodes the Arch Linux ARM rootfs with Linux tools"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/fetch-rootfs-linux.sh")
    inputs.files(
        rootProject.file("../scripts/fetch-rootfs-linux.sh"),
        rootProject.file("../scripts/lib/build-inputs.sh"),
        rootProject.file("../native/crates/rootfs-transcode"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.dir(file("rootfs-asset/rootfs"))
}

val fetchXkbData = tasks.register("fetchXkbData") { dependsOn(prepareInitialSoftware) }

val fetchSharedFonts = tasks.register("fetchSharedFonts") { dependsOn(prepareInitialSoftware) }

val buildGpuClients = tasks.register<Exec>("buildGpuClients") {
    group = "build"
    description = "Cross-builds the GPU probe clients with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-gpuclients-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-gpuclients-linux.sh"),
        rootProject.file("../scripts/mesa/build-gpuclients-in-wsl.sh"),
        rootProject.file("../scripts/lib/arch-build-common.sh"),
        rootProject.file("../tools/arch-arm-sysroot/.final-artifacts"),
        rootProject.file("../native/gpu-probes"),
    )
    outputs.files(
        file("guest-bin-asset/guest-bin/guest-vk-probe"),
        file("guest-bin-asset/guest-bin/guest-egl-probe"),
    )
}
buildGpuClients.configure { dependsOn(buildMesa) }
val fetchGuestBase = tasks.register("fetchGuestBase") { dependsOn(prepareInitialSoftware) }

val buildPackageService = tasks.register<Exec>("buildPackageService") {
    group = "build"
    description = "Cross-builds guest PackageService (libalpm) with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-package-service-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-package-service-linux.sh"),
        rootProject.file("../scripts/lib/build_state.py"),
        rootProject.file("../scripts/guest-base/build-package-service-in-wsl.sh"),
        rootProject.file("../scripts/lib/arch-build-common.sh"),
        rootProject.file("../tools/arch-arm-sysroot/.final-artifacts"),
        rootProject.file("../native/package-service"),
    )
    outputs.files(
        file("guest-bin-asset/guest-bin/package-service"),
    )
}
buildPackageService.configure { dependsOn(buildMesa) }

val rustJniDir = layout.buildDirectory.dir("rustJniLibs")
val verifyNativeJniExports = tasks.register<Exec>("verifyNativeJniExports") {
    group = "verification"
    description = "Verifies every Kotlin external method is exported by libspatial_native.so"
    dependsOn(cargoBuildNative)
    val verifier = rootProject.file("../scripts/verify-jni-exports.sh")
    commandLine("bash", verifier.absolutePath, spatialNativeSo.absolutePath)
    inputs.files(
        spatialNativeSo,
        verifier,
        file("src/main/java/com/zkwz/spatialstudio/NativeBridge.kt"),
        project(":compositor-host").file(
            "src/main/kotlin/com/zkwz/spatialstudio/compositor/CompositorNative.kt"
        ),
    )
}

tasks.register<Sync>("syncNativeJni") {
    group = "build"
    description = "Copies libspatial_native.so into build/rustJniLibs (never into the source tree)"
    dependsOn(verifyNativeJniExports)
    from(spatialNativeSo.parentFile)
    include("libspatial_native.so")
    into(rustJniDir.map { it.dir("arm64-v8a") })
    inputs.files(cargoBuildNative.map { it.outputs.files })
    outputs.dir(rustJniDir.map { it.dir("arm64-v8a") })
}


tasks.named("preBuild") {
    dependsOn(
        verifyNativeJniExports,
        "syncNativeJni",
        syncRuntimeJni,
        buildGuestClient,
        buildMesa,
        buildGpuClients,
        fetchXkbData,
        fetchSharedFonts,
        fetchGuestBase,
        buildPackageService,
    )
}

tasks.matching { it.name == "preDebugBuild" }.configureEach {
    dependsOn("syncLibmpvJni")
}

extensions.configure<ApplicationExtension> {
    val propsFile = rootProject.file("keystore/keystore.properties")
    if (propsFile.isFile) {
        val props = Properties().apply { propsFile.inputStream().use { load(it) } }
        buildTypes.getByName("release").signingConfig = signingConfigs.create("release") {
            storeFile = rootProject.file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    }
    buildTypes {
        getByName("debug") {
            if (fullStageEnvironmentDemo) {
                applicationIdSuffix = ".environmentdemo"
                versionNameSuffix = "-environment-demo"
                resValue("string", "environment_demo_label", "Full Stage 环境 Demo")
                manifestPlaceholders["applicationLabel"] = "@string/environment_demo_label"
                require(rootProject.file("../downloads/pico-firmware-environments/demo-assets/firmware-environment/environment.bundle").isFile) {
                    "Prepare the local firmware demo with scripts/demo/extract-firmware-environments.py"
                }
            } else if (initializationGate) {
                applicationIdSuffix = ".$initializationGateId"
                versionNameSuffix = "-initialization-gate"
                resValue("string", "initialization_gate_label", initializationGateLabel)
                manifestPlaceholders["applicationLabel"] = "@string/initialization_gate_label"
            } else {
                applicationIdSuffix = ".debug"
                resValue("string", "debug_app_label", "Spatial Studio Debug")
                manifestPlaceholders["applicationLabel"] = "@string/debug_app_label"
            }
        }
    }
    sourceSets["main"].jniLibs.srcDir(runtimeJniDir)
    sourceSets["main"].jniLibs.srcDir(rustJniDir)
    sourceSets["main"].java.srcDir(rootProject.layout.buildDirectory.dir("generated/appcenter-client/app"))
    sourceSets["main"].assets.srcDir(rootProject.layout.buildDirectory.dir("generated/appcenter-client/app-assets"))
    sourceSets["debug"].jniLibs.srcDir(mediaJniDir)
    if (fullStageEnvironmentDemo) {
        sourceSets["debug"].manifest.srcFile("src/environmentDemo/AndroidManifest.xml")
        sourceSets["debug"].java.srcDir("src/environmentDemo/java")
        sourceSets["debug"].assets.srcDir(rootProject.file("../downloads/pico-firmware-environments/demo-assets"))
    }
    sourceSets["debug"].assets.srcDir(mediaNoticesDir)

    if (fullStageEnvironmentDemo) androidResources.noCompress += ".glb"
    // Only the download descriptors enter the APK, never the environment payload.
    sourceSets["main"].assets.srcDir(file("environment-patch-asset"))
    sourceSets["main"].assets.srcDir(spatialEnvironmentAssets)
    // xkb data + guest test client are generated assets (gitignored); both are
    // guaranteed present by preBuild (fetch/build tasks + gates above).
    sourceSets["main"].assets.srcDir(file("guest-bin-asset"))
    sourceSets["main"].assets.srcDir(imeBridgeAssets)
    sourceSets["main"].assets.srcDir(rootProject.file("../benchmarks/assets"))
}

tasks.named("preBuild") { dependsOn(rootProject.tasks.named("generateAppCenterClient")) }

tasks.matching { it.name == "mergeDebugNativeLibs" }.configureEach {
    doLast {
        val selected = mediaJniDir.get().file("arm64-v8a/libc++_shared.so").asFile
        val merged = layout.buildDirectory.file("intermediates/merged_native_libs/debug/mergeDebugNativeLibs/out/lib/arm64-v8a/libc++_shared.so").get().asFile
        check(selected.isFile && merged.isFile && selected.readBytes().contentEquals(merged.readBytes())) {
            "OpenCV and Host media must share the selected NDK libc++ runtime"
        }
    }
}

// Generated sources are registered with their producer so resource snapshots cannot race writes.
abstract class GenerateAppCenterDebugAssetsTask : Exec() {
    @get:org.gradle.api.tasks.OutputDirectory
    abstract val resourceDirectory: org.gradle.api.file.DirectoryProperty
    @get:org.gradle.api.tasks.OutputDirectory
    abstract val assetDirectory: org.gradle.api.file.DirectoryProperty
}

val generateAppCenterDebugAssets by tasks.registering(GenerateAppCenterDebugAssetsTask::class) {
    resourceDirectory.set(layout.buildDirectory.dir("generated/appcenter-res"))
    assetDirectory.set(layout.buildDirectory.dir("generated/appcenter-assets"))
    commandLine("python3", rootProject.file("../AppCenterServer/scripts/generate-debug-assets.py"))
    providers.gradleProperty("localWine").orNull?.let { args("--local-wine", it) }
    outputs.upToDateWhen { false }
}
val androidComponents = extensions.getByType<ApplicationAndroidComponentsExtension>()
androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(generateAppCenterDebugAssets) { it.resourceDirectory }
    variant.sources.assets?.addGeneratedSourceDirectory(generateAppCenterDebugAssets) { it.assetDirectory }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    if (initializationGate || fullStageEnvironmentDemo) it.enable = false
}
