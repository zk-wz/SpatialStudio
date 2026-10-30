plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zkwz.spatialstudio.media"
    compileSdk = 36

    defaultConfig {
        minSdk = 35
        buildConfigField("boolean", "ENABLE_HOST_LIBMPV", "false")
    }

    buildFeatures { buildConfig = true }
    buildTypes {
        getByName("debug") {
            // Promote Release only after the new engine's device Gate, not the old baseline.
            buildConfigField("boolean", "ENABLE_HOST_LIBMPV", "true")
        }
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
    implementation(project(":file-manager"))
    testImplementation(libs.junit)
}
