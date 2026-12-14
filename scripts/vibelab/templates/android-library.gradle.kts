plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)@composePlugin@
}

android {
    namespace = "com.zkwz.spatialstudio.@namespace@"
    compileSdk = 36
    defaultConfig {
        minSdk = 35@mediaFlag@
    }@features@
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
}

dependencies {
@dependencies@
}
