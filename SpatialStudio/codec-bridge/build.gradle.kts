plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}
android {
    namespace = "com.zkwz.spatialstudio.codec"
    compileSdk = 36
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
    sourceSets.getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("generated/codec-jni"))
}
val selectedNdkHome = rootProject.extra["selectedNdkHome"] as File
if (!selectedNdkHome.resolve("source.properties").isFile) {
    throw GradleException("Selected Android NDK is missing source.properties: $selectedNdkHome")
}
val buildCodecPixels by tasks.registering(Exec::class) {
    val projectRoot = rootProject.projectDir.parentFile
    val output = layout.buildDirectory.dir("generated/codec-jni")
    inputs.file("src/main/c/codec_pixels.c")
    inputs.file(projectRoot.resolve("scripts/build-codec-pixels-linux.sh"))
    environment("ANDROID_NDK_HOME", selectedNdkHome.absolutePath)
    inputs.file(selectedNdkHome.resolve("source.properties"))
    inputs.property("ndkHome", selectedNdkHome.absolutePath)
    outputs.dir(output)
    commandLine("bash", projectRoot.resolve("scripts/build-codec-pixels-linux.sh"), output.get().asFile)
}
tasks.named("preBuild").configure { dependsOn(buildCodecPixels) }
