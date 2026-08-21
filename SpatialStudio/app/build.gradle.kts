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

val cargoBuildNative = tasks.register<Exec>("cargoBuildNative") {
    group = "build"
    description = "Cross-compiles native/crates/native-bridge to arm64-v8a via cargo-ndk"
    workingDir = rootProject.file("../native")
    val ndkHome = runCatching {
        androidComponents.sdkComponents.ndkDirectory.get().asFile.absolutePath
    }.getOrElse {
        val props = Properties()
        val f = rootProject.file("local.properties")
        if (f.exists()) props.load(FileInputStream(f))
        val sdk = props.getProperty("sdk.dir") ?: error("sdk.dir missing in local.properties")
        "$sdk\\ndk\\29.0.13599879"
    }
    environment("ANDROID_NDK_HOME", ndkHome)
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
    )
    outputs.file(spatialNativeSo)
}

val buildProotNative = tasks.register<Exec>("buildProotNative") {
    group = "build"
    description = "Builds standalone PRoot + guest loader (termux/proot via scripts/build-proot.ps1, idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/build-proot.ps1").absolutePath)
    // PRoot upstream sources are frozen by versions/manifest.json; changes flow
    // through the build script or the patch set, so those are the inputs.
    inputs.files(
        rootProject.file("../scripts/build-proot.ps1"),
        rootProject.file("../upstream/patches"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.files(
        layout.buildDirectory.file("nativeBinaries/arm64-v8a/libspatial_proot.so"),
        layout.buildDirectory.file("nativeBinaries/arm64-v8a/libspatial_proot_loader.so"),
    )
}

val buildGuestInit = tasks.register<Exec>("buildGuestInit") {
    group = "build"
    description = "Builds guest-init (static musl) via scripts/build-guestinit.ps1 (idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/build-guestinit.ps1").absolutePath)
    inputs.files(
        rootProject.file("../scripts/build-guestinit.ps1"),
        rootProject.file("../native/crates/guest-init/Cargo.toml"),
        rootProject.file("../native/crates/guest-init/src"),
        rootProject.file("../native/Cargo.toml"),
        rootProject.file("../native/Cargo.lock"),
    )
    outputs.file(layout.buildDirectory.file("nativeBinaries/arm64-v8a/libspatial_guestinit.so"))
}
val buildXkbCommon = tasks.register<Exec>("buildXkbCommon") {
    group = "build"
    description = "Cross-compiles libxkbcommon 1.7.0 via scripts/build-xkbcommon.ps1 (idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/build-xkbcommon.ps1").absolutePath)
    inputs.files(
        rootProject.file("../scripts/build-xkbcommon.ps1"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.file(rootProject.file("../tools/xkbcommon-android/lib/libxkbcommon.so"))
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
    group = "build"
    description = "Builds guest test clients (static musl) via scripts/build-guestclient.ps1 (idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/build-guestclient.ps1").absolutePath)
    inputs.files(
        rootProject.file("../scripts/build-guestclient.ps1"),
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

val buildMesa = tasks.register<Exec>("buildMesa") {
    group = "build"
    description = "Cross-builds Mesa 26.1.6 (Turnip KGSL + Zink) via scripts/build-mesa.ps1 (idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/build-mesa.ps1").absolutePath)
    inputs.files(
        rootProject.file("../scripts/build-mesa.ps1"),
        rootProject.file("../scripts/mesa/build-in-wsl.sh"),
        rootProject.file("../versions/manifest.json"),
    )
    outputs.file(file("mesa-asset/gpu-mesa.tar.zst"))
}

val buildGpuClients = tasks.register<Exec>("buildGpuClients") {
    group = "build"
    description = "Cross-builds the GPU probe clients via scripts/build-gpuclients.ps1 (idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/build-gpuclients.ps1").absolutePath)
    inputs.files(
        rootProject.file("../scripts/build-gpuclients.ps1"),
        rootProject.file("../scripts/mesa/build-gpuclients-in-wsl.sh"),
        rootProject.file("../native/gpu-probes"),
    )
    outputs.files(
        file("guest-bin-asset/guest-bin/guest-vk-probe"),
        file("guest-bin-asset/guest-bin/guest-egl-probe"),
    )
}
val fetchGuestBase = tasks.register<Exec>("fetchGuestBase") {
    group = "build"
    description = "Builds the offline guest-base overlay via scripts/fetch-guest-base.ps1 (idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/fetch-guest-base.ps1").absolutePath)
    inputs.files(
        rootProject.file("../scripts/fetch-guest-base.ps1"),
        rootProject.file("../scripts/guest-base/build-in-wsl.sh"),
    )
    outputs.file(file("guest-base-asset/guest-base.tar.zst"))
}

val buildPackageService = tasks.register<Exec>("buildPackageService") {
    group = "build"
    description = "Cross-builds guest PackageService (libalpm) via scripts/build-package-service.ps1 (idempotent)"
    workingDir = rootProject.file("..")
    commandLine("pwsh", "-NoProfile", "-File", rootProject.file("../scripts/build-package-service.ps1").absolutePath)
    inputs.files(
        rootProject.file("../scripts/build-package-service.ps1"),
        rootProject.file("../scripts/guest-base/build-package-service-in-wsl.sh"),
        rootProject.file("../native/package-service"),
    )
    outputs.files(
        file("guest-bin-asset/guest-bin/package-service"),
    )
}

val rustJniDir = layout.buildDirectory.dir("rustJniLibs")
val verifyNativeJniExports = tasks.register<Exec>("verifyNativeJniExports") {
    group = "verification"
    description = "Verifies every Kotlin external method is exported by libspatial_native.so"
    dependsOn(cargoBuildNative)
    val verifier = rootProject.file("../scripts/verify-jni-exports.ps1")
    commandLine(
        "pwsh",
        "-NoProfile",
        "-File",
        verifier.absolutePath,
        "-Library",
        spatialNativeSo.absolutePath,
    )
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


val nativeBinariesDir = layout.buildDirectory.dir("nativeBinaries")
tasks.named("preBuild") {
    dependsOn(verifyNativeJniExports, "syncNativeJni", "syncXkbCommonJni", buildProotNative, buildGuestInit, buildGuestClient, buildMesa, buildGpuClients, fetchGuestBase, buildPackageService)
}

fun hasGuestBaseAsset(): Boolean = file("guest-base-asset/guest-base.tar.zst").isFile
tasks.matching { it.name == "preDebugBuild" || it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        if (!hasGuestBaseAsset()) {
            throw GradleException(
                "guest-base overlay missing (guest-base-asset/guest-base.tar.zst); run scripts/fetch-guest-base.ps1"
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
                "mesa GPU asset missing (mesa-asset/gpu-mesa.tar.zst); run scripts/build-mesa.ps1"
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
                "xkb data asset missing (xkb-asset/xkb.tar.zst); run scripts/fetch-xkbdata.ps1"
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
                    "run scripts/fetch-rootfs.ps1 or pass -ProotfsMode=shell"
            )
        }
    }
}

android {
    namespace = "com.zkwz.spatialstudio"
    compileSdk = 36
    ndkVersion = "29.0.13599879"

    defaultConfig {
        applicationId = "com.zkwz.spatialstudio"
        minSdk = 35
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
        buildConfigField("String", "PICO_BOM_VERSION", "\"6.0.0\"")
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
        }
    }
    sourceSets["main"].jniLibs.srcDir(nativeBinariesDir)
    sourceSets["main"].jniLibs.srcDir(rustJniDir)

    androidResources {
        noCompress += listOf(".bundle", ".zst")
    }
    // rootfs asset is a generated artifact (gitignored): package it only when
    // scripts/fetch-rootfs.ps1 has staged it; asset-less builds stay fast.
    if (hasRootfsAsset()) {
        sourceSets["main"].assets.srcDir(file("rootfs-asset"))
    }
    // xkb data + guest test client are generated assets (gitignored); both are
    // guaranteed present by preBuild (fetch/build tasks + gates above).
    sourceSets["main"].assets.srcDir(file("xkb-asset"))
    sourceSets["main"].assets.srcDir(file("guest-bin-asset"))
    sourceSets["main"].assets.srcDir(file("mesa-asset"))
    sourceSets["main"].assets.srcDir(file("guest-base-asset"))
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
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
