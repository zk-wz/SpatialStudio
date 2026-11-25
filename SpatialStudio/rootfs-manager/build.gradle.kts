plugins {
    alias(libs.plugins.android.library)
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
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    implementation(project(":runtime-supervisor-api"))
    implementation("commons-codec:commons-codec:1.11")
    implementation(project(":artifact-download"))
    implementation(project(":diagnostics"))
    implementation(libs.kotlinx.coroutines.core)
    // org.json: compile against the platform-provided class (zero APK cost);
    // the Maven artifact backs JVM unit tests only.
    compileOnly(libs.orgjson)
    testImplementation(libs.orgjson)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
