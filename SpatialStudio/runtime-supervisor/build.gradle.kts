plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val buildFileAssociations = tasks.register<Exec>("buildFileAssociations") {
    workingDir(rootProject.file(".."))
    commandLine("bash", rootProject.file("../scripts/build-file-associations-linux.sh").path)
    inputs.files(rootProject.file("../native/file-associations/service.c"), rootProject.file("../scripts/build-file-associations-linux.sh"),
        rootProject.file("../tools/arch-arm-sysroot/usr/lib/libgio-2.0.so"), rootProject.file("../tools/arch-arm-sysroot/usr/lib/libgobject-2.0.so"), rootProject.file("../tools/arch-arm-sysroot/usr/lib/libglib-2.0.so"))
    outputs.file(layout.buildDirectory.file("generated/file-associations/guest-tools/file-associations"))
}
tasks.named("preBuild").configure { dependsOn(buildFileAssociations) }

val buildCredentialKeyring = tasks.register<Exec>("buildCredentialKeyring") {
    workingDir(rootProject.file(".."))
    commandLine("bash", rootProject.file("../scripts/build-keyring-linux.sh").path)
    inputs.dir(rootProject.file("../native/credential-keyring"))
    inputs.dir(rootProject.file("../scripts/guest-keyring"))
    inputs.file(rootProject.file("../scripts/build-keyring-linux.sh"))
    outputs.dir(layout.buildDirectory.dir("generated/credential-keyring"))
}
tasks.named("preBuild").configure { dependsOn(buildCredentialKeyring) }

android {
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/file-associations"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/credential-keyring"))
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
    kotlinOptions {
        jvmTarget = "11"
    }
}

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

val testFileAssociations = tasks.register<Exec>("testFileAssociations") {
    workingDir(rootProject.file(".."))
    commandLine("python3", rootProject.file("../scripts/test-file-associations.py").path)
}
tasks.withType<Test>().configureEach { dependsOn(testFileAssociations) }
