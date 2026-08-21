plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zkwz.spatialstudio.compositor"
    compileSdk = 36

    defaultConfig {
        minSdk = 35
        targetSdk = 36
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    implementation(project(":spatial-window-host"))
    implementation(project(":runtime-supervisor-api"))
    implementation(project(":diagnostics"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}
