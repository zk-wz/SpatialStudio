import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val development = file("development.gradle.kts").isFile
val manifest = rootProject.file(if (development) "../versions/manifest.json" else "reproduction/versions/manifest.json")
val versions = (JsonSlurper().parse(manifest) as Map<*, *>)["android"] as Map<*, *>
val childWindowTransparentEdgeDp = providers.gradleProperty("spatialChildWindowTransparentEdgeDp").get()
    .toIntOrNull()?.takeIf { it in 0..32 }
    ?: throw GradleException("spatialChildWindowTransparentEdgeDp must be an integer in 0..32")

android {
    namespace = "com.zkwz.spatialstudio"
    compileSdk = (versions["compileSdk"] as Number).toInt()

    defaultConfig {
        applicationId = "com.zkwz.spatialstudio"
        minSdk = (versions["minSdk"] as Number).toInt()
        targetSdk = (versions["targetSdk"] as Number).toInt()
        versionCode = (versions["versionCode"] as Number).toInt()
        versionName = versions["versionName"] as String
        manifestPlaceholders["applicationLabel"] = "@string/app_name"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
        buildConfigField("String", "PICO_BOM_VERSION", "\"${libs.versions.spatialBom.get()}\"")
        buildConfigField("int", "CHILD_WINDOW_TRANSPARENT_EDGE_DP", childWindowTransparentEdgeDp.toString())
    }

    buildTypes {
        release {
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // In Debug the selected NDK runtime shared with libmpv precedes dependency AARs.
            pickFirsts += "**/libc++_shared.so"
        }
        resources.merges += "META-INF/services/**"
    }
    androidResources { noCompress += listOf(".bundle", ".zst", ".ktx") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

if (development) {
    apply(from = "development.gradle.kts")
} else {
    androidComponents.beforeVariants { variant -> variant.enable = variant.buildType == "release" }
}

val shortcutOutput = layout.buildDirectory.dir("generated/shortcut")
val shortcutSdk = androidComponents.sdkComponents.sdkDirectory
val prepareShortcut by tasks.registering(Exec::class) {
    val sdk = shortcutSdk.get().asFile
    val tools = sdk.resolve("build-tools/${android.buildToolsVersion}")
    val platform = sdk.resolve("platforms/android-${versions["compileSdk"]}/android.jar")
    inputs.dir("src/shortcut")
    inputs.files("src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png", platform, tools.resolve("aapt2"), tools.resolve("d8"))
    outputs.dir(shortcutOutput)
    commandLine("bash", "src/shortcut/build.sh", tools, platform, shortcutOutput.get().asFile)
}
android.sourceSets.getByName("main").assets.srcDir(shortcutOutput.map { it.dir("assets") })
tasks.named("preBuild") { dependsOn(prepareShortcut) }

dependencies {
    implementation(libs.apksig)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.core)
    implementation(libs.platform)
    implementation(libs.foundation)
    implementation(libs.design)
    implementation(libs.sense)
    implementation(libs.tracking)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    implementation(project(":spatial-window-host"))
    implementation(project(":diagnostics"))
    implementation(project(":runtime-supervisor-api"))
    implementation(project(":artifact-download"))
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
}

// SpatialUI provides these Compose classes in its own artifacts.
configurations.configureEach {
    exclude(group = "androidx.compose.ui", module = "ui")
    exclude(group = "androidx.compose.ui", module = "ui-graphics")
    exclude(group = "androidx.compose.ui", module = "ui-text")
    exclude(group = "androidx.compose.foundation", module = "foundation")
}
