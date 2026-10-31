import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Cursor/CI may inject CARGO_TARGET_DIR outside the repository. Every copy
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
val initializationGate = providers.gradleProperty("initializationGate").orElse("false").get().let {
    it.toBooleanStrictOrNull() ?: throw GradleException("initializationGate must be true or false")
}
val initializationGateId = providers.gradleProperty("initializationGateId").orElse("initialization").get().also {
    require(it.matches(Regex("initialization(?:\\.[a-z][a-z0-9]{0,19})?"))) { "invalid initializationGateId" }
    require(initializationGate || it == "initialization") { "initializationGateId requires initializationGate=true" }
}
// Debug-only bounded raw-syscall benchmark; never packaged in Release.
val syscallCostJniDir = layout.buildDirectory.dir("syscallCostJni")
val buildSyscallCost by tasks.registering(Exec::class) {
    val output = syscallCostJniDir.get().file("arm64-v8a/libspatial_syscall_cost.so").asFile
    val source = rootProject.file("../scripts/tests/proot-syscall-cost.c")
    val compiler = selectedNdkHome.resolve("toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android35-clang")
    inputs.files(source, selectedNdkProperties)
    inputs.property("ndkHome", selectedNdkHome.absolutePath)
    outputs.file(output)
    doFirst { output.parentFile.mkdirs() }
    commandLine(compiler.absolutePath, "-O2", "-Wall", "-Wextra", "-Werror", "-fPIE", "-pie", source.absolutePath, "-o", output.absolutePath)
}
tasks.matching { it.name == "preDebugBuild" }.configureEach { dependsOn(buildSyscallCost) }

val childWindowTransparentEdgeDp =
    providers.gradleProperty("spatialChildWindowTransparentEdgeDp").orElse("12").get()
        .toIntOrNull()
        ?.takeIf { it in 0..32 }
        ?: throw GradleException("spatialChildWindowTransparentEdgeDp must be an integer in 0..32")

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

val prepareGuestIme by tasks.registering(Exec::class) {
    workingDir = rootProject.file("..")
    commandLine("python3", "scripts/guest-ime/prepare.py")
    inputs.dir(rootProject.file("../scripts/guest-ime"))
    outputs.dir(file("guest-ime-asset/chinese-ime"))
}
tasks.named("preBuild") { dependsOn(prepareGuestIme) }

val prepareUsvg = tasks.register<Exec>("prepareUsvg") {
    workingDir = rootProject.file("..")
    linuxScript("../scripts/prepare-usvg-linux.sh")
    inputs.files(rootProject.file("../scripts/prepare-usvg-linux.sh"), rootProject.file("../scripts/lib/apply-patch.sh"), rootProject.file("../versions/manifest.json"), rootProject.file("../upstream/patches/usvg"))
    outputs.dir(rootProject.file("../upstream/build/usvg-0.48.1"))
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
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "-P", "35", "build", "--release",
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
        rootProject.file("../upstream/build/usvg-0.48.1/src"),
        rootProject.file("../upstream/build/usvg-0.48.1/Cargo.toml"),
        rootProject.file("../upstream/patches/usvg"),
        rootProject.file("../tools/xkbcommon-android/lib/libxkbcommon.so"),
    )
    outputs.file(spatialNativeSo)
}

val buildProotNative = tasks.register<Exec>("buildProotNative") {
    group = "build"
    description = "Builds standalone PRoot + guest loader with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-proot-linux.sh")
    // PRoot upstream sources are frozen by versions/manifest.json; changes flow
    // through the build script or the patch set, so those are the inputs.
    inputs.files(
        rootProject.file("../scripts/build-proot-linux.sh"),
        rootProject.file("../upstream/patches"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.files(
        layout.buildDirectory.file("nativeBinaries/arm64-v8a/libspatial_proot.so"),
        layout.buildDirectory.file("nativeBinaries/arm64-v8a/libspatial_proot_loader.so"),
    )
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
    description = "Cross-compiles libxkbcommon 1.7.0 with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-xkbcommon-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-xkbcommon-linux.sh"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.file(rootProject.file("../tools/xkbcommon-android/lib/libxkbcommon.so"))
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

tasks.register<Copy>("syncXkbCommonJni") {
    group = "build"
    description = "Copies libxkbcommon.so into build/nativeBinaries (jniLibs source dir)"
    dependsOn(buildXkbCommon)
    from(rootProject.file("../tools/xkbcommon-android/lib"))
    include("libxkbcommon.so")
    into(nativeBinariesDir.map { it.dir("arm64-v8a") })
    inputs.files(buildXkbCommon.map { it.outputs.files })
    outputs.dir(nativeBinariesDir.map { it.dir("arm64-v8a") })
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
// Shell builders and AGP must use the same explicitly selected host NDK.
tasks.withType<Exec>().configureEach {
    environment("ANDROID_NDK_HOME", selectedNdkHome.absolutePath)
    if (name in setOf("buildProotNative", "buildXkbCommon", "buildLibmpvAndroid")) {
        inputs.file(selectedNdkProperties)
        inputs.property("ndkHome", selectedNdkHome.absolutePath)
    }
}


val buildMesa = tasks.register<Exec>("buildMesa") {
    group = "build"
    description = "Cross-builds Mesa 26.2.2 (Turnip KGSL + Zink) with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-mesa-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-mesa-linux.sh"),
        rootProject.file("../scripts/mesa/build-in-wsl.sh"),
        rootProject.file("../scripts/run-arch-linux.sh"),
        rootProject.file("../scripts/lib/arch-build-common.sh"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.file(file("mesa-asset/gpu-mesa.tar.zst"))
}

val fetchRootfs = tasks.register<Exec>("fetchRootfs") {
    group = "build"
    description = "Fetches and transcodes the Arch Linux ARM rootfs with Linux tools"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/fetch-rootfs-linux.sh")
    inputs.files(
        rootProject.file("../scripts/fetch-rootfs-linux.sh"),
        rootProject.file("../native/crates/rootfs-transcode"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.dir(file("rootfs-asset/rootfs"))
}

val fetchXkbData = tasks.register<Exec>("fetchXkbData") {
    group = "build"
    description = "Builds the xkeyboard-config data asset with Linux tools"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/fetch-xkbdata-linux.sh")
    inputs.files(
        rootProject.file("../scripts/fetch-xkbdata-linux.sh"),
        rootProject.file("../native/crates/rootfs-transcode"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.file(file("xkb-asset/xkb.tar.zst"))
}

val fetchSharedFonts = tasks.register<Exec>("fetchSharedFonts") {
    group = "build"
    description = "Fetches pinned and verified shared Linux font assets"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/fetch-shared-fonts-linux.sh")
    inputs.files(
        rootProject.file("../scripts/fetch-shared-fonts-linux.sh"),
        rootProject.file("../scripts/fonts/prepare.py"),
        rootProject.file("../scripts/fonts/noto-color-emoji.json"),
        rootProject.file("../scripts/fonts/noto-sans-cjk-sc.json"),
        rootProject.file("../scripts/fonts/noto-sans-symbols2.json"),
    )
    outputs.dir(file("shared-fonts-asset/shared-fonts"))
}

val buildGpuClients = tasks.register<Exec>("buildGpuClients") {
    group = "build"
    description = "Cross-builds the GPU probe clients with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-gpuclients-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-gpuclients-linux.sh"),
        rootProject.file("../scripts/mesa/build-gpuclients-in-wsl.sh"),
        rootProject.file("../scripts/run-arch-linux.sh"),
        rootProject.file("../scripts/lib/arch-build-common.sh"),
        rootProject.file("../native/gpu-probes"),
    )
    outputs.files(
        file("guest-bin-asset/guest-bin/guest-vk-probe"),
        file("guest-bin-asset/guest-bin/guest-egl-probe"),
    )
}
buildGpuClients.configure { dependsOn(buildMesa) }
val guestBaseSnapshot = providers.gradleProperty("guestBaseSnapshot").orElse(rootProject.extra["guestBaseSnapshot"].toString()).get()
val fetchGuestBase = tasks.register<Exec>("fetchGuestBase") {
    group = "build"
    description = "Builds the offline guest-base overlay with Linux tools"
    workingDir = rootProject.file("..")
    if (guestBaseSnapshot.isEmpty()) {
        linuxScript("../scripts/fetch-guest-base-linux.sh")
    } else {
        linuxScript("../scripts/fetch-guest-base-linux.sh", "--snapshot", guestBaseSnapshot)
        inputs.dir(rootProject.file("../$guestBaseSnapshot"))
    }
    inputs.property("guestBaseSnapshot", guestBaseSnapshot)
    inputs.files(
        rootProject.file("../scripts/fetch-guest-base-linux.sh"),
        rootProject.file("../scripts/guest-base/build-in-wsl.sh"),
        rootProject.file("../scripts/run-arch-linux.sh"),
        rootProject.file("../scripts/lib/arch-build-common.sh"),
    )
    outputs.file(file("guest-base-asset/guest-base.tar.zst"))
    outputs.file(file("guest-base-asset/guest-base-manifest.json"))
}
fetchGuestBase.configure { dependsOn(fetchRootfs) }

val buildPackageService = tasks.register<Exec>("buildPackageService") {
    group = "build"
    description = "Cross-builds guest PackageService (libalpm) with the Linux toolchain"
    workingDir = rootProject.file("..")
    linuxScript("../scripts/build-package-service-linux.sh")
    inputs.files(
        rootProject.file("../scripts/build-package-service-linux.sh"),
        rootProject.file("../scripts/guest-base/build-package-service-in-wsl.sh"),
        rootProject.file("../scripts/run-arch-linux.sh"),
        rootProject.file("../scripts/lib/arch-build-common.sh"),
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
        "syncXkbCommonJni",
        buildProotNative,
        buildGuestInit,
        buildGuestClient,
        buildMesa,
        buildGpuClients,
        fetchRootfs,
        fetchXkbData,
        fetchSharedFonts,
        fetchGuestBase,
        buildPackageService,
    )
}

tasks.matching { it.name == "preDebugBuild" }.configureEach {
    dependsOn("syncLibmpvJni")
}

fun hasGuestBaseAsset(): Boolean = file("guest-base-asset/guest-base.tar.zst").isFile
tasks.matching { it.name == "preDebugBuild" || it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        if (!hasGuestBaseAsset()) {
            throw GradleException(
                "guest-base overlay missing (guest-base-asset/guest-base.tar.zst); " +
                    "run Gradle task fetchGuestBase"
            )
        }
    }
}

// The Mesa GPU asset is required for BOTH build types: the Phase 4 GPU stack
// (guest Turnip/Zink + host dmabuf import) is the main path.
fun hasMesaAsset(): Boolean = file("mesa-asset/gpu-mesa.tar.zst").isFile
tasks.matching { it.name == "preDebugBuild" || it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        if (!hasMesaAsset()) {
            throw GradleException(
                "mesa GPU asset missing (mesa-asset/gpu-mesa.tar.zst); run Gradle task buildMesa"
            )
        }
    }
}

// The xkb data asset (xkeyboard-config tree) is required for BOTH build types:
// the compositor cannot compile a keymap without it. Fail fast with a clear
// pointer instead of shipping a hollow APK.
fun hasXkbAsset(): Boolean = file("xkb-asset/xkb.tar.zst").isFile
tasks.matching { it.name == "preDebugBuild" || it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        if (!hasXkbAsset()) {
            throw GradleException(
                "xkb data asset missing (xkb-asset/xkb.tar.zst); run Gradle task fetchXkbData"
            )
        }
    }
}
// release builds require the packaged rootfs asset unless -ProotfsMode=shell;
// auto (default) fails fast on a missing asset instead of shipping a hollow APK.
val rootfsMode = providers.gradleProperty("rootfsMode").getOrElse("auto")
fun hasRootfsAsset(): Boolean =
    file("rootfs-asset/rootfs/rootfs-manifest.json").isFile &&
        fileTree("rootfs-asset").any { it.name.endsWith(".tar.zst") }
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        if (rootfsMode != "shell" && !hasRootfsAsset()) {
            throw GradleException(
                "release build requires the rootfs asset (rootfs-asset/rootfs/*.tar.zst); " +
                    "run Gradle task fetchRootfs or pass -ProotfsMode=shell"
            )
        }
    }
}

android {
    namespace = "com.zkwz.spatialstudio"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zkwz.spatialstudio"
        minSdk = 35
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["applicationLabel"] = "@string/app_name"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
        buildConfigField("String", "PICO_BOM_VERSION", "\"${libs.versions.spatialBom.get()}\"")
        buildConfigField("int", "CHILD_WINDOW_TRANSPARENT_EDGE_DP", childWindowTransparentEdgeDp.toString())
    }

    signingConfigs {
        create("release") {
            val propsFile = rootProject.file("keystore/keystore.properties")
            if (propsFile.exists()) {
                val props = Properties().apply { load(FileInputStream(propsFile)) }
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (initializationGate) {
                applicationIdSuffix = ".$initializationGateId"
                versionNameSuffix = "-initialization-gate"
                resValue("string", "initialization_gate_label", "SpatialStudio 初始化验证")
                manifestPlaceholders["applicationLabel"] = "@string/initialization_gate_label"
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (rootProject.file("keystore/keystore.properties").exists()) {
                signingConfigs.getByName("release")
            } else {
                println("WARNING: keystore/keystore.properties missing, release falls back to debug signing")
                signingConfigs.getByName("debug")
            }
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // Project JNI inputs precede dependency AARs: use the selected NDK runtime shared with libmpv.
            pickFirsts += "**/libc++_shared.so"
        }
    }
    sourceSets["main"].jniLibs.srcDir(nativeBinariesDir)
    sourceSets["main"].jniLibs.srcDir(rustJniDir)
    // New-engine promotion is gated on Debug device evidence. Release retains framework.
    sourceSets["debug"].jniLibs.srcDir(mediaJniDir)
    sourceSets["debug"].jniLibs.srcDir(syscallCostJniDir)
    sourceSets["debug"].assets.srcDir(mediaNoticesDir)

    androidResources {
        noCompress += listOf(".bundle", ".zst")
    }
    // The generated directory may be empty during configuration; fetchRootfs
    // populates it before resource merging.
    sourceSets["main"].assets.srcDir(file("rootfs-asset"))
    // xkb data + guest test client are generated assets (gitignored); both are
    // guaranteed present by preBuild (fetch/build tasks + gates above).
    sourceSets["main"].assets.srcDir(file("xkb-asset"))
    sourceSets["main"].assets.srcDir(file("guest-bin-asset"))
    sourceSets["main"].assets.srcDir(file("mesa-asset"))
    sourceSets["main"].assets.srcDir(file("guest-base-asset"))
    sourceSets["main"].assets.srcDir(file("shared-fonts-asset"))
    sourceSets["main"].assets.srcDir(file("guest-ime-asset"))
    sourceSets["main"].assets.srcDir(rootProject.file("../benchmarks/assets"))
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

tasks.matching { it.name == "mergeDebugNativeLibs" }.configureEach {
    doLast {
        val selected = mediaJniDir.get().file("arm64-v8a/libc++_shared.so").asFile
        val merged = layout.buildDirectory.file("intermediates/merged_native_libs/debug/mergeDebugNativeLibs/out/lib/arm64-v8a/libc++_shared.so").get().asFile
        check(selected.isFile && merged.isFile && selected.readBytes().contentEquals(merged.readBytes())) {
            "OpenCV and Host media must share the selected NDK libc++ runtime"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.core)
    implementation(libs.platform)
    implementation(libs.foundation)
    implementation(libs.design)
    implementation(libs.sense)
    implementation(libs.tracking)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    implementation(project(":spatial-window-host"))
    implementation(project(":diagnostics"))
    implementation(project(":runtime-supervisor-api"))
    implementation(project(":rootfs-manager"))
    implementation(project(":runtime-supervisor"))
    implementation(project(":compositor-host"))
    implementation(project(":app-catalog"))
    implementation(project(":package-manager"))
    implementation(project(":benchmark-kit"))
    implementation(project(":media-bridge"))
    implementation(project(":image-decoder"))
    implementation(project(":codec-bridge"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.jxl.coder) {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "com.google.android.material")
        exclude(group = "androidx.appcompat")
        exclude(group = "androidx.core")
    }
    testImplementation(libs.junit)
    testImplementation(libs.orgjson)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        force("org.jetbrains.kotlin:kotlin-stdlib:2.0.0")
        force("org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.0.0")
        force("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.0.0")
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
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
    dependsOn("fetchRootfs", "fetchGuestBase")
    resourceDirectory.set(layout.buildDirectory.dir("generated/appcenter-res"))
    assetDirectory.set(layout.buildDirectory.dir("generated/appcenter-assets"))
    commandLine("python3", rootProject.file("../AppCenterServer/scripts/generate-debug-assets.py"),
        "--selection", rootProject.extra["appCenterSelection"])
    outputs.upToDateWhen { false }
}
androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(generateAppCenterDebugAssets) { it.resourceDirectory }
    variant.sources.assets?.addGeneratedSourceDirectory(generateAppCenterDebugAssets) { it.assetDirectory }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    if (initializationGate) it.enable = false
}

// Initial desktop applications use a separately frozen signed offline repository;
// the rootfs/guest-base baseline used by all application bundles stays unchanged.
abstract class GenerateInitialAppsTask : Exec() {
    @get:org.gradle.api.tasks.OutputDirectory
    abstract val assetDirectory: org.gradle.api.file.DirectoryProperty
}

androidComponents.onVariants { variant ->
    val initialApps = tasks.register<GenerateInitialAppsTask>("generate${variant.name.replaceFirstChar { it.uppercaseChar() }}InitialApps") {
        dependsOn("fetchGuestBase")
        assetDirectory.set(layout.buildDirectory.dir("generated/initial-apps-${variant.name}"))
        val arguments = mutableListOf("python3", rootProject.file("../AppCenterServer/scripts/initial-apps.py").path,
            "--selection", rootProject.extra["appCenterSelection"].toString(), "--output",
            "SpatialStudio/app/build/generated/initial-apps-${variant.name}/initial-apps")
        if (variant.buildType == "release") arguments.add("--release")
        commandLine(arguments)
        outputs.upToDateWhen { false }
    }
    variant.sources.assets?.addGeneratedSourceDirectory(initialApps) { it.assetDirectory }
}
