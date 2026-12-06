plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val buildFileAssociations = tasks.register<Exec>("buildFileAssociations") {
    dependsOn(":app:prepareInitialBuildSysroot")
    workingDir(rootProject.file(".."))
    commandLine("bash", rootProject.file("../scripts/build-file-associations-linux.sh").path)
    inputs.files(rootProject.file("../native/file-associations/service.c"), rootProject.file("../scripts/build-file-associations-linux.sh"),
        rootProject.file("../tools/arch-arm-sysroot/usr/lib/libgio-2.0.so"), rootProject.file("../tools/arch-arm-sysroot/usr/lib/libgobject-2.0.so"), rootProject.file("../tools/arch-arm-sysroot/usr/lib/libglib-2.0.so"))
    outputs.file(layout.buildDirectory.file("generated/file-associations/guest-tools/file-associations"))
}
tasks.named("preBuild").configure { dependsOn(buildFileAssociations) }

val buildGuestMedia = tasks.register<Exec>("buildGuestMedia") {
    dependsOn(":app:prepareInitialBuildSysroot")
    workingDir(rootProject.file(".."))
    commandLine("bash", rootProject.file("../scripts/build-guest-media-linux.sh").path)
    inputs.files(rootProject.file("../native/guest-media/mpris.c"), rootProject.file("../scripts/build-guest-media-linux.sh"),
        rootProject.file("../tools/arch-arm-sysroot/usr/lib/libcurl.so"),
        rootProject.file("../tools/arch-arm-sysroot/usr/lib/libgio-2.0.so"), rootProject.file("../tools/arch-arm-sysroot/usr/lib/libgobject-2.0.so"), rootProject.file("../tools/arch-arm-sysroot/usr/lib/libglib-2.0.so"))
    outputs.file(layout.buildDirectory.file("generated/guest-media/guest-tools/mpris"))
}
tasks.named("preBuild").configure { dependsOn(buildGuestMedia) }

val buildCredentialKeyring = tasks.register("buildCredentialKeyring") {
    dependsOn(":app:prepareInitialSoftware")
}
tasks.named("preBuild").configure { dependsOn(buildCredentialKeyring) }

val prepareGuestAudio = tasks.register<Exec>("prepareGuestAudio") {
    workingDir(rootProject.file(".."))
    commandLine("bash", "scripts/guest-audio/build.sh")
    inputs.dir(rootProject.file("../scripts/guest-audio"))
    inputs.dir(rootProject.file("../scripts/wine-audio"))
    inputs.file(rootProject.file("../environment-patches/wine-261112-3/launcher.py"))
    outputs.dir(layout.buildDirectory.dir("generated/guest-audio"))
}
tasks.named("preBuild").configure { dependsOn(prepareGuestAudio) }

android {
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/file-associations"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/guest-audio"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/guest-media"))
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
val testGuestMedia = tasks.register<Exec>("testGuestMedia") {
    dependsOn(buildGuestMedia)
    workingDir(rootProject.file(".."))
    commandLine("python3", rootProject.file("../scripts/test-guest-media.py").path)
}
tasks.withType<Test>().configureEach { dependsOn(testFileAssociations, testGuestMedia) }
