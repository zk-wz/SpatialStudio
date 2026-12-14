plugins {
    id("com.android.application")
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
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
        ndk { abiFilters.add("arm64-v8a") }
        buildConfigField("String", "PICO_BOM_VERSION", "\"${libs.versions.spatialBom.get()}\"")
        buildConfigField("int", "CHILD_WINDOW_TRANSPARENT_EDGE_DP", "12")
    }
    buildTypes {
        getByName("release") {
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "**/libc++_shared.so"
        }
        resources.merges += "META-INF/services/**"
    }
    androidResources {
        noCompress += listOf(".bundle", ".zst", ".ktx")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

androidComponents.beforeVariants { variant ->
    variant.enable = variant.buildType == "release"
}

dependencies {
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
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.core)
    implementation(libs.platform)
    implementation(libs.foundation)
    implementation(libs.design)
    implementation(libs.sense)
    implementation(libs.tracking)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.jxl.coder) {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "com.google.android.material")
        exclude(group = "androidx.appcompat")
        exclude(group = "androidx.core")
    }
}

configurations.configureEach {
    resolutionStrategy {
        force("org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}")
        force("org.jetbrains.kotlin:kotlin-stdlib-jdk7:${libs.versions.kotlin.get()}")
        force("org.jetbrains.kotlin:kotlin-stdlib-jdk8:${libs.versions.kotlin.get()}")
    }
    // SpatialUI 提供同名 Compose 类型，不再由 AndroidX 引入第二份。
    exclude(group = "androidx.compose.ui", module = "ui")
    exclude(group = "androidx.compose.ui", module = "ui-graphics")
    exclude(group = "androidx.compose.ui", module = "ui-text")
    exclude(group = "androidx.compose.foundation", module = "foundation")
}
