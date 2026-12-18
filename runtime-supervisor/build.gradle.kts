plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zkwz.spatialstudio.supervisor"
    compileSdk = 36

    defaultConfig {
        minSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

if (file("development.gradle.kts").isFile) apply(from = "development.gradle.kts")

dependencies {
    implementation(project(":runtime-supervisor-api"))
    implementation(project(":diagnostics"))
    implementation(project(":rootfs-manager"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.orgjson)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
