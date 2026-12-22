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
    inputs.files(rootProject.file("../native/guest-media/mpris.c"), rootProject.file("../native/guest-media/tray.h"),
        rootProject.file("../scripts/build-guest-media-linux.sh"),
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
    outputs.dir(layout.buildDirectory.dir("generated/guest-audio"))
}
tasks.named("preBuild").configure { dependsOn(prepareGuestAudio) }

val buildWpsPopup = tasks.register<Exec>("buildWpsPopup") {
    dependsOn(":app:prepareInitialBuildSysroot")
    val source = rootProject.file("../AppCenterServer/apps/wps-office/popup.c")
    val sysroot = rootProject.file("../tools/arch-arm-sysroot")
    val library = layout.buildDirectory.file("generated/guest-preloads/guest-preloads/wps-popup.so").get().asFile
    inputs.file(source)
    inputs.dir(sysroot.resolve("usr/include/xcb"))
    inputs.file(sysroot.resolve("usr/lib/libxcb.so"))
    outputs.file(library)
    workingDir(rootProject.file(".."))
    commandLine("bash", "-c", """source scripts/lib/linux-common.sh && exec zig cc "$@" """,
        "zig", "-target", "aarch64-linux-gnu.2.38", "-idirafter", sysroot.resolve("usr/include").path,
        "-O2", "-s", "-shared", "-fPIC", "-Wall", "-Wextra", "-Werror", source.path, sysroot.resolve("usr/lib/libxcb.so").path, "-o", library.path)
}
tasks.named("preBuild").configure { dependsOn(buildWpsPopup) }

val buildAddressMonitor = tasks.register<Exec>("buildAddressMonitor") {
    val source = rootProject.file("../native/guest-network/address-monitor.c")
    val library = layout.buildDirectory.file("generated/guest-network/guest-tools/address-monitor.so").get().asFile
    inputs.file(source)
    outputs.file(library)
    workingDir(rootProject.file(".."))
    commandLine("bash", "-c", """source scripts/lib/linux-common.sh && exec zig cc "$@" """,
        "zig", "-target", "aarch64-linux-gnu.2.38", "-O2", "-s", "-shared", "-fPIC",
        "-Wall", "-Wextra", "-Werror", source.path, "-o", library.path)
}
tasks.named("preBuild").configure { dependsOn(buildAddressMonitor) }

extensions.configure<com.android.build.api.dsl.LibraryExtension> {
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/guest-preloads"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/guest-network"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/file-associations"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/guest-audio"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/guest-media"))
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
