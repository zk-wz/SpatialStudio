plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zkwz.spatialstudio.rootfs"
    compileSdk = 36
    defaultConfig {
        minSdk = 35
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
}

dependencies {
    implementation(project(":runtime-supervisor-api"))
    implementation(project(":artifact-download"))
    implementation(project(":diagnostics"))
    implementation("commons-codec:commons-codec:1.11")
    implementation(libs.kotlinx.coroutines.core)
    compileOnly(libs.orgjson)
}
