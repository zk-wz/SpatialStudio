plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.zkwz.spatialstudio.pkgman"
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

dependencies {
    implementation(project(":runtime-supervisor-api"))
    implementation(project(":artifact-download"))
    implementation(project(":diagnostics"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.orgjson)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

if (rootProject.file("development.gradle.kts").isFile) {
    android.sourceSets["main"].resources.srcDir(rootProject.layout.buildDirectory.dir("generated/appcenter-client/package-manager"))
    tasks.configureEach {
        if (name.endsWith("JavaRes") || name.endsWith("JavaResource")) {
            dependsOn(rootProject.tasks.named("generateAppCenterClient"))
        }
    }
}
