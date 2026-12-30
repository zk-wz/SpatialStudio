plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zkwz.spatialstudio.files"
    compileSdk = 36
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

if (file("development.gradle.kts").isFile) apply(from = "development.gradle.kts")

dependencies { testImplementation(libs.junit) }
