plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}
dependencies { testImplementation(libs.junit) }
android {
    namespace = "com.zkwz.spatialstudio.image"
    compileSdk = 36
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
}
